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

import com.ericsson.gerrit.plugins.highavailability.Configuration;
import com.ericsson.gerrit.plugins.highavailability.Configuration.JGroups;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ChangeIndexEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.Forwarder;
import com.ericsson.gerrit.plugins.highavailability.forwarder.ForwarderMetricsRegistry;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.AddToProjectList;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.Command;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandProcessor;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.CommandsGson;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.DeleteAllProjectChangesFromIndex;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.EvictCache;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexAccount;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexChange;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexGroup;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.IndexProject;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.PostEvent;
import com.ericsson.gerrit.plugins.highavailability.forwarder.commands.RemoveFromProjectList;
import com.google.common.flogger.FluentLogger;
import com.google.gerrit.server.events.Event;
import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.Singleton;
import dev.failsafe.FailsafeExecutor;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map.Entry;
import java.util.concurrent.CompletableFuture;
import org.jgroups.Address;
import org.jgroups.ObjectMessage;
import org.jgroups.blocks.MessageDispatcher;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.ResponseMode;
import org.jgroups.util.Rsp;
import org.jgroups.util.RspList;

@Singleton
public class JGroupsForwarder implements Forwarder {
  private static final FluentLogger log = FluentLogger.forEnclosingClass();

  private final MessageDispatcher dispatcher;
  private final JGroups jgroupsConfig;
  private final Gson gson;
  private final FailsafeExecutor<Result> executor;
  private final ForwarderMetricsRegistry metricsRegistry;

  @Inject
  JGroupsForwarder(
      MessageDispatcher dispatcher,
      Configuration cfg,
      @CommandsGson Gson gson,
      @JGroupsForwarderExecutor FailsafeExecutor<Result> executor,
      ForwarderMetricsRegistry metricsRegistry) {
    this.dispatcher = dispatcher;
    this.jgroupsConfig = cfg.jgroups();
    this.gson = gson;
    this.executor = executor;

    this.metricsRegistry = metricsRegistry;
    this.executor.onComplete(
        ev -> {
          this.metricsRegistry.get(ev.getResult().type()).recordRetries(ev.getAttemptCount());
        });
  }

  @Override
  public CompletableFuture<Result> indexAccount(int accountId) {
    return execute(new IndexAccount(accountId, Instant.now()));
  }

  @Override
  public CompletableFuture<Result> indexChange(
      String projectName, int changeId, ChangeIndexEvent indexEvent) {
    return execute(new IndexChange.Update(projectName, changeId, indexEvent));
  }

  @Override
  public CompletableFuture<Result> batchIndexChange(
      String projectName, int changeId, ChangeIndexEvent indexEvent) {
    return execute(new IndexChange.BatchUpdate(projectName, changeId, indexEvent));
  }

  @Override
  public CompletableFuture<Result> deleteChangeFromIndex(String projectName, int changeId) {
    return execute(new IndexChange.Delete(projectName, changeId));
  }

  @Override
  public CompletableFuture<Result> indexGroup(String uuid) {
    return execute(new IndexGroup(uuid, Instant.now()));
  }

  @Override
  public CompletableFuture<Result> indexProject(String projectName) {
    return execute(new IndexProject(projectName, Instant.now()));
  }

  @Override
  public CompletableFuture<Result> send(Event event) {
    return execute(new PostEvent(event, Instant.ofEpochSecond(event.eventCreatedOn)));
  }

  @Override
  public CompletableFuture<Result> evict(String cacheName, Object key) {
    return execute(new EvictCache(cacheName, gson.toJson(key), Instant.now()));
  }

  @Override
  public CompletableFuture<Result> addToProjectList(String projectName) {
    return execute(new AddToProjectList(projectName, Instant.now()));
  }

  @Override
  public CompletableFuture<Result> removeFromProjectList(String projectName) {
    return execute(new RemoveFromProjectList(projectName, Instant.now()));
  }

  @Override
  public CompletableFuture<Result> deleteAllChangesForProject(String projectName) {
    return execute(new DeleteAllProjectChangesFromIndex(projectName, Instant.now()));
  }

  private CompletableFuture<Result> execute(Command cmd) {
    return executor
        .getAsync(() -> executeOnce(cmd))
        .thenApplyAsync(
            result -> {
              metricsRegistry.get(cmd.type).recordResult(result.result());
              metricsRegistry
                  .get(cmd.type)
                  .recordLatency(Duration.between(cmd.eventCreatedOn, Instant.now()).toMillis());
              return result;
            });
  }

  private Result executeOnce(Command cmd) {
    String json = gson.toJson(cmd);
    try {
      logJGroupsInfo();

      if (dispatcher.getChannel().getView().size() < 2) {
        log.atFine().log("Less than two members in cluster, not sending %s", json);
        return new Result(cmd.type, false);
      }

      log.atFine().log("Sending %s", json);
      RequestOptions options =
          new RequestOptions(ResponseMode.GET_FIRST, jgroupsConfig.timeout().toMillis());
      RspList<Object> list = dispatcher.castMessage(null, new ObjectMessage(null, json), options);

      log.atFine().log("Received response list length = %s", list.size());
      if (list.isEmpty()) {
        return new Result(cmd.type, false);
      }

      for (Entry<Address, Rsp<Object>> e : list.entrySet()) {
        log.atFine().log("Response object %s", e);
        if (e.getValue().getValue() instanceof CommandProcessor.Result result) {
          if (!Boolean.TRUE.equals(result.success())) {
            log.atWarning().withCause(result.throwable()).log(
                "Received a non TRUE response from receiver %s: %s (%s)",
                e.getKey(), result.success(), result.message());
            return new Result(cmd.type, false);
          }
        } else {
          log.atSevere().log(
              "Received unparsable message response from peer %s in response to %s.",
              e.getKey(), json);
          return new Result(cmd.type, false);
        }
      }
      log.atFine().log("Successfully sent message %s", json);
      return new Result(cmd.type, true);
    } catch (Exception e) {
      log.atWarning().withCause(e).log("Forwarding %s failed", json);
      return new Result(cmd.type, false);
    }
  }

  private void logJGroupsInfo() {
    log.atFine().log("My address: %s", dispatcher.getChannel().getAddress());
    List<Address> members = dispatcher.getChannel().getView().getMembers();
    for (Address m : members) {
      log.atFine().log("Member: %s", m);
    }
  }
}
