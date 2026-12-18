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

package com.ericsson.gerrit.plugins.highavailability.forwarder.rest;

import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireAssertions.assertJsonEquals;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.CHANGE_ID;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.CHANGE_INDEX_EVENT_REST_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.CHANGE_INDEX_EVENT_WITHOUT_TARGET_SHA_REST_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PROJECT;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PROJECT_CREATED_EVENT_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.changeIndexEvent;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.changeIndexEventWithoutTargetSha;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.projectCreatedEvent;
import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.HttpResponseHandler.HttpResult;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheKeyCase;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfo;
import com.google.common.collect.ImmutableSet;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gson.Gson;
import com.google.inject.Provider;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.mockito.Answers;

/**
 * Pins the JSON payload which {@link RestForwarder} sends to the other node. The expected payloads
 * are spelled out on purpose: a changed payload breaks the communication with nodes running another
 * version of the plugin.
 *
 * <p>The forwarder is built with the {@code RestGson} as it is built in production.
 */
public class RestForwarderPayloadTest {
  private final List<String> postedPayloads = new ArrayList<>();
  private RestForwarder forwarder;

  @SuppressWarnings("unchecked")
  @Before
  public void setUp() throws Exception {
    HttpSession httpSession = mock(HttpSession.class);
    when(httpSession.post(anyString(), any(), any()))
        .thenAnswer(
            invocation -> {
              postedPayloads.add(invocation.getArgument(1));
              return new HttpResult(true, "");
            });

    Configuration cfg = mock(Configuration.class, Answers.RETURNS_DEEP_STUBS);
    when(cfg.http().maxTries()).thenReturn(1);
    when(cfg.http().retryInterval()).thenReturn(Duration.ofMillis(1));
    when(cfg.http().threadPoolSize()).thenReturn(2);
    Provider<Set<PeerInfo>> peers = mock(Provider.class);
    when(peers.get()).thenReturn(ImmutableSet.of(new PeerInfo("http://fake.com")));
    ForwarderMetricsRegistry metricsRegistry = mock(ForwarderMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ForwarderMetrics.class));

    Gson restGson = RestForwarderModule.buildRestGson(new EventGsonProvider().get());
    forwarder =
        new RestForwarder(
            httpSession,
            "high-availability",
            cfg,
            peers,
            restGson,
            new FailsafeExecutorProvider(cfg).get(),
            metricsRegistry);
  }

  @Test
  public void indexChange() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertJsonEquals(onlyPayload(), CHANGE_INDEX_EVENT_REST_JSON);
  }

  @Test
  public void indexChangeWithoutTargetSha() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEventWithoutTargetSha()).get();

    assertJsonEquals(onlyPayload(), CHANGE_INDEX_EVENT_WITHOUT_TARGET_SHA_REST_JSON);
  }

  @Test
  public void batchIndexChange() throws Exception {
    forwarder.batchIndexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertJsonEquals(onlyPayload(), CHANGE_INDEX_EVENT_REST_JSON);
  }

  @Test
  public void sendEvent() throws Exception {
    forwarder.send(projectCreatedEvent()).get();

    assertJsonEquals(onlyPayload(), PROJECT_CREATED_EVENT_JSON);
  }

  @Test
  public void evictCacheKeys() throws Exception {
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      postedPayloads.clear();

      forwarder.evict(cacheCase.cacheName(), cacheCase.key()).get();

      assertThat(postedPayloads).hasSize(1);
      assertJsonEquals(cacheCase.toString(), postedPayloads.get(0), cacheCase.restKeyJson());
    }
  }

  private String onlyPayload() {
    assertThat(postedPayloads).hasSize(1);
    return postedPayloads.get(0);
  }
}
