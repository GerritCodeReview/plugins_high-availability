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

package com.ericsson.gerrit.plugins.highavailability.forwarder;

import com.google.gerrit.common.Nullable;
import java.time.Instant;

public class NoProcessorMetrics implements ProcessorMetrics {

  public NoProcessorMetrics() {}

  @Override
  public void recordResult(boolean isSuccessful) {}

  @Override
  public void recordProcessingTime(Long processingTime) {}

  @Override
  public void recordTotalTime(Long totalTime) {}

  @Override
  public void record(@Nullable Instant eventCreatedOn, Instant startTime, boolean success) {}
}
