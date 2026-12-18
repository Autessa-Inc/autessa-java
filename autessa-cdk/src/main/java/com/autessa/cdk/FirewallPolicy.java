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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * An AI Application Firewall policy, attached to agents with {@link Agent#firewallPolicy}.
 *
 * <pre>{@code
 * FirewallPolicy strict = project.firewallPolicy("strict")
 *     .set("mode", "ENFORCE")
 *     .set("profile", "balanced");
 * }</pre>
 */
public final class FirewallPolicy extends Construct {

  /** The settings Autessa accepts in a firewall policy. Anything else is refused at deploy, so the build refuses it first. */
  public static final List<String> FIREWALL_POLICY_SETTINGS = List.of(
      "agentSetting", "anomaly", "callerId", "challenge", "checkToolResults", "disclosure", "egressAllowlist", "failMode",
      "injectionThreshold", "judgeEnabled", "maxRowsReadPerRun", "mode", "profile", "rules", "safeReply",
      "scanEveryToolCall", "sensitiveDataOut", "session", "socialEngineering", "toolAllowlist", "toolDefinitions",
      "toolResults", "voiceAuthenticity", "watermark", "wordOfDay");

  private String name;
  private final Map<String, Object> policy = new LinkedHashMap<>();

  FirewallPolicy(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "firewallPolicy";
  }

  /** The policy name agents and API calls refer to. Defaults to the logical id. */
  public FirewallPolicy name(String name) {
    this.name = name;
    return this;
  }

  /** One policy setting; see {@link #FIREWALL_POLICY_SETTINGS} for the names. */
  public FirewallPolicy set(String key, Object value) {
    checkSettings(List.of(key));
    policy.put(key, value);
    return this;
  }

  /** All settings at once (merged into any already set). */
  public FirewallPolicy policy(Map<String, Object> settings) {
    checkSettings(settings.keySet());
    policy.putAll(settings);
    return this;
  }

  private void checkSettings(Iterable<String> keys) {
    List<String> unknown = new java.util.ArrayList<>();
    for (String k : keys) {
      if (!FIREWALL_POLICY_SETTINGS.contains(k)) {
        unknown.add(k);
      }
    }
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException("FirewallPolicy " + logicalId() + ": "
          + unknown.stream().map(k -> "\"" + k + "\"").collect(Collectors.joining(", "))
          + " isn't a firewall setting. Use: " + String.join(", ", FIREWALL_POLICY_SETTINGS)
          + ". To block prompt injection, set injectionThreshold and add a BLOCK rule on injection.score.");
    }
  }

  public String name() {
    return name != null ? name : logicalId();
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.set("setting", m.valueToTree(policy));
    return n;
  }
}
