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

import com.autessa.cdk.FirewallChecks;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
    out.addAll(FirewallChecks.problems(manifest));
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
    for (ValidationMessage m : schema().validate(withoutFirewall(manifest))) {
      out.add("schema: " + m.getMessage());
    }
    return out;
  }

  /**
   * A copy of the manifest without what {@link FirewallChecks} looks at. It says what is wrong in the deploy API's own words, and knows
   * that a {@code {{variable}}} can stand in for any value, which the schema doesn't.
   */
  private static JsonNode withoutFirewall(JsonNode manifest) {
    JsonNode m = manifest.deepCopy();
    if (m.path("firewallPolicies").isArray()) {
      ((ObjectNode) m).remove("firewallPolicies");
    }
    for (String[] kind : new String[][] {{"agents", "agent"}, {"managers", "manager"}}) {
      for (JsonNode entry : iter(m.at("/resources/" + kind[0]))) {
        remove(entry, "firewall");
        remove(entry.path(kind[1]).path("voiceConfig"), "voiceWatermark");
        iter(entry.path(kind[1]).get("tools")).forEach(t -> remove(t, "permission"));
      }
    }
    iter(m.at("/resources/tools")).forEach(t -> remove(t.path("tool"), "authGate", "disclosure", "toolCallChecks"));
    for (JsonNode a : iter(m.at("/resources/externalAgents"))) {
      if (a instanceof ObjectNode o) {
        o.retain("logicalId");
      }
    }
    JsonNode global = m.at("/resources/companyFirewallSettings");
    iter(global).forEach(g -> remove(g, "settings"));
    while (global.isArray() && global.size() > 1) {
      ((ArrayNode) global).remove(1);
    }
    return m;
  }

  private static void remove(JsonNode from, String... fields) {
    if (from instanceof ObjectNode o) {
      o.remove(List.of(fields));
    }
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
    // logicalIds are unique across resources, apps, roles and teams.
    for (String list : new String[] {"/resources/tables", "/resources/tools", "/resources/agents",
        "/resources/managers", "/resources/scheduledEvents", "/resources/webhooks", "/resources/mcpServers",
        "/resources/externalConnectors", "/resources/types", "/resources/secretRefs", "/resources/phoneNumbers",
        "/resources/appKeys", "/resources/workQueues", "/resources/content", "/resources/upgradeSteps",
        "/resources/liveCounts", "/resources/changeLogs", "/resources/bucketFeeds", "/resources/checks",
        "/resources/uploadTables", "/resources/notifyTargets", "/resources/metrics", "/resources/alarms",
        "/resources/archives", "/resources/externalAgents", "/resources/companyFirewallSettings",
        "/apps", "/permissions/roles", "/permissions/teams"}) {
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
    Set<String> changeLogs = ids(m.at("/resources/changeLogs"));
    Set<String> archivedInto = new HashSet<>();
    for (JsonNode a : iter(m.at("/resources/archives"))) {
      String id = "archive " + a.path("logicalId").asText();
      ref(out, tables, a.at("/source/table"), id, "table");
      ref(out, changeLogs, a.at("/source/changeLog"), id, "change log");
      ref(out, tables, a.get("analyticsTable"), id, "table");
      if (!archivedInto.add(a.path("analyticsTable").asText())) {
        out.add("table '" + a.path("analyticsTable").asText() + "' is in archives twice");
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
    teamProblems(m, out);
    Set<String> teams = ids(m.at("/permissions/teams"));
    for (JsonNode g : iter(m.at("/permissions/grants"))) {
      String id = "grant on " + g.path("resource").asText();
      need(out, all, g.path("resource").asText(), id, "resource");
      if (teams.contains(g.path("resource").asText())) {
        out.add(id + ": a team is who a grant is for (team(...)), not a resource to share");
      }
      String refusal = grantRefusal(g.path("resource").asText(), kindOf(m, g.path("resource").asText()), g.path("level").asText(null));
      if (refusal != null) {
        out.add(refusal);
      }
    }
    appCapabilityProblems(m, out);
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

  /** Most values one side of a directory rule may list (departments plus titles), and the longest value. */
  private static final int DIRECTORY_MAX_VALUES = 100;
  private static final int DIRECTORY_MAX_LENGTH = 255;
  private static final java.util.regex.Pattern EMAIL = java.util.regex.Pattern.compile("^[^@\\s]+@[^@\\s]+$");
  private static final java.util.regex.Pattern PLACEHOLDER = java.util.regex.Pattern.compile("\\{\\{.*\\}\\}");
  private static final List<String> APP_CAPABILITIES =
      java.util.Arrays.stream(com.autessa.cdk.App.Capability.values()).map(Enum::name).toList();

  /**
   * Why the deploy API refused a grant on a work queue, up to 0.4.0.
   *
   * @deprecated Work queues are shared like any other resource now: a grant may name one, and the build no longer
   *     refuses it. A queue a deploy creates is private (to the person deploying, company admins and what the project's
   *     grants share it with), so grant {@code USE} on it to whoever runs the tools that add its work. Kept so 0.4.0
   *     code still compiles; it will be removed in a later release.
   */
  @Deprecated(forRemoval = true)
  public static String workQueueGrantRefusal(String logicalId) {
    return "A grant names work queue \"" + logicalId + "\". Work queues have no sharing: anyone in the company may add "
        + "work to one, and each item runs as the person who added it, so grant USE on the tools its items run instead.";
  }

  /** Resource kinds that have no sharing, so no grant may name them. */
  private static final List<String> UNSHARED_KINDS = List.of("content", "upgradeSteps", "liveCounts", "changeLogs",
      "bucketFeeds", "checks", "uploadTables", "notifyTargets", "metrics", "alarms", "archives",
      "externalAgents", "companyFirewallSettings");
  private static final String SECRET_GRANT_LEVELS = "Secrets are shared for use: give USE, or REVEAL on a secret marked "
      + "revealable. Manage a secret in Autessa.";
  private static final String APP_KEY_GRANT_LEVELS = "App keys are use-only: give USE. Nobody can view, rotate or widen "
      + "a key through a grant.";
  private static final String REVEAL_ONLY_SECRETS = "REVEAL is only for secretRefs.";

  /** The {@code resources} kind holding {@code logicalId}, or null. */
  private static String kindOf(JsonNode m, String logicalId) {
    JsonNode resources = m.path("resources");
    for (java.util.Iterator<String> it = resources.fieldNames(); it.hasNext(); ) {
      String kind = it.next();
      for (JsonNode e : iter(resources.get(kind))) {
        if (logicalId.equals(e.path("logicalId").asText(null))) {
          return kind;
        }
      }
    }
    return null;
  }

  /**
   * Why the deploy API would refuse a grant of {@code level} on {@code logicalId} of {@code kind}, or null. A secretRef
   * takes VIEW or USE (READ and WRITE are the same: Use) or REVEAL; an app key takes VIEW or USE; REVEAL is only for
   * secretRefs; and content, upgrade steps, live counts, change logs, bucket feeds, checks, upload tables, notify
   * targets, metrics, alarms, external agents and Company Firewall Settings have no sharing. Whether a secret is sealed is known only in the tenant: the deploy
   * preview refuses REVEAL on one.
   */
  static String grantRefusal(String logicalId, String kind, String level) {
    if (kind != null && UNSHARED_KINDS.contains(kind)) {
      return "A grant names \"" + logicalId + "\" (" + kind + "), which has no sharing. Grants can name types, "
          + "secretRefs, appKeys, phoneNumbers and workQueues among the project's other resources.";
    }
    String l = level == null ? "" : level.trim().toUpperCase(java.util.Locale.ROOT);
    if ("secretRefs".equals(kind)) {
      return List.of("VIEW", "READ", "USE", "WRITE", "REVEAL").contains(l) ? null
          : "Grant on \"" + logicalId + "\": " + SECRET_GRANT_LEVELS;
    }
    if ("appKeys".equals(kind)) {
      return List.of("VIEW", "READ", "USE", "WRITE").contains(l) ? null
          : "Grant on \"" + logicalId + "\": " + APP_KEY_GRANT_LEVELS;
    }
    return "REVEAL".equals(l) ? "Grant on \"" + logicalId + "\": " + REVEAL_ONLY_SECRETS : null;
  }

  /**
   * Project teams the deploy API would refuse: a team needs a name, no two teams share a name (roles and grants name a
   * team by it), {@code managedBy} names a project team (the team itself is allowed), {@code leads} are email
   * addresses, a directory rule names at least one department or title, and someone runs the team: {@code leads},
   * {@code managedBy}, or a directory rule with a {@code leads} side.
   */
  private static void teamProblems(JsonNode m, List<String> out) {
    Set<String> teams = ids(m.at("/permissions/teams"));
    java.util.Map<String, String> byName = new java.util.HashMap<>();
    for (JsonNode t : iter(m.at("/permissions/teams"))) {
      String id = t.path("logicalId").asText();
      String name = t.path("name").asText("").trim();
      if (name.isEmpty()) {
        out.add("team " + id + " needs a name");
      } else {
        String other = byName.putIfAbsent(name.toLowerCase(java.util.Locale.ROOT), id);
        if (other != null) {
          out.add("teams " + other + " and " + id + " are both named \"" + name + "\". Roles and grants name a team by "
              + "its name, so each needs its own");
        }
      }
      if (t.hasNonNull("managedBy") && !teams.contains(t.path("managedBy").asText())) {
        out.add("team " + id + ": managedBy names \"" + t.path("managedBy").asText() + "\", which isn't a project team. "
            + "Name a Team in this project, or the team itself");
      }
      JsonNode leads = t.get("leads");
      if (leads != null && !leads.isArray()) {
        out.add("team " + id + ": leads must be a list of email addresses");
      }
      Set<String> seen = new HashSet<>();
      for (JsonNode e : iter(leads)) {
        String email = e.isTextual() ? e.asText().trim() : "";
        // A {{variable}} is filled in at deploy, so it can't be checked here.
        if (!PLACEHOLDER.matcher(email).find() && !EMAIL.matcher(email).matches()) {
          out.add("team " + id + ": leads lists \"" + (e.isTextual() ? e.asText() : e.toString())
              + "\", which isn't an email address");
        } else if (!seen.add(email.toLowerCase(java.util.Locale.ROOT))) {
          out.add("team " + id + ": leads lists \"" + email + "\" twice");
        }
      }
      JsonNode directory = t.get("directory");
      if (directory != null) {
        directoryProblems(id, directory, out);
      }
      boolean ruleLeads = directory != null && directory.has("leads");
      boolean hasLeads = leads != null && leads.isArray() && !leads.isEmpty();
      if (!hasLeads && !t.hasNonNull("managedBy") && !ruleLeads) {
        out.add("team " + id + " would have nobody to run it: give it leads (company members' emails), a managedBy "
            + "team, or a directory rule with a leads side");
      }
    }
  }

  /** Problems with one team's {@code directory} rule; it must name at least one value, on a side that names one. */
  private static void directoryProblems(String id, JsonNode directory, List<String> out) {
    if (!directory.isObject()) {
      out.add("team " + id + ": directory must be { members?, leads? }");
      return;
    }
    directory.fieldNames().forEachRemaining(k -> {
      if (!k.equals("members") && !k.equals("leads")) {
        out.add("team " + id + ": directory has no \"" + k + "\". It takes members and leads");
      }
    });
    int sides = 0;
    for (String side : List.of("members", "leads")) {
      JsonNode match = directory.get(side);
      if (match == null) {
        continue;
      }
      sides++;
      if (!match.isObject()) {
        out.add("team " + id + ": directory " + side + " must be { departments?, titles? }");
        continue;
      }
      match.fieldNames().forEachRemaining(k -> {
        if (!k.equals("departments") && !k.equals("titles")) {
          out.add("team " + id + ": directory " + side + " has no \"" + k + "\". It takes departments and titles");
        }
      });
      int count = 0;
      for (String field : List.of("departments", "titles")) {
        JsonNode values = match.get(field);
        if (values == null) {
          continue;
        }
        if (!values.isArray()) {
          out.add("team " + id + ": directory " + side + "." + field + " must be a list");
          continue;
        }
        Set<String> seen = new HashSet<>();
        for (JsonNode v : values) {
          String text = v.isTextual() ? v.asText().trim() : "";
          if (text.isEmpty()) {
            out.add("team " + id + ": directory " + side + "." + field + " has an empty value");
          } else if (text.length() > DIRECTORY_MAX_LENGTH) {
            out.add("team " + id + ": a directory " + side + "." + field + " value is longer than " + DIRECTORY_MAX_LENGTH
                + " characters");
          } else if (!seen.add(text.toLowerCase(java.util.Locale.ROOT))) {
            out.add("team " + id + ": directory " + side + "." + field + " lists \"" + text + "\" twice");
          }
        }
        count += values.size();
      }
      if (count == 0) {
        out.add("team " + id + ": directory " + side + " names no department or title");
      }
      if (count > DIRECTORY_MAX_VALUES) {
        out.add("team " + id + ": directory " + side + " may list at most " + DIRECTORY_MAX_VALUES + " values");
      }
    }
    if (sides == 0) {
      out.add("team " + id + ": a directory rule needs at least one department or title, for members or for leads");
    }
  }

  /** An app capability the deploy API doesn't know, or one listed twice. */
  private static void appCapabilityProblems(JsonNode m, List<String> out) {
    for (JsonNode a : iter(m.get("apps"))) {
      JsonNode caps = a.get("capabilities");
      if (caps == null) {
        continue;
      }
      String id = a.path("logicalId").asText();
      if (!caps.isArray()) {
        out.add("app " + id + ": capabilities must be a list");
        continue;
      }
      Set<String> seen = new HashSet<>();
      for (JsonNode c : caps) {
        String name = c.asText();
        if (!c.isTextual() || !APP_CAPABILITIES.contains(name)) {
          out.add("app " + id + ": \"" + name + "\" is not an app capability. Use " + String.join(", ", APP_CAPABILITIES));
        } else if (!seen.add(name)) {
          out.add("app " + id + ": capabilities lists " + name + " twice");
        }
      }
    }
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
