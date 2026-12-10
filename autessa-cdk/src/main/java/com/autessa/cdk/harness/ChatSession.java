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
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * A local conversation with one of the project's agents, in the local runner: the agent's tools run on the fake.
 *
 * <p>With {@link Models#AUTESSA} each model turn goes to Autessa's models through {@link Harness#modelTurns}; with
 * {@link Models#STUB} replies come from {@code agents} stubs (or a placeholder), with no key and no network. The agent
 * loop itself lives in the shared local runner, so every CDK behaves the same.
 */
public final class ChatSession {

  /** Where model turns come from. */
  public enum Models {
    AUTESSA,
    STUB;

    /** {@code autessa} or {@code stub}. */
    public static Models parse(String value) {
      if (value == null || value.isBlank()) {
        return AUTESSA;
      }
      try {
        return valueOf(value.strip().toUpperCase(Locale.ROOT));
      } catch (IllegalArgumentException e) {
        throw new IllegalArgumentException("models must be autessa or stub. Got: " + value);
      }
    }
  }

  /**
   * One agent turn, as the shared core reports it.
   *
   * @param reply the agent's answer; the firewall policy's safe reply when {@code blocked}
   * @param stopReason {@code end_turn}, {@code blocked}, {@code max_iterations}, {@code error} or the model's own
   * @param error why the turn failed, or null (for example {@code The model turn failed (503).})
   * @param toolCalls each {@code {id, name, tool, arguments, ok, result, error}}, already run in the local runner
   * @param turns model turns this message took
   */
  public record Turn(
      String conversationId,
      String reply,
      boolean blocked,
      String stopReason,
      String error,
      String errorCategory,
      List<JsonNode> toolCalls,
      int turns,
      List<String> logs) {

    public boolean ok() {
      return error == null;
    }
  }

  private final Harness harness;
  private final String agent;
  private final Models models;
  private String conversationId;
  private String appUserEmail;

  ChatSession(Harness harness, String agent, Models models, JsonNode devDoc) {
    this.harness = harness;
    this.agent = Objects.requireNonNull(agent, "agent");
    this.models = models == null ? Models.AUTESSA : models;
    harness.call("agentInfo", agent);
    if (devDoc != null && devDoc.isObject()) {
      // The dev seed's sample rows, clock and run steps apply here too.
      harness.call("devInit", devDoc, List.of());
    }
  }

  public Models models() {
    return models;
  }

  /** The conversation's id once a message has been sent. */
  public String conversationId() {
    return conversationId;
  }

  /** The signed-in app user the agent sees, for agents that read it. Null for none. */
  public ChatSession appUser(String email) {
    this.appUserEmail = email == null || email.isBlank() ? null : email.strip();
    return this;
  }

  /** Sends one message and returns the finished turn, with every tool call it ran. Each send continues the conversation. */
  public Turn send(String message) {
    ObjectNode opts = Harness.object();
    opts.put("models", models.name().toLowerCase(Locale.ROOT));
    if (conversationId != null) {
      opts.put("conversationId", conversationId);
    }
    if (appUserEmail != null) {
      opts.putObject("appUser").put("email", appUserEmail);
    }
    JsonNode r = harness.call("chat", agent, message, opts);
    conversationId = r.path("conversationId").asText(null);
    List<JsonNode> calls = new ArrayList<>();
    r.path("toolCalls").forEach(calls::add);
    List<String> logs = new ArrayList<>();
    r.path("logs").forEach(l -> logs.add(l.asText()));
    return new Turn(
        conversationId,
        text(r, "reply"),
        r.path("blocked").asBoolean(false),
        text(r, "stopReason"),
        text(r, "error"),
        text(r, "errorCategory"),
        List.copyOf(calls),
        r.path("turns").asInt(0),
        List.copyOf(logs));
  }

  private static String text(JsonNode r, String field) {
    JsonNode v = r.get(field);
    return v == null || v.isNull() ? null : v.asText();
  }
}
