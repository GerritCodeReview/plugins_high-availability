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

import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireAssertions.assertJsonEquals;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireAssertions.assertJsonEqualsIgnoringTimestamp;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.ACCOUNT_ID;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.ADD_TO_PROJECT_LIST_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.CHANGE_ID;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.DELETE_ALL_CHANGES_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.DELETE_CHANGE_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.EVENT_SENT_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.GROUP_UUID;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.INDEX_ACCOUNT_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.INDEX_CHANGE_UPDATE_BATCH_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.INDEX_CHANGE_UPDATE_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.INDEX_CHANGE_UPDATE_WITHOUT_TARGET_SHA_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.INDEX_GROUP_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.INDEX_PROJECT_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PROJECT;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.REMOVE_FROM_PROJECT_LIST_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.changeIndexEvent;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.changeIndexEventWithoutTargetSha;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.projectCreatedEvent;
import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.ForwarderCommandsModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheKeyCase;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gerrit.server.git.WorkQueue;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import org.jgroups.Address;
import org.jgroups.Message;
import org.jgroups.blocks.MessageDispatcher;
import org.jgroups.util.Rsp;
import org.jgroups.util.RspList;
import org.jgroups.util.UUID;
import org.junit.Before;
import org.junit.Test;

/**
 * Pins the JSON message which {@link JGroupsForwarder} casts to the other nodes. The expected
 * messages are spelled out on purpose: a renamed field or a changed value breaks the communication
 * with nodes running another version of the plugin.
 *
 * <p>The forwarder is built with the {@code CommandsGson} as it is built in production.
 */
public class JGroupsForwarderPayloadTest {
  private static final Address LOCAL = new UUID(1, 1);
  private static final Address PEER = new UUID(2, 2);

  private final List<String> sentMessages = new ArrayList<>();
  private JGroupsForwarder forwarder;
  private Instant testStartedAt;

  @Before
  public void setUp() throws Exception {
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

    forwarder =
        new JGroupsForwarder(
            dispatcher,
            cfg,
            new ForwarderCommandsModule().buildCommandsGson(new EventGsonProvider().get()),
            new FailsafeExecutorProvider(cfg, workQueue).get(),
            metricsRegistry);
    testStartedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
  }

  @Test
  public void indexAccount() throws Exception {
    forwarder.indexAccount(ACCOUNT_ID).get();

    assertMessageCreatedNow(onlyMessage(), INDEX_ACCOUNT_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void indexChange() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertJsonEquals(onlyMessage(), INDEX_CHANGE_UPDATE_JGROUPS_JSON);
  }

  @Test
  public void indexChangeWithoutTargetSha() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEventWithoutTargetSha()).get();

    assertJsonEquals(onlyMessage(), INDEX_CHANGE_UPDATE_WITHOUT_TARGET_SHA_JGROUPS_JSON);
  }

  @Test
  public void batchIndexChange() throws Exception {
    forwarder.batchIndexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertJsonEquals(onlyMessage(), INDEX_CHANGE_UPDATE_BATCH_JGROUPS_JSON);
  }

  @Test
  public void deleteChangeFromIndex() throws Exception {
    forwarder.deleteChangeFromIndex(PROJECT, CHANGE_ID).get();

    assertMessageCreatedNow(onlyMessage(), DELETE_CHANGE_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void deleteAllChangesForProject() throws Exception {
    forwarder.deleteAllChangesForProject(PROJECT).get();

    assertMessageCreatedNow(
        onlyMessage(), DELETE_ALL_CHANGES_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void indexGroup() throws Exception {
    forwarder.indexGroup(GROUP_UUID).get();

    assertMessageCreatedNow(onlyMessage(), INDEX_GROUP_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void indexProject() throws Exception {
    forwarder.indexProject(PROJECT).get();

    assertMessageCreatedNow(onlyMessage(), INDEX_PROJECT_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void sendEvent() throws Exception {
    forwarder.send(projectCreatedEvent()).get();

    assertJsonEquals(onlyMessage(), EVENT_SENT_JGROUPS_JSON);
  }

  @Test
  public void addToProjectList() throws Exception {
    forwarder.addToProjectList(PROJECT).get();

    assertMessageCreatedNow(
        onlyMessage(), ADD_TO_PROJECT_LIST_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void removeFromProjectList() throws Exception {
    forwarder.removeFromProjectList(PROJECT).get();

    assertMessageCreatedNow(
        onlyMessage(), REMOVE_FROM_PROJECT_LIST_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON);
  }

  @Test
  public void evictCacheKeys() throws Exception {
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      sentMessages.clear();

      forwarder.evict(cacheCase.cacheName(), cacheCase.key()).get();

      JsonObject message = JsonParser.parseString(onlyMessage()).getAsJsonObject();
      assertThat(message.keySet())
          .containsExactly("type", "eventCreatedOn", "cacheName", "keyJson");
      assertThat(message.get("type").getAsString()).isEqualTo("CACHE_EVICTION");
      assertThat(message.get("cacheName").getAsString()).isEqualTo(cacheCase.cacheName());
      assertJsonEquals(
          cacheCase.toString(), message.get("keyJson").getAsString(), cacheCase.jgroupsKeyJson());
    }
  }

  private String onlyMessage() {
    assertThat(sentMessages).hasSize(1);
    return sentMessages.get(0);
  }

  private void assertMessageCreatedNow(String message, String expectedJsonWithoutTimestamp) {
    assertJsonEqualsIgnoringTimestamp(
        message, expectedJsonWithoutTimestamp, "eventCreatedOn", testStartedAt, Instant.now());
  }
}
