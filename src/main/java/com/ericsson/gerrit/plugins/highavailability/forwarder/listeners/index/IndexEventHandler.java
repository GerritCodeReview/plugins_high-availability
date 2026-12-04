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

package com.ericsson.gerrit.plugins.highavailability.forwarder.listeners.index;

import com.ericsson.gerrit.plugins.highavailability.ChangeKey;
import com.ericsson.gerrit.plugins.highavailability.Context;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.ericsson.gerrit.plugins.highavailability.index.ChangeCheckerImpl;
import com.ericsson.gerrit.plugins.highavailability.index.ChangeIndexEvent;
import com.google.common.flogger.FluentLogger;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.events.AccountIndexedListener;
import com.google.gerrit.extensions.events.ChangeIndexedListener;
import com.google.gerrit.extensions.events.GroupIndexedListener;
import com.google.gerrit.extensions.events.ProjectIndexedListener;
import com.google.gerrit.extensions.registration.DynamicItem;
import com.google.inject.Inject;
import java.util.Optional;

class IndexEventHandler
    implements ChangeIndexedListener,
        AccountIndexedListener,
        GroupIndexedListener,
        ProjectIndexedListener {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();
  private final DynamicItem<Forwarder> forwarder;
  private final ChangeCheckerImpl.Factory changeChecker;
  private final CurrentRequestContext currCtx;

  @Inject
  IndexEventHandler(
      DynamicItem<Forwarder> forwarder,
      ChangeCheckerImpl.Factory changeChecker,
      CurrentRequestContext currCtx) {
    this.forwarder = forwarder;
    this.changeChecker = changeChecker;
    this.currCtx = currCtx;
  }

  @Override
  public void onAccountIndexed(int id) {
    currCtx.onlyWithContext(
        (ctx) -> {
          if (!Context.isForwardedEvent()) {
            forwarder.get().indexAccount(id);
          }
        });
  }

  @Override
  public void onChangeIndexed(String projectName, int id) {
    currCtx.onlyWithContext((ctx) -> executeIndexChangeTask(projectName, id));
  }

  @Override
  public void onAllChangesDeletedForProject(String projectName) {
    currCtx.onlyWithContext((ctx) -> executeAllChangesDeletedForProject(projectName));
  }

  private void executeAllChangesDeletedForProject(String projectName) {
    if (!Context.isForwardedEvent()) {
      forwarder.get().deleteAllChangesForProject(projectName);
    }
  }

  private void executeIndexChangeTask(String projectName, int id) {
    if (!Context.isForwardedEvent()) {
      try {
        Optional<ChangeIndexEvent> indexEvent =
            changeChecker
                .create(new ChangeKey(Project.nameKey(projectName), Change.id(id)))
                .newIndexEvent();
        if (indexEvent.isEmpty()) {
          return;
        }

        if (Thread.currentThread().getName().contains("Batch")) {
          forwarder.get().batchIndexChange(projectName, id, indexEvent.get());
        } else {
          forwarder.get().indexChange(projectName, id, indexEvent.get());
        }
      } catch (Exception e) {
        log.atWarning().withCause(e).log(
            "Unable to create task to reindex change %s~%s", projectName, id);
      }
    }
  }

  @Override
  public void onChangeDeleted(String projectName, int id) {
    if (!Context.isForwardedEvent()) {
      forwarder.get().deleteChangeFromIndex(projectName, id);
    }
  }

  @Override
  public void onProjectIndexed(String projectName) {
    if (!Context.isForwardedEvent()) {
      forwarder.get().indexProject(projectName);
    }
  }

  @Override
  public void onGroupIndexed(String groupUUID) {
    if (!Context.isForwardedEvent()) {
      forwarder.get().indexGroup(groupUUID);
    }
  }
}
