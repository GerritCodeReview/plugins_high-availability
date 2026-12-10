// Copyright (C) 2021 The Android Open Source Project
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

import com.ericsson.gerrit.plugins.highavailability.ChangeKey;
import com.ericsson.gerrit.plugins.highavailability.forwarder.EventType;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexChange;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.io.IOException;
import javax.servlet.http.HttpServletRequest;

@Singleton
class IndexBatchChangeRestApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  private final ChangeIndexEventParser parser;

  @Inject
  IndexBatchChangeRestApiServlet(
      CommandProcessor processor,
      ChangeIndexEventParser parser,
      ProcessorMetricsRegistry metricRegistry) {
    super(processor, metricRegistry);
    this.parser = parser;
  }

  @Override
  public Command getPostCommand(HttpServletRequest req) throws RestApiException {
    ChangeKey id = ChangeKeyExtractor.extract(req);
    try {
      String body = readRequestBody(req);
      ForwardedMessageLogger.log(req, body);
      return new IndexChange.BatchUpdate(id.project().get(), id.id().get(), parser.parse(body));
    } catch (IOException e) {
      throw new BadRequestException(
          "Unable to read forwarded IndexChange.BatchUpdate request body", e);
    }
  }

  @Override
  EventType getEventType(Method method) {
    return EventType.INDEX_CHANGE_UPDATE_BATCH;
  }
}
