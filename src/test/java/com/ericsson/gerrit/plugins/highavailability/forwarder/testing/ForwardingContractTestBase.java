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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexGroupHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedIndexProjectHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.google.common.collect.ImmutableList;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.extensions.registration.PrivateInternals_DynamicMapImpl;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.server.cache.CacheDef;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.ProjectCreatedEvent;
import com.google.inject.TypeLiteral;
import com.google.inject.util.Providers;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.Before;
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
public abstract class ForwardingContractTestBase {
  private static final String PROJECT = "test/project";
  private static final String PROJECT_WITH_SPECIAL_CHARACTERS = "team/my project+x\u00e4";
  private static final int CHANGE_ID = 1;
  private static final int ACCOUNT_ID = 2;
  private static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";
  private static final String TARGET_SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";
  private static final String META_SHA = "0123456789012345678901234567890123456789";
  private static final Instant INDEX_EVENT_CREATED_ON = Instant.ofEpochMilli(1_700_000_000_123L);

  protected final ForwardedIndexAccountHandler indexAccountHandler =
      mock(ForwardedIndexAccountHandler.class);
  protected final ForwardedIndexChangeHandler indexChangeHandler =
      mock(ForwardedIndexChangeHandler.class);
  protected final ForwardedIndexBatchChangeHandler indexBatchChangeHandler =
      mock(ForwardedIndexBatchChangeHandler.class);
  protected final ForwardedIndexGroupHandler indexGroupHandler =
      mock(ForwardedIndexGroupHandler.class);
  protected final ForwardedIndexProjectHandler indexProjectHandler =
      mock(ForwardedIndexProjectHandler.class);
  protected final ForwardedCacheEvictionHandler cacheEvictionHandler =
      mock(ForwardedCacheEvictionHandler.class);
  protected final ForwardedEventHandler eventHandler = mock(ForwardedEventHandler.class);
  protected final ForwardedProjectListUpdateHandler projectListUpdateHandler =
      mock(ForwardedProjectListUpdateHandler.class);

  private final List<Object> allHandlers =
      ImmutableList.of(
          indexAccountHandler,
          indexChangeHandler,
          indexBatchChangeHandler,
          indexGroupHandler,
          indexProjectHandler,
          cacheEvictionHandler,
          eventHandler,
          projectListUpdateHandler);

  /** The forwarder under test, available once the {@code Before} methods have run. */
  protected abstract Forwarder forwarder();

  /** Hands everything which has been forwarded so far to the receiving side. */
  protected abstract void deliverToReceiver() throws Exception;

  @Before
  public void stubHandlers() throws Exception {
    when(indexAccountHandler.index(any())).thenReturn(done());
    when(indexChangeHandler.index(any(), any(), any())).thenReturn(done());
    when(indexChangeHandler.delete(any(), any())).thenReturn(done());
    when(indexChangeHandler.deleteAllForProject(any())).thenReturn(done());
    when(indexBatchChangeHandler.index(any(), any(), any())).thenReturn(done());
    when(indexGroupHandler.index(any())).thenReturn(done());
    when(indexProjectHandler.index(any())).thenReturn(done());
  }

  @Test
  public void indexAccount() throws Exception {
    forwarder().indexAccount(ACCOUNT_ID).get();
    deliverToReceiver();

    verify(indexAccountHandler).index(Account.id(ACCOUNT_ID));
    verifyNoOtherHandlerInteractions(indexAccountHandler);
  }

  @Test
  public void indexChange() throws Exception {
    ChangeIndexEvent indexEvent =
        new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
    forwarder().indexChange(PROJECT, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexChangeHandler).index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), indexEvent);
    verifyNoOtherHandlerInteractions(indexChangeHandler);
  }

  @Test
  public void indexChangeWithoutTargetSha() throws Exception {
    ChangeIndexEvent indexEvent = new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, null, META_SHA);
    forwarder().indexChange(PROJECT, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexChangeHandler).index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), indexEvent);
    verifyNoOtherHandlerInteractions(indexChangeHandler);
  }

  @Test
  public void indexChangeOfProjectWithSpecialCharacters() throws Exception {
    ChangeIndexEvent indexEvent =
        new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
    forwarder().indexChange(PROJECT_WITH_SPECIAL_CHARACTERS, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexChangeHandler)
        .index(Project.nameKey(PROJECT_WITH_SPECIAL_CHARACTERS), Change.id(CHANGE_ID), indexEvent);
  }

  @Test
  public void batchIndexChange() throws Exception {
    ChangeIndexEvent indexEvent =
        new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
    forwarder().batchIndexChange(PROJECT, CHANGE_ID, indexEvent).get();
    deliverToReceiver();

    verify(indexBatchChangeHandler)
        .index(Project.nameKey(PROJECT), Change.id(CHANGE_ID), indexEvent);
    verifyNoOtherHandlerInteractions(indexBatchChangeHandler);
  }

  @Test
  public void deleteChangeFromIndex() throws Exception {
    forwarder().deleteChangeFromIndex(PROJECT, CHANGE_ID).get();
    deliverToReceiver();

    verify(indexChangeHandler).delete(Project.nameKey(PROJECT), Change.id(CHANGE_ID));
    verifyNoOtherHandlerInteractions(indexChangeHandler);
  }

  @Test
  public void deleteAllChangesForProject() throws Exception {
    forwarder().deleteAllChangesForProject(PROJECT).get();
    deliverToReceiver();

    verify(indexChangeHandler).deleteAllForProject(Project.nameKey(PROJECT));
    verifyNoOtherHandlerInteractions(indexChangeHandler);
  }

  @Test
  public void indexGroup() throws Exception {
    forwarder().indexGroup(GROUP_UUID).get();
    deliverToReceiver();

    verify(indexGroupHandler).index(AccountGroup.uuid(GROUP_UUID));
    verifyNoOtherHandlerInteractions(indexGroupHandler);
  }

  @Test
  public void indexProject() throws Exception {
    forwarder().indexProject(PROJECT).get();
    deliverToReceiver();

    verify(indexProjectHandler).index(Project.nameKey(PROJECT));
    verifyNoOtherHandlerInteractions(indexProjectHandler);
  }

  @Test
  public void indexProjectWithSpecialCharacters() throws Exception {
    forwarder().indexProject(PROJECT_WITH_SPECIAL_CHARACTERS).get();
    deliverToReceiver();

    verify(indexProjectHandler).index(Project.nameKey(PROJECT_WITH_SPECIAL_CHARACTERS));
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
    verify(eventHandler).dispatch(dispatched.capture());
    assertThat(dispatched.getValue()).isInstanceOf(ProjectCreatedEvent.class);
    ProjectCreatedEvent received = (ProjectCreatedEvent) dispatched.getValue();
    assertThat(received.projectName).isEqualTo(PROJECT);
    assertThat(received.headName).isEqualTo("refs/heads/master");
    assertThat(received.eventCreatedOn).isEqualTo(1_700_000_000L);
    verifyNoOtherHandlerInteractions(eventHandler);
  }

  @Test
  public void addToProjectList() throws Exception {
    forwarder().addToProjectList(PROJECT).get();
    deliverToReceiver();

    verify(projectListUpdateHandler).update(PROJECT, false);
    verifyNoOtherHandlerInteractions(projectListUpdateHandler);
  }

  @Test
  public void removeFromProjectList() throws Exception {
    forwarder().removeFromProjectList(PROJECT).get();
    deliverToReceiver();

    verify(projectListUpdateHandler).update(PROJECT, true);
    verifyNoOtherHandlerInteractions(projectListUpdateHandler);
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
    verify(cacheEvictionHandler, times(cases.size())).evict(evicted.capture());
    assertThat(evicted.getAllValues())
        .containsExactlyElementsIn(cases.stream().map(CacheKeyCase::expectedEntry).toList())
        .inOrder();
    verifyNoOtherHandlerInteractions(cacheEvictionHandler);
  }

  private void verifyNoOtherHandlerInteractions(Object usedHandler) {
    for (Object handler : allHandlers) {
      if (handler != usedHandler) {
        verifyNoInteractions(handler);
      }
    }
  }

  /** The servlet finds the type of a cache key in the definition of the cache. */
  @SuppressWarnings("unchecked")
  public static DynamicMap<CacheDef<?, ?>> cacheDefinitions() {
    PrivateInternals_DynamicMapImpl<CacheDef<?, ?>> cacheDefs =
        (PrivateInternals_DynamicMapImpl<CacheDef<?, ?>>) DynamicMap.<CacheDef<?, ?>>emptyMap();
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      RegistrationHandle unused =
          cacheDefs.put(
              cacheCase.pluginName(),
              cacheCase.name(),
              Providers.of(new TestCacheDef<>(cacheCase.name(), cacheCase.keyType())));
    }
    return cacheDefs;
  }

  private static class TestCacheDef<K> implements CacheDef<K, Object> {
    private final String name;
    private final Class<K> keyClass;

    TestCacheDef(String name, Class<?> keyClass) {
      this.name = name;
      this.keyClass = (Class<K>) keyClass;
    }

    @Override
    public String name() {
      return name;
    }

    @Override
    public String configKey() {
      return name;
    }

    @Override
    public TypeLiteral<K> keyType() {
      return TypeLiteral.get(keyClass);
    }

    @Override
    public TypeLiteral<Object> valueType() {
      return new TypeLiteral<>() {};
    }

    @Override
    public long maximumWeight() {
      return 0;
    }

    @Override
    public java.time.Duration expireAfterWrite() {
      return null;
    }

    @Override
    public java.time.Duration expireFromMemoryAfterAccess() {
      return null;
    }

    @Override
    public java.time.Duration refreshAfterWrite() {
      return null;
    }

    @Override
    public com.google.common.cache.Weigher<K, Object> weigher() {
      return null;
    }

    @Override
    public com.google.common.cache.CacheLoader<K, Object> loader() {
      return null;
    }
  }

  private static CompletableFuture<Boolean> done() {
    return CompletableFuture.completedFuture(true);
  }
}
