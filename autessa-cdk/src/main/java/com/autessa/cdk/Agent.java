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
import java.util.regex.Pattern;

/**
 * An Autessa agent.
 *
 * <p>The short path: {@code instructions}, {@code model}, {@code tools}, {@code firewall} and {@code memory}.
 *
 * <pre>{@code
 * Agent support = project.agent("Support")
 *     .instructions("You help customers with billing questions. Be brief.")
 *     .model("small")
 *     .tools(lookup)
 *     .firewall(Map.of("mode", "ENFORCE"));
 * }</pre>
 *
 * <p>Any other agent setting goes through {@link #agent(Map)} or {@link #property(String, Object)}, and a key
 * set there wins over the shorthand.
 */
public final class Agent extends Construct {

  /** The platform's names for the two built-in model sizes. */
  public static final Map<String, String> MODEL_SIZES =
      Map.of("small", "SMALL_INSTRUCTION_FOLLOWING", "large", "BIG_INSTRUCTION_FOLLOWING");

  private static final Pattern PLATFORM_MODEL = Pattern.compile("^[A-Z][A-Z0-9_]+$");

  /** Keys that name the same setting: one set in the passthrough replaces the shorthand's. */
  private static final List<List<String>> ALIASES =
      List.of(List.of("agentInstructions", "instructions"), List.of("model", "customModel"));

  private static final Pattern MODEL = Pattern.compile("^(\\{\\{\\s*[A-Za-z_][A-Za-z0-9_.-]*\\s*}}|[A-Za-z0-9][A-Za-z0-9._:/-]{0,199})$");

  private String name;
  private final Map<String, Object> shorthand = new LinkedHashMap<>();
  private final Map<String, Object> passthrough = new LinkedHashMap<>();
  private final List<Tool> tools = new ArrayList<>();
  private Table knowledge;
  private McpServer mcpServer;
  private FirewallPolicy firewallPolicy;

  Agent(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "agent";
  }

  public Agent name(String name) {
    this.name = name;
    return this;
  }

  /** The system instructions, written as the platform's {@code agentInstructions}. */
  public Agent instructions(String instructions) {
    if (instructions == null || instructions.isBlank()) {
      throw new IllegalArgumentException("Agent " + logicalId() + ": instructions can't be empty.");
    }
    shorthand.put("agentInstructions", instructions);
    return this;
  }

  /**
   * The model: {@code small}, {@code large}, a platform model name, a model catalog slug, or a {@link
   * Variable#ref()} to vary it per stage. Sizes are written as the platform's model names, a slug as {@code
   * customModel}.
   */
  public Agent model(String model) {
    if (model == null || !MODEL.matcher(model.strip()).matches()) {
      throw new IllegalArgumentException(
          "Agent " + logicalId() + ": model must be small, large, a model catalog slug or a {{variable}}. Got: " + model);
    }
    String m = model.strip();
    shorthand.remove("model");
    shorthand.remove("customModel");
    if (MODEL_SIZES.containsKey(m)) {
      shorthand.put("model", MODEL_SIZES.get(m));
    } else if (PLATFORM_MODEL.matcher(m).matches() || m.contains("{{")) {
      // A {{variable}} stays in model: the platform resolves it per stage, then maps the size.
      shorthand.put("model", m);
    } else {
      shorthand.put("customModel", Map.of("modelId", m));
    }
    return this;
  }

  /** The first thing the agent says (voice and chat). */
  public Agent greeting(String greeting) {
    shorthand.put("greeting", greeting);
    return this;
  }

  public Agent voice(String voice) {
    shorthand.put("voice", voice);
    return this;
  }

  /** What the agent remembers between conversations, for example {@code Map.of("enabled", true)}. */
  public Agent memory(Object memory) {
    shorthand.put("memory", memory);
    return this;
  }

  /** The most model turns in one reply (tool calls included). */
  public Agent maxIterations(int maxIterations) {
    if (maxIterations < 1) {
      throw new IllegalArgumentException("Agent " + logicalId() + ": maxIterations must be at least 1.");
    }
    shorthand.put("maxIterations", maxIterations);
    return this;
  }

  public Agent tools(Tool... tools) {
    this.tools.addAll(Arrays.asList(tools));
    return this;
  }

  /** A table the agent searches for answers. */
  public Agent knowledge(Table table) {
    this.knowledge = table;
    return this;
  }

  /** An MCP server the agent can use. */
  public Agent mcpServer(McpServer server) {
    this.mcpServer = server;
    return this;
  }

  /** The firewall policy that guards this agent. */
  public Agent firewall(FirewallPolicy policy) {
    this.firewallPolicy = policy;
    return this;
  }

  /**
   * A firewall policy of this agent's own, from its settings (for example {@code Map.of("mode", "ENFORCE")}). It
   * deploys as {@code <logicalId>-firewall}.
   */
  public Agent firewall(Map<String, Object> props) {
    this.firewallPolicy = new FirewallPolicy(logicalId() + "-firewall").policy(props);
    return this;
  }

  /** The same as {@link #firewall(FirewallPolicy)}. */
  public Agent firewallPolicy(FirewallPolicy policy) {
    return firewall(policy);
  }

  /** Other agent settings, passed through as-is. A key set here wins over the shorthand. */
  public Agent agent(Map<String, ?> settings) {
    passthrough.putAll(settings);
    return this;
  }

  /** One other agent setting, passed through as-is. It wins over the shorthand. */
  public Agent property(String key, Object value) {
    passthrough.put(key, value);
    return this;
  }

  /**
   * The agent's settings as deployed, in the platform's field names: the shorthand, then the passthrough on top.
   * A passthrough key wins, aliases included ({@code instructions} replaces the shorthand's {@code
   * agentInstructions}).
   */
  public Map<String, Object> settings() {
    Map<String, Object> out = new LinkedHashMap<>(shorthand);
    if (!out.isEmpty() && knowledge == null && mcpServer == null) {
      // The platform picks MCP or SEARCH itself for an agent bound to a server or a table.
      out.put("agentType", "SIMPLE");
    }
    for (List<String> keys : ALIASES) {
      if (keys.stream().anyMatch(passthrough::containsKey)) {
        keys.forEach(out::remove);
      }
    }
    out.putAll(passthrough);
    return out;
  }

  /** The tools the agent can call. */
  public List<Tool> toolList() {
    return List.copyOf(tools);
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    String display = name != null ? name : logicalId();
    ObjectNode agent = m.createObjectNode();
    agent.put("name", display);
    settings().forEach((k, v) -> agent.set(k, m.valueToTree(v)));
    if (!tools.isEmpty()) {
      // The agent's own tools list is what attaches them (each toolId becomes the real id at deploy);
      // toolRefs only orders the deploy.
      ArrayNode attached = agent.putArray("tools");
      tools.forEach(t -> attached.addObject().put("toolId", t.logicalId()));
    }
    n.set("agent", agent);
    if (!tools.isEmpty()) {
      ArrayNode refs = n.putArray("toolRefs");
      tools.forEach(t -> refs.add(t.logicalId()));
    }
    if (mcpServer != null) {
      n.put("mcpServerRef", mcpServer.logicalId());
    }
    if (knowledge != null) {
      n.put("autessaDbTableRef", knowledge.logicalId());
    }
    return n;
  }

  @Override
  List<String> dependencies() {
    List<String> out = new ArrayList<>();
    tools.forEach(t -> out.add(t.logicalId()));
    for (Construct c : new Construct[] {mcpServer, knowledge, firewallPolicy}) {
      if (c != null) {
        out.add(c.logicalId());
      }
    }
    return out;
  }

  /** The firewall policy this agent uses, or {@code null}. The build writes it to {@code firewallPolicies}. */
  FirewallPolicy policy() {
    return firewallPolicy;
  }
}
