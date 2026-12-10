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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Build step: writes {@code manifest-v2.schema.json}, a standalone JSON Schema (draft 2020-12) for
 * Manifest v2, from the OpenAPI document. It copies the {@code ManifestV2} component and every
 * component it references into {@code $defs}, rewrites the {@code $ref}s to match, and keeps only
 * JSON Schema keywords (OpenAPI-only keywords such as {@code nullable}, {@code example},
 * {@code discriminator} and {@code x-*} extensions are converted or dropped).
 *
 * <p>Usage: {@code java -cp <jackson> ManifestSchemaExtractor.java <openapi.json> <out.json> [rootSchema]}
 */
public final class ManifestSchemaExtractor {

  private static final String COMPONENTS = "#/components/schemas/";

  /** Keywords whose value is a map of name to schema. */
  private static final Set<String> SCHEMA_MAPS = Set.of("properties", "patternProperties", "$defs", "dependentSchemas");
  /** Keywords whose value is one schema. */
  private static final Set<String> SCHEMA_ONE = Set.of("items", "additionalProperties", "not", "if", "then", "else",
      "contains", "propertyNames", "unevaluatedProperties", "unevaluatedItems");
  /** Keywords whose value is a list of schemas. */
  private static final Set<String> SCHEMA_LISTS = Set.of("allOf", "anyOf", "oneOf", "prefixItems");
  /** Keywords copied as they are (their values are data, not schemas). */
  private static final Set<String> PLAIN = Set.of("$ref", "type", "enum", "const", "default", "examples", "title",
      "description", "format", "pattern", "minLength", "maxLength", "minimum", "maximum", "exclusiveMinimum",
      "exclusiveMaximum", "multipleOf", "minItems", "maxItems", "uniqueItems", "minProperties", "maxProperties",
      "required", "dependentRequired", "readOnly", "writeOnly", "deprecated", "contentEncoding", "contentMediaType",
      "minContains", "maxContains");

  public static void main(String[] args) throws Exception {
    ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    JsonNode spec = mapper.readTree(new File(args[0]));
    String root = args.length > 2 ? args[2] : "ManifestV2";
    JsonNode schemas = spec.path("components").path("schemas");
    if (!schemas.has(root)) {
      throw new IllegalStateException("The OpenAPI document has no components.schemas." + root);
    }
    Set<String> needed = new LinkedHashSet<>();
    Deque<String> todo = new ArrayDeque<>();
    todo.add(root);
    while (!todo.isEmpty()) {
      String name = todo.pop();
      if (needed.add(name)) {
        JsonNode s = schemas.get(name);
        if (s == null) {
          throw new IllegalStateException("components.schemas." + name + " is referenced but missing");
        }
        collectRefs(s, todo);
      }
    }
    ObjectNode out = JsonNodeFactory.instance.objectNode();
    out.put("$schema", "https://json-schema.org/draft/2020-12/schema");
    out.put("$id", "https://api.autessa.com/clients/deploy/schema/manifest-v2.json");
    ObjectNode rootSchema = clean(schemas.get(root));
    for (Map.Entry<String, JsonNode> e : rootSchema.properties()) {
      out.set(e.getKey(), e.getValue());
    }
    ObjectNode defs = out.putObject("$defs");
    for (String name : needed) {
      if (!name.equals(root)) {
        defs.set(name, clean(schemas.get(name)));
      }
    }
    File file = new File(args[1]);
    file.getParentFile().mkdirs();
    mapper.writeValue(file, out);
  }

  private static void collectRefs(JsonNode n, Deque<String> todo) {
    if (n.isObject()) {
      JsonNode ref = n.get("$ref");
      if (ref != null && ref.isTextual() && ref.asText().startsWith(COMPONENTS)) {
        todo.add(ref.asText().substring(COMPONENTS.length()));
      }
      n.forEach(c -> collectRefs(c, todo));
    } else if (n.isArray()) {
      n.forEach(c -> collectRefs(c, todo));
    }
  }

  private static ObjectNode clean(JsonNode schema) {
    ObjectNode out = JsonNodeFactory.instance.objectNode();
    if (!schema.isObject()) {
      return out;
    }
    boolean nullable = schema.path("nullable").asBoolean(false);
    for (Map.Entry<String, JsonNode> e : schema.properties()) {
      String k = e.getKey();
      JsonNode v = e.getValue();
      if (SCHEMA_MAPS.contains(k) && v.isObject()) {
        ObjectNode m = out.putObject(k);
        for (Map.Entry<String, JsonNode> p : v.properties()) {
          m.set(p.getKey(), clean(p.getValue()));
        }
      } else if (SCHEMA_ONE.contains(k)) {
        out.set(k, v.isObject() ? clean(v) : v);
      } else if (SCHEMA_LISTS.contains(k) && v.isArray()) {
        ArrayNode a = out.putArray(k);
        v.forEach(x -> a.add(clean(x)));
      } else if ("$ref".equals(k) && v.isTextual() && v.asText().startsWith(COMPONENTS)) {
        out.put(k, "#/$defs/" + v.asText().substring(COMPONENTS.length()));
      } else if ("example".equals(k)) {
        out.putArray("examples").add(v);
      } else if (PLAIN.contains(k)) {
        out.set(k, v);
      }
      // Anything else (nullable, discriminator, xml, externalDocs, x-* extensions) is not JSON Schema.
    }
    if (nullable && out.has("type")) {
      JsonNode t = out.get("type");
      if (t.isTextual() && !"null".equals(t.asText())) {
        ArrayNode types = JsonNodeFactory.instance.arrayNode().add(t.asText()).add("null");
        out.set("type", types);
      }
      if (out.get("enum") instanceof ArrayNode values && !values.toString().contains("null")) {
        values.addNull();
      }
    }
    return out;
  }
}
