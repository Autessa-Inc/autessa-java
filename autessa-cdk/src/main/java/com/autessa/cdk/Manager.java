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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A manager: one entry point that hands each request to the right one of its agents.
 *
 * <pre>{@code
 * project.manager("desk").instructions("Send billing questions to billing, the rest to support.")
 *     .agents(billing, support);
 * }</pre>
 */
public final class Manager extends Construct {

  private String name;
  private final List<Agent> agents = new ArrayList<>();
  private final Map<String, Object> settings = new LinkedHashMap<>();

  Manager(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "manager";
  }

  /** The display name. Defaults to the logical id. */
  public Manager name(String name) {
    this.name = name;
    return this;
  }

  /** How the manager picks an agent. */
  public Manager instructions(String instructions) {
    settings.put("instructions", instructions);
    return this;
  }

  /** The agents it hands requests to. */
  public Manager agents(Agent... agents) {
    this.agents.addAll(Arrays.asList(agents));
    return this;
  }

  /** Other manager settings, passed through as-is. */
  public Manager manager(Map<String, ?> settings) {
    this.settings.putAll(settings);
    return this;
  }

  /** One other manager setting, passed through as-is. */
  public Manager property(String key, Object value) {
    settings.put(key, value);
    return this;
  }

  @Override
  List<String> dependencies() {
    return agents.stream().map(Agent::logicalId).toList();
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (agents.isEmpty()) {
      throw new IllegalArgumentException("Manager " + logicalId() + " needs at least one agent.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    ObjectNode manager = m.createObjectNode();
    manager.put("name", name != null ? name : logicalId());
    manager.put("managerType", "SIMPLE");
    settings.forEach((k, v) -> manager.set(k, m.valueToTree(v)));
    if (!manager.has("agents")) {
      // The manager's own agents list is what attaches them (each agentId becomes the real id at deploy);
      // agentRefs only orders the deploy.
      ArrayNode attached = manager.putArray("agents");
      agents.forEach(a -> attached.addObject().put("agentId", a.logicalId()));
    }
    n.set("manager", manager);
    ArrayNode refs = n.putArray("agentRefs");
    agents.forEach(a -> refs.add(a.logicalId()));
    return n;
  }
}
