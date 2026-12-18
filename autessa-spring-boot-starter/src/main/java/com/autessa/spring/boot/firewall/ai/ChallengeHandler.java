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

package com.autessa.spring.boot.firewall.ai;

import com.autessa.generated.model.InspectResponse;
import java.util.List;
import java.util.Optional;

/**
 * Optional: lets {@link AutessaFirewallAdvisor} complete a firewall challenge ("What is today's word?") instead
 * of stopping the step, on the user's message or at a tool call. Declare one bean; the advisor asks it for the
 * person's answer and verifies it with {@link com.autessa.firewall.Firewall#handleChallenge}. On a pass it checks the
 * same step again and does what the new answer says.
 *
 * <pre>{@code
 * @Bean
 * ChallengeHandler challengeHandler(MaskedPrompt ui) {
 *   return c -> ui.askSecret(c.sessionId(), c.prompt());   // your own masked input, never the chat
 * }
 * }</pre>
 *
 * <p><b>Collect the answer in your own input, not as a chat message.</b> The advisor sends it only to the verify
 * endpoint: it never goes into the prompt, a tool's arguments, the conversation history or a log. Return {@link
 * Optional#empty()} to decline. A declined challenge, a wrong answer or a failed verify call stops the step, as it
 * does without a handler: the person gets the policy's safe reply, or the model is told the tool can't be used.
 */
@FunctionalInterface
public interface ChallengeHandler {

  /**
   * The person's answer to {@code challenge}, or empty to decline. Called on the request's thread (user's message) or
   * the thread that runs the tool (tool call); it may block while the person answers.
   */
  Optional<String> answer(Challenge challenge);

  /**
   * A challenge the firewall asked for.
   *
   * @param phase where it came from: {@code USER_INPUT} (the user's message) or {@code TOOL_CALL} (a tool the model
   *     wants to run)
   * @param sessionId the session the advisor used
   * @param subjectId the end user's id, when the request named one
   * @param challengeId the challenge to answer
   * @param prompt what to show the person, for example "What is today's word?"
   * @param methods how the person can answer ({@code WORD_OF_DAY}, {@code PASSPHRASE}, {@code TOTP}, ...)
   * @param verdict the inspect response that asked for it
   */
  record Challenge(
      String phase,
      String sessionId,
      String subjectId,
      String challengeId,
      String prompt,
      List<String> methods,
      InspectResponse verdict) {}
}
