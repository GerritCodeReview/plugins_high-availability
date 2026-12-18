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

import com.ericsson.gerrit.plugins.highavailability.cache.Constants;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheEntry;
import com.google.common.collect.ImmutableList;
import com.google.gerrit.entities.Account;
import com.google.gerrit.entities.AccountGroup;
import com.google.gerrit.entities.Project;

/**
 * A cache and the type of its keys, as the cache is defined in Gerrit core or in a plugin, together
 * with a key to evict.
 *
 * @param pluginName the plugin owning the cache, {@link Constants#GERRIT} for core caches
 * @param name the name of the cache, without the plugin prefix
 * @param keyType the type of the keys of the cache
 * @param key the key to evict
 * @param restKeyJson the JSON of the key in the body of the REST request, written with single
 *     quotes. It is part of the contract with nodes running another version of the plugin.
 * @param jgroupsKeyJson the JSON of the key in the JGroups message, written with single quotes. It
 *     is part of the contract with nodes running another version of the plugin.
 */
public record CacheKeyCase(
    String pluginName,
    String name,
    Class<?> keyType,
    Object key,
    String restKeyJson,
    String jgroupsKeyJson) {
  private static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";

  public static ImmutableList<CacheKeyCase> all() {
    return ImmutableList.of(
        accountId(Constants.ACCOUNTS),
        accountId(Constants.GROUPS_BYMEMBER),
        accountId(Constants.TOKENS),
        core(Constants.GROUPS, AccountGroup.Id.class, AccountGroup.id(42), "{'id':42}"),
        core(
            Constants.GROUPS_BYINCLUDE,
            AccountGroup.UUID.class,
            AccountGroup.uuid(GROUP_UUID),
            "{'uuid':'" + GROUP_UUID + "'}"),
        core(
            Constants.GROUPS_MEMBERS,
            AccountGroup.UUID.class,
            AccountGroup.uuid(GROUP_UUID),
            "{'uuid':'" + GROUP_UUID + "'}"),
        core(
            Constants.PROJECTS,
            Project.NameKey.class,
            Project.nameKey("team/my-project"),
            "'team/my-project'"),
        core("ldap_usernames", String.class, "jdoe", "'jdoe'"),
        core("sshkeys", String.class, "jdoe", "'jdoe'"),
        core("web_sessions", String.class, "aSession=", "'aSession='"),
        plugin("string-keyed", String.class, "some-key", "'some-key'"),
        plugin("integer-keyed", Integer.class, 5, "5"),
        plugin("project-keyed", Project.NameKey.class, Project.nameKey("foo"), "'foo'"));
  }

  /** The JSON of {@code Account.Id} differs: an object in REST but a number in JGroups. */
  private static CacheKeyCase accountId(String name) {
    return new CacheKeyCase(
        Constants.GERRIT, name, Account.Id.class, Account.id(1001), "{'id':1001}", "1001");
  }

  private static CacheKeyCase core(String name, Class<?> keyType, Object key, String keyJson) {
    return new CacheKeyCase(Constants.GERRIT, name, keyType, key, keyJson, keyJson);
  }

  private static CacheKeyCase plugin(String name, Class<?> keyType, Object key, String keyJson) {
    return new CacheKeyCase("my-plugin", name, keyType, key, keyJson, keyJson);
  }

  /** The cache name as it is passed to {@code Forwarder.evict}: plugin caches are prefixed. */
  public String forwardedName() {
    return Constants.GERRIT.equals(pluginName) ? name : pluginName + "." + name;
  }

  /** The entry which is expected to be evicted on the receiving side. */
  public CacheEntry expectedEntry() {
    return new CacheEntry(pluginName, name, key);
  }

  @Override
  public String toString() {
    return forwardedName() + "(" + keyType.getSimpleName() + ")";
  }
}
