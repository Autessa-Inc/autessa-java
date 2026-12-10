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

import com.autessa.core.AutessaClient;
import com.autessa.core.errors.AutessaException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Objects;
import java.util.function.Function;

/**
 * One model turn on Autessa's models, for a local agent run: {@code POST /clients/agents/model-turn} with
 * {@code {model, instructions, messages, tools}}. The shared local runner builds the request, runs the tool calls
 * locally and decides what each answer means; this class only does the HTTP.
 *
 * <p>It answers {@code {status, body}}, the core's {@code ModelTurnAnswer}: the HTTP status (0 when there was no
 * response) and the parsed body. It never throws for a failed turn: the core turns the status into the message the
 * run stops with.
 *
 * <p>The key is a developer key made by a company admin (the free key, if you signed up yourself), an API key
 * with the "Run agents locally" permission, or a stage's deploy key with it. It never goes into project files.
 */
public final class ModelTurnClient implements Function<JsonNode, JsonNode> {

  public static final String PATH = "/clients/agents/model-turn";

  private final AutessaClient client;

  public ModelTurnClient(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("harness");
  }

  /** Sends one turn and returns {@code {status, body}}. */
  @Override
  public JsonNode apply(JsonNode request) {
    ObjectNode answer = Harness.object();
    try {
      answer.put("status", 200);
      answer.set("body", client.post(PATH, request, JsonNode.class));
    } catch (AutessaException e) {
      answer.put("status", e.getStatus());
      ObjectNode error = answer.putObject("body").putObject("error");
      if (e.getCode() != null) {
        error.put("code", e.getCode());
      }
      error.put("message", e.getErrorMessage() != null ? e.getErrorMessage() : String.valueOf(e.getMessage()));
    } catch (RuntimeException e) {
      answer.put("status", 0);
      answer.putObject("body").putObject("error").put("message", String.valueOf(e.getMessage()));
    }
    return answer;
  }
}
