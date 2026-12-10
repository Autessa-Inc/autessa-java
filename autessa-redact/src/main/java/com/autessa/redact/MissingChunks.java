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

package com.autessa.redact;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.ValidationException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads the missing chunks out of a 422 {@code MISSING_CHUNKS} finalize error. */
final class MissingChunks {

  static final String CODE = "MISSING_CHUNKS";

  private MissingChunks() {}

  /**
   * The missing {channel, seq} pairs, in channel then seq order; an empty list when the error is
   * MISSING_CHUNKS but does not say which; {@code null} when it is another error.
   */
  static List<int[]> from(AutessaException e) {
    Map<String, Object> d = e.getDetails();
    boolean listed = d.containsKey("missing") || d.containsKey("missingByChannel") || d.containsKey("missingSeqs");
    if (!CODE.equals(e.getCode()) && !listed) {
      return null;
    }
    Set<List<Integer>> out = new LinkedHashSet<>();
    if (d.get("missing") instanceof List<?> list) {
      for (Object m : list) {
        if (m instanceof Map<?, ?> pair) {
          Integer seq = num(pair.get("seq"));
          Integer ch = num(pair.get("channel"));
          if (seq != null) {
            out.add(List.of(ch == null ? 0 : ch, seq));
          }
        } else if (num(m) != null) {
          out.add(List.of(0, num(m)));
        }
      }
    }
    if (out.isEmpty() && d.get("missingByChannel") instanceof Map<?, ?> byChannel) {
      for (Map.Entry<?, ?> c : byChannel.entrySet()) {
        Integer ch = num(c.getKey());
        if (ch != null && c.getValue() instanceof List<?> seqs) {
          for (Object s : seqs) {
            if (num(s) != null) {
              out.add(List.of(ch, num(s)));
            }
          }
        }
      }
    }
    if (out.isEmpty() && d.get("missingSeqs") instanceof List<?> seqs) {
      for (Object s : seqs) {
        if (num(s) != null) {
          out.add(List.of(0, num(s)));
        }
      }
    }
    List<int[]> pairs = new ArrayList<>();
    for (List<Integer> p : out) {
      pairs.add(new int[] {p.get(0), p.get(1)});
    }
    pairs.sort(Comparator.<int[]>comparingInt(p -> p[0]).thenComparingInt(p -> p[1]));
    return pairs;
  }

  /** A ValidationException (code MISSING_CHUNKS) that names every missing channel and seq. */
  static ValidationException error(AutessaException cause, List<int[]> missing, boolean afterResend) {
    StringBuilder names = new StringBuilder();
    List<Map<String, Integer>> listed = new ArrayList<>();
    for (int[] m : missing) {
      if (names.length() > 0) {
        names.append(", ");
      }
      names.append("channel ").append(m[0]).append(" seq ").append(m[1]);
      Map<String, Integer> pair = new LinkedHashMap<>();
      pair.put("channel", m[0]);
      pair.put("seq", m[1]);
      listed.add(pair);
    }
    String which = missing.isEmpty() ? "the server did not say which" : names.toString();
    String message = (afterResend ? "Chunks are still missing after re-sending them once: " : "Chunks are missing: ")
        + which;
    String hint = cause.getHint() != null ? cause.getHint()
        : afterResend
            ? "Upload each listed chunk again with appendChunk (from the original audio), then finalize again."
            : "Upload each listed chunk again with appendChunk, or pass a ChunkSource to finalizeItem so it re-sends them.";
    Map<String, Object> details = new LinkedHashMap<>(cause.getDetails());
    details.put("missing", listed);
    return new ValidationException(cause.getStatus(), CODE, message, cause.getRequestId(), hint, details);
  }

  private static Integer num(Object o) {
    if (o instanceof Number n) {
      return n.intValue();
    }
    if (o instanceof String s) {
      try {
        return Integer.parseInt(s.trim());
      } catch (NumberFormatException e) {
        return null;
      }
    }
    return null;
  }
}
