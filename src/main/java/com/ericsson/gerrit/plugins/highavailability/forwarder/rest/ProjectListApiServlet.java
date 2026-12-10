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

import com.ericsson.gerrit.plugins.highavailability.forwarder.EventType;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.RemoveFromProjectList;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.AbstractRestApiServlet.Method;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.extensions.restapi.Url;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import javax.servlet.http.HttpServletRequest;

@Singleton
class ProjectListApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  @Inject
  ProjectListApiServlet(CommandProcessor processor, ProcessorMetricsRegistry metricRegistry) {
    super(processor, metricRegistry);
  }

  @Override
  public Command getPostCommand(HttpServletRequest req) throws RestApiException {
    ForwardedMessageLogger.log(req, null);
    String projectName = Url.decode(extractRawId(req));
    return new AddToProjectList(projectName, getEventCreatedOnFromHeader(req));
  }

  @Override
  public Command getDeleteCommand(HttpServletRequest req) throws RestApiException {
    ForwardedMessageLogger.log(req, null);
    String projectName = Url.decode(extractRawId(req));
    return new RemoveFromProjectList(projectName, getEventCreatedOnFromHeader(req));
  }

  @Override
  EventType getEventType(Method method) {
    return switch (method) {
      case POST -> EventType.PROJECT_LIST_ADDITION;
      case DELETE -> EventType.PROJECT_LIST_DELETION;
    };
  }
}
