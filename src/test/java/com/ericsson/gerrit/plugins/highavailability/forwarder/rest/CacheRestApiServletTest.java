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

package com.ericsson.gerrit.plugins.highavailability.forwarder.rest;

import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.cache.Constants;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheNotFoundException;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.ForwardingContractTestBase;
import com.google.common.net.MediaType;
import com.google.gson.Gson;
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

@RunWith(MockitoJUnitRunner.class)
public class CacheRestApiServletTest {
  @Mock private HttpServletRequest requestMock;
  @Mock private HttpServletResponse responseMock;
  @Mock private ForwardedCacheEvictionHandler forwardedCacheEvictionHandlerMock;
  @Mock private ProcessorMetricsRegistry metricsRegistry;
  @Mock ProcessorMetrics metrics;
  private CacheRestApiServlet servlet;

  @Before
  public void setUp() {
    when(metricsRegistry.get(any())).thenReturn(metrics);
    Gson gson = new Gson();
    servlet =
        new CacheRestApiServlet(
            forwardedCacheEvictionHandlerMock,
            g -> new CacheKeyJsonParser(ForwardingContractTestBase.cacheDefinitions(), g),
            gson,
            metricsRegistry);
  }

  @Test
  public void evictAccounts() throws Exception {
    configureMocksFor(Constants.ACCOUNTS);
    verifyResponseIsOK();
  }

  @Test
  public void evictProjectList() throws Exception {
    configureMocksFor(Constants.PROJECT_LIST);
    verifyResponseIsOK();
  }

  @Test
  public void evictGroups() throws Exception {
    configureMocksFor(Constants.GROUPS);
    verifyResponseIsOK();
  }

  @Test
  public void evictGroupsByInclude() throws Exception {
    configureMocksFor(Constants.GROUPS_BYINCLUDE);
    verifyResponseIsOK();
  }

  @Test
  public void evictGroupsMembers() throws Exception {
    configureMocksFor(Constants.GROUPS_MEMBERS);
    verifyResponseIsOK();
  }

  @Test
  public void evictPluginCache() throws Exception {
    configureMocksFor("my-plugin", "integer-keyed");
    verifyResponseIsOK();
  }

  @Test
  public void evictTokensCache() throws Exception {
    configureMocksFor(Constants.TOKENS);
    verifyResponseIsOK();
  }

  @Test
  public void evictDefault() throws Exception {
    configureMocksFor(Constants.PROJECTS);
    verifyResponseIsOK();
  }

  @Test
  public void badRequest() throws Exception {
    when(requestMock.getPathInfo()).thenReturn("/someCache");
    String errorMessage = "someError";
    when(requestMock.getContentType()).thenReturn(MediaType.JSON_UTF_8.toString());
    doThrow(new IOException(errorMessage)).when(requestMock).getReader();
    servlet.doPost(requestMock, responseMock);
    verify(responseMock).sendError(SC_BAD_REQUEST, errorMessage);
  }

  @Test
  public void badRequestCausedByCacheNotFound() throws Exception {
    String pluginName = "somePlugin";
    String cacheName = "nonexistingCache";
    configureMocksFor(pluginName, cacheName);
    servlet.doPost(requestMock, responseMock);
    verify(responseMock)
        .sendError(
            SC_BAD_REQUEST,
            "Unable to find definition for cache '" + pluginName + "." + cacheName + "'");
  }

  private void verifyResponseIsOK() throws Exception {
    servlet.doPost(requestMock, responseMock);
    verify(responseMock).setStatus(SC_NO_CONTENT);
  }

  private void configureMocksFor(String cacheName) throws Exception {
    configureMocksFor(Constants.GERRIT, cacheName);
  }

  private void configureMocksFor(String pluginName, String cacheName) throws Exception {
    if (Constants.GERRIT.equals(pluginName)) {
      when(requestMock.getPathInfo()).thenReturn("/" + cacheName);
    } else {
      when(requestMock.getPathInfo()).thenReturn("/" + pluginName + "." + cacheName);
    }
    when(requestMock.getContentType()).thenReturn(MediaType.JSON_UTF_8.toString());

    StringReader reader;
    if (Constants.PROJECTS.equals(cacheName)) {
      reader = new StringReader("\"abc\"");
    } else if (Constants.GROUPS_BYINCLUDE.equals(cacheName)
        || Constants.GROUPS_MEMBERS.equals(cacheName)) {
      reader = new StringReader("{\"uuid\":\"abcd1234\"}");
    } else if (Constants.ACCOUNTS.equals(cacheName)
        || Constants.TOKENS.equals(cacheName)
        || Constants.GROUPS_BYMEMBER.equals(cacheName)) {
      reader = new StringReader("{\"id\":1001}");
    } else if (Constants.GROUPS.equals(cacheName)) {
      reader = new StringReader("{\"id\":42}");
    } else if ("integer-keyed".equals(cacheName)) {
      reader = new StringReader("5");
    } else {
      reader = new StringReader("{}");
    }
    when(requestMock.getReader()).thenReturn(new BufferedReader(reader));
  }
}
