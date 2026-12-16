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

package com.ericsson.gerrit.plugins.highavailability.forwarder.commands;

import com.ericsson.gerrit.plugins.highavailability.forwarder.InstantTypeAdapter;
import com.google.common.annotations.VisibleForTesting;
import com.google.gerrit.entities.Account;
import com.google.gerrit.server.events.EventGson;
import com.google.gson.Gson;
import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import java.time.Instant;

public class ForwarderCommandsModule extends AbstractModule {
  @Provides
  @Singleton
  @CommandsGson
  @VisibleForTesting
  public static Gson buildCommandsGson(@EventGson Gson eventGson) {
    return eventGson
        .newBuilder()
        .registerTypeAdapter(Command.class, new CommandDeserializer())
        .registerTypeAdapter(Instant.class, new InstantTypeAdapter())
        .registerTypeAdapter(Account.Id.class, new AccountIdTypeAdapter())
        .create();
  }
}
