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

import static java.nio.charset.StandardCharsets.UTF_8;
import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_CONFLICT;
import static javax.servlet.http.HttpServletResponse.SC_METHOD_NOT_ALLOWED;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static javax.servlet.http.HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE;

import com.ericsson.gerrit.plugins.highavailability.forwarder.BadCommandException;
import com.ericsson.gerrit.plugins.highavailability.forwarder.EventType;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.EventRestApiServlet.UnsupportedMediaTypeException;
import com.google.common.base.Strings;
import com.google.common.flogger.FluentLogger;
import com.google.common.io.CharStreams;
import com.google.gerrit.extensions.restapi.MethodNotAllowedException;
import com.google.gerrit.extensions.restapi.RestApiException;
import java.io.IOException;
import java.time.Instant;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

public abstract class AbstractRestApiServlet extends HttpServlet implements RestCommandParser {
  private static final long serialVersionUID = 1L;
  protected static final FluentLogger log = FluentLogger.forEnclosingClass();

  private final CommandProcessor processor;
  private final ProcessorMetricsRegistry metricRegistry;

  enum Method {
    POST,
    DELETE
  }

  public AbstractRestApiServlet(
      CommandProcessor processor, ProcessorMetricsRegistry metricRegistry) {
    super();
    this.processor = processor;
    this.metricRegistry = metricRegistry;
  }

  protected static void setHeaders(HttpServletResponse rsp) {
    rsp.setContentType("text/plain");
    rsp.setCharacterEncoding(UTF_8.name());
  }

  @Override
  public final void doPost(HttpServletRequest req, HttpServletResponse rsp) {
    process(Method.POST, req, rsp);
  }

  @Override
  public final void doDelete(HttpServletRequest req, HttpServletResponse rsp) {
    process(Method.DELETE, req, rsp);
  }

  abstract EventType getEventType(Method method);

  private void process(Method method, HttpServletRequest req, HttpServletResponse rsp) {
    setHeaders(rsp);
    ProcessorMetrics metrics = metricRegistry.get(getEventType(method));
    Command cmd;
    try {
      cmd =
          switch (method) {
            case POST -> getPostCommand(req);
            case DELETE -> getDeleteCommand(req);
          };
    } catch (MethodNotAllowedException e) {
      sendError(rsp, SC_METHOD_NOT_ALLOWED, e.getMessage());
      updateMetrics(metrics, req, false);
      return;
    } catch (UnsupportedMediaTypeException e) {
      sendError(rsp, SC_UNSUPPORTED_MEDIA_TYPE, e.getMessage());
      updateMetrics(metrics, req, false);
      return;
    } catch (RestApiException e) {
      sendError(rsp, SC_BAD_REQUEST, e.getMessage());
      updateMetrics(metrics, req, false);
      return;
    }
    try {
      this.processor.handle(cmd);
      rsp.setStatus(SC_NO_CONTENT);
    } catch (RestApiException | BadCommandException e) {
      sendError(rsp, SC_BAD_REQUEST, e.getMessage());
    } catch (Exception e) {
      sendError(rsp, SC_CONFLICT, e.getMessage());
    }
  }

  protected Instant getEventCreatedOnFromHeader(HttpServletRequest req) {
    String header = req.getHeader(HttpSession.HEADER_EVENT_CREATED_ON);
    if (!Strings.isNullOrEmpty(header)) {
      try {
        return Instant.ofEpochMilli(Long.valueOf(header));
      } catch (NumberFormatException e) {
        log.atWarning().withCause(e).log(
            "Invalid value for header %s: %s", HttpSession.HEADER_EVENT_CREATED_ON, header);
      }
    }
    return null;
  }

  protected void sendError(HttpServletResponse rsp, int statusCode, String message) {
    try {
      rsp.sendError(statusCode, message);
    } catch (IOException e) {
      log.atSevere().withCause(e).log("Failed to send error messsage");
    }
  }

  protected String readRequestBody(HttpServletRequest req) throws IOException {
    String contentType = req.getContentType();
    if (contentType != null && contentType.contains("application/json")) {
      return CharStreams.toString(req.getReader());
    }
    return null;
  }

  protected static void updateMetrics(
      ProcessorMetrics metrics, HttpServletRequest req, boolean success) {
    String eventCreatedOn = req.getHeader(HttpSession.HEADER_EVENT_CREATED_ON);
    Instant now = Instant.now();
    long totalDuration;
    if (Strings.isNullOrEmpty(eventCreatedOn)) {
      totalDuration = 0L;
    } else {
      totalDuration = now.toEpochMilli() - Long.valueOf(eventCreatedOn);
    }
    metrics.recordResult(success);
    metrics.recordTotalTime(totalDuration);
  }

  protected static String extractRawId(HttpServletRequest req) {
    String path = req.getRequestURI();
    return path.substring(path.lastIndexOf('/') + 1);
  }
}
