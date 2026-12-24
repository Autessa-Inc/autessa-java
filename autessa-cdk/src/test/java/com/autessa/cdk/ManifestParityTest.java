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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.ManifestValidator;
import com.autessa.core.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The same project gives the same manifest here as in the JavaScript and Python SDKs. */
class ManifestParityTest {

  @TempDir Path dir;

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  private static JsonNode json(String text) throws Exception {
    return Json.newMapper().readTree(text);
  }

  private static ObjectNode yaml(String text) throws Exception {
    return (ObjectNode) new com.fasterxml.jackson.databind.ObjectMapper(
        new com.fasterxml.jackson.dataformat.yaml.YAMLFactory()).readTree(text);
  }

  @Test
  void appsArePublishedUnlessTheProjectSaysNot() throws Exception {
    Files.createDirectories(dir.resolve("apps/portal"));
    Files.writeString(dir.resolve("apps/portal/index.html"), "<!doctype html><title>Portal</title>");
    Project p = Project.create("apps");
    p.app("Portal").dir("apps/portal");
    p.app("Draft").dir("apps/portal").description("Not live yet").publish(false).deleteMissingFiles(false);
    JsonNode apps = manifest(p).get("apps");
    assertEquals(json("""
        {"logicalId":"Portal","name":"Portal","publish":true,
         "files":[{"path":"index.html","hash":"%s","size":36}]}""".formatted(
            ManifestBuilder.hash(Files.readAllBytes(dir.resolve("apps/portal/index.html"))))), apps.get(0));
    assertFalse(apps.get(0).has("deleteMissingFiles"), "left out: the platform deletes missing files by default");
    assertFalse(apps.at("/1/publish").asBoolean());
    assertFalse(apps.at("/1/deleteMissingFiles").asBoolean());
    assertEquals("Not live yet", apps.at("/1/description").asText());

    // autessa.yaml apps are published by default too.
    JsonNode fromYaml = new ManifestBuilder(dir).build(yaml("""
        project: apps
        apps:
          - logicalId: Portal
            name: Portal
            dir: apps/portal
          - logicalId: Kept
            name: Kept
            dir: apps/portal
            publish: false
        """)).manifest();
    assertTrue(fromYaml.at("/apps/0/publish").asBoolean());
    assertFalse(fromYaml.at("/apps/1/publish").asBoolean());
  }

  @Test
  void resourceDependenciesOrderTheDeploy() throws Exception {
    Files.createDirectories(dir.resolve("tools"));
    Files.writeString(dir.resolve("tools/lookup-order.as"), "return 1;");
    Project p = Project.create("support-desk");
    SecretRef secret = p.secret("CrmToken", "crm-api-token");
    Role support = p.role("SupportTeam").name("Support team").permissions("TABLE_READ");
    Table faq = p.table("Faq").column("question", ColumnType.SHORT_TEXT).column("ownerEmail", ColumnType.SHORT_TEXT)
        .rowLevelSecurity("ownRows", List.of(Table.Operation.READ, Table.Operation.WRITE),
            Map.of("column", "ownerEmail", "equals", "{{principal.email}}"), support);
    Tool lookup = p.tool("LookupOrder").source("tools/lookup-order.as").secrets(secret);
    McpServer mcp = p.mcpServer("Docs").url("https://mcp.example.test").authSecret(secret);
    FirewallPolicy strict = p.firewallPolicy("Strict").set("mode", "ENFORCE");
    Agent agent = p.agent("SupportAgent").instructions("Help.").tools(lookup).knowledge(faq).mcpServer(mcp)
        .firewallPolicy(strict);
    Manager desk = p.manager("Desk").agents(agent);
    p.trigger("OnNewFaq").table(faq).on("ROW_INSERTED").runTool(lookup);
    p.scheduledEvent("Nightly").target(desk).cron("0 2 * * *");
    p.webhook("Inbound").target(agent);
    p.phoneNumber("MainLine").areaCode("206").routeTo(agent);
    p.grant("SupportCanEditFaq").companyRole("Support team").on(faq).level(Grant.Level.EDIT);
    JsonNode deps = manifest(p).get("resourceDependencies");
    // The same edges, in the same order, as the JavaScript SDK writes for this project.
    assertEquals(json("""
        {"Faq":["SupportTeam"],"LookupOrder":["CrmToken"],"Docs":["CrmToken"],
         "SupportAgent":["LookupOrder","Docs","Faq","Strict"],"Desk":["SupportAgent"],"Nightly":["Desk"],
         "Inbound":["SupportAgent"],"MainLine":["SupportAgent"]}"""), deps);
    assertFalse(deps.has("OnNewFaq"), "the deploy applies triggers with their table");
    assertFalse(deps.has("SupportCanEditFaq"), "nor grants");
  }

  @Test
  void dependenciesOfAppsPhonesAndForeignKeys() throws Exception {
    Project p = Project.create("phones");
    SecretRef auth = p.secret("WsAuth", "ws-auth-token");
    p.phoneNumber("Sales").number("+12065550100")
        .routeToExternalAgent(PhoneNumber.externalAgent("wss://agent.example.test/ws", "AUDIO").authSecret(auth));
    assertEquals(json("{\"Sales\":[\"WsAuth\"]}"), manifest(p).get("resourceDependencies"));

    Project fk = Project.create("fk");
    Table requests = fk.table("Requests").column("title", ColumnType.SHORT_TEXT);
    fk.table("Documents").column("request_ref", ColumnType.INTEGER, c -> c.references(requests));
    Agent helper = fk.agent("Helper").instructions("Help.");
    fk.app("Portal").agents(helper).tables(requests)
        .auth(Map.of("mode", "PUBLIC", "publicSlug", "portal")).grants(g -> g.table(requests, "READ"));
    JsonNode m = new ManifestBuilder(dir).build(fk.toManifest()).manifest();
    assertEquals(json("[\"Requests\"]"), m.at("/resourceDependencies/Documents"));
    // An app's agents, tools and tables order the deploy, so they are no longer left out with a warning.
    assertEquals(json("[\"Helper\",\"Requests\"]"), m.at("/resourceDependencies/Portal"));
    assertTrue(fk.deployWarnings().isEmpty(), fk.deployWarnings().toString());

    Project dangling = Project.create("dangling");
    dangling.table("Docs").column("x", ColumnType.INTEGER, c -> c.references("Missing"));
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, dangling::toManifest);
    assertTrue(e.getMessage().contains("not in the project"), e.getMessage());

    Project none = Project.create("none");
    none.table("T").column("a", ColumnType.SHORT_TEXT);
    assertFalse(manifest(none).has("resourceDependencies"));
  }

  @Test
  void aHashedSourceReplacesAPulledSourceHash() throws Exception {
    Files.createDirectories(dir.resolve("types"));
    Files.writeString(dir.resolve("types/order.as"), "type Order = { id: string }");
    String hash = ManifestBuilder.hash(Files.readAllBytes(dir.resolve("types/order.as")));
    String stale = "sha256:" + "0".repeat(64);
    JsonNode m = new ManifestBuilder(dir).build(yaml("""
        project: types
        resources:
          types:
            - logicalId: Order
              source: types/order.as
              sourceHash: %s
            - logicalId: Stored
              sourceHash: %s
        """.formatted(stale, stale))).manifest();
    assertEquals(json("{\"path\":\"types/order.as\",\"hash\":\"%s\"}".formatted(hash)), m.at("/resources/types/0/source"));
    assertFalse(m.at("/resources/types/0").has("sourceHash"));
    // With no source file, the hash names a file the platform already has: it is kept.
    assertEquals(stale, m.at("/resources/types/1/sourceHash").asText());
  }

  @Test
  void tableSchemaAsTheOtherSdksWriteIt() throws Exception {
    Project p = Project.create("support-desk");
    p.table("Faq")
        .column("question", ColumnType.SHORT_TEXT, c -> c.comment("What people ask"))
        .column("answer", ColumnType.LONG_TEXT, c -> c.indexed())
        .column("ownerEmail", ColumnType.SHORT_TEXT, c -> c.masked().sensitive())
        .vectorize("answer").knowledgeBase(true).tags("hr").appendOnly();
    JsonNode schema = manifest(p).at("/resources/tables/0/schema");
    assertEquals(json("""
        {"tableName":"Faq","dbType":"KNOWLEDGE_BASE",
         "columnDefinitions":[
           {"columnName":"question","columnType":"SHORT_TEXT","columnComment":"What people ask"},
           {"columnName":"answer","columnType":"LONG_TEXT","indexed":true,"vectorizeField":true},
           {"columnName":"ownerEmail","columnType":"SHORT_TEXT","masked":true,"sensitive":true}],
         "tags":["hr"],"appendOnly":true}"""), schema);
  }

  @Test
  void columnDefaultsAreThePlatformsTypedValues() throws Exception {
    Project p = Project.create("g");
    p.table("T")
        .column("a", ColumnType.INTEGER, c -> c.defaultValue(3).nullable(false))
        .column("b", ColumnType.FLOAT, c -> c.defaultValue("1.5"))
        .column("c", ColumnType.BOOLEAN, c -> c.defaultValue(true))
        .column("d", ColumnType.MULTI_SELECT, c -> c.options("x", "y").defaultValue(List.of("x")))
        .column("e", ColumnType.SHORT_TEXT, c -> c.defaultValue("new"))
        .column("f", ColumnType.SHORT_TEXT, c -> c.defaultValue(Map.of("columnType", "SHORT_TEXT", "variableValue", "{{x}}")));
    JsonNode cols = manifest(p).at("/resources/tables/0/schema/columnDefinitions");
    assertEquals(json("""
        {"columnName":"a","columnType":"INTEGER","required":true,"defaultValue":{"columnType":"INTEGER","integerValue":3}}""")
        .toString(), cols.get(0).toString(), "integerValue is 64-bit, so compared as text");
    assertEquals(1.5, cols.at("/1/defaultValue/floatValue").asDouble());
    assertTrue(cols.at("/2/defaultValue/booleanValue").asBoolean());
    assertEquals(json("[\"x\"]"), cols.at("/3/defaultValue/multiSelectValue"));
    assertEquals("new", cols.at("/4/defaultValue/textValue").asText());
    assertEquals("{{x}}", cols.at("/5/defaultValue/variableValue").asText(), "a typed value is kept as it is");

    Project bad = Project.create("bad");
    bad.table("T").column("n", ColumnType.INTEGER, c -> c.defaultValue("many"));
    assertThrows(IllegalArgumentException.class, bad::toManifest);
    Project vec = Project.create("bad");
    vec.table("T").column("a", ColumnType.SHORT_TEXT).vectorize("b");
    assertThrows(IllegalArgumentException.class, vec::toManifest);
  }
}
