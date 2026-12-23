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
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.extensions.registration.PrivateInternals_DynamicMapImpl;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.server.cache.CacheDef;
import com.google.inject.TypeLiteral;
import com.google.inject.util.Providers;

/**
 * A cache and the type of its keys, as the cache is defined in Gerrit core or in a plugin, together
 * with a key to evict.
 *
 * @param pluginName the plugin owning the cache, {@link Constants#GERRIT} for core caches
 * @param name the name of the cache, without the plugin prefix
 * @param keyType the type of the keys of the cache
 * @param key the key to evict
 */
public record CacheKeyCase(String pluginName, String name, Class<?> keyType, Object key) {
  private static final String GROUP_UUID = "90b3042d9094a37985f3f9281391dbbe9a5addad";

  public static ImmutableList<CacheKeyCase> all() {
    return ImmutableList.of(
        core(Constants.ACCOUNTS, Account.Id.class, Account.id(1001)),
        core(Constants.GROUPS_BYMEMBER, Account.Id.class, Account.id(1001)),
        core(Constants.TOKENS, Account.Id.class, Account.id(1001)),
        core(Constants.GROUPS, AccountGroup.Id.class, AccountGroup.id(42)),
        core(Constants.GROUPS_BYINCLUDE, AccountGroup.UUID.class, AccountGroup.uuid(GROUP_UUID)),
        core(Constants.GROUPS_MEMBERS, AccountGroup.UUID.class, AccountGroup.uuid(GROUP_UUID)),
        core(Constants.PROJECTS, Project.NameKey.class, Project.nameKey("team/my-project")),
        core("ldap_usernames", String.class, "jdoe"),
        core("sshkeys", String.class, "jdoe"),
        core("web_sessions", String.class, "aSession="),
        plugin("string-keyed", String.class, "some-key"),
        plugin("integer-keyed", Integer.class, 5),
        plugin("project-keyed", Project.NameKey.class, Project.nameKey("foo")));
  }

  private static CacheKeyCase core(String name, Class<?> keyType, Object key) {
    return new CacheKeyCase(Constants.GERRIT, name, keyType, key);
  }

  private static CacheKeyCase plugin(String name, Class<?> keyType, Object key) {
    return new CacheKeyCase("my-plugin", name, keyType, key);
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

  /** Builds a {@link DynamicMap} of {@link CacheDef} entries for all cases in {@link #all()}. */
  @SuppressWarnings("unchecked")
  public static DynamicMap<CacheDef<?, ?>> buildCacheDefinitions() {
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

    @SuppressWarnings("unchecked")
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
}
