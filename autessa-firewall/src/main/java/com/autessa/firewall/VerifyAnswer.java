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

import java.util.Objects;

/**
 * What the person answered. It is a secret: it goes only to Autessa's verify endpoint. {@link #toString()} leaves it out,
 * so it can't end up in a log by accident.
 *
 * @param answer what they typed or said
 * @param spoken whether it was spoken and transcribed; {@code null} means: when the check said {@code voice}
 * @param method which of the question's methods it is for, or {@code null} to try them all
 */
public record VerifyAnswer(String answer, Boolean spoken, String method) {

  public VerifyAnswer {
    Objects.requireNonNull(answer, "answer");
  }

  /** What they answered. Null stays null, which means never mind. */
  public static VerifyAnswer of(String answer) {
    return answer == null ? null : new VerifyAnswer(answer, null, null);
  }

  /** An answer that was typed. Use it for the digits from a phone's keypad too. */
  public static VerifyAnswer typed(String answer) {
    return answer == null ? null : new VerifyAnswer(answer, false, null);
  }

  /** An answer that was spoken and transcribed. */
  public static VerifyAnswer spoken(String answer) {
    return answer == null ? null : new VerifyAnswer(answer, true, null);
  }

  /** The same answer, for one method: {@code AUTHENTICATOR_CODE}, {@code WORD_OF_THE_DAY} or {@code PASSPHRASE}. */
  public VerifyAnswer method(String method) {
    return new VerifyAnswer(answer, spoken, method);
  }

  @Override
  public String toString() {
    return "VerifyAnswer[spoken=" + spoken + ", method=" + method + "]";
  }
}
