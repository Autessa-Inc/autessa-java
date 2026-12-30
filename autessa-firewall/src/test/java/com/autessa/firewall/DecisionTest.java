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
import static org.junit.jupiter.api.Assertions.assertNull;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** {@link Firewall#decide}, {@link Firewall#failModeApplies} and answers that aren't a verdict. */
class DecisionTest {

  private static final Decision TOOL_BLOCKED =
      new Decision(false, null, null, null, null, "This can't be done.", false, List.of());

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
    assertEquals(new Decision(false, null, null, "No.", "[gone]", null, true, List.of()),
        Firewall.decide(v, "USER_INPUT"));
  }

  @Test
  void aHoldWaitsOnlyForWhatTheCallerCanDo() {
    InspectResponse approval = sent("WAIT_FOR_APPROVAL", "[{\"type\":\"hold\",\"kind\":\"APPROVE\",\"id\":\"h_1\","
        + "\"otherwise\":[{\"type\":\"synthetic_tool_result\",\"text\":\"This can't be done.\"}]},"
        + "{\"type\":\"synthetic_tool_result\",\"text\":\"Waiting.\"}]");
    Decision waits = Firewall.decide(approval, "TOOL_CALL", Decision.Can.APPROVE);
    assertEquals(new Decision.Hold(Decision.Wait.APPROVE, "h_1"), waits.hold());
    assertEquals("Waiting.", waits.toolResult());
    assertFalse(waits.proceed());
    // The fallback replaces the whole list.
    assertEquals(TOOL_BLOCKED, Firewall.decide(approval, "TOOL_CALL"));
    assertEquals(TOOL_BLOCKED, Firewall.decide(approval, "TOOL_CALL", Decision.Can.VERIFY, Decision.Can.CHANGE_ARGS));
  }

  @TestFactory
  Stream<DynamicTest> aListThisVersionCannotFollowIsABlock() {
    return Stream.of(
            "[{\"type\":\"pass\"},{\"type\":\"teleport\"}]",
            "[{\"type\":\"hold\",\"kind\":\"VERIFY\",\"id\":\"c\",\"otherwise\":[{\"type\":\"teleport\"}]}]",
            "[]",
            "[null]",
            "[{\"type\":\"hold\",\"id\":\"c\",\"kind\":\"WAIT_FOR_MOON\"}]",
            "[{\"type\":\"hold\",\"id\":\"c\"}]",
            "[{\"type\":\"hold\",\"kind\":\"VERIFY\",\"id\":\"  \"}]",
            "[{\"type\":\"replace\",\"text\":\"No.\"}]",
            "[{\"kind\":\"VERIFY\"}]")
        .map(list -> DynamicTest.dynamicTest(list, () -> assertEquals(TOOL_BLOCKED,
            Firewall.decide(sent("ALLOW", list), "TOOL_CALL", Decision.Can.values()))));
  }

  @Test
  void changedArgumentsAreAllOfThemAndCanBeNull() {
    InspectResponse v = sent("REDACT", "[{\"type\":\"replace\",\"args\":{\"note\":\"[REDACTED]\",\"cc\":null,"
        + "\"deep\":{\"x\":null}}},{\"type\":\"synthetic_tool_result\",\"text\":\"No.\"}]");
    Decision d = Firewall.decide(v, "TOOL_CALL", Decision.Can.CHANGE_ARGS);
    assertTrue(d.proceed());
    assertEquals("{note=[REDACTED], cc=null, deep={x=null}}", d.args().toString());
    assertThrows(UnsupportedOperationException.class, () -> d.args().clear());
    Decision without = Firewall.decide(v, "TOOL_CALL", Decision.Can.VERIFY);
    assertEquals("No.", without.toolResult());
    assertNull(without.args());
    assertTrue(Firewall.stops(v, "TOOL_CALL"));
    assertFalse(Firewall.decide(v, "FINAL_RESPONSE", Decision.Can.values()).proceed());
    assertFalse(Firewall.decide(v, null, Decision.Can.values()).proceed(), "without a phase it can't be a call");
  }

  @Test
  void withheldToolsAreLeftOutAndTheTurnGoesOn() {
    var tools = List.of(Firewall.toolDefinition("a", "b", null, null), Firewall.toolDefinition("a", "c", null, null));
    InspectResponse v = sent("BLOCK", "[{\"type\":\"withhold_tools\",\"tools\":[\"a/b\"]}]");
    Decision d = Firewall.decide(v, "TOOL_DEFINITIONS");
    assertTrue(d.proceed());
    assertEquals(List.of("a/b"), d.withheldTools());
    assertTrue(Firewall.stops(v, "TOOL_DEFINITIONS"));
    assertEquals(java.util.Set.of("b"), Firewall.withheldToolNames(v, tools));
    assertEquals(java.util.Set.of("b"), Firewall.withheldToolNames(v, List.of()));
    // Told to withhold, but not which: use none.
    InspectResponse none = sent("BLOCK", "[{\"type\":\"withhold_tools\",\"tools\":[]}]");
    assertFalse(Firewall.decide(none, "TOOL_DEFINITIONS").proceed());
    assertEquals(java.util.Set.of("b", "c"), Firewall.withheldToolNames(none, tools));
  }

  @Test
  void onlyARealFalseMeansThatItIsOnlyRecorded() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      Firewall firewall = new Firewall(server.client(), null, null).withFirewallId("fw_test");
      for (String enforced : List.of("\"false\"", "0", "null", "[]")) {
        server.on("POST", "/clients/aaf/inspect", Response.ok("{\"action\":\"BLOCK\",\"enforced\":" + enforced + "}"));
        assertTrue(firewall.checkInput("aafs1.test.signed.1.sig", "hello").stops(), enforced);
      }
    }
  }

  @Test
  void theFailSettingAppliesOnlyWhenAutessaCantBeReachedOrFails() {
    assertTrue(Firewall.failModeApplies(new ApiConnectionException("x", null)));
    assertTrue(Firewall.failModeApplies(new ServerException(500, "SERVER_ERROR", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new AutessaException(408, "TIMEOUT", "x", null, null, null)));
    for (String tooMany : List.of("RATE_LIMITED", "SESSION_RATE_LIMITED")) {
      assertFalse(Firewall.failModeApplies(new RateLimitException(429, tooMany, "x", null, null, null, null)));
    }
    assertTrue(Firewall.failModeApplies(new TimeoutException()));
    assertFalse(Firewall.failModeApplies(new ServerException(503, "SESSION_CHECK_UNAVAILABLE", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new PermissionException(403, "SESSION_INVALID", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(Firewall.badResponse("x")));
    assertFalse(Firewall.failModeApplies(Asking.stillHeld(new ServerException(503, "X", "x", null, null, null))));
    assertFalse(Firewall.failModeApplies(new AuthException(401, "UNAUTHORIZED", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new AutessaException(402, "BUDGET", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new AutessaException(0, "SESSION_SECRET_INVALID", "x", null, null, null)));
    assertFalse(Firewall.failModeApplies(new IllegalStateException("x")));
  }

  @TestFactory
  Stream<DynamicTest> anAnswerThatIsNotAVerdictThrows() {
    return Stream.of("", "{}", "null", "[\"ALLOW\"]", "\"ALLOW\"", "<html>ALLOW</html>", "{not json",
            "{\"action\":\"ALLOW\"} do-not-leak", "{\"action\":\"BLOCK\",\"action\":\"ALLOW\"}",
            "{\"enforced\":true,\"reasons\":[]}", "{\"action\":\"\"}", "{\"action\":7}", "{\"action\":{\"name\":\"ALLOW\"}}",
            "{\"action\":\"ALLOW\",\"errors\":[\"do-not-leak\"]}", "{\"action\":\"ALLOW\",\"errors\":\"do-not-leak\"}",
            "{\"action\":\"ALLOW\",\"errors\":{\"message\":\"do-not-leak\"}}", "{\"action\":\"ALLOW\",\"errors\":true}")
        .map(body -> DynamicTest.dynamicTest("body " + body, () -> {
          try (MockAutessaServer server = MockAutessaServer.start()) {
            server.on("POST", "/clients/aaf/inspect", Response.ok(body));
            Firewall firewall = new Firewall(server.client(), null, null).withFirewallId("fw_test");
            AutessaException e =
                assertThrows(AutessaException.class, () -> firewall.checkInput("aafs1.test.signed.1.sig", "hello"));
            assertEquals("BAD_RESPONSE", e.getCode());
            assertFalse(Firewall.failModeApplies(e));
            assertFalse(e.getMessage().contains("do-not-leak"));
          }
        }));
  }

  @Test
  void aFieldThisVersionCantReadDoesNotChangeTheDecisionAndIsStillThere() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/aaf/inspect", Response.ok("{\"action\":\"BLOCK\",\"enforced\":true,"
          + "\"findings\":\"none\",\"safeReply\":\"Please call us.\",\"mood\":\"grim\",\"errors\":[]}"));
      Firewall firewall = new Firewall(server.client(), null, null).withFirewallId("fw_test");
      InspectResult r = firewall.checkInput("aafs1.test.signed.1.sig", "hello");
      assertEquals("BLOCK", r.getAction());
      assertNull(r.getFindings());
      assertEquals("Please call us.", r.decide().reply());
      assertEquals("grim", r.json().get("mood").asText());
    }
  }

  @Test
  void theSameJsonValueReadsTheSameHoweverItIsWritten() {
    String a = Trees.canonical(Trees.of(new java.util.TreeMap<>(java.util.Map.of("b", 1, "a", List.of(1.0, "x")))));
    java.util.Map<String, Object> other = new java.util.LinkedHashMap<>();
    other.put("b", 1L);
    other.put("a", new ArrayList<>(Arrays.asList(1, "x")));
    assertEquals(a, Trees.canonical(Trees.of(other)));
    other.put("c", null);
    assertFalse(a.equals(Trees.canonical(Trees.of(other))), "null is not the same as left out");
    assertFalse(Trees.canonical(Trees.of("1")).equals(Trees.canonical(Trees.of(1))));
    assertFalse(Trees.canonical(Trees.of(9007199254740993L)).equals(Trees.canonical(Trees.of(9007199254740992L))));
  }
}
