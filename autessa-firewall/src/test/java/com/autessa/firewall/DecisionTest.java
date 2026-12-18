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

import com.autessa.core.Json;
import com.autessa.core.errors.ApiConnectionException;
import com.autessa.core.errors.AuthException;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.PermissionException;
import com.autessa.core.errors.RateLimitException;
import com.autessa.core.errors.ServerException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.InspectResponse;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** {@link Firewall#decide}, {@link Firewall#failModeApplies} and answers that aren't a verdict. */
class DecisionTest {

  private static final Decision TOOL_BLOCKED =
      new Decision(false, null, null, null, "This can't be done.", false, List.of());
  private static final String OTHERWISE =
      ",\"otherwise\":[{\"type\":\"synthetic_tool_result\",\"text\":\"This can't be done.\"}]";

  private static InspectResponse verdict(String json) {
    try {
      return Json.newMapper().readValue(json, InspectResponse.class);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private static InspectResponse sent(String action, String instructions) {
    return verdict("{\"action\":\"" + action + "\",\"enforced\":true,\"instructions\":" + instructions + "}");
  }

  @Test
  void aBlockedMessageIsRemovedAnsweredAndEndsTheTurn() {
    InspectResponse v = sent("BLOCK", "[{\"type\":\"tombstone\",\"text\":\"[gone]\"},"
        + "{\"type\":\"replace\",\"text\":\"No.\"},{\"type\":\"stop_turn\"}]");
    assertEquals(new Decision(false, null, "No.", "[gone]", null, true, List.of()), Firewall.decide(v, "USER_INPUT"));
  }

  @Test
  void instructionsWinOverTheAction() {
    assertTrue(Firewall.decide(sent("BLOCK", "[{\"type\":\"pass\"}]"), "VOICE").proceed());
    assertFalse(Firewall.decide(sent("ALLOW", "[{\"type\":\"stop_turn\"}]"), null).proceed());
  }

  @Test
  void aHoldWaitsOnlyForWhatTheCallerCanWaitFor() {
    InspectResponse approval = sent("REQUIRE_APPROVAL", "[{\"type\":\"hold\",\"kind\":\"APPROVE\",\"id\":\"h_1\""
        + OTHERWISE + "},{\"type\":\"synthetic_tool_result\",\"text\":\"Waiting.\"}]");
    Decision waits = Firewall.decide(approval, "TOOL_CALL", Decision.Wait.APPROVE);
    assertEquals(new Decision.Hold(Decision.Wait.APPROVE, "h_1"), waits.hold());
    assertEquals("Waiting.", waits.toolResult());
    assertFalse(waits.proceed());
    // The fallback replaces the whole list.
    assertEquals(TOOL_BLOCKED, Firewall.decide(approval, "TOOL_CALL"));
    assertEquals(TOOL_BLOCKED, Firewall.decide(approval, "TOOL_CALL", Decision.Wait.VERIFY));
  }

  @TestFactory
  Stream<DynamicTest> aListThisVersionCannotFollowIsABlock() {
    return Stream.of(
            "[{\"type\":\"pass\"},{\"type\":\"teleport\"}]",
            "[{\"type\":\"hold\",\"kind\":\"VERIFY\",\"otherwise\":[{\"type\":\"teleport\"}]}]",
            "[]",
            "[null]",
            "[{\"type\":\"hold\",\"kind\":\"WAIT_FOR_MOON\"}]",
            "[{\"type\":\"hold\",\"kind\":\"WAIT_FOR_MOON\",\"otherwise\":[{\"type\":\"pass\"}]}]",
            "[{\"type\":\"hold\",\"kind\":\"WAIT_FOR_MOON\",\"otherwise\":[{\"type\":\"hold\",\"kind\":\"VERIFY\"}]}]",
            "[{\"kind\":\"VERIFY\"}]")
        .map(list -> DynamicTest.dynamicTest(list, () -> assertEquals(TOOL_BLOCKED,
            Firewall.decide(sent("ALLOW", list), "TOOL_CALL", Decision.Wait.VERIFY, Decision.Wait.APPROVE))));
  }

  @Test
  void withheldToolsAreLeftOutAndTheTurnGoesOn() {
    InspectResponse v = sent("BLOCK", "[{\"type\":\"withhold_tools\",\"tools\":[\"a/b\"]}]");
    Decision d = Firewall.decide(v, "TOOL_DEFINITIONS");
    assertTrue(d.proceed());
    assertEquals(List.of("a/b"), d.withheldTools());
    assertTrue(Firewall.stops(v, "TOOL_DEFINITIONS"));
    assertTrue(Firewall.shouldWithhold(v, "a", "b"));
    assertFalse(Firewall.shouldWithhold(v, "a", "c"));
    // Told to withhold, but not which: use none.
    InspectResponse none = sent("BLOCK", "[{\"type\":\"withhold_tools\",\"tools\":[]}]");
    assertFalse(Firewall.decide(none, "TOOL_DEFINITIONS").proceed());
    assertTrue(Firewall.shouldWithhold(none, "a", "c"));
  }

  @Test
  void withoutInstructionsTheActionTableDecides() {
    Decision d = Firewall.decide(verdict("{\"action\":\"BLOCK\",\"safeReply\":\"Policy reply.\"}"), "USER_INPUT");
    assertEquals(new Decision(false, null, "Policy reply.", "[message removed by policy]", null, true, List.of()), d);
    InspectResponse challenge = verdict("{\"action\":\"CHALLENGE\",\"challenge\":{\"challengeId\":\"ch\"}}");
    assertEquals(new Decision.Hold(Decision.Wait.VERIFY, "ch"),
        Firewall.decide(challenge, "tool_call", Decision.Wait.VERIFY).hold());
    assertEquals("Result removed by policy.",
        Firewall.decide(challenge, "TOOL_RESULT", Decision.Wait.VERIFY).toolResult());
    assertEquals(new Decision.Hold(Decision.Wait.APPROVE, "ap"), Firewall.decide(
        verdict("{\"action\":\"REQUIRE_APPROVAL\",\"eventId\":\"ap\"}"), "TOOL_CALL", Decision.Wait.APPROVE).hold());
    assertTrue(Firewall.decide(verdict("{\"action\":\"BLOCK\",\"enforced\":false}"), "TOOL_CALL").proceed());
  }

  @Test
  void theFailSettingAppliesOnlyWhenAutessaCantBeReachedOrFails() {
    assertTrue(Firewall.failModeApplies(new ApiConnectionException("x", null)));
    assertTrue(Firewall.failModeApplies(new ServerException(500, "SERVER_ERROR", "x", null, null, null)));
    assertTrue(
        Firewall.failModeApplies(new RateLimitException(429, "SESSION_RATE_LIMITED", "x", null, null, null, null)));
    assertTrue(Firewall.failModeApplies(new TimeoutException()));
    assertFalse(Firewall.failModeApplies(new ServerException(503, "SESSION_CHECK_UNAVAILABLE", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new PermissionException(403, "SESSION_INVALID", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(Firewall.badResponse("x")));
    assertFalse(Firewall.failModeApplies(new AuthException(401, "UNAUTHORIZED", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new AutessaException(0, "SESSION_SECRET_INVALID", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new IllegalStateException("x")));
  }

  @TestFactory
  Stream<DynamicTest> anAnswerThatIsNotAVerdictThrows() {
    return Stream.of("", "{}", "null", "[\"ALLOW\"]", "<html>ALLOW</html>", "{not json",
            "{\"enforced\":true,\"reasons\":[]}", "{\"action\":\"\"}",
            "{\"action\":\"ALLOW\",\"errors\":[\"upstream failed\"]}",
            "{\"action\":\"ALLOW\",\"findings\":\"do-not-leak\"}")
        .map(body -> DynamicTest.dynamicTest("body " + body, () -> {
          try (MockAutessaServer server = MockAutessaServer.start()) {
            server.on("POST", "/clients/aaf/inspect", Response.ok(body));
            Firewall firewall = new Firewall(server.client(), null, null);
            AutessaException e =
                assertThrows(AutessaException.class, () -> firewall.checkInput("aafs1.test.signed.1.sig", "hello"));
            assertEquals("BAD_RESPONSE", e.getCode());
            assertFalse(Firewall.failModeApplies(e));
            assertFalse(e.getMessage().contains("do-not-leak"));
          }
        }));
  }
}
