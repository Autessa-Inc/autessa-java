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
        "/resources/appKeys", "/apps", "/permissions/roles"}) {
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
