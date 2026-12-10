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

package com.ericsson.gerrit.plugins.highavailability.forwarder.commands;

import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.EventType;
import com.google.common.base.Strings;
import java.time.Instant;

public abstract sealed class IndexChange extends Command
    permits IndexChange.Update, IndexChange.BatchUpdate, IndexChange.Delete {
  private final String projectName;
  private final int id;
  private final boolean batchMode;
  public final String targetSha;
  public final String metaSha;

  protected IndexChange(
      EventType type, String projectName, int id, boolean batchMode, ChangeIndexEvent indexEvent) {
    super(type, indexEvent.eventCreatedOn());
    this.projectName = projectName;
    this.id = id;
    this.batchMode = batchMode;
    this.targetSha = indexEvent.targetSha();
    this.metaSha = indexEvent.metaSha();
  }

  protected IndexChange(EventType type, String projectName, int id, Instant createdOn) {
    super(type, createdOn);
    this.projectName = projectName;
    this.id = id;
    this.batchMode = false;
    this.targetSha = null;
    this.metaSha = null;
  }

  public String getId() {
    return Strings.nullToEmpty(projectName) + "~" + id;
  }

  public String getProjectName() {
    return projectName;
  }

  public int getChangeId() {
    return id;
  }

  public boolean isBatch() {
    return batchMode;
  }

  @Override
  public String toString() {
    return type + "[" + getId() + "]";
  }

  public static final class Update extends IndexChange {
    static final EventType TYPE = EventType.INDEX_CHANGE_UPDATE;

    public Update(String projectName, int id, ChangeIndexEvent indexEvent) {
      super(TYPE, projectName, id, false, indexEvent);
    }
  }

  public static final class BatchUpdate extends IndexChange {
    static final EventType TYPE = EventType.INDEX_CHANGE_UPDATE_BATCH;

    public BatchUpdate(String projectName, int id, ChangeIndexEvent indexEvent) {
      super(TYPE, projectName, id, true, indexEvent);
    }
  }

  public static final class Delete extends IndexChange {
    static final EventType TYPE = EventType.INDEX_CHANGE_DELETION;

    public Delete(String projectName, int id) {
      this(projectName, id, Instant.now());
    }

    public Delete(String projectName, int id, Instant createdOn) {
      super(TYPE, projectName, id, createdOn);
    }
  }
}
