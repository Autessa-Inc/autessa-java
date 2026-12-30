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

import com.autessa.generated.model.FirewallOrigin;
import com.autessa.generated.model.InspectRequest;
import java.util.function.BiConsumer;

/**
 * Options for {@link Firewall#runTool}: which person, phone call and server the call is about, how to ask the person, and
 * what happens when Autessa can't be reached.
 */
public final class RunToolOptions {

  final InspectRequest fields;
  AskToVerify ask;
  boolean failOpen;
  BiConsumer<InspectResult, String> onVerdict;
  VerifiedCheck checked;

  public RunToolOptions() {
    this(null);
  }

  /** @param fields any other fields to send with both checks. It is copied */
  public RunToolOptions(InspectRequest fields) {
    this.fields = fields == null ? new InspectRequest() : Trees.as(fields, InspectRequest.class);
  }

  /**
   * Your own id for the signed-in person. Take it from your server's sign-in, never from the browser or the model. The
   * same one for the whole conversation. Without it nobody can verify, and limits for each person can't count.
   */
  public RunToolOptions subjectId(String subjectId) {
    fields.setSubjectId(subjectId);
    return this;
  }

  /** Which external agent this is. Default: the {@link Firewall}'s own. */
  public RunToolOptions firewallId(String firewallId) {
    fields.setFirewallId(firewallId);
    return this;
  }

  /** On a phone call to an Autessa number: the one your agent got when the call started. */
  public RunToolOptions callId(String callId) {
    fields.setCallId(callId);
    return this;
  }

  /** The MCP server the tool is on, by the same name as in the tool list. Leave it out for your app's own tools. */
  public RunToolOptions toolServer(String toolServer) {
    fields.setToolServer(toolServer);
    return this;
  }

  /** What kind of tool it is, such as {@code SEND_EMAIL}. */
  public RunToolOptions toolType(String toolType) {
    fields.setToolType(toolType);
    return this;
  }

  /** The person speaks their answers. */
  public RunToolOptions voice(boolean voice) {
    fields.setVoice(voice);
    return this;
  }

  /** Where the person is, to spot unusual behavior. */
  public RunToolOptions origin(FirewallOrigin origin) {
    fields.setOrigin(origin);
    return this;
  }

  /** Asks the person to verify. Without it the model is told to, and the call can be made again after they have. */
  public RunToolOptions ask(AskToVerify ask) {
    this.ask = ask;
    return this;
  }

  /**
   * True: go on without a check when Autessa can't be reached or doesn't answer in time. It never applies to a call or a
   * result that was already held, to a refusal, nor once your thread is interrupted. Default false: the tool doesn't run.
   */
  public RunToolOptions failOpen(boolean failOpen) {
    this.failOpen = failOpen;
    return this;
  }

  /** Sees every verdict with its phase, for your logs. */
  public RunToolOptions onVerdict(BiConsumer<InspectResult, String> onVerdict) {
    this.onVerdict = onVerdict;
    return this;
  }

  /**
   * The call was already checked, for a framework where that has to be before the call joins the history: what {@link
   * Firewall#checkWithVerification} returned for this same call, with the same arguments and {@code canChangeArgs(true)}.
   * The call isn't checked again, and everything after that is as usual. When its decision doesn't proceed, the tool
   * doesn't run.
   */
  public RunToolOptions checked(VerifiedCheck checked) {
    this.checked = checked;
    return this;
  }
}
