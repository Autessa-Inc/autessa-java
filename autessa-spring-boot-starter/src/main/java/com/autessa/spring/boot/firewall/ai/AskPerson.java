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

import com.autessa.firewall.VerifyAnswer;
import com.autessa.firewall.VerifyQuestion;

/**
 * Optional: lets {@link AutessaFirewallAdvisor} ask a person to verify ("What is today's word?") within the chat call,
 * instead of stopping the step. Declare one bean:
 *
 * <pre>{@code
 * @Bean
 * AskPerson askPerson(MaskedPrompt ui) {
 *   return (conversationId, subjectId, q) -> VerifyAnswer.of(ui.askSecret(conversationId, q.prompt()));
 * }
 * }</pre>
 *
 * <p>The advisor has the answer verified and checks the same step again, and that answer decides. After a wrong one it
 * asks again with one try less, until the person is locked out. For one request only, pass an {@link
 * com.autessa.firewall.AskToVerify} as {@link AutessaFirewallAdvisor#ASK} instead.
 *
 * <p><b>Ask outside the conversation:</b> in your own masked input, never as a chat message. The answer goes only to
 * Autessa's verify endpoint: it never goes into the prompt, a tool's arguments, the conversation history or a log.
 */
@FunctionalInterface
public interface AskPerson {

  /**
   * Waits for the person's answer. It runs in a thread of its own, which is interrupted when nobody waits any more ({@link
   * VerifyQuestion#over()}), so nothing that belongs to the request's thread is there.
   *
   * @param conversationId the conversation id the app gave the advisor
   * @param subjectId the person, or {@code null}
   * @return the answer, or {@code null} for never mind: it doesn't count as a wrong answer, and the step stays stopped
   */
  VerifyAnswer ask(String conversationId, String subjectId, VerifyQuestion question) throws Exception;
}
