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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Turns a verdict into a {@link Decision}, from the server's instructions or the action table. */
final class Decisions {

  /** The actions this version knows: the words of an agent's firewall config, and ALLOW. */
  private static final Set<String> ACTIONS =
      Set.of("ALLOW", "MONITOR", "REDACT", "VERIFY_FIRST", "WAIT_FOR_APPROVAL", "BLOCK");
  /** The ones a step goes on with as it is. */
  private static final Set<String> GOES_ON = Set.of("ALLOW", "MONITOR");
  private static final Set<String> TYPES = Set.of(
      "pass", "replace", "hold", "stop_turn", "tombstone", "withhold_tools", "synthetic_tool_result");
  private static final JsonNode PHASES = FirewallActions.table().path("phases");
  private static final JsonNode TEXTS = FirewallActions.table().path("texts");

  /** What the model reads when a tool doesn't run, and instead of a result it may not have. */
  static final String TOOL_BLOCKED = TEXTS.path("toolBlocked").asText();
  static final String RESULT_REMOVED = TEXTS.path("resultRemoved").asText();

  private Decisions() {}

  /** @param verdict the server's answer, as it came */
  static Decision decide(JsonNode verdict, String phase, Set<Decision.Can> can) {
    List<JsonNode> items = instructions(verdict, phase);
    JsonNode args = changedArgs(verdict, phase, items);
    if (args != null) {
      if (can.contains(Decision.Can.CHANGE_ARGS)) {
        return new Decision(true, Trees.map(args), null, null, null, null, false, List.of());
      }
      items = items.subList(1, items.size());
    }
    JsonNode waits = items.stream().filter(i -> is(i, "hold")).findFirst().orElse(null);
    if (waits != null) {
      Decision.Can needed = Decision.Can.valueOf(waits.get("kind").asText());
      if (!can.contains(needed) || text(waits.get("id")) == null) {
        // "otherwise" replaces the whole list. One that waits or passes would be no way out, so that is a BLOCK too.
        JsonNode other = waits.get("otherwise");
        items = readable(other) && list(other).stream().noneMatch(o -> is(o, "hold") || is(o, "pass"))
            ? list(other)
            : notUnderstood(phase, verdict);
      }
    }
    // Text for the person has no place at a tool's step, nor arguments anywhere else.
    boolean toolStep = "TOOL_CALL".equals(phase) || "TOOL_RESULT".equals(phase);
    if (items.stream().anyMatch(i -> is(i, "replace") && (toolStep || i.hasNonNull("args")))) {
      items = notUnderstood(phase, verdict);
    }

    boolean tools = "TOOL_DEFINITIONS".equals(phase);
    boolean proceed = true;
    boolean stopTurn = false;
    Decision.Hold hold = null;
    String reply = null;
    String tombstone = null;
    String toolResult = null;
    Set<String> withheld = new LinkedHashSet<>();
    for (JsonNode i : items) {
      String text = text(i.get("text"));
      switch (i.get("type").asText()) {
        case "pass" -> {
          continue;
        }
        case "withhold_tools" -> {
          List<String> named = strings(i.get("tools"));
          withheld.addAll(named);
          if (!named.isEmpty() && tools) {
            continue;
          }
          // Told to withhold tools but not which ones: use none of them. At any other step, nothing may go on with this.
        }
        case "hold" -> hold = new Decision.Hold(Decision.Wait.valueOf(i.get("kind").asText()), text(i.get("id")));
        case "stop_turn" -> stopTurn = true;
        case "replace" -> reply = text != null ? text : safeReply(verdict);
        case "tombstone" -> tombstone = text != null ? text : TEXTS.path("messageRemoved").asText();
        default -> toolResult = text != null ? text : "TOOL_RESULT".equals(phase) ? RESULT_REMOVED : TOOL_BLOCKED;
      }
      proceed = false;
    }
    // The server's own list counts whatever the action is.
    if (tools && !recordedOnly(verdict)) {
      withheld.addAll(strings(verdict.get("withheldTools")));
    }
    return new Decision(proceed, null, hold, reply, tombstone, toolResult, stopTurn, List.copyOf(withheld));
  }

  /** The server's instructions, else the action table's. Whatever can't be read, or contradicts the action, stops the step. */
  private static List<JsonNode> instructions(JsonNode verdict, String phase) {
    JsonNode action = verdict.get("action");
    if (action == null || !action.isTextual() || !ACTIONS.contains(action.asText())) {
      return notUnderstood(phase, verdict);
    }
    JsonNode sent = verdict.get("instructions");
    List<JsonNode> items;
    if (sent != null && !sent.isNull()) {
      if (!readable(sent)) {
        return notUnderstood(phase, verdict);
      }
      items = list(sent);
    } else if (recordedOnly(verdict)) {
      items = List.of(JsonNodeFactory.instance.objectNode().put("type", "pass"));
    } else {
      items = fromTable(action.asText(), phase, verdict);
    }
    // Only a caller's voice is passed on whatever was found: what was heard counts at the next tool call.
    if (is(items.get(0), "pass") && !GOES_ON.contains(action.asText()) && !recordedOnly(verdict)
        && !"VOICE".equals(phase)) {
      return notUnderstood(phase, verdict);
    }
    return items;
  }

  /** The arguments of a call that goes ahead changed: a replace with args, then what to do for code that can't change them. */
  private static JsonNode changedArgs(JsonNode verdict, String phase, List<JsonNode> items) {
    JsonNode first = items.get(0);
    if (!"TOOL_CALL".equals(phase) || !"REDACT".equals(verdict.path("action").asText()) || !is(first, "replace")
        || !first.path("args").isObject()) {
      return null;
    }
    List<JsonNode> rest = items.subList(1, items.size());
    return !rest.isEmpty() && rest.stream().allMatch(i -> is(i, "synthetic_tool_result")) ? first.get("args") : null;
  }

  /** What an answer that can't be followed comes down to: a BLOCK, and for tool definitions, no tools at all. */
  private static List<JsonNode> notUnderstood(String phase, JsonNode verdict) {
    return "TOOL_DEFINITIONS".equals(phase)
        ? List.of(JsonNodeFactory.instance.objectNode().put("type", "withhold_tools"))
        : fromTable("BLOCK", phase, verdict);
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

  /** True when every instruction, and every one inside a hold's "otherwise", is one this version can follow. */
  private static boolean readable(JsonNode items) {
    if (items == null || !items.isArray() || items.isEmpty()) {
      return false;
    }
    for (JsonNode i : items) {
      if (!i.path("type").isTextual() || !TYPES.contains(i.get("type").asText())) {
        return false;
      }
      // "pass" means do nothing, so next to something else the list contradicts itself.
      if (is(i, "pass") && items.size() > 1) {
        return false;
      }
      if (is(i, "hold") && !isText(i.get("kind"), "VERIFY") && !isText(i.get("kind"), "APPROVE")) {
        return false;
      }
      if (i.hasNonNull("otherwise") && !readable(i.get("otherwise"))) {
        return false;
      }
    }
    return true;
  }

  /** Only a real false counts: anything else is enforced. */
  private static boolean recordedOnly(JsonNode verdict) {
    JsonNode enforced = verdict.get("enforced");
    return enforced != null && enforced.isBoolean() && !enforced.asBoolean();
  }

  private static boolean is(JsonNode instruction, String type) {
    return isText(instruction.get("type"), type);
  }

  private static boolean isText(JsonNode v, String text) {
    return v != null && v.isTextual() && v.asText().equals(text);
  }

  private static String safeReply(JsonNode verdict) {
    String reply = text(verdict.get("safeReply"));
    return reply != null ? reply : Decision.DEFAULT_SAFE_REPLY;
  }

  private static String text(JsonNode v) {
    return v != null && v.isTextual() && !Trees.blank(v.asText()) ? v.asText() : null;
  }

  private static List<JsonNode> list(JsonNode array) {
    List<JsonNode> out = new ArrayList<>();
    array.forEach(out::add);
    return out;
  }

  private static List<String> strings(JsonNode array) {
    List<String> out = new ArrayList<>();
    if (array != null && array.isArray()) {
      for (JsonNode v : array) {
        if (v.isTextual() && !v.asText().isEmpty()) {
          out.add(v.asText());
        }
      }
    }
    return out;
  }
}
