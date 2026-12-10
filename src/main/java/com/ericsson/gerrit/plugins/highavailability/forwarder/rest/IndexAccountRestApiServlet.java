// Copyright (C) 2017 The Android Open Source Project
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
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.AbstractRestApiServlet.Method;
import com.google.gerrit.entities.Account;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.RestApiException;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import javax.servlet.http.HttpServletRequest;

@Singleton
class IndexAccountRestApiServlet extends AbstractRestApiServlet {
  private static final long serialVersionUID = -1L;

  @Inject
  IndexAccountRestApiServlet(CommandProcessor processor, ProcessorMetricsRegistry metricRegistry) {
    super(processor, metricRegistry);
  }

  @Override
  public Command getPostCommand(HttpServletRequest req) throws RestApiException {
    try {
      Account.Id id = Account.id(Integer.parseInt(extractRawId(req)));
      ForwardedMessageLogger.log(req, null);
      return new IndexAccount(id.get(), getEventCreatedOnFromHeader(req));
    } catch (NumberFormatException e) {
      throw new BadRequestException("Unable to parse forwarded IndexAccount command", e);
    }
  }

  @Override
  EventType getEventType(Method method) {
    return EventType.INDEX_ACCOUNT_UPDATE;
  }
}
