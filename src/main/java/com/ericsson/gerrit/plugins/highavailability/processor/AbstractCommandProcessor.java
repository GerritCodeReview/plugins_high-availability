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
import com.google.common.flogger.FluentLogger;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

public abstract class AbstractCommandProcessor implements CommandProcessor {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();
  private final ProcessorMetricsRegistry metricsRegistry;

  protected AbstractCommandProcessor(ProcessorMetricsRegistry metricsRegistry) {
    this.metricsRegistry = metricsRegistry;
  }

  @Override
  public final CompletableFuture<Boolean> handle(Command command) throws Exception {
    ProcessorMetrics metrics = metricsRegistry.get(command.type);
    Instant start = Instant.now();
    CompletableFuture<Boolean> result;
    try {
      result = process(command);
    } catch (UnsupportedCommandException skipped) {
      metrics.recordSkipped();
      log.atFine().log("Intentionally skipping %s", command.type);
      return CompletableFuture.completedFuture(true);
    } catch (Exception error) {
      log.atSevere().withCause(error).log("Error processing command %s", command);
      metrics.record(command.eventCreatedOn, start, false);
      throw error;
    }
    return result.whenComplete(
        (success, error) -> {
          if (error != null) {
            log.atSevere().withCause(error).log("Error processing command %s", command);
          }
          metrics.record(
              command.eventCreatedOn, start, error == null && Boolean.TRUE.equals(success));
        });
  }

  protected abstract CompletableFuture<Boolean> process(Command command) throws Exception;
}
