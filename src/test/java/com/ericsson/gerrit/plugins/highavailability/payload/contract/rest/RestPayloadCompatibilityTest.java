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

package com.ericsson.gerrit.plugins.highavailability.payload.contract.rest;

import static com.google.common.truth.Truth.assertThat;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.FailsafeExecutorProvider;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.HttpResponseHandler.HttpResult;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.HttpSession;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.RestForwarder;
import com.ericsson.gerrit.plugins.highavailability.index.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfo;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.CacheRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.ChangeIndexEventParser;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.EventRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.IndexAccountRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.IndexBatchChangeRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.IndexChangeRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.IndexGroupRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.IndexProjectRestApiServlet;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.ProjectListApiServlet;
import com.ericsson.gerrit.plugins.highavailability.testing.AbstractProcessorTest;
import com.ericsson.gerrit.plugins.highavailability.testing.CacheKeyCase;
import com.google.common.collect.ImmutableSet;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.ProjectCreatedEvent;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.inject.Provider;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.http.HttpEntity;
import org.apache.http.client.ResponseHandler;
import org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.MockitoJUnitRunner;

/**
 * Pins the methods, URLs, headers and bodies of the REST requests between the nodes. Nodes of a
 * cluster are not updated all at once, so a node must understand the requests which a node of the
 * previous version sends, and must send requests which a node of the previous version understands.
 *
 * <p>The sending tests capture requests from {@link RestForwarder} through the production {@link
 * HttpSession}. The receiving tests feed the pinned requests to the servlets and verify handler
 * arguments and timestamp-header parsing. Both use the Gson of production. The request fixtures
 * must not change without a plan for the upgrade of a cluster.
 */
@RunWith(MockitoJUnitRunner.class)
public class RestPayloadCompatibilityTest extends AbstractProcessorTest {
  private static final String PROJECT = "test/project";
  private static final int CHANGE_ID = 1;
  private static final int ACCOUNT_ID = 2;
  private static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";
  private static final String PEER_PLUGIN_URL = "http://peer.example.com/plugins/high-availability";
  private static final String TARGET_SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";
  private static final String META_SHA = "0123456789012345678901234567890123456789";
  private static final String PEER_URL = "http://peer.example.com";
  private static final String PLUGIN_NAME = "high-availability";
  private static final String HEAD_REF = "refs/heads/master";
  private static final String POST_METHOD = "POST";
  private static final String DELETE_METHOD = "DELETE";
  private static final String EVENT_CREATED_ON_HEADER = "Event-Created-On";
  private static final String CONTENT_TYPE_HEADER = "Content-Type";
  private static final String JSON_CONTENT_TYPE = "application/json; charset=utf-8";
  private static final String INDEX_ACCOUNT_PATH = "/index/account/2";
  private static final String INDEX_GROUP_PATH = "/index/group/" + GROUP_UUID;
  private static final String INDEX_PROJECT_PATH = "/index/project/test%2Fproject";
  private static final String INDEX_CHANGE_PATH = "/index/change/test%2Fproject~1";
  private static final String INDEX_BATCH_CHANGE_PATH = "/index/change/batch/test%2Fproject~1";
  private static final String DELETE_ALL_CHANGES_PATH = "/index/change/test%2Fproject~0";
  private static final String PROJECT_LIST_PATH = "/cache/project_list/test%2Fproject";
  private static final String PROJECT_CREATED_EVENT_PATH = "/event/project-created";
  private static final String CACHE_PATH = "/cache/%s";
  private static final String CACHE_PATH_INFO = "/%s";

  private static final String CHANGE_INDEX_EVENT_JSON =
      """
      {
        "eventCreatedOn": %d,
        "targetSha": "%s",
        "metaSha": "%s"
      }
      """;
  private static final String PROJECT_CREATED_EVENT_JSON =
      """
      {
        "type": "project-created",
        "eventCreatedOn": %d,
        "projectName": "test/project",
        "headName": "refs/heads/master"
      }
      """;

  private final List<HttpUriRequest> sentRequests = new ArrayList<>();
  private RestForwarder forwarder;
  private Instant testStartedAt;

  @SuppressWarnings("unchecked")
  @Before
  public void setUp() throws Exception {
    CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
    when(httpClient.execute(any(HttpUriRequest.class), any(ResponseHandler.class)))
        .thenAnswer(
            invocation -> {
              HttpUriRequest request = invocation.getArgument(0);
              sentRequests.add(request);
              return new HttpResult(true, "");
            });
    HttpSession httpSession = new HttpSession(httpClient);
    Configuration cfg = mock(Configuration.class, RETURNS_DEEP_STUBS);
    when(cfg.http().maxTries()).thenReturn(1);
    when(cfg.http().retryInterval()).thenReturn(Duration.ofMillis(1));
    when(cfg.http().threadPoolSize()).thenReturn(2);
    Provider<Set<PeerInfo>> peers = mock(Provider.class);
    when(peers.get()).thenReturn(ImmutableSet.of(new PeerInfo(PEER_URL, true, true)));
    ForwarderMetricsRegistry forwarderMetrics = mock(ForwarderMetricsRegistry.class);
    when(forwarderMetrics.get(any())).thenReturn(mock(ForwarderMetrics.class));
    forwarder =
        new RestForwarder(
            httpSession,
            PLUGIN_NAME,
            cfg,
            peers,
            gson,
            new FailsafeExecutorProvider(cfg).get(),
            forwarderMetrics);

    testStartedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);
  }

  @Test
  public void sendIndexAccountRequest() throws Exception {
    forwarder.indexAccount(ACCOUNT_ID).get();

    assertRequest(POST_METHOD, INDEX_ACCOUNT_PATH, null);
  }

  @Test
  public void sendIndexGroupRequest() throws Exception {
    forwarder.indexGroup(GROUP_UUID).get();

    assertRequest(POST_METHOD, INDEX_GROUP_PATH, null);
  }

  @Test
  public void sendIndexProjectRequest() throws Exception {
    forwarder.indexProject(PROJECT).get();

    assertRequest(POST_METHOD, INDEX_PROJECT_PATH, null);
  }

  @Test
  public void sendDeleteChangeRequest() throws Exception {
    forwarder.deleteChangeFromIndex(PROJECT, CHANGE_ID).get();

    assertRequest(DELETE_METHOD, INDEX_CHANGE_PATH, null);
  }

  @Test
  public void sendDeleteAllChangesRequest() throws Exception {
    forwarder.deleteAllChangesForProject(PROJECT).get();

    assertRequest(DELETE_METHOD, DELETE_ALL_CHANGES_PATH, null);
  }

  @Test
  public void sendAddToProjectListRequest() throws Exception {
    forwarder.addToProjectList(PROJECT).get();

    assertRequest(POST_METHOD, PROJECT_LIST_PATH, null);
  }

  @Test
  public void sendRemoveFromProjectListRequest() throws Exception {
    forwarder.removeFromProjectList(PROJECT).get();

    assertRequest(DELETE_METHOD, PROJECT_LIST_PATH, null);
  }

  @Test
  public void sendIndexChangeRequest() throws Exception {
    forwarder.indexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertRequest(
        POST_METHOD,
        INDEX_CHANGE_PATH,
        CHANGE_INDEX_EVENT_JSON.formatted(testStartedAt.toEpochMilli(), TARGET_SHA, META_SHA));
  }

  @Test
  public void sendBatchIndexChangeRequest() throws Exception {
    forwarder.batchIndexChange(PROJECT, CHANGE_ID, changeIndexEvent()).get();

    assertRequest(
        POST_METHOD,
        INDEX_BATCH_CHANGE_PATH,
        CHANGE_INDEX_EVENT_JSON.formatted(testStartedAt.toEpochMilli(), TARGET_SHA, META_SHA));
  }

  @Test
  public void sendEventRequest() throws Exception {
    forwarder.send(projectCreatedEvent()).get();

    assertRequest(
        POST_METHOD,
        PROJECT_CREATED_EVENT_PATH,
        PROJECT_CREATED_EVENT_JSON.formatted(testStartedAt.getEpochSecond()));
  }

  @Test
  public void sendCacheKeyRequests() throws Exception {
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      sentRequests.clear();

      forwarder.evict(cacheCase.forwardedName(), cacheCase.key()).get();

      assertRequest(
          POST_METHOD, CACHE_PATH.formatted(cacheCase.forwardedName()), cacheCase.keyJson());
    }
  }

  @Test
  public void receiveIndexAccountRequest() throws Exception {
    HttpServlet servlet = new IndexAccountRestApiServlet(processor, metricsRegistryMock);

    post(servlet, INDEX_ACCOUNT_PATH, null);

    verify(indexAccountHandlerMock).index(Account.id(ACCOUNT_ID));
  }

  @Test
  public void receiveIndexGroupRequest() throws Exception {
    HttpServlet servlet = new IndexGroupRestApiServlet(processor, metricsRegistryMock);

    post(servlet, INDEX_GROUP_PATH, null);

    verify(indexGroupHandlerMock).index(AccountGroup.uuid(GROUP_UUID));
  }

  @Test
  public void receiveIndexProjectRequest() throws Exception {
    HttpServlet servlet = new IndexProjectRestApiServlet(processor, metricsRegistryMock);

    post(servlet, INDEX_PROJECT_PATH, null);

    verify(indexProjectHandlerMock).index(Project.nameKey(PROJECT));
  }

  @Test
  public void receiveDeleteChangeRequest() throws Exception {
    HttpServlet servlet =
        new IndexChangeRestApiServlet(
            processor, new ChangeIndexEventParser(gson), metricsRegistryMock);

    delete(servlet, INDEX_CHANGE_PATH, null);

    verify(indexChangeHandlerMock).delete(Project.nameKey(PROJECT), Change.id(CHANGE_ID));
  }

  @Test
  public void receiveDeleteAllChangesRequest() throws Exception {
    HttpServlet servlet =
        new IndexChangeRestApiServlet(
            processor, new ChangeIndexEventParser(gson), metricsRegistryMock);

    delete(servlet, DELETE_ALL_CHANGES_PATH, null);

    verify(indexChangeHandlerMock).deleteAllForProject(Project.nameKey(PROJECT));
  }

  @Test
  public void receiveAddToProjectListRequest() throws Exception {
    HttpServlet servlet = new ProjectListApiServlet(processor, metricsRegistryMock);

    post(servlet, PROJECT_LIST_PATH, null);

    verify(projectListUpdateHandlerMock).update(PROJECT, false);
  }

  @Test
  public void receiveRemoveFromProjectListRequest() throws Exception {
    HttpServlet servlet = new ProjectListApiServlet(processor, metricsRegistryMock);

    delete(servlet, PROJECT_LIST_PATH, null);

    verify(projectListUpdateHandlerMock).update(PROJECT, true);
  }

  @Test
  public void receiveIndexChangeRequest() throws Exception {
    when(indexChangeHandlerMock.index(
            Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent()))
        .thenReturn(CompletableFuture.completedFuture(true));
    HttpServlet servlet =
        new IndexChangeRestApiServlet(
            processor, new ChangeIndexEventParser(gson), metricsRegistryMock);

    post(
        servlet,
        INDEX_CHANGE_PATH,
        CHANGE_INDEX_EVENT_JSON.formatted(testStartedAt.toEpochMilli(), TARGET_SHA, META_SHA));

    verify(indexChangeHandlerMock)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent());
  }

  @Test
  public void receiveBatchIndexChangeRequest() throws Exception {
    when(indexBatchChangeHandlerMock.index(
            Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent()))
        .thenReturn(CompletableFuture.completedFuture(true));
    HttpServlet servlet =
        new IndexBatchChangeRestApiServlet(
            processor, new ChangeIndexEventParser(gson), metricsRegistryMock);

    post(
        servlet,
        INDEX_BATCH_CHANGE_PATH,
        CHANGE_INDEX_EVENT_JSON.formatted(testStartedAt.toEpochMilli(), TARGET_SHA, META_SHA));

    verify(indexBatchChangeHandlerMock)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), changeIndexEvent());
  }

  @Test
  public void receiveEventRequest() throws Exception {
    HttpServlet servlet = new EventRestApiServlet(gson, processor, metricsRegistryMock);

    post(
        servlet,
        PROJECT_CREATED_EVENT_PATH,
        PROJECT_CREATED_EVENT_JSON.formatted(testStartedAt.getEpochSecond()));

    ArgumentCaptor<Event> dispatched = ArgumentCaptor.forClass(Event.class);
    verify(eventHandlerMock).dispatch(dispatched.capture());
    assertThat(dispatched.getValue()).isInstanceOf(ProjectCreatedEvent.class);
    ProjectCreatedEvent received = (ProjectCreatedEvent) dispatched.getValue();
    assertThat(received.projectName).isEqualTo(PROJECT);
    assertThat(received.headName).isEqualTo(HEAD_REF);
    assertThat(received.eventCreatedOn).isEqualTo(testStartedAt.getEpochSecond());
  }

  /**
   * The cache key is untyped in the body: the servlet has to rebuild a key of exactly the type the
   * cache uses, otherwise the eviction silently does nothing.
   */
  @Test
  public void receiveCacheKeyRequests() throws Exception {
    HttpServlet servlet = new CacheRestApiServlet(processor, metricsRegistryMock);
    List<CacheKeyCase> cases = CacheKeyCase.all();

    for (CacheKeyCase cacheCase : cases) {
      post(servlet, CACHE_PATH.formatted(cacheCase.forwardedName()), cacheCase.keyJson());
    }

    ArgumentCaptor<CacheEntry> evicted = ArgumentCaptor.forClass(CacheEntry.class);
    verify(cacheEvictionHandlerMock, times(cases.size())).evict(evicted.capture());
    assertThat(evicted.getAllValues())
        .containsExactlyElementsIn(cases.stream().map(CacheKeyCase::expectedEntry).toList())
        .inOrder();
  }

  private void delete(HttpServlet servlet, String requestUri, String body) throws Exception {
    request(servlet, DELETE_METHOD, requestUri, body);
  }

  private void post(HttpServlet servlet, String requestUri, String body) throws Exception {
    request(servlet, POST_METHOD, requestUri, body);
  }

  private void request(HttpServlet servlet, String method, String requestUri, String body)
      throws Exception {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getMethod()).thenReturn(method);
    when(request.getRequestURI()).thenReturn(requestUri);
    when(request.getHeader(EVENT_CREATED_ON_HEADER))
        .thenReturn(Long.toString(testStartedAt.toEpochMilli()));
    if (body != null) {
      when(request.getContentType()).thenReturn(JSON_CONTENT_TYPE);
      when(request.getReader()).thenReturn(new BufferedReader(new StringReader(body)));
    }
    HttpServletResponse response = mock(HttpServletResponse.class);

    clearInvocations(metrics);
    servlet.service(request, response);

    verify(response, never()).sendError(anyInt());
    verify(response, never()).sendError(anyInt(), anyString());
    verify(response).setStatus(SC_NO_CONTENT);
    verify(metrics).record(eq(testStartedAt), any(Instant.class), eq(true));
  }

  private void assertRequest(String method, String path, String expectedBody) throws IOException {
    assertThat(sentRequests).hasSize(1);
    HttpUriRequest request = sentRequests.getFirst();
    assertThat(request.getMethod()).isEqualTo(method);
    assertThat(request.getURI().toString()).isEqualTo(PEER_PLUGIN_URL + path);
    assertThat(request.getHeaders(EVENT_CREATED_ON_HEADER)).hasLength(1);
    long createdOn = Long.parseLong(request.getFirstHeader(EVENT_CREATED_ON_HEADER).getValue());
    if (path.equals(PROJECT_CREATED_EVENT_PATH)) {
      assertThat(createdOn).isEqualTo(testStartedAt.truncatedTo(ChronoUnit.SECONDS).toEpochMilli());
    } else if (method.equals(POST_METHOD)
        && (path.equals(INDEX_CHANGE_PATH) || path.equals(INDEX_BATCH_CHANGE_PATH))) {
      assertThat(createdOn).isEqualTo(testStartedAt.toEpochMilli());
    } else {
      assertThat(createdOn).isAtLeast(testStartedAt.toEpochMilli());
      assertThat(createdOn).isAtMost(Instant.now().toEpochMilli());
    }

    HttpEntity entity = ((HttpEntityEnclosingRequestBase) request).getEntity();
    if (expectedBody == null) {
      assertThat(entity).isNull();
      assertThat(request.getHeaders(CONTENT_TYPE_HEADER)).hasLength(0);
    } else {
      assertThat(entity).isNotNull();
      assertThat(request.getHeaders(CONTENT_TYPE_HEADER)).hasLength(1);
      assertThat(request.getFirstHeader(CONTENT_TYPE_HEADER).getValue())
          .isEqualTo(JSON_CONTENT_TYPE);
      assertThat(parse(EntityUtils.toString(entity))).isEqualTo(parse(expectedBody));
    }
  }

  private ChangeIndexEvent changeIndexEvent() {
    return new ChangeIndexEvent(testStartedAt, TARGET_SHA, META_SHA);
  }

  private ProjectCreatedEvent projectCreatedEvent() {
    ProjectCreatedEvent event = new ProjectCreatedEvent();
    event.projectName = PROJECT;
    event.headName = HEAD_REF;
    event.eventCreatedOn = testStartedAt.getEpochSecond();
    return event;
  }

  private static JsonElement parse(String json) {
    return JsonParser.parseString(json);
  }
}
