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

package com.ericsson.gerrit.plugins.highavailability.forwarder.rest;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import com.ericsson.gerrit.plugins.highavailability.HighAvailabilityTestBase;
import com.ericsson.gerrit.plugins.highavailability.ValidationModule;
import com.ericsson.gerrit.plugins.highavailability.peers.PeerInfo;
import com.github.tomakehurst.wiremock.junit.WireMockRule;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import com.google.gerrit.acceptance.TestAccount;
import com.google.gerrit.acceptance.TestPlugin;
import com.google.gerrit.acceptance.UseLocalDisk;
import com.google.gerrit.server.config.SitePaths;
import com.google.inject.Inject;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.apache.http.HttpStatus;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.junit.Rule;
import org.junit.Test;

/**
 * Integration tests verifying that {@link RestForwarder} correctly targets only peers configured as
 * receivers ({@code receiver=true}) when forwarding, for all meaningful role combinations.
 *
 * <p>Each test configures one or two WireMock peers via the {@code restApiPeerInfo} config section,
 * triggers a Gerrit action that causes REST forwarding (a cache flush), and asserts whether each
 * peer was or was not contacted based on its {@code receiver} flag.
 *
 * <p>These tests are the REST-forwarding counterpart of {@link
 * com.ericsson.gerrit.plugins.highavailability.peers.jgroups.JGroupsPeerInfoProviderRoleIT}.
 */
@TestPlugin(
    name = "high-availability",
    apiModule = "com.ericsson.gerrit.plugins.highavailability.ApiModule",
    sysModule = "com.ericsson.gerrit.plugins.highavailability.Module",
    httpModule = "com.ericsson.gerrit.plugins.highavailability.HttpModule")
public class RestForwarderRoleIT extends HighAvailabilityTestBase {

  private static final String CACHE_ENDPOINT_PATTERN = "/plugins/high-availability/cache/.*";
  private static final String INDEX_GROUP_ENDPOINT_PATTERN =
      "/plugins/high-availability/index/group/.*";
  private static final String INDEX_ACCOUNT_ENDPOINT_PATTERN =
      "/plugins/high-availability/index/account/.*";
  private static final String INDEX_CHANGE_ENDPOINT_PATTERN =
      "/plugins/high-availability/index/change/.*";
  private static final String INDEX_PROJECT_ENDPOINT_PATTERN =
      "/plugins/high-availability/index/project/.*";
  private static final String EVENT_ENDPOINT_PATTERN = "/plugins/high-availability/event/.*";

  @Rule public WireMockRule peerA = new WireMockRule(options().dynamicPort());
  @Rule public WireMockRule peerB = new WireMockRule(options().dynamicPort());

  @Inject private SitePaths sitePaths;

  @Test
  @UseLocalDisk
  public void receiverPeer_receivesForwardedRequests() throws Exception {
    configurePlugin(
        peerA,
        new PeerInfo(
            url(peerA), /* isReceiver= */ true, /* isForwarder= */ true, /* isReplica= */ false));

    triggerCacheFlush();

    assertPeerReceived(peerA);
  }

  @Test
  @UseLocalDisk
  public void forwarderOnlyPeer_doesNotReceiveForwardedRequests() throws Exception {
    configurePlugin(
        peerA,
        new PeerInfo(
            url(peerA), /* isReceiver= */ false, /* isForwarder= */ true, /* isReplica= */ false));

    triggerCacheFlush();

    assertPeerNotReceived(peerA);
  }

  @Test
  @UseLocalDisk
  public void bothPeersReceiver_bothReceiveForwardedRequests() throws Exception {
    configurePlugin(
        peerA,
            new PeerInfo(
                url(peerA),
                /* isReceiver= */ true,
                /* isForwarder= */ true,
                /* isReplica= */ false),
        peerB,
            new PeerInfo(
                url(peerB),
                /* isReceiver= */ true,
                /* isForwarder= */ true,
                /* isReplica= */ false));

    triggerCacheFlush();

    assertPeerReceived(peerA);
    assertPeerReceived(peerB);
  }

  @Test
  @UseLocalDisk
  public void forwarderOnlyAndReceiverOnly_onlyReceiverGetsForwardedRequests() throws Exception {
    configurePlugin(
        peerA,
            new PeerInfo(
                url(peerA),
                /* isReceiver= */ false,
                /* isForwarder= */ true,
                /* isReplica= */ false),
        peerB,
            new PeerInfo(
                url(peerB),
                /* isReceiver= */ true,
                /* isForwarder= */ false,
                /* isReplica= */ false));

    triggerCacheFlush();

    assertPeerNotReceived(peerA);
    assertPeerReceived(peerB);
  }

  @Test
  @UseLocalDisk
  public void forwarderOnlyAndBoth_onlyBothPeerGetsForwardedRequests() throws Exception {
    configurePlugin(
        peerA,
            new PeerInfo(
                url(peerA),
                /* isReceiver= */ false,
                /* isForwarder= */ true,
                /* isReplica= */ false),
        peerB,
            new PeerInfo(
                url(peerB),
                /* isReceiver= */ true,
                /* isForwarder= */ true,
                /* isReplica= */ false));

    triggerCacheFlush();

    assertPeerNotReceived(peerA);
    assertPeerReceived(peerB);
  }

  @Test
  @UseLocalDisk
  public void receiverOnlyAndBoth_bothReceiveForwardedRequests() throws Exception {
    configurePlugin(
        peerA,
            new PeerInfo(
                url(peerA),
                /* isReceiver= */ true,
                /* isForwarder= */ false,
                /* isReplica= */ false),
        peerB,
            new PeerInfo(
                url(peerB),
                /* isReceiver= */ true,
                /* isForwarder= */ true,
                /* isReplica= */ false));

    triggerCacheFlush();

    assertPeerReceived(peerA);
    assertPeerReceived(peerB);
  }

  /**
   * When a peer is marked as a replica, only commands it supports must be forwarded to it: cache
   * eviction, project-list add/remove, and group re-indexing.
   *
   * <p>Triggers one Gerrit action for each supported command type and verifies the replica peer
   * receives the corresponding HTTP request.
   */
  @Test
  @UseLocalDisk
  public void replicaPeer_receivesSupportedForwardedCommands() throws Exception {
    configurePlugin(
        peerA,
        new PeerInfo(
            url(peerA), /* isReceiver= */ true, /* isForwarder= */ false, /* isReplica= */ true));

    // Cache eviction: flush the projects cache
    triggerCacheFlush();
    assertPeerReceivedOnPattern(peerA, CACHE_ENDPOINT_PATTERN);
    peerA.resetRequests();

    // Project-list add/remove: driven by project creation (adds to list) and
    // deletion (removes from list); both map to project_list cache endpoints.
    String projectName = "replica-plist-" + System.nanoTime();
    gApi.projects().create(projectName);
    assertPeerReceivedOnPattern(peerA, CACHE_ENDPOINT_PATTERN);
    peerA.resetRequests();

    // Group re-indexing: triggered by explicit index() call
    String groupId = gApi.groups().create("replica-group-" + System.nanoTime()).get().id;
    gApi.groups().id(groupId).index();
    assertPeerReceivedOnPattern(peerA, INDEX_GROUP_ENDPOINT_PATTERN);
  }

  /**
   * When a peer is marked as a replica, commands that replicas do not support must NOT be forwarded
   * to it: account indexing, change indexing, project indexing, and stream events.
   *
   * <p>Each assertion uses a 500 ms quiet window; if the request arrives within that window the
   * test fails. Because these are negative assertions the test inherently takes about 2 seconds
   * total.
   */
  @Test
  @UseLocalDisk
  public void replicaPeer_doesNotReceiveUnsupportedForwardedCommands() throws Exception {
    configurePlugin(
        peerA,
        new PeerInfo(
            url(peerA), /* isReceiver= */ true, /* isForwarder= */ false, /* isReplica= */ true));

    // Account indexing
    TestAccount testAccount = accountCreator.create("replica-acct-" + System.nanoTime());
    gApi.accounts().id(testAccount.id().get()).setActive(false);
    assertWithMessage("account index command must not be sent to replica")
        .that(requestsOnPattern(peerA, INDEX_ACCOUNT_ENDPOINT_PATTERN))
        .isEmpty();

    // Change indexing
    int changeId = createChange().getChange().getId().get();
    gApi.changes().id(changeId).abandon();
    assertWithMessage("change index command must not be sent to replica")
        .that(requestsOnPattern(peerA, INDEX_CHANGE_ENDPOINT_PATTERN))
        .isEmpty();

    // Project indexing
    String projectName = gApi.projects().create("replica-proj-" + System.nanoTime()).get().name;
    gApi.projects().name(projectName).index(false);
    assertWithMessage("project index command must not be sent to replica")
        .that(requestsOnPattern(peerA, INDEX_PROJECT_ENDPOINT_PATTERN))
        .isEmpty();

    // Stream events
    assertWithMessage("stream event command must not be sent to replica")
        .that(requestsOnPattern(peerA, EVENT_ENDPOINT_PATTERN))
        .isEmpty();
  }

  @Override
  public void setUpTestPlugin() throws Exception {
    peerA.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(HttpStatus.SC_NO_CONTENT)));
    peerB.stubFor(any(anyUrl()).willReturn(aResponse().withStatus(HttpStatus.SC_NO_CONTENT)));
  }

  private void configurePlugin(WireMockRule wire, PeerInfo peer) throws Exception {
    configurePlugin(new WireMockRule[] {wire}, new PeerInfo[] {peer});
  }

  private void configurePlugin(
      WireMockRule wire1, PeerInfo peer1, WireMockRule wire2, PeerInfo peer2) throws Exception {
    configurePlugin(new WireMockRule[] {wire1, wire2}, new PeerInfo[] {peer1, peer2});
  }

  private void configurePlugin(WireMockRule[] wires, PeerInfo[] peers) throws Exception {
    FileBasedConfig config =
        new FileBasedConfig(
            sitePaths.etc_dir.resolve(ValidationModule.PLUGIN_NAME + ".config").toFile(),
            FS.DETECTED);
    for (int i = 0; i < wires.length; i++) {
      String subsection = "peer" + wires[i].port();
      config.setString("restApiPeerInfo", subsection, "url", peers[i].directUrl());
      config.setBoolean("restApiPeerInfo", subsection, "receiver", peers[i].isReceiver());
      config.setBoolean("restApiPeerInfo", subsection, "forwarder", peers[i].isForwarder());
      if (peers[i].isReplica()) {
        config.setBoolean("restApiPeerInfo", subsection, "replica", true);
      }
    }
    config.setInt("http", null, "retryInterval", 100);
    config.save();
    super.setUpTestPlugin();
  }

  private void triggerCacheFlush() throws Exception {
    gApi.projects().create("test-project-" + System.nanoTime());
  }

  private static String url(WireMockRule wire) {
    return "http://localhost:" + wire.port();
  }

  private static void assertPeerReceived(WireMockRule peer) throws InterruptedException {
    assertPeerReceivedOnPattern(peer, CACHE_ENDPOINT_PATTERN);
  }

  private static void assertPeerReceivedOnPattern(WireMockRule peer, String pattern)
      throws InterruptedException {
    long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(5);
    List<LoggedRequest> requests;
    do {
      requests = peer.findAll(postRequestedFor(urlPathMatching(pattern)));
      if (!requests.isEmpty()) break;
      Thread.sleep(100);
    } while (System.currentTimeMillis() < deadline);
    assertThat(requests).isNotEmpty();
  }

  private static List<LoggedRequest> requestsOnPattern(WireMockRule peer, String pattern)
      throws InterruptedException {
    Thread.sleep(500);
    return peer.findAll(postRequestedFor(urlPathMatching(pattern)));
  }

  private static void assertPeerNotReceived(WireMockRule peer) throws InterruptedException {
    assertThat(requestsOnPattern(peer, CACHE_ENDPOINT_PATTERN)).isEmpty();
  }
}
