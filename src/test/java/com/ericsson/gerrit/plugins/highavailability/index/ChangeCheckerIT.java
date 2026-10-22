// Copyright (C) 2021 The Android Open Source Project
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

package com.ericsson.gerrit.plugins.highavailability.index;

import static com.google.common.truth.Truth.assertThat;

import com.ericsson.gerrit.plugins.highavailability.ChangeKey;
import com.ericsson.gerrit.plugins.highavailability.HighAvailabilityTestBase;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.google.gerrit.acceptance.PushOneCommit.Result;
import com.google.gerrit.acceptance.TestPlugin;
import com.google.gerrit.acceptance.UseLocalDisk;
import com.google.gerrit.entities.RefNames;
import java.io.IOException;
import java.util.Optional;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.junit.Test;

@TestPlugin(
    name = "high-availability",
    apiModule = "com.ericsson.gerrit.plugins.highavailability.ApiModule",
    sysModule = "com.ericsson.gerrit.plugins.highavailability.Module",
    httpModule = "com.ericsson.gerrit.plugins.highavailability.HttpModule")
public class ChangeCheckerIT extends HighAvailabilityTestBase {

  ChangeCheckerImpl.Factory changeCheckerFactory;

  @Override
  public void setUpTestPlugin() throws Exception {
    super.setUpTestPlugin();
    changeCheckerFactory = plugin.getSysInjector().getInstance(ChangeCheckerImpl.Factory.class);
  }

  @Test
  @UseLocalDisk
  public void shouldPopulateMetaSha() throws Exception {
    Result change = createChange();
    ChangeChecker changeChecker = checkerFor(change);
    Optional<ChangeIndexEvent> eventOption = changeChecker.newIndexEvent();

    assertThat(eventOption.isPresent()).isTrue();
    ChangeIndexEvent event = eventOption.get();
    assertThat(event.metaSha()).isNotNull();
    assertThat(event.metaSha()).isEqualTo(readMetaSha(change));
  }

  @Test
  @UseLocalDisk
  public void shouldReturnIsUpToDateTrueWhenEventContainsCorrectMetaAndTargetSha()
      throws Exception {
    Result change = createChange();
    ChangeChecker changeChecker = checkerFor(change);
    Optional<ChangeIndexEvent> event = changeChecker.newIndexEvent();

    assertThat(changeChecker.isChangeUpToDate(event.get())).isTrue();
  }

  @Test
  @UseLocalDisk
  public void shouldReturnIsUpToDateTrueWhenTargetShaIsNull() throws Exception {
    Result change = createChange();
    ChangeChecker changeChecker = checkerFor(change);
    ChangeIndexEvent original = changeChecker.newIndexEvent().get();
    ChangeIndexEvent noTarget =
        new ChangeIndexEvent(original.eventCreatedOn(), null, original.metaSha());

    assertThat(changeChecker.isChangeUpToDate(noTarget)).isTrue();
  }

  @Test
  @UseLocalDisk
  public void shouldReturnFalseWhenMetaShaIsNotUpToDate() throws Exception {
    String testMetaRefSha = "6212efebe6e8b9f439a8ad013243e602afab7441";
    Result change = createChange();
    ChangeChecker changeChecker = checkerFor(change);
    ChangeIndexEvent original = changeChecker.newIndexEvent().get();
    ChangeIndexEvent staleEvent =
        new ChangeIndexEvent(original.eventCreatedOn(), original.targetSha(), testMetaRefSha);

    assertThat(changeChecker.isChangeUpToDate(staleEvent)).isFalse();
  }

  @Test
  @UseLocalDisk
  public void shouldReturnFalseWhenTargetShaIsNotUpToDate() throws Exception {
    String testTargetRefSha = "abed47baf2818a86b68cf712073a748a6b5b293e";
    Result change = createChange();
    ChangeChecker changeChecker = checkerFor(change);
    ChangeIndexEvent original = changeChecker.newIndexEvent().get();
    ChangeIndexEvent staleEvent =
        new ChangeIndexEvent(original.eventCreatedOn(), testTargetRefSha, original.metaSha());

    assertThat(changeChecker.isChangeUpToDate(staleEvent)).isFalse();
  }

  private ChangeChecker checkerFor(Result change) {
    return changeCheckerFactory.create(
        new ChangeKey(change.getChange().change().getProject(), change.getChange().getId()));
  }

  private String readMetaSha(Result change) throws IOException {
    try (Repository repo = repoManager.openRepository(change.getChange().change().getProject())) {
      String refName = RefNames.changeMetaRef(change.getChange().getId());
      Ref ref = repo.exactRef(refName);
      if (ref == null) {
        return null;
      }

      return ref.getTarget().getObjectId().getName();
    }
  }
}
