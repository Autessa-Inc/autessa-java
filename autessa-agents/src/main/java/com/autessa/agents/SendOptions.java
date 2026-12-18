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

package com.autessa.agents;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Options for one turn.
 *
 * <pre>{@code
 * SendOptions o = new SendOptions().environmentVariable("region", "west").outputMode(SendOptions.OutputMode.TEXT);
 * agents.send(conversationId, "Where is A1?", List.of(), o);
 * }</pre>
 */
public final class SendOptions {

  /** How the agent answers. */
  public enum OutputMode {
    TEXT,
    AUDIO
  }

  private final Map<String, String> environmentVariables = new LinkedHashMap<>();
  private final Map<String, String> promptVariables = new LinkedHashMap<>();
  private OutputMode outputMode;

  /** A variable the agent's tools can read. */
  public SendOptions environmentVariable(String name, String value) {
    environmentVariables.put(name, value);
    return this;
  }

  public SendOptions environmentVariables(Map<String, String> variables) {
    environmentVariables.putAll(variables);
    return this;
  }

  /** A value for one of the prompt's template variables. */
  public SendOptions promptVariable(String name, String value) {
    promptVariables.put(name, value);
    return this;
  }

  public SendOptions promptVariables(Map<String, String> variables) {
    promptVariables.putAll(variables);
    return this;
  }

  public SendOptions outputMode(OutputMode outputMode) {
    this.outputMode = outputMode;
    return this;
  }

  Map<String, String> environmentVariables() {
    return environmentVariables;
  }

  Map<String, String> promptVariables() {
    return promptVariables;
  }

  OutputMode outputMode() {
    return outputMode;
  }
}
