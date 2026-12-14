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

package com.ericsson.gerrit.plugins.highavailability.replica;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import com.ericsson.gerrit.plugins.highavailability.HighAvailabilityTestBase;
import com.ericsson.gerrit.plugins.highavailability.ValidationModule;
import com.ericsson.gerrit.plugins.highavailability.index.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.CommandsModule;
import com.google.common.cache.RemovalNotification;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.google.gerrit.acceptance.RestResponse;
import com.google.gerrit.acceptance.TestPlugin;
import com.google.gerrit.acceptance.UseLocalDisk;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.common.GroupInfo;
import com.google.gerrit.extensions.registration.DynamicSet;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.extensions.restapi.Url;
import com.google.gerrit.server.cache.CacheRemovalListener;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gerrit.server.project.ProjectCacheImpl;
import com.google.gerrit.testing.ConfigSuite;
import com.google.gson.Gson;
import com.google.inject.Inject;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.servlet.http.HttpServletResponse;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * Acceptance tests for the high-availability plugin running as a Gerrit <em>replica</em>.
 *
 * <p>The replica is configured via {@code container.replica = true} in {@code gerrit.config}. The
 * plugin is expected to auto-detect this and act accordingly:
 *
 * <ul>
 *   <li>The plugin must <strong>load without errors</strong>.
 *   <li>Local Gerrit events must <strong>not</strong> be forwarded to peers.
 *   <li>Forwarded commands received over HTTP must be <strong>accepted and processed</strong>:
 *       cache eviction, project-list updates, and group re-indexing.
 *   <li>Forwarded event commands that are not explicitly allowed must be <strong>rejected
 *       gracefully</strong> (HTTP 4xx / no crash).
 *   <li>Forwarded index commands for types not available on a replica (e.g. changes) must be
 *       <strong>rejected gracefully</strong>.
 *   <li>The index-synchronisation feature ({@code indexSync.enabled}) and the shared refdb ({@code
 *       sharedRefDb.enabled}) must cause the plugin to <strong>fail to load</strong> when
 *       configured on a replica.
 * </ul>
 *
 * <p><b>Note:</b> These tests are written ahead of the replica-mode implementation and will fail
 * until that implementation is complete.
 */
@TestPlugin(
    name = "high-availability",
    apiModule = "com.ericsson.gerrit.plugins.highavailability.ApiModule",
    sysModule = "com.ericsson.gerrit.plugins.highavailability.Module",
    httpModule = "com.ericsson.gerrit.plugins.highavailability.HttpModule")
public class ReplicaModeIT extends HighAvailabilityTestBase {

  /**
   * Start the daemon as a replica. This is merged into {@code gerrit.config} before the server
   * starts, so the plugin sees {@code container.replica = true} at startup.
   */
  @ConfigSuite.Default
  public static Config defaultConfig() {
    Config cfg = new Config();
    cfg.setInt("cache", null, "threads", 0);
    cfg.setBoolean("container", null, "replica", true);
    return cfg;
  }

  private static final Project.NameKey SOME_PROJECT = Project.nameKey("replica-test/some-project");

  private Gson gson;

  @SuppressWarnings("rawtypes")
  @Inject
  private DynamicSet<CacheRemovalListener> cacheRemovalListeners;

  private CacheEvictionsTracker<?, ?> evictionsTracker;
  private RegistrationHandle evictionsHandle;

  /**
   * Configure the plugin for receiver-only use. Because the server already starts with {@code
   * container.replica = true}, forwarder mode and receiver mode are derived automatically; only the
   * transport and the synchronised subsystems need to be declared.
   *
   * <p>Group indexing ({@code index.synchronize = true}) is kept enabled because replicas must be
   * able to process forwarded group-index commands from the primary.
   */
  @Override
  public void setUpTestPlugin() throws Exception {
    FileBasedConfig cfg =
        new FileBasedConfig(
            sitePaths.etc_dir.resolve(ValidationModule.PLUGIN_NAME + ".config").toFile(),
            FS.DETECTED);

    cfg.setString("main", null, "transport", "HTTP");

    cfg.setBoolean("cache", null, "synchronize", true);
    cfg.setBoolean("event", null, "synchronize", true);
    cfg.setBoolean("index", null, "synchronize", true);

    cfg.save();
    super.setUpTestPlugin();
  }

  @Before
  public void setUp() {
    gson = CommandsModule.buildCommandsGson(new EventGsonProvider().get());

    evictionsTracker = new CacheEvictionsTracker<>(1);
    evictionsHandle = cacheRemovalListeners.add("gerrit", evictionsTracker);
  }

  @After
  public void tearDown() {
    if (evictionsHandle != null) {
      evictionsHandle.remove();
    }
  }

  /** A forwarded cache-eviction command for the projects cache must be applied locally. */
  @Test
  @UseLocalDisk
  public void replica_processesForwardedCacheEviction() throws Exception {
    adminRestSession
        .post(
            "/plugins/high-availability/cache/" + ProjectCacheImpl.CACHE_NAME, gson.toJson(project))
        .assertNoContent();

    evictionsTracker.waitForExpectedEvictions();

    assertThat(evictionsTracker.trackedEvictionsFor(ProjectCacheImpl.CACHE_NAME)).contains(project);
  }

  /** A forwarded request to add a project to the project-list cache must be applied locally. */
  @Test
  @UseLocalDisk
  public void replica_processesForwardedProjectListAdd() throws Exception {
    assertThat(projectCache.all()).doesNotContain(SOME_PROJECT);

    adminRestSession
        .post("/plugins/high-availability/cache/project_list/" + Url.encode(SOME_PROJECT.get()))
        .assertNoContent();

    assertThat(projectCache.all()).contains(SOME_PROJECT);
  }

  /** A forwarded request to remove a project from the project-list cache must be applied. */
  @Test
  @UseLocalDisk
  public void replica_processesForwardedProjectListRemove() throws Exception {
    // Add first so there is something to remove.
    adminRestSession
        .post("/plugins/high-availability/cache/project_list/" + Url.encode(SOME_PROJECT.get()))
        .assertNoContent();
    assertThat(projectCache.all()).contains(SOME_PROJECT);

    adminRestSession
        .delete("/plugins/high-availability/cache/project_list/" + Url.encode(SOME_PROJECT.get()))
        .assertNoContent();

    assertThat(projectCache.all()).doesNotContain(SOME_PROJECT);
  }

  /**
   * Full integration test for group-index forwarding.
   *
   * <p>Simulates what a primary does after a group is updated: it creates the group (the NoteDb
   * write that would have been replicated), then sends the forwarded index command as the primary
   * would. The test then queries the group index on the replica to verify the entry is present.
   *
   * <p>On a real replica the NoteDb write arrives via git-replication before the forwarded index
   * command. Here we create the group directly (NoteDb works on a replica) and then drive the
   * forwarding path explicitly.
   */
  @Test
  @UseLocalDisk
  public void replica_processesForwardedGroupIndexing_andGroupIsQueryableFromIndex()
      throws Exception {
    // Create the group so the indexer can read it from NoteDb.
    GroupInfo group = gApi.groups().create("replica-test-group").get();
    String groupUuid = group.id;

    // Simulate the primary forwarding an index-group command after a group update.
    adminRestSession.post("/plugins/high-availability/index/group/" + groupUuid).assertNoContent();

    // Verify that the group is now queryable from the replica's group index.
    List<GroupInfo> results = gApi.groups().query("name:replica-test-group").get();
    assertThat(results).isNotEmpty();
    assertThat(results.get(0).id).isEqualTo(groupUuid);
  }

  /**
   * A forwarded event whose type is not in {@code event.allowedListeners} must be refused without
   * crashing the plugin or returning a 5xx error. The plugin must continue to serve other requests
   * normally after the rejection.
   */
  @Test
  @UseLocalDisk
  public void replica_rejectsDisallowedForwardedEvent_gracefully() throws Exception {
    ChangeIndexEvent event = new ChangeIndexEvent(Instant.now(), "abc123", "def456");
    String body = gson.toJson(event);

    RestResponse response =
        adminRestSession.post("/plugins/high-availability/index/change/some-project~1", body);

    int status = response.getStatusCode();
    assertWithMessage("disallowed forwarded event must be refused with 4xx, got " + status)
        .that(status)
        .isIn(range400To499());

    // Plugin must still be operational after the rejection.
    adminRestSession
        .post(
            "/plugins/high-availability/cache/" + ProjectCacheImpl.CACHE_NAME, gson.toJson(project))
        .assertNoContent();
  }

  /**
   * A forwarded index-change command must be rejected gracefully on a replica.
   *
   * <p>Even with {@code index.synchronize = true}, a replica has no writable change index, so
   * forwarded change-index commands must not be processed. The endpoint should either not be
   * registered or explicitly refuse the request with a 4xx status.
   */
  @Test
  @UseLocalDisk
  public void replica_rejectsForwardedChangeIndexCommand_gracefully() throws Exception {
    RestResponse response = adminRestSession.post("/plugins/high-availability/index/change/1");

    int status = response.getStatusCode();
    assertWithMessage("index/change must not be processed on a replica, got " + status)
        .that(status)
        .isAnyOf(
            HttpServletResponse.SC_NOT_FOUND, // 404 – servlet not registered for replicas
            HttpServletResponse.SC_METHOD_NOT_ALLOWED); // 405 – registered but refuses
  }

  /**
   * When {@code indexSync.enabled = true} is configured on a replica the plugin must refuse to
   * load. Index-sync pushes data to peers and must not run on a read-only replica node.
   */
  @Test
  @UseLocalDisk
  public void replica_withIndexSyncEnabled_failsToLoad() throws Exception {
    FileBasedConfig cfg =
        new FileBasedConfig(
            sitePaths.etc_dir.resolve(ValidationModule.PLUGIN_NAME + ".config").toFile(),
            FS.DETECTED);

    cfg.setString("main", null, "transport", "HTTP");
    cfg.setBoolean("cache", null, "synchronize", true);
    cfg.setBoolean("event", null, "synchronize", true);
    cfg.setBoolean("index", null, "synchronize", true);
    cfg.setBoolean("indexSync", null, "enabled", true);

    cfg.save();

    try {
      super.setUpTestPlugin();
      assertWithMessage("plugin must refuse to start when indexSync.enabled=true on a replica")
          .fail();
    } catch (Exception expected) {
      // Any exception from the plugin startup path (ProvisionException,
      // IllegalStateException, etc.) is acceptable – the important thing is
      // that the plugin did not silently start with an unsupported config.
    }
  }

  /**
   * When {@code sharedRefDb.enabled = true} is configured on a replica the plugin must refuse to
   * load. Shared refdb validation must not run on a replica where ref updates arrive via
   * replication and bypass the normal write path.
   */
  @Test
  @UseLocalDisk
  public void replica_withSharedRefDbEnabled_failsToLoad() throws Exception {
    FileBasedConfig cfg =
        new FileBasedConfig(
            sitePaths.etc_dir.resolve(ValidationModule.PLUGIN_NAME + ".config").toFile(),
            FS.DETECTED);

    cfg.setString("main", null, "transport", "HTTP");
    cfg.setBoolean("cache", null, "synchronize", true);
    cfg.setBoolean("event", null, "synchronize", true);
    cfg.setBoolean("index", null, "synchronize", true);
    cfg.setBoolean("sharedRefDb", null, "enabled", true);
    cfg.setString("sharedRefDb", null, "url", "zookeeper://localhost:2181/gerrit");

    cfg.save();

    try {
      super.setUpTestPlugin();
      assertWithMessage("plugin must refuse to start when sharedRefDb.enabled=true on a replica")
          .fail();
    } catch (Exception expected) {
      // Any exception from the plugin startup path is acceptable – the
      // plugin must not silently start with an unsupported config.
    }
  }

  private static java.util.List<Integer> range400To499() {
    return java.util.stream.IntStream.rangeClosed(400, 499)
        .boxed()
        .collect(java.util.stream.Collectors.toList());
  }

  public static class CacheEvictionsTracker<K, V> implements CacheRemovalListener<K, V> {

    private static final java.time.Duration TIMEOUT = java.time.Duration.ofSeconds(10);

    private final Map<String, Set<Object>> trackedEvictions;
    private final CountDownLatch allExpectedEvictionsArrived;

    public CacheEvictionsTracker(int numExpectedEvictions) {
      allExpectedEvictionsArrived = new CountDownLatch(numExpectedEvictions);
      trackedEvictions = Maps.newHashMap();
    }

    public Set<Object> trackedEvictionsFor(String cacheName) {
      return trackedEvictions.getOrDefault(cacheName, Collections.emptySet());
    }

    public void waitForExpectedEvictions() throws InterruptedException {
      allExpectedEvictionsArrived.await(TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void onRemoval(
        String pluginName, String cacheName, RemovalNotification<K, V> notification) {
      trackedEvictions.compute(
          cacheName,
          (k, v) -> {
            if (v == null) {
              return Sets.newHashSet(notification.getKey());
            }
            v.add(notification.getKey());
            return v;
          });
      allExpectedEvictionsArrived.countDown();
    }
  }
}
