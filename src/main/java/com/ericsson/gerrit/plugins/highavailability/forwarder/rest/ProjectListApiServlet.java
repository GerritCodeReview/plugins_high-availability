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
import com.google.gerrit.extensions.restapi.MethodNotAllowedException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.extensions.restapi.Url;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import javax.servlet.http.HttpServletRequest;

@Singleton
class ProjectListApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  @Inject
  ProjectListApiServlet(ProcessorMetricsRegistry metricRegistry, CommandProcessor processor) {
    super(
        metricRegistry,
        EventType.PROJECT_LIST_ADDITION,
        EventType.PROJECT_LIST_DELETION,
        processor);
  }

  @Override
  public Command getCommand(HttpServletRequest req) throws RestApiException {
    ForwardedMessageLogger.log(req, null);
    String projectName = Url.decode(extractRawId(req));
    if (req.getMethod().equals("POST")) {
      return new AddToProjectList(projectName, getEventCreatedOnFromHeader(req));
    } else if (req.getMethod().equals("DELETE")) {
      return new RemoveFromProjectList(projectName, getEventCreatedOnFromHeader(req));
    }
    throw new MethodNotAllowedException(
        "Only POST and DELETE allowed for project list event forwarding.");
  }
}
