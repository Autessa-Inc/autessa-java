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

package com.autessa.cdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The bundled Manifest v2 schema is plain JSON Schema: no OpenAPI keywords, so no "Unknown keyword" warnings. */
class ManifestSchemaTest {

  private static final Set<String> KEYWORDS = Set.of("$schema", "$id", "$defs", "$ref", "type", "enum", "const",
      "default", "examples", "title", "description", "format", "pattern", "minLength", "maxLength", "minimum",
      "maximum", "exclusiveMinimum", "exclusiveMaximum", "multipleOf", "minItems", "maxItems", "uniqueItems",
      "minProperties", "maxProperties", "required", "dependentRequired", "readOnly", "writeOnly", "deprecated",
      "contentEncoding", "contentMediaType", "minContains", "maxContains", "properties", "patternProperties",
      "dependentSchemas", "items", "additionalProperties", "not", "if", "then", "else", "contains", "propertyNames",
      "unevaluatedProperties", "unevaluatedItems", "allOf", "anyOf", "oneOf", "prefixItems");
  private static final Set<String> MAPS = Set.of("properties", "patternProperties", "$defs", "dependentSchemas");
  private static final Set<String> ONE = Set.of("items", "additionalProperties", "not", "if", "then", "else",
      "contains", "propertyNames", "unevaluatedProperties", "unevaluatedItems");
  private static final Set<String> LISTS = Set.of("allOf", "anyOf", "oneOf", "prefixItems");

  @Test
  void bundledSchemaUsesOnlyJsonSchemaKeywords() throws Exception {
    JsonNode schema;
    try (InputStream in = getClass().getResourceAsStream("/com/autessa/cdk/manifest-v2.schema.json")) {
      assertNotNull(in, "manifest-v2.schema.json is not on the classpath");
      schema = new ObjectMapper().readTree(in);
    }
    assertEquals("https://json-schema.org/draft/2020-12/schema", schema.get("$schema").asText());
    assertFalse(schema.has("openapi"), "the schema must not be the whole OpenAPI document");
    assertTrue(schema.at("/properties/schemaVersion").isObject());
    List<String> unknown = new ArrayList<>();
    walk(schema, "#", unknown);
    assertTrue(unknown.isEmpty(), "Unknown keywords: " + unknown);
    for (JsonNode ref : schema.findValues("$ref")) {
      String r = ref.asText();
      assertTrue(r.startsWith("#/$defs/"), r);
      assertTrue(schema.get("$defs").has(r.substring("#/$defs/".length())), "dangling " + r);
    }
  }

  private static void walk(JsonNode s, String at, List<String> unknown) {
    if (!s.isObject()) {
      return;
    }
    for (Map.Entry<String, JsonNode> e : s.properties()) {
      String k = e.getKey();
      JsonNode v = e.getValue();
      if (!KEYWORDS.contains(k)) {
        unknown.add(at + "/" + k);
      } else if (MAPS.contains(k)) {
        v.properties().forEach(p -> walk(p.getValue(), at + "/" + k + "/" + p.getKey(), unknown));
      } else if (ONE.contains(k)) {
        walk(v, at + "/" + k, unknown);
      } else if (LISTS.contains(k)) {
        for (int i = 0; i < v.size(); i++) {
          walk(v.get(i), at + "/" + k + "/" + i, unknown);
        }
      }
    }
  }
}
