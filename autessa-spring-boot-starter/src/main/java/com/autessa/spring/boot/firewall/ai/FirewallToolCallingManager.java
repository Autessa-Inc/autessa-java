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

import java.util.List;
import java.util.Objects;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * Wraps Spring AI's {@link ToolCallingManager} for the turns {@link AutessaFirewallAdvisor} handles:
 *
 * <ul>
 *   <li>When something had to be taken out of a tool call, the conversation's history gets the arguments the tool ran
 *       with, in place of the ones the model sent. So what was taken out isn't kept, or sent to the model again.
 *   <li>Every tool the model's tool execution runs is checked, also one that is only on the chat model's own options.
 *   <li>The model only gets the tools it may have, each time it is called.
 * </ul>
 *
 * <p>The starter wraps the application's bean for you. When you build a chat model or a {@code ToolCallAdvisor} yourself,
 * give it {@code new FirewallToolCallingManager(yours)}. Outside a turn of the advisor it changes nothing.
 */
public final class FirewallToolCallingManager implements ToolCallingManager {

  private final ToolCallingManager delegate;

  public FirewallToolCallingManager(ToolCallingManager delegate) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
  }

  @Override
  public List<ToolDefinition> resolveToolDefinitions(ToolCallingChatOptions options) {
    List<ToolDefinition> all = delegate.resolveToolDefinitions(options);
    FirewallTurn turn = FirewallTurn.of(options);
    return turn == null ? all : turn.offered(all);
  }

  @Override
  public ToolExecutionResult executeToolCalls(Prompt prompt, ChatResponse response) {
    FirewallTurn turn = FirewallTurn.of(prompt.getOptions());
    if (turn == null) {
      return delegate.executeToolCalls(prompt, response);
    }
    turn.historyIsCleaned();
    ToolExecutionResult done = delegate.executeToolCalls(turn.withEveryToolChecked(prompt), response);
    return ToolExecutionResult.builder()
        .conversationHistory(turn.cleaned(done.conversationHistory()))
        .returnDirect(done.returnDirect())
        .build();
  }
}
