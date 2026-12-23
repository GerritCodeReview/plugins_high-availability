// Copyright (C) 2023 The Android Open Source Project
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

package com.ericsson.gerrit.plugins.highavailability.peers.jgroups;

import com.google.gerrit.lifecycle.LifecycleModule;
import com.google.inject.Scopes;
import org.jgroups.JChannel;
import org.jgroups.blocks.MessageDispatcher;

public class JChannelProviderModule extends LifecycleModule {
  private final boolean discoveryOnly;

  public JChannelProviderModule() {
    this(false);
  }

  public JChannelProviderModule(boolean discoveryOnly) {
    this.discoveryOnly = discoveryOnly;
  }

  @Override
  protected void configure() {
    if (!discoveryOnly) {
      bind(MessageDispatcher.class)
          .toProvider(MessageDispatcherProvider.class)
          .in(Scopes.SINGLETON);
      listener().to(OnStartStop.class);
    }
    bind(JChannel.class).toProvider(JChannelProvider.class);
  }
}
