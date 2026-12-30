/*
 * Copyright 2026 Autessa, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.autessa.firewall;

import java.time.Duration;

/** Options for {@link Firewall#runAutessaTool}. */
public final class AutessaToolOptions {

  String subjectId;
  String firewallId;
  AskToVerify ask;
  boolean voice;
  Duration timeout;

  /** Your own id for the signed-in person, from your server's sign-in, never from the browser or the model. */
  public AutessaToolOptions subjectId(String subjectId) {
    this.subjectId = subjectId;
    return this;
  }

  /** Which external agent runs the tool. Default: the {@link Firewall}'s own. */
  public AutessaToolOptions firewallId(String firewallId) {
    this.firewallId = firewallId;
    return this;
  }

  /** Asks the person to verify. Without it the model is told to, and the call can be made again after they have. */
  public AutessaToolOptions ask(AskToVerify ask) {
    this.ask = ask;
    return this;
  }

  /** The person speaks their answers. */
  public AutessaToolOptions voice(boolean voice) {
    this.voice = voice;
    return this;
  }

  /** How long to wait for the tool. Default 2 minutes. */
  public AutessaToolOptions timeout(Duration timeout) {
    this.timeout = timeout;
    return this;
  }
}
