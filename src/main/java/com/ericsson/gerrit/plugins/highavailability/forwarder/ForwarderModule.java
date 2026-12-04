// Copyright (C) 2017 The Android Open Source Project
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

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.jgroups.JGroupsForwarderModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.listeners.cache.CacheModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.listeners.event.EventModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.listeners.index.IndexListenerModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.RestForwarderModule;
import com.ericsson.gerrit.plugins.highavailability.indexsync.IndexSyncModule;
import com.google.gerrit.extensions.config.FactoryModule;
import com.google.gerrit.extensions.registration.DynamicItem;
import com.google.inject.Scopes;

public class ForwarderModule extends FactoryModule {
  private final Configuration config;

  public ForwarderModule(Configuration config) {
    this.config = config;
  }

  @Override
  protected void configure() {
    factory(ForwarderMetrics.Factory.class);
    bind(ForwarderMetricsRegistry.class).in(Scopes.SINGLETON);

    switch (config.main().transport()) {
      case HTTP -> {
        install(new RestForwarderModule());
      }
      case JGROUPS -> {
        install(new JGroupsForwarderModule());
      }
      case PROVIDED -> {
        // Bind default no-op implementation
        // Transport will be provided by another plugin
        DynamicItem.bind(binder(), Forwarder.class).to(NoForwarder.class);
      }
    }

    if (config.cache().synchronize()) {
      install(new CacheModule());
    }
    if (config.event().synchronize()) {
      install(new EventModule());
    }
    if (config.index().synchronize()) {
      install(new IndexListenerModule());
      if (config.indexSync().enabled()) {
        install(new IndexSyncModule());
      }
    }
  }
}
