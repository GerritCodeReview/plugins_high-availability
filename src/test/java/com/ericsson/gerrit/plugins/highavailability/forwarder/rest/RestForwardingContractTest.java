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

import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexProjectHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.HttpResponseHandler.HttpResult;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheKeyCase;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.ForwardingContractTestBase;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfo;
import com.google.common.collect.ImmutableSet;
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.extensions.registration.PrivateInternals_DynamicMapImpl;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.server.cache.CacheDef;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gson.Gson;
import com.google.inject.AbstractModule;
import com.google.inject.Guice;
import com.google.inject.Provider;
import com.google.inject.TypeLiteral;
import com.google.inject.assistedinject.FactoryModuleBuilder;
import com.google.inject.servlet.GuiceFilter;
import com.google.inject.util.Providers;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.ServletContext;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.apache.http.Header;
import org.apache.http.HttpEntityEnclosingRequest;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.util.EntityUtils;
import org.junit.After;
import org.junit.Before;

/**
 * The real {@link RestForwarder} on top of the real {@link HttpSession} sends to the servlets of
 * the real {@link RestForwarderServletModule}. Only the HTTP client between them and the handlers
 * behind the servlets are mocks. Both sides use the {@code RestGson} as it is built in production.
 *
 * <p>The requests are routed to the servlets by the same URL patterns as in production, so the test
 * also fails if the forwarder sends to a URL which no servlet serves.
 */
public class RestForwardingContractTest extends ForwardingContractTestBase {
  private static final String PEER_URL = "http://peer.example.com:8080";
  private static final String PLUGIN_NAME = "high-availability";
  private static final String PLUGIN_PATH = "/plugins/" + PLUGIN_NAME;

  private final List<HttpUriRequest> undeliveredRequests = new ArrayList<>();
  private RestForwarder forwarder;
  private GuiceFilter servletFilter;

  @Before
  public void setUp() throws Exception {
    Gson restGson = RestForwarderModule.buildRestGson(new EventGsonProvider().get());
    forwarder = createForwarder(restGson);
    servletFilter = createServletFilter(restGson);
  }

  @After
  public void tearDown() {
    servletFilter.destroy();
  }

  @Override
  protected Forwarder forwarder() {
    return forwarder;
  }

  @Override
  protected void deliverToReceiver() throws Exception {
    for (HttpUriRequest sent : undeliveredRequests) {
      deliver(sent);
    }
    undeliveredRequests.clear();
  }

  private void deliver(HttpUriRequest sent) throws Exception {
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getMethod()).thenReturn(sent.getMethod());
    when(request.getRequestURI()).thenReturn(URI.create(sent.getURI().toString()).getRawPath());
    when(request.getContextPath()).thenReturn(PLUGIN_PATH);
    when(request.getContentType()).thenReturn(headerValue(sent, "Content-Type"));
    when(request.getHeader(HttpSession.HEADER_EVENT_CREATED_ON))
        .thenReturn(headerValue(sent, HttpSession.HEADER_EVENT_CREATED_ON));
    if (sent instanceof HttpEntityEnclosingRequest withEntity && withEntity.getEntity() != null) {
      String body = EntityUtils.toString(withEntity.getEntity(), StandardCharsets.UTF_8);
      when(request.getReader()).thenReturn(new BufferedReader(new StringReader(body)));
    }
    HttpServletResponse response = mock(HttpServletResponse.class);
    FilterChain notRouted = mock(FilterChain.class);

    servletFilter.doFilter(request, response, notRouted);

    verifyNoInteractions(notRouted);
    verify(response, never()).sendError(anyInt());
    verify(response, never()).sendError(anyInt(), anyString());
    verify(response).setStatus(SC_NO_CONTENT);
  }

  private static String headerValue(HttpUriRequest request, String name) {
    Header header = request.getFirstHeader(name);
    return header == null ? null : header.getValue();
  }

  @SuppressWarnings("unchecked")
  private RestForwarder createForwarder(Gson restGson) throws IOException {
    CloseableHttpClient httpClient = mock(CloseableHttpClient.class);
    when(httpClient.execute(any(HttpUriRequest.class), any(HttpResponseHandler.class)))
        .thenAnswer(
            invocation -> {
              undeliveredRequests.add(invocation.getArgument(0));
              return new HttpResult(true, "OK");
            });

    Configuration cfg = mock(Configuration.class, RETURNS_DEEP_STUBS);
    when(cfg.http().maxTries()).thenReturn(1);
    when(cfg.http().retryInterval()).thenReturn(Duration.ofMillis(1));
    when(cfg.http().threadPoolSize()).thenReturn(2);
    Provider<Set<PeerInfo>> peers = mock(Provider.class);
    when(peers.get()).thenReturn(ImmutableSet.of(new PeerInfo(PEER_URL)));
    ForwarderMetricsRegistry metricsRegistry = mock(ForwarderMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ForwarderMetrics.class));

    return new RestForwarder(
        new HttpSession(httpClient),
        PLUGIN_NAME,
        cfg,
        peers,
        restGson,
        new FailsafeExecutorProvider(cfg).get(),
        metricsRegistry);
  }

  private GuiceFilter createServletFilter(Gson restGson) throws Exception {
    Configuration cfg = mock(Configuration.class, RETURNS_DEEP_STUBS);
    when(cfg.index().synchronize()).thenReturn(true);
    when(cfg.indexSync().enabled()).thenReturn(false);
    when(cfg.event().synchronize()).thenReturn(true);
    when(cfg.cache().synchronize()).thenReturn(true);

    ProcessorMetricsRegistry metricsRegistry = mock(ProcessorMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ProcessorMetrics.class));
    DynamicMap<CacheDef<?, ?>> cacheDefs = cacheDefinitions();

    Guice.createInjector(
        new RestForwarderServletModule(cfg),
        new AbstractModule() {
          @Override
          protected void configure() {
            bind(ForwardedIndexAccountHandler.class).toInstance(indexAccountHandler);
            bind(ForwardedIndexChangeHandler.class).toInstance(indexChangeHandler);
            bind(ForwardedIndexBatchChangeHandler.class).toInstance(indexBatchChangeHandler);
            bind(ForwardedIndexGroupHandler.class).toInstance(indexGroupHandler);
            bind(ForwardedIndexProjectHandler.class).toInstance(indexProjectHandler);
            bind(ForwardedCacheEvictionHandler.class).toInstance(cacheEvictionHandler);
            bind(ForwardedEventHandler.class).toInstance(eventHandler);
            bind(ForwardedProjectListUpdateHandler.class).toInstance(projectListUpdateHandler);
            bind(ProcessorMetricsRegistry.class).toInstance(metricsRegistry);
            bind(Gson.class).annotatedWith(RestGson.class).toInstance(restGson);
            bind(new TypeLiteral<DynamicMap<CacheDef<?, ?>>>() {}).toInstance(cacheDefs);
            install(new FactoryModuleBuilder().build(CacheKeyJsonParser.Factory.class));
          }
        });

    GuiceFilter filter = new GuiceFilter();
    FilterConfig filterConfig = mock(FilterConfig.class);
    when(filterConfig.getServletContext()).thenReturn(mock(ServletContext.class));
    filter.init(filterConfig);
    return filter;
  }

  /** The servlet finds the type of a cache key in the definition of the cache. */
  @SuppressWarnings("unchecked")
  private static DynamicMap<CacheDef<?, ?>> cacheDefinitions() {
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
