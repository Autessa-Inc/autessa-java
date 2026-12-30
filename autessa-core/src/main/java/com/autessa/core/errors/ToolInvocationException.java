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

package com.autessa.core.errors;

import com.autessa.generated.model.StoppedToolCall;
import java.util.Map;

/**
 * An agent tool reported an error, or the call was stopped ({@code isError: true}). {@link #getDetails()} has its
 * output.
 */
public class ToolInvocationException extends AutessaException {

  private static final long serialVersionUID = 1L;

  private final transient StoppedToolCall stopped;

  public ToolInvocationException(String toolName, String message, Map<String, Object> details) {
    this(toolName, message, details, null);
  }

  public ToolInvocationException(
      String toolName, String message, Map<String, Object> details, StoppedToolCall stopped) {
    super(200, "TOOL_ERROR", "Tool " + toolName + " failed: " + message, null, null, details);
    this.stopped = stopped;
  }

  /**
   * Set when the call was stopped: why, and the verification to run when the person has to verify first. Null when the
   * tool itself reported an error.
   */
  public StoppedToolCall getStopped() {
    return stopped;
  }
}
