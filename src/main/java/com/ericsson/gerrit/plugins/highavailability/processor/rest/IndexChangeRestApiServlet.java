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

import static com.ericsson.gerrit.plugins.highavailability.forwarder.rest.RestForwarder.ALL_CHANGES_FOR_PROJECT;

import com.ericsson.gerrit.plugins.highavailability.ChangeKey;
import com.ericsson.gerrit.plugins.highavailability.payload.EventType;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.DeleteAllProjectChangesFromIndex;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexChange;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.io.IOException;
import javax.servlet.http.HttpServletRequest;

@Singleton
public class IndexChangeRestApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  private final ChangeIndexEventParser parser;

  @Inject
  public IndexChangeRestApiServlet(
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
      return new IndexChange.Update(id.project().get(), id.id().get(), parser.parse(body));
    } catch (IOException e) {
      throw new BadRequestException("Unable to read forwarded IndexChange.Update request body", e);
    }
  }

  @Override
  public Command getDeleteCommand(HttpServletRequest req) throws RestApiException {
    ChangeKey id = ChangeKeyExtractor.extract(req);
    ForwardedMessageLogger.log(req, null);
    if (id.id().get() == ALL_CHANGES_FOR_PROJECT) {
      return new DeleteAllProjectChangesFromIndex(
          id.project().get(), getEventCreatedOnFromHeader(req));
    }
    return new IndexChange.Delete(
        id.project().get(), id.id().get(), getEventCreatedOnFromHeader(req));
  }

  @Override
  EventType getEventType(Method method) {
    return switch (method) {
      case POST -> EventType.INDEX_CHANGE_UPDATE;
      case DELETE -> EventType.INDEX_CHANGE_DELETION;
    };
  }
}
