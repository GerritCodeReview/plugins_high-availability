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

import com.ericsson.gerrit.plugins.highavailability.HighAvailabilityTestBase;
import com.ericsson.gerrit.plugins.highavailability.ValidationModule;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.CommandsModule;
import com.ericsson.gerrit.plugins.highavailability.payload.commands.EvictCache;
import com.google.gerrit.acceptance.TestPlugin;
import com.google.gerrit.acceptance.UseLocalDisk;
import com.google.gerrit.server.events.EventGsonProvider;
import com.google.gson.Gson;
import java.io.ByteArrayInputStream;
import java.net.ServerSocket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.jgroups.JChannel;
import org.jgroups.Message;
import org.jgroups.ObjectMessage;
import org.jgroups.Receiver;
import org.jgroups.blocks.MessageDispatcher;
import org.jgroups.blocks.RequestOptions;
import org.jgroups.blocks.ResponseMode;
import org.jgroups.util.RspList;
import org.junit.After;
import org.junit.Test;

/**
 * Integration tests verifying that {@link JGroupsForwarder} correctly sends JGroups messages only
 * when the local node is configured as a forwarder ({@code main.forwarder=true}), and that the
 * local node processes incoming JGroups messages only when it is configured as a receiver ({@code
 * main.receiver=true}).
 *
 * <p>Each test spins up a second in-process {@link JChannel} that acts as a simulated peer on the
 * same loopback cluster. The peer counts incoming messages so the test can assert whether the
 * Gerrit node forwarded anything. For receiver-role tests the peer sends a message to the Gerrit
 * node and asserts whether a reply is returned.
 *
 * <p>These tests are the JGroups-transport counterpart of {@link
 * com.ericsson.gerrit.plugins.highavailability.forwarder.rest.RestForwarderRoleIT}.
 */
@TestPlugin(
    name = "high-availability",
    apiModule = "com.ericsson.gerrit.plugins.highavailability.ApiModule",
    sysModule = "com.ericsson.gerrit.plugins.highavailability.Module",
    httpModule = "com.ericsson.gerrit.plugins.highavailability.HttpModule")
public class JGroupsForwarderRoleIT extends HighAvailabilityTestBase {

  /** Name of the loopback stack resource shipped for tests. */
  private static final String STACK_RESOURCE =
      "com/ericsson/gerrit/plugins/highavailability/forwarder/jgroups/loopback.xml";

  private static final String CLUSTER = "GerritHATest";

  /**
   * Ports chosen at set-up time. Port A is claimed by the Gerrit plugin's JChannel; port B is used
   * by the test-peer channel.
   */
  private int portA;

  private int portB;

  /** The simulated peer channel; closed after each test. */
  private JChannel peerChannel;

  @After
  public void closePeer() throws Exception {
    if (peerChannel != null && peerChannel.isOpen()) {
      peerChannel.close();
    }
  }

  @Test
  @UseLocalDisk
  public void forwarder_sendsMessagesToCluster() throws Exception {
    configurePlugin(/* forwarder= */ true, /* receiver= */ true);
    assertEventForwarding();
  }

  @Test
  @UseLocalDisk
  public void forwarderOnly_sendsMessagesToCluster() throws Exception {
    configurePlugin(/* forwarder= */ true, /* receiver= */ false);
    assertEventForwarding();
  }

  private void assertEventForwarding() throws Exception {
    RecordingReceiver peerReceiver = new RecordingReceiver(1);
    peerChannel = connectPeer(peerReceiver);

    triggerCacheFlush();

    assertThat(peerReceiver.awaitMessage(5, TimeUnit.SECONDS)).isTrue();
    assertThat(peerReceiver.messageCount()).isGreaterThan(0);
  }

  @Test
  @UseLocalDisk
  public void receiverOnly_doesNotSendMessagesToCluster() throws Exception {
    configurePlugin(/* forwarder= */ false, /* receiver= */ true);

    RecordingReceiver peerReceiver = new RecordingReceiver(1);
    peerChannel = connectPeer(peerReceiver);

    triggerCacheFlush();

    // Wait a moment to be sure no message arrives.
    assertThat(peerReceiver.awaitMessage(500, TimeUnit.MILLISECONDS)).isFalse();
    assertThat(peerReceiver.messageCount()).isEqualTo(0);
  }

  @Test
  @UseLocalDisk
  public void receiver_processeIncomingMessages() throws Exception {
    configurePlugin(/* forwarder= */ true, /* receiver= */ true);
    assertIncomingMsgProcessing();
  }

  @Test
  @UseLocalDisk
  public void receiverOnly_processesIncomingMessages() throws Exception {
    configurePlugin(/* forwarder= */ false, /* receiver= */ true);
    assertIncomingMsgProcessing();
  }

  private void assertIncomingMsgProcessing() throws Exception {
    peerChannel = connectPeer(new RecordingReceiver(0));
    MessageDispatcher peerDispatcher = new MessageDispatcher(peerChannel, /* handler= */ null);

    Object reply = sendCacheEvictMessage(peerDispatcher);

    // A receiver node has a RequestHandler bound; it must return Boolean.TRUE.
    assertThat(reply).isEqualTo(Boolean.TRUE);
  }

  @Test
  @UseLocalDisk
  public void forwarderOnly_doesNotProcessIncomingMessages() throws Exception {
    configurePlugin(/* forwarder= */ true, /* receiver= */ false);

    peerChannel = connectPeer(new RecordingReceiver(0));
    MessageDispatcher peerDispatcher = new MessageDispatcher(peerChannel, /* handler= */ null);

    // A forwarder-only node has no RequestHandler; the response list is empty
    // or contains a null/exception value instead of Boolean.TRUE.
    Object reply = sendCacheEvictMessage(peerDispatcher);

    assertThat(reply).isNotEqualTo(Boolean.TRUE);
  }

  /**
   * Called by the test framework before the plugin is started. We allocate the ports here so they
   * are available when {@link #setUpTestPlugin()} is called.
   */
  @Override
  public void setUpTestPlugin() throws Exception {
    // Pick two free loopback ports for the test run.
    try (ServerSocket sa = new ServerSocket(0);
        ServerSocket sb = new ServerSocket(0)) {
      portA = sa.getLocalPort();
      portB = sb.getLocalPort();
    }
  }

  /**
   * Write the plugin config and (re-)start the plugin after each individual test configures its own
   * role combination.
   */
  private void configurePlugin(boolean forwarder, boolean receiver) throws Exception {
    FileBasedConfig config =
        new FileBasedConfig(
            sitePaths.etc_dir.resolve(ValidationModule.PLUGIN_NAME + ".config").toFile(),
            FS.DETECTED);

    config.setString("main", null, "transport", "JGROUPS");
    config.setBoolean("main", null, "forwarder", forwarder);
    config.setBoolean("main", null, "receiver", receiver);

    // Point to our loopback stack and lock the cluster to the two test ports.
    String stackPath = copyStackToEtcDir();
    config.setString("jgroups", null, "protocolStack", stackPath);
    config.setString("jgroups", null, "clusterName", CLUSTER);

    // Tight retry/timeout so tests stay fast.
    config.setInt("jgroups", null, "timeout", 2000);
    config.setInt("jgroups", null, "maxTries", 1);
    config.setInt("jgroups", null, "retryInterval", 100);

    config.setBoolean("cache", null, "synchronize", true);

    config.save();
    super.setUpTestPlugin();
  }

  /**
   * Copy the loopback stack XML into the site's etc/ dir so that {@link Configuration} can resolve
   * it as a relative path, and set the system properties that govern the bind/discovery ports.
   *
   * @return the filename (not full path) of the copied stack file
   */
  private String copyStackToEtcDir() throws Exception {
    URL resource = getClass().getClassLoader().getResource(STACK_RESOURCE);
    String xml = new String(resource.openStream().readAllBytes(), StandardCharsets.UTF_8);

    // Substitute the per-run ports so both channels find each other.
    xml =
        xml.replace("${test.jgroups.bind_port:7900}", String.valueOf(portA))
            .replace(
                "${test.jgroups.initial_hosts:localhost[7900],localhost[7901]}",
                String.format("localhost[%d],localhost[%d]", portA, portB));

    Path dest = sitePaths.etc_dir.resolve("jgroups-loopback-test.xml");
    Files.writeString(dest, xml);

    // The stack file path in the config is resolved relative to etc_dir.
    return dest.getFileName().toString();
  }

  /**
   * Create and connect the test-peer channel on portB, with the receiver registered to capture
   * incoming messages.
   */
  private JChannel connectPeer(RecordingReceiver receiver) throws Exception {
    URL resource = getClass().getClassLoader().getResource(STACK_RESOURCE);
    String xml = new String(resource.openStream().readAllBytes(), StandardCharsets.UTF_8);
    xml =
        xml.replace("${test.jgroups.bind_port:7900}", String.valueOf(portB))
            .replace(
                "${test.jgroups.initial_hosts:localhost[7900],localhost[7901]}",
                String.format("localhost[%d],localhost[%d]", portA, portB));

    JChannel channel = new JChannel(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    channel.setReceiver(receiver);
    channel.setDiscardOwnMessages(true);
    channel.connect(CLUSTER);

    // Wait until the Gerrit node sees the new peer (view size >= 2).
    long deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(10);
    while (channel.getView().size() < 2 && System.currentTimeMillis() < deadline) {
      Thread.sleep(100);
    }
    return channel;
  }

  /** Trigger a Gerrit action that causes a cache eviction and therefore forwarding. */
  private void triggerCacheFlush() throws Exception {
    gApi.projects().create("test-project-" + System.nanoTime());
  }

  /**
   * Send a minimal {@code EvictCache} command JSON from the peer to the Gerrit node and return the
   * first response value (or {@code null} if the response list is empty).
   */
  private Object sendCacheEvictMessage(MessageDispatcher peerDispatcher) throws Exception {
    Gson gson = new CommandsModule().buildCommandsGson(new EventGsonProvider().get());
    String json =
        gson.toJson(new EvictCache("projects", gson.toJson("some-project"), Instant.now()));

    RequestOptions opts = new RequestOptions(ResponseMode.GET_FIRST, TimeUnit.SECONDS.toMillis(3));
    RspList<Object> rspList = peerDispatcher.castMessage(null, new ObjectMessage(null, json), opts);

    if (rspList == null || rspList.isEmpty()) {
      return null;
    }
    return rspList.getFirst();
  }

  /**
   * Simple {@link Receiver} that counts received messages and allows callers to block until at
   * least one arrives (or a timeout expires).
   */
  private static final class RecordingReceiver implements Receiver {

    private final CountDownLatch latch;
    private final CopyOnWriteArrayList<Message> messages = new CopyOnWriteArrayList<>();

    RecordingReceiver(int expectedMessages) {
      this.latch = new CountDownLatch(Math.max(expectedMessages, 1));
    }

    @Override
    public void receive(Message msg) {
      messages.add(msg);
      latch.countDown();
    }

    boolean awaitMessage(long timeout, TimeUnit unit) throws InterruptedException {
      return latch.await(timeout, unit);
    }

    int messageCount() {
      return messages.size();
    }
  }
}
