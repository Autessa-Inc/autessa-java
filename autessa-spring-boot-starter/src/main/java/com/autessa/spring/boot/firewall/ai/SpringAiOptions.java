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
import java.util.Map;
import java.util.Set;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

/**
 * Changes the tools of a request. Spring AI 1.x copies options with {@code copy()} and setters; Spring AI 2 removed both
 * for {@code mutate()...build()}, and has no tool names. The starter is built against 1.x and also runs on 2, so the 2.x
 * way is reached by reflection.
 */
final class SpringAiOptions {

  private SpringAiOptions() {}

  static Set<String> toolNames(ToolCallingChatOptions options) {
    try {
      return options.getToolNames() == null ? Set.of() : options.getToolNames();
    } catch (NoSuchMethodError | AbstractMethodError e) {
      return Set.of();
    }
  }

  /**
   * A copy of {@code options} with these tools, or {@code null} when it can't be made.
   *
   * @param names the tools named by name, or {@code null} to leave them as they are
   * @param toolContext the tool context, or {@code null} to leave it as it is
   */
  static ChatOptions with(
      ToolCallingChatOptions options, List<ToolCallback> callbacks, Set<String> names, Map<String, Object> toolContext) {
    try {
      ChatOptions copied = options.copy();
      if (copied instanceof ToolCallingChatOptions out) {
        out.setToolCallbacks(callbacks);
        if (names != null) {
          out.setToolNames(names);
        }
        if (toolContext != null) {
          out.setToolContext(toolContext);
        }
        return out;
      }
      return null;
    } catch (NoSuchMethodError | AbstractMethodError e) {
      // Spring AI 2.
    }
    try {
      Object builder = ToolCallingChatOptions.class.getMethod("mutate").invoke(options);
      Class<?> builderType = Class.forName(ToolCallingChatOptions.class.getName() + "$Builder");
      builderType.getMethod("toolCallbacks", List.class).invoke(builder, callbacks);
      if (toolContext != null) {
        builderType.getMethod("toolContext", Map.class).invoke(builder, toolContext);
      }
      return builderType.getMethod("build").invoke(builder) instanceof ToolCallingChatOptions out ? out : null;
    } catch (ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }
}
