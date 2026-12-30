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

/** What {@link Firewall#handleChallenge} found. It never includes the answer. */
public final class ChallengeResult {

  private final String challengeId;
  private final String status;
  private final boolean expired;
  private final Integer attemptsLeft;
  private final String until;
  private final String reason;

  ChallengeResult(String challengeId, String status, boolean expired, Integer attemptsLeft, String until, String reason) {
    this.challengeId = challengeId;
    this.status = status;
    this.expired = expired;
    this.attemptsLeft = attemptsLeft;
    this.until = until;
    this.reason = reason;
  }

  /**
   * True when the answer was accepted. Then run the original check again (the same {@code check*} call, with the same
   * conversation id) and do what its new verdict says. Passing doesn't by itself allow the step.
   */
  public boolean passed() {
    return !expired && "PASSED".equals(status);
  }

  /** True after too many wrong answers: the person can't verify with this agent until {@link #getUntil()}. Don't ask again. */
  public boolean locked() {
    return !expired && "LOCKED".equals(status);
  }

  /** True when it couldn't be answered any more. Check the step again for a new challenge. */
  public boolean expired() {
    return expired;
  }

  /**
   * {@code PASSED}, {@code FAILED}, {@code LOCKED}, {@code PENDING} or {@code EXPIRED}. One this version doesn't know
   * means that they didn't pass.
   */
  public String getStatus() {
    return status;
  }

  /** Wrong answers left before the person is locked out, or {@code null} when the server doesn't say. */
  public Integer getAttemptsLeft() {
    return attemptsLeft;
  }

  /**
   * With {@code FAILED}: {@code CODE_ALREADY_USED} when the authenticator code was right but used before, so have them wait for the
   * next one. Else {@code null}.
   */
  public String getReason() {
    return reason;
  }

  /** When a lockout ends (an ISO time), or {@code null}. */
  public String getUntil() {
    return until;
  }

  /** The challenge that was answered. */
  public String getChallengeId() {
    return challengeId;
  }

  @Override
  public String toString() {
    return "ChallengeResult[challengeId=" + challengeId + ", status=" + status + ", attemptsLeft=" + attemptsLeft
        + ", until=" + until + "]";
  }
}
