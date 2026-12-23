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

import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderModule;
import com.ericsson.gerrit.plugins.highavailability.index.IndexModule;
import com.ericsson.gerrit.plugins.highavailability.lock.FileBasedLockManager;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfoModule;
import com.ericsson.gerrit.plugins.highavailability.peers.jgroups.JChannelProviderModule;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorModule;
import com.ericsson.gerrit.plugins.highavailability.processor.ReplicaProcessorModule;
import com.ericsson.gerrit.plugins.highavailability.processor.jgroups.JGroupsProcessorModule;
import com.gerritforge.gerrit.globalrefdb.validation.ProjectDeletedSharedDbCleanup;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.flogger.FluentLogger;
import com.google.gerrit.extensions.events.ProjectDeletedListener;
import com.google.gerrit.extensions.registration.DynamicSet;
import com.google.gerrit.lifecycle.LifecycleModule;
import com.google.gerrit.server.config.GerritIsReplica;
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
  private final boolean isReplica;

  @Inject
  Module(
      Configuration config,
      @GerritServerConfig Config gerritConfig,
      @GerritIsReplica boolean isReplica) {
    this.config = config;
    this.gerritConfig = gerritConfig;
    this.isReplica = isReplica;
  }

  @VisibleForTesting
  Module(Configuration config, Config gerritConfig) {
    this(config, gerritConfig, false);
  }

  @Override
  protected void configure() {
    install(new EnvModule());
    if (isReplica) {
      configureReplica();
    } else {
      configurePrimary();
    }
  }

  private void configurePrimary() {
    validateCacheConfiguration();
    install(new FileBasedLockManager.Module());

    if (config.main().isForwarder()) {
      install(new ForwarderModule(config));
    }

    if (config.main().isReceiver()) {
      install(new ProcessorModule(config));
    }

    switch (config.main().transport()) {
      case HTTP -> {
        install(new PeerInfoModule(config.peerInfo().strategy()));
      }
      case JGROUPS -> {
        install(new JChannelProviderModule());
        install(new JGroupsProcessorModule(config));
      }
      case PROVIDED -> {
        // Plugins adding additional transport modes will have to install additional
        // transport-specific modules themselves in their main module.
      }
    }
    if (config.index().synchronize()) {
      install(new IndexModule());
    }

    if (config.sharedRefDb().getSharedRefDb().isEnabled()) {
      listener().to(PluginStartup.class);
      DynamicSet.bind(binder(), ProjectDeletedListener.class)
          .to(ProjectDeletedSharedDbCleanup.class);
    }
  }

  private void configureReplica() {
    install(new ReplicaProcessorModule());
    switch (config.main().transport()) {
      case HTTP -> {
        if (config.peerInfo().strategy() == Configuration.PeerInfoStrategy.JGROUPS) {
          install(new PeerInfoModule(config.peerInfo().strategy(), true));
        }
      }
      case JGROUPS -> {
        install(new JChannelProviderModule());
        install(new JGroupsProcessorModule(config));
      }
      case PROVIDED -> {
        // Additional transports are installed by the providing plugin.
      }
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
