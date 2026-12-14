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

package com.ericsson.gerrit.plugins.highavailability.processor;

import com.ericsson.gerrit.plugins.highavailability.index.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexChange;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.RemoveFromProjectList;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.rest.CacheKeyJsonParser;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.flogger.FluentLogger;
import com.google.gerrit.entities.AccountGroup;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

@Singleton
public class ReplicaCommandProcessor implements CommandProcessor {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();

  private final ForwardedIndexGroupHandler indexGroupHandler;
  private final ForwardedCacheEvictionHandler cacheEvictionHandler;
  private final ForwardedProjectListUpdateHandler projectListUpdateHandler;
  private final ProcessorMetricsRegistry metricRegistry;
  private final CacheKeyJsonParser cacheKeyJsonParser;

  @Inject
  @VisibleForTesting
  public ReplicaCommandProcessor(
      ForwardedIndexGroupHandler indexGroupHandler,
      ForwardedCacheEvictionHandler cacheEvictionHandler,
      ForwardedProjectListUpdateHandler projectListUpdateHandler,
      ProcessorMetricsRegistry metricRegistry,
      CacheKeyJsonParser cacheKeyJsonParser) {
    this.indexGroupHandler = indexGroupHandler;
    this.cacheEvictionHandler = cacheEvictionHandler;
    this.projectListUpdateHandler = projectListUpdateHandler;
    this.metricRegistry = metricRegistry;
    this.cacheKeyJsonParser = cacheKeyJsonParser;
  }

  @Override
  public CompletableFuture<Boolean> handle(Command cmd) throws Exception {
    ProcessorMetricsImpl metrics = metricRegistry.get(cmd.type);
    Instant startTime = Instant.now();

    CompletableFuture<Boolean> result;
    try {
      result =
          switch (cmd) {
            case EvictCache evictCache -> {
              cacheEvictionHandler.evict(
                  CacheEntry.from(
                      evictCache.getCacheName(),
                      cacheKeyJsonParser.fromJson(
                          evictCache.getCacheName(), evictCache.getKeyJson())));
              yield CompletableFuture.completedFuture(true);
            }
            case AddToProjectList addToProjectList -> {
              projectListUpdateHandler.update(addToProjectList.getProjectName(), false);
              yield CompletableFuture.completedFuture(true);
            }
            case RemoveFromProjectList removeFromProjectList -> {
              projectListUpdateHandler.update(removeFromProjectList.getProjectName(), true);
              yield CompletableFuture.completedFuture(true);
            }
            case IndexGroup indexGroup ->
                indexGroupHandler.index(AccountGroup.uuid(indexGroup.getUuid()));
            default -> {
              log.atFinest().log(
                  "Ignored forwarded command %s uninteresting for Gerrit Replica.", cmd);
              yield CompletableFuture.completedFuture(true);
            }
          };
    } catch (Exception e) {
      log.atSevere().withCause(e).log("Error processing command %s", cmd);
      metrics.record(cmd.eventCreatedOn, startTime, false);
      throw e;
    }

    return result.whenComplete(
        (res, ex) -> {
          if (ex != null) {
            log.atSevere().withCause(ex).log("Error processing command %s", cmd);
          }
          metrics.record(cmd.eventCreatedOn, startTime, ex == null && Boolean.TRUE.equals(res));
        });
  }

  private static ChangeIndexEvent toChangeIndexEvent(IndexChange cmd) {
    return new ChangeIndexEvent(cmd.eventCreatedOn, cmd.targetSha, cmd.metaSha);
  }
}
