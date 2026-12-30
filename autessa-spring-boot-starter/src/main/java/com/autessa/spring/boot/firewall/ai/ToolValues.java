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

package com.autessa.spring.boot.firewall.ai;

import com.autessa.firewall.Firewall;
import com.autessa.generated.model.FirewallToolDefinition;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.ai.tool.definition.ToolDefinition;

/** Spring AI's texts (arguments, results, schemas) as the values the firewall checks, and back. */
final class ToolValues {

  private static final ObjectMapper JSON = new ObjectMapper();
  /**
   * Reads a text only when all of it is one JSON value. Else the firewall would check something else than what the tool or
   * the model reads: the first of two values, or the last of two fields with one name.
   */
  private static final ObjectReader STRICT = JSON.reader()
      .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
      .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);

  private ToolValues() {}

  /**
   * The arguments of a call.
   *
   * @param map what is checked. A text that isn't a JSON object is in {@code input}
   * @param readable the text was a JSON object, or empty
   */
  record Args(Map<String, Object> map, boolean readable) {

    static Args of(String toolInput) {
      if (toolInput == null || toolInput.isBlank()) {
        return new Args(Map.of(), true);
      }
      JsonNode value = value(toolInput);
      return value.isObject()
          ? new Args(JSON.convertValue(value, new TypeReference<LinkedHashMap<String, Object>>() {}), true)
          : new Args(Collections.singletonMap("input", JSON.convertValue(value, Object.class)), false);
    }

    /** Whether these are other arguments. */
    boolean differFrom(Map<String, Object> others) {
      return !JSON.valueToTree(map).equals(JSON.valueToTree(others));
    }
  }

  /** What a tool returned. It is checked as the JSON value it holds, and given to the model as the text it is. */
  record Output(String text) {
    @JsonValue
    JsonNode json() {
      return text == null ? JSON.nullNode() : value(text);
    }
  }

  static JsonNode value(String text) {
    try {
      JsonNode value = STRICT.readTree(text);
      return value.isMissingNode() ? JSON.getNodeFactory().textNode(text) : value;
    } catch (JsonProcessingException e) {
      return JSON.getNodeFactory().textNode(text);
    }
  }

  static String json(Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Could not write a tool's arguments", e);
    }
  }

  /** What the model gets for the output of one of Autessa's own tools. */
  static String ofAutessa(JsonNode output, boolean isError) {
    String text = output.isTextual() ? output.asText() : output.toString();
    return isError ? error(output.path("error").isTextual() ? output.get("error").asText() : text) : text;
  }

  static String error(String message) {
    return JSON.createObjectNode().put("error", message).toString();
  }

  static FirewallToolDefinition definition(ToolDefinition d, AutessaFirewallProperties.Advisor settings) {
    JsonNode schema = d.inputSchema() == null || d.inputSchema().isBlank() ? null : value(d.inputSchema());
    Map<String, Object> inputSchema = schema == null ? null
        : schema.isObject() ? JSON.convertValue(schema, new TypeReference<LinkedHashMap<String, Object>>() {})
        : Map.of("unparsed", d.inputSchema());
    return Firewall.toolDefinition(settings.getToolServers().get(d.name()), d.name(), d.description(), inputSchema);
  }
}
