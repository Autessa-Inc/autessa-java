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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.Json;
import com.autessa.cdk.build.ManifestValidationException;
import com.autessa.cdk.build.ManifestValidator;
import com.autessa.cdk.build.ProjectLoader;
import com.autessa.cdk.build.BuildResult;
import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.Variables;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BuildTest {

  @Test
  void buildWritesAValidManifestAndHashedFiles(@TempDir Path dir) throws Exception {
    TestProjects.copySample(dir);
    BuildResult r = new ManifestBuilder(dir).build(new SampleProject().define());
    JsonNode m = r.manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    assertEquals(2, m.get("schemaVersion").asInt());
    assertEquals("support-desk", m.at("/metadata/name").asText());
    assertEquals("tickets", m.at("/resources/tables/0/logicalId").asText());
    assertEquals("support-desk", m.get("project").asText());
    assertEquals("SupportTickets", m.at("/resources/tables/0/schema/tableName").asText());
    assertEquals("body", m.at("/resources/tables/0/schema/columnDefinitions/1/columnName").asText());
    assertEquals("LONG_TEXT", m.at("/resources/tables/0/schema/columnDefinitions/1/columnType").asText());
    assertTrue(m.at("/resources/tables/0/schema/columnDefinitions/1/sensitive").asBoolean());
    assertTrue(m.at("/resources/tables/0/schema/columnDefinitions/1/vectorizeField").asBoolean());
    assertTrue(m.at("/resources/tables/0/schema/columnDefinitions/0/required").asBoolean());
    assertEquals("{{model}}", m.at("/resources/agents/0/agent/model").asText());
    assertEquals("triage", m.at("/resources/agents/0/toolRefs/0").asText());
    assertEquals("tickets", m.at("/resources/agents/0/autessaDbTableRef").asText());
    assertFalse(m.has("firewallPolicies"));
    assertFalse(m.at("/resources/agents/0").has("firewall"), "the project says nothing about it");
    // Phone numbers, secret references and types are deployed: no "not deployed" notes for them.
    assertEquals("main-line", m.at("/resources/phoneNumbers/0/logicalId").asText());
    assertEquals("206", m.at("/resources/phoneNumbers/0/requirement/areaCode").asText());
    assertEquals("US", m.at("/resources/phoneNumbers/0/requirement/country").asText());
    assertEquals("VOICE", m.at("/resources/phoneNumbers/0/requirement/capabilities/0").asText());
    assertEquals("support", m.at("/resources/phoneNumbers/0/routing/agentRef").asText());
    assertEquals("Thanks for calling. {{greeting}}", m.at("/resources/phoneNumbers/0/greeting").asText());
    assertEquals("wss://agent.example.com/calls", m.at("/resources/phoneNumbers/1/routing/externalAgent/url").asText());
    assertEquals("TEXT", m.at("/resources/phoneNumbers/1/routing/externalAgent/mode").asText());
    assertEquals("crm-token", m.at("/resources/phoneNumbers/1/routing/externalAgent/authSecretRef").asText());
    assertEquals("+12065550100", m.at("/resources/phoneNumbers/2/number").asText());
    assertTrue(m.at("/resources/phoneNumbers/2/requirement").isMissingNode(), "an explicit number needs no requirement");
    assertEquals("AGENT_SOCKET_TOKEN", m.at("/resources/phoneNumbers/2/routing/externalAgent/authSecretName").asText());
    assertEquals("fw_shop", m.at("/resources/phoneNumbers/2/routing/externalAgent/firewallId").asText());
    assertTrue(m.at("/resources/phoneNumbers/2/routing/externalAgent/redactAfterCall").asBoolean());
    assertEquals("crm-token", m.at("/resources/secretRefs/0/logicalId").asText());
    assertEquals("CRM_API_TOKEN", m.at("/resources/secretRefs/0/name").asText());
    assertEquals(2, m.at("/resources/secretRefs/0").size(), "a secret reference is a name only");
    assertEquals("Order", m.at("/resources/types/0/logicalId").asText());
    assertEquals("An order line", m.at("/resources/types/0/description").asText());
    byte[] typeSrc = Files.readAllBytes(dir.resolve("types/order.as"));
    assertEquals("types/order.as", m.at("/resources/types/0/source/path").asText());
    assertEquals(ManifestBuilder.hash(typeSrc), m.at("/resources/types/0/source/hash").asText());
    assertArrayEquals(typeSrc, Files.readAllBytes(r.files().get(ManifestBuilder.hash(typeSrc))));
    for (String w : r.warnings()) {
      assertFalse(w.startsWith("phone number") || w.startsWith("secret") || w.startsWith("type"), w);
    }
    assertTrue(m.at("/metadata/notDeployed").isMissingNode());
    assertEquals("USE", m.at("/permissions/grants/0/level").asText());
    assertEquals("ROLE", m.at("/permissions/grants/0/principal/type").asText());
    assertEquals("Support agents", m.at("/permissions/grants/0/principal/name").asText());
    assertEquals("USER", m.at("/permissions/grants/1/principal/type").asText());
    assertEquals("{{ownerEmail}}", m.at("/permissions/grants/1/principal/email").asText());
    assertEquals("tickets", m.at("/permissions/rowLevelSecurity/0/table").asText());
    assertEquals("support-agents", m.at("/permissions/rowLevelSecurity/0/role").asText());
    assertEquals("Website widget", m.at("/permissions/apiKeyScopes/0/keyName").asText());
    assertEquals("support", m.at("/permissions/apiKeyScopes/0/resources/0").asText());
    assertEquals("small", m.at("/variables/model/defaultValue").asText());

    byte[] src = Files.readAllBytes(dir.resolve("tools/triage.as"));
    String hash = ManifestBuilder.hash(src);
    assertEquals("tools/triage.as", m.at("/resources/tools/0/source/path").asText());
    assertEquals(hash, m.at("/resources/tools/0/source/hash").asText());
    assertEquals("portal", m.at("/apps/0/logicalId").asText());
    assertEquals("dist/index.html", m.at("/apps/0/files/0/path").asText());
    assertTrue(m.at("/apps/0/files/0/hash").asText().startsWith("sha256:"));
    assertTrue(m.at("/apps/0/dir").isMissingNode());
    assertEquals(3, m.get("files").size());
    assertEquals("tools/triage.as", m.at("/files/0/path").asText());
    assertEquals("types/order.as", m.at("/files/1/path").asText());
    assertEquals("apps/portal/dist/index.html", m.at("/files/2/path").asText());
    assertArrayEquals(src, Files.readAllBytes(r.files().get(hash)));
    assertTrue(Files.isRegularFile(dir.resolve(".autessa/manifest.json")));
    JsonNode onDisk = Json.newMapper().readTree(dir.resolve(".autessa/manifest.json").toFile());
    assertEquals(m, onDisk);
  }

  @Test
  void phoneNumberAndTypeChecks(@TempDir Path dir) throws Exception {
    Project p = Project.create("phones");
    assertThrows(IllegalArgumentException.class, () -> p.phoneNumber("bad").number("206-555-0100"));
    assertThrows(IllegalArgumentException.class, () -> p.phoneNumber("bad2").areaCode("06"));
    assertThrows(IllegalArgumentException.class, () -> PhoneNumber.externalAgent("https://x.example.com", "TEXT"));
    assertThrows(IllegalArgumentException.class, () -> PhoneNumber.externalAgent("wss://x.example.com", "VIDEO"));
    p.type("Inline").script("type Inline { id: string }");
    p.type("Missing").source("types/missing.as");
    ObjectNode m = p.toManifest();
    ObjectNode ghost = m.withObject("/resources").withArray("phoneNumbers").addObject();
    ghost.put("logicalId", "ghost-line");
    ghost.putObject("requirement").put("areaCode", "206");
    ghost.putObject("routing").put("agentRef", "nobody");
    ObjectNode ext = m.withObject("/resources").withArray("phoneNumbers").addObject();
    ext.put("logicalId", "ext-line");
    ext.put("number", "+12065550101");
    ext.putObject("routing").putObject("externalAgent").put("url", "wss://a.example.com").put("mode", "TEXT")
        .put("authSecretRef", "missingSecret");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(m));
    String all = String.join("\n", e.problems());
    assertTrue(all.contains("type Missing: source file 'types/missing.as' was not found"), all);
    assertTrue(all.contains("phone number ghost-line refers to agent 'nobody'"), all);
    assertTrue(all.contains("phone number ext-line refers to secret 'missingSecret'"), all);
    assertFalse(all.contains("Inline"), all);
  }

  @Test
  void yamlTypeSourceShorthand(@TempDir Path dir) throws Exception {
    Files.createDirectories(dir.resolve("types"));
    Files.writeString(dir.resolve("types/money.as"), "type Money { amount: number }\n");
    ObjectNode m = Project.create("y").toManifest();
    m.withObject("/resources").withArray("types").addObject().put("logicalId", "Money").put("source", "types/money.as");
    BuildResult r = new ManifestBuilder(dir).build(m);
    assertEquals("types/money.as", r.manifest().at("/resources/types/0/source/path").asText());
    assertTrue(r.manifest().at("/resources/types/0/source/hash").asText().startsWith("sha256:"));
  }

  @Test
  void buildIsReproducible(@TempDir Path dir) throws Exception {
    TestProjects.copySample(dir);
    byte[] a = Files.readAllBytes(new ManifestBuilder(dir).build(new SampleProject().define()).manifestPath());
    byte[] b = Files.readAllBytes(new ManifestBuilder(dir).build(new SampleProject().define()).manifestPath());
    assertArrayEquals(a, b);
    Files.writeString(dir.resolve("tools/triage.as"), "// changed\n");
    JsonNode c = new ManifestBuilder(dir).build(new SampleProject().define()).manifest();
    assertFalse(new String(a, StandardCharsets.UTF_8).contains(c.at("/resources/tools/0/source/hash").asText()));
  }

  @Test
  void reportsEveryProblemInPlainLanguage(@TempDir Path dir) {
    Project p = Project.create("broken");
    Tool missing = p.tool("lookup").source("tools/missing.as");
    p.agent("bot").tools(missing);
    p.app("site").dir("apps/site");
    ObjectNode m = p.toManifest();
    ((ObjectNode) m.at("/resources/agents/0")).withArray("toolRefs").add("ghost");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(m));
    String all = String.join("\n", e.problems());
    assertTrue(all.contains("tool lookup: source file 'tools/missing.as' was not found"), all);
    assertTrue(all.contains("app site: folder 'apps/site' was not found"), all);
    assertTrue(all.contains("agent bot refers to tool 'ghost', which is not in the project"), all);
  }

  @Test
  void schemaViolationsAreCaught(@TempDir Path dir) {
    ObjectNode m = Project.create("x").toManifest();
    ObjectNode grant = m.putObject("permissions").putArray("grants").addObject();
    grant.put("logicalId", "g1");
    grant.put("resource", "nothing");
    grant.put("level", "OWNER");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(m));
    String all = String.join("\n", e.problems());
    assertTrue(all.contains("schema:"), all);
    assertTrue(all.contains("principal"), all);
    assertTrue(all.contains("refers to resource 'nothing'"), all);
  }

  @Test
  void constructRulesFailEarly() {
    Project p = Project.create("x");
    p.table("tickets");
    assertThrows(IllegalArgumentException.class, () -> p.tool("tickets"));
    assertThrows(IllegalArgumentException.class, () -> p.table("1bad"));
    assertThrows(IllegalArgumentException.class, () -> p.variable("bad-name"));
    p.variable("v");
    assertThrows(IllegalArgumentException.class, () -> p.variable("v"));
    assertThrows(IllegalArgumentException.class, () -> p.tool("t").inputSchema("{not json").toManifest(Json.newMapper()));
  }

  @Test
  void toolSchemasGoInsideTheToolDefinitionLikeTheOtherSdks() {
    Project p = Project.create("x");
    var n = p.tool("lookup")
        .inputSchema("{\"type\":\"object\",\"required\":[\"orderId\"]}")
        .outputSchema("{\"type\":\"object\"}")
        .toManifest(Json.newMapper());
    assertEquals("orderId", n.at("/tool/inputSchema/required/0").asText());
    assertEquals("object", n.at("/tool/outputSchema/type").asText());
    assertFalse(n.has("inputSchema"), n.toString());
    assertFalse(n.has("outputSchema"), n.toString());
  }

  @Test
  void variablesResolvePerStage(@TempDir Path dir) {
    TestProjects.copySample(dir);
    ObjectNode m = new ManifestBuilder(dir).build(new SampleProject().define()).manifest();
    ObjectNode dev = Variables.resolve(m, Map.of("model", "small", "greeting", "Hi from dev"), Json.newMapper());
    assertEquals("small", dev.at("/resources/agents/0/agent/model").asText());
    assertEquals("Hi from dev", dev.at("/resources/agents/0/agent/greeting").asText());
    assertEquals("owner@example.com", dev.at("/permissions/grants/1/principal/email").asText());
    ObjectNode prod = Variables.resolve(m, Map.of("model", "large"), Json.newMapper());
    assertEquals("large", prod.at("/resources/agents/0/agent/model").asText());
    assertEquals("Hello!", prod.at("/resources/agents/0/agent/greeting").asText());
    assertEquals("{{model}}", m.at("/resources/agents/0/agent/model").asText(), "the input is not changed");
    assertEquals(java.util.List.of("ownerEmail"), Variables.sensitiveNames(m));
  }

  @Test
  void variableProblems() {
    Project p = Project.create("x");
    Variable region = p.variable("region").required();
    p.agent("a").model(region.ref()).instructions("${var.nope}");
    ManifestValidationException e =
        assertThrows(ManifestValidationException.class, () -> Variables.resolve(p.toManifest(), Map.of(), Json.newMapper()));
    assertEquals(2, e.problems().size());
    Project q = Project.create("y");
    q.agent("a").model(q.variable("region").required().ref());
    ObjectNode typed = Variables.resolve(q.toManifest(), Map.of("region", 3), Json.newMapper());
    assertTrue(typed.at("/resources/agents/0/agent/model").isNumber(), "a whole-value placeholder keeps its type");
  }

  @Test
  void loadsProjectsFromClassServicesOrYaml(@TempDir Path dir) throws Exception {
    ObjectNode fromClass = ProjectLoader.load(dir, SampleProject.class.getName(), getClass().getClassLoader());
    assertEquals("support-desk", fromClass.at("/metadata/name").asText());
    assertThrows(IllegalStateException.class, () -> ProjectLoader.load(dir, "com.example.Missing", getClass().getClassLoader()));
    assertThrows(IllegalStateException.class, () -> ProjectLoader.load(dir, String.class.getName(), getClass().getClassLoader()));

    ClassLoader empty = new ClassLoader(null) {};
    IllegalStateException none = assertThrows(IllegalStateException.class, () -> ProjectLoader.load(dir, null, empty));
    assertTrue(none.getMessage().contains("autessa.yaml"));

    Files.writeString(
        dir.resolve("autessa.yaml"),
        "schemaVersion: 2\nmetadata: { name: from-yaml }\nresources:\n  tables:\n    - logicalId: notes\n      schema:\n        tableName: notes\n        columnDefinitions:\n          - { columnName: text, columnType: LONG_TEXT }\n");
    ObjectNode fromYaml = ProjectLoader.load(dir, null, empty);
    assertEquals("notes", fromYaml.at("/resources/tables/0/logicalId").asText());
    assertTrue(new ManifestBuilder(dir).build(fromYaml).manifest().has("files"));
  }

  private static Project appProject(Path dir) throws Exception {
    Files.createDirectories(dir.resolve("apps/portal"));
    Files.writeString(dir.resolve("apps/portal/home.html"), "<h1>hi</h1>");
    return Project.create("x");
  }

  @Test
  void appSettingsReachTheManifest(@TempDir Path dir) throws Exception {
    Project p = appProject(dir);
    p.app("portal").dir("apps/portal").entry("home.html").customDomain("orders.example.com")
        .auth(Map.of("mode", "custom_auth", "publicSlug", "orders", "authTableName", "Customers",
            "requireEmailVerification", true, "enabledProviders", java.util.List.of("password", "GOOGLE"),
            "sessionDurationHours", 12));
    BuildResult r = new ManifestBuilder(dir).build(p);
    ObjectNode m = r.manifest();
    assertEquals("home.html", m.at("/apps/0/entry").asText());
    assertEquals("orders.example.com", m.at("/apps/0/customDomain").asText());
    assertEquals("CUSTOM_AUTH", m.at("/apps/0/auth/mode").asText());
    assertEquals("PASSWORD", m.at("/apps/0/auth/enabledProviders/0").asText());
    assertEquals(12, m.at("/apps/0/auth/sessionDurationHours").asInt());
    assertTrue(r.warnings().isEmpty(), r.warnings().toString());
  }

  @Test
  void defaultEntryIsLeftOutAndAnotherMustExist(@TempDir Path dir) throws Exception {
    Project p = appProject(dir);
    p.app("portal").dir("apps/portal").entry("index.html");
    assertTrue(new ManifestBuilder(dir).build(p).manifest().at("/apps/0/entry").isMissingNode());
    Project bad = Project.create("x");
    bad.app("portal").dir("apps/portal").entry("nope.html");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(bad));
    assertTrue(e.getMessage().contains("entry 'nope.html' is not one of its files"), e.getMessage());
  }

  @Test
  void appSettingsADeployWouldRefuse() {
    Project p = Project.create("x");
    String code = assertThrows(IllegalArgumentException.class,
        () -> p.app("a").auth(Map.of("mode", "AUTH_CODE", "publicSlug", "x"))).getMessage();
    assertTrue(code.contains("can't turn on AUTH_CODE"), code);
    assertTrue(assertThrows(IllegalArgumentException.class, () -> p.app("b").auth(Map.of("mode", "auth_code")))
        .getMessage().contains("can't turn on AUTH_CODE"));
    assertTrue(assertThrows(IllegalArgumentException.class, () -> p.app("c").auth(Map.of("mode", "company")))
        .getMessage().contains("auth mode must be one of"));
    assertTrue(assertThrows(IllegalArgumentException.class, () -> p.app("d").auth(Map.of("mode", "PUBLIC")))
        .getMessage().contains("publicSlug is required for PUBLIC"));
    assertTrue(assertThrows(IllegalArgumentException.class,
        () -> p.app("e").auth(Map.of("mode", "TOKEN", "publicSlug", "x", "code", "1234"))).getMessage().contains("unknown settings"));
    assertTrue(assertThrows(IllegalArgumentException.class,
        () -> p.app("f").auth(Map.of("mode", "CUSTOM_AUTH", "publicSlug", "x", "enabledProviders", java.util.List.of("OKTA"))))
        .getMessage().contains("enabledProviders can name"));
    App domain = p.app("g").customDomain("a.example.com").auth(Map.of("mode", "COMPANY_MEMBERS"));
    assertTrue(assertThrows(IllegalArgumentException.class, () -> domain.toManifest(Json.newMapper()))
        .getMessage().contains("custom domain needs"));
  }

  @Test
  void rolePermissionsReachTheManifest(@TempDir Path dir) {
    Project p = Project.create("x");
    p.table("faq").column("q", ColumnType.LONG_TEXT);
    p.table("support-tickets").column("subject", ColumnType.SHORT_TEXT);
    p.role("reader").permissions("FAQ_READ", "SUPPORT_TICKETS_WRITE", "TABLE_READ");
    BuildResult r = new ManifestBuilder(dir).build(p);
    assertEquals("FAQ_READ", r.manifest().at("/permissions/roles/0/permissions/0").asText());
    assertEquals(3, r.manifest().at("/permissions/roles/0/permissions").size());
    assertTrue(r.warnings().isEmpty(), r.warnings().toString());
  }

  @Test
  void rolePermissionsTheServerWouldRefuse(@TempDir Path dir) {
    for (String name : java.util.List.of("AGENT_USE", "ORDERS_READ", "FAQ", "FAQ_DELETE")) {
      Project p = Project.create("x");
      p.table("faq").column("q", ColumnType.LONG_TEXT);
      p.role("reader").permissions(name);
      ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(p));
      assertTrue(e.getMessage().contains("permission \"" + name + "\" must be <table>_READ or <table>_WRITE"), e.getMessage());
    }
    Project p = Project.create("x");
    p.table("faq");
    p.role("reader").permissions("FAQ_READ");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(p));
    assertTrue(e.getMessage().contains("lists no columns"), e.getMessage());
  }

  @Test
  void referencesStayInTheManifestAndAreNotVariables(@TempDir Path dir) throws Exception {
    Files.writeString(dir.resolve("a.as"), "call('{{ref:b}}')");
    Files.writeString(dir.resolve("b.as"), "call('{{ref:a}}')");
    Project p = Project.create("x");
    var a = p.tool("a").source("a.as");
    p.tool("b").source("b.as");
    assertEquals("{{ref:a}}", a.idRef());
    assertEquals(java.util.Set.of("One", "Two.x"), ManifestBuilder.referencesIn("a {{ref:One}} b {{ ref:Two.x }} {{One}}"));
    BuildResult r = new ManifestBuilder(dir).build(p);
    assertTrue(Variables.resolve(r.manifest(), Map.of(), Json.newMapper()).equals(r.manifest()));
  }

  @Test
  void refusesAReferenceToNothing(@TempDir Path dir) throws Exception {
    Files.writeString(dir.resolve("a.as"), "call('{{ref:gone}}')");
    Files.createDirectories(dir.resolve("web"));
    Files.writeString(dir.resolve("web/index.html"), "<a data-a=\"{{ref:portal}}\" data-b=\"{{ref:lost}}\"></a>");
    Project p = Project.create("x");
    p.tool("a").source("a.as");
    p.app("portal").dir("web");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(p));
    assertTrue(e.getMessage().contains("Tool \"a\" names {{ref:gone}}, which is not a project table, tool, agent, external agent, "
        + "manager, schedule, webhook, MCP server, work queue or app."), e.getMessage());
    assertTrue(e.getMessage().contains("App \"portal\", file index.html, names {{ref:lost}}"), e.getMessage());
    assertFalse(e.getMessage().contains("{{ref:portal}}"), e.getMessage());
  }

  @Test
  void rowPredicatePlaceholdersAreNotStageVariables(@TempDir Path dir) {
    TestProjects.copySample(dir);
    ObjectNode m = new ManifestBuilder(dir).build(new SampleProject().define()).manifest();
    ObjectNode resolved = Variables.resolve(m, Map.of(), Json.newMapper());
    assertEquals("{{user.email}}", resolved.at("/permissions/rowLevelSecurity/0/rowPredicate/equals").asText());
  }
}
