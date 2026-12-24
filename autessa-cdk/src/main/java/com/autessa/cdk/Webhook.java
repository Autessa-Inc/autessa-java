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
import java.util.Objects;

/**
 * An incoming webhook: a call to its address runs a tool, an agent or a manager, or adds a row to a table.
 *
 * <pre>{@code
 * project.webhook("inbound").target(support);
 * }</pre>
 */
public final class Webhook extends Construct {

  private Construct target;
  private final Map<String, Object> config = new LinkedHashMap<>();

  Webhook(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "webhook";
  }

  public Webhook target(Tool tool) {
    return target((Construct) tool);
  }

  public Webhook target(Agent agent) {
    return target((Construct) agent);
  }

  public Webhook target(Manager manager) {
    return target((Construct) manager);
  }

  public Webhook target(Table table) {
    return target((Construct) table);
  }

  private Webhook target(Construct c) {
    this.target = Objects.requireNonNull(c, "target");
    return this;
  }

  /** Webhook settings, passed through as-is. */
  public Webhook config(Map<String, ?> settings) {
    config.putAll(settings);
    return this;
  }

  /** One webhook setting, passed through as-is. */
  public Webhook property(String key, Object value) {
    config.put(key, value);
    return this;
  }

  @Override
  List<String> dependencies() {
    return target == null ? List.of() : List.of(target.logicalId());
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (target == null) {
      throw new IllegalArgumentException("Webhook " + logicalId() + " needs a target: a tool, agent, manager or table.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.set("config", m.valueToTree(config));
    n.put("targetRef", target.logicalId());
    return n;
  }
}
