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

package com.autessa.firewall;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The calls and results that the firewall held until the person verifies, in this process, so that no fail setting lets the
 * same step go ahead when Autessa can't be reached. Only an answer that lets it go ahead ends that.
 */
final class HeldSteps {

  /** Conversations with a held step that are remembered. The least recently used goes first. */
  static final int MAX_CONVERSATIONS = 10_000;
  /** How much is remembered of one conversation, in characters. Past it, every step of that conversation counts as held. */
  static final int MAX_CHARS = 10_000;

  private final Map<Object, Held> conversations = new LinkedHashMap<>(16, 0.75f, true);

  private static final class Held {
    final Set<List<String>> steps = new HashSet<>();
    int chars;
    /** There were too many to remember one by one. */
    boolean every;
  }

  /** A check of a tool call, or of what the tool returned. */
  record Step(Object conversation, List<String> key) {

    /** The step that a request to check is about, or {@code null} for any other check. */
    static Step of(JsonNode body, String conversationId) {
      String phase = body.path("phase").asText("");
      String tool = body.path("toolName").asText("");
      if (!(phase.equals("TOOL_CALL") || phase.equals("TOOL_RESULT")) || tool.isEmpty()) {
        return null;
      }
      JsonNode args = body.path("args");
      return new Step(
          List.of(body.path("firewallId").asText(""), conversationId == null ? "" : conversationId,
              body.path("subjectId").asText("")),
          List.of(phase, body.path("toolServer").asText(""), tool,
              Trees.canonical(args.isObject() ? args : Trees.of(Map.of()))));
    }

    private int size() {
      return key.stream().mapToInt(String::length).sum();
    }
  }

  synchronized void hold(Step step) {
    Held held = conversations.computeIfAbsent(step.conversation, c -> new Held());
    if (conversations.size() > MAX_CONVERSATIONS) {
      Iterator<Object> oldest = conversations.keySet().iterator();
      oldest.next();
      oldest.remove();
    }
    if (held.every || !held.steps.add(step.key)) {
      return;
    }
    held.chars += step.size();
    if (held.chars > MAX_CHARS) {
      held.every = true;
      held.steps.clear();
    }
  }

  synchronized boolean has(Step step) {
    Held held = conversations.get(step.conversation);
    return held != null && (held.every || held.steps.contains(step.key));
  }

  /** The firewall let this step go ahead. */
  synchronized void release(Step step) {
    Held held = conversations.get(step.conversation);
    if (held == null || !held.steps.remove(step.key)) {
      return;
    }
    held.chars -= step.size();
    if (held.steps.isEmpty()) {
      conversations.remove(step.conversation);
    }
  }
}
