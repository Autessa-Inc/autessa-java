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

import com.autessa.core.Json;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NumericNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Values as JSON, exactly as they are sent: a null inside a map or a list stays there. */
final class Trees {

  private static final ObjectMapper PLAIN = keepingNulls(Json.newMapper());

  private Trees() {}

  /** Like {@code mapper}, but a map keeps its null values. An object's empty fields are still left out. */
  static ObjectMapper keepingNulls(ObjectMapper mapper) {
    ObjectMapper copy = mapper.copy();
    copy.setDefaultPropertyInclusion(
        JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.ALWAYS));
    return copy;
  }

  static JsonNode of(Object value) {
    return value instanceof JsonNode node ? node : PLAIN.valueToTree(value);
  }

  /** {@code value} as another type, or a copy of it. */
  static <T> T as(Object value, Class<T> type) {
    return PLAIN.convertValue(of(value), type);
  }

  static Map<String, Object> map(JsonNode object) {
    return PLAIN.convertValue(object, new TypeReference<LinkedHashMap<String, Object>>() {});
  }

  /** The same maps and lists again, so that changing one never changes the other. */
  static Map<String, Object> copy(Map<String, Object> map) {
    Map<String, Object> out = new LinkedHashMap<>();
    map.forEach((k, v) -> out.put(k, copyOf(v)));
    return out;
  }

  private static Object copyOf(Object v) {
    if (v instanceof Map<?, ?> m) {
      Map<Object, Object> out = new LinkedHashMap<>();
      m.forEach((k, x) -> out.put(k, copyOf(x)));
      return out;
    }
    if (v instanceof Collection<?> c) {
      List<Object> out = new ArrayList<>(c.size());
      c.forEach(x -> out.add(copyOf(x)));
      return out;
    }
    if (v instanceof Object[] a) {
      return Arrays.copyOf(a, a.length);
    }
    return v instanceof JsonNode node ? node.deepCopy() : v;
  }

  /** The same text for the same JSON value, whatever order its fields are in, and however a number is written. */
  static String canonical(JsonNode v) {
    StringBuilder out = new StringBuilder();
    write(v, out);
    return out.toString();
  }

  private static void write(JsonNode v, StringBuilder out) {
    if (v.isArray()) {
      out.append('[');
      for (JsonNode x : v) {
        write(x, out);
        out.append(',');
      }
      out.append(']');
    } else if (v.isObject()) {
      List<String> names = new ArrayList<>();
      v.fieldNames().forEachRemaining(names::add);
      names.sort(null);
      out.append('{');
      for (String name : names) {
        out.append(PLAIN.getNodeFactory().textNode(name)).append(':');
        write(v.get(name), out);
        out.append(',');
      }
      out.append('}');
    } else if (v instanceof NumericNode n && !n.isNaN()) {
      out.append(v.decimalValue().stripTrailingZeros());
    } else {
      out.append(v);
    }
  }

  /** True for no text, or only spaces of any kind. */
  static boolean blank(String text) {
    return text == null
        || text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0xFEFF);
  }
}
