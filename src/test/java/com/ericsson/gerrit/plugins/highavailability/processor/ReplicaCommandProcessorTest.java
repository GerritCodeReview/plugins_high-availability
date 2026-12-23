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

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.payload.cache.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.RemoveFromProjectList;
import com.ericsson.gerrit.plugins.highavailability.testing.AbstractProcessorTest;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Project;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import org.junit.Test;

public class ReplicaCommandProcessorTest extends AbstractProcessorTest {
  @Override
  protected CommandProcessor createProcessor() {
    return new ReplicaCommandProcessor(
        indexGroupHandlerMock,
        cacheEvictionHandlerMock,
        projectListUpdateHandlerMock,
        cacheKeyJsonParser,
        metricsRegistryMock);
  }

  @Test
  public void unsupportedDispatchUsesDedicatedException() {
    assertThrows(
        UnsupportedCommandException.class,
        () -> ((ReplicaCommandProcessor) processor).process(new IndexAccount(100, Instant.now())));
  }

  @Test
  public void acknowledgesUnsupportedCommandsWithoutUsingHandlers() throws Exception {
    IndexAccount command = new IndexAccount(100, Instant.now());
    assertThat(processor.handle(command).get()).isTrue();
    verify(metrics).recordSkipped();
    verify(metrics, never()).record(any(), any(), anyBoolean());
    verifyNoInteractions(
        indexChangeHandlerMock,
        indexBatchChangeHandlerMock,
        indexAccountHandlerMock,
        indexGroupHandlerMock,
        indexProjectHandlerMock,
        cacheEvictionHandlerMock,
        eventHandlerMock,
        projectListUpdateHandlerMock);
  }

  @Test
  public void handlesCacheAndProjectListCommands() throws Exception {
    assertThat(processor.handle(new EvictCache("projects", "\"project\"", Instant.now())).get())
        .isTrue();
    assertThat(processor.handle(new AddToProjectList("project", Instant.now())).get()).isTrue();
    assertThat(processor.handle(new RemoveFromProjectList("project", Instant.now())).get())
        .isTrue();
    verify(cacheEvictionHandlerMock).evict(CacheEntry.from("projects", Project.nameKey("project")));
    verify(projectListUpdateHandlerMock).update("project", false);
    verify(projectListUpdateHandlerMock).update("project", true);
    verify(metrics, times(3)).record(any(Instant.class), any(Instant.class), eq(true));
    verifyNoInteractions(indexGroupHandlerMock, indexChangeHandlerMock, indexAccountHandlerMock);
  }

  @Test
  public void recordsAsynchronousFailuresWithoutTurningThemIntoSkips() throws Exception {
    IndexGroup command = new IndexGroup("group-uuid", Instant.now());
    when(indexGroupHandlerMock.index(AccountGroup.uuid("group-uuid")))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("index failed")));
    assertThrows(ExecutionException.class, () -> processor.handle(command).get());
    verify(metrics).record(eq(command.eventCreatedOn), any(Instant.class), eq(false));
    verify(metrics, never()).recordSkipped();
  }

  @Test
  public void recordsSynchronousFailuresWithoutTurningThemIntoSkips() throws Exception {
    IndexGroup command = new IndexGroup("group-uuid", Instant.now());
    when(indexGroupHandlerMock.index(AccountGroup.uuid("group-uuid")))
        .thenThrow(new IllegalStateException("index failed"));
    assertThrows(IllegalStateException.class, () -> processor.handle(command));
    verify(metrics).record(eq(command.eventCreatedOn), any(Instant.class), eq(false));
    verify(metrics, never()).recordSkipped();
  }

  @Test
  public void indexesGroups() throws Exception {
    IndexGroup command = new IndexGroup("group-uuid", Instant.now());
    assertThat(processor.handle(command).get()).isTrue();
    verify(indexGroupHandlerMock).index(AccountGroup.uuid("group-uuid"));
    verify(metrics).record(eq(command.eventCreatedOn), any(Instant.class), eq(true));
    verifyOtherHandlersNotUsed(indexGroupHandlerMock);
  }
}
