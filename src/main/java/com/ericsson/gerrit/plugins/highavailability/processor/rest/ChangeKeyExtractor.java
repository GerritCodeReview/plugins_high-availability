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

import com.ericsson.gerrit.plugins.highavailability.ChangeKey;
import com.google.common.base.Splitter;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.restapi.BadRequestException;
import com.google.gerrit.extensions.restapi.Url;
import java.util.List;
import javax.servlet.http.HttpServletRequest;

final class ChangeKeyExtractor {

  private ChangeKeyExtractor() {}

  static ChangeKey extract(HttpServletRequest req) throws BadRequestException {
    try {
      List<String> parts =
          Splitter.on('~').splitToList(Url.decode(AbstractRestApiServlet.extractRawId(req)));
      return new ChangeKey(
          Project.nameKey(parts.get(0)), Change.id(Integer.parseInt(parts.get(1))));
    } catch (IndexOutOfBoundsException | NumberFormatException e) {
      throw new BadRequestException("Malformed change ID in the URL.", e);
    }
  }
}
