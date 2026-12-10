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

package com.autessa.cdk.build;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Stage variables. The manifest carries {@code {{name}}} placeholders and the deploy sends each stage's
 * values; the server fills them in. The build rewrites the older {@code ${var.name}} and {@code {{var.name}}}
 * forms to {@code {{name}}}, and {@link #check} reports unknown names and missing required values before
 * anything is sent. {@link #resolve} fills them in locally (for a preview of what the server will apply).
 */
public final class Variables {

  /** {@code {{name}}}, with optional spaces inside the braces. */
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([A-Za-z_][A-Za-z0-9_.-]*)\\s*}}");

  /** The older forms: {@code ${var.name}} and {@code {{var.name}}}. */
  private static final Pattern LEGACY =
      Pattern.compile("\\$\\{var\\.([A-Za-z_][A-Za-z0-9_.-]*)}|\\{\\{\\s*var\\.([A-Za-z_][A-Za-z0-9_.-]*)\\s*}}");

  /** Row predicate placeholders: the server fills these in when a row is read, so they are never stage variables. */
  private static final java.util.Set<String> ROW_PLACEHOLDERS =
      java.util.Set.of("user.id", "user.email", "principal.id", "principal.email");

  private Variables() {}

  /**
   * A copy of the manifest with every placeholder filled in.
   *
   * @throws ManifestValidationException when a placeholder names an unknown variable, or a required
   *     variable has no value
   */
  public static ObjectNode resolve(ObjectNode manifest, Map<String, ?> stageValues, ObjectMapper mapper) {
    manifest = normalize(manifest);
    Map<String, JsonNode> values = new LinkedHashMap<>();
    Map<String, JsonNode> declared = new LinkedHashMap<>();
    List<String> problems = new ArrayList<>();
    for (Map.Entry<String, JsonNode> e : declared(manifest).entrySet()) {
      String name = e.getKey();
      JsonNode v = e.getValue();
      declared.put(name, v);
      if (stageValues != null && stageValues.containsKey(name)) {
        values.put(name, mapper.valueToTree(stageValues.get(name)));
      } else if (v.has("defaultValue") || v.has("default")) {
        values.put(name, v.has("defaultValue") ? v.get("defaultValue") : v.get("default"));
      } else if (v.path("required").asBoolean(false)) {
        problems.add("variable '" + name + "' is required, but this stage does not set it");
      }
    }
    ObjectNode out = manifest.deepCopy();
    ObjectNode body = out.deepCopy();
    body.remove("variables");
    JsonNode filled = walk(body, values, declared, problems);
    if (!problems.isEmpty()) {
      throw new ManifestValidationException(problems);
    }
    ObjectNode result = (ObjectNode) filled;
    if (out.has("variables")) {
      result.set("variables", out.get("variables"));
    }
    return result;
  }

  /** A copy of the manifest with every {@code ${var.name}} and {@code {{var.name}}} written as {@code {{name}}}. */
  public static ObjectNode normalize(ObjectNode manifest) {
    return (ObjectNode) rewrite(manifest.deepCopy());
  }

  private static JsonNode rewrite(JsonNode n) {
    if (n.isTextual()) {
      Matcher m = LEGACY.matcher(n.asText());
      if (!m.find()) {
        return n;
      }
      m.reset();
      StringBuilder sb = new StringBuilder();
      while (m.find()) {
        String name = m.group(1) != null ? m.group(1) : m.group(2);
        m.appendReplacement(sb, Matcher.quoteReplacement("{{" + name + "}}"));
      }
      m.appendTail(sb);
      return TextNode.valueOf(sb.toString());
    }
    if (n.isObject()) {
      ObjectNode o = (ObjectNode) n;
      List<String> keys = new ArrayList<>();
      o.fieldNames().forEachRemaining(keys::add);
      for (String k : keys) {
        o.set(k, rewrite(o.get(k)));
      }
    } else if (n.isArray()) {
      ArrayNode a = (ArrayNode) n;
      for (int i = 0; i < a.size(); i++) {
        a.set(i, rewrite(a.get(i)));
      }
    }
    return n;
  }

  /**
   * Checks a stage's values against the manifest without filling anything in.
   *
   * @throws ManifestValidationException when a placeholder names an unknown variable, or a required
   *     variable has no value
   */
  public static void check(ObjectNode manifest, Map<String, ?> stageValues, ObjectMapper mapper) {
    resolve(manifest, stageValues, mapper);
  }

  private static JsonNode walk(JsonNode n, Map<String, JsonNode> values, Map<String, JsonNode> declared, List<String> problems) {
    if (n.isTextual()) {
      String s = n.asText();
      Matcher whole = PLACEHOLDER.matcher(s);
      if (whole.matches()) {
        JsonNode v = lookup(whole.group(1), values, declared, problems);
        return v == null ? n : v;
      }
      Matcher m = PLACEHOLDER.matcher(s);
      StringBuilder sb = new StringBuilder();
      boolean changed = false;
      while (m.find()) {
        JsonNode v = lookup(m.group(1), values, declared, problems);
        m.appendReplacement(sb, Matcher.quoteReplacement(v == null ? m.group() : v.asText()));
        changed = true;
      }
      if (!changed) {
        return n;
      }
      m.appendTail(sb);
      return TextNode.valueOf(sb.toString());
    }
    if (n.isObject()) {
      ObjectNode o = (ObjectNode) n;
      Iterator<String> names = o.fieldNames();
      List<String> keys = new ArrayList<>();
      names.forEachRemaining(keys::add);
      for (String k : keys) {
        o.set(k, walk(o.get(k), values, declared, problems));
      }
      return o;
    }
    if (n.isArray()) {
      ArrayNode a = (ArrayNode) n;
      for (int i = 0; i < a.size(); i++) {
        a.set(i, walk(a.get(i), values, declared, problems));
      }
      return a;
    }
    return n;
  }

  private static JsonNode lookup(String name, Map<String, JsonNode> values, Map<String, JsonNode> declared, List<String> problems) {
    if (ROW_PLACEHOLDERS.contains(name)) {
      return null;
    }
    if (!declared.containsKey(name)) {
      String p = "'{{" + name + "}}' is used, but no variable '" + name + "' is defined";
      if (!problems.contains(p)) {
        problems.add(p);
      }
      return null;
    }
    return values.get(name);
  }

  /**
   * The variables a manifest declares, by name: {@code variables} is a map of name to {description,
   * defaultValue, required} (a list of {name, ...} entries is read too).
   */
  static Map<String, JsonNode> declared(JsonNode manifest) {
    Map<String, JsonNode> out = new LinkedHashMap<>();
    JsonNode vars = manifest.path("variables");
    if (vars.isObject()) {
      vars.fields().forEachRemaining(e -> out.put(e.getKey(), e.getValue()));
    } else {
      for (JsonNode v : vars) {
        out.put(v.path("name").asText(), v);
      }
    }
    return out;
  }

  /** The variable names a manifest marks as sensitive, so their values can be hidden in output. */
  public static List<String> sensitiveNames(JsonNode manifest) {
    List<String> out = new ArrayList<>();
    manifest.at("/metadata/sensitiveVariables").forEach(n -> out.add(n.asText()));
    for (JsonNode v : manifest.path("variables")) {
      if (v.path("sensitive").asBoolean(false) && v.hasNonNull("name")) {
        out.add(v.path("name").asText());
      }
    }
    return out;
  }
}
