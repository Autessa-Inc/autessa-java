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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.testing.Scenarios;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;

/** Asking the person: {@link Firewall#handleChallenge} and {@link Firewall#checkWithVerification}. */
@Timeout(60)
class VerificationTest {

  private static final String CONVERSATION = "support-chat-42";
  private static final String HELD = "VERIFY_FIRST AUTH_REQUIRED";

  private Scenarios.Server server = new Scenarios.Server();
  private Firewall firewall = firewall(server, null);

  private static Firewall firewall(Scenarios.Server server, Asking asking) {
    return new Firewall(
        server.http.clientBuilder().maxAttempts(1).build(), null, null, Clock.systemUTC(), asking)
            .withFirewallId("fw_test");
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  private VerifiedCheck refund(VerificationOptions options) {
    return firewall.checkWithVerification(() -> firewall.checkToolCall(CONVERSATION, "refund", Map.of()), options);
  }

  private static VerificationOptions asking(AskToVerify ask) {
    return new VerificationOptions().ask(ask);
  }

  // ---------------------------------------------------------------- handleChallenge

  @Test
  void sendsTheAnswerOnceAndSaysHowItWentNeverTheAnswerItself() {
    String until = "2026-12-25T22:50:55Z";
    server.verifies("{\"status\":\"PASSED\"}", "{\"status\":\"FAILED\",\"attemptsLeft\":1}",
        "{\"status\":\"LOCKED\",\"attemptsLeft\":0,\"until\":\"" + until + "\"}", Scenarios.EXPIRED, "{\"status\":\"SHRUG\"}", "{}");
    ChallengeResult passed = firewall.handleChallenge("ch_1", "lantern");
    assertTrue(passed.passed() && !passed.locked() && !passed.expired());
    assertNull(passed.getAttemptsLeft());
    assertEquals("ch_1", passed.getChallengeId());
    ChallengeResult failed = firewall.handleChallenge("ch_1", "candle");
    assertFalse(failed.passed());
    assertEquals(1, failed.getAttemptsLeft());
    assertFalse(failed.toString().contains("candle"));
    ChallengeResult locked = firewall.handleChallenge("ch_1", "candle");
    assertTrue(locked.locked() && !locked.passed());
    assertEquals(until, locked.getUntil());
    ChallengeResult late = firewall.handleChallenge("ch_1", "late");
    assertTrue(late.expired() && !late.passed() && !late.locked());
    assertEquals("EXPIRED", late.getStatus());
    ChallengeResult odd = firewall.handleChallenge("ch_1", "odd");
    assertEquals("SHRUG", odd.getStatus());
    assertFalse(odd.passed() || odd.locked() || odd.expired());
    assertEquals("UNKNOWN", firewall.handleChallenge("ch_1", "odd").getStatus());
    assertEquals(6, server.verified().size());
  }

  @Test
  void takesTheVerdictOrItsIdAndRefusesAnythingElseBeforeItSends() {
    server.then(HELD);
    InspectResult verdict = firewall.checkToolCall(CONVERSATION, "refund", null);
    String id = verdict.getChallenge().getChallengeId();
    firewall.handleChallenge(verdict, VerifyAnswer.spoken("one two three"));
    firewall.handleChallenge(id, VerifyAnswer.typed("123456").method("AUTHENTICATOR_CODE"));
    firewall.handleChallenge(verdict, "lantern");
    assertEquals(List.of(
        "{\"challengeId\":\"" + id + "\",\"answer\":\"one two three\",\"transcript\":\"one two three\"}",
        "{\"challengeId\":\"" + id + "\",\"answer\":\"123456\",\"method\":\"AUTHENTICATOR_CODE\"}",
        "{\"challengeId\":\"" + id + "\",\"answer\":\"lantern\"}"),
        server.verified().stream().map(Object::toString).toList());
    for (Runnable wrong : List.<Runnable>of(
        () -> firewall.handleChallenge(new InspectResponse(), "my-secret"),
        () -> firewall.handleChallenge((InspectResponse) null, "my-secret"),
        () -> firewall.handleChallenge(" ", "my-secret"),
        () -> firewall.handleChallenge("ch_1", (String) null))) {
      IllegalArgumentException e = assertThrows(IllegalArgumentException.class, wrong::run);
      assertFalse(e.getMessage().contains("my-secret"));
    }
    assertEquals(3, server.verified().size());
  }

  @Test
  void theAnswerIsNotInItsText() {
    assertFalse(VerifyAnswer.typed("lantern").method("PASSPHRASE").toString().contains("lantern"));
    assertNull(VerifyAnswer.of(null));
  }

  @TestFactory
  Stream<DynamicTest> neverMind() {
    return Stream.concat(
        Stream.of("Never mind.", "nevermind", "CANCEL", " forget it! ", "cancel that", "skip-this")
            .map(s -> DynamicTest.dynamicTest(s, () -> assertTrue(Firewall.isNeverMind(s)))),
        Stream.of("lantern", "123456", "never", "cancel my order for the lamp", "")
            .map(s -> DynamicTest.dynamicTest("not: " + s, () -> assertFalse(Firewall.isNeverMind(s)))));
  }

  // ---------------------------------------------------------------- the loop

  @Test
  void theQuestionHasWhatTheAppHasToShowAndWhatChangedSinceTheLastOne() {
    server.then(HELD, "ALLOW").verifies("{\"status\":\"FAILED\",\"attemptsLeft\":1}", "{\"status\":\"PASSED\"}");
    List<VerifyQuestion> questions = new ArrayList<>();
    Deque<String> said = new ArrayDeque<>(List.of("candle", "lantern"));
    VerifiedCheck r = refund(asking(q -> {
      questions.add(q);
      return VerifyAnswer.of(said.poll());
    }).toolName("refund"));
    assertEquals(VerificationOutcome.PASSED, r.verification());
    assertTrue(r.decision().proceed());
    VerifyQuestion first = questions.get(0);
    assertEquals("What is the word of the day?", first.prompt());
    assertEquals(List.of("WORD_OF_THE_DAY"), first.methods());
    assertEquals(2, first.attemptsLeft());
    assertEquals("refund", first.toolName());
    assertNotNull(first.expiresAt());
    assertNull(first.again());
    VerifyQuestion second = questions.get(1);
    assertEquals(VerifyQuestion.Again.WRONG_ANSWER, second.again());
    assertEquals(1, second.attemptsLeft());
    assertEquals(first.challengeId(), second.challengeId());
    assertTrue(first.over().toCompletableFuture().isDone());
  }

  @Test
  void aCodeThatWasUsedBeforeTheQuestionSaysToWaitForTheNextOne() {
    server.then(HELD, "ALLOW").verifies(
        "{\"status\":\"FAILED\",\"attemptsLeft\":1,\"reason\":\"CODE_ALREADY_USED\"}", "{\"status\":\"PASSED\"}");
    List<VerifyQuestion> questions = new ArrayList<>();
    refund(asking(q -> {
      questions.add(q);
      return VerifyAnswer.of("lantern");
    }));
    VerifyQuestion second = questions.get(1);
    assertEquals(VerifyQuestion.Again.CODE_ALREADY_USED, second.again());
    assertEquals(1, second.attemptsLeft());
    assertEquals("That code was already used. Wait for the next one. What is the word of the day?", second.prompt());
  }

  @Test
  void spokenAnswersGoAsATranscriptAndTheDigitsFromTheKeypadDoNot() {
    server.then(HELD, "ALLOW", HELD, "ALLOW");
    refund(asking(q -> VerifyAnswer.of("lantern")).voice(true));
    refund(asking(q -> VerifyAnswer.typed("123456").method("AUTHENTICATOR_CODE")).voice(true));
    assertEquals("lantern", server.verified().get(0).get("transcript").asText());
    assertFalse(server.verified().get(1).has("transcript"));
    assertEquals("AUTHENTICATOR_CODE", server.verified().get(1).get("method").asText());
  }

  @Test
  void lockedOutSaysUntilWhenAndTheLastAnswerDecides() {
    server.then(HELD, "BLOCK AUTH_LOCKED")
        .verifies("{\"status\":\"LOCKED\",\"attemptsLeft\":0,\"until\":\"2026-12-25T22:50:55Z\"}");
    VerifiedCheck r = refund(asking(q -> VerifyAnswer.of("candle")));
    assertEquals(VerificationOutcome.LOCKED_OUT, r.verification());
    assertEquals("2026-12-25T22:50:55Z", r.until());
    assertFalse(r.decision().proceed());
    assertEquals(List.of("AUTH_LOCKED"), r.verdict().getReasons());
  }

  @Test
  void nobodyAnswersTheQuestionEndsAndTheStepStaysStopped() throws Exception {
    server.then(HELD);
    firewall = firewall(server, new Asking(Clock.systemUTC(), Duration.ofMillis(50), Duration.ofMillis(200)));
    CompletableFuture<Void> over = new CompletableFuture<>();
    CountDownLatch interrupted = new CountDownLatch(1);
    VerifiedCheck r = refund(asking(q -> {
      q.over().whenComplete((v, e) -> over.complete(null));
      try {
        new CountDownLatch(1).await();
      } catch (InterruptedException e) {
        interrupted.countDown();
      }
      return VerifyAnswer.of("too late");
    }));
    assertEquals(VerificationOutcome.EXPIRED, r.verification());
    assertFalse(r.decision().proceed());
    over.get(5, TimeUnit.SECONDS);
    assertTrue(interrupted.await(5, TimeUnit.SECONDS));
    assertEquals(0, server.verified().size());
  }

  @Test
  void aClockThatIsOffNeitherSkipsTheQuestionNorWaitsForever() {
    server.thenJson(held("2020-01-01T00:00:00Z")).then("ALLOW").thenJson(held("2120-01-01T00:00:00Z"))
        .thenJson(held("soon")).then("ALLOW");
    firewall = firewall(server, new Asking(Clock.systemUTC(), Duration.ofSeconds(20), Duration.ofMillis(300)));
    assertEquals(VerificationOutcome.PASSED, refund(asking(q -> {
      Thread.sleep(50);
      return VerifyAnswer.of("lantern");
    })).verification());
    assertEquals(VerificationOutcome.EXPIRED, refund(asking(q -> {
      new CountDownLatch(1).await();
      return null;
    })).verification());
    assertEquals(VerificationOutcome.PASSED, refund(asking(q -> VerifyAnswer.of("lantern"))).verification());
  }

  private static String held(String expiresAt) {
    return "{\"action\":\"VERIFY_FIRST\",\"enforced\":true,\"challenge\":{\"challengeId\":\"ch_1\",\"expiresAt\":\""
        + expiresAt + "\"}}";
  }

  @Test
  void callsThatWaitSideBySideGetOneQuestionAndAllRunAfterIt() throws Exception {
    // Whether the person verified yet, as the server knows it.
    for (int round = 0; round < 10; round++) {
      try (Scenarios.Server s = new Scenarios.Server()) {
        Firewall fw = firewall(s, null);
        CountDownLatch allHeld = new CountDownLatch(4);
        s.http.on("POST", "/clients/aaf/inspect", r -> {
          boolean passed = !s.verified().isEmpty();
          if (!passed) {
            allHeld.countDown();
          }
          return Scenarios.response(r.json(), Scenarios.expect(
              passed || !r.json().get("phase").asText().equals("TOOL_CALL") ? "ALLOW" : HELD));
        });
        AtomicInteger asked = new AtomicInteger();
        RunToolOptions options = new RunToolOptions().subjectId("ana").ask(q -> {
          asked.incrementAndGet();
          allHeld.await(10, TimeUnit.SECONDS);
          return VerifyAnswer.of("lantern");
        });
        List<Callable<ToolRun>> calls = new ArrayList<>();
        for (int n = 0; n < 4; n++) {
          Map<String, Object> args = Map.of("id", n);
          calls.add(() -> fw.runTool(CONVERSATION, new ToolToRun("refund", args, a -> "done"), options));
        }
        List<ToolRun> all = RunningToolsTest.atOnce(calls);
        assertTrue(all.stream().allMatch(ToolRun::ok), all.toString());
        assertEquals(1, asked.get());
        assertEquals(1, s.verified().size());
      }
    }
  }

  @Test
  void peopleInDifferentConversationsNeverWaitForEachOther() throws Exception {
    server.then(HELD);
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    CompletableFuture<ToolRun> hanging = CompletableFuture.supplyAsync(() ->
        firewall.runTool("support-chat-1", new ToolToRun("refund", null, a -> 1), new RunToolOptions().ask(q -> {
          asked.countDown();
          answer.await();
          return null;
        })));
    assertTrue(asked.await(10, TimeUnit.SECONDS));
    server.then(HELD, "ALLOW");
    ToolRun other = firewall.runTool("support-chat-2", new ToolToRun("refund", null, a -> 2),
        new RunToolOptions().ask(q -> VerifyAnswer.of("lantern")));
    assertTrue(other.ok());
    assertFalse(hanging.isDone());
    answer.countDown();
    assertEquals(VerificationOutcome.DECLINED, hanging.get(10, TimeUnit.SECONDS).verification());
  }

  @TestFactory
  Stream<DynamicTest> theStepStaysHeldAndFailingOpenDoesNotCount() {
    Map<String, AskToVerify> breaks = Map.of(
        "the app gives up", q -> {
          throw new java.util.concurrent.TimeoutException("x");
        },
        "the app breaks", q -> {
          throw new IllegalStateException("no dialog");
        },
        "the app breaks badly", q -> {
          throw new StackOverflowError();
        },
        "the answer makes no sense", q -> new VerifyAnswer(null, null, null));
    return breaks.entrySet().stream().map(b -> DynamicTest.dynamicTest(b.getKey(), () -> {
      server.then(HELD);
      AutessaException e = assertThrows(AutessaException.class, () -> refund(asking(b.getValue())));
      assertEquals("STEP_STILL_HELD", e.getCode());
      assertFalse(Firewall.failModeApplies(e));
      server.then(HELD);
      AtomicInteger ran = new AtomicInteger();
      ToolRun r = firewall.runTool(CONVERSATION, new ToolToRun("refund", null, a -> ran.incrementAndGet()),
          new RunToolOptions().ask(b.getValue()).failOpen(true));
      assertFalse(r.ok());
      assertFalse(r.ran());
      assertEquals(0, ran.get());
    }));
  }

  @Test
  void theCallerStopsWaiting() throws Exception {
    server.then(HELD);
    CompletableFuture<Throwable> failed = new CompletableFuture<>();
    CountDownLatch asked = new CountDownLatch(1);
    CompletableFuture<Void> over = new CompletableFuture<>();
    Thread caller = new Thread(() -> {
      try {
        refund(asking(q -> {
          q.over().whenComplete((v, e) -> over.complete(null));
          asked.countDown();
          new CountDownLatch(1).await();
          return null;
        }).conversationId(CONVERSATION));
        failed.complete(null);
      } catch (RuntimeException e) {
        failed.complete(Thread.currentThread().isInterrupted() ? e : new AssertionError("the interrupt got lost"));
      }
    });
    caller.start();
    assertTrue(asked.await(10, TimeUnit.SECONDS));
    caller.interrupt();
    assertEquals("STEP_STILL_HELD", ((AutessaException) failed.get(10, TimeUnit.SECONDS)).getCode());
    over.get(10, TimeUnit.SECONDS);
    // The conversation's turn is free again.
    server.then(HELD, "ALLOW");
    assertEquals(VerificationOutcome.PASSED,
        refund(asking(q -> VerifyAnswer.of("lantern")).conversationId(CONVERSATION)).verification());
  }

  @Test
  void whoeverStopsWaitingForATurnDoesNotLetTheNextOneInEarly() throws Exception {
    server.then(HELD, HELD, HELD);
    CountDownLatch asked = new CountDownLatch(1);
    CountDownLatch answer = new CountDownLatch(1);
    AtomicInteger asking = new AtomicInteger();
    AtomicInteger most = new AtomicInteger();
    AskToVerify ask = q -> {
      most.accumulateAndGet(asking.incrementAndGet(), Math::max);
      asked.countDown();
      answer.await();
      asking.decrementAndGet();
      return VerifyAnswer.of("lantern");
    };
    Callable<VerificationOutcome> work = () -> {
      try {
        return refund(asking(ask).conversationId(CONVERSATION)).verification();
      } catch (AutessaException e) {
        return null;
      }
    };
    List<java.util.concurrent.FutureTask<VerificationOutcome>> tasks = new ArrayList<>();
    List<Thread> threads = new ArrayList<>();
    for (int n = 0; n < 3; n++) {
      var task = new java.util.concurrent.FutureTask<>(work);
      Thread t = new Thread(task);
      tasks.add(task);
      threads.add(t);
      t.start();
      assertTrue(asked.await(10, TimeUnit.SECONDS));
      while (n > 0 && server.inspected().size() < n + 1 || n > 0 && t.getState() != Thread.State.WAITING) {
        Thread.sleep(5);
      }
    }
    threads.get(1).interrupt();
    assertNull(tasks.get(1).get(10, TimeUnit.SECONDS));
    Thread.sleep(50);
    assertFalse(tasks.get(2).isDone());
    answer.countDown();
    assertEquals(VerificationOutcome.PASSED, tasks.get(0).get(10, TimeUnit.SECONDS));
    tasks.get(2).get(10, TimeUnit.SECONDS);
    assertEquals(1, most.get());
  }

  @Test
  void aServerThatAsksForeverIsNotFollowedForever() {
    server.then(Collections.nCopies(200, HELD).toArray(String[]::new));
    AtomicInteger asked = new AtomicInteger();
    VerifiedCheck r = refund(asking(q -> {
      asked.incrementAndGet();
      return VerifyAnswer.of("lantern");
    }));
    assertFalse(r.decision().proceed());
    assertEquals(VerificationOutcome.DECLINED, r.verification());
    assertEquals(25, asked.get());
  }

  @Test
  void theAnswerComesInAnotherRequest() {
    server.then(HELD);
    ToolToRun tool = new ToolToRun("refund", Map.of("id", 1), a -> "done");
    String[] saved = {null};
    ToolRun first = firewall.runTool(CONVERSATION, tool, new RunToolOptions().onVerdict((v, phase) -> {
      if (v.getChallenge() != null) {
        saved[0] = v.getChallenge().getChallengeId();
      }
    }));
    assertFalse(first.ok() || first.ran());
    assertTrue(first.text().contains("Once they have verified, try the same call again"));
    assertTrue(firewall.handleChallenge(saved[0], "lantern").passed());
    assertEquals("done", firewall.runTool(CONVERSATION, tool).result());
  }

  @Test
  void aDecisionNeverSaysToGoAheadJustBecauseSomebodyPassed() {
    server.then(HELD, "BLOCK TOOL_WITHHELD");
    VerifiedCheck r = refund(asking(q -> VerifyAnswer.of("lantern")));
    assertFalse(r.decision().proceed());
    assertEquals(r.verdict().decide(), r.decision());
  }

  @Test
  void theAnswerGoesNowhereButToVerify() {
    server.then(HELD, "ALLOW");
    java.util.logging.Logger jul = java.util.logging.Logger.getLogger("com.autessa");
    List<String> logged = Collections.synchronizedList(new ArrayList<>());
    java.util.logging.Handler handler = new java.util.logging.Handler() {
      @Override public void publish(java.util.logging.LogRecord r) {
        logged.add(r.getMessage() + java.util.Arrays.toString(r.getParameters()));
      }
      @Override public void flush() {}
      @Override public void close() {}
    };
    jul.addHandler(handler);
    try {
      ToolRun r = firewall.runTool(CONVERSATION, new ToolToRun("refund", null, a -> "done"),
          new RunToolOptions(new InspectRequest()).ask(q -> VerifyAnswer.of("lantern-7f3q")));
      assertTrue(r.ok());
      assertFalse(r.toString().contains("lantern-7f3q"));
    } finally {
      jul.removeHandler(handler);
    }
    assertTrue(server.inspected().stream().noneMatch(b -> b.toString().contains("lantern-7f3q")));
    assertTrue(logged.stream().noneMatch(m -> m.contains("lantern-7f3q")));
    assertEquals(1, server.verified().size());
  }
}
