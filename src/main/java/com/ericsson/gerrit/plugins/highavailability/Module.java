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

import com.ericsson.gerrit.plugins.highavailability.cache.CacheModule;
import com.ericsson.gerrit.plugins.highavailability.event.EventModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessorImpl;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.ForwarderCommandsModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.jgroups.JGroupsForwarderModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.rest.RestForwarderModule;
import com.ericsson.gerrit.plugins.highavailability.index.IndexModule;
import com.ericsson.gerrit.plugins.highavailability.indexsync.IndexSyncModule;
import com.ericsson.gerrit.plugins.highavailability.lock.FileBasedLockManager;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfoModule;
import com.gerritforge.gerrit.globalrefdb.validation.ProjectDeletedSharedDbCleanup;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.flogger.FluentLogger;
import com.google.gerrit.extensions.events.ProjectDeletedListener;
import com.google.gerrit.extensions.registration.DynamicItem;
import com.google.gerrit.extensions.registration.DynamicSet;
import com.google.gerrit.lifecycle.LifecycleModule;
import com.google.gerrit.server.config.GerritServerConfig;
import com.google.inject.Inject;
import com.google.inject.Provides;
import com.google.inject.ProvisionException;
import com.google.inject.Singleton;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.eclipse.jgit.lib.Config;

class Module extends LifecycleModule {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();
  private final Configuration config;
  private final Config gerritConfig;

  @Inject
  Module(Configuration config, @GerritServerConfig Config gerritConfig) {
    this.config = config;
    this.gerritConfig = gerritConfig;
  }

  @Override
  protected void configure() {
    validateCacheConfiguration();
    install(new EnvModule());
    install(new ForwarderModule());
    install(new FileBasedLockManager.Module());

    DynamicItem.bind(binder(), CommandProcessor.class).to(CommandProcessorImpl.class);

    switch (config.main().transport()) {
      case HTTP -> {
        install(new RestForwarderModule());
        install(new PeerInfoModule(config.peerInfo().strategy()));
      }
      case JGROUPS -> {
        install(new ForwarderCommandsModule());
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
      install(new IndexModule());
      if (config.indexSync().enabled()) {
        install(new IndexSyncModule());
      }
    }

    if (config.sharedRefDb().getSharedRefDb().isEnabled()) {
      listener().to(PluginStartup.class);
      DynamicSet.bind(binder(), ProjectDeletedListener.class)
          .to(ProjectDeletedSharedDbCleanup.class);
    }
  }

  @VisibleForTesting
  void validateCacheConfiguration() {
    if (config.cache().synchronize() && gerritConfig.getInt("cache", "threads", -1) != 0) {
      String message = "Cache synchronization requires cache.threads = 0 in gerrit.config";
      log.atSevere().log("%s", message);
      throw new ProvisionException(message);
    }
  }

  @Provides
  @Singleton
  @SharedDirectory
  Path getSharedDirectory() throws IOException {
    Path sharedDirectoryPath = config.main().sharedDirectory();
    Files.createDirectories(sharedDirectoryPath);
    return sharedDirectoryPath;
  }
}
