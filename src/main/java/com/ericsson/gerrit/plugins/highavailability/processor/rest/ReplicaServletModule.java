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

import static com.ericsson.gerrit.plugins.highavailability.forwarder.rest.RestForwarder.ALL_CHANGES_FOR_PROJECT;

import com.ericsson.gerrit.plugins.highavailability.payload.EventType;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.google.inject.servlet.ServletModule;
import javax.servlet.http.HttpServletRequest;

public class ReplicaServletModule extends ServletModule {
  @Override
  protected void configureServlets() {
    SkipServlet skipServlet =
        new SkipServlet(
            getProvider(ProcessorMetricsRegistry.class), ReplicaServletModule::eventType);
    serveRegex("/index/account/\\d+$").with(skipServlet);
    serveRegex("/index/change/batch/.*$").with(skipServlet);
    serveRegex("/index/change/.*$").with(skipServlet);
    serveRegex("/index/project/.*$").with(skipServlet);
    serve("/event/*").with(skipServlet);
    serveRegex("/index/group/\\w+$").with(IndexGroupRestApiServlet.class);
    serve("/cache/project_list/*").with(ProjectListApiServlet.class);
    serve("/cache/*").with(CacheRestApiServlet.class);
  }

  private static EventType eventType(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    if (path.startsWith("/index/account/")) {
      return EventType.INDEX_ACCOUNT_UPDATE;
    }
    if (path.startsWith("/index/change/batch/")) {
      return EventType.INDEX_CHANGE_UPDATE_BATCH;
    }
    if (path.startsWith("/index/change/")) {
      if ("DELETE".equals(request.getMethod())) {
        return path.endsWith("~" + ALL_CHANGES_FOR_PROJECT)
            ? EventType.INDEX_CHANGE_DELETION_ALL_OF_PROJECT
            : EventType.INDEX_CHANGE_DELETION;
      }
      return EventType.INDEX_CHANGE_UPDATE;
    }
    if (path.startsWith("/index/project/")) {
      return EventType.INDEX_PROJECT_UPDATE;
    }
    return EventType.EVENT_SENT;
  }
}
