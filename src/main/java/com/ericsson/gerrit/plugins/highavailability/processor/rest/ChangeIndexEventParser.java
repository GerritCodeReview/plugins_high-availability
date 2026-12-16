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

import com.ericsson.gerrit.plugins.highavailability.index.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.CommandsGson;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.inject.Inject;
import com.google.inject.Singleton;

@Singleton
public class ChangeIndexEventParser {

  private final Gson gson;

  @Inject
  public ChangeIndexEventParser(@CommandsGson Gson gson) {
    this.gson = gson;
  }

  ChangeIndexEvent parse(String body) throws BadRequestException {
    try {
      return gson.fromJson(body, ChangeIndexEvent.class);
    } catch (JsonParseException e) {
      throw new BadRequestException("Unable to parse ChangeIndexEvent.", e);
    } catch (RuntimeException e) {
      if (e.getCause() instanceof NullPointerException npe) {
        throw new BadRequestException(npe.getMessage(), e);
      }
      throw e;
    }
  }
}
