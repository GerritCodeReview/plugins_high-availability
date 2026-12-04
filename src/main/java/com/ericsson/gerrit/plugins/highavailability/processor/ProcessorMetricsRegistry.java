// Copyright (C) 2025 The Android Open Source Project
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

import com.ericsson.gerrit.plugins.highavailability.payload.EventType;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

@Singleton
public class ProcessorMetricsRegistry {

  private final ProcessorMetricsImpl.Factory metricsFactory;

  private Map<EventType, ProcessorMetricsImpl> metrics = new HashMap<>();

  @Inject
  public ProcessorMetricsRegistry(ProcessorMetricsImpl.Factory metricsFactory) {
    this.metricsFactory = metricsFactory;
    this.putAll(Arrays.asList(EventType.values()));
  }

  public ProcessorMetricsImpl get(EventType eventType) {
    return metrics.get(eventType);
  }

  public void put(EventType task) {
    metrics.put(task, metricsFactory.create(task));
  }

  public void putAll(Collection<EventType> eventTypes) {
    for (EventType eventType : eventTypes) {
      put(eventType);
    }
  }
}
