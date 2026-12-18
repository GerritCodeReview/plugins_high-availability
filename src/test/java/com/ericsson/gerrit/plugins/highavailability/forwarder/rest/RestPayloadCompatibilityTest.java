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

import static com.google.common.truth.Truth.assertThat;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.HttpResponseHandler.HttpResult;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheKeyCase;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfo;
import com.google.common.collect.ImmutableSet;
import com.google.common.net.MediaType;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.extensions.registration.PrivateInternals_DynamicMapImpl;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.server.cache.CacheDef;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gerrit.server.events.ProjectCreatedEvent;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.inject.Provider;
import com.google.inject.TypeLiteral;
import com.google.inject.util.Providers;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

/**
 * Pins the bodies of the REST requests between the nodes. Nodes of a cluster are not updated all at
 * once, so a node must understand the bodies which a node of the previous version sends, and must
 * send bodies which a node of the previous version understands.
 *
 * <p>The sending tests compare the body which {@link RestForwarder} sends with the expected JSON.
 * The receiving tests feed the same JSON to the servlets and verify with which arguments the
 * handlers are called. Both are built with the Gson of production. The JSON constants must not
 * change without a plan for the upgrade of a cluster.
 */
public class RestPayloadCompatibilityTest {
  private static final String PROJECT = "test/project";
  private static final String PROJECT_URL_ENCODED = "test%2Fproject";
  private static final int CHANGE_ID = 1;
  private static final String TARGET_SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";
  private static final String META_SHA = "0123456789012345678901234567890123456789";
  private static final Instant INDEX_EVENT_CREATED_ON = Instant.ofEpochMilli(1_700_000_000_123L);

  private static final String CHANGE_INDEX_EVENT_JSON =
      "{'eventCreatedOn':1700000000123,'targetSha':'"
          + TARGET_SHA
          + "','metaSha':'"
          + META_SHA
          + "'}";
  private static final String PROJECT_CREATED_EVENT_JSON =
      "{'type':'project-created','eventCreatedOn':1700000000,"
          + "'projectName':'test/project','headName':'refs/heads/master'}";

  private final Gson gson = RestForwarderModule.buildRestGson(new EventGsonProvider().get());
  private final ProcessorMetricsRegistry processorMetrics = mock(ProcessorMetricsRegistry.class);
  private final List<String> postedBodies = new ArrayList<>();
  private RestForwarder forwarder;

  @SuppressWarnings("unchecked")
  @Before
  public void setUp() throws Exception {
    HttpSession httpSession = mock(HttpSession.class);
    when(httpSession.post(anyString(), any(), any()))
        .thenAnswer(
            invocation -> {
              postedBodies.add(invocation.getArgument(1));
              return new HttpResult(true, "");
            });
    Configuration cfg = mock(Configuration.class, RETURNS_DEEP_STUBS);
    when(cfg.http().maxTries()).thenReturn(1);
    when(cfg.http().retryInterval()).thenReturn(Duration.ofMillis(1));
    when(cfg.http().threadPoolSize()).thenReturn(2);
    Provider<Set<PeerInfo>> peers = mock(Provider.class);
    when(peers.get()).thenReturn(ImmutableSet.of(new PeerInfo("http://peer.example.com")));
    ForwarderMetricsRegistry forwarderMetrics = mock(ForwarderMetricsRegistry.class);
    when(forwarderMetrics.get(any())).thenReturn(mock(ForwarderMetrics.class));
    forwarder =
        new RestForwarder(
            httpSession,
            "high-availability",
            cfg,
            peers,
            gson,
            new FailsafeExecutorProvider(cfg).get(),
            forwarderMetrics);

    when(processorMetrics.get(any())).thenReturn(mock(ProcessorMetrics.class));
  }

  @Test
  public void sendIndexChangeBody() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertThat(parse(onlyPostedBody())).isEqualTo(parse(CHANGE_INDEX_EVENT_JSON));
  }

  @Test
  public void sendBatchIndexChangeBody() throws Exception {
    forwarder.batchIndexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertThat(parse(onlyPostedBody())).isEqualTo(parse(CHANGE_INDEX_EVENT_JSON));
  }

  @Test
  public void sendEventBody() throws Exception {
    forwarder.send(projectCreatedEvent()).get();

    assertThat(parse(onlyPostedBody())).isEqualTo(parse(PROJECT_CREATED_EVENT_JSON));
  }

  @Test
  public void sendCacheKeyBodies() throws Exception {
    List<JsonElement> expected = new ArrayList<>();
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      forwarder.evict(cacheCase.forwardedName(), cacheCase.key()).get();
      expected.add(parse(cacheCase.restKeyJson()));
    }

    assertThat(postedBodies.stream().map(RestPayloadCompatibilityTest::parse).toList())
        .containsExactlyElementsIn(expected)
        .inOrder();
  }

  @Test
  public void receiveIndexChangeBody() throws Exception {
    ForwardedIndexChangeHandler handler = mock(ForwardedIndexChangeHandler.class);
    HttpServlet servlet =
        new IndexChangeRestApiServlet(handler, new ChangeIndexEventParser(gson), processorMetrics);

    post(
        servlet,
        "/index/change/" + PROJECT_URL_ENCODED + "~" + CHANGE_ID,
        null,
        CHANGE_INDEX_EVENT_JSON);

    verify(handler).index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent());
  }

  @Test
  public void receiveBatchIndexChangeBody() throws Exception {
    ForwardedIndexBatchChangeHandler handler = mock(ForwardedIndexBatchChangeHandler.class);
    HttpServlet servlet =
        new IndexBatchChangeRestApiServlet(
            handler, new ChangeIndexEventParser(gson), processorMetrics);

    post(
        servlet,
        "/index/change/batch/" + PROJECT_URL_ENCODED + "~" + CHANGE_ID,
        null,
        CHANGE_INDEX_EVENT_JSON);

    verify(handler).index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent());
  }

  @Test
  public void receiveEventBody() throws Exception {
    ForwardedEventHandler handler = mock(ForwardedEventHandler.class);
    HttpServlet servlet = new EventRestApiServlet(handler, gson, processorMetrics);

    post(servlet, "/event/project-created", null, PROJECT_CREATED_EVENT_JSON);

    ArgumentCaptor<Event> dispatched = ArgumentCaptor.forClass(Event.class);
    verify(handler).dispatch(dispatched.capture());
    assertThat(dispatched.getValue()).isInstanceOf(ProjectCreatedEvent.class);
    ProjectCreatedEvent received = (ProjectCreatedEvent) dispatched.getValue();
    assertThat(received.projectName).isEqualTo(PROJECT);
    assertThat(received.headName).isEqualTo("refs/heads/master");
    assertThat(received.eventCreatedOn).isEqualTo(1_700_000_000L);
  }

  /**
   * The cache key is untyped in the body: the servlet has to rebuild a key of exactly the type the
   * cache uses, otherwise the eviction silently does nothing.
   */
  @Test
  public void receiveCacheKeyBodies() throws Exception {
    ForwardedCacheEvictionHandler handler = mock(ForwardedCacheEvictionHandler.class);
    HttpServlet servlet =
        new CacheRestApiServlet(
            handler,
            g -> {
              try {
                return new CacheKeyJsonParser(cacheDefinitions(), g);
              } catch (IOException e) {
                throw new RuntimeException(e);
              }
            },
            gson,
            processorMetrics);
    List<CacheKeyCase> cases = CacheKeyCase.all();

    for (CacheKeyCase cacheCase : cases) {
      post(
          servlet,
          "/cache/" + cacheCase.forwardedName(),
          "/" + cacheCase.forwardedName(),
          cacheCase.restKeyJson());
    }

    ArgumentCaptor<CacheEntry> evicted = ArgumentCaptor.forClass(CacheEntry.class);
    verify(handler, times(cases.size())).evict(evicted.capture());
    assertThat(evicted.getAllValues())
        .containsExactlyElementsIn(cases.stream().map(CacheKeyCase::expectedEntry).toList())
        .inOrder();
  }

  private void post(
      HttpServlet servlet, String requestUri, String pathInfo, String singleQuotedBody)
      throws Exception {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getMethod()).thenReturn("POST");
    when(request.getRequestURI()).thenReturn(requestUri);
    when(request.getPathInfo()).thenReturn(pathInfo);
    when(request.getContentType()).thenReturn(MediaType.JSON_UTF_8.toString());
    when(request.getReader())
        .thenReturn(new BufferedReader(new StringReader(singleQuotedBody.replace('\'', '"'))));
    HttpServletResponse response = mock(HttpServletResponse.class);

    servlet.service(request, response);

    verify(response, never()).sendError(anyInt());
    verify(response, never()).sendError(anyInt(), anyString());
    verify(response).setStatus(SC_NO_CONTENT);
  }

  private String onlyPostedBody() {
    assertThat(postedBodies).hasSize(1);
    return postedBodies.get(0);
  }

  private static ChangeIndexEvent changeIndexEvent() {
    return new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
  }

  private static ProjectCreatedEvent projectCreatedEvent() {
    ProjectCreatedEvent event = new ProjectCreatedEvent();
    event.projectName = PROJECT;
    event.headName = "refs/heads/master";
    event.eventCreatedOn = 1_700_000_000L;
    return event;
  }

  private static JsonElement parse(String singleQuotedJson) {
    return JsonParser.parseString(singleQuotedJson.replace('\'', '"'));
  }

  @SuppressWarnings("unchecked")
  private static DynamicMap<CacheDef<?, ?>> cacheDefinitions() throws IOException {
    PrivateInternals_DynamicMapImpl<CacheDef<?, ?>> cacheDefs =
        (PrivateInternals_DynamicMapImpl<CacheDef<?, ?>>) DynamicMap.<CacheDef<?, ?>>emptyMap();
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      CacheDef<?, ?> cacheDef = mock(CacheDef.class);
      when(cacheDef.name()).thenReturn(cacheCase.name());
      when(cacheDef.keyType()).thenAnswer(_ -> TypeLiteral.get(cacheCase.keyType()));
      RegistrationHandle unused =
          cacheDefs.put(cacheCase.pluginName(), cacheCase.name(), Providers.of(cacheDef));
    }
    return cacheDefs;
  }
}
