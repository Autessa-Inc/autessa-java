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

import com.autessa.cdk.harness.ChatSession;
import com.autessa.cdk.harness.Harness;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AgentShorthandTest {

  @Test
  void shorthandWritesTheAgentSettingsToolsAndFirewall() {
    Project p = Project.create("desk");
    Tool lookup = p.tool("lookup").source("tools/lookup.as");
    p.agent("Assistant")
        .instructions("Answer order questions.")
        .model("small")
        .tools(lookup)
        .firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK")))
        .memory(Map.of("enabled", true));
    JsonNode m = p.toManifest();
    JsonNode a = m.at("/resources/agents/0");
    // The platform's own field names: agentInstructions and its model names.
    assertEquals("Answer order questions.", a.at("/agent/agentInstructions").asText());
    assertFalse(a.path("agent").has("instructions"));
    assertEquals("SMALL_INSTRUCTION_FOLLOWING", a.at("/agent/model").asText());
    assertEquals("SIMPLE", a.at("/agent/agentType").asText());
    assertTrue(a.at("/agent/memory/enabled").asBoolean());
    assertEquals("lookup", a.at("/toolRefs/0").asText());
    assertEquals("{\"userInputs\":{\"promptInjection\":\"BLOCK\"}}", a.get("firewall").toString());
    assertFalse(m.has("firewallPolicies"));
    assertEquals("[\"lookup\"]", m.at("/resourceDependencies/Assistant").toString());
  }

  @Test
  void anExplicitPassthroughKeyWins() {
    Project p = Project.create("desk");
    p.agent("A").property("model", "BIG_INSTRUCTION_FOLLOWING").model("small").instructions("short")
        .agent(Map.of("instructions", "long", "temperature", 0.2));
    JsonNode a = p.toManifest().at("/resources/agents/0/agent");
    assertEquals("BIG_INSTRUCTION_FOLLOWING", a.get("model").asText());
    assertEquals("long", a.get("instructions").asText());
    assertFalse(a.has("agentInstructions"), "the older passthrough name still wins over the shorthand");
    assertEquals(0.2, a.get("temperature").asDouble());
  }

  @Test
  void aVariableModel() {
    Project p = Project.create("desk");
    Variable model = p.variable("model").defaultValue("small");
    p.agent("A").model(model.ref());
    assertEquals("{{model}}", p.toManifest().at("/resources/agents/0/agent/model").asText());
  }

  @Test
  void aToolMayComeWithWhatThisAgentMayDoWithIt() throws Exception {
    Project p = Project.create("desk");
    Variable may = p.variable("may").defaultValue("ALLOWED");
    Agent a = p.agent("A").tool(p.tool("Pay"), "WAIT_FOR_APPROVAL").tool(p.tool("Look")).tools(p.tool("Look2")).tool(p.tool("Look3"), may.ref());
    JsonNode entry = p.toManifest().at("/resources/agents/0");
    assertEquals(new ObjectMapper().readTree("[{\"toolId\":\"Pay\",\"permission\":\"WAIT_FOR_APPROVAL\"},{\"toolId\":\"Look\"},"
        + "{\"toolId\":\"Look2\"},{\"toolId\":\"Look3\",\"permission\":\"{{may}}\"}]"), entry.at("/agent/tools"));
    assertEquals("[\"Pay\",\"Look\",\"Look2\",\"Look3\"]", entry.get("toolRefs").toString());
    assertEquals(4, a.toolList().size());
    assertEquals("Agent A: tools[4].permission must be ALLOWED, VERIFY_FIRST, WAIT_FOR_APPROVAL or BLOCKED, not \"NEVER\".",
        assertThrows(IllegalArgumentException.class, () -> a.tool(p.tool("Drop"), "NEVER")).getMessage());
  }

  @Test
  void modelForms() {
    Project p = Project.create("desk");
    assertEquals("BIG_INSTRUCTION_FOLLOWING", p.agent("L").model("large").settings().get("model"));
    assertEquals("BIG_INSTRUCTION_FOLLOWING_REASONING",
        p.agent("N").model("BIG_INSTRUCTION_FOLLOWING_REASONING").settings().get("model"));
    Map<String, Object> slug = p.agent("C").model("acme/orders-7b").settings();
    assertEquals(Map.of("modelId", "acme/orders-7b"), slug.get("customModel"));
    assertFalse(slug.containsKey("model"));
    assertTrue(p.agent("E").settings().isEmpty());
    Table docs = p.table("docs").column("body", ColumnType.LONG_TEXT);
    assertFalse(p.agent("S").instructions("From the docs.").knowledge(docs).settings().containsKey("agentType"),
        "the platform picks SEARCH for an agent bound to a table");
  }

  @Test
  void theOfflineCheckNeverFlagsTheShorthand() {
    Project p = Project.create("desk");
    p.agent("Support").instructions("Help.").model("small");
    p.agent("Older").agent(Map.of("instructions", "Help."));
    ObjectNode input = new ObjectMapper().createObjectNode();
    input.set("manifest", p.toManifest());
    input.putObject("sources");
    try (Harness h = Harness.of(input)) {
      Harness.CheckRun r = h.check(input);
      for (JsonNode f : r.warnings()) {
        assertFalse(f.path("message").asText().contains("Agent"), f.toString());
      }
      assertTrue(r.ok(), r.report());
    }
  }

  @Test
  void eachModelTurnCarriesTheAgentBlockCustomModelVariablesAndTheAppUser() {
    Project p = Project.create("own");
    p.variable("greeting").defaultValue("Hi");
    p.variable("tone").defaultValue("warm");
    p.agent("Own").instructions("Say {{greeting}}.").agent(Map.of(
        "customModel", Map.of("connectionId", "conn_1", "modelId", "acme/orders-7b"),
        "trailingInstructionsTemplate", "Be {{tone}}.",
        "temperature", 0.2));
    ObjectNode input = new ObjectMapper().createObjectNode();
    JsonNode manifest = p.toManifest();
    input.set("manifest", manifest);
    input.putObject("sources");
    input.putObject("variables").put("tone", "brisk");
    input.putArray("stages").add("dev");
    java.util.List<JsonNode> sent = new java.util.ArrayList<>();
    ObjectMapper m = new ObjectMapper();
    try (Harness h = Harness.of(input).modelTurns(req -> {
      sent.add(req);
      return m.createObjectNode().put("status", 200).set("body", m.createObjectNode()
          .put("stopReason", "end_turn").set("message", m.createObjectNode().put("content", "Hi!").putArray("toolCalls")));
    })) {
      var turn = h.chat("Own", ChatSession.Models.AUTESSA, null).appUser("ana@example.test").send("hi");
      assertTrue(turn.ok(), String.valueOf(turn.error()));
    }
    JsonNode body = sent.get(0);
    assertEquals(manifest.at("/resources/agents/0/agent"), body.get("agent"));
    assertEquals("acme/orders-7b", body.at("/agent/customModel/modelId").asText());
    assertEquals("conn_1", body.at("/agent/customModel/connectionId").asText());
    assertEquals("Be {{tone}}.", body.at("/agent/trailingInstructionsTemplate").asText());
    assertFalse(body.path("agent").has("model"));
    assertEquals("Hi", body.at("/variables/greeting").asText());
    assertEquals("brisk", body.at("/variables/tone").asText());
    assertEquals("ana@example.test", body.at("/appUser/email").asText());
  }

  @Test
  void aTurnThatNeedsTheTenantSaysToRunWithAStage() {
    Project p = Project.create("own");
    p.agent("Own").instructions("Hi.");
    ObjectMapper m = new ObjectMapper();
    for (String stage : new String[] {"dev", null}) {
      ObjectNode input = m.createObjectNode();
      input.set("manifest", p.toManifest());
      input.putObject("sources");
      if (stage != null) {
        input.putArray("stages").add(stage);
      }
      try (Harness h = Harness.of(input).modelTurns(req -> m.createObjectNode().put("status", 422)
          .set("body", m.createObjectNode().put("code", "NEEDS_DEPLOYED_AGENT")))) {
        var turn = h.chat("Own", ChatSession.Models.AUTESSA, null).send("hi");
        assertEquals("This agent uses features that run only in Autessa. Run it with --stage "
            + (stage == null ? "<name>" : stage) + " to chat with it in that stage's tenant.", turn.error());
      }
    }
  }

  /** firewall-settings.json has the API spec's firewall settings, with the same values and limits, in the same order. */
  @Test
  void everyFirewallSettingInTheApiSpecIsKnown() throws Exception {
    JsonNode schemas = new ObjectMapper()
        .readTree(java.nio.file.Path.of("..", "openapi", "autessa-openapi.json").toFile()).at("/components/schemas");
    JsonNode known = new ObjectMapper().readTree(getClass().getResourceAsStream("/com/autessa/cdk/firewall-settings.json")).get("settings");
    java.util.List<String> names = java.util.List.of("agentFirewall", "companyFirewallSettings", "authGate", "disclosure", "toolCallChecks");
    assertEquals(names.size(), known.size());
    for (String name : names) {
      JsonNode schema = schemas.get("ManifestV2_" + name);
      assertTrue(schema.path("properties").size() > 0, name);
      // Compared as text: the order is the order the messages list them in.
      assertEquals(bare(schema).toString(), known.get(name).toString(), name);
    }
  }

  /** A setting's schema without descriptions and {@code additionalProperties}: no setting takes others. */
  private static JsonNode bare(JsonNode schema) {
    ObjectNode out = ((ObjectNode) schema).objectNode();
    schema.properties().forEach(e -> {
      if (e.getKey().equals("properties")) {
        ObjectNode properties = out.putObject("properties");
        e.getValue().properties().forEach(p -> properties.set(p.getKey(), bare(p.getValue())));
      } else if (e.getKey().equals("items")) {
        out.set("items", bare(e.getValue()));
      } else if (!e.getKey().equals("description") && !e.getKey().equals("additionalProperties")) {
        out.set(e.getKey(), e.getValue());
      }
    });
    return out;
  }

  @Test
  void badValuesAreRefused() {
    Project p = Project.create("desk");
    Agent a = p.agent("A");
    assertThrows(IllegalArgumentException.class, () -> a.model("not a model"));
    assertThrows(IllegalArgumentException.class, () -> a.model(""));
    assertThrows(IllegalArgumentException.class, () -> a.instructions(" "));
    assertThrows(IllegalArgumentException.class, () -> a.maxIterations(0));
  }
}
