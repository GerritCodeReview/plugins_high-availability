// Copyright (C) 2017 The Android Open Source Project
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

package com.ericsson.gerrit.plugins.highavailability.peers;

import java.util.Objects;

public class PeerInfo {

  private final String directUrl;
  private final boolean isReceiver;
  private final boolean isForwarder;

  public PeerInfo(String directUrl, boolean isReceiver, boolean isForwarder) {
    this.directUrl = directUrl;
    this.isReceiver = isReceiver;
    this.isForwarder = isForwarder;
  }

  public String getDirectUrl() {
    return directUrl;
  }

  public boolean isReceiver() {
    return isReceiver;
  }

  public boolean isForwarder() {
    return isForwarder;
  }

  @Override
  public int hashCode() {
    return Objects.hash(directUrl, Boolean.valueOf(isForwarder), Boolean.valueOf(isReceiver));
  }

  @Override
  public boolean equals(Object obj) {
    PeerInfo other = (PeerInfo) obj;
    return Objects.equals(directUrl, other.directUrl)
        && isForwarder == other.isForwarder
        && isReceiver == other.isReceiver;
  }
}
