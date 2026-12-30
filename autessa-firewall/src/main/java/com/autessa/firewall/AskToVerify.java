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

/**
 * Asks the person, outside the conversation: a masked field, a separate voice turn or the keypad. What they answer is a
 * secret, so never put it in the model's messages, the chat history or your logs.
 *
 * <pre>{@code
 * AskToVerify ask = q -> VerifyAnswer.of(askMasked(q.prompt()));
 * }</pre>
 */
@FunctionalInterface
public interface AskToVerify {

  /**
   * Waits for the person's answer. It runs in a thread of its own, which is interrupted when nobody waits any more, so
   * read what belongs to the request's thread (the signed-in user, for example) before.
   *
   * @return the answer, or {@code null} for never mind: nothing is sent then, and it doesn't count as a wrong answer
   * @throws Exception when they couldn't be asked. The step stays stopped
   */
  VerifyAnswer ask(VerifyQuestion question) throws Exception;
}
