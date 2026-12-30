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

import com.autessa.core.errors.AutessaException;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/** Asks the person about a held step, one question at a time in each conversation. */
final class Asking {

  /** A question is open for at least and at most this long, so a clock that is off neither skips it nor waits forever. */
  private static final Duration MIN_WAIT = Duration.ofMinutes(1);
  private static final Duration MAX_WAIT = Duration.ofMinutes(10);
  /** Far above what a server lets anybody try. Past it, the step stays held. */
  private static final int MAX_QUESTIONS = 25;
  private static final Set<String> NEVER_MIND = Set.of(
      "never mind", "nevermind", "cancel", "cancel it", "cancel that", "forget it", "skip it", "skip this");

  private final Clock clock;
  private final Duration minWait;
  private final Duration maxWait;
  /** The end of the last turn anybody took, by conversation and person. */
  private final Map<Object, CompletableFuture<Void>> last = new HashMap<>();

  Asking(Clock clock) {
    this(clock, MIN_WAIT, MAX_WAIT);
  }

  Asking(Clock clock, Duration minWait, Duration maxWait) {
    this.clock = clock;
    this.minWait = minWait;
    this.maxWait = maxWait;
  }

  /** The verification a step waits for. */
  record Challenge(String id, String prompt, List<String> methods, Integer attemptsLeft, String expiresAt) {

    /** @param id the challenge ID, or {@code null} for the one in {@code node}. Without any there is nothing to answer */
    static Challenge of(JsonNode node, String id) {
      JsonNode c = node == null ? Trees.of(Map.of()) : node;
      String challengeId = id != null ? id : text(c.get("challengeId"));
      if (challengeId == null) {
        return null;
      }
      List<String> methods = new ArrayList<>();
      for (JsonNode m : c.path("methods")) {
        if (m.isTextual()) {
          methods.add(m.asText());
        }
      }
      return new Challenge(challengeId, text(c.get("prompt")), methods, number(c.get("attemptsLeft")),
          text(c.get("expiresAt")));
    }
  }

  /**
   * How a step came out.
   *
   * @param answer the server's last answer
   */
  record Settled<T>(T answer, VerificationOutcome verification, String until) {}

  static String text(JsonNode v) {
    return v != null && v.isTextual() && !v.asText().isEmpty() ? v.asText() : null;
  }

  static Integer number(JsonNode v) {
    return v != null && v.isNumber() ? v.asInt() : null;
  }

  static boolean isNeverMind(String answer) {
    return NEVER_MIND.contains(answer.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim());
  }

  /**
   * The first answer, or the last one after asking the person.
   *
   * @param check checks the step, again each time
   * @param holds the challenge an answer waits for; {@code null} when it waits for none
   * @param handle verifies an answer to a challenge
   */
  <T> Settled<T> settle(
      Supplier<T> check,
      Function<T, Challenge> holds,
      VerificationOptions options,
      BiFunction<String, VerifyAnswer, ChallengeResult> handle) {
    T first = check.get();
    if (options.ask == null || holds.apply(first) == null) {
      return new Settled<>(first, null, null);
    }
    Object key = options.conversationId == null
        ? new Object() : Arrays.asList(options.conversationId, options.subjectId == null ? "" : options.subjectId);
    try {
      return inTurn(key, waited ->
          // The person may just have verified for the step before this one.
          untilSettled(waited ? check.get() : first, check, holds, options, handle));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw stillHeld(e);
    } catch (RuntimeException e) {
      throw stillHeld(e);
    }
  }

  private interface Work<T> {
    T run(boolean waited) throws InterruptedException;
  }

  /** Runs {@code work} after everything before it with the same key, and says whether it had to wait. */
  private <T> T inTurn(Object key, Work<T> work) throws InterruptedException {
    CompletableFuture<Void> mine = new CompletableFuture<>();
    CompletableFuture<Void> before;
    synchronized (last) {
      before = last.put(key, mine);
    }
    try {
      if (before != null) {
        before.get();
      }
      return work.run(before != null);
    } catch (ExecutionException e) {
      throw new IllegalStateException(e); // a turn never ends with an error
    } finally {
      // Whoever stopped waiting for a turn still leaves it to the ones before.
      CompletableFuture<Void> ready = before == null ? CompletableFuture.completedFuture(null) : before;
      ready.whenComplete((v, e) -> {
        synchronized (last) {
          last.remove(key, mine);
        }
        mine.complete(null);
      });
    }
  }

  /** Asks until the server no longer waits for the person, or they stop. Its last answer decides, never this loop. */
  private <T> Settled<T> untilSettled(
      T first,
      Supplier<T> check,
      Function<T, Challenge> holds,
      VerificationOptions options,
      BiFunction<String, VerifyAnswer, ChallengeResult> handle)
      throws InterruptedException {
    T answer = first;
    VerificationOutcome verification = null;
    VerifyQuestion.Again why = null;
    Integer left = null;
    for (int n = 0; n < MAX_QUESTIONS; n++) {
      Challenge challenge = holds.apply(answer);
      if (challenge == null) {
        return new Settled<>(answer, verification, null);
      }
      if (why != VerifyQuestion.Again.WRONG_ANSWER && why != VerifyQuestion.Again.CODE_ALREADY_USED) {
        left = challenge.attemptsLeft();
      }
      VerifyAnswer said;
      try {
        said = askOnce(challenge, left, why, options);
      } catch (TimeoutException e) {
        return new Settled<>(answer, VerificationOutcome.EXPIRED, null);
      }
      if (said == null || Trees.blank(said.answer()) || isNeverMind(said.answer())) {
        return new Settled<>(answer, VerificationOutcome.DECLINED, null);
      }
      boolean spoken = said.spoken() == null ? options.voice : said.spoken();
      ChallengeResult result =
          handle.apply(challenge.id(), new VerifyAnswer(said.answer(), spoken, said.method()));
      if ("FAILED".equals(result.getStatus())) {
        why = "CODE_ALREADY_USED".equals(result.getReason())
            ? VerifyQuestion.Again.CODE_ALREADY_USED : VerifyQuestion.Again.WRONG_ANSWER;
        left = result.getAttemptsLeft();
        continue;
      }
      answer = check.get();
      if (result.locked()) {
        return new Settled<>(answer, VerificationOutcome.LOCKED_OUT, result.getUntil());
      }
      if (result.passed()) {
        verification = VerificationOutcome.PASSED;
        why = VerifyQuestion.Again.ANOTHER_METHOD;
      } else {
        why = result.expired() ? VerifyQuestion.Again.EXPIRED : null;
      }
    }
    return new Settled<>(answer, VerificationOutcome.DECLINED, null);
  }

  /** Said before the question when they gave an authenticator code that was used before. */
  private static final String CODE_USED = "That code was already used. Wait for the next one.";

  /** What they said, or {@code null} for never mind. Nobody answering in time is a {@link TimeoutException}. */
  private VerifyAnswer askOnce(
      Challenge challenge, Integer left, VerifyQuestion.Again why, VerificationOptions options)
      throws InterruptedException, TimeoutException {
    if (Thread.interrupted()) {
      throw new InterruptedException();
    }
    CompletableFuture<Void> over = new CompletableFuture<>();
    CompletableFuture<VerifyAnswer> said = new CompletableFuture<>();
    String prompt = why != VerifyQuestion.Again.CODE_ALREADY_USED ? challenge.prompt()
        : challenge.prompt() == null ? CODE_USED : CODE_USED + " " + challenge.prompt();
    VerifyQuestion question = new VerifyQuestion(challenge.id(), prompt, challenge.methods(), left,
        challenge.expiresAt(), why, options.toolName, over.minimalCompletionStage());
    // In a thread of its own: an app that never answers must not hold this one longer than the question is open.
    Thread asking = new Thread(() -> {
      try {
        said.complete(options.ask.ask(question));
      } catch (Throwable e) {
        said.completeExceptionally(e);
      }
    }, "autessa-ask-to-verify");
    asking.setDaemon(true);
    asking.start();
    try {
      return said.get(openFor(challenge).toMillis(), TimeUnit.MILLISECONDS);
    } catch (ExecutionException e) {
      throw stillHeld(e.getCause());
    } finally {
      over.complete(null);
      if (!said.isDone()) {
        asking.interrupt();
      }
    }
  }

  private Duration openFor(Challenge challenge) {
    try {
      Duration ends = Duration.between(clock.instant(), OffsetDateTime.parse(challenge.expiresAt()).toInstant());
      return ends.compareTo(minWait) < 0 ? minWait : ends.compareTo(maxWait) > 0 ? maxWait : ends;
    } catch (DateTimeException | ArithmeticException | NullPointerException e) {
      return maxWait;
    }
  }

  /** The error for a held step that couldn't be verified or checked again. No fail setting lets the step go ahead then. */
  static AutessaException stillHeld(Throwable e) {
    if (e instanceof AutessaException a && Firewall.STEP_STILL_HELD.equals(a.getCode())) {
      return a;
    }
    String why = e instanceof AutessaException a ? a.getErrorMessage()
        : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    return new AutessaException(e instanceof AutessaException a ? a.getStatus() : 0, Firewall.STEP_STILL_HELD,
        "The person has to verify first, and that couldn't be finished, so the step stays stopped. (" + why + ")",
        null, null, null, e);
  }
}
