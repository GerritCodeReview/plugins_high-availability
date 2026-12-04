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

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.indexsync.IndexSyncModule;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.IndexForwardedEventHandlerModule;
import com.ericsson.gerrit.plugins.highavailability.processor.jgroups.JGroupsProcessorModule;
import com.google.gerrit.extensions.config.FactoryModule;
import com.google.gerrit.extensions.registration.DynamicItem;
import com.google.gerrit.server.events.EventDispatcher;
import com.google.inject.Scopes;

public class ProcessorModule extends FactoryModule {
  private final Configuration config;

  public ProcessorModule(Configuration config) {
    this.config = config;
  }

  @Override
  protected void configure() {
    bind(AllowedForwardedEventListener.class)
        .to(ConfigurableAllowedEventListeners.class)
        .in(Scopes.SINGLETON);
    DynamicItem.bind(binder(), EventDispatcher.class).to(ForwardedAwareEventBroker.class);
    factory(ProcessorMetricsImpl.Factory.class);
    bind(ProcessorMetricsRegistry.class).in(Scopes.SINGLETON);

    DynamicItem.bind(binder(), CommandProcessor.class).to(CommandProcessorImpl.class);

    switch (config.main().transport()) {
      case JGROUPS -> {
        install(new JGroupsProcessorModule());
      }
      case HTTP, PROVIDED -> {}
    }

    if (config.index().synchronize()) {
      install(new IndexForwardedEventHandlerModule());
      if (config.indexSync().enabled()) {
        install(new IndexSyncModule());
      }
    }
  }
}
