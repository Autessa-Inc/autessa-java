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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.testing.Scenarios;
import com.autessa.generated.model.InspectRequest;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** A step that was held stays held when Autessa can't be reached. */
class HeldStepsTest {

  private final HeldSteps held = new HeldSteps();

  private static HeldSteps.Step step(String conversation, String tool, Object args) {
    return HeldSteps.Step.of(body("TOOL_CALL", "ana", "s", tool, args), conversation);
  }

  private static JsonNode body(String phase, String subject, String server, String tool, Object args) {
    return Trees.of(Map.of("phase", phase, "firewallId", "fw_1", "subjectId", subject, "toolServer", server, "toolName", tool,
        "args", args));
  }

  @Test
  void isOneCall() {
    held.hold(step("c-1", "refund", Map.of("a", 1, "b", 2)));
    assertTrue(held.has(step("c-1", "refund", Map.of("b", 2, "a", 1))));
    Map<String, Integer> same = Map.of("a", 1, "b", 2);
    for (HeldSteps.Step other : List.of(step("c-2", "refund", same), step("c-1", "refunds", same),
        step("c-1", "refund", Map.of("a", 1)),
        HeldSteps.Step.of(body("TOOL_RESULT", "ana", "s", "refund", same), "c-1"),
        HeldSteps.Step.of(body("TOOL_CALL", "ben", "s", "refund", same), "c-1"),
        HeldSteps.Step.of(body("TOOL_CALL", "ana", "t", "refund", same), "c-1"))) {
      assertFalse(held.has(other));
    }
    held.release(step("c-1", "refund", same));
    assertFalse(held.has(step("c-1", "refund", same)));
    assertEquals(null, HeldSteps.Step.of(Trees.of(Map.of("phase", "USER_INPUT", "text", "hi")), "c-1"));
  }

  @Test
  void takesLittleMemory() {
    String big = "x".repeat(HeldSteps.MAX_CHARS / 4);
    for (int n = 0; n < 5; n++) {
      held.hold(step("c-1", "refund", Map.of("n", n, "long", big)));
    }
    // Too many to remember one by one: every step of that conversation counts as held.
    assertTrue(held.has(step("c-1", "another", Map.of())));
    held.release(step("c-1", "refund", Map.of("n", 1, "long", big)));
    assertTrue(held.has(step("c-1", "refund", Map.of("n", 1, "long", big))));
    assertFalse(held.has(step("c-2", "refund", Map.of())));
    for (int n = 0; n < HeldSteps.MAX_CONVERSATIONS; n++) {
      held.hold(step("chat-" + n, "refund", Map.of()));
    }
    assertFalse(held.has(step("c-1", "refund", Map.of())), "the least recently used goes first");
    assertTrue(held.has(step("chat-0", "refund", Map.of())));
  }

  @Test
  void noFailSettingCountsForItWhoeverChecksIt() {
    try (Scenarios.Server server = new Scenarios.Server()) {
      Firewall firewall = new Firewall(server.http.clientBuilder().maxAttempts(1).build(), null, null).withFirewallId("fw_test");
      InspectRequest ana = new InspectRequest().subjectId("ana");
      server.then("VERIFY_FIRST", "DOWN", "DOWN");
      firewall.checkToolCall("support-chat-42", "refund", Map.of("amount", 1), ana);
      AutessaException same = assertThrows(AutessaException.class,
          () -> firewall.checkToolCall("support-chat-42", "refund", Map.of("amount", 1), ana));
      assertEquals(Firewall.STEP_STILL_HELD, same.getCode());
      assertFalse(Firewall.failModeApplies(same));
      AutessaException other = assertThrows(AutessaException.class,
          () -> firewall.checkToolCall("support-chat-42", "refund", Map.of("amount", 2), ana));
      assertTrue(Firewall.failModeApplies(other));
    }
  }
}
