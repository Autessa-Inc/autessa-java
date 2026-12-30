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
import com.autessa.generated.model.FirewallToolDefinition;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * What the helpers say about every action at every phase, for a verdict without {@code instructions}, through the real
 * {@code check*} call against a mock server.
 */
class FirewallDecisionTableTest {

  private static final List<String> PHASES =
      List.of("USER_INPUT", "TOOL_CALL", "TOOL_RESULT", "FINAL_RESPONSE", "TOOL_DEFINITIONS", "VOICE");
  private static final List<String> ACTIONS =
      List.of("ALLOW", "MONITOR", "REDACT", "VERIFY_FIRST", "WAIT_FOR_APPROVAL", "BLOCK", "SOMETHING_NEW", "FLAG", "CHALLENGE");
  private static final List<FirewallToolDefinition> TOOLS = List.of(
      Firewall.toolDefinition("crm", "lookup", "Look up a customer", Map.of("type", "object")),
      Firewall.toolDefinition("crm", "export", "Export every record", Map.of("type", "object")));

  @TestFactory
  Stream<DynamicTest> enforcedOnlyAllowAndMonitorGoOnExceptForAVoice() {
    return PHASES.stream().flatMap(phase -> ACTIONS.stream().map(action -> DynamicTest.dynamicTest(phase + " " + action, () -> {
      boolean stops = !Set.of("ALLOW", "MONITOR").contains(action) && !phase.equals("VOICE");
      InspectResult r = check(phase, "{\"action\":\"" + action + "\",\"enforced\":true}");
      assertEquals(stops, r.stops());
      assertEquals(stops, Firewall.stops(r));
      if (phase.equals("TOOL_DEFINITIONS")) {
        assertEquals(stops ? Set.of("lookup", "export") : Set.of(), Firewall.withheldToolNames(r, TOOLS));
      }
    })));
  }

  @TestFactory
  Stream<DynamicTest> recordedOnlyEveryActionThisVersionKnowsGoesOn() {
    return PHASES.stream().flatMap(phase -> ACTIONS.subList(0, 7).stream().map(action ->
        DynamicTest.dynamicTest(phase + " " + action, () -> {
          InspectResult r = check(phase, "{\"action\":\"" + action + "\",\"enforced\":false,\"withheldTools\":[\"crm/export\"]}");
          assertEquals(action.equals("SOMETHING_NEW") && !phase.equals("VOICE"), r.stops());
        })));
  }

  private static InspectResult check(String phase, String verdict) {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/aaf/inspect", verdict);
      Firewall firewall = new Firewall(server.client()).withFirewallId("fw_test");
      InspectResult r = call(firewall, phase);
      assertEquals(phase, server.last().json().get("phase").asText(), "the check sent its own phase");
      return r;
    }
  }

  private static InspectResult call(Firewall firewall, String phase) {
    String session = "aafs1.test.signed.1.sig";
    return switch (phase) {
      case "USER_INPUT" -> firewall.checkInput(session, "Hello");
      case "TOOL_CALL" -> firewall.checkToolCall(session, "refund", Map.of("amount", 50));
      case "TOOL_RESULT" -> firewall.checkToolResult(session, "refund", Map.of("ok", true));
      case "FINAL_RESPONSE" -> firewall.checkOutput(session, "Card 4111111111111111");
      case "TOOL_DEFINITIONS" -> firewall.checkToolDefinitions(session, TOOLS);
      case "VOICE" -> firewall.checkVoice(session, new byte[] {1, 2, 3});
      default -> throw new IllegalArgumentException(phase);
    };
  }
}
