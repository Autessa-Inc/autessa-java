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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.core.testing.Scenarios;
import com.autessa.generated.model.FirewallToolDefinition;
import com.autessa.generated.model.InspectRequest;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** {@link Firewall#runTool}, {@link Firewall#toolsToOffer} and {@link Firewall#runAutessaTool}. */
@Timeout(60)
class RunningToolsTest {

  private static final String CONVERSATION = "support-chat-42";
  private static final String OVER = "VERIFY_FIRST DISCLOSURE_LIMIT";

  private final Scenarios.Server server = new Scenarios.Server();
  private final Firewall firewall = new Firewall(
      server.http.clientBuilder().maxAttempts(1).build(), null, null, Clock.systemUTC(), null)
          .withFirewallId("fw_test");

  @AfterEach
  void tearDown() {
    server.close();
  }

  static <T> List<T> atOnce(List<Callable<T>> work) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(work.size());
    try {
      List<T> out = new ArrayList<>();
      for (Future<T> f : pool.invokeAll(work, 30, TimeUnit.SECONDS)) {
        out.add(f.get());
      }
      return out;
    } finally {
      pool.shutdownNow();
    }
  }

  // ---------------------------------------------------------------- runTool

  @Test
  void theSameCallTwiceAtOnceWithAResultThatWaitsIsGivenOutOnceAndTheOtherRuns() throws Exception {
    server.then("ALLOW", OVER);
    AtomicInteger ran = new AtomicInteger();
    ToolToRun tool = new ToolToRun("list", Map.of("ward", 3), a -> ran.incrementAndGet());
    assertTrue(firewall.runTool(CONVERSATION, tool).waits());
    List<ToolRun> both = atOnce(List.of(
        () -> firewall.runTool(CONVERSATION, tool), () -> firewall.runTool(CONVERSATION, tool)));
    assertTrue(both.stream().allMatch(ToolRun::ok));
    assertEquals(List.of(1, 2), both.stream().map(r -> (Integer) r.result()).sorted().toList());
    assertEquals(2, ran.get());
  }

  @Test
  void aResultThatIsTooLargeToKeepIsHeldBackAndTheModelReadsWhy() {
    server.then("ALLOW", OVER);
    ToolRun r = firewall.runTool(CONVERSATION, new ToolToRun("list", null, a -> "x".repeat(WaitingResults.MAX_CHARS)));
    assertFalse(r.ok());
    assertTrue(r.ran());
    assertFalse(r.waits());
    assertNull(r.result());
    assertEquals(Firewall.RESULT_NOT_KEPT, r.text());
  }

  @Test
  void aToolThatChangesItsArgumentsDoesNotChangeWhatIsCheckedKeptOrRemembered() {
    server.then("ALLOW", OVER, "ALLOW", "ALLOW");
    Map<String, Object> mine = new LinkedHashMap<>(Map.of("ward", 3, "deep", new ArrayList<>(List.of(1))));
    ToolToRun tool = new ToolToRun("list", mine, a -> {
      a.put("ward", 9);
      ((List<?>) a.get("deep")).clear();
      return "r";
    });
    Map<String, Object> before = Map.of("ward", 3, "deep", List.of(1));
    assertEquals(before, firewall.runTool(CONVERSATION, tool).args());
    assertEquals(before, mine, "nor what the caller has");
    ToolRun again = firewall.runTool(CONVERSATION, new ToolToRun("list", before, a -> "x"));
    assertTrue(again.ok());
    assertFalse(again.ran());
    assertEquals("r", again.result());
    assertEquals(Collections.nCopies(4, Trees.canonical(Trees.of(before))),
        server.inspected().stream().map(b -> Trees.canonical(b.get("args"))).toList());
  }

  @Test
  void everyRequestSaysWhatItIsAboutAndResultsSayWhatTheToolRanWith() {
    server.thenJson("{\"action\":\"REDACT\",\"enforced\":true,\"instructions\":[{\"type\":\"replace\",\"args\":"
        + "{\"note\":\"[REDACTED]\"}},{\"type\":\"synthetic_tool_result\",\"text\":\"No.\"}]}");
    List<String> seen = new ArrayList<>();
    List<Object> got = new ArrayList<>();
    ToolRun r = firewall.runTool(CONVERSATION, new ToolToRun("note", Map.of("note", "secret"), a -> {
      got.add(a);
      return Map.of("ok", 1);
    }), new RunToolOptions(new InspectRequest().text("ignored").toolName("ignored")).subjectId("ana").toolServer("crm")
        .callId("CA1").voice(true).onVerdict((v, phase) -> seen.add(phase + " " + v.getAction())));
    assertTrue(r.ok());
    assertEquals(List.of(Map.of("note", "[REDACTED]")), got);
    assertEquals(Map.of("note", "[REDACTED]"), r.args());
    assertEquals(List.of("TOOL_CALL REDACT", "TOOL_RESULT ALLOW"), seen);
    String about = "\"firewallId\":\"fw_test\",\"subjectId\":\"ana\",\"toolServer\":\"crm\",\"callId\":\"CA1\","
        + "\"voice\":true,\"toolName\":\"note\",\"sessionId\":\"" + Scenarios.sessionId(CONVERSATION, "ana") + "\"";
    assertEquals(List.of(json("{" + about + ",\"phase\":\"TOOL_CALL\",\"args\":{\"note\":\"secret\"}}"),
        json("{" + about + ",\"phase\":\"TOOL_RESULT\",\"args\":{\"note\":\"[REDACTED]\"},\"result\":{\"ok\":1}}")),
        server.inspected());
  }

  private static JsonNode json(String s) {
    try {
      return com.autessa.core.Json.newMapper().readTree(s);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  @Test
  void theToolsOwnErrorIsPassedOnAndNothingWaits() {
    ToolToRun broken = new ToolToRun("list", null, a -> {
      throw new IllegalStateException("the database is down");
    });
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> firewall.runTool(CONVERSATION, broken));
    assertEquals("the database is down", e.getMessage());
    assertFalse(firewall.waiting().has(new WaitingCall(CONVERSATION, null, "fw_test", null, "list", Map.of())));
  }

  @Test
  void aResultThatCouldNotBeCheckedWaitsAndIsHandedOutLater() {
    server.then("ALLOW", "DOWN", "ALLOW", "ALLOW");
    AtomicInteger ran = new AtomicInteger();
    ToolToRun tool = new ToolToRun("list", null, a -> ran.incrementAndGet());
    ToolRun first = firewall.runTool(CONVERSATION, tool);
    assertEquals(Firewall.UNCHECKED_RESULT, first.text());
    assertTrue(first.waits());
    ToolRun later = firewall.runTool(CONVERSATION, tool);
    assertEquals(1, later.result());
    assertEquals(1, ran.get());
  }

  @Test
  void givingUpDuringACheckNeverLetsTheToolOrItsResultGoOnWithoutOne() {
    Thread caller = Thread.currentThread();
    java.util.function.Function<JsonNode, Response> givesUp = b -> {
      caller.interrupt();
      try {
        Thread.sleep(200);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return Response.down();
    };
    AtomicInteger ran = new AtomicInteger();
    ToolToRun tool = new ToolToRun("refund", null, a -> ran.incrementAndGet());
    RunToolOptions open = new RunToolOptions().failOpen(true);

    server.then(List.of(givesUp));
    ToolRun call = firewall.runTool(CONVERSATION, tool, open);
    assertTrue(Thread.interrupted(), "the caller still sees that it was interrupted");
    assertEquals(Firewall.UNCHECKED_CALL, call.text());
    assertFalse(call.ok() || call.ran());
    assertEquals(0, ran.get());

    server.then("ALLOW").then(List.of(givesUp));
    ToolRun result = firewall.runTool(CONVERSATION, tool, open);
    assertTrue(Thread.interrupted());
    assertEquals(Firewall.UNCHECKED_RESULT, result.text());
    assertTrue(result.ran() && result.waits());
    assertFalse(result.ok());
    assertNull(result.result());

    // The same outage without anybody giving up.
    server.then("DOWN", "DOWN");
    assertTrue(firewall.runTool("support-chat-43", tool, open).ok());
  }

  @Test
  void aCallThatCantBeWrittenAsJsonDoesNotRun() {
    AtomicInteger ran = new AtomicInteger();
    Map<String, Object> loop = new LinkedHashMap<>();
    loop.put("self", new Object() {
      public Object getSelf() {
        return this;
      }
    });
    ToolRun r = firewall.runTool(
        CONVERSATION, new ToolToRun("list", loop, a -> ran.incrementAndGet()), new RunToolOptions().failOpen(true));
    assertEquals(Firewall.UNCHECKED_CALL, r.text());
    assertEquals(0, ran.get());
  }

  // ---------------------------------------------------------------- a call that was already checked

  private static final Map<String, Object> NOTE = Map.of("note", "secret");
  private final List<Object> ran = new ArrayList<>();
  private final ToolToRun sendNote = new ToolToRun("send_note", NOTE, a -> {
    ran.add(a);
    return "sent";
  });

  private VerifiedCheck checked(AskToVerify ask, boolean canChangeArgs) {
    return firewall.checkWithVerification(() -> firewall.checkToolCall(CONVERSATION, "send_note", NOTE),
        new VerificationOptions().canChangeArgs(canChangeArgs).conversationId(CONVERSATION).ask(ask));
  }

  private ToolRun run(VerifiedCheck checked) {
    return firewall.runTool(CONVERSATION, sendNote, new RunToolOptions().checked(checked));
  }

  private static final String CHANGED = "{\"action\":\"REDACT\",\"enforced\":true,\"instructions\":[{\"type\":\"replace\","
      + "\"args\":{\"note\":\"[REDACTED]\"}},{\"type\":\"synthetic_tool_result\",\"text\":\"No.\"}]}";

  @Test
  void aCheckedCallIsNotCheckedAgainAndRunsWithTheArgumentsThatCheckGave() {
    server.thenJson(CHANGED);
    List<String> seen = new ArrayList<>();
    ToolRun r = firewall.runTool(CONVERSATION, sendNote,
        new RunToolOptions().checked(checked(null, true)).onVerdict((v, phase) -> seen.add(phase)));
    Map<String, Object> changed = Map.of("note", "[REDACTED]");
    assertEquals(new ToolRun(true, "sent", null, changed, true, false, null, null, null, false), r);
    assertEquals(List.of(changed), ran);
    assertEquals(List.of("TOOL_CALL", "TOOL_RESULT"), server.sends());
    assertEquals(List.of("TOOL_RESULT"), seen);
    assertEquals(Trees.of(changed), server.inspected().get(1).get("args"));
  }

  @Test
  void aCheckedCallThatDoesNotProceedIsAStoppedCall() {
    server.then("BLOCK");
    assertEquals("This can't be done.", run(checked(null, true)).text());
    server.then("VERIFY_FIRST");
    ToolRun declined = run(checked(q -> null, true));
    assertEquals(VerificationOutcome.DECLINED, declined.verification());
    assertTrue(declined.text().contains("they chose not to"), "so the model doesn't ask again at once");
    server.thenJson("{\"action\":\"VERIFY_FIRST\",\"enforced\":true,\"cantVerify\":{\"code\":\"NO_METHOD\"},"
        + "\"instructions\":[{\"type\":\"synthetic_tool_result\",\"text\":\"Not done.\"}]}");
    ToolRun nobody = run(checked(null, true));
    assertEquals("NO_METHOD", nobody.cantVerify().getCode());
    assertFalse(nobody.ok() || nobody.ran() || nobody.waits());
    // Decided for code that can't change arguments.
    server.thenJson(CHANGED);
    assertEquals("No.", run(checked(null, false)).text());
    assertEquals(List.of(), ran);
    assertFalse(server.sends().contains("TOOL_RESULT"));
  }

  @Test
  void aCheckedCallKeepsHowVerifyingWentAndItsResultCanWait() {
    server.then("VERIFY_FIRST", "ALLOW", OVER);
    ToolRun first = run(checked(q -> VerifyAnswer.of("lantern"), true));
    assertEquals(VerificationOutcome.PASSED, first.verification());
    assertTrue(first.ran() && first.waits());
    ToolRun again = run(checked(null, true));
    assertEquals("sent", again.result());
    assertFalse(again.ran());
    assertEquals(1, ran.size());
  }

  @Test
  void aCheckedCallNeverRunsForACallerWhoGaveUp() {
    VerifiedCheck allowed = checked(null, true);
    Thread.currentThread().interrupt();
    ToolRun r = firewall.runTool(CONVERSATION, sendNote, new RunToolOptions().checked(allowed).failOpen(true));
    assertTrue(Thread.interrupted());
    assertEquals(Firewall.UNCHECKED_CALL, r.text());
    assertFalse(r.ok() || r.ran());
    assertEquals(List.of(), ran);
  }

  // ---------------------------------------------------------------- toolsToOffer

  private final List<FirewallToolDefinition> tools = List.of(
      Firewall.toolDefinition("web", "search", null, null),
      Firewall.toolDefinition("files", "search", null, null),
      Firewall.toolDefinition("", "hours", null, null));

  private static String at(int configVersion, String action, String withheld) {
    return "{\"action\":\"" + action + "\",\"enforced\":true,\"configVersion\":" + configVersion
        + ",\"withheldTools\":[" + withheld + "]}";
  }

  private long lists() {
    return server.sends().stream().filter("TOOL_DEFINITIONS"::equals).count();
  }

  @Test
  void leavesOutOnlyTheWithheldOneByServerAndNameAndGivesBackYourOwnObjects() {
    server.thenJson(at(1, "BLOCK", "\"web/search\""));
    List<FirewallToolDefinition> offered = firewall.toolsToOffer(CONVERSATION, tools);
    assertEquals(2, offered.size());
    assertSame(tools.get(1), offered.get(0));
    assertSame(tools.get(2), offered.get(1));
    assertEquals("[{\"name\":\"search\",\"server\":\"web\"},{\"name\":\"search\",\"server\":\"files\"},{\"name\":\"hours\"}]",
        server.inspected().get(0).get("tools").toString());
    server.thenJson(at(1, "BLOCK", "\"search\""));
    assertEquals(List.of(tools.get(2)), firewall.toolsToOffer("support-chat-43", tools), "without a server: every one");
    assertEquals(List.of(), firewall.toolsToOffer(CONVERSATION, List.of()));
  }

  @Test
  void sendsTheListAgainOnlyForANewConversationAChangedListOrChangedSettings() {
    List<FirewallToolDefinition> shorter = tools.subList(1, 3);
    server.thenJson(at(1, "ALLOW", "")).thenJson(at(1, "ALLOW", "")).thenJson(at(1, "ALLOW", ""))
        .thenJson(at(1, "ALLOW", "")).thenJson(at(2, "ALLOW", "")).thenJson(at(2, "BLOCK", "\"hours\""));
    firewall.toolsToOffer(CONVERSATION, tools);
    firewall.toolsToOffer(CONVERSATION, tools);
    assertEquals(1, lists());
    firewall.toolsToOffer("support-chat-43", tools);
    firewall.toolsToOffer(CONVERSATION, shorter);
    assertEquals(3, lists());
    firewall.checkInput(CONVERSATION, "hi");
    firewall.toolsToOffer(CONVERSATION, shorter);
    assertEquals(3, lists());
    firewall.checkInput("support-chat-99", "the settings changed meanwhile");
    assertEquals(List.of(tools.get(1)), firewall.toolsToOffer(CONVERSATION, shorter));
    assertEquals(4, lists());
    firewall.toolsToOffer(CONVERSATION, shorter, new InspectRequest().subjectId("ana"));
    assertEquals(5, lists(), "another person");
  }

  @Test
  void aListIsSentAgainWhenTheSettingsChangedBetweenTwoPartsOfIt() {
    List<FirewallToolDefinition> many = many(201);
    server.thenJson(at(1, "ALLOW", "")).thenJson(at(2, "ALLOW", "")).thenJson(at(2, "BLOCK", "\"t1\"")).thenJson(at(2, "ALLOW", ""));
    assertEquals(201, firewall.toolsToOffer(CONVERSATION, many).size());
    assertEquals(200, firewall.toolsToOffer(CONVERSATION, many).size());
    assertEquals(200, firewall.toolsToOffer(CONVERSATION, many).size());
    assertEquals(4, lists());
  }

  private static List<FirewallToolDefinition> many(int n) {
    List<FirewallToolDefinition> out = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      out.add(Firewall.toolDefinition(null, "t" + i, null, null));
    }
    return out;
  }

  @Test
  void splitsALongListAndOffersNothingWhenAnyPartIsNotUnderstood() {
    server.thenJson(at(1, "ALLOW", "")).thenJson(at(1, "BLOCK", "\"t250\"")).thenJson(at(1, "ALLOW", ""));
    assertEquals(449, firewall.toolsToOffer(CONVERSATION, many(450)).size());
    assertEquals(List.of(200, 200, 50), server.inspected().stream().map(b -> b.get("tools").size()).toList());
    server.thenJson(at(1, "ALLOW", "")).thenJson(at(1, "HM", "\"t1\"")).thenJson(at(1, "ALLOW", ""));
    assertEquals(List.of(), firewall.toolsToOffer("support-chat-43", many(450)));
  }

  @Test
  void onVerdictSeesEachListThatIsReallySent() {
    List<String> seen = new ArrayList<>();
    for (int n = 0; n < 2; n++) {
      firewall.toolsToOffer(CONVERSATION, many(201), null, v -> seen.add(v.checkedPhase() + " " + v.getAction()));
    }
    assertEquals(List.of("TOOL_DEFINITIONS ALLOW", "TOOL_DEFINITIONS ALLOW"), seen);
  }

  @Test
  void aListThatCouldNotBeCheckedIsNotRemembered() {
    server.then("DOWN");
    AutessaException e = assertThrows(AutessaException.class, () -> firewall.toolsToOffer(CONVERSATION, tools));
    assertTrue(Firewall.failModeApplies(e));
    assertEquals(3, firewall.toolsToOffer(CONVERSATION, tools).size());
  }

  @Test
  void aListAskedForTwiceAtOnceIsSentOnce() throws Exception {
    CountDownLatch checking = new CountDownLatch(1);
    CountDownLatch go = new CountDownLatch(1);
    server.then(List.of(b -> {
      checking.countDown();
      try {
        go.await(10, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      return Response.ok("{\"action\":\"BLOCK\",\"enforced\":true,\"withheldTools\":[\"hours\"]}");
    }));
    List<List<FirewallToolDefinition>> both = atOnce(List.of(
        () -> firewall.toolsToOffer(CONVERSATION, tools),
        () -> {
          checking.await();
          Thread release = new Thread(() -> {
            try {
              Thread.sleep(200);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            go.countDown();
          });
          release.start();
          return firewall.toolsToOffer(CONVERSATION, tools);
        }));
    assertEquals(List.of(tools.subList(0, 2), tools.subList(0, 2)), both);
    assertEquals(1, lists());
  }

  // ---------------------------------------------------------------- runAutessaTool

  private static final String ASKS = "{\"action\":\"VERIFY_FIRST\",\"phase\":\"TOOL_CALL\",\"challenge\":"
      + "{\"challengeId\":\"ch_1\",\"prompt\":\"The word?\",\"methods\":[\"WORD_OF_THE_DAY\"]}}";

  private static Response stopped(String stopped, String error) {
    return Response.ok("{\"output\":{\"error\":\"" + error + "\"},\"isError\":true,\"stopped\":" + stopped + "}");
  }

  private void tool(String name, Response... answers) {
    server.http.on("POST", "/clients/agent-tools/" + name + "/invoke", answers);
  }

  private List<RecordedRequest> invoked(String name) {
    return server.http.requests("POST", "/clients/agent-tools/" + name + "/invoke");
  }

  @Test
  void autessasToolGetsWhichAgentConversationAndPersonItIsFor() {
    tool("send_email", Response.ok("{\"output\":{\"messageId\":\"m1\"},\"isError\":false}"));
    ToolRun r = firewall.runAutessaTool(
        CONVERSATION, "send_email", Map.of("to", "a@example.com"), new AutessaToolOptions().subjectId("ana").voice(true));
    assertEquals(new ToolRun(true, json("{\"messageId\":\"m1\"}"), null, Map.of("to", "a@example.com"), true, false, null,
        null, null, false), r);
    assertEquals(json("{\"input\":{\"to\":\"a@example.com\"},\"sessionId\":\"" + Scenarios.sessionId(CONVERSATION, "ana")
        + "\",\"firewallId\":\"fw_test\",\"subjectId\":\"ana\",\"voice\":true}"), invoked("send_email").get(0).json());
    assertEquals(List.of(), server.sends(), "the same call isn't checked as well");
  }

  @Test
  void asksThePersonAndSendsTheSameCallAgain() {
    tool("note", stopped(ASKS, "Verify."),
        Response.ok("{\"output\":1,\"isError\":false,\"changed\":{\"input\":{\"note\":\"[REDACTED]\"}}}"));
    ToolRun r = firewall.runAutessaTool(CONVERSATION, "note", Map.of("note", "key"),
        new AutessaToolOptions().subjectId("ana").ask(q -> VerifyAnswer.of("lantern")));
    assertTrue(r.ok());
    assertEquals(json("1"), r.result());
    assertEquals(VerificationOutcome.PASSED, r.verification());
    assertEquals(Map.of("note", "[REDACTED]"), r.args());
    assertEquals(2, invoked("note").size());
    assertEquals(invoked("note").get(0).bodyText(), invoked("note").get(1).bodyText());
    assertEquals(List.of("verify"), server.sends());
  }

  @Test
  void aStoppedCallIsNeverAResultWhateverTheActionIsCalled() {
    String held = "{\"action\":\"VERIFY_FIRST\",\"phase\":\"TOOL_RESULT\",\"challenge\":{\"challengeId\":\"ch_1\"}}";
    tool("list", stopped(ASKS, "Ask them to verify."), stopped(held, "It waits."),
        stopped("{\"action\":\"VERIFY_FIRST\",\"phase\":\"TOOL_RESULT\",\"cantVerify\":{\"code\":\"NO_METHOD\",\"message\":\"\"}}", "x"),
        stopped("{\"action\":\"HM\",\"phase\":\"TOOL_CALL\"}", ""),
        Response.ok("{\"output\":{\"rows\":[1]},\"isError\":false,\"stopped\":{\"action\":\"BLOCK\",\"phase\":\"TOOL_RESULT\"}}"),
        Response.ok("{\"output\":{\"rows\":[1]},\"isError\":false,\"stopped\":\"?\"}"));
    List<ToolRun> all = new ArrayList<>();
    for (int n = 0; n < 6; n++) {
      all.add(firewall.runAutessaTool(CONVERSATION, "list", Map.of(), null));
    }
    assertTrue(all.stream().noneMatch(ToolRun::ok));
    assertTrue(all.stream().allMatch(r -> r.result() == null));
    assertEquals(List.of("Ask them to verify.", "It waits.", "x", "This can't be done.", "Result removed by policy.",
        "This can't be done."), all.stream().map(ToolRun::text).toList());
    assertEquals(List.of(false, true, true, false, true, false), all.stream().map(ToolRun::ran).toList());
    assertEquals(List.of(false, true, false, false, false, false), all.stream().map(ToolRun::waits).toList());
    assertEquals("NO_METHOD", all.get(2).cantVerify().getCode());
  }

  @Test
  void saysHowFarAutessasToolGotWhenVerifyingBrokeOff() {
    AutessaToolOptions gone = new AutessaToolOptions().ask(q -> {
      throw new IllegalStateException("the chat is gone");
    });
    tool("send_email", stopped(ASKS, "Verify."));
    ToolRun before = firewall.runAutessaTool(CONVERSATION, "send_email", Map.of(), gone);
    assertEquals(Firewall.UNCHECKED_CALL, before.text());
    assertFalse(before.ok() || before.ran() || before.waits());
    assertEquals("STEP_STILL_HELD", ((AutessaException) before.error()).getCode());

    String held = ASKS.replace("TOOL_CALL", "TOOL_RESULT");
    tool("list", Response.ok("{\"output\":{\"error\":\"x\"},\"isError\":true,\"stopped\":" + held
        + ",\"changed\":{\"input\":{\"q\":\"[REDACTED]\"}}}"));
    ToolRun after = firewall.runAutessaTool(CONVERSATION, "list", Map.of("q", "key"), gone);
    assertEquals(Firewall.UNCHECKED_RESULT, after.text());
    assertFalse(after.ok());
    assertTrue(after.ran() && after.waits());
    assertEquals(Map.of("q", "[REDACTED]"), after.args());
    assertEquals("STEP_STILL_HELD", ((AutessaException) after.error()).getCode());

    AutessaToolOptions answers = new AutessaToolOptions().ask(q -> VerifyAnswer.of("lantern"));
    tool("send_email", stopped(ASKS, "Verify."), Response.json(503, "{}"));
    ToolRun again = firewall.runAutessaTool(CONVERSATION, "send_email", Map.of(), answers);
    assertTrue(again.ran());
    assertFalse(again.ok() || again.waits());
    assertTrue(again.text().contains("isn't known whether this was done"));

    tool("send_email", stopped(ASKS, "Verify."), Response.json(403, "{}"));
    ToolRun refused = firewall.runAutessaTool(CONVERSATION, "send_email", Map.of(), answers);
    assertFalse(refused.ran());
    assertEquals(Firewall.UNCHECKED_CALL, refused.text());
  }

  @Test
  void autessasToolThatWasNeverSentDidNotRun() {
    server.http.on("POST", "/clients/aaf/session/start", Response.down());
    ToolRun r = firewall.runAutessaTool(CONVERSATION, "send_email", Map.of(), null);
    assertFalse(r.ran());
    assertEquals(Firewall.UNCHECKED_CALL, r.text());
    assertEquals(0, invoked("send_email").size());
  }

  @Test
  void autessasToolIsNeverRunASecondTimeAfterNoAnswer() {
    MockAutessaServer http = server.http;
    Firewall retries = new Firewall(http.client(), null, null).withFirewallId("fw_test");
    tool("send_email", Response.json(503, "{}"));
    ToolRun r = retries.runAutessaTool(CONVERSATION, "send_email", Map.of(), null);
    assertFalse(r.ok());
    assertTrue(r.ran());
    assertTrue(r.text().contains("isn't known whether this was done"));
    assertEquals(503, ((AutessaException) r.error()).getStatus());
    assertEquals(1, invoked("send_email").size());

    tool("send_email", Response.down());
    assertTrue(retries.runAutessaTool(CONVERSATION, "send_email", Map.of(), null).ran());
    assertEquals(2, invoked("send_email").size());

    tool("x", Response.json(404, "{\"errors\":[\"No agent tool named x.\"]}"));
    ToolRun refused = retries.runAutessaTool(CONVERSATION, "x", Map.of(), null);
    assertFalse(refused.ran());
    assertEquals(Firewall.UNCHECKED_CALL, refused.text());
    // The model reads what was wrong with the arguments.
    tool("x", Response.json(400, "{\"errors\":[\"table is required.\"]}"),
        Response.json(400, "{\"errorCode\":\"SESSION_INVALID\",\"errors\":[\"x\"]}"));
    ToolRun wrong = retries.runAutessaTool(CONVERSATION, "x", Map.of(), null);
    assertFalse(wrong.ran());
    assertEquals("Not done: table is required. Correct the arguments and make the call again.", wrong.text());
    assertEquals(Firewall.UNCHECKED_CALL, retries.runAutessaTool(CONVERSATION, "x", Map.of(), null).text());
    tool("x", Response.ok("{}"));
    assertEquals("BAD_RESPONSE",
        ((AutessaException) retries.runAutessaTool(CONVERSATION, "x", Map.of(), null).error()).getCode());
  }
}
