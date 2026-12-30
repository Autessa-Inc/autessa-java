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

package com.autessa.cdk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;

/**
 * An agent that runs in your own app, with its firewall config. Autessa makes its {@code firewallId} the first time it is deployed, and
 * it stays the same after that, also when you rename the agent here. Your app sends it with every check.
 *
 * <pre>{@code
 * ExternalAgent voiceBot = project.externalAgent("VoiceBot").name("Voice bot")
 *     .firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK")));
 * project.phoneNumber("MainLine").number("+12065550100")
 *     .routeToExternalAgent(PhoneNumber.externalAgent("wss://agent.example.com/ws", "AUDIO").firewallId(voiceBot));
 * }</pre>
 *
 * <p>In a tool or an app's files, write {@code {{ref:VoiceBot}}} where you need the {@code firewallId}. Taken out of the project, a
 * deploy with prune deletes it: checks with its {@code firewallId} are refused, and calls to phone numbers connected to it come through
 * unchecked.
 *
 * <p>Where a phone call goes ({@link PhoneNumber.ExternalAgent}) is something else: that has the agent's address.
 */
public final class ExternalAgent extends Construct {

  private String name;
  private ObjectNode firewall;

  ExternalAgent(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "externalAgent";
  }

  /** Its name in Autessa. Default the logical id. An Autessa agent of the company can't have the same one. */
  public ExternalAgent name(String name) {
    if (name == null || FirewallChecks.badName(name)) {
      throw new IllegalArgumentException("ExternalAgent " + logicalId() + ": name must be 1 to 120 characters.");
    }
    this.name = name;
    return this;
  }

  /**
   * Its whole firewall config, with the settings' own names, as for {@link Agent#firewall}. Left out, every setting has its default: it
   * only records.
   */
  public ExternalAgent firewall(Map<String, ?> config) {
    this.firewall = FirewallChecks.config("ExternalAgent " + logicalId(), config, true);
    return this;
  }

  /** What the deploy fills in with the agent's {@code firewallId}: {@code {{ref:<logicalId>}}}. */
  public String firewallId() {
    return idRef();
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", name != null ? name : logicalId());
    n.set("firewall", firewall != null ? firewall.deepCopy() : m.createObjectNode());
    return n;
  }
}
