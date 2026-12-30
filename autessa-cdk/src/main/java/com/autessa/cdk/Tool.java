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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A tool: AutessaScript, or a built-in tool type such as the saved payment method tools on {@link Project}.
 *
 * <pre>{@code
 * Tool triage = project.tool("triage")
 *     .description("Sorts a new ticket into a queue")
 *     .source("tools/triage.as")
 *     .inputSchema("{\"type\":\"object\",\"properties\":{\"ticketId\":{\"type\":\"integer\"}}}");
 * }</pre>
 */
public final class Tool extends Construct {

  private String name;
  private String description;
  private String source;
  private Object inputSchema;
  private Object outputSchema;
  private final Map<String, Object> properties = new LinkedHashMap<>();
  private AuthGate authGate;
  private ObjectNode disclosure;
  private ObjectNode toolCallChecks;
  private String toolType;
  private List<String> required = List.of();
  private List<String> optional = List.of();
  private final List<String> inputs = new ArrayList<>();
  private final Map<String, Object> fixed = new LinkedHashMap<>();
  private final List<ExternalConnector> connectors = new ArrayList<>();
  private final List<SecretRef> secrets = new ArrayList<>();

  private static final Set<String> INTEGER_SETTINGS = Set.of("amountCents", "expiresInHours");

  Tool(String logicalId) {
    super(logicalId);
  }

  /** A built-in tool type. Required settings become arguments, unless {@link #fixed}. */
  Tool(String logicalId, String toolType, List<String> required, List<String> optional) {
    super(logicalId);
    this.toolType = toolType;
    this.required = required;
    this.optional = optional;
  }

  @Override
  public String kind() {
    return "tool";
  }

  public Tool name(String name) {
    this.name = name;
    return this;
  }

  /** What the tool does. Agents read this to decide when to call it. */
  public Tool description(String description) {
    this.description = description;
    return this;
  }

  /** The {@code .as} file, relative to the project folder. */
  public Tool source(String path) {
    this.source = path;
    return this;
  }

  /** The input JSON Schema, as a map or a JSON string. */
  public Tool inputSchema(Object schema) {
    this.inputSchema = schema;
    return this;
  }

  public Tool outputSchema(Object schema) {
    this.outputSchema = schema;
    return this;
  }

  /** Verify before use: an agent runs this tool only after the person proves who they are. */
  public Tool authGate(AuthGate gate) {
    refuse("authGate", gate.toManifest(new ObjectMapper()));
    gate.check(logicalId());
    this.authGate = gate;
    return this;
  }

  /**
   * "Sensitive records": whether the tool returns sensitive data, and how its records are counted, for example {@code
   * Map.of("returnsSensitiveData", "YES")}.
   *
   * <p>Like {@link #authGate} and {@link #toolCallChecks}, it counts as soon as it is deployed, for every agent that uses the tool. Left
   * out, what is set in the tenant stays; taken out of a project that had it, it goes back to its default.
   */
  public Tool disclosure(Map<String, ?> settings) {
    this.disclosure = protection("disclosure", settings);
    return this;
  }

  /**
   * What is looked for each time the tool is called, for every agent that uses it and whose firewall is on, for example {@code
   * Map.of("promptInjectionInResults", "BLOCK")}.
   */
  public Tool toolCallChecks(Map<String, ?> settings) {
    this.toolCallChecks = protection("toolCallChecks", settings);
    return this;
  }

  private ObjectNode protection(String block, Map<String, ?> settings) {
    ObjectNode out = FirewallChecks.tree("Tool " + logicalId() + ": " + block + ".", settings, new ObjectMapper());
    refuse(block, out);
    return out;
  }

  private void refuse(String block, ObjectNode settings) {
    ObjectNode tool = settings.objectNode();
    tool.set(block, settings);
    FirewallChecks.refuse("", FirewallChecks.toolProblems("Tool " + logicalId(), tool));
  }

  /** Built-in tool types: takes this optional setting as an argument too. */
  public Tool input(String setting) {
    known(setting);
    inputs.add(setting);
    return this;
  }

  /** Built-in tool types: gives this setting one value, which callers can't change. */
  public Tool fixed(String setting, Object value) {
    known(setting);
    fixed.put(setting, value);
    return this;
  }

  private void known(String setting) {
    if (toolType == null) {
      throw new IllegalStateException("Tool " + logicalId() + " is not a built-in tool type");
    }
    if (!required.contains(setting) && !optional.contains(setting)) {
      throw new IllegalArgumentException(
          "Tool " + logicalId() + ": '" + setting + "' is not a " + toolType + " setting");
    }
  }

  /** The company's connections the tool uses. The deploy links each to the tenant's matching connection. */
  public Tool connectors(ExternalConnector... connectors) {
    this.connectors.addAll(java.util.Arrays.asList(connectors));
    return this;
  }

  /** Secrets the tool's script reads. The deploy checks they exist first. */
  public Tool secrets(SecretRef... secrets) {
    this.secrets.addAll(java.util.Arrays.asList(secrets));
    return this;
  }

  /** Any other tool setting, passed through as-is. */
  public Tool property(String key, Object value) {
    properties.put(key, value);
    return this;
  }

  @Override
  List<String> dependencies() {
    List<String> out = new ArrayList<>();
    secrets.forEach(s -> out.add(s.logicalId()));
    if (authGate != null && authGate.verifier() != null) {
      out.add(authGate.verifier().logicalId());
    }
    return out;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    String display = name != null ? name : logicalId();
    ObjectNode tool = m.createObjectNode();
    tool.put("name", display);
    putIfSet(tool, "description", description, m);
    properties.forEach((k, v) -> tool.set(k, m.valueToTree(v)));
    // The schemas belong to the tool definition, as in the other SDKs; a passthrough property wins.
    if (!tool.has("inputSchema")) {
      putIfSet(tool, "inputSchema", schema(inputSchema, m), m);
    }
    if (!tool.has("outputSchema")) {
      putIfSet(tool, "outputSchema", schema(outputSchema, m), m);
    }
    if (toolType != null) {
      builtIn(tool, m);
    } else if (!tool.has("arguments") && tool.get("inputSchema") instanceof ObjectNode in) {
      // Autessa stores a tool's inputs as arguments; inputSchema alone deploys a tool an agent can't call.
      tool.set("arguments", arguments(in, m));
    }
    if (authGate != null) {
      tool.set("authGate", authGate.toManifest(m));
    }
    if (disclosure != null) {
      tool.set("disclosure", disclosure.deepCopy());
    }
    if (toolCallChecks != null) {
      tool.set("toolCallChecks", toolCallChecks.deepCopy());
    }
    n.set("tool", tool);
    if (source != null) {
      n.putObject("source").put("path", source);
    }
    if (!connectors.isEmpty()) {
      var refs = n.putArray("connectorRefs");
      connectors.forEach(c -> refs.add(c.logicalId()));
    }
    return n;
  }

  private void builtIn(ObjectNode tool, ObjectMapper m) {
    if ("AUTESSA_PAYMENTS_SAVE_METHOD_LINK".equals(toolType)
        && !inputs.contains("customerId") && !inputs.contains("customerEmail")
        && !fixed.containsKey("customerId") && !fixed.containsKey("customerEmail")) {
      throw new IllegalArgumentException(
          "Tool " + logicalId() + ": name the customer: add customerId or customerEmail with input(...) or fixed(...)");
    }
    ObjectNode toolConfig = tool.putObject("toolConfig").put("toolType", toolType);
    ObjectNode config = toolConfig.putObject("config");
    fixed.forEach((k, v) -> config.set(k, m.valueToTree(v)));
    ObjectNode arguments = tool.putObject("arguments");
    List<String> all = new ArrayList<>(required);
    all.addAll(optional);
    for (String k : all) {
      if (fixed.containsKey(k) || (!required.contains(k) && !inputs.contains(k))) {
        continue;
      }
      config.put(k, "@@{" + k + "}");
      ObjectNode a = arguments.putObject(k).put("description", k).put("isRequired", required.contains(k));
      a.putObject("argumentSchema").put("type", INTEGER_SETTINGS.contains(k) ? "integer" : "string");
    }
  }

  /**
   * The platform's {@code arguments} for an input JSON Schema: each property's description (or its name), whether
   * it is required, and the rest of the property's schema ({@code {"type":"string"}} when there is none).
   */
  static ObjectNode arguments(JsonNode inputSchema, ObjectMapper m) {
    ObjectNode out = m.createObjectNode();
    Set<String> required = new java.util.HashSet<>();
    JsonNode req = inputSchema.path("required");
    if (req.isArray()) {
      req.forEach(r -> required.add(r.asText()));
    }
    JsonNode props = inputSchema.path("properties");
    if (!props.isObject()) {
      return out;
    }
    props.fields().forEachRemaining(e -> {
      String argName = e.getKey();
      ObjectNode rest = e.getValue().isObject() ? ((ObjectNode) e.getValue()).deepCopy() : m.createObjectNode();
      JsonNode d = rest.remove("description");
      String desc = d != null && d.isTextual() && !d.asText().isEmpty() ? d.asText() : argName;
      ObjectNode a = out.putObject(argName).put("description", desc).put("isRequired", required.contains(argName));
      if (rest.isEmpty()) {
        a.putObject("argumentSchema").put("type", "string");
      } else {
        a.set("argumentSchema", rest);
      }
    });
    return out;
  }

  static JsonNode schema(Object s, ObjectMapper m) {
    if (s == null) {
      return null;
    }
    if (s instanceof String str) {
      try {
        return m.readTree(str);
      } catch (Exception e) {
        throw new IllegalArgumentException("The schema is not valid JSON: " + e.getMessage(), e);
      }
    }
    return m.valueToTree(s);
  }
}
