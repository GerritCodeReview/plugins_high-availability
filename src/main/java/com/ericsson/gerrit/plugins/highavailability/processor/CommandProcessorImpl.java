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
import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.DeleteAllProjectChangesFromIndex;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexChange;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexProject;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.PostEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.RemoveFromProjectList;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.event.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexProjectHandler;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.flogger.FluentLogger;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;

@Singleton
public class CommandProcessorImpl implements CommandProcessor {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();

  private final ForwardedIndexChangeHandler indexChangeHandler;
  private final ForwardedIndexBatchChangeHandler indexBatchChangeHandler;
  private final ForwardedIndexAccountHandler indexAccountHandler;
  private final ForwardedIndexGroupHandler indexGroupHandler;
  private final ForwardedIndexProjectHandler indexProjectHandler;
  private final ForwardedCacheEvictionHandler cacheEvictionHandler;
  private final CacheKeyJsonParser cacheKeyJsonParser;
  private final ForwardedEventHandler eventHandler;
  private final ForwardedProjectListUpdateHandler projectListUpdateHandler;
  private final ProcessorMetricsRegistry metricRegistry;

  @Inject
  @VisibleForTesting
  public CommandProcessorImpl(
      ForwardedIndexChangeHandler indexChangeHandler,
      ForwardedIndexBatchChangeHandler indexBatchChangeHandler,
      ForwardedIndexAccountHandler indexAccountHandler,
      ForwardedIndexGroupHandler indexGroupHandler,
      ForwardedIndexProjectHandler indexProjectHandler,
      ForwardedCacheEvictionHandler cacheEvictionHandler,
      CacheKeyJsonParser cacheKeyJsonParser,
      ForwardedEventHandler eventHandler,
      ForwardedProjectListUpdateHandler projectListUpdateHandler,
      ProcessorMetricsRegistry metricRegistry) {
    this.indexChangeHandler = indexChangeHandler;
    this.indexBatchChangeHandler = indexBatchChangeHandler;
    this.indexAccountHandler = indexAccountHandler;
    this.indexGroupHandler = indexGroupHandler;
    this.indexProjectHandler = indexProjectHandler;
    this.cacheEvictionHandler = cacheEvictionHandler;
    this.cacheKeyJsonParser = cacheKeyJsonParser;
    this.eventHandler = eventHandler;
    this.projectListUpdateHandler = projectListUpdateHandler;
    this.metricRegistry = metricRegistry;
  }

  @Override
  public CompletableFuture<Boolean> handle(Command cmd) throws Exception {
    ProcessorMetrics metrics = metricRegistry.get(cmd.type);
    Instant startTime = Instant.now();

    CompletableFuture<Boolean> result;
    try {
      result =
          switch (cmd) {
            case IndexChange.Delete delete ->
                indexChangeHandler.delete(
                    Project.nameKey(delete.getProjectName()), Change.id(delete.getChangeId()));
            case IndexChange.BatchUpdate batchUpdate ->
                indexBatchChangeHandler.index(
                    Project.nameKey(batchUpdate.getProjectName()),
                    Change.id(batchUpdate.getChangeId()),
                    toChangeIndexEvent(batchUpdate));
            case IndexChange.Update update ->
                indexChangeHandler.index(
                    Project.nameKey(update.getProjectName()),
                    Change.id(update.getChangeId()),
                    toChangeIndexEvent(update));
            case IndexAccount indexAccount ->
                indexAccountHandler.index(Account.id(indexAccount.getId()));
            case EvictCache evictCache -> {
              cacheEvictionHandler.evict(
                  CacheEntry.from(
                      evictCache.getCacheName(),
                      cacheKeyJsonParser.fromJson(
                          evictCache.getCacheName(), evictCache.getKeyJson())));
              yield CompletableFuture.completedFuture(true);
            }
            case PostEvent postEvent -> {
              eventHandler.dispatch(postEvent.getEvent());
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
            case IndexProject indexProject ->
                indexProjectHandler.index(Project.nameKey(indexProject.getProjectName()));
            case IndexGroup indexGroup ->
                indexGroupHandler.index(AccountGroup.uuid(indexGroup.getUuid()));
            case DeleteAllProjectChangesFromIndex deleteAll ->
                indexChangeHandler.deleteAllForProject(Project.nameKey(deleteAll.getProjectName()));
          };
    } catch (Exception e) {
      log.atSevere().withCause(e).log("Error processing command %s", cmd);
      metrics.record(cmd.eventCreatedOn, startTime, false);
      throw e;
    }

    return result.whenComplete(
        (success, ex) -> {
          if (ex != null) {
            log.atSevere().withCause(ex).log("Error processing command %s", cmd);
          }
          metrics.record(cmd.eventCreatedOn, startTime, ex == null && Boolean.TRUE.equals(success));
        });
  }

  private static ChangeIndexEvent toChangeIndexEvent(IndexChange cmd) {
    return new ChangeIndexEvent(cmd.eventCreatedOn, cmd.targetSha, cmd.metaSha);
  }
}
