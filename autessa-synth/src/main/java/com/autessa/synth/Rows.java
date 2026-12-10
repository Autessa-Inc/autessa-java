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

package com.autessa.synth;

import com.autessa.generated.model.EvalGradeRequest;
import com.autessa.generated.model.TranscriptTurn;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Generated rows as plain data, for other tools. Nothing here calls Autessa. */
final class Rows {

  private static final ObjectMapper JSON = new ObjectMapper();

  /** The keys a table cell carries its value in, in the order they are read. */
  private static final String[] VALUE_KEYS = {
    "textValue", "integerValue", "floatValue", "booleanValue", "multiSelectValue", "filePath", "variableValue"
  };

  private Rows() {}

  static List<Map<String, Object>> plain(List<? extends Map<String, ?>> rows) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (rows == null) {
      return out;
    }
    for (Map<String, ?> row : rows) {
      Map<String, Object> r = new LinkedHashMap<>();
      row.forEach((k, v) -> r.put(k, cell(v)));
      out.add(r);
    }
    return out;
  }

  /** A cell in the table shape ({@code {columnType, textValue}}) becomes its value; anything else stays. */
  private static Object cell(Object v) {
    if (v instanceof JsonNode n) {
      v = JSON.convertValue(n, Object.class);
    } else if (v != null && v.getClass().getName().startsWith("com.autessa.generated.")) {
      // A typed table cell, as preview returns them.
      v = JSON.convertValue(v, Object.class);
    }
    if (v instanceof Map<?, ?> m && isCell(m)) {
      for (String k : VALUE_KEYS) {
        if (m.get(k) != null) {
          return m.get(k);
        }
      }
      return null;
    }
    return v;
  }

  /** A map is a table cell when it names a column type, or holds nothing but one value key. */
  private static boolean isCell(Map<?, ?> m) {
    if (m.containsKey("columnType")) {
      return true;
    }
    if (m.size() != 1) {
      return false;
    }
    String only = String.valueOf(m.keySet().iterator().next());
    for (String k : VALUE_KEYS) {
      if (k.equals(only)) {
        return true;
      }
    }
    return false;
  }

  static List<EvalGradeRequest> evalCases(List<Map<String, Object>> rows, EvalCaseMapping m) {
    List<EvalGradeRequest> out = new ArrayList<>();
    int i = 0;
    for (Map<String, Object> row : rows) {
      i++;
      String where = "Row " + i;
      EvalGradeRequest r = new EvalGradeRequest();
      r.agentInstructions(
          m.agentInstructions != null ? m.agentInstructions : text(row, m.agentInstructionsColumn, where, true));
      List<TranscriptTurn> turns = new ArrayList<>();
      if (m.turns != null) {
        for (Object t : list(row.get(m.turns), where + ", column " + m.turns)) {
          if (!(t instanceof Map<?, ?> turn) || turn.get("role") == null) {
            throw new IllegalArgumentException(where + ", column " + m.turns + ": each turn needs a role and content.");
          }
          turns.add(
              new TranscriptTurn()
                  .role(String.valueOf(turn.get("role")).toUpperCase(Locale.ROOT))
                  .content(turn.get("content") == null ? null : String.valueOf(turn.get("content"))));
        }
      } else {
        turns.add(new TranscriptTurn().role("USER").content(text(row, m.userMessage, where, true)));
        if (m.assistantMessage != null) {
          String answer = text(row, m.assistantMessage, where, false);
          if (answer != null) {
            turns.add(new TranscriptTurn().role("ASSISTANT").content(answer));
          }
        }
      }
      r.turns(turns);
      if (m.expectedOutcome != null) {
        r.expectedOutcome(text(row, m.expectedOutcome, where, false));
      }
      if (m.externalId != null) {
        r.externalId(text(row, m.externalId, where, false));
      }
      out.add(r);
    }
    return out;
  }

  private static String text(Map<String, Object> row, String column, String where, boolean required) {
    Object v = row.get(column);
    if (v == null || String.valueOf(v).isBlank()) {
      if (required) {
        throw new IllegalArgumentException(where + " has no value in column " + column + ".");
      }
      return null;
    }
    return String.valueOf(v);
  }

  private static Collection<?> list(Object v, String where) {
    if (v instanceof Collection<?> c) {
      return c;
    }
    if (v instanceof String s) {
      try {
        Object parsed = JSON.readValue(s, Object.class);
        if (parsed instanceof Collection<?> c) {
          return c;
        }
      } catch (IOException e) {
        // Not JSON: refused below.
      }
    }
    throw new IllegalArgumentException(where + " must be a list of {role, content} turns.");
  }
}
