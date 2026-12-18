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
import static com.google.common.truth.Truth.assertWithMessage;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Instant;

/** Assertions on the JSON which is put on the wire. */
public final class WireAssertions {

  /**
   * Asserts that both JSON documents are equal, the order of the object members is ignored. The
   * expected JSON may be written with single quotes to be readable in Java source.
   */
  public static void assertJsonEquals(String actualJson, String expectedJson) {
    assertJsonEquals("", actualJson, expectedJson);
  }

  /** Same as above, the context is added to the failure message. */
  public static void assertJsonEquals(String context, String actualJson, String expectedJson) {
    assertThat(actualJson).isNotNull();
    JsonElement actual = JsonParser.parseString(actualJson);
    JsonElement expected = JsonParser.parseString(expectedJson.replace('\'', '"'));
    assertWithMessage("%s actual JSON: %s", context, actualJson).that(actual).isEqualTo(expected);
  }

  /**
   * Asserts that the JSON document equals the expected one, once the number member {@code
   * timestampMember} has been removed from the document and found to be a point in time within the
   * given range.
   */
  public static void assertJsonEqualsIgnoringTimestamp(
      String actualJson,
      String expectedJson,
      String timestampMember,
      Instant notBefore,
      Instant notAfter) {
    JsonObject actual = JsonParser.parseString(actualJson).getAsJsonObject();
    JsonElement timestamp = actual.remove(timestampMember);
    assertWithMessage("member '%s' in %s", timestampMember, actualJson).that(timestamp).isNotNull();
    assertThat(timestamp.getAsLong()).isAtLeast(notBefore.toEpochMilli());
    assertThat(timestamp.getAsLong()).isAtMost(notAfter.toEpochMilli());
    assertJsonEquals(actual.toString(), expectedJson);
  }

  private WireAssertions() {}
}
