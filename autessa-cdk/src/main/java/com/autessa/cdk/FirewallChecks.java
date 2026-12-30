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
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a project says about the AI Application Firewall, checked offline: an agent's {@code firewall}, external agents, Company Firewall
 * Settings, what an agent may do with its tools, and a tool's own settings. The names, values and limits come from the deploy API's
 * schema ({@code firewall-settings.json}), so nothing here lists them. What depends on several settings or on the tenant, the deploy
 * preview checks.
 */
public final class FirewallChecks {

  static final String POLICIES_GONE = "Firewall policies are gone: each agent has its own firewall config. Set it on the agent, for "
      + "example firewall: { userInputs: { promptInjection: 'BLOCK' } }.";

  /** Every firewall setting there is, from the deploy API's schema. */
  private static final JsonNode SETTINGS = load();
  private static final JsonNode PERMISSION = settings("agentFirewall").at("/properties/tools/properties/defaults/properties/permission");
  private static final JsonNode ON_OFF = settings("agentFirewall").at("/properties/status");

  /** A setting's old name: the block it is in, the name it had, and the one it has now. */
  private record Renamed(String block, String old, String now) {}

  private static final List<Renamed> OLD_TOOL_SETTINGS = List.of(
      new Renamed("authGate", "enabled", "status"),
      new Renamed("authGate", "freshnessMinutes", "verifiedForMinutes"),
      new Renamed("authGate", "passphraseId", "passphrase"),
      new Renamed("disclosure", "path", "recordPath"),
      new Renamed("disclosure", "sensitive", "returnsSensitiveData"));
  private static final Map<String, String> OLD_METHODS =
      Map.of("TOTP", "AUTHENTICATOR_CODE", "PUSH_APPROVE", "APPROVE_ON_PHONE", "WORD_OF_DAY", "WORD_OF_THE_DAY");

  /** Text that somebody wrote, where WAIT_FOR_APPROVAL is only a word. */
  private static final Pattern WRITTEN = Pattern.compile(
      "\\.list\\[\\d+\\]$|\\.(rule|tool|mcpServer|recordPath|passphrase)$|^blockedResponseText$");
  private static final Pattern REF = Pattern.compile("\\{\\{\\s*ref:([A-Za-z][A-Za-z0-9_.-]*)\\s*}}");
  private static final Set<String> EXTERNAL_AGENT_FIELDS = Set.of("logicalId", "name", "firewall");
  private static final int MAX_NAME = 120;
  private static final Pattern SPACE_AROUND = Pattern.compile("^[\\s\\p{Z}\\uFEFF]+|[\\s\\p{Z}\\uFEFF]+$");

  private FirewallChecks() {}

  private static JsonNode load() {
    try (InputStream in = FirewallChecks.class.getResourceAsStream("/com/autessa/cdk/firewall-settings.json")) {
      if (in == null) {
        throw new IllegalStateException("firewall-settings.json is missing in this build.");
      }
      return new ObjectMapper().readTree(in).path("settings");
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** The schema of {@code agentFirewall}, {@code companyFirewallSettings}, {@code authGate}, {@code disclosure} or {@code toolCallChecks}. */
  static JsonNode settings(String name) {
    return SETTINGS.path(name);
  }

  // ---------------------------------------------------------------- One setting

  /** What is wrong with {@code value}, in the words the deploy API uses. Null puts a setting back to its default, so it is never wrong. */
  static List<String> settingProblems(JsonNode schema, JsonNode value, String path) {
    List<String> out = new ArrayList<>();
    check(schema, value, path, true, out);
    return out;
  }

  /** Settings somebody may look for in an agent's {@code verification}, and where they are. */
  private static final Set<String> COMPANY_VERIFICATION = Set.of("methods", "passphrase", "verifiedForMinutes", "maxAttempts", "lockoutMinutes", "lockoutEnds");
  private static final String WHERE_TO_SET_IT = "How people verify is set for the whole company, in Company Firewall Settings. "
      + "verification.skipMethods lists the ways that this agent doesn't use.";

  /** @param repeat whether a message may repeat a value that isn't one of the choices */
  private static void check(JsonNode schema, JsonNode value, String path, boolean repeat, List<String> out) {
    if (value == null || value.isMissingNode() || value.isNull() || isPlaceholder(value)) {
      return;
    }
    if (schema.has("properties")) {
      JsonNode known = schema.get("properties");
      if (!value.isObject()) {
        out.add((path.isEmpty() ? "The settings" : path) + " must be an object.");
        return;
      }
      for (Map.Entry<String, JsonNode> e : value.properties()) {
        String at = path.isEmpty() ? e.getKey() : path + "." + e.getKey();
        if (known.has(e.getKey())) {
          check(known.get(e.getKey()), e.getValue(), at, repeat, out);
        } else if (path.equals("verification") && COMPANY_VERIFICATION.contains(e.getKey())) {
          out.add("\"" + at + "\" isn't a setting. " + WHERE_TO_SET_IT);
        } else {
          List<String> names = new ArrayList<>();
          known.fieldNames().forEachRemaining(names::add);
          out.add("\"" + at + "\" isn't a setting. " + (path.isEmpty() ? "The settings are " : path + " has ") + String.join(", ", names) + ".");
        }
      }
    } else if (schema.has("enum")) {
      List<String> choices = new ArrayList<>();
      schema.get("enum").forEach(c -> choices.add(c.asText()));
      if (!value.isTextual() || !choices.contains(value.asText())) {
        out.add(path + " must be " + choices(choices) + (value.isTextual() && repeat ? ", not \"" + value.asText() + "\"." : "."));
      }
    } else if (schema.has("items")) {
      if (!value.isArray()) {
        out.add(path + " must be a list.");
        return;
      }
      int max = schema.path("maxItems").asInt(Integer.MAX_VALUE);
      if (value.size() > max) {
        out.add(path + " can have at most " + max + " entries.");
      }
      for (int i = 0; i < Math.min(value.size(), max); i++) {
        check(schema.get("items"), value.get(i), path + "[" + i + "]", repeat, out);
      }
    } else if (schema.has("minimum")) {
      double n = value.asDouble();
      if (!value.isNumber() || n != Math.rint(n) || Double.isInfinite(n)) {
        out.add(path + " must be a whole number.");
      } else if (n < schema.get("minimum").asDouble() || n > schema.get("maximum").asDouble()) {
        out.add(path + " must be " + schema.get("minimum").asText() + " to " + schema.get("maximum").asText() + ".");
      }
    } else if ("string".equals(schema.path("type").asText())) {
      if (!value.isTextual()) {
        out.add(path + " must be text.");
      } else if (trim(value.asText()).isEmpty()) {
        out.add(path + " can't be empty.");
      } else if (value.asText().length() > schema.get("maxLength").asInt()) {
        out.add(path + " can be at most " + schema.get("maxLength").asInt() + " characters.");
      }
    }
  }

  private static String choices(List<String> values) {
    int last = values.size() - 1;
    return last == 0 ? values.get(0) : String.join(", ", values.subList(0, last)) + " or " + values.get(last);
  }

  /** A {@code {{variable}}} is filled in at deploy, so only the deploy preview can check it. */
  private static boolean isPlaceholder(JsonNode v) {
    return v.isTextual() && v.asText().contains("{{");
  }

  /** Without the space around it, no-break spaces and the byte order mark included. */
  private static String trim(String s) {
    return SPACE_AROUND.matcher(s).replaceAll("");
  }

  // ---------------------------------------------------------------- One resource

  /** The old names in a tool's settings, each with the one that took its place. */
  private static List<String> oldToolSettings(JsonNode tool) {
    List<String> out = new ArrayList<>(oldNames(tool, "authGate"));
    JsonNode methods = tool.path("authGate").path("methods");
    if (methods.isArray()) {
      for (JsonNode m : methods) {
        if (m.isTextual() && OLD_METHODS.containsKey(m.asText())) {
          out.add("the method " + m.asText() + " is now " + OLD_METHODS.get(m.asText()));
        }
      }
    }
    out.addAll(oldNames(tool, "disclosure"));
    return out;
  }

  private static List<String> oldNames(JsonNode tool, String block) {
    return OLD_TOOL_SETTINGS.stream().filter(r -> r.block().equals(block) && tool.path(block).has(r.old()))
        .map(r -> block + "." + r.old() + " is now " + block + "." + r.now()).toList();
  }

  /**
   * Everything wrong with a tool's {@code authGate}, {@code disclosure} and {@code toolCallChecks}, each a whole message that starts
   * with {@code tool}.
   */
  static List<String> toolProblems(String tool, JsonNode settings) {
    List<String> old = oldToolSettings(settings);
    if (!old.isEmpty()) {
      return List.of(tool + " has settings with their old names: " + String.join(", ", old)
          + ". On and off are ON and OFF, and returnsSensitiveData is YES, NO or UNKNOWN.");
    }
    List<String> out = new ArrayList<>();
    for (String block : List.of("disclosure", "authGate", "toolCallChecks")) {
      settingProblems(settings(block), settings.get(block), block).forEach(p -> out.add(tool + ": " + p));
    }
    return out;
  }

  /** What is wrong with what an agent may do with a tool. */
  static List<String> permissionProblems(JsonNode permission, String path) {
    return settingProblems(PERMISSION, permission, path);
  }

  /** Where a config says WAIT_FOR_APPROVAL, except in text that somebody wrote. */
  private static void approvals(JsonNode value, String path, List<String> out) {
    if (value.isArray()) {
      for (int i = 0; i < value.size(); i++) {
        approvals(value.get(i), path + "[" + i + "]", out);
      }
    } else if (value.isObject()) {
      value.properties().forEach(e -> approvals(e.getValue(), path.isEmpty() ? e.getKey() : path + "." + e.getKey(), out));
    } else if (value.isTextual() && value.asText().equals("WAIT_FOR_APPROVAL") && !WRITTEN.matcher(path).find()) {
      out.add(path);
    }
  }

  /**
   * What is wrong with an agent's firewall config.
   *
   * @param external the agent runs in the customer's own app
   */
  static List<String> configProblems(JsonNode config, boolean external) {
    if (config == null || config.isTextual() || config.has("policy")) {
      return config == null ? List.of() : List.of(POLICIES_GONE);
    }
    List<String> out = settingProblems(settings("agentFirewall"), config, "");
    if (!out.isEmpty() || !config.isObject()) {
      return out;
    }
    if (external) {
      List<String> approvals = new ArrayList<>();
      approvals(config, "", approvals);
      for (String at : approvals) {
        out.add(at + " can't be WAIT_FOR_APPROVAL on an external agent, because approving needs a company admin who signs in to Autessa. "
            + "Use VERIFY_FIRST or " + (at.endsWith("permission") ? "BLOCKED" : "BLOCK") + ".");
      }
    }
    JsonNode list = config.path("tools").path("list");
    for (int i = 0; i < list.size(); i++) {
      JsonNode t = list.get(i);
      if (!t.isObject()) {
        continue;
      }
      String at = "tools.list[" + i + "]";
      if (!t.has("tool")) {
        out.add(at + ".tool is needed: the tool's name.");
      }
      if (external && t.has("mcpServerId")) {
        out.add(at + ".mcpServerId is for an Autessa agent. Use mcpServer, the server's name in the app.");
      }
      if (!external && t.has("mcpServer")) {
        out.add(at + ".mcpServer is for an external agent. Use mcpServerId, the ID of the server in Autessa.");
      } else if (!external && !t.has("mcpServerId")) {
        out.add(at + ".mcpServerId is needed: two servers can use the same tool name. A tool that was added to Autessa is set up in its "
            + "own config instead.");
      }
    }
    JsonNode limits = config.path("data").path("sensitiveRecordLimits");
    for (int i = 0; external && i < limits.size(); i++) {
      if (limits.get(i).has("toolId")) {
        out.add("data.sensitiveRecordLimits[" + i + "].toolId is for an Autessa agent. Use tool, the name the app calls the tool by.");
      }
    }
    return out;
  }

  /** The project's tools ({@code toolId}) or MCP servers ({@code mcpServerId}) that a config names, by logical id. */
  static Set<String> references(JsonNode config, String field) {
    Set<String> out = new LinkedHashSet<>();
    if (config != null) {
      for (String at : List.of("/tools/list", "/data/sensitiveRecordLimits")) {
        for (JsonNode entry : config.at(at)) {
          JsonNode id = entry.path(field);
          if (id.isTextual() && !isPlaceholder(id)) {
            out.add(id.asText());
          }
        }
      }
    }
    return out;
  }

  /** What is wrong with Company Firewall Settings. A message never repeats a value from them. */
  static List<String> companyFirewallProblems(JsonNode settings) {
    if (settings != null && settings.has("passphrases")) {
      return List.of("passphrases never go in a project. Add one in Company Firewall Settings or with an API key, and give its "
          + "name here, with passphrase.");
    }
    List<String> out = new ArrayList<>();
    check(settings("companyFirewallSettings"), settings, "", false, out);
    JsonNode methods = settings == null ? null : settings.get("methods");
    if (!out.isEmpty() || methods == null || !methods.isArray()) {
      return out;
    }
    Set<String> seen = new LinkedHashSet<>();
    Set<String> twice = new LinkedHashSet<>();
    for (JsonNode m : methods) {
      if (m.isTextual() && !isPlaceholder(m) && !seen.add(m.asText())) {
        twice.add(m.asText());
      }
    }
    twice.forEach(m -> out.add(m + " is in methods twice."));
    return out;
  }

  // ---------------------------------------------------------------- The whole manifest

  /** Every problem with what a manifest says about the firewall, in the words the deploy API uses. */
  public static List<String> problems(JsonNode manifest) {
    List<String> out = new ArrayList<>();
    JsonNode resources = manifest.path("resources");
    Map<String, String> kindOf = new LinkedHashMap<>();
    resources.properties().forEach(e -> e.getValue().forEach(r -> kindOf.put(r.path("logicalId").asText(), e.getKey())));

    if (!manifest.path("firewallPolicies").isEmpty()) {
      out.add(POLICIES_GONE);
    }
    Map<String, String> agentNames = new LinkedHashMap<>();
    for (JsonNode a : resources.path("agents")) {
      agentProblems(a, kindOf, agentNames, out);
    }
    for (JsonNode m : resources.path("managers")) {
      String where = "Multi-Agent \"" + m.path("logicalId").asText() + "\"";
      watermarkProblems(where, m.path("manager"), out);
      if (m.has("firewall")) {
        out.add(where + " can't have a firewall. A Multi-Agent uses the firewall configs of its agents.");
      }
    }
    for (JsonNode t : resources.path("tools")) {
      out.addAll(toolProblems("Tool \"" + t.path("logicalId").asText() + "\"", t.path("tool")));
    }
    externalAgentProblems(resources.path("externalAgents"), agentNames, out);
    JsonNode global = resources.path("companyFirewallSettings");
    if (global.size() > 1) {
      out.add("A project can have one companyFirewallSettings entry: a company has one set of them.");
    }
    for (JsonNode g : global) {
      say("Company Firewall Settings \"" + g.path("logicalId").asText() + "\": ", companyFirewallProblems(g.get("settings")), out);
    }
    for (JsonNode p : resources.path("phoneNumbers")) {
      phoneNumberProblems(p, kindOf, out);
    }
    return out;
  }

  private static void say(String where, List<String> problems, List<String> out) {
    problems.forEach(p -> out.add(where + p));
  }

  private static void watermarkProblems(String where, JsonNode agent, List<String> out) {
    say(where + ": ", settingProblems(ON_OFF, agent.path("voiceConfig").get("voiceWatermark"), "voiceConfig.voiceWatermark"), out);
  }

  private static void agentProblems(JsonNode entry, Map<String, String> kindOf, Map<String, String> names, List<String> out) {
    String id = entry.path("logicalId").asText();
    String where = "Agent \"" + id + "\"";
    JsonNode agent = entry.path("agent");
    if (entry.hasNonNull("firewallPolicy")) {
      out.add(where + ": " + POLICIES_GONE);
    }
    if (agent.path("name").isTextual()) {
      names.put(agent.get("name").asText().toLowerCase(Locale.ROOT), id);
    }
    JsonNode tools = agent.path("tools");
    if (tools.isArray()) {
      for (int i = 0; i < tools.size(); i++) {
        say(where + ": ", permissionProblems(tools.get(i).get("permission"), "tools[" + i + "].permission"), out);
      }
    }
    watermarkProblems(where, agent, out);
    if (!entry.hasNonNull("firewall")) {
      return;
    }
    List<String> problems = configProblems(entry.get("firewall"), false);
    say(where + ", firewall: ", problems, out);
    if (!problems.isEmpty()) {
      return;
    }
    for (String tool : references(entry.get("firewall"), "toolId")) {
      if (!"tools".equals(kindOf.get(tool))) {
        out.add(where + ", firewall: toolId \"" + tool + "\" isn't a tool in the project.");
      }
    }
    for (String server : references(entry.get("firewall"), "mcpServerId")) {
      if (!"mcpServers".equals(kindOf.get(server))) {
        out.add(where + ", firewall: mcpServerId \"" + server + "\" isn't an MCP server in the project.");
      }
    }
  }

  private static void externalAgentProblems(JsonNode list, Map<String, String> agentNames, List<String> out) {
    Map<String, String> seen = new LinkedHashMap<>();
    for (JsonNode a : list) {
      String id = a.path("logicalId").asText();
      String where = "External agent \"" + id + "\"";
      a.fieldNames().forEachRemaining(field -> {
        if (!EXTERNAL_AGENT_FIELDS.contains(field)) {
          out.add(where + " has no \"" + field + "\"."
              + (field.equals("firewallId") ? " Autessa makes the firewallId. Use {{ref:" + id + "}} where you need it." : ""));
        }
      });
      JsonNode given = a.get("name");
      String name = given == null ? id : given.isTextual() ? given.asText() : "";
      if (badName(name)) {
        out.add(where + ": name must be 1 to 120 characters.");
      } else {
        String key = trim(name).toLowerCase(Locale.ROOT);
        if (seen.containsKey(key)) {
          out.add("External agents \"" + seen.get(key) + "\" and \"" + id + "\" are both named \"" + name + "\". Give each its own name.");
        }
        if (agentNames.containsKey(key)) {
          out.add(where + " has the same name as the agent \"" + agentNames.get(key) + "\". Give it another name.");
        }
        seen.put(key, id);
      }
      say(where + ", firewall: ", configProblems(a.get("firewall"), true), out);
    }
  }

  static boolean badName(String name) {
    return trim(name).isEmpty() || name.length() > MAX_NAME;
  }

  private static void phoneNumberProblems(JsonNode number, Map<String, String> kindOf, List<String> out) {
    JsonNode external = number.path("routing").path("externalAgent");
    String where = "PhoneNumber \"" + number.path("logicalId").asText() + "\": routing.externalAgent";
    if (external.path("firewall").isBoolean() && external.get("firewall").asBoolean()) {
      out.add(where + ".firewall is gone. Set firewallId instead: the external agent whose firewall config checks the calls, such as "
          + "{{ref:VoiceBot}}.");
    }
    Matcher ref = REF.matcher(external.path("firewallId").isTextual() ? external.get("firewallId").asText() : "");
    if (ref.find() && !"externalAgents".equals(kindOf.get(ref.group(1)))) {
      out.add(where + ".firewallId names {{ref:" + ref.group(1) + "}}, which isn't an external agent in the project.");
    }
  }

  // ---------------------------------------------------------------- Settings from code

  /**
   * Settings written in code as the manifest has them. A {@link Tool} in {@code toolId} and an {@link McpServer} in {@code mcpServerId}
   * become their logical ids. The keys are sorted, because {@code Map.of} has another order in every run.
   *
   * @param where starts the message when something can't be written; the message never repeats a value
   */
  static ObjectNode tree(String where, Map<String, ?> settings, ObjectMapper m) {
    ObjectNode out = m.createObjectNode();
    new TreeMap<>(settings).forEach((k, v) -> out.set(k, node(where, k, k, v, m)));
    return out;
  }

  private static JsonNode node(String where, String path, String key, Object value, ObjectMapper m) {
    if (value == null) {
      return m.nullNode();
    }
    if (value instanceof JsonNode n) {
      return n;
    }
    if (value instanceof Map<?, ?> map) {
      Map<String, Object> sorted = new TreeMap<>();
      map.forEach((k, v) -> sorted.put(String.valueOf(k), v));
      ObjectNode out = m.createObjectNode();
      sorted.forEach((k, v) -> out.set(k, node(where, path + "." + k, k, v, m)));
      return out;
    }
    if (value instanceof Object[] array) {
      return node(where, path, key, Arrays.asList(array), m);
    }
    if (value instanceof Iterable<?> list) {
      var out = m.createArrayNode();
      for (Object v : list) {
        out.add(node(where, path + "[" + out.size() + "]", "", v, m));
      }
      return out;
    }
    if (value instanceof Construct c && (key.equals("toolId") || key.equals("mcpServerId"))) {
      return m.getNodeFactory().textNode(c.logicalId());
    }
    if (value instanceof CharSequence || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>) {
      return m.valueToTree(value instanceof CharSequence ? value.toString() : value);
    }
    throw new IllegalArgumentException(where + path + " can't be a " + value.getClass().getSimpleName()
        + ". Use text, a number, a List or a Map. For a variable, use its ref(). Only toolId and mcpServerId take a construct.");
  }

  /** Refuses settings the deploy API would. {@code where} starts the message. */
  static void refuse(String where, List<String> problems) {
    if (!problems.isEmpty()) {
      throw new IllegalArgumentException(where + String.join(" ", problems));
    }
  }

  /** An agent's firewall config as the manifest has it, checked. */
  static ObjectNode config(String agent, Map<String, ?> firewall, boolean external) {
    ObjectNode config = tree(agent + ", firewall: ", firewall, new ObjectMapper());
    refuse(agent + ", firewall: ", configProblems(config, external));
    return config;
  }
}
