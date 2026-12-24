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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Runs a tool, an agent or a manager, or changes rows, when a table's rows change. It deploys with its table.
 *
 * <pre>{@code
 * project.trigger("onNewTicket").table(tickets).on("ROW_INSERTED").runTool(triage);
 * }</pre>
 */
public final class Trigger extends Construct {

  /** The platform's events for the row changes a trigger can name. */
  private static final Map<String, String> EVENTS =
      Map.of("ROW_INSERTED", "INSERT", "ROW_UPDATED", "UPDATE", "ROW_DELETED", "DELETE", "ROW_CHANGED", "ANY");

  private String name;
  private String description;
  private Table table;
  private String type;
  private Map<String, Object> condition;
  private String actionType;
  private Construct target;
  private Map<String, Object> actionConfig;
  private Boolean enabled;
  private Integer priority;

  Trigger(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "trigger";
  }

  /** The display name. Defaults to the logical id. */
  public Trigger name(String name) {
    this.name = name;
    return this;
  }

  public Trigger description(String description) {
    this.description = description;
    return this;
  }

  /** The table whose rows it watches. */
  public Trigger table(Table table) {
    this.table = Objects.requireNonNull(table, "table");
    return this;
  }

  /** When it fires: {@code ROW_INSERTED}, {@code ROW_UPDATED}, {@code ROW_DELETED} or {@code ROW_CHANGED}. */
  public Trigger on(String type) {
    this.type = Objects.requireNonNull(type, "type").strip().toUpperCase(Locale.ROOT);
    return this;
  }

  /** The platform's condition for firing, instead of the plain event {@link #on} sets. */
  public Trigger condition(Map<String, ?> condition) {
    this.condition = new LinkedHashMap<>(condition);
    return this;
  }

  public Trigger runTool(Tool tool) {
    return action("INVOKE_TOOL", tool, Map.of());
  }

  /** Runs the tool, with other settings of its run (its {@code toolExecutionRequest} among them). */
  public Trigger runTool(Tool tool, Map<String, ?> config) {
    return action("INVOKE_TOOL", tool, config);
  }

  public Trigger runAgent(Agent agent) {
    return action("INVOKE_AGENT", agent, Map.of());
  }

  /** Runs the agent, with other settings of its run (its {@code agentExecutionRequest} among them). */
  public Trigger runAgent(Agent agent, Map<String, ?> config) {
    return action("INVOKE_AGENT", agent, config);
  }

  public Trigger runManager(Manager manager) {
    return action("INVOKE_MANAGER", manager, Map.of());
  }

  /** Runs the manager, with other settings of its run (its {@code managerExecutionRequest} among them). */
  public Trigger runManager(Manager manager, Map<String, ?> config) {
    return action("INVOKE_MANAGER", manager, config);
  }

  /** Changes rows instead of running something, in the platform's {@code updateDbActionConfig} shape. */
  public Trigger updateDb(Map<String, ?> config) {
    return action("UPDATE_AUTESSADB", null, config);
  }

  private Trigger action(String type, Construct target, Map<String, ?> config) {
    if (actionType != null) {
      throw new IllegalArgumentException("Trigger " + logicalId() + " already has an action. Give it one.");
    }
    if (target == null && !"UPDATE_AUTESSADB".equals(type)) {
      throw new NullPointerException("target");
    }
    this.actionType = type;
    this.target = target;
    this.actionConfig = new LinkedHashMap<>(config);
    return this;
  }

  /** Off leaves it in place without firing. On by default. */
  public Trigger enabled(boolean enabled) {
    this.enabled = enabled;
    return this;
  }

  public Trigger priority(int priority) {
    this.priority = priority;
    return this;
  }

  /** The table it deploys with. */
  public Table table() {
    return table;
  }

  @Override
  List<String> dependencies() {
    List<String> out = new ArrayList<>();
    if (table != null) {
      out.add(table.logicalId());
    }
    if (target != null) {
      out.add(target.logicalId());
    }
    return out;
  }

  /** Never written on its own: its table's schema carries it ({@code dbTriggers}). See {@link #definition}. */
  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    return definition(m);
  }

  /** The trigger as its table's schema stores it. */
  ObjectNode definition(ObjectMapper m) {
    String where = "Trigger " + logicalId();
    if (table == null) {
      throw new IllegalArgumentException(where + " needs a table.");
    }
    if (type == null && condition == null) {
      throw new IllegalArgumentException(where + " needs on(...), for example on(\"ROW_INSERTED\").");
    }
    if (actionType == null) {
      throw new IllegalArgumentException(where + " needs an action: runTool, runAgent, runManager or updateDb.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("triggerId", triggerId(logicalId()));
    n.put("triggerName", name != null ? name : logicalId());
    putIfSet(n, "description", description, m);
    n.put("triggerType", actionType);
    if (condition != null) {
      n.set("condition", m.valueToTree(condition));
    } else {
      n.putObject("condition").put("event", EVENTS.getOrDefault(type, type));
    }
    n.put("enabled", enabled == null || enabled);
    putIfSet(n, "priority", priority, m);
    switch (actionType) {
      case "INVOKE_TOOL" -> n.set("invokeToolActionConfig", targetConfig(m, "toolExecutionRequest", "toolId"));
      case "INVOKE_AGENT" -> n.set("invokeAgentActionConfig", targetConfig(m, "agentExecutionRequest", "agentId"));
      case "INVOKE_MANAGER" -> n.set("invokeManagerActionConfig", targetConfig(m, "managerExecutionRequest", "managerId"));
      default -> n.set("updateDbActionConfig", m.valueToTree(actionConfig));
    }
    return n;
  }

  /** The target's logical id in its execution request, swapped for the real id at deploy. */
  private ObjectNode targetConfig(ObjectMapper m, String request, String idField) {
    ObjectNode config = m.valueToTree(actionConfig);
    ObjectNode req = config.get(request) instanceof ObjectNode o ? o : m.createObjectNode();
    req.put(idField, target.logicalId());
    config.set(request, req);
    return config;
  }

  /** The same id on every deploy, so an existing table gets the trigger once and later deploys update it in place. */
  static String triggerId(String logicalId) {
    try {
      String h = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
          .digest(("autessa.trigger:" + logicalId).getBytes(StandardCharsets.UTF_8)));
      return h.substring(0, 8) + "-" + h.substring(8, 12) + "-5" + h.substring(13, 16) + "-a" + h.substring(17, 20)
          + "-" + h.substring(20, 32);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
