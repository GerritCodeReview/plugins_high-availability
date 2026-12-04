// Copyright (C) 2015 The Android Open Source Project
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

package com.ericsson.gerrit.plugins.highavailability.processor.rest;

import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.forwarder.listeners.cache.Constants;
import com.ericsson.gerrit.plugins.highavailability.payload.CacheEntry;
import com.google.common.net.MediaType;
import com.google.gerrit.extensions.restapi.BadRequestException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

/**
 * Tests the mapping of the request URI to the evicted cache. The request URIs have the same shape
 * as the ones sent by {@link RestForwarder#evict}: {@code
 * /plugins/high-availability/cache/<cacheName>}, where {@code <cacheName>} is {@code <cache>} for
 * core caches and {@code <plugin>.<cache>} for plugin caches. Parsing of the key itself is covered
 * by {@link CacheKeyJsonParserTest}.
 */
@RunWith(MockitoJUnitRunner.class)
public class CacheRestApiServletTest extends AbstractProcessorRestApiServletTest {
  private static final String CACHE_ENDPOINT = "/plugins/high-availability/cache/";
  private static final String KEY_JSON = "{\"id\":1}";
  private static final Object PARSED_KEY = new Object();

  @Mock private HttpServletRequest requestMock;
  @Mock private HttpServletResponse responseMock;
  private CacheRestApiServlet servlet;

  @Before
  public void setUp() {
    servlet = new CacheRestApiServlet(processor, metricsRegistryMock);
  }

  @Test
  public void evictAccounts() throws Exception {
    postEviction(Constants.ACCOUNTS);
    verifyEvicted(Constants.GERRIT, Constants.ACCOUNTS);
  }

  @Test
  public void evictProjectList() throws Exception {
    postEviction(Constants.PROJECT_LIST);
    verifyEvicted(Constants.GERRIT, Constants.PROJECT_LIST);
  }

  @Test
  public void evictGroups() throws Exception {
    postEviction(Constants.GROUPS);
    verifyEvicted(Constants.GERRIT, Constants.GROUPS);
  }

  @Test
  public void evictGroupsByInclude() throws Exception {
    postEviction(Constants.GROUPS_BYINCLUDE);
    verifyEvicted(Constants.GERRIT, Constants.GROUPS_BYINCLUDE);
  }

  @Test
  public void evictGroupsMembers() throws Exception {
    postEviction(Constants.GROUPS_MEMBERS);
    verifyEvicted(Constants.GERRIT, Constants.GROUPS_MEMBERS);
  }

  @Test
  public void evictTokensCache() throws Exception {
    postEviction(Constants.TOKENS);
    verifyEvicted(Constants.GERRIT, Constants.TOKENS);
  }

  @Test
  public void evictProjects() throws Exception {
    postEviction(Constants.PROJECTS);
    verifyEvicted(Constants.GERRIT, Constants.PROJECTS);
  }

  @Test
  public void evictPluginCache() throws Exception {
    postEviction("my-plugin.my-cache");
    verifyEvicted("my-plugin", "my-cache");
  }

  @Test
  public void evictPluginCacheWithDotInCacheName() throws Exception {
    postEviction("my-plugin.my.cache");
    verifyEvicted("my-plugin", "my.cache");
  }

  @Test
  public void badRequest() throws Exception {
    when(requestMock.getRequestURI()).thenReturn(CACHE_ENDPOINT + "someCache");
    when(requestMock.getContentType()).thenReturn(MediaType.JSON_UTF_8.toString());
    doThrow(new IOException("someError")).when(requestMock).getReader();

    servlet.doPost(requestMock, responseMock);

    verify(responseMock).sendError(SC_BAD_REQUEST, "Failed to parse EvictCache command");
  }

  @Test
  public void badRequestCausedByCacheNotFound() throws Exception {
    BadRequestException e = new BadRequestException("cache not found");
    doThrow(e).when(cacheEvictionHandlerMock).evict(any());

    postEviction("somePlugin.nonexistingCache");

    verify(responseMock).sendError(SC_BAD_REQUEST, e.getMessage());
  }

  private void postEviction(String cacheName) throws Exception {
    when(requestMock.getRequestURI()).thenReturn(CACHE_ENDPOINT + cacheName);
    when(requestMock.getContentType()).thenReturn(MediaType.JSON_UTF_8.toString());
    when(requestMock.getReader()).thenReturn(new BufferedReader(new StringReader(KEY_JSON)));
    when(cacheKeyJsonParser.fromJson(cacheName, KEY_JSON)).thenReturn(PARSED_KEY);

    servlet.doPost(requestMock, responseMock);
  }

  private void verifyEvicted(String pluginName, String cacheName) throws Exception {
    verify(cacheEvictionHandlerMock).evict(new CacheEntry(pluginName, cacheName, PARSED_KEY));
    verify(responseMock).setStatus(SC_NO_CONTENT);
  }
}
