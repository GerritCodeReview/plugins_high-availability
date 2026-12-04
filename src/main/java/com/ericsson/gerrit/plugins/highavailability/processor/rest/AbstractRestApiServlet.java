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

package com.ericsson.gerrit.plugins.highavailability.processor.rest;

import static java.nio.charset.StandardCharsets.UTF_8;
import static javax.servlet.http.HttpServletResponse.SC_BAD_REQUEST;
import static javax.servlet.http.HttpServletResponse.SC_CONFLICT;
import static javax.servlet.http.HttpServletResponse.SC_METHOD_NOT_ALLOWED;
import static javax.servlet.http.HttpServletResponse.SC_NO_CONTENT;
import static javax.servlet.http.HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE;

import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.HttpSession;
import com.ericsson.gerrit.plugins.highavailability.payload.EventType;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor.Result;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.EventRestApiServlet.UnsupportedMediaTypeException;
import com.google.common.base.Strings;
import com.google.common.flogger.FluentLogger;
import com.google.common.io.CharStreams;
import com.google.gerrit.common.Nullable;
import com.google.gerrit.extensions.restapi.BadRequestException;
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

  private final ProcessorMetrics postMetrics;
  private final ProcessorMetrics deleteMetrics;
  private final CommandProcessor processor;

  public AbstractRestApiServlet(
      ProcessorMetricsRegistry metricsRegistry,
      EventType postEventType,
      @Nullable EventType deleteEventType,
      CommandProcessor processor) {
    super();
    this.postMetrics = metricsRegistry.get(postEventType);
    if (deleteEventType != null) {
      this.deleteMetrics = metricsRegistry.get(deleteEventType);
    } else {
      this.deleteMetrics = null;
    }
    this.processor = processor;
  }

  protected static void setHeaders(HttpServletResponse rsp) {
    rsp.setContentType("text/plain");
    rsp.setCharacterEncoding(UTF_8.name());
  }

  @Override
  public final void doPost(HttpServletRequest req, HttpServletResponse rsp) {
    setHeaders(rsp);
    Instant start = Instant.now();
    try {
      boolean success = process(getPostCommand(req), rsp).success();
      postMetrics.record(getEventCreatedOnFromHeader(req), start, success);
    } catch (UnsupportedMediaTypeException e) {
      sendError(rsp, SC_UNSUPPORTED_MEDIA_TYPE, e.getMessage());
    } catch (MethodNotAllowedException e) {
      sendError(rsp, SC_METHOD_NOT_ALLOWED, e.getMessage());
    } catch (RestApiException e) {
      sendError(rsp, SC_BAD_REQUEST, e.getMessage());
    }
  }

  @Override
  public final void doDelete(HttpServletRequest req, HttpServletResponse rsp) {
    setHeaders(rsp);
    Instant start = Instant.now();
    try {
      boolean success = process(getDeleteCommand(req), rsp).success();
      deleteMetrics.record(getEventCreatedOnFromHeader(req), start, success);
    } catch (MethodNotAllowedException e) {
      sendError(rsp, SC_METHOD_NOT_ALLOWED, e.getMessage());
    } catch (RestApiException e) {
      sendError(rsp, SC_BAD_REQUEST, e.getMessage());
    }
  }

  private Result process(Command cmd, HttpServletResponse rsp) {
    Result result = new Result(false);
    try {
      result = this.processor.handle(cmd).get();
      if (result.success()) {
        rsp.setStatus(SC_NO_CONTENT);
      } else {
        handleFailedCommand(result, rsp);
      }
    } catch (Exception e) {
      log.atSevere().withCause(e).log("Failed to process forwarded event: %s", e.getMessage());
      sendError(rsp, SC_CONFLICT, e.getMessage());
    }
    return result;
  }

  void handleFailedCommand(Result result, HttpServletResponse rsp) {
    if (result.throwable() == null || result.throwable() instanceof BadRequestException) {
      sendError(rsp, SC_BAD_REQUEST, result.message());
    }
    if (handleCustomCommandFailure(result, rsp)) {
      return;
    }
    sendError(rsp, SC_CONFLICT, result.message());
  }

  boolean handleCustomCommandFailure(Result result, HttpServletResponse rsp) {
    return false;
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
      ProcessorMetrics metrics, HttpServletRequest req, Instant startTime, boolean success) {
    String eventCreatedOn = req.getHeader(HttpSession.HEADER_EVENT_CREATED_ON);
    Instant now = Instant.now();
    long totalDuration;
    if (Strings.isNullOrEmpty(eventCreatedOn)) {
      totalDuration = 0L;
    } else {
      totalDuration = now.toEpochMilli() - Long.valueOf(eventCreatedOn);
    }
    metrics.recordResult(success);
    metrics.recordProcessingTime(now.toEpochMilli() - startTime.toEpochMilli());
    metrics.recordTotalTime(totalDuration);
  }

  protected static String extractRawId(HttpServletRequest req) {
    String path = req.getRequestURI();
    return path.substring(path.lastIndexOf('/') + 1);
  }
}
