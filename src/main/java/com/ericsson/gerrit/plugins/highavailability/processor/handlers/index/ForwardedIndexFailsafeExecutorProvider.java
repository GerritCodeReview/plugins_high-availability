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

package com.ericsson.gerrit.plugins.highavailability.processor.handlers.index;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.ExecutorProvider;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor.Result;
import com.google.common.flogger.FluentLogger;
import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.Singleton;
import dev.failsafe.Failsafe;
import dev.failsafe.FailsafeExecutor;
import dev.failsafe.RetryPolicy;
import java.io.IOException;

@Singleton
public class ForwardedIndexFailsafeExecutorProvider implements Provider<FailsafeExecutor<Result>> {
  protected static final FluentLogger log = FluentLogger.forEnclosingClass();
  private final Configuration cfg;
  private final ExecutorProvider indexExecutorProvider;

  @Inject
  public ForwardedIndexFailsafeExecutorProvider(
      Configuration cfg, @ForwardedIndexExecutor ExecutorProvider indexExecutorProvider) {
    this.cfg = cfg;
    this.indexExecutorProvider = indexExecutorProvider;
  }

  @Override
  public FailsafeExecutor<Result> get() {
    RetryPolicy<Result> retryPolicy =
        RetryPolicy.<Result>builder()
            .withMaxAttempts(cfg.index().maxTries())
            .withDelay(cfg.index().retryInterval())
            .onRetry(e -> log.atFine().log("Retrying event %s", e))
            .onRetriesExceeded(
                e ->
                    log.atWarning().log(
                        "%d index retries exceeded for event %s", cfg.index().maxTries(), e))
            .handleResultIf(res -> !res.success())
            .abortOn(IOException.class)
            .build();
    return Failsafe.with(retryPolicy).with(indexExecutorProvider.get());
  }
}
