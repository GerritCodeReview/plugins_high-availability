// Copyright (C) 2015 The Android Open Source Project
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

package com.ericsson.gerrit.plugins.highavailability;

import com.ericsson.gerrit.plugins.highavailability.health.HealthServletModule;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.ReplicaServletModule;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.RestForwarderServletModule;
import com.ericsson.gerrit.plugins.highavailability.websession.file.FileBasedWebsessionModule;
import com.google.gerrit.extensions.registration.DynamicSet;
import com.google.gerrit.httpd.AllRequestFilter;
import com.google.gerrit.server.config.GerritIsReplica;
import com.google.inject.Inject;
import com.google.inject.Scopes;
import com.google.inject.servlet.ServletModule;

class HttpModule extends ServletModule {
  private final Configuration config;
  private final boolean isReplica;

  @Inject
  HttpModule(Configuration config, @GerritIsReplica boolean isReplica) {
    this.config = config;
    this.isReplica = isReplica;
  }

  @Override
  protected void configureServlets() {
    if (isReplica) {
      if (config.main().transport() == Configuration.Transport.HTTP) {
        install(new ReplicaServletModule());
      }
    } else {
      if (config.main().isReceiver() && config.main().transport() == Configuration.Transport.HTTP) {
        install(new RestForwarderServletModule(config));
      }
      if (config.websession().synchronize()) {
        install(new FileBasedWebsessionModule());
      }
    }
    if (config.healthCheck().enabled()) {
      install(new HealthServletModule());
    }
    DynamicSet.bind(binder(), AllRequestFilter.class)
        .to(XGerritInstanceFilter.class)
        .in(Scopes.SINGLETON);
  }
}
