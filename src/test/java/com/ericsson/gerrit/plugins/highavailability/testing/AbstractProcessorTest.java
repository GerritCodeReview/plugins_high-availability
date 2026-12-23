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

package com.ericsson.gerrit.plugins.highavailability.testing;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEFAULTS;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.CommandsModule;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.processor.CommandProcessorImpl;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.event.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexProjectHandler;
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.extensions.registration.PrivateInternals_DynamicMapImpl;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.server.cache.CacheDef;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gson.Gson;
import com.google.inject.TypeLiteral;
import com.google.inject.util.Providers;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.Before;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

@RunWith(MockitoJUnitRunner.class)
public abstract class AbstractProcessorTest {
  @Mock protected ForwardedIndexChangeHandler indexChangeHandlerMock;
  @Mock protected ForwardedIndexBatchChangeHandler indexBatchChangeHandlerMock;
  @Mock protected ForwardedIndexAccountHandler indexAccountHandlerMock;
  @Mock protected ForwardedIndexGroupHandler indexGroupHandlerMock;
  @Mock protected ForwardedIndexProjectHandler indexProjectHandlerMock;
  @Mock protected ForwardedProjectListUpdateHandler projectListUpdateHandlerMock;
  @Mock protected ForwardedCacheEvictionHandler cacheEvictionHandlerMock;
  @Mock protected ForwardedEventHandler eventHandlerMock;
  @Mock protected ProcessorMetricsRegistry metricsRegistryMock;
  @Mock protected ProcessorMetrics metrics;

  private CommandsModule ForwarderCommandsModule;
  protected final Gson gson =
      ForwarderCommandsModule.buildCommandsGson(new EventGsonProvider().get());
  protected final CacheKeyJsonParser cacheKeyJsonParser =
      new CacheKeyJsonParser(cacheDefinitions(), gson);

  protected CommandProcessor processor;
  private List<Object> allHandlers;

  @Before
  public void setUpMocks() throws Exception {
    allHandlers =
        List.of(
            indexChangeHandlerMock,
            indexBatchChangeHandlerMock,
            indexAccountHandlerMock,
            indexGroupHandlerMock,
            indexProjectHandlerMock,
            cacheEvictionHandlerMock,
            eventHandlerMock,
            projectListUpdateHandlerMock);
    // Subclasses exercise different handlers or skip processing, so shared defaults may be unused.
    lenient().when(metricsRegistryMock.get(any())).thenReturn(metrics);
    lenient().when(indexAccountHandlerMock.index(any())).thenReturn(done());
    lenient().when(indexChangeHandlerMock.index(any(), any(), any())).thenReturn(done());
    lenient().when(indexChangeHandlerMock.delete(any(), any())).thenReturn(done());
    lenient().when(indexChangeHandlerMock.deleteAllForProject(any())).thenReturn(done());
    lenient().when(indexBatchChangeHandlerMock.index(any(), any(), any())).thenReturn(done());
    lenient().when(indexGroupHandlerMock.index(any())).thenReturn(done());
    lenient().when(indexProjectHandlerMock.index(any())).thenReturn(done());

    processor = createProcessor();
  }

  protected CommandProcessor createProcessor() {
    return new CommandProcessorImpl(
        indexChangeHandlerMock,
        indexBatchChangeHandlerMock,
        indexAccountHandlerMock,
        indexGroupHandlerMock,
        indexProjectHandlerMock,
        cacheEvictionHandlerMock,
        cacheKeyJsonParser,
        eventHandlerMock,
        projectListUpdateHandlerMock,
        metricsRegistryMock);
  }

  @SuppressWarnings("unchecked")
  protected DynamicMap<CacheDef<?, ?>> cacheDefinitions() {
    PrivateInternals_DynamicMapImpl<CacheDef<?, ?>> cacheDefs =
        (PrivateInternals_DynamicMapImpl<CacheDef<?, ?>>) DynamicMap.<CacheDef<?, ?>>emptyMap();
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      CacheDef<?, ?> cacheDef =
          mock(
              CacheDef.class,
              invocation ->
                  switch (invocation.getMethod().getName()) {
                    case "keyType" -> TypeLiteral.get(cacheCase.keyType());
                    default -> RETURNS_DEFAULTS.answer(invocation);
                  });
      RegistrationHandle unused =
          cacheDefs.put(cacheCase.pluginName(), cacheCase.name(), Providers.of(cacheDef));
    }
    return cacheDefs;
  }

  private static CompletableFuture<Boolean> done() {
    return CompletableFuture.completedFuture(true);
  }

  protected void verifyOtherHandlersNotUsed(Object onlyUsedHandler) {
    for (Object handler : allHandlers) {
      if (handler != onlyUsedHandler) {
        verifyNoInteractions(handler);
      }
    }
  }
}
