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

import java.util.Objects;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;

/**
 * Wraps Spring AI's {@link ToolCallbackResolver} so a tool the model's tool execution looks up by name is checked
 * too. Spring AI resolves a tool by name when the request names it with {@code toolNames(...)}, and also when the
 * model calls a tool that isn't on the request (one the firewall withheld, one from the history, or a made-up
 * call); those would otherwise run unchecked.
 *
 * <p>In a turn {@link AutessaFirewallAdvisor} handled, a tool the request names is checked like the request's other
 * tools (TOOL_CALL and TOOL_RESULT), and a tool the request doesn't carry doesn't run: the model gets the blocked
 * message. Outside such a turn (a {@code ChatClient} without the advisor) the tool runs as before. The starter
 * wraps the application's resolver bean for you.
 */
public final class FirewallToolCallbackResolver implements ToolCallbackResolver {

  private final ToolCallbackResolver delegate;

  public FirewallToolCallbackResolver(ToolCallbackResolver delegate) {
    this.delegate = Objects.requireNonNull(delegate, "delegate");
  }

  @Override
  public ToolCallback resolve(String toolName) {
    ToolCallback found = delegate.resolve(toolName);
    return found == null || found instanceof Resolved ? found : new Resolved(found);
  }

  /** A tool found by name: checked when the call is part of a turn the advisor handled. */
  static final class Resolved implements ToolCallback {
    final ToolCallback tool;

    Resolved(ToolCallback tool) {
      this.tool = tool;
    }

    @Override
    public ToolDefinition getToolDefinition() {
      return tool.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
      return tool.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
      return tool.call(toolInput);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
      Object turn = toolContext == null || toolContext.getContext() == null
          ? null : toolContext.getContext().get(AutessaFirewallAdvisor.TOOL_TURN);
      if (turn instanceof AutessaFirewallAdvisor.TurnRef ref) {
        return ref.callResolved(tool, toolInput, toolContext);
      }
      return tool.call(toolInput, toolContext);
    }
  }
}
