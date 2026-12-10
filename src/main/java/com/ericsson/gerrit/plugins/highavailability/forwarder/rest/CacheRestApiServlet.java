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

import com.ericsson.gerrit.plugins.highavailability.forwarder.EventType;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.AbstractRestApiServlet.Method;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.io.IOException;
import javax.servlet.http.HttpServletRequest;

@Singleton
class CacheRestApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  @Inject
  CacheRestApiServlet(CommandProcessor processor, ProcessorMetricsRegistry metricRegistry) {
    super(processor, metricRegistry);
  }

  @Override
  public Command getPostCommand(HttpServletRequest req) throws RestApiException {
    String cacheName = extractRawId(req);
    try {
      String json = readRequestBody(req);
      ForwardedMessageLogger.log(req, json);
      return new EvictCache(cacheName, json, getEventCreatedOnFromHeader(req));
    } catch (IOException e) {
      throw new BadRequestException("Failed to parse EvictCache command", e);
    }
  }

  @Override
  EventType getEventType(Method method) {
    return EventType.CACHE_EVICTION;
  }
}
