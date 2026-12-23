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

import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.RemoveFromProjectList;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexGroupHandler;
import com.google.gerrit.entities.AccountGroup;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.util.concurrent.CompletableFuture;

@Singleton
public class ReplicaCommandProcessor extends AbstractCommandProcessor {
  private final ForwardedIndexGroupHandler groupHandler;
  private final ForwardedCacheEvictionHandler cacheHandler;
  private final ForwardedProjectListUpdateHandler projectListHandler;
  private final CacheKeyJsonParser cacheKeyParser;

  @Inject
  public ReplicaCommandProcessor(
      ForwardedIndexGroupHandler groupHandler,
      ForwardedCacheEvictionHandler cacheHandler,
      ForwardedProjectListUpdateHandler projectListHandler,
      CacheKeyJsonParser cacheKeyParser,
      ProcessorMetricsRegistry metricsRegistry) {
    super(metricsRegistry);
    this.groupHandler = groupHandler;
    this.cacheHandler = cacheHandler;
    this.projectListHandler = projectListHandler;
    this.cacheKeyParser = cacheKeyParser;
  }

  @Override
  protected CompletableFuture<Boolean> process(Command command) throws Exception {
    return switch (command) {
      case IndexGroup group -> groupHandler.index(AccountGroup.uuid(group.getUuid()));
      case EvictCache cache -> {
        cacheHandler.evict(
            CacheEntry.from(
                cache.getCacheName(),
                cacheKeyParser.fromJson(cache.getCacheName(), cache.getKeyJson())));
        yield CompletableFuture.completedFuture(true);
      }
      case AddToProjectList add -> {
        projectListHandler.update(add.getProjectName(), false);
        yield CompletableFuture.completedFuture(true);
      }
      case RemoveFromProjectList remove -> {
        projectListHandler.update(remove.getProjectName(), true);
        yield CompletableFuture.completedFuture(true);
      }
      default -> throw new UnsupportedCommandException(command);
    };
  }
}
