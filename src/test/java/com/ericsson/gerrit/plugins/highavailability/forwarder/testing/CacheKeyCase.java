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

import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.ACCOUNT_GROUP_ID_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.ACCOUNT_GROUP_UUID_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.ACCOUNT_ID_KEY_JGROUPS_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.ACCOUNT_ID_KEY_REST_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.GROUP_UUID;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PLUGIN_INTEGER_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PLUGIN_PROJECT_NAME_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PLUGIN_STRING_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.PROJECT_NAME_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.USERNAME_KEY_JSON;
import static com.ericsson.gerrit.plugins.highavailability.forwarder.testing.WireFixtures.WEB_SESSION_KEY_JSON;

import com.ericsson.gerrit.plugins.highavailability.cache.Constants;
import com.google.common.collect.ImmutableList;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Project;

/**
 * A cache key as it is handed untyped to {@code Forwarder.evict}, together with the JSON it is
 * expected to be serialized to, see {@link WireFixtures}.
 *
 * @param cacheName the name of the cache as passed to the forwarder, plugin caches are prefixed
 *     with the name of the plugin
 * @param key the key to evict
 * @param restKeyJson the expected JSON of the key in the REST forwarder
 * @param jgroupsKeyJson the expected JSON of the key in the JGroups forwarder
 */
public record CacheKeyCase(
    String cacheName, Object key, String restKeyJson, String jgroupsKeyJson) {

  public static ImmutableList<CacheKeyCase> all() {
    return ImmutableList.of(
        forAccountIdKey(Constants.ACCOUNTS),
        forAccountIdKey(Constants.GROUPS_BYMEMBER),
        forAccountIdKey(Constants.TOKENS),
        forObjectKey(Constants.GROUPS, AccountGroup.id(42), ACCOUNT_GROUP_ID_KEY_JSON),
        forObjectKey(
            Constants.GROUPS_BYINCLUDE, AccountGroup.uuid(GROUP_UUID), ACCOUNT_GROUP_UUID_KEY_JSON),
        forObjectKey(
            Constants.GROUPS_MEMBERS, AccountGroup.uuid(GROUP_UUID), ACCOUNT_GROUP_UUID_KEY_JSON),
        forObjectKey(Constants.PROJECTS, Project.nameKey("team/my-project"), PROJECT_NAME_KEY_JSON),
        forObjectKey("ldap_usernames", "jdoe", USERNAME_KEY_JSON),
        forObjectKey("sshkeys", "jdoe", USERNAME_KEY_JSON),
        forObjectKey("web_sessions", "aSession=", WEB_SESSION_KEY_JSON),
        forObjectKey("my-plugin.string-keyed", "some-key", PLUGIN_STRING_KEY_JSON),
        forObjectKey("my-plugin.integer-keyed", 5, PLUGIN_INTEGER_KEY_JSON),
        forObjectKey(
            "my-plugin.project-keyed", Project.nameKey("foo"), PLUGIN_PROJECT_NAME_KEY_JSON));
  }

  private static CacheKeyCase forAccountIdKey(String cacheName) {
    return new CacheKeyCase(
        cacheName, Account.id(1001), ACCOUNT_ID_KEY_REST_JSON, ACCOUNT_ID_KEY_JGROUPS_JSON);
  }

  private static CacheKeyCase forObjectKey(String cacheName, Object key, String keyJson) {
    return new CacheKeyCase(cacheName, key, keyJson, keyJson);
  }

  @Override
  public String toString() {
    return cacheName + "(" + key.getClass().getSimpleName() + ")";
  }
}
