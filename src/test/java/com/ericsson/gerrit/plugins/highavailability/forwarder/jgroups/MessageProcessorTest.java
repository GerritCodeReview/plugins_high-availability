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

package com.ericsson.gerrit.plugins.highavailability.forwarder.jgroups;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ericsson.gerrit.plugins.highavailability.forwarder.AbstractProcessorTest;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheEntry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheNotFoundException;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.DeleteAllProjectChangesFromIndex;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexChange;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexProject;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.PostEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.RemoveFromProjectList;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Change;
import com.google.gerrit.entities.Project;
import com.google.gerrit.server.events.Event;
import com.google.gerrit.server.events.EventTypes;
import com.google.gerrit.server.permissions.PermissionBackendException;
import java.io.IOException;
import java.time.Instant;
import org.jgroups.ObjectMessage;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;

@RunWith(org.mockito.junit.MockitoJUnitRunner.class)
public class MessageProcessorTest extends AbstractProcessorTest {

  private JGroupsMessageProcessor jgroupsProcessor;

  @Before
  public void setUp() {
    jgroupsProcessor = new JGroupsMessageProcessor(gson, processor);
  }

  @Test
  public void indexAccount() throws Exception {
    int ACCOUNT_ID = 100;

    IndexAccount cmd = new IndexAccount(ACCOUNT_ID, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexAccountHandlerMock, times(1)).index(Account.id(ACCOUNT_ID));
    verifyOtherHandlersNotUsed(indexAccountHandlerMock);
  }

  @Test
  public void indexChange() throws Exception {
    String PROJECT = "foo";
    int CHANGE_ID = 100;

    ChangeIndexEvent event = new ChangeIndexEvent(Instant.now(), null, "deadbeef");
    IndexChange.Update cmd = new IndexChange.Update(PROJECT, CHANGE_ID, event);
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexChangeHandlerMock, times(1))
        .index(eq(Project.nameKey(PROJECT)), eq(Change.id(CHANGE_ID)), any(ChangeIndexEvent.class));
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
  }

  @Test
  public void indexChangeBatchMode() throws Exception {
    String PROJECT = "foo";
    int CHANGE_ID = 100;

    ChangeIndexEvent event = new ChangeIndexEvent(Instant.now(), null, "deadbeef");
    IndexChange.BatchUpdate cmd = new IndexChange.BatchUpdate(PROJECT, CHANGE_ID, event);
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexBatchChangeHandlerMock, times(1))
        .index(eq(Project.nameKey(PROJECT)), eq(Change.id(CHANGE_ID)), any(ChangeIndexEvent.class));
    verifyOtherHandlersNotUsed(indexBatchChangeHandlerMock);
  }

  @Test
  public void deleteChangeFromIndex() throws Exception {
    String PROJECT = "foo";
    int CHANGE_ID = 100;

    IndexChange.Delete cmd = new IndexChange.Delete(PROJECT, CHANGE_ID);
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexChangeHandlerMock, times(1))
        .delete(eq(Project.nameKey(PROJECT)), eq(Change.id(CHANGE_ID)));
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
  }

  @Test
  public void evictCache() throws CacheNotFoundException {
    String CACHE = "foo";
    int KEY = 100;
    String KEY_JSON = gson.toJson(KEY);

    EvictCache cmd = new EvictCache(CACHE, KEY_JSON, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    CacheEntry e = CacheEntry.from(CACHE, gson.fromJson(KEY_JSON, Object.class));
    verify(cacheEvictionHandlerMock, times(1)).evict(e);
    verifyOtherHandlersNotUsed(cacheEvictionHandlerMock);
  }

  @Test
  public void postEvent() throws PermissionBackendException {
    String FOO = "foo";
    int BAR = 100;

    EventTypes.register(TestEvent.TYPE, TestEvent.class);
    TestEvent event = new TestEvent(FOO, BAR);
    PostEvent cmd = new PostEvent(event, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    ArgumentCaptor<Event> captor = ArgumentCaptor.forClass(Event.class);
    verify(eventHandlerMock, times(1)).dispatch(captor.capture());
    assertThat(captor.getValue()).isInstanceOf(TestEvent.class);
    TestEvent v = (TestEvent) captor.getValue();
    assertThat(v.foo).isEqualTo(FOO);
    assertThat(v.bar).isEqualTo(BAR);
    verifyOtherHandlersNotUsed(eventHandlerMock);
  }

  @Test
  public void addToProjectList() throws IOException {
    String PROJECT = "foo";

    AddToProjectList cmd = new AddToProjectList(PROJECT, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(projectListUpdateHandlerMock, times(1)).update(PROJECT, false);
    verifyOtherHandlersNotUsed(projectListUpdateHandlerMock);
  }

  @Test
  public void removeFromProjectList() throws IOException {
    String PROJECT = "foo";

    RemoveFromProjectList cmd = new RemoveFromProjectList(PROJECT, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(projectListUpdateHandlerMock, times(1)).update(PROJECT, true);
    verifyOtherHandlersNotUsed(projectListUpdateHandlerMock);
  }

  @Test
  public void indexProject() throws Exception {
    String PROJECT = "foo";

    IndexProject cmd = new IndexProject(PROJECT, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexProjectHandlerMock, times(1)).index(Project.nameKey(PROJECT));
    verifyOtherHandlersNotUsed(indexProjectHandlerMock);
  }

  @Test
  public void indexGroup() throws Exception {
    String UUID = "deadbeef-1234-5678-abcd-000000000000";

    IndexGroup cmd = new IndexGroup(UUID, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexGroupHandlerMock, times(1)).index(AccountGroup.uuid(UUID));
    verifyOtherHandlersNotUsed(indexGroupHandlerMock);
  }

  @Test
  public void deleteAllProjectChangesFromIndex() throws Exception {
    String PROJECT = "foo";

    DeleteAllProjectChangesFromIndex cmd =
        new DeleteAllProjectChangesFromIndex(PROJECT, Instant.now());
    assertThat(jgroupsProcessor.handle(new ObjectMessage(null, gson.toJson(cmd)))).isEqualTo(true);
    verify(indexChangeHandlerMock, times(1)).deleteAllForProject(Project.nameKey(PROJECT));
    verifyOtherHandlersNotUsed(indexChangeHandlerMock);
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
