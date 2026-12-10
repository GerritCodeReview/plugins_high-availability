// Copyright (C) 2018 The Android Open Source Project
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

import static javax.servlet.http.HttpServletResponse.SC_CONFLICT;
import static javax.servlet.http.HttpServletResponse.SC_METHOD_NOT_ALLOWED;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static org.mockito.ArgumentMatchers.endsWith;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.forwarder.AbstractProcessorTest;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.AbstractRestApiServlet.Method;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.restapi.Url;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public class IndexProjectRestApiServletTest extends AbstractProcessorTest {
  private static final String IO_ERROR = "io-error";
  private static final String PROJECT_NAME = "test/project";

  @Mock private HttpServletRequest requestMock;
  @Mock private HttpServletResponse responseMock;

  private Project.NameKey nameKey;
  private IndexProjectRestApiServlet servlet;

  @Before
  public void setUp() {
    servlet = new IndexProjectRestApiServlet(processor, metricsRegistryMock);
    nameKey = Project.nameKey(PROJECT_NAME);
    when(requestMock.getRequestURI())
        .thenReturn("http://gerrit.com/index/project/" + Url.encode(nameKey.get()));
    when(requestMock.getMethod()).thenReturn(Method.POST.name());
  }

  @Test
  public void projectIsIndexed() throws Exception {
    when(indexProjectHandlerMock.index(eq(nameKey)))
        .thenReturn(CompletableFuture.completedFuture(true));
    servlet.service(requestMock, responseMock);
    verify(indexProjectHandlerMock, times(1)).index(eq(nameKey));
    verify(responseMock).setStatus(SC_NO_CONTENT);
  }

  @Test
  public void cannotDeleteProject() throws Exception {
    when(requestMock.getMethod()).thenReturn(Method.DELETE.name());
    servlet.service(requestMock, responseMock);
    verify(responseMock).sendError(eq(SC_METHOD_NOT_ALLOWED), startsWith("DELETE not allowed"));
  }

  @Test
  public void indexerThrowsIOExceptionTryingToIndexProject() throws Exception {
    doThrow(new IOException(IO_ERROR)).when(indexProjectHandlerMock).index(eq(nameKey));
    servlet.service(requestMock, responseMock);
    verify(responseMock).sendError(eq(SC_CONFLICT), endsWith(IO_ERROR));
  }
}
