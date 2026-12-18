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

import com.autessa.core.FirewallActions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Turns a verdict into a {@link Decision}, from the server's instructions or the action table. */
final class Decisions {

  private static final Set<String> KNOWN = Set.of(
      "pass", "replace", "hold", "stop_turn", "tombstone", "withhold_tools", "synthetic_tool_result");
  private static final JsonNode PHASES = FirewallActions.table().path("phases");
  private static final JsonNode TEXTS = FirewallActions.table().path("texts");

  private Decisions() {}

  /** @param verdict the verdict as the server's own field names */
  static Decision decide(JsonNode verdict, String checkedPhase, Set<Decision.Wait> canWaitFor) {
    String phase = checkedPhase == null ? null : checkedPhase.toUpperCase(Locale.ROOT);
    List<JsonNode> items = instructions(verdict, phase);
    for (JsonNode i : items) {
      if (!"hold".equals(i.path("type").asText())) {
        continue;
      }
      if (canWaitFor.stream().noneMatch(w -> w.name().equals(i.path("kind").asText()))) {
        // "otherwise" replaces the whole list. A hold inside it would be no way out, so that is a BLOCK too.
        JsonNode other = i.get("otherwise");
        items = readable(other) && list(other).stream().noneMatch(o -> is(o, "hold") || is(o, "pass"))
            ? list(other)
            : fromTable("BLOCK", phase, verdict);
      }
      break;
    }

    boolean proceed = true;
    boolean stopTurn = false;
    Decision.Hold hold = null;
    String reply = null;
    String tombstone = null;
    String toolResult = null;
    List<String> withheld = new ArrayList<>();
    for (JsonNode i : items) {
      String text = text(i.get("text"));
      switch (i.path("type").asText()) {
        case "pass" -> {
          continue;
        }
        case "withhold_tools" -> {
          List<String> named = strings(i.get("tools"));
          withheld.addAll(named);
          if (!named.isEmpty()) {
            continue;
          }
          // Told to withhold tools but not which ones: use none of them.
        }
        case "hold" -> hold = new Decision.Hold(Decision.Wait.valueOf(i.path("kind").asText()), text(i.get("id")));
        case "stop_turn" -> stopTurn = true;
        case "replace" -> reply = text != null ? text : safeReply(verdict);
        case "tombstone" -> tombstone = text != null ? text : TEXTS.path("messageRemoved").asText();
        default -> toolResult = text != null ? text
            : TEXTS.path("TOOL_RESULT".equals(phase) ? "resultRemoved" : "toolBlocked").asText();
      }
      proceed = false;
    }
    return new Decision(proceed, hold, reply, tombstone, toolResult, stopTurn, withheld);
  }

  /** The server's instructions, else the action table's. A list with anything unknown in it is a BLOCK. */
  private static List<JsonNode> instructions(JsonNode verdict, String phase) {
    JsonNode sent = verdict.get("instructions");
    if (sent != null && !sent.isNull()) {
      return readable(sent) ? list(sent) : fromTable("BLOCK", phase, verdict);
    }
    JsonNode enforced = verdict.get("enforced");
    if (enforced != null && enforced.isBoolean() && !enforced.asBoolean()) {
      return List.of(JsonNodeFactory.instance.objectNode().put("type", "pass"));
    }
    String action = text(verdict.get("action"));
    List<JsonNode> items = fromTable(action == null ? "BLOCK" : action, phase, verdict);
    // The server can withhold a tool on a milder action too, so its list counts whatever the action is.
    if ("TOOL_DEFINITIONS".equals(phase) && !strings(verdict.get("withheldTools")).isEmpty()
        && items.stream().noneMatch(i -> is(i, "withhold_tools"))) {
      return fromTable("BLOCK", phase, verdict);
    }
    return items;
  }

  /** The action table's instructions. An action or phase the table doesn't have is a BLOCK. */
  private static List<JsonNode> fromTable(String action, String phase, JsonNode verdict) {
    // Without a phase, use the one whose BLOCK stops the most: the turn ends with the safe reply.
    JsonNode row = PHASES.path(phase != null && PHASES.has(phase) ? phase : "USER_INPUT").path("actions");
    JsonNode block = row.path("BLOCK");
    JsonNode cell = row.has(action) ? row.get(action) : block;
    if (!cell.has("instructions")) {
      cell = row.path(cell.path("actsAs").asText("BLOCK"));
    }
    if (!cell.has("instructions")) {
      cell = block;
    }
    List<JsonNode> out = new ArrayList<>();
    cell.get("instructions").forEach(i -> out.add(fill(i, verdict)));
    return out;
  }

  private static JsonNode fill(JsonNode i, JsonNode verdict) {
    ObjectNode out = JsonNodeFactory.instance.objectNode().put("type", i.path("type").asText());
    String kind = text(i.get("kind"));
    if (kind != null) {
      out.put("kind", kind);
    }
    String key = text(i.get("textKey"));
    if (key != null) {
      out.put("text", key.equals("safeReply") ? safeReply(verdict) : TEXTS.path(key).asText());
    }
    if (is(i, "hold")) {
      out.put("id", "APPROVE".equals(kind)
          ? text(verdict.get("eventId")) : text(verdict.path("challenge").get("challengeId")));
    }
    if (is(i, "withhold_tools")) {
      ArrayNode tools = out.putArray("tools");
      strings(verdict.get("withheldTools")).forEach(tools::add);
    }
    if (i.has("otherwise")) {
      ArrayNode other = out.putArray("otherwise");
      i.get("otherwise").forEach(o -> other.add(fill(o, verdict)));
    }
    return out;
  }

  /** True when every instruction, and every one inside a hold's "otherwise", is one this client can follow. */
  private static boolean readable(JsonNode items) {
    if (items == null || !items.isArray() || items.isEmpty()) {
      return false;
    }
    for (JsonNode i : items) {
      JsonNode other = i.get("otherwise");
      if (!i.path("type").isTextual() || !KNOWN.contains(i.get("type").asText())
          || (other != null && !other.isNull() && !readable(other))) {
        return false;
      }
    }
    return true;
  }

  private static boolean is(JsonNode instruction, String type) {
    return type.equals(instruction.path("type").asText());
  }

  private static String safeReply(JsonNode verdict) {
    String reply = text(verdict.get("safeReply"));
    return reply != null ? reply : Decision.DEFAULT_SAFE_REPLY;
  }

  private static String text(JsonNode v) {
    return v != null && v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
  }

  private static List<JsonNode> list(JsonNode array) {
    List<JsonNode> out = new ArrayList<>();
    array.forEach(out::add);
    return out;
  }

  private static List<String> strings(JsonNode array) {
    List<String> out = new ArrayList<>();
    if (array != null && array.isArray()) {
      array.forEach(v -> out.add(v.asText()));
    }
    return out;
  }
}
