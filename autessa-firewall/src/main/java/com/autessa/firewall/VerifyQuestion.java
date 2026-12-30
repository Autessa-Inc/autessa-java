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

import java.util.List;
import java.util.concurrent.CompletionStage;

/**
 * What to ask the person.
 *
 * @param challengeId the challenge this is about
 * @param prompt what to show or say to them, or {@code null}
 * @param methods how they may answer, as named in Company Firewall Settings: {@code AUTHENTICATOR_CODE}, {@code
 *     WORD_OF_THE_DAY}, {@code PASSPHRASE}
 * @param attemptsLeft wrong answers they can still give before they are locked out, or {@code null}
 * @param expiresAt when it can't be answered any more (an ISO time), or {@code null}. The library stops waiting then
 * @param again why this isn't the first question, or {@code null} when it is
 * @param toolName the tool that waits for it, or {@code null}
 * @param over completes when nobody waits for the answer any more: close your dialog then
 */
public record VerifyQuestion(
    String challengeId,
    String prompt,
    List<String> methods,
    Integer attemptsLeft,
    String expiresAt,
    Again again,
    String toolName,
    CompletionStage<Void> over) {

  public VerifyQuestion {
    methods = List.copyOf(methods);
  }

  /** Why the person is asked once more. */
  public enum Again {
    /** The last answer was wrong. */
    WRONG_ANSWER,
    /** The last answer was an authenticator code that was used before. The prompt says to wait for the next one. */
    CODE_ALREADY_USED,
    /** The last answer came too late. */
    EXPIRED,
    /** They passed, and one more method is needed. */
    ANOTHER_METHOD
  }
}
