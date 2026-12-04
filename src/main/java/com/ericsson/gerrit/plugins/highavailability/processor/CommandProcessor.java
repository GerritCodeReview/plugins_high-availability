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

package com.ericsson.gerrit.plugins.highavailability.processor;

import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import java.util.concurrent.CompletableFuture;

/** Processes commands received from other nodes */
public interface CommandProcessor {

  /**
   * Processes the given command.
   *
   * @param cmd the command to process
   * @return a future that completes with true if the command was successfully processed, false
   *     otherwise
   * @throws Exception Exception during triggering command processing. Asynchronous tasks may still
   *     fail. Check the returned CompletableFuture for exceptions during asynchronous task
   *     execution.
   */
  CompletableFuture<Boolean> handle(Command cmd) throws Exception;
}
