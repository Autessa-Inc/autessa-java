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

package com.autessa.evals;

import com.autessa.generated.model.TranscriptTurn;
import java.util.LinkedHashMap;
import java.util.Map;

/** Short helpers for transcript turns. */
public final class Turns {

  private Turns() {}

  public static TranscriptTurn user(String content) {
    return new TranscriptTurn().role("USER").content(content);
  }

  public static TranscriptTurn assistant(String content) {
    return new TranscriptTurn().role("ASSISTANT").content(content);
  }

  public static TranscriptTurn toolCall(String toolName, Map<String, String> arguments) {
    return new TranscriptTurn().role("TOOL_CALL").toolName(toolName).arguments(new LinkedHashMap<>(arguments));
  }

  public static TranscriptTurn toolResult(String toolName, String result) {
    return new TranscriptTurn().role("TOOL_RESULT").toolName(toolName).result(result);
  }
}
