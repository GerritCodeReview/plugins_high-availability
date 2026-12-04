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

package com.ericsson.gerrit.plugins.highavailability.processor.jgroups;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.forwarder.listeners.cache.CacheNotFoundException;
import com.ericsson.gerrit.plugins.highavailability.index.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.CommandProcessorImpl;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.ForwarderCommandsModule;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.IndexChange;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.PostEvent;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.RemoveFromProjectList;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.processor.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedCacheEvictionHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.cache.ForwardedProjectListUpdateHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.event.ForwardedEventHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexAccountHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexBatchChangeHandler;
import com.ericsson.gerrit.plugins.highavailability.processor.handlers.index.ForwardedIndexChangeHandler;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.Change;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gerrit.server.events.EventTypes;
import com.google.gerrit.server.permissions.PermissionBackendException;
import com.google.gson.Gson;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jgroups.ObjectMessage;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;

@RunWith(org.mockito.junit.MockitoJUnitRunner.class)
public class MessageProcessorTest {

  private JGroupsMessageProcessor processor;
  private Gson gson;

  private ForwardedIndexChangeHandler indexChangeHandler;
  private ForwardedIndexBatchChangeHandler indexBatchChangeHandler;
  private ForwardedIndexAccountHandler indexAccountHandler;
  private ForwardedCacheEvictionHandler cacheEvictionHandler;
  private ForwardedEventHandler eventHandler;
  private ForwardedProjectListUpdateHandler projectListUpdateHandler;

  @Mock ProcessorMetrics processorMetrics;
  @Mock ProcessorMetricsRegistry metricsRegistry;

  private List<Object> allHandlers = new ArrayList<>();

  @Before
  public void setUp() throws Exception {
    when(metricsRegistry.get(any())).thenReturn(processorMetrics);
    Gson eventGson = new EventGsonProvider().get();
    gson = new ForwarderCommandsModule().buildCommandsGson(eventGson);

    indexChangeHandler = createHandlerMock(ForwardedIndexChangeHandler.class);
    indexBatchChangeHandler = createHandlerMock(ForwardedIndexBatchChangeHandler.class);
    indexAccountHandler = createHandlerMock(ForwardedIndexAccountHandler.class);
    cacheEvictionHandler = createHandlerMock(ForwardedCacheEvictionHandler.class);
    eventHandler = createHandlerMock(ForwardedEventHandler.class);
    projectListUpdateHandler = createHandlerMock(ForwardedProjectListUpdateHandler.class);

    when(indexChangeHandler.index(any(), any()))
        .thenReturn(CompletableFuture.completedFuture(true));
    when(indexChangeHandler.delete(any())).thenReturn(CompletableFuture.completedFuture(true));
    when(indexBatchChangeHandler.index(any(), any()))
        .thenReturn(CompletableFuture.completedFuture(true));
    when(indexAccountHandler.index(any())).thenReturn(CompletableFuture.completedFuture(true));

    processor =
        new JGroupsMessageProcessor(
            gson,
            new CommandProcessorImpl(
                indexChangeHandler,
                indexBatchChangeHandler,
                indexAccountHandler,
                cacheEvictionHandler,
                eventHandler,
                projectListUpdateHandler,
                metricsRegistry));
  }

  private <T> T createHandlerMock(Class<T> handlerClass) {
    T handlerMock = mock(handlerClass);
    allHandlers.add(handlerMock);
    return handlerMock;
  }

  @Test
  public void indexAccount() throws Exception {
    int ACCOUNT_ID = 100;

    IndexAccount cmd = new IndexAccount(ACCOUNT_ID, Instant.now());
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexAccountHandler, times(1)).index(Account.id(ACCOUNT_ID));
    verifyOtherHandlersNotUsed(indexAccountHandler);
  }

  @Test
  public void indexChange() throws Exception {
    String PROJECT = "foo";
    int CHANGE_ID = 100;

    ChangeIndexEvent event = new ChangeIndexEvent(Instant.now(), null, "deadbeef");
    IndexChange.Update cmd = new IndexChange.Update(PROJECT, CHANGE_ID, event);
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexChangeHandler, times(1))
        .index(eq(PROJECT + "~" + Change.id(CHANGE_ID)), any(ChangeIndexEvent.class));
    verifyOtherHandlersNotUsed(indexChangeHandler);
  }

  @Test
  public void indexChangeBatchMode() throws Exception {
    String PROJECT = "foo";
    int CHANGE_ID = 100;

    ChangeIndexEvent event = new ChangeIndexEvent(Instant.now(), null, "deadbeef");
    IndexChange.BatchUpdate cmd = new IndexChange.BatchUpdate(PROJECT, CHANGE_ID, event);
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexBatchChangeHandler, times(1))
        .index(eq(PROJECT + "~" + Change.id(CHANGE_ID)), any(ChangeIndexEvent.class));
    verifyOtherHandlersNotUsed(indexBatchChangeHandler);
  }

  @Test
  public void deleteChangeFromIndex() throws Exception {
    String PROJECT = "foo";
    int CHANGE_ID = 100;

    IndexChange.Delete cmd = new IndexChange.Delete(PROJECT, CHANGE_ID);
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexChangeHandler, times(1)).delete(eq(PROJECT + "~" + Change.id(CHANGE_ID)));
    verifyOtherHandlersNotUsed(indexChangeHandler);
  }

  @Test
  public void evictCache() throws CacheNotFoundException {
    String CACHE = "foo";
    String KEY_JSON = gson.toJson(100);

    EvictCache cmd = new EvictCache(CACHE, KEY_JSON, Instant.now());
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    CacheEntry e = CacheEntry.from(CACHE, KEY_JSON);
    verify(cacheEvictionHandler, times(1)).evict(e);
    verifyOtherHandlersNotUsed(cacheEvictionHandler);
  }

  @Test
  public void postEvent() throws PermissionBackendException {
    String FOO = "foo";
    int BAR = 100;

    EventTypes.register(TestEvent.TYPE, TestEvent.class);
    TestEvent event = new TestEvent(FOO, BAR);
    PostEvent cmd = new PostEvent(event, Instant.now());
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
    verify(eventHandler, times(1)).dispatch(captor.capture());
    assertThat(captor.getValue()).isInstanceOf(TestEvent.class);
    TestEvent v = (TestEvent) captor.getValue();
    assertThat(v.foo).isEqualTo(FOO);
    assertThat(v.bar).isEqualTo(BAR);
    verifyOtherHandlersNotUsed(eventHandler);
  }

  @Test
  public void addToProjectList() throws IOException {
    String PROJECT = "foo";

    AddToProjectList cmd = new AddToProjectList(PROJECT, Instant.now());
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(projectListUpdateHandler, times(1)).update(PROJECT, false);
    verifyOtherHandlersNotUsed(projectListUpdateHandler);
  }

  @Test
  public void removeFromProjectList() throws IOException {
    String PROJECT = "foo";

    RemoveFromProjectList cmd = new RemoveFromProjectList(PROJECT, Instant.now());
    assertThat(processor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(projectListUpdateHandler, times(1)).update(PROJECT, true);
    verifyOtherHandlersNotUsed(projectListUpdateHandler);
  }

  private void verifyOtherHandlersNotUsed(Object onlyUsedHandler) {
    for (Object handler : allHandlers) {
      if (handler != onlyUsedHandler) {
        verifyNoInteractions(handler);
      }
    }
  }

  private static class TestEvent extends Event {
    static final String TYPE = "test-event";

    String foo;
    int bar;

    TestEvent(String foo, int bar) {
      super(TYPE);
      this.foo = foo;
      this.bar = bar;
    }
  }
}
