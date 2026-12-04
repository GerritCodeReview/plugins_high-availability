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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessorImpl;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsImpl;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.event.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexProjectHandler;
import org.junit.Before;
import org.mockito.Mock;

public abstract class AbstractProcessorRestApiServletTest {
  @Mock protected ForwardedIndexChangeHandler indexChangeHandlerMock;
  @Mock protected ForwardedIndexBatchChangeHandler indexBatchChangeHandlerMock;
  @Mock protected ForwardedIndexAccountHandler indexAccountHandlerMock;
  @Mock protected ForwardedIndexGroupHandler indexGroupHandlerMock;
  @Mock protected ForwardedIndexProjectHandler indexProjectHandlerMock;
  @Mock protected ForwardedProjectListUpdateHandler projectListUpdateHandlerMock;
  @Mock protected ForwardedCacheEvictionHandler cacheEvictionHandlerMock;
  @Mock protected ForwardedEventHandler eventHandlerMock;
  @Mock protected ProcessorMetricsRegistry metricsRegistryMock;
  @Mock protected ProcessorMetricsImpl metrics;
  @Mock private CacheKeyJsonParser cacheKeyJsonParser;

  protected CommandProcessor processor;

  @Before
  public void setUpMocks() {
    when(metricsRegistryMock.get(any())).thenReturn(metrics);
    processor =
        new CommandProcessorImpl(
            indexChangeHandlerMock,
            indexBatchChangeHandlerMock,
            indexAccountHandlerMock,
            indexGroupHandlerMock,
            indexProjectHandlerMock,
            cacheEvictionHandlerMock,
            eventHandlerMock,
            projectListUpdateHandlerMock,
            metricsRegistryMock,
            cacheKeyJsonParser);
  }
}
