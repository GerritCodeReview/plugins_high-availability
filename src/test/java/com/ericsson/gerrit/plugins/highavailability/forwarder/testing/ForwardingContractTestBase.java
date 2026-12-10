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

package com.ericsson.gerrit.plugins.highavailability.forwarder.testing;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ericsson.gerrit.plugins.highavailability.forwarder.AbstractProcessorTest;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.ProjectCreatedEvent;
import java.time.Instant;
import java.util.List;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

/**
 * Forwards through a {@link Forwarder} and verifies with which arguments the handlers on the
 * receiving side are called. Whatever the transport does in between, serializing, URL-encoding or
 * parsing, must not change the arguments.
 *
 * <p>A test for a transport provides the forwarder, and connects it to the receiving side whose
 * handlers are the mocks of this class.
 */
public abstract class ForwardingContractTestBase extends AbstractProcessorTest {
  private static final String PROJECT = "test/project";
  private static final String PROJECT_WITH_SPECIAL_CHARACTERS = "team/my project+x\u00e4";
  private static final int CHANGE_ID = 1;
  private static final int ACCOUNT_ID = 2;
  private static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";
  private static final String TARGET_SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";
  private static final String META_SHA = "0123456789012345678901234567890123456789";
  private static final Instant INDEX_EVENT_CREATED_ON = Instant.ofEpochMilli(1_700_000_000_123L);

  /** The forwarder under test, available once the {@code Before} methods have run. */
  protected abstract Forwarder forwarder();

  /** Hands everything which has been forwarded so far to the receiving side. */
  protected abstract void deliverToReceiver() throws Exception;

  @Test
  public void indexAccount() throws Exception {
    forwarder().indexAccount(ACCOUNT_ID).get();
    deliverToReceiver();

    verify(indexAccountHandlerMock).index(Account.id(ACCOUNT_ID));
    verifyOtherHandlersNotUsed(indexAccountHandlerMock);
  }

  @Test
  public void indexChange() throws Exception {
    ChangeIndexEvent indexEvent =
        new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
    forwarder().indexChange(PROJECT, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexChangeHandlerMock)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), indexEvent);
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
  }

  @Test
  public void indexChangeWithoutTargetSha() throws Exception {
    ChangeIndexEvent indexEvent = new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, null, META_SHA);
    forwarder().indexChange(PROJECT, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexChangeHandlerMock)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), indexEvent);
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
  }

  @Test
  public void indexChangeOfProjectWithSpecialCharacters() throws Exception {
    ChangeIndexEvent indexEvent =
        new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
    forwarder().indexChange(PROJECT_WITH_SPECIAL_CHARACTERS, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexChangeHandlerMock)
        .index(Project.nameKey(PROJECT_WITH_SPECIAL_CHARACTERS), Change.id(CHANGE_ID), indexEvent);
  }

  @Test
  public void batchIndexChange() throws Exception {
    ChangeIndexEvent indexEvent =
        new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
    forwarder().batchIndexChange(PROJECT, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexBatchChangeHandlerMock)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), indexEvent);
    verifyOtherHandlersNotUsed(indexBatchChangeHandlerMock);
  }

  @Test
  public void deleteChangeFromIndex() throws Exception {
    forwarder().deleteChangeFromIndex(PROJECT, CHANGE_ID).get();
    deliverToReceiver();

    verify(indexChangeHandlerMock).delete(Project.nameKey(PROJECT), Change.id(CHANGE_ID));
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
  }

  @Test
  public void deleteAllChangesForProject() throws Exception {
    forwarder().deleteAllChangesForProject(PROJECT).get();
    deliverToReceiver();

    verify(indexChangeHandlerMock).deleteAllForProject(Project.nameKey(PROJECT));
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
  }

  @Test
  public void indexGroup() throws Exception {
    forwarder().indexGroup(GROUP_UUID).get();
    deliverToReceiver();

    verify(indexGroupHandlerMock).index(AccountGroup.uuid(GROUP_UUID));
    verifyOtherHandlersNotUsed(indexGroupHandlerMock);
  }

  @Test
  public void indexProject() throws Exception {
    forwarder().indexProject(PROJECT).get();
    deliverToReceiver();

    verify(indexProjectHandlerMock).index(Project.nameKey(PROJECT));
    verifyOtherHandlersNotUsed(indexProjectHandlerMock);
  }

  @Test
  public void indexProjectWithSpecialCharacters() throws Exception {
    forwarder().indexProject(PROJECT_WITH_SPECIAL_CHARACTERS).get();
    deliverToReceiver();

    verify(indexProjectHandlerMock).index(Project.nameKey(PROJECT_WITH_SPECIAL_CHARACTERS));
  }

  @Test
  public void sendEvent() throws Exception {
    ProjectCreatedEvent event = new ProjectCreatedEvent();
    event.projectName = PROJECT;
    event.headName = "refs/heads/master";
    event.eventCreatedOn = 1_700_000_000L;
    forwarder().send(event).get();
    deliverToReceiver();

    ArgumentCaptor<Event> dispatched = ArgumentCaptor.forClass(Event.class);
    verify(eventHandlerMock).dispatch(dispatched.capture());
    assertThat(dispatched.getValue()).isInstanceOf(ProjectCreatedEvent.class);
    ProjectCreatedEvent received = (ProjectCreatedEvent) dispatched.getValue();
    assertThat(received.projectName).isEqualTo(PROJECT);
    assertThat(received.headName).isEqualTo("refs/heads/master");
    assertThat(received.eventCreatedOn).isEqualTo(1_700_000_000L);
    verifyOtherHandlersNotUsed(eventHandlerMock);
  }

  @Test
  public void addToProjectList() throws Exception {
    forwarder().addToProjectList(PROJECT).get();
    deliverToReceiver();

    verify(projectListUpdateHandlerMock).update(PROJECT, false);
    verifyOtherHandlersNotUsed(projectListUpdateHandlerMock);
  }

  @Test
  public void removeFromProjectList() throws Exception {
    forwarder().removeFromProjectList(PROJECT).get();
    deliverToReceiver();

    verify(projectListUpdateHandlerMock).update(PROJECT, true);
    verifyOtherHandlersNotUsed(projectListUpdateHandlerMock);
  }

  /**
   * The key of a cache is untyped on its way through the forwarder. The cache evicts nothing unless
   * the key on the receiving side has exactly the type of the keys of the cache.
   */
  @Test
  public void evictCacheKeys() throws Exception {
    List<CacheKeyCase> cases = CacheKeyCase.all();
    for (CacheKeyCase cacheCase : cases) {
      forwarder().evict(cacheCase.forwardedName(), cacheCase.key()).get();
    }
    deliverToReceiver();

    ArgumentCaptor<CacheEntry> evicted = ArgumentCaptor.forClass(CacheEntry.class);
    verify(cacheEvictionHandlerMock, times(cases.size())).evict(evicted.capture());
    assertThat(evicted.getAllValues())
        .containsExactlyElementsIn(cases.stream().map(CacheKeyCase::expectedEntry).toList())
        .inOrder();
    verifyOtherHandlersNotUsed(cacheEvictionHandlerMock);
  }
}
