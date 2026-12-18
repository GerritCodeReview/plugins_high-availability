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

package com.ericsson.gerrit.plugins.highavailability.forwarder.jgroups;

import static com.google.common.truth.Truth.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.forwarder.CacheKeyJsonParser;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.CacheKeyCase;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetrics;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ProcessorMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessorImpl;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.ForwarderCommandsModule;
import com.ericsson.gerrit.plugins.highavailability.forwarder.testing.ForwardingContractTestBase;
import com.google.gerrit.extensions.registration.DynamicMap;
import com.google.gerrit.extensions.registration.PrivateInternals_DynamicMapImpl;
import com.google.gerrit.extensions.registration.RegistrationHandle;
import com.google.gerrit.server.cache.CacheDef;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.inject.TypeLiteral;
import com.google.inject.util.Providers;
import com.google.gerrit.server.git.WorkQueue;
import com.google.gson.Gson;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import org.jgroups.Address;
import org.jgroups.Message;
import org.jgroups.ObjectMessage;
import org.jgroups.blocks.MessageDispatcher;
import org.jgroups.util.Rsp;
import org.jgroups.util.RspList;
import org.jgroups.util.UUID;
import org.junit.Before;

/**
 * The real {@link JGroupsForwarder} sends to the real {@link JGroupsMessageProcessor} on top of the
 * real {@link CommandProcessorImpl}. Only the JGroups dispatcher between them and the handlers
 * behind them are mocks. Both sides use the {@code CommandsGson} as it is built in production.
 */
public class JGroupsForwardingContractTest extends ForwardingContractTestBase {
  private static final Address LOCAL = new UUID(1, 1);
  private static final Address PEER = new UUID(2, 2);

  private final List<Object> undeliveredMessages = new ArrayList<>();
  private JGroupsForwarder forwarder;
  private JGroupsMessageProcessor receiver;

  @Before
  public void setUp() throws Exception {
    Gson gson = new ForwarderCommandsModule().buildCommandsGson(new EventGsonProvider().get());
    forwarder = createForwarder(gson);
    receiver = createReceiver(gson);
  }

  @Override
  protected Forwarder forwarder() {
    return forwarder;
  }

  @Override
  protected void deliverToReceiver() {
    for (Object message : undeliveredMessages) {
      assertThat(receiver.handle(new ObjectMessage(null, message))).isEqualTo(true);
    }
    undeliveredMessages.clear();
  }

  private JGroupsForwarder createForwarder(Gson gson) throws Exception {
    Configuration cfg = mock(Configuration.class, RETURNS_DEEP_STUBS);
    when(cfg.jgroups().maxTries()).thenReturn(1);
    when(cfg.jgroups().retryInterval()).thenReturn(Duration.ofMillis(1));
    when(cfg.jgroups().threadPoolSize()).thenReturn(2);
    when(cfg.jgroups().timeout()).thenReturn(Duration.ofSeconds(1));

    MessageDispatcher dispatcher = mock(MessageDispatcher.class, RETURNS_DEEP_STUBS);
    when(dispatcher.getChannel().getView().size()).thenReturn(2);
    when(dispatcher.getChannel().getView().getMembers()).thenReturn(List.of(LOCAL, PEER));
    when(dispatcher.castMessage(any(), any(), any()))
        .thenAnswer(
            invocation -> {
              Message message = invocation.getArgument(1);
              undeliveredMessages.add(message.getObject());
              return new RspList<>(Map.of(PEER, new Rsp<>(true)));
            });

    WorkQueue workQueue = mock(WorkQueue.class);
    when(workQueue.createQueue(2, "JGroupsForwarder"))
        .thenReturn(new ScheduledThreadPoolExecutor(2));
    ForwarderMetricsRegistry metricsRegistry = mock(ForwarderMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ForwarderMetrics.class));

    return new JGroupsForwarder(
        dispatcher, cfg, gson, new FailsafeExecutorProvider(cfg, workQueue).get(), metricsRegistry);
  }

  private JGroupsMessageProcessor createReceiver(Gson gson) {
    ProcessorMetricsRegistry metricsRegistry = mock(ProcessorMetricsRegistry.class);
    when(metricsRegistry.get(any())).thenReturn(mock(ProcessorMetrics.class));

    DynamicMap<CacheDef<?, ?>> cacheDefs = cacheDefinitions();
    return new JGroupsMessageProcessor(
        gson,
        new CommandProcessorImpl(
            indexChangeHandler,
            indexBatchChangeHandler,
            indexAccountHandler,
            indexGroupHandler,
            indexProjectHandler,
            cacheEvictionHandler,
            g -> new CacheKeyJsonParser(cacheDefs, g),
            gson,
            eventHandler,
            projectListUpdateHandler,
            metricsRegistry));
  }

  @SuppressWarnings("unchecked")
  private static DynamicMap<CacheDef<?, ?>> cacheDefinitions() {
    PrivateInternals_DynamicMapImpl<CacheDef<?, ?>> cacheDefs =
        (PrivateInternals_DynamicMapImpl<CacheDef<?, ?>>) DynamicMap.<CacheDef<?, ?>>emptyMap();
    for (CacheKeyCase cacheCase : CacheKeyCase.all()) {
      CacheDef<?, ?> cacheDef = mock(CacheDef.class);
      when(cacheDef.name()).thenReturn(cacheCase.name());
      when(cacheDef.keyType()).thenAnswer(_ -> TypeLiteral.get(cacheCase.keyType()));
      RegistrationHandle unused =
          cacheDefs.put(cacheCase.pluginName(), cacheCase.name(), Providers.of(cacheDef));
    }
    return cacheDefs;
  }
}
