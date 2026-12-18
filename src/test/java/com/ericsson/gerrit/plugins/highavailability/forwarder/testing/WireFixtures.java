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

import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.google.gerrit.server.events.ProjectCreatedEvent;
import java.time.Instant;

/**
 * The objects which are forwarded in the payload tests, and the JSON they are expected to be
 * serialized to.
 *
 * <p>The JSON constants are written with single quotes, see {@link WireAssertions}. They are
 * grouped by the transport they are valid for: the ones which are the same for REST and JGroups,
 * the ones for REST only and the ones for JGroups only. A JGroups constant with {@code
 * WITHOUT_EVENT_CREATED_ON} in its name lacks the member {@code eventCreatedOn}, because it is the
 * time of forwarding which cannot be known in advance.
 */
public final class WireFixtures {
  public static final String PROJECT = "test/project";
  public static final int CHANGE_ID = 1;
  public static final int ACCOUNT_ID = 2;
  public static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";
  public static final String TARGET_SHA = "abcdefabcdefabcdefabcdefabcdefabcdefabcd";
  public static final String META_SHA = "0123456789012345678901234567890123456789";
  public static final Instant INDEX_EVENT_CREATED_ON = Instant.ofEpochMilli(1_700_000_000_123L);

  public static ChangeIndexEvent changeIndexEvent() {
    return new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, TARGET_SHA, META_SHA);
  }

  public static ChangeIndexEvent changeIndexEventWithoutTargetSha() {
    return new ChangeIndexEvent(INDEX_EVENT_CREATED_ON, null, META_SHA);
  }

  public static ProjectCreatedEvent projectCreatedEvent() {
    ProjectCreatedEvent event = new ProjectCreatedEvent();
    event.projectName = PROJECT;
    event.headName = "refs/heads/master";
    event.eventCreatedOn = 1_700_000_000L;
    return event;
  }

  /** The body of the REST request, and the {@code event} member of the JGroups message. */
  public static final String PROJECT_CREATED_EVENT_JSON =
      "{'type':'project-created','eventCreatedOn':1700000000,"
          + "'projectName':'test/project','headName':'refs/heads/master'}";

  public static final String ACCOUNT_GROUP_ID_KEY_JSON = "{'id':42}";
  public static final String ACCOUNT_GROUP_UUID_KEY_JSON = "{'uuid':'" + GROUP_UUID + "'}";
  public static final String PROJECT_NAME_KEY_JSON = "'team/my-project'";
  public static final String USERNAME_KEY_JSON = "'jdoe'";
  public static final String WEB_SESSION_KEY_JSON = "'aSession='";
  public static final String PLUGIN_STRING_KEY_JSON = "'some-key'";
  public static final String PLUGIN_INTEGER_KEY_JSON = "5";
  public static final String PLUGIN_PROJECT_NAME_KEY_JSON = "'foo'";

  /** The JSON of {@code Account.Id} differs: an object in REST but a number in JGroups. */
  public static final String ACCOUNT_ID_KEY_REST_JSON = "{'id':1001}";

  public static final String CHANGE_INDEX_EVENT_REST_JSON =
      "{'eventCreatedOn':1700000000123,'targetSha':'"
          + TARGET_SHA
          + "','metaSha':'"
          + META_SHA
          + "'}";

  public static final String CHANGE_INDEX_EVENT_WITHOUT_TARGET_SHA_REST_JSON =
      "{'eventCreatedOn':1700000000123,'metaSha':'" + META_SHA + "'}";

  public static final String ACCOUNT_ID_KEY_JGROUPS_JSON = "1001";

  public static final String INDEX_ACCOUNT_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'id':2,'type':'INDEX_ACCOUNT_UPDATE'}";

  public static final String INDEX_CHANGE_UPDATE_JGROUPS_JSON =
      "{'projectName':'test/project','id':1,'batchMode':false,'targetSha':'"
          + TARGET_SHA
          + "','metaSha':'"
          + META_SHA
          + "','type':'INDEX_CHANGE_UPDATE','eventCreatedOn':1700000000123}";

  public static final String INDEX_CHANGE_UPDATE_WITHOUT_TARGET_SHA_JGROUPS_JSON =
      "{'projectName':'test/project','id':1,'batchMode':false,'metaSha':'"
          + META_SHA
          + "','type':'INDEX_CHANGE_UPDATE','eventCreatedOn':1700000000123}";

  public static final String INDEX_CHANGE_UPDATE_BATCH_JGROUPS_JSON =
      "{'projectName':'test/project','id':1,'batchMode':true,'targetSha':'"
          + TARGET_SHA
          + "','metaSha':'"
          + META_SHA
          + "','type':'INDEX_CHANGE_UPDATE_BATCH','eventCreatedOn':1700000000123}";

  public static final String DELETE_CHANGE_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'projectName':'test/project','id':1,'batchMode':false,'type':'INDEX_CHANGE_DELETION'}";

  public static final String DELETE_ALL_CHANGES_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'projectName':'test/project','type':'INDEX_CHANGE_DELETION_ALL_OF_PROJECT'}";

  public static final String INDEX_GROUP_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'uuid':'" + GROUP_UUID + "','type':'INDEX_GROUP_UPDATE'}";

  public static final String INDEX_PROJECT_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'projectName':'test/project','type':'INDEX_PROJECT_UPDATE'}";

  public static final String EVENT_SENT_JGROUPS_JSON =
      "{'event':"
          + PROJECT_CREATED_EVENT_JSON
          + ",'type':'EVENT_SENT','eventCreatedOn':1700000000000}";

  public static final String ADD_TO_PROJECT_LIST_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'projectName':'test/project','type':'PROJECT_LIST_ADDITION'}";

  public static final String REMOVE_FROM_PROJECT_LIST_WITHOUT_EVENT_CREATED_ON_JGROUPS_JSON =
      "{'projectName':'test/project','type':'PROJECT_LIST_DELETION'}";

  private WireFixtures() {}
}
