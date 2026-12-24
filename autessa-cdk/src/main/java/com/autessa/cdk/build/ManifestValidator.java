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

package com.autessa.cdk.build;

import com.fasterxml.jackson.databind.JsonNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks a manifest against the Manifest v2 JSON Schema ({@code manifest-v2.schema.json}, a
 * standalone draft 2020-12 schema bundled with this library and extracted from the Autessa OpenAPI
 * spec at build time) and checks that every reference points at a resource in the project.
 */
public final class ManifestValidator {

  private static final String SCHEMA =
      "classpath:com/autessa/cdk/manifest-v2.schema.json";

  private static volatile JsonSchema schema;

  private ManifestValidator() {}

  /** Every problem found, or an empty list when the manifest is valid. */
  public static List<String> problems(JsonNode manifest) {
    List<String> out = new ArrayList<>(schemaProblems(manifest));
    out.addAll(referenceProblems(manifest));
    return out;
  }

  /** Throws {@link ManifestValidationException} when there is any problem. */
  public static void validate(JsonNode manifest) {
    List<String> p = problems(manifest);
    if (!p.isEmpty()) {
      throw new ManifestValidationException(p);
    }
  }

  static List<String> schemaProblems(JsonNode manifest) {
    List<String> out = new ArrayList<>();
    for (ValidationMessage m : schema().validate(manifest)) {
      out.add("schema: " + m.getMessage());
    }
    return out;
  }

  private static JsonSchema schema() {
    JsonSchema s = schema;
    if (s == null) {
      synchronized (ManifestValidator.class) {
        if (schema == null) {
          schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012).getSchema(SchemaLocation.of(SCHEMA));
        }
        s = schema;
      }
    }
    return s;
  }

  static List<String> referenceProblems(JsonNode m) {
    List<String> out = new ArrayList<>();
    Set<String> tools = ids(m.at("/resources/tools"));
    Set<String> agents = ids(m.at("/resources/agents"));
    Set<String> tables = ids(m.at("/resources/tables"));
    Set<String> mcp = ids(m.at("/resources/mcpServers"));
    Set<String> roles = ids(m.at("/permissions/roles"));
    Set<String> secrets = ids(m.at("/resources/secretRefs"));
    Set<String> seen = new HashSet<>();
    // logicalIds are unique across resources, apps and roles.
    for (String list : new String[] {"/resources/tables", "/resources/tools", "/resources/agents",
        "/resources/managers", "/resources/scheduledEvents", "/resources/webhooks", "/resources/mcpServers",
        "/resources/externalConnectors", "/resources/types", "/resources/secretRefs", "/resources/phoneNumbers",
        "/resources/appKeys", "/resources/workQueues", "/resources/content", "/resources/upgradeSteps",
        "/resources/liveCounts", "/resources/changeLogs", "/resources/bucketFeeds", "/resources/checks",
        "/resources/uploadTables", "/resources/notifyTargets", "/resources/metrics", "/resources/alarms",
        "/apps", "/permissions/roles"}) {
      for (JsonNode n : iter(m.at(list))) {
        String id = n.path("logicalId").asText(null);
        if (id != null && !seen.add(id)) {
          out.add("logical id '" + id + "' is used more than once");
        }
      }
    }
    Set<String> all = new HashSet<>(seen);
    for (JsonNode a : iter(m.at("/resources/agents"))) {
      String id = a.path("logicalId").asText();
      for (JsonNode t : iter(a.get("toolRefs"))) {
        need(out, tools, t.asText(), "agent " + id, "tool");
      }
      ref(out, mcp, a.get("mcpServerRef"), "agent " + id, "MCP server");
      ref(out, tables, a.get("autessaDbTableRef"), "agent " + id, "table");
    }
    Set<String> connectors = ids(m.at("/resources/externalConnectors"));
    for (JsonNode t : iter(m.at("/resources/tools"))) {
      iter(t.get("connectorRefs")).forEach(c -> need(out, connectors, c.asText(), "tool " + t.path("logicalId").asText(),
          "external connector"));
    }
    Set<String> managers = ids(m.at("/resources/managers"));
    for (JsonNode g : iter(m.at("/resources/managers"))) {
      iter(g.get("agentRefs")).forEach(a -> need(out, agents, a.asText(), "manager " + g.path("logicalId").asText(), "agent"));
    }
    for (JsonNode s : iter(m.at("/resources/mcpServers"))) {
      ref(out, secrets, s.get("authSecretRef"), "MCP server " + s.path("logicalId").asText(), "secret");
    }
    Set<String> runnable = new HashSet<>(tools);
    runnable.addAll(agents);
    runnable.addAll(managers);
    for (JsonNode s : iter(m.at("/resources/scheduledEvents"))) {
      need(out, runnable, s.path("targetRef").asText(), "schedule " + s.path("logicalId").asText(), "tool, agent or manager");
    }
    Set<String> webhookTargets = new HashSet<>(runnable);
    webhookTargets.addAll(tables);
    for (JsonNode w : iter(m.at("/resources/webhooks"))) {
      need(out, webhookTargets, w.path("targetRef").asText(), "webhook " + w.path("logicalId").asText(),
          "tool, agent, manager or table");
    }
    for (JsonNode p : iter(m.at("/resources/phoneNumbers"))) {
      String id = "phone number " + p.path("logicalId").asText();
      if (!p.hasNonNull("number") && !p.has("requirement")) {
        out.add(id + " needs a number (E.164) or a requirement (country, area code, capabilities)");
      }
      ref(out, agents, p.at("/routing/agentRef"), id, "agent");
      ref(out, secrets, p.at("/routing/externalAgent/authSecretRef"), id, "secret");
      if (p.at("/routing/agentRef").isTextual() && p.at("/routing/externalAgent").isObject()) {
        out.add(id + " routes to an agent and an external agent; choose one");
      }
    }
    for (JsonNode c : iter(m.at("/resources/content"))) {
      need(out, tables, c.path("table").asText(), "content " + c.path("logicalId").asText(), "table");
    }
    for (String kind : new String[] {"changeLogs", "uploadTables"}) {
      Set<String> used = new HashSet<>();
      for (JsonNode e : iter(m.at("/resources/" + kind))) {
        if (!used.add(e.path("table").asText())) {
          out.add("table '" + e.path("table").asText() + "' is in " + kind + " twice");
        }
      }
    }
    Set<String> roleOnly = new HashSet<>();
    iter(m.at("/permissions/roleOnlyTables")).forEach(t -> roleOnly.add(t.asText()));
    roleOnly.forEach(t -> need(out, tables, t, "roleOnlyTables", "table"));
    for (JsonNode r : iter(m.at("/permissions/roles"))) {
      String table = r.at("/members/table").asText(null);
      if (table == null) {
        continue;
      }
      need(out, tables, table, "role " + r.path("logicalId").asText(), "table");
      if (!roleOnly.contains(table)) {
        out.add("role " + r.path("logicalId").asText() + " takes its members from '" + table + "', so make that table "
            + "roleOnly. Otherwise anyone who can write to it could give themselves the role");
      }
    }
    Set<String> queues = ids(m.at("/resources/workQueues"));
    for (String kind : new String[] {"liveCounts", "changeLogs", "bucketFeeds", "checks", "uploadTables"}) {
      for (JsonNode e : iter(m.at("/resources/" + kind))) {
        String id = kind + " entry " + e.path("logicalId").asText();
        ref(out, tables, e.get("table"), id, "table");
        ref(out, queues, e.get("queue"), id, "work queue");
        ref(out, tools, e.get("tool"), id, "tool");
        iter(e.get("fileTools")).forEach(t -> need(out, tools, t.asText(), id, "tool"));
        iter(e.get("connectionTools")).forEach(t -> need(out, tools, t.asText(), id, "tool"));
      }
    }
    for (JsonNode t : iter(m.at("/resources/notifyTargets"))) {
      String id = "notify target " + t.path("logicalId").asText();
      iter(t.get("senderTools")).forEach(x -> need(out, tools, x.asText(), id, "tool"));
      iter(t.get("adminTools")).forEach(x -> need(out, tools, x.asText(), id, "tool"));
    }
    metricProblems(m, out);
    uploadKeyProblems(m, out);
    for (JsonNode f : iter(m.get("firewallPolicies"))) {
      need(out, agents, f.path("agent").asText(), "firewall policy " + f.path("logicalId").asText(), "agent");
    }
    for (JsonNode g : iter(m.at("/permissions/grants"))) {
      String id = "grant on " + g.path("resource").asText();
      need(out, all, g.path("resource").asText(), id, "resource");
    }
    for (JsonNode r : iter(m.at("/permissions/rowLevelSecurity"))) {
      String id = "row-level security on " + r.path("table").asText();
      need(out, tables, r.path("table").asText(), id, "table");
      need(out, roles, r.path("role").asText(), id, "role");
    }
    for (JsonNode s : iter(m.at("/permissions/apiKeyScopes"))) {
      String id = "API key scope " + s.path("keyName").asText();
      iter(s.get("resources")).forEach(r -> need(out, all, r.asText(), id, "resource"));
    }
    return out;
  }

  /** Counts, unique names, and that each alarm watches a declared metric by dimensions it has. */
  private static void metricProblems(JsonNode m, List<String> out) {
    List<JsonNode> metrics = iter(m.at("/resources/metrics"));
    List<JsonNode> alarms = iter(m.at("/resources/alarms"));
    if (metrics.size() > 50) {
      out.add("the project declares " + metrics.size() + " metrics; at most 50");
    }
    if (alarms.size() > 50) {
      out.add("the project declares " + alarms.size() + " alarms; at most 50");
    }
    java.util.Map<String, JsonNode> byName = new java.util.HashMap<>();
    for (JsonNode metric : metrics) {
      String name = metricName(metric);
      if (byName.put(name.toLowerCase(java.util.Locale.ROOT), metric) != null) {
        out.add("two metrics are named \"" + name + "\"");
      }
    }
    for (JsonNode a : alarms) {
      String id = "alarm " + a.path("logicalId").asText();
      String watched = a.path("metric").asText();
      JsonNode metric = metrics.stream().filter(x -> metricName(x).equals(watched)).findFirst()
          .or(() -> metrics.stream().filter(x -> x.path("logicalId").asText().equals(watched)).findFirst())
          .orElse(null);
      if (metric == null) {
        out.add(id + " watches \"" + watched + "\", which isn't one of the project's metrics");
        continue;
      }
      Set<String> dims = new HashSet<>();
      iter(metric.get("dimensions")).forEach(d -> dims.add(d.asText()));
      a.path("dimensions").fieldNames().forEachRemaining(d -> {
        if (!dims.contains(d)) {
          out.add(id + ": the metric \"" + metricName(metric) + "\" has no dimension \"" + d + "\"");
        }
      });
    }
  }

  private static String metricName(JsonNode metric) {
    String name = metric.path("name").asText("");
    return name.isBlank() ? metric.path("logicalId").asText() : name;
  }

  /**
   * Upload keys act with no person behind them, so the role they act under must be the narrowest shape: a project role
   * nobody holds, with one policy, on this table, {@code <table>_WRITE} only. The same rules a deploy applies.
   */
  private static void uploadKeyProblems(JsonNode m, List<String> out) {
    for (JsonNode u : iter(m.at("/resources/uploadTables"))) {
      JsonNode keys = u.get("uploadKeys");
      if (keys == null || !keys.isObject()) {
        continue;
      }
      String table = u.path("table").asText();
      String where = "upload table " + u.path("logicalId").asText() + ": uploadKeys ";
      if (!u.path("uploadKeysOnly").asBoolean(false)) {
        out.add(where + "needs uploadKeysOnly, so its keys can only send files");
      }
      String managedBy = keys.path("managedBy").asText();
      String actsAs = keys.path("actsAs").asText();
      if (managedBy.equals(actsAs)) {
        out.add(where + "needs two roles: the keys can't act under the role of the people who make them");
      }
      if (role(m, managedBy) == null) {
        out.add(where + "managedBy names \"" + managedBy + "\", which isn't a project role");
      }
      JsonNode role = role(m, actsAs);
      if (role == null) {
        out.add(where + "actsAs names \"" + actsAs + "\", which isn't a project role");
        continue;
      }
      String narrow = where + "actsAs role \"" + actsAs + "\" must be only \"" + table + "_WRITE\": ";
      if (!iter(role.get("assignments")).isEmpty() || role.has("members")) {
        out.add(narrow + "nobody may hold it but the keys");
      }
      List<JsonNode> permissions = iter(role.get("permissions"));
      for (JsonNode p : permissions) {
        if (!squash(p.asText()).equals(squash(table + "_WRITE"))) {
          out.add(narrow + "it also has \"" + p.asText() + "\"");
        }
      }
      int policies = 0;
      for (JsonNode tp : iter(role.get("tablePolicies"))) {
        policies++;
        if (!table.equals(tp.path("table").asText())) {
          out.add(narrow + "it also reaches table \"" + tp.path("table").asText() + "\"");
        }
      }
      for (JsonNode r : iter(m.at("/permissions/rowLevelSecurity"))) {
        if (actsAs.equals(r.path("role").asText())) {
          policies++;
          if (!table.equals(r.path("table").asText())) {
            out.add(narrow + "rowLevelSecurity gives it table \"" + r.path("table").asText() + "\"");
          }
        }
      }
      if (policies > 1) {
        out.add(narrow + "it has more than one policy");
      }
      if (policies == 0 && permissions.isEmpty()) {
        out.add(narrow + "it has no policy, so its keys couldn't add a file");
      }
    }
  }

  private static JsonNode role(JsonNode m, String logicalId) {
    for (JsonNode r : iter(m.at("/permissions/roles"))) {
      if (logicalId.equals(r.path("logicalId").asText())) {
        return r;
      }
    }
    return null;
  }

  private static String squash(String id) {
    return id == null ? "" : id.trim().replace("-", "").replace("_", "").toUpperCase(java.util.Locale.ROOT);
  }

  private static void ref(List<String> out, Set<String> known, JsonNode v, String owner, String what) {
    if (v != null && !v.isNull() && !v.isMissingNode()) {
      need(out, known, v.asText(), owner, what);
    }
  }

  private static void need(List<String> out, Set<String> known, String id, String owner, String what) {
    if (!known.contains(id)) {
      out.add(owner + " refers to " + what + " '" + id + "', which is not in the project");
    }
  }

  private static Set<String> ids(JsonNode arr) {
    Set<String> s = new HashSet<>();
    for (JsonNode n : iter(arr)) {
      if (n.hasNonNull("logicalId")) {
        s.add(n.get("logicalId").asText());
      }
    }
    return s;
  }

  private static List<JsonNode> iter(JsonNode n) {
    List<JsonNode> l = new ArrayList<>();
    if (n != null && n.isArray()) {
      n.forEach(l::add);
    }
    return l;
  }
}
