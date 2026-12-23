// Copyright (C) 2026 The Android Open Source Project
//
// Licensed under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
// http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package com.ericsson.gerrit.plugins.highavailability;

import static com.google.common.truth.Truth.assertThat;

import com.codahale.metrics.MetricRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.ericsson.gerrit.plugins.highavailability.lock.FileBasedLockManager;
import com.ericsson.gerrit.plugins.highavailability.payload.EventType;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.CommandsModule;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfo;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.processor.ReplicaCommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.event.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexExecutorProvider;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexProjectHandler;
import com.ericsson.gerrit.plugins.highavailability.websession.file.FileBasedWebSession;
import com.google.common.cache.Cache;
import com.google.gerrit.acceptance.Sandboxed;
import com.google.gerrit.acceptance.TestPlugin;
import com.google.gerrit.acceptance.UseLocalDisk;
import com.google.gerrit.acceptance.config.GerritConfig;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.index.IndexConfig;
import com.google.gerrit.index.QueryOptions;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gerrit.server.index.group.GroupIndexCollection;
import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.Key;
import com.google.inject.Scopes;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.ObjectMessage;
import org.jgroups.Receiver;
import org.jgroups.blocks.MessageDispatcher;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.ResponseMode;
import org.junit.Test;

@TestPlugin(
    name = "high-availability",
    apiModule = "com.ericsson.gerrit.plugins.highavailability.ApiModule",
    sysModule = "com.ericsson.gerrit.plugins.highavailability.Module",
    httpModule = "com.ericsson.gerrit.plugins.highavailability.HttpModule")
public class ReplicaIT extends HighAvailabilityTestBase {
  @Inject private GroupIndexCollection groupIndexes;
  @Inject private DynamicMap<Cache<?, ?>> caches;
  @Inject private MetricRegistry metricRegistry;

  @Override
  public void setUpTestPlugin() {
    // Each test starts the plugin after preparing its configuration.
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void httpAndProcessorSkipsShareMetricsWithoutRecordingExecutedSuccess() throws Exception {
    super.setUpTestPlugin();
    String prefix = "plugins/high-availability/";
    String skippedMetric = prefix + "forwarded_INDEX_ACCOUNT_UPDATE_event_handler/skipped";
    assertThat(metricRegistry.getMeters()).containsKey(skippedMetric);
    assertThat(metricRegistry.getMeters().get(skippedMetric).getCount()).isEqualTo(0);
    adminRestSession.post("/plugins/high-availability/index/account/123").assertNoContent();
    CommandProcessor processor = plugin.getSysInjector().getInstance(CommandProcessor.class);
    assertThat(processor.handle(new IndexAccount(123, Instant.now())).get()).isTrue();

    assertThat(metricRegistry.getMeters().get(skippedMetric).getCount()).isEqualTo(2);
    assertThat(
            metricRegistry
                .getMeters()
                .get(prefix + "forwarded_INDEX_ACCOUNT_UPDATE_event_handler/success")
                .getCount())
        .isEqualTo(0);
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void httpDiscoveryAdvertisesReceiveOnlyRoles() throws Exception {
    int localPort;
    int peerPort;
    try (ServerSocket local = new ServerSocket(0);
        ServerSocket peer = new ServerSocket(0)) {
      localPort = local.getLocalPort();
      peerPort = peer.getLocalPort();
    }
    String cluster = "ReplicaDiscovery-" + localPort;
    Files.writeString(
        sitePaths.etc_dir.resolve("replica-discovery.xml"),
        loopbackStack(localPort, localPort, peerPort));
    Config config = new Config();
    config.setString("peerInfo", null, "strategy", "JGROUPS");
    config.setString("peerInfo", "jgroups", "myUrl", "http://replica");
    config.setBoolean("main", null, "forwarder", true);
    config.setBoolean("main", null, "receiver", false);
    config.setString("jgroups", null, "protocolStack", "replica-discovery.xml");
    config.setString("jgroups", null, "clusterName", cluster);
    config.setStringList("jgroups", null, "skipInterface", List.of("*"));
    startPlugin(config);
    assertThat(plugin.getSysInjector().getExistingBinding(Key.get(MessageDispatcher.class)))
        .isNull();
    assertThat(Scopes.isSingleton(plugin.getSysInjector().getBinding(JChannel.class))).isFalse();

    ArrayBlockingQueue<PeerInfo> advertisements = new ArrayBlockingQueue<>(4);
    try (JChannel peer =
        new JChannel(
            new ByteArrayInputStream(
                loopbackStack(peerPort, localPort, peerPort).getBytes(StandardCharsets.UTF_8)))) {
      peer.setReceiver(
          new Receiver() {
            @Override
            public void receive(Message message) {
              Object value = message.getObject();
              if (value instanceof PeerInfo info) {
                advertisements.offer(info);
              }
            }
          });
      peer.setDiscardOwnMessages(true);
      peer.connect(cluster);
      PeerInfo advertised = advertisements.poll(10, TimeUnit.SECONDS);
      assertThat(advertised).isNotNull();
      assertThat(advertised.directUrl()).isEqualTo("http://replica");
      assertThat(advertised.isReceiver()).isTrue();
      assertThat(advertised.isForwarder()).isFalse();
    }
    adminRestSession.post("/plugins/high-availability/index/account/123").assertNoContent();
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void receivesJGroupsCommandsWithoutForwarding() throws Exception {
    int localPort;
    int peerPort;
    try (ServerSocket local = new ServerSocket(0);
        ServerSocket peer = new ServerSocket(0)) {
      localPort = local.getLocalPort();
      peerPort = peer.getLocalPort();
    }
    String cluster = "ReplicaIT-" + localPort;
    Files.writeString(
        sitePaths.etc_dir.resolve("replica-jgroups.xml"),
        loopbackStack(localPort, localPort, peerPort));
    Config config = new Config();
    config.setString("main", null, "transport", "JGROUPS");
    config.setBoolean("index", null, "synchronize", false);
    config.setBoolean("cache", null, "synchronize", false);
    config.setBoolean("main", null, "forwarder", true);
    config.setBoolean("main", null, "receiver", false);
    config.setString("jgroups", null, "protocolStack", "replica-jgroups.xml");
    config.setString("jgroups", null, "clusterName", cluster);
    config.setStringList("jgroups", null, "skipInterface", List.of("*"));
    startPlugin(config);

    assertThat(Scopes.isSingleton(plugin.getSysInjector().getBinding(JChannel.class))).isFalse();
    JChannel local = plugin.getSysInjector().getInstance(MessageDispatcher.class).getChannel();
    AtomicInteger forwarded = new AtomicInteger();
    try (JChannel peer =
        new JChannel(
            new ByteArrayInputStream(
                loopbackStack(peerPort, localPort, peerPort).getBytes(StandardCharsets.UTF_8)))) {
      MessageDispatcher dispatcher =
          new MessageDispatcher(
              peer,
              message -> {
                forwarded.incrementAndGet();
                return true;
              });
      peer.setDiscardOwnMessages(true);
      peer.connect(cluster);
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while ((!peer.getView().containsMember(local.getAddress())
              || !local.getView().containsMember(peer.getAddress()))
          && System.nanoTime() < deadline) {
        Thread.sleep(20);
      }
      assertThat(peer.getView().containsMember(local.getAddress())).isTrue();
      assertThat(local.getView().containsMember(peer.getAddress())).isTrue();
      AccountGroup.UUID uuid =
          groupCache.get(AccountGroup.nameKey("Administrators")).orElseThrow().getGroupUUID();
      for (var index : groupIndexes.getWriteIndexes()) {
        index.delete(uuid);
      }
      assertThat(projectCache.get(project)).isPresent();
      Gson gson = CommandsModule.buildCommandsGson(new EventGsonProvider().get());
      for (Command command :
          List.of(
              new IndexGroup(uuid.get(), Instant.now()),
              new EvictCache("projects", gson.toJson(project.get()), Instant.now()),
              new AddToProjectList("jgroups-project", Instant.now()),
              new IndexAccount(123, Instant.now()))) {
        Object reply =
            dispatcher.sendMessage(
                new ObjectMessage(local.getAddress(), gson.toJson(command)),
                new RequestOptions(ResponseMode.GET_ALL, 5000));
        assertThat(reply).isEqualTo(true);
      }
      QueryOptions options = QueryOptions.create(IndexConfig.createDefault(), 0, 1, Set.of("uuid"));
      assertThat(groupIndexes.getSearchIndex().get(uuid, options)).isPresent();
      assertThat(caches.get("gerrit", "projects").getIfPresent(project)).isNull();
      assertThat(projectCache.all()).contains(Project.nameKey("jgroups-project"));
      Object malformed =
          dispatcher.sendMessage(
              new ObjectMessage(local.getAddress(), "{"),
              new RequestOptions(ResponseMode.GET_ALL, 5000));
      assertThat(malformed).isEqualTo(false);
      assertThat(forwarded.get()).isEqualTo(0);
    }
    assertThat(plugin.getSysInjector().getExistingBinding(Key.get(Forwarder.class))).isNull();
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void skipsMappedUnsupportedOperationsAndKeepsRealHandlerMethodErrors() throws Exception {
    super.setUpTestPlugin();
    adminRestSession.post("/plugins/high-availability/unknown", Map.of()).assertMethodNotAllowed();
    adminRestSession
        .post("/plugins/high-availability/index/account/not-a-number", Map.of())
        .assertMethodNotAllowed();
    adminRestSession.delete("/plugins/high-availability/index/account/123").assertNoContent();
    adminRestSession
        .delete("/plugins/high-availability/index/change/batch/project~1")
        .assertNoContent();
    adminRestSession.get("/plugins/high-availability/event/unknown").assertNoContent();
    adminRestSession.delete("/plugins/high-availability/index/group/abc").assertMethodNotAllowed();
    adminRestSession
        .get("/plugins/high-availability/query/changes.updated.since/1hour")
        .assertNotFound();
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  @GerritConfig(name = "cache.threads", value = "1")
  public void overridesConflictingRolesAndReceivesWithSynchronizationDisabled() throws Exception {
    Config config = new Config();
    config.setBoolean("main", null, "forwarder", true);
    config.setBoolean("main", null, "receiver", false);
    config.setBoolean("index", null, "synchronize", false);
    config.setBoolean("cache", null, "synchronize", false);
    config.setBoolean("indexSync", null, "enabled", true);
    config.setString(
        "main", null, "sharedDirectory", tempDataDir.newFile("not-a-directory").getPath());
    startPlugin(config);

    Configuration effective = plugin.getSysInjector().getInstance(Configuration.class);
    assertThat(effective.main().isForwarder()).isFalse();
    assertThat(effective.main().isReceiver()).isTrue();
    assertSupportedHttpOperations();
    adminRestSession.delete("/plugins/high-availability/cache/projects").assertMethodNotAllowed();
    assertThat(plugin.getSysInjector().getExistingBinding(Key.get(Forwarder.class))).isNull();
  }

  @Test
  @UseLocalDisk
  @Sandboxed
  public void receivesAfterRestartingAsReplicaAndRestartingAgain() throws Exception {
    super.setUpTestPlugin();
    FileBasedConfig gerrit = new FileBasedConfig(sitePaths.gerrit_config.toFile(), FS.DETECTED);
    gerrit.load();
    gerrit.setBoolean("container", null, "replica", true);
    gerrit.save();
    super.tearDownTestPlugin();
    plugin = null;
    restartAsSlave();
    refreshSessionsAndStartPlugin();
    assertThat(server.isReplica()).isTrue();
    adminRestSession.post("/plugins/high-availability/index/account/123").assertNoContent();
    super.tearDownTestPlugin();
    plugin = null;
    restart();
    refreshSessionsAndStartPlugin();
    assertThat(server.isReplica()).isTrue();
    adminRestSession
        .post("/plugins/high-availability/cache/project_list/after-restart")
        .assertNoContent();
    assertThat(projectCache.all()).contains(Project.nameKey("after-restart"));
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void processesSupportedHttpOperations() throws Exception {
    super.setUpTestPlugin();
    assertSupportedHttpOperations();
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void acknowledgesUnsupportedHttpOperationsWithoutParsingPayloads() throws Exception {
    super.setUpTestPlugin();
    for (String endpoint :
        List.of(
            "index/account/123",
            "index/change/project~1",
            "index/change/batch/project~1",
            "index/project/project",
            "event/unknown")) {
      adminRestSession
          .post(
              "/plugins/high-availability/" + endpoint, Map.of("invalid", "not a command payload"))
          .assertNoContent();
    }
    adminRestSession.delete("/plugins/high-availability/index/change/project~1").assertNoContent();
    adminRestSession.delete("/plugins/high-availability/index/change/project~0").assertNoContent();
    for (EventType type :
        List.of(
            EventType.INDEX_ACCOUNT_UPDATE,
            EventType.INDEX_CHANGE_UPDATE,
            EventType.INDEX_CHANGE_UPDATE_BATCH,
            EventType.INDEX_PROJECT_UPDATE,
            EventType.EVENT_SENT,
            EventType.INDEX_CHANGE_DELETION,
            EventType.INDEX_CHANGE_DELETION_ALL_OF_PROJECT)) {
      String prefix = "plugins/high-availability/forwarded_" + type + "_event_handler/";
      assertThat(metricRegistry.getMeters().get(prefix + "skipped").getCount()).isEqualTo(1);
      assertThat(metricRegistry.getMeters().get(prefix + "success").getCount()).isEqualTo(0);
      assertThat(metricRegistry.getMeters().get(prefix + "failure").getCount()).isEqualTo(0);
    }
  }

  @Test
  @UseLocalDisk
  @GerritConfig(name = "container.replica", value = "true")
  public void startsWithoutPrimaryOnlyBindings() throws Exception {
    super.setUpTestPlugin();
    assertThat(server.isReplica()).isTrue();
    var health = adminRestSession.get("/plugins/high-availability/health");
    health.assertNoContent();
    assertThat(health.getHeader("X-Gerrit-Instance")).isNotEmpty();
    assertThat(plugin.getSysInjector().getInstance(CommandProcessor.class))
        .isInstanceOf(ReplicaCommandProcessor.class);
    for (Class<?> handler :
        List.of(
            ForwardedIndexChangeHandler.class,
            ForwardedIndexAccountHandler.class,
            ForwardedIndexBatchChangeHandler.class,
            ForwardedIndexProjectHandler.class,
            ForwardedEventHandler.class)) {
      assertThat(plugin.getSysInjector().getExistingBinding(Key.get(handler))).isNull();
    }
    assertThat(plugin.getSysInjector().getExistingBinding(Key.get(FileBasedLockManager.class)))
        .isNull();
    assertThat(
            plugin
                .getSysInjector()
                .getExistingBinding(Key.get(ForwardedIndexExecutorProvider.class)))
        .isNull();
    assertThat(plugin.getHttpInjector().getExistingBinding(Key.get(FileBasedWebSession.class)))
        .isNull();
  }

  private String loopbackStack(int bindPort, int localPort, int peerPort) throws Exception {
    try (InputStream resource =
        getClass()
            .getClassLoader()
            .getResourceAsStream(
                "com/ericsson/gerrit/plugins/highavailability/forwarder/jgroups/loopback.xml")) {
      return new String(resource.readAllBytes(), StandardCharsets.UTF_8)
          .replace("${test.jgroups.bind_port:7900}", String.valueOf(bindPort))
          .replace(
              "${test.jgroups.initial_hosts:localhost[7900],localhost[7901]}",
              "localhost[" + localPort + "],localhost[" + peerPort + "]");
    }
  }

  private void refreshSessionsAndStartPlugin() throws Exception {
    adminRestSession = server.createRestSession(admin);
    userRestSession = server.createRestSession(user);
    anonymousRestSession = server.createRestSession(null);
    super.setUpTestPlugin();
  }

  private void startPlugin(Config config) throws Exception {
    FileBasedConfig file =
        new FileBasedConfig(
            sitePaths.etc_dir.resolve("high-availability.config").toFile(), FS.DETECTED);
    file.fromText(config.toText());
    file.save();
    super.setUpTestPlugin();
  }

  private void assertSupportedHttpOperations() throws Exception {
    AccountGroup.UUID uuid =
        groupCache.get(AccountGroup.nameKey("Administrators")).orElseThrow().getGroupUUID();
    for (var index : groupIndexes.getWriteIndexes()) {
      index.delete(uuid);
    }
    QueryOptions options = QueryOptions.create(IndexConfig.createDefault(), 0, 1, Set.of("uuid"));
    assertThat(groupIndexes.getSearchIndex().get(uuid, options)).isEmpty();
    adminRestSession.post("/plugins/high-availability/index/group/" + uuid.get()).assertNoContent();
    assertThat(groupIndexes.getSearchIndex().get(uuid, options)).isPresent();

    assertThat(projectCache.get(project)).isPresent();
    Cache<?, ?> projects = caches.get("gerrit", "projects");
    assertThat(projects.getIfPresent(project)).isNotNull();
    adminRestSession
        .post("/plugins/high-availability/cache/projects", project.get())
        .assertNoContent();
    assertThat(projects.getIfPresent(project)).isNull();

    Project.NameKey added = Project.nameKey("replica-project");
    assertThat(projectCache.all()).doesNotContain(added);
    adminRestSession
        .post("/plugins/high-availability/cache/project_list/" + added.get())
        .assertNoContent();
    assertThat(projectCache.all()).contains(added);
    adminRestSession
        .delete("/plugins/high-availability/cache/project_list/" + added.get())
        .assertNoContent();
    assertThat(projectCache.all()).doesNotContain(added);
  }
}
