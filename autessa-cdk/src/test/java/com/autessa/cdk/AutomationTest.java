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
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Managers, MCP servers, schedules, webhooks, table triggers and external connectors. */
class AutomationTest {

  @TempDir Path dir;

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  private static JsonNode json(String text) throws Exception {
    return Json.newMapper().readTree(text);
  }

  @Test
  void managerMcpServerScheduleAndWebhook() throws Exception {
    Project p = Project.create("support-desk");
    SecretRef secret = p.secret("CrmToken", "crm-api-token");
    McpServer mcp = p.mcpServer("Docs").url("https://mcp.example.test").authType(McpServer.AuthType.BEARER_TOKEN)
        .authSecret(secret);
    Agent agent = p.agent("SupportAgent").instructions("Help.").mcpServer(mcp);
    Manager desk = p.manager("Desk").agents(agent);
    p.scheduledEvent("Nightly").target(desk).cron("0 2 * * *").timeZone("UTC");
    p.webhook("Inbound").target(agent);
    JsonNode r = manifest(p).get("resources");

    assertEquals(json("""
        [{"logicalId":"Docs","name":"Docs","mcpServerUrl":"https://mcp.example.test","authType":"BEARER_TOKEN",
          "authSecretRef":"CrmToken"}]"""), r.get("mcpServers"));
    assertEquals("Docs", r.at("/agents/0/mcpServerRef").asText());
    // The platform picks the MCP agent type itself for an agent bound to a server.
    assertFalse(r.at("/agents/0/agent").has("agentType"));
    assertEquals(json("""
        [{"logicalId":"Desk","manager":{"name":"Desk","managerType":"SIMPLE","agents":[{"agentId":"SupportAgent"}]},
          "agentRefs":["SupportAgent"]}]"""), r.get("managers"));
    assertEquals(json("""
        [{"logicalId":"Nightly","config":{"cron":"0 2 * * *","timeZone":"UTC"},"targetRef":"Desk"}]"""),
        r.get("scheduledEvents"));
    assertEquals(json("[{\"logicalId\":\"Inbound\",\"config\":{},\"targetRef\":\"SupportAgent\"}]"), r.get("webhooks"));
  }

  @Test
  void managerSettingsAndAppGrants() {
    Project p = Project.create("desk");
    Agent a = p.agent("A").instructions("Help.");
    Manager m = p.manager("M").name("Front desk").instructions("Route it.").property("maxIterations", 5).agents(a);
    p.app("Portal").auth(Map.of("mode", "PUBLIC", "publicSlug", "desk")).grants(g -> g.managers(m));
    JsonNode out = new ManifestBuilder(dir).build(p.toManifest()).manifest();
    assertEquals("Front desk", out.at("/resources/managers/0/manager/name").asText());
    assertEquals("Route it.", out.at("/resources/managers/0/manager/instructions").asText());
    assertEquals(5, out.at("/resources/managers/0/manager/maxIterations").asInt());
    assertEquals("M", out.at("/apps/0/grants/managers/0").asText());
  }

  @Test
  void refusesWhatADeployWould() {
    Project p = Project.create("bad");
    p.manager("Empty");
    assertThrows(IllegalArgumentException.class, p::toManifest);
    Project q = Project.create("bad");
    q.scheduledEvent("NoTarget").cron("0 2 * * *");
    assertThrows(IllegalArgumentException.class, q::toManifest);
    Project s = Project.create("bad");
    s.scheduledEvent("NoSchedule").target(s.tool("t").property("toolConfig", Map.of("toolType", "API_CALL")));
    assertThrows(IllegalArgumentException.class, s::toManifest);
    Project w = Project.create("bad");
    w.webhook("NoTarget");
    assertThrows(IllegalArgumentException.class, w::toManifest);
    assertThrows(IllegalArgumentException.class, () -> Project.create("x").mcpServer("m").url("ftp://x"));
    Project u = Project.create("bad");
    u.mcpServer("NoUrl");
    assertThrows(IllegalArgumentException.class, u::toManifest);
  }

  @Test
  void triggersDeployInTheirTablesSchema() throws Exception {
    Project p = Project.create("trig");
    Table faq = p.table("Faq").column("question", ColumnType.SHORT_TEXT);
    Tool lookup = p.tool("LookupOrder").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
    Agent a = p.agent("A").instructions("Help.");
    Manager mgr = p.manager("M").agents(a);
    p.trigger("OnNewFaq").table(faq).on("ROW_INSERTED").runTool(lookup);
    p.trigger("ToAgent").table(faq).on("row_updated").runAgent(a, Map.of("continueOnError", false)).priority(2);
    p.trigger("ToManager").table(faq).on("ROW_CHANGED")
        .runManager(mgr, Map.of("managerExecutionRequest", Map.of("input", java.util.List.of()))).enabled(false);
    p.trigger("Stamp").table(faq).condition(Map.of("event", "UPDATE", "columns", java.util.List.of("question")))
        .updateDb(Map.of("setColumns", Map.of("question", "x")));
    JsonNode t = manifest(p).at("/resources/tables/0");
    assertEquals(json("[\"OnNewFaq\",\"ToAgent\",\"ToManager\",\"Stamp\"]"), t.get("triggerRefs"));
    JsonNode triggers = t.at("/schema/dbTriggers");
    // The same id the other SDKs give the same logical id, so a project moved between them updates in place.
    assertEquals(json("""
        {"triggerId":"65cc809c-e812-537d-a240-e0614ab5deb9","triggerName":"OnNewFaq","triggerType":"INVOKE_TOOL",
         "condition":{"event":"INSERT"},"enabled":true,
         "invokeToolActionConfig":{"toolExecutionRequest":{"toolId":"LookupOrder"}}}"""), triggers.get(0));
    assertEquals("d67edb1a-789b-53e6-a331-e6e814f807cf", triggers.at("/1/triggerId").asText());
    assertEquals(json("{\"continueOnError\":false,\"agentExecutionRequest\":{\"agentId\":\"A\"}}"),
        triggers.at("/1/invokeAgentActionConfig"));
    assertEquals("UPDATE", triggers.at("/1/condition/event").asText());
    assertEquals(2, triggers.at("/1/priority").asInt());
    assertEquals(json("{\"managerExecutionRequest\":{\"input\":[],\"managerId\":\"M\"}}"),
        triggers.at("/2/invokeManagerActionConfig"));
    assertEquals("ANY", triggers.at("/2/condition/event").asText());
    assertFalse(triggers.at("/2/enabled").asBoolean());
    assertEquals("UPDATE_AUTESSADB", triggers.at("/3/triggerType").asText());
    assertEquals("question", triggers.at("/3/condition/columns/0").asText());
    assertEquals("x", triggers.at("/3/updateDbActionConfig/setColumns/question").asText());
    assertFalse(manifest(p).get("resources").has("triggers"), "triggers are not a resource list of their own");
  }

  @Test
  void triggerNeedsATableAnEventAndOneAction() {
    Project p = Project.create("bad");
    Table t = p.table("T").column("a", ColumnType.SHORT_TEXT);
    Tool tool = p.tool("x").property("toolConfig", Map.of("toolType", "API_CALL"));
    assertThrows(IllegalArgumentException.class, () -> p.trigger("Two").table(t).on("ROW_INSERTED").runTool(tool).runTool(tool));
    Project q = Project.create("bad");
    q.trigger("NoTable").on("ROW_INSERTED").updateDb(Map.of());
    assertThrows(IllegalArgumentException.class, q::toManifest);
    Project r = Project.create("bad");
    r.trigger("NoEvent").table(r.table("T").column("a", ColumnType.SHORT_TEXT)).updateDb(Map.of());
    assertThrows(IllegalArgumentException.class, r::toManifest);
    Project s = Project.create("bad");
    s.trigger("Elsewhere").table(t).on("ROW_INSERTED").updateDb(Map.of());
    assertThrows(IllegalArgumentException.class, s::toManifest);
  }

  @Test
  void toolsNameTheCompanysConnections() throws Exception {
    Project p = Project.create("mail");
    ExternalConnector inbox = p.externalConnector("Inbox").connectorType("gmail").connectorName("Support inbox");
    ExternalConnector crm = p.externalConnector("Crm").connectorType("HUBSPOT");
    p.tool("ReadMail").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of())).connectors(inbox, crm);
    JsonNode m = manifest(p);
    assertEquals(json("""
        [{"logicalId":"Inbox","connectorName":"Support inbox","connectorType":"GMAIL"},
         {"logicalId":"Crm","connectorType":"HUBSPOT"}]"""), m.at("/resources/externalConnectors"));
    assertEquals(json("[\"Inbox\",\"Crm\"]"), m.at("/resources/tools/0/connectorRefs"));
    Project none = Project.create("none");
    none.tool("Plain").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
    assertFalse(manifest(none).at("/resources/tools/0").has("connectorRefs"));

    assertThrows(IllegalArgumentException.class, () -> Project.create("x").externalConnector("c").connectorType("not a type"));
    Project q = Project.create("bad");
    q.externalConnector("NoType");
    assertThrows(IllegalArgumentException.class, q::toManifest);
  }
}
