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

package com.ericsson.gerrit.plugins.highavailability.forwarder.jgroups;

import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheTestFixtures.cacheDefinitions;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexProjectHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessorImpl;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.ForwarderCommandsModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheKeyCase;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gerrit.server.events.ProjectCreatedEvent;
import com.google.gerrit.server.git.WorkQueue;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import org.jgroups.Address;
import org.jgroups.Message;
import org.jgroups.ObjectMessage;
import org.jgroups.blocks.MessageDispatcher;
import org.jgroups.util.Rsp;
import org.jgroups.util.RspList;
import org.jgroups.util.UUID;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

/**
 * Pins the JSON messages between the nodes. Nodes of a cluster are not updated all at once, so a
 * node must understand the messages which a node of the previous version sends, and must send
 * messages which a node of the previous version understands.
 *
 * <p>The sending tests compare the message which {@link JGroupsForwarder} casts with the expected
 * JSON. The receiving tests feed the same JSON to the {@link JGroupsMessageProcessor} and verify
 * with which arguments the handlers are called. Both are built with the Gson of production. The
 * JSON constants must not change without a plan for the upgrade of a cluster.
 *
 * <p>The member {@code eventCreatedOn} is the time of forwarding for most of the messages. The
 * sending tests only check that it is the current time and compare the rest of the message.
 */
public class JGroupsPayloadCompatibilityTest {
  private static final Address LOCAL = new UUID(1, 1);
  private static final Address PEER = new UUID(2, 2);

  private static final String PROJECT = "test/project";
  private static final int CHANGE_ID = 1;
  private static final int ACCOUNT_ID = 2;
  private static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";
  private static final String TARGET_SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";
  private static final String META_SHA = "0123456789012345678901234567890123456789";

  private static final String INDEX_ACCOUNT_JSON =
      """
      {
        "id": 2,
        "type": "INDEX_ACCOUNT_UPDATE",
        "eventCreatedOn": %d
      }
      """;
  private static final String INDEX_CHANGE_UPDATE_JSON =
      """
      {
        "projectName": "test/project",
        "id": 1,
        "batchMode": false,
        "targetSha": "%s",
        "metaSha": "%s",
        "type": "INDEX_CHANGE_UPDATE",
        "eventCreatedOn": %d
      }
      """;
  private static final String INDEX_CHANGE_UPDATE_WITHOUT_TARGET_SHA_JSON =
      """
      {
        "projectName": "test/project",
        "id": 1,
        "batchMode": false,
        "metaSha": "%s",
        "type": "INDEX_CHANGE_UPDATE",
        "eventCreatedOn": %d
      }
      """;
  private static final String INDEX_CHANGE_UPDATE_BATCH_JSON =
      """
      {
        "projectName": "test/project",
        "id": 1,
        "batchMode": true,
        "targetSha": "%s",
        "metaSha": "%s",
        "type": "INDEX_CHANGE_UPDATE_BATCH",
        "eventCreatedOn": %d
      }
      """;
  private static final String DELETE_CHANGE_JSON =
      """
      {
        "projectName": "test/project",
        "id": 1,
        "batchMode": false,
        "type": "INDEX_CHANGE_DELETION",
        "eventCreatedOn": %d
      }
      """;
  private static final String DELETE_ALL_CHANGES_JSON =
      """
      {
        "projectName": "test/project",
        "type": "INDEX_CHANGE_DELETION_ALL_OF_PROJECT",
        "eventCreatedOn": %d
      }
      """;
  private static final String INDEX_GROUP_JSON =
      """
      {
        "uuid": "%s",
        "type": "INDEX_GROUP_UPDATE",
        "eventCreatedOn": %d
      }
      """;
  private static final String INDEX_PROJECT_JSON =
      """
      {
        "projectName": "test/project",
        "type": "INDEX_PROJECT_UPDATE",
        "eventCreatedOn": %d
      }
      """;
  private static final String EVENT_SENT_JSON =
      """
      {
        "event": {
          "type": "project-created",
          "eventCreatedOn": %d,
          "projectName": "test/project",
          "headName": "refs/heads/master"
        },
        "type": "EVENT_SENT",
        "eventCreatedOn": %d
      }
      """;
  private static final String ADD_TO_PROJECT_LIST_JSON =
      """
      {
        "projectName": "test/project",
        "type": "PROJECT_LIST_ADDITION",
        "eventCreatedOn": %d
      }
      """;
  private static final String REMOVE_FROM_PROJECT_LIST_JSON =
      """
      {
        "projectName": "test/project",
        "type": "PROJECT_LIST_DELETION",
        "eventCreatedOn": %d
      }
      """;

  private final Gson gson =
      new ForwarderCommandsModule().buildCommandsGson(new EventGsonProvider().get());
  private final List<String> sentMessages = new ArrayList<>();

  private final ForwardedIndexAccountHandler indexAccountHandler =
      mock(ForwardedIndexAccountHandler.class);
  private final ForwardedIndexChangeHandler indexChangeHandler =
      mock(ForwardedIndexChangeHandler.class);
  private final ForwardedIndexBatchChangeHandler indexBatchChangeHandler =
      mock(ForwardedIndexBatchChangeHandler.class);
  private final ForwardedIndexGroupHandler indexGroupHandler =
      mock(ForwardedIndexGroupHandler.class);
  private final ForwardedIndexProjectHandler indexProjectHandler =
      mock(ForwardedIndexProjectHandler.class);
  private final ForwardedCacheEvictionHandler cacheEvictionHandler =
      mock(ForwardedCacheEvictionHandler.class);
  private final ForwardedEventHandler eventHandler = mock(ForwardedEventHandler.class);
  private final ForwardedProjectListUpdateHandler projectListUpdateHandler =
      mock(ForwardedProjectListUpdateHandler.class);

  private JGroupsForwarder forwarder;
  private JGroupsMessageProcessor receiver;
  private Instant testStartedAt;

  @Before
  public void setUp() throws Exception {
    forwarder = createForwarder();
    receiver = createReceiver();
    testStartedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
  }

  @Test
  public void sendIndexAccountMessage() throws Exception {
    forwarder.indexAccount(ACCOUNT_ID).get();

    assertSentMessage(INDEX_ACCOUNT_JSON.formatted(testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendIndexChangeMessage() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEvent(TARGET_SHA)).get();

    assertSentMessage(
        INDEX_CHANGE_UPDATE_JSON.formatted(TARGET_SHA, META_SHA, testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendIndexChangeWithoutTargetShaMessage() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEvent(null)).get();

    assertSentMessage(
        INDEX_CHANGE_UPDATE_WITHOUT_TARGET_SHA_JSON.formatted(
            META_SHA, testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendBatchIndexChangeMessage() throws Exception {
    forwarder.batchIndexChange(PROJECT, CHANGE_ID, changeIndexEvent(TARGET_SHA)).get();

    assertSentMessage(
        INDEX_CHANGE_UPDATE_BATCH_JSON.formatted(
            TARGET_SHA, META_SHA, testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendDeleteChangeMessage() throws Exception {
    forwarder.deleteChangeFromIndex(PROJECT, CHANGE_ID).get();

    assertSentMessage(DELETE_CHANGE_JSON.formatted(testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendDeleteAllChangesMessage() throws Exception {
    forwarder.deleteAllChangesForProject(PROJECT).get();

    assertSentMessage(DELETE_ALL_CHANGES_JSON.formatted(testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendIndexGroupMessage() throws Exception {
    forwarder.indexGroup(GROUP_UUID).get();

    assertSentMessage(INDEX_GROUP_JSON.formatted(GROUP_UUID, testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendIndexProjectMessage() throws Exception {
    forwarder.indexProject(PROJECT).get();

    assertSentMessage(INDEX_PROJECT_JSON.formatted(testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendEventMessage() throws Exception {
    forwarder.send(projectCreatedEvent()).get();

    String expectedJson =
        EVENT_SENT_JSON.formatted(
            testStartedAt.getEpochSecond(),
            testStartedAt.truncatedTo(ChronoUnit.SECONDS).toEpochMilli());
    assertThat(parse(onlySentMessage())).isEqualTo(parse(expectedJson));
  }

  @Test
  public void sendAddToProjectListMessage() throws Exception {
    forwarder.addToProjectList(PROJECT).get();

    assertSentMessage(ADD_TO_PROJECT_LIST_JSON.formatted(testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendRemoveFromProjectListMessage() throws Exception {
    forwarder.removeFromProjectList(PROJECT).get();

    assertSentMessage(REMOVE_FROM_PROJECT_LIST_JSON.formatted(testStartedAt.toEpochMilli()));
  }

  @Test
  public void sendCacheEvictionMessages() throws Exception {
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      sentMessages.clear();

      forwarder.evict(cacheCase.forwardedName(), cacheCase.key()).get();

      JsonObject message = parse(onlySentMessage()).getAsJsonObject();
      assertThat(message.keySet())
          .containsExactly("cacheName", "keyJson", "type", "eventCreatedOn");
      assertThat(message.get("type").getAsString()).isEqualTo("CACHE_EVICTION");
      assertThat(message.get("cacheName").getAsString()).isEqualTo(cacheCase.forwardedName());
      assertWithKeyJson(cacheCase, message.get("keyJson").getAsString());
    }
  }

  @Test
  public void receiveIndexAccountMessage() throws Exception {
    receive(INDEX_ACCOUNT_JSON.formatted(testStartedAt.toEpochMilli()));

    verify(indexAccountHandler).index(Account.id(ACCOUNT_ID));
  }

  @Test
  public void receiveIndexChangeMessage() throws Exception {
    receive(INDEX_CHANGE_UPDATE_JSON.formatted(TARGET_SHA, META_SHA, testStartedAt.toEpochMilli()));

    verify(indexChangeHandler)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent(TARGET_SHA));
  }

  @Test
  public void receiveIndexChangeWithoutTargetShaMessage() throws Exception {
    receive(
        INDEX_CHANGE_UPDATE_WITHOUT_TARGET_SHA_JSON.formatted(
            META_SHA, testStartedAt.toEpochMilli()));

    verify(indexChangeHandler)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent(null));
  }

  @Test
  public void receiveBatchIndexChangeMessage() throws Exception {
    receive(
        INDEX_CHANGE_UPDATE_BATCH_JSON.formatted(
            TARGET_SHA, META_SHA, testStartedAt.toEpochMilli()));

    verify(indexBatchChangeHandler)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent(TARGET_SHA));
  }

  @Test
  public void receiveDeleteChangeMessage() throws Exception {
    receive(DELETE_CHANGE_JSON.formatted(testStartedAt.toEpochMilli()));

    verify(indexChangeHandler).delete(Project.nameKey(PROJECT), Change.id(CHANGE_ID));
  }

  @Test
  public void receiveDeleteAllChangesMessage() throws Exception {
    receive(DELETE_ALL_CHANGES_JSON.formatted(testStartedAt.toEpochMilli()));

    verify(indexChangeHandler).deleteAllForProject(Project.nameKey(PROJECT));
  }

  @Test
  public void receiveIndexGroupMessage() throws Exception {
    receive(INDEX_GROUP_JSON.formatted(GROUP_UUID, testStartedAt.toEpochMilli()));

    verify(indexGroupHandler).index(AccountGroup.uuid(GROUP_UUID));
  }

  @Test
  public void receiveIndexProjectMessage() throws Exception {
    receive(INDEX_PROJECT_JSON.formatted(testStartedAt.toEpochMilli()));

    verify(indexProjectHandler).index(Project.nameKey(PROJECT));
  }

  @Test
  public void receiveEventMessage() throws Exception {
    receive(
        EVENT_SENT_JSON.formatted(
            testStartedAt.getEpochSecond(),
            testStartedAt.truncatedTo(ChronoUnit.SECONDS).toEpochMilli()));

    ArgumentCaptor<Event> dispatched = ArgumentCaptor.forClass(Event.class);
    verify(eventHandler).dispatch(dispatched.capture());
    assertThat(dispatched.getValue()).isInstanceOf(ProjectCreatedEvent.class);
    ProjectCreatedEvent received = (ProjectCreatedEvent) dispatched.getValue();
    assertThat(received.projectName).isEqualTo(PROJECT);
    assertThat(received.headName).isEqualTo("refs/heads/master");
    assertThat(received.eventCreatedOn).isEqualTo(testStartedAt.getEpochSecond());
  }

  @Test
  public void receiveAddToProjectListMessage() throws Exception {
    receive(ADD_TO_PROJECT_LIST_JSON.formatted(testStartedAt.toEpochMilli()));

    verify(projectListUpdateHandler).update(PROJECT, false);
  }

  @Test
  public void receiveRemoveFromProjectListMessage() throws Exception {
    receive(REMOVE_FROM_PROJECT_LIST_JSON.formatted(testStartedAt.toEpochMilli()));

    verify(projectListUpdateHandler).update(PROJECT, true);
  }

  /**
   * The cache key is untyped in the message: the receiver has to rebuild a key of exactly the type
   * the cache uses, otherwise the eviction silently does nothing.
   */
  @Test
  public void receiveCacheEvictionMessages() throws Exception {
    List<CacheKeyCase> cases = CacheKeyCase.all();

    for (CacheKeyCase cacheCase : cases) {
      JsonObject message = new JsonObject();
      message.addProperty("cacheName", cacheCase.forwardedName());
      message.addProperty("keyJson", cacheCase.jgroupsKeyJson());
      message.addProperty("type", "CACHE_EVICTION");
      message.addProperty("eventCreatedOn", testStartedAt.toEpochMilli());
      receive(message.toString());
    }

    ArgumentCaptor<CacheEntry> evicted = ArgumentCaptor.forClass(CacheEntry.class);
    verify(cacheEvictionHandler, times(cases.size())).evict(evicted.capture());
    assertThat(evicted.getAllValues())
        .containsExactlyElementsIn(cases.stream().map(CacheKeyCase::expectedEntry).toList())
        .inOrder();
  }

  private void assertWithKeyJson(CacheKeyCase cacheCase, String actualKeyJson) {
    assertWithMessage(cacheCase.toString())
        .that(parse(actualKeyJson))
        .isEqualTo(parse(cacheCase.jgroupsKeyJson()));
  }

  private void assertSentMessage(String expectedJson) {
    JsonObject actual = parse(onlySentMessage()).getAsJsonObject();
    JsonElement createdOn = actual.remove("eventCreatedOn");
    assertThat(createdOn).isNotNull();
    assertThat(createdOn.getAsLong()).isAtLeast(testStartedAt.toEpochMilli());
    assertThat(createdOn.getAsLong()).isAtMost(Instant.now().toEpochMilli());

    JsonObject expected = parse(expectedJson).getAsJsonObject();
    expected.remove("eventCreatedOn");
    assertThat(actual).isEqualTo(expected);
  }

  private void receive(String message) {
    assertThat(receiver.handle(new ObjectMessage(null, message))).isEqualTo(true);
  }

  private String onlySentMessage() {
    assertThat(sentMessages).hasSize(1);
    return sentMessages.getFirst();
  }

  private ChangeIndexEvent changeIndexEvent(String targetSha) {
    return new ChangeIndexEvent(testStartedAt, targetSha, META_SHA);
  }

  private ProjectCreatedEvent projectCreatedEvent() {
    ProjectCreatedEvent event = new ProjectCreatedEvent();
    event.projectName = PROJECT;
    event.headName = "refs/heads/master";
    event.eventCreatedOn = testStartedAt.getEpochSecond();
    return event;
  }

  private static JsonElement parse(String json) {
    return JsonParser.parseString(json);
  }

  private JGroupsForwarder createForwarder() throws Exception {
    Configuration cfg = mock(Configuration.class, RETURNS_DEEP_STUBS);
    when(cfg.jgroups().maxTries()).thenReturn(1);
    when(cfg.jgroups().retryInterval()).thenReturn(Duration.ofMillis(1));
    when(cfg.jgroups().threadPoolSize()).thenReturn(2);
    when(cfg.jgroups().timeout()).thenReturn(Duration.ofSeconds(1));

    MessageDispatcher dispatcher = mock(MessageDispatcher.class, RETURNS_DEEP_STUBS);
    when(dispatcher.getChannel().getView().size()).thenReturn(2);
    when(dispatcher.getChannel().getView().getMembers()).thenReturn(List.of(LOCAL, PEER));
    when(dispatcher.castMessage(any(), any(), any()))
        .thenAnswer(
            invocation -> {
              Message message = invocation.getArgument(1);
              sentMessages.add((String) message.getObject());
              return new RspList<>(Map.of(PEER, new Rsp<>(true)));
            });

    WorkQueue workQueue = mock(WorkQueue.class);
    when(workQueue.createQueue(2, "JGroupsForwarder"))
        .thenReturn(new ScheduledThreadPoolExecutor(2));
    ForwarderMetricsRegistry metricsRegistry = mock(ForwarderMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ForwarderMetrics.class));

    return new JGroupsForwarder(
        dispatcher, cfg, gson, new FailsafeExecutorProvider(cfg, workQueue).get(), metricsRegistry);
  }

  private JGroupsMessageProcessor createReceiver() throws Exception {
    when(indexAccountHandler.index(any())).thenReturn(done());
    when(indexChangeHandler.index(any(), any(), any())).thenReturn(done());
    when(indexChangeHandler.delete(any(), any())).thenReturn(done());
    when(indexChangeHandler.deleteAllForProject(any())).thenReturn(done());
    when(indexBatchChangeHandler.index(any(), any(), any())).thenReturn(done());
    when(indexGroupHandler.index(any())).thenReturn(done());
    when(indexProjectHandler.index(any())).thenReturn(done());
    ProcessorMetricsRegistry metricsRegistry = mock(ProcessorMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ProcessorMetrics.class));

    return new JGroupsMessageProcessor(
        gson,
        new CommandProcessorImpl(
            indexChangeHandler,
            indexBatchChangeHandler,
            indexAccountHandler,
            indexGroupHandler,
            indexProjectHandler,
            cacheEvictionHandler,
            g -> new CacheKeyJsonParser(cacheDefinitions(), g),
            gson,
            eventHandler,
            projectListUpdateHandler,
            metricsRegistry));
  }

  private static CompletableFuture<Boolean> done() {
    return CompletableFuture.completedFuture(true);
  }
}
