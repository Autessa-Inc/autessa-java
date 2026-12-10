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

package com.autessa.firewall;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.autessa.core.testing.MockAutessaServer;
import com.autessa.generated.model.ToolDefinitionDto;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Decision x phase table for the core SDK: what {@link Firewall#stops} and the other decision helpers say
 * for each inspect response, at each phase, through the real {@code check*} call against a mock server.
 */
class FirewallDecisionTableTest {

  // T0 baseline (AAF fix plan). Records today's behaviour, including known defects. A PR that changes a row
  // lists it and names the plan item that meant to change it.
  //
  // Columns: phase, action, enforced, outcome, helpers.
  //   outcome: STOPS:stops() when Firewall.stops(..) / InspectResult.stops() is true, else PROCEEDS.
  //   helpers: the helpers that answer true / non-empty, in this order: blocked, needsChallenge,
  //            needsApproval, isDuress, redacted (redactedText != null), withheld=<withheldToolNames>,
  //            shouldWithhold(export). The last two are only read on TOOL_DEFINITIONS rows, with the tools
  //            crm/lookup and crm/export. "-" means none.
  //   An optional sixth column is extra JSON merged into the response (redactedText, billingStop, withheldTools).
  private static final List<Row> TABLE = List.of(
      // ---- USER_INPUT
      row("USER_INPUT", "ALLOW", true, "PROCEEDS", "-"),
      row("USER_INPUT", "ALLOW", false, "PROCEEDS", "-"),
      row("USER_INPUT", "FLAG", true, "PROCEEDS", "-"),
      row("USER_INPUT", "FLAG", false, "PROCEEDS", "-"),
      row("USER_INPUT", "CHALLENGE", true, "STOPS:stops()", "needsChallenge"),
      row("USER_INPUT", "CHALLENGE", false, "PROCEEDS", "-"),
      row("USER_INPUT", "REQUIRE_APPROVAL", true, "STOPS:stops()", "needsApproval"),
      row("USER_INPUT", "REQUIRE_APPROVAL", false, "PROCEEDS", "-"),
      row("USER_INPUT", "BLOCK", true, "STOPS:stops()", "blocked"),
      row("USER_INPUT", "BLOCK", false, "PROCEEDS", "-"),
      row("USER_INPUT", "DURESS", true, "PROCEEDS", "isDuress"), // review: DURESS proceeds (stops() is false)
      row("USER_INPUT", "DURESS", false, "PROCEEDS", "isDuress"), // isDuress ignores enforced
      row("USER_INPUT", "SOMETHING_NEW", true, "PROCEEDS", "-"),
      row("USER_INPUT", "ALLOW", true, "PROCEEDS", "-", "\"billingStop\":{\"reason\":\"OUT_OF_POINTS\",\"message\":\"Out of points\"}"), // review: billingStop is read by no SDK
      // ---- TOOL_CALL
      row("TOOL_CALL", "ALLOW", true, "PROCEEDS", "-"),
      row("TOOL_CALL", "ALLOW", false, "PROCEEDS", "-"),
      row("TOOL_CALL", "FLAG", true, "PROCEEDS", "-"),
      row("TOOL_CALL", "FLAG", false, "PROCEEDS", "-"),
      row("TOOL_CALL", "CHALLENGE", true, "STOPS:stops()", "needsChallenge"),
      row("TOOL_CALL", "CHALLENGE", false, "PROCEEDS", "-"),
      row("TOOL_CALL", "REQUIRE_APPROVAL", true, "STOPS:stops()", "needsApproval"),
      row("TOOL_CALL", "REQUIRE_APPROVAL", false, "PROCEEDS", "-"),
      row("TOOL_CALL", "BLOCK", true, "STOPS:stops()", "blocked"),
      row("TOOL_CALL", "BLOCK", false, "PROCEEDS", "-"),
      row("TOOL_CALL", "DURESS", true, "STOPS:stops()", "isDuress"), // duress stops the tool
      row("TOOL_CALL", "DURESS", false, "PROCEEDS", "isDuress"),
      row("TOOL_CALL", "SOMETHING_NEW", true, "PROCEEDS", "-"),
      // ---- TOOL_RESULT
      row("TOOL_RESULT", "ALLOW", true, "PROCEEDS", "-"),
      row("TOOL_RESULT", "ALLOW", false, "PROCEEDS", "-"),
      row("TOOL_RESULT", "FLAG", true, "PROCEEDS", "-"),
      row("TOOL_RESULT", "FLAG", false, "PROCEEDS", "-"),
      row("TOOL_RESULT", "CHALLENGE", true, "STOPS:stops()", "needsChallenge"),
      row("TOOL_RESULT", "CHALLENGE", false, "PROCEEDS", "-"),
      row("TOOL_RESULT", "REQUIRE_APPROVAL", true, "STOPS:stops()", "needsApproval"),
      row("TOOL_RESULT", "REQUIRE_APPROVAL", false, "PROCEEDS", "-"),
      row("TOOL_RESULT", "BLOCK", true, "STOPS:stops()", "blocked"),
      row("TOOL_RESULT", "BLOCK", false, "PROCEEDS", "-"),
      row("TOOL_RESULT", "DURESS", true, "STOPS:stops()", "isDuress"), // duress withholds the tool's result
      row("TOOL_RESULT", "DURESS", false, "PROCEEDS", "isDuress"),
      row("TOOL_RESULT", "SOMETHING_NEW", true, "PROCEEDS", "-"),
      // ---- FINAL_RESPONSE
      row("FINAL_RESPONSE", "ALLOW", true, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "ALLOW", false, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "FLAG", true, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "FLAG", false, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "CHALLENGE", true, "STOPS:stops()", "needsChallenge"),
      row("FINAL_RESPONSE", "CHALLENGE", false, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "REQUIRE_APPROVAL", true, "STOPS:stops()", "needsApproval"),
      row("FINAL_RESPONSE", "REQUIRE_APPROVAL", false, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "BLOCK", true, "STOPS:stops()", "blocked"),
      row("FINAL_RESPONSE", "BLOCK", false, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "DURESS", true, "PROCEEDS", "isDuress"), // review: DURESS proceeds
      row("FINAL_RESPONSE", "DURESS", false, "PROCEEDS", "isDuress"),
      row("FINAL_RESPONSE", "SOMETHING_NEW", true, "PROCEEDS", "-"),
      row("FINAL_RESPONSE", "ALLOW", true, "PROCEEDS", "redacted", "\"redactedText\":\"Card [CREDIT_CARD]\""),
      // redactedText(..) returns the masked text in monitor mode too; its javadoc says not to substitute it then.
      row("FINAL_RESPONSE", "ALLOW", false, "PROCEEDS", "redacted", "\"redactedText\":\"Card [CREDIT_CARD]\""),
      // ---- TOOL_DEFINITIONS (no findings, no withheldTools unless the row adds them)
      row("TOOL_DEFINITIONS", "ALLOW", true, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "ALLOW", false, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "FLAG", true, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "FLAG", false, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "CHALLENGE", true, "STOPS:stops()", "needsChallenge withheld=lookup,export"),
      row("TOOL_DEFINITIONS", "CHALLENGE", false, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "REQUIRE_APPROVAL", true, "STOPS:stops()", "needsApproval withheld=lookup,export"),
      row("TOOL_DEFINITIONS", "REQUIRE_APPROVAL", false, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "BLOCK", true, "STOPS:stops()", "blocked withheld=lookup,export"),
      row("TOOL_DEFINITIONS", "BLOCK", false, "PROCEEDS", "-"),
      row("TOOL_DEFINITIONS", "DURESS", true, "PROCEEDS", "isDuress"), // review: DURESS proceeds
      row("TOOL_DEFINITIONS", "DURESS", false, "PROCEEDS", "isDuress"),
      row("TOOL_DEFINITIONS", "SOMETHING_NEW", true, "PROCEEDS", "-"),
      // Withholding one tool: the verdict proceeds overall, the one named tool is withheld (enforced only).
      row("TOOL_DEFINITIONS", "FLAG", true, "PROCEEDS", "withheld=export shouldWithhold(export)", "\"withheldTools\":[\"crm/export\"]"),
      row("TOOL_DEFINITIONS", "FLAG", false, "PROCEEDS", "-", "\"withheldTools\":[\"crm/export\"]"),
      // ---- VOICE
      row("VOICE", "ALLOW", true, "PROCEEDS", "-"),
      row("VOICE", "ALLOW", false, "PROCEEDS", "-"),
      row("VOICE", "FLAG", true, "PROCEEDS", "-"),
      row("VOICE", "FLAG", false, "PROCEEDS", "-"),
      row("VOICE", "CHALLENGE", true, "STOPS:stops()", "needsChallenge"),
      row("VOICE", "CHALLENGE", false, "PROCEEDS", "-"),
      row("VOICE", "REQUIRE_APPROVAL", true, "STOPS:stops()", "needsApproval"),
      row("VOICE", "REQUIRE_APPROVAL", false, "PROCEEDS", "-"),
      row("VOICE", "BLOCK", true, "STOPS:stops()", "blocked"),
      row("VOICE", "BLOCK", false, "PROCEEDS", "-"),
      row("VOICE", "DURESS", true, "PROCEEDS", "isDuress"), // review: DURESS proceeds
      row("VOICE", "DURESS", false, "PROCEEDS", "isDuress"),
      row("VOICE", "SOMETHING_NEW", true, "PROCEEDS", "-"));

  private static final List<ToolDefinitionDto> TOOLS = List.of(
      Firewall.toolDefinition("crm", "lookup", "Look up a customer", Map.of("type", "object")),
      Firewall.toolDefinition("crm", "export", "Export every record", Map.of("type", "object")));

  @TestFactory
  Stream<DynamicTest> decisionByPhase() {
    return TABLE.stream().map(row -> DynamicTest.dynamicTest(row.toString(), () -> check(row)));
  }

  private static void check(Row row) {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      String json = "{\"action\":\"" + row.action + "\",\"enforced\":" + row.enforced
          + (row.extra == null ? "" : "," + row.extra) + "}";
      server.onJson("POST", "/clients/aaf/inspect", json);
      Firewall firewall = new Firewall(server.client());
      InspectResult r = call(firewall, row.phase);
      assertEquals(row.phase, server.last().json().get("phase").asText(), "the check sent its own phase");

      String outcome = r.stops() ? "STOPS:stops()" : "PROCEEDS";
      assertEquals(r.stops(), Firewall.stops(r), "InspectResult.stops() and Firewall.stops agree");

      List<String> helpers = new ArrayList<>();
      if (Firewall.blocked(r)) helpers.add("blocked");
      if (Firewall.needsChallenge(r)) helpers.add("needsChallenge");
      if (Firewall.needsApproval(r)) helpers.add("needsApproval");
      if (Firewall.isDuress(r)) helpers.add("isDuress");
      if (Firewall.redactedText(r) != null) helpers.add("redacted");
      if (row.phase.equals("TOOL_DEFINITIONS")) {
        var withheld = Firewall.withheldToolNames(r, TOOLS);
        if (!withheld.isEmpty()) helpers.add("withheld=" + String.join(",", withheld));
        if (Firewall.shouldWithhold(r, "crm", "export")) helpers.add("shouldWithhold(export)");
      }
      String observed = helpers.isEmpty() ? "-" : String.join(" ", helpers);

      assertEquals(row.outcome + " | " + row.helpers, outcome + " | " + observed, row.toString());
    }
  }

  private static InspectResult call(Firewall firewall, String phase) {
    return switch (phase) {
      case "USER_INPUT" -> firewall.checkInput("t0", "Hello");
      case "TOOL_CALL" -> firewall.checkToolCall("t0", "refund", Map.of("amount", 50));
      case "TOOL_RESULT" -> firewall.checkToolResult("t0", "refund", Map.of("ok", true));
      case "FINAL_RESPONSE" -> firewall.checkOutput("t0", "Card 4111111111111111");
      case "TOOL_DEFINITIONS" -> firewall.checkToolDefinitions("t0", TOOLS);
      case "VOICE" -> firewall.checkVoice("t0", new byte[] {1, 2, 3});
      default -> throw new IllegalArgumentException(phase);
    };
  }

  private static Row row(String phase, String action, boolean enforced, String outcome, String helpers) {
    return new Row(phase, action, enforced, outcome, helpers, null);
  }

  private static Row row(String phase, String action, boolean enforced, String outcome, String helpers, String extra) {
    return new Row(phase, action, enforced, outcome, helpers, extra);
  }

  private record Row(String phase, String action, boolean enforced, String outcome, String helpers, String extra) {
    @Override
    public String toString() {
      return phase + " " + action + " enforced=" + enforced + (extra == null ? "" : " {" + extra + "}");
    }
  }
}
