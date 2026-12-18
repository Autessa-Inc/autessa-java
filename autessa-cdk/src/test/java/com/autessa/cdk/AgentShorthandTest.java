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
        .firewall(Map.of("mode", "ENFORCE"))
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
    JsonNode fw = m.at("/firewallPolicies/0");
    assertEquals("Assistant-firewall", fw.get("logicalId").asText());
    assertEquals("Assistant", fw.get("agent").asText());
    assertEquals("ENFORCE", fw.at("/setting/mode").asText());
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
  void aSharedPolicyAndAVariableModel() {
    Project p = Project.create("desk");
    Variable model = p.variable("model").defaultValue("small");
    FirewallPolicy strict = p.firewallPolicy("strict").set("mode", "MONITOR");
    p.agent("A").model(model.ref()).firewall(strict);
    JsonNode m = p.toManifest();
    assertEquals("{{model}}", m.at("/resources/agents/0/agent/model").asText());
    assertEquals("strict", m.at("/firewallPolicies/0/logicalId").asText());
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

  /** A firewall setting Autessa does not know is refused at build, not at deploy. */
  @Test
  void unknownFirewallSettingIsRefusedAtBuildNotAtDeploy() {
    Project p = Project.create("x");
    String msg = assertThrows(IllegalArgumentException.class,
        () -> p.firewallPolicy("bad").set("mode", "ENFORCE").set("blockPromptInjection", true)).getMessage();
    assertTrue(msg.matches("(?s).*\"blockPromptInjection\" isn't a firewall setting.*injectionThreshold.*"), msg);
    assertTrue(assertThrows(IllegalArgumentException.class,
        () -> p.agent("D").firewall(Map.of("mode", "MONITOR", "blockPromptInjection", true)))
        .getMessage().contains("isn't a firewall setting"));
    FirewallPolicy ok = p.firewallPolicy("good").policy(Map.of(
        "mode", "ENFORCE",
        "injectionThreshold", 0.7,
        "rules", java.util.List.of(Map.of("id", "block-injection",
            "conditions", java.util.List.of(Map.of("field", "injection.score", "op", "gte", "value", 0.7)),
            "action", "BLOCK"))));
    assertEquals("good", ok.name());
  }

  @Test
  void everyFirewallSettingInTheApiSpecIsKnown() throws Exception {
    java.util.Set<String> settings = new java.util.TreeSet<>();
    new com.fasterxml.jackson.databind.ObjectMapper()
        .readTree(java.nio.file.Path.of("..", "openapi", "autessa-openapi.json").toFile())
        .at("/components/schemas/FirewallPolicy/properties").fieldNames().forEachRemaining(settings::add);
    // Both hold ids that mean nothing in another company, so a deploy leaves them out.
    settings.removeAll(java.util.List.of("eventsTableId", "tools"));
    assertEquals(settings, new java.util.TreeSet<>(FirewallPolicy.FIREWALL_POLICY_SETTINGS));
  }

  @Test
  void badValuesAreRefused() {
    Project p = Project.create("desk");
    Agent a = p.agent("A");
    assertThrows(IllegalArgumentException.class, () -> a.model("not a model"));
    assertThrows(IllegalArgumentException.class, () -> a.model(""));
    assertThrows(IllegalArgumentException.class, () -> a.instructions(" "));
    assertThrows(IllegalArgumentException.class, () -> a.maxIterations(0));
    p.tool("A-firewall").source("tools/x.as");
    a.firewall(Map.of("mode", "ENFORCE"));
    assertThrows(IllegalArgumentException.class, p::toManifest);
  }
}
