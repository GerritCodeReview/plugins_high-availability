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

package com.ericsson.gerrit.plugins.highavailability.processor.rest;

import com.ericsson.gerrit.plugins.highavailability.payload.EventType;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.google.common.flogger.FluentLogger;
import com.google.inject.Provider;
import java.io.IOException;
import java.util.function.Function;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

class SkipServlet extends HttpServlet {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();
  private static final long serialVersionUID = 1L;
  private final Provider<ProcessorMetricsRegistry> metrics;
  private final Function<HttpServletRequest, EventType> eventType;

  SkipServlet(
      Provider<ProcessorMetricsRegistry> metrics,
      Function<HttpServletRequest, EventType> eventType) {
    this.metrics = metrics;
    this.eventType = eventType;
  }

  @Override
  protected void service(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    AbstractRestApiServlet.setHeaders(response);
    metrics.get().get(eventType.apply(request)).recordSkipped();
    log.atFine().log("Intentionally skipping %s %s", request.getMethod(), request.getRequestURI());
    response.setStatus(HttpServletResponse.SC_NO_CONTENT);
  }
}
