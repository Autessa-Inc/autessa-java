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

package com.autessa.cdk.harness;

import com.fasterxml.jackson.databind.JsonNode;

/** What one tool run did. */
public final class RunResult {

  private final JsonNode raw;

  RunResult(JsonNode raw) {
    this.raw = raw;
  }

  public boolean ok() {
    return raw.path("ok").asBoolean();
  }

  /** What the script passed to {@code response.setResponse}, as text, or null. */
  public String response() {
    return raw.path("response").isNull() ? null : raw.path("response").asText();
  }

  /** The response parsed as JSON. A null node when it isn't JSON. */
  public JsonNode json() {
    return raw.path("json");
  }

  public String error() {
    return raw.path("error").isNull() ? null : raw.path("error").asText();
  }

  /** {@code JS_SYNTAX_ERROR}, {@code JS_REFERENCE_ERROR}, {@code JS_TYPE_ERROR}, {@code SCRIPT_TIMEOUT} or {@code UNKNOWN_ERROR}. */
  public String errorCategory() {
    return raw.path("errorCategory").isNull() ? null : raw.path("errorCategory").asText();
  }

  public JsonNode logs() {
    return raw.path("logs");
  }

  public JsonNode calls() {
    return raw.path("calls");
  }

  public JsonNode changes() {
    return raw.path("changes");
  }

  /** Calls no stub answered. */
  public JsonNode unstubbed() {
    return raw.path("unstubbed");
  }
}
