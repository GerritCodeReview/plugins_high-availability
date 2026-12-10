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

import static com.google.common.net.MediaType.JSON_UTF_8;

import com.ericsson.gerrit.plugins.highavailability.forwarder.EventType;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandsGson;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.PostEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.AbstractRestApiServlet.Method;
import com.google.common.net.MediaType;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.gerrit.server.events.Event;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.io.IOException;
import javax.servlet.http.HttpServletRequest;

@Singleton
class EventRestApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  public static class UnsupportedMediaTypeException extends RestApiException {
    private static final long serialVersionUID = 1L;

    public UnsupportedMediaTypeException(String msg) {
      super(msg);
    }
  }

  private final Gson gson;

  @Inject
  EventRestApiServlet(
      @CommandsGson Gson gson,
      CommandProcessor processor,
      ProcessorMetricsRegistry metricRegistry) {
    super(processor, metricRegistry);
    this.gson = gson;
  }

  @Override
  public Command getPostCommand(HttpServletRequest req) throws RestApiException {
    try {
      if (req.getContentType() == null || !MediaType.parse(req.getContentType()).is(JSON_UTF_8)) {
        throw new UnsupportedMediaTypeException("Expecting " + JSON_UTF_8 + " content type");
      }
      String body = readRequestBody(req);
      ForwardedMessageLogger.log(req, body);
      Event event = gson.fromJson(body, Event.class);
      return new PostEvent(event, getEventCreatedOnFromHeader(req));
    } catch (IllegalArgumentException | IOException | JsonParseException e) {
      throw new BadRequestException("Unable to parse forwarded event", e);
    }
  }

  @Override
  EventType getEventType(Method method) {
    return EventType.EVENT_SENT;
  }
}
