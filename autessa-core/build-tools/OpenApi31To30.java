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
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Build step: rewrites the OpenAPI 3.1 spec as OpenAPI 3.0.3 so the model generator keeps every
 * {@code $ref} as a named class. The source of truth stays {@code openapi/autessa-openapi.json};
 * this only changes the 3.1-only keywords the generator does not handle well.
 *
 * <p>Usage: {@code java -cp <jackson> OpenApi31To30.java <in.json> <out.json>}
 */
public final class OpenApi31To30 {

  public static void main(String[] args) throws Exception {
    ObjectMapper mapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    ObjectNode root = (ObjectNode) mapper.readTree(new File(args[0]));
    writeFirewallActions(mapper, root, new File(args[1]).getAbsoluteFile().getParentFile());
    root.put("openapi", "3.0.3");
    root.remove("webhooks");
    root.remove("jsonSchemaDialect");
    if (root.get("info") instanceof ObjectNode info) {
      info.remove("summary");
      if (info.get("license") instanceof ObjectNode license) {
        license.remove("identifier");
      }
    }
    if (args.length > 2 && new File(args[2]).isFile()) {
      mergeSupplement(root, (ObjectNode) mapper.readTree(new File(args[2])));
    }
    openStringEnums(root);
    refInlineBodies(root);
    refInlineEnums(root);
    components = root.path("components").path("schemas");
    convert(root);
    File out = new File(args[1]);
    out.getParentFile().mkdirs();
    mapper.writeValue(out, root);
  }

  /** What each firewall action does at each phase, as a resource the firewall module reads at run time. */
  private static void writeFirewallActions(ObjectMapper mapper, ObjectNode root, File dir) throws Exception {
    JsonNode actions = root.get("x-autessa-firewall-actions");
    if (actions == null) {
      throw new IllegalStateException("The spec has no x-autessa-firewall-actions");
    }
    File out = new File(dir, "resources/com/autessa/core/firewall-actions.json");
    out.getParentFile().mkdirs();
    mapper.writeValue(out, actions);
  }

  /**
   * Adds the supplement's component schemas that the spec does not define. The spec always wins: a supplement schema
   * with a name the spec already uses is skipped (and reported, so a stale copy is noticed).
   */
  private static void mergeSupplement(ObjectNode root, ObjectNode supplement) {
    JsonNode extra = supplement.path("components").path("schemas");
    if (!(extra instanceof ObjectNode extraSchemas)) {
      return;
    }
    ObjectNode components = root.has("components") ? (ObjectNode) root.get("components") : root.putObject("components");
    ObjectNode schemas = components.has("schemas") ? (ObjectNode) components.get("schemas") : components.putObject("schemas");
    int added = 0;
    List<String> shadowed = new ArrayList<>();
    for (Map.Entry<String, JsonNode> e : extraSchemas.properties()) {
      if (schemas.has(e.getKey())) {
        shadowed.add(e.getKey());
      } else {
        schemas.set(e.getKey(), e.getValue().deepCopy());
        added++;
      }
    }
    System.out.println("[openapi] supplement: added " + added + " client-side schemas"
        + (shadowed.isEmpty() ? "" : "; the spec already defines (kept the spec's): " + shadowed));
  }

  /**
   * An open enum ({@code anyOf: [{type: string, enum: [...]}, {type: string}]}: the known values, or any other string)
   * becomes a plain string. The generator would make a one-of wrapper that does not compile, and a closed enum would
   * fail on a value the spec does not list (the platform's toolType, which leaves managed-app-only types out).
   */
  private static void openStringEnums(JsonNode node) {
    if (node instanceof ObjectNode obj) {
      if (obj.get("anyOf") instanceof ArrayNode any && any.size() == 2
          && "string".equals(any.get(0).path("type").asText()) && any.get(0).has("enum")
          && "string".equals(any.get(1).path("type").asText()) && any.get(1).size() == 1) {
        obj.remove("anyOf");
        obj.put("type", "string");
      }
      for (Map.Entry<String, JsonNode> f : obj.properties()) {
        openStringEnums(f.getValue());
      }
    } else if (node instanceof ArrayNode arr) {
      for (JsonNode child : arr) {
        openStringEnums(child);
      }
    }
  }

  /**
   * An operation body written inline (instead of a $ref) gets a generated name that can take a component's
   * class name. When its properties are exactly one component schema's, point it at that component.
   */
  private static void refInlineBodies(ObjectNode root) {
    JsonNode schemas = root.path("components").path("schemas");
    if (!(schemas instanceof ObjectNode comps)) {
      return;
    }
    Map<String, List<String>> byProps = new java.util.HashMap<>();
    for (Map.Entry<String, JsonNode> e : comps.properties()) {
      String key = propertyKey(e.getValue());
      if (key != null) {
        byProps.computeIfAbsent(key, k -> new ArrayList<>()).add(e.getKey());
      }
    }
    int replaced = 0;
    for (JsonNode path : root.path("paths")) {
      for (JsonNode op : path) {
        List<JsonNode> contents = new ArrayList<>();
        contents.add(op.path("requestBody").path("content"));
        for (JsonNode r : op.path("responses")) {
          contents.add(r.path("content"));
        }
        for (JsonNode content : contents) {
          for (JsonNode media : content) {
            if (media instanceof ObjectNode m && m.get("schema") instanceof ObjectNode s && !s.has("$ref")) {
              List<String> names = byProps.get(propertyKey(s));
              if (names != null && names.size() == 1) {
                m.putObject("schema").put("$ref", "#/components/schemas/" + names.get(0));
                replaced++;
              }
            }
          }
        }
      }
    }
    System.out.println("[openapi] pointed " + replaced + " inline operation bodies at their component schemas");
  }

  /**
   * An inline enum (for example the items of a types list) gets its own generated enum class. When its
   * values are exactly one component enum's, point it at that component so the code shares one type.
   */
  private static void refInlineEnums(ObjectNode root) {
    JsonNode schemas = root.path("components").path("schemas");
    if (!(schemas instanceof ObjectNode comps)) {
      return;
    }
    Map<String, List<String>> byValues = new java.util.HashMap<>();
    for (Map.Entry<String, JsonNode> e : comps.properties()) {
      String key = enumKey(e.getValue());
      if (key != null) {
        byValues.computeIfAbsent(key, k -> new ArrayList<>()).add(e.getKey());
      }
    }
    int[] replaced = {0};
    for (Map.Entry<String, JsonNode> e : comps.properties()) {
      for (JsonNode child : e.getValue()) {
        replaceEnums(child, byValues, replaced);
      }
    }
    replaceEnums(root.path("paths"), byValues, replaced);
    System.out.println("[openapi] pointed " + replaced[0] + " inline enums at their component enums");
  }

  private static void replaceEnums(JsonNode node, Map<String, List<String>> byValues, int[] replaced) {
    if (node instanceof ObjectNode obj) {
      for (Map.Entry<String, JsonNode> f : obj.properties()) {
        if (f.getValue() instanceof ObjectNode child) {
          List<String> names = byValues.get(enumKey(child));
          if (names != null && names.size() == 1) {
            ObjectNode ref = obj.objectNode().put("$ref", "#/components/schemas/" + names.get(0));
            obj.set(f.getKey(), ref);
            replaced[0]++;
            continue;
          }
        }
        replaceEnums(f.getValue(), byValues, replaced);
      }
    } else if (node instanceof ArrayNode arr) {
      for (JsonNode child : arr) {
        replaceEnums(child, byValues, replaced);
      }
    }
  }

  /** The sorted values of a string enum with at least three values, or null. */
  private static String enumKey(JsonNode schema) {
    if (!(schema.get("enum") instanceof ArrayNode values) || values.size() < 3 || schema.has("properties")) {
      return null;
    }
    java.util.TreeSet<String> sorted = new java.util.TreeSet<>();
    for (JsonNode v : values) {
      if (!v.isTextual()) {
        return null;
      }
      sorted.add(v.asText());
    }
    return String.join(",", sorted);
  }

  /** The sorted property names of an object schema (including allOf parts), or null when it has none. */
  private static String propertyKey(JsonNode schema) {
    java.util.TreeSet<String> names = new java.util.TreeSet<>();
    schema.path("properties").fieldNames().forEachRemaining(names::add);
    for (JsonNode part : schema.path("allOf")) {
      part.path("properties").fieldNames().forEachRemaining(names::add);
    }
    return names.isEmpty() ? null : String.join(",", names);
  }

  private static boolean isSqid(String name, ObjectNode prop) {
    String type = prop.path("type").asText("");
    if (!type.equals("integer")) {
      return false;
    }
    if (prop.path("x-autessa-sqid").asBoolean(false)) {
      return true;
    }
    String description = prop.path("description").asText("").toLowerCase(java.util.Locale.ROOT);
    // Agent ids are always sqids on the client API.
    return description.contains("sqid") || name.equals("agentId");
  }

  /** The spec's component schemas, so a union branch written as a $ref is judged by the schema it names. */
  private static JsonNode components;

  private static boolean mixesStructureAndPrimitive(ArrayNode branches) {
    boolean structure = false;
    boolean primitive = false;
    for (JsonNode b : branches) {
      JsonNode resolved = b;
      String ref = b.path("$ref").asText("");
      if (ref.startsWith("#/components/schemas/") && components != null) {
        resolved = components.path(ref.substring("#/components/schemas/".length()));
      }
      String t = resolved.path("type").asText("");
      structure |= t.equals("object") || t.equals("array");
      primitive |= t.equals("integer") || t.equals("number") || t.equals("string") || t.equals("boolean");
    }
    return structure && primitive;
  }

  private static void convert(JsonNode node) {
    if (node instanceof ObjectNode obj) {
      fixSchemaKeywords(obj);
      for (Map.Entry<String, JsonNode> field : obj.properties()) {
        convert(field.getValue());
      }
    } else if (node instanceof ArrayNode arr) {
      for (JsonNode child : arr) {
        convert(child);
      }
    }
  }

  private static void fixSchemaKeywords(ObjectNode obj) {
    JsonNode type = obj.get("type");
    if (type instanceof ArrayNode types) {
      List<String> nonNull = new ArrayList<>();
      boolean nullable = false;
      for (JsonNode t : types) {
        if ("null".equals(t.asText())) {
          nullable = true;
        } else {
          nonNull.add(t.asText());
        }
      }
      if (nonNull.size() == 1) {
        obj.put("type", nonNull.get(0));
      } else {
        obj.remove("type");
      }
      if (nullable) {
        obj.put("nullable", true);
      }
    } else if (type != null && "null".equals(type.asText())) {
      obj.remove("type");
      obj.put("nullable", true);
    }
    for (String composite : new String[] {"oneOf", "anyOf"}) {
      if (obj.get(composite) instanceof ArrayNode branches) {
        ArrayNode kept = obj.arrayNode();
        boolean sawNull = false;
        for (JsonNode branch : branches) {
          if (branch.has("type") && "null".equals(branch.get("type").asText()) && branch.size() == 1) {
            sawNull = true;
          } else {
            kept.add(branch);
          }
        }
        if (sawNull) {
          obj.put("nullable", true);
          if (kept.size() == 1 && kept.get(0).has("$ref")) {
            // {oneOf:[{$ref}, {type:null}]} becomes a plain $ref so the generated class keeps its name.
            obj.remove(composite);
            obj.set("$ref", kept.get(0).get("$ref"));
          } else {
            obj.set(composite, kept);
          }
        }
      }
    }
    if (obj.has("contentMediaType")) {
      obj.remove("contentMediaType");
      if (!obj.has("format")) {
        obj.put("format", "binary");
      }
    }
    // A redact list next to types is its alias: mark it deprecated so the generated builder says so.
    if (obj.get("properties") instanceof ObjectNode aliasProps && aliasProps.has("types")
        && aliasProps.get("redact") instanceof ObjectNode redactProp && redactProp.path("type").asText("").equals("array")) {
      redactProp.put("deprecated", true);
    }
    // Platform ids are sqids: strings on the wire, although the export can type them int64. A property marked
    // x-autessa-sqid, or described as a sqid, is a string.
    if (obj.get("properties") instanceof ObjectNode props) {
      for (Map.Entry<String, JsonNode> p : props.properties()) {
        if (p.getValue() instanceof ObjectNode prop && isSqid(p.getKey(), prop)) {
          prop.put("type", "string");
          prop.remove("format");
        }
      }
    }
    // A oneOf/anyOf that mixes an object or a list with a primitive (e.g. a channel map or a bare count) has no Java
    // union the native generator can write; leave it untyped (Object) and keep the description.
    for (String union : new String[] {"oneOf", "anyOf"}) {
      if (obj.get(union) instanceof ArrayNode branches && mixesStructureAndPrimitive(branches)) {
        obj.remove(union);
      }
    }
    if (obj.has("const")) {
      ArrayNode values = obj.arrayNode();
      JsonNode constant = obj.get("const");
      values.add(constant);
      obj.remove("const");
      if (!obj.has("type")) {
        // A bare const (e.g. {"const": 2}) has no type in 3.1; give the 3.0 enum the type of its value.
        if (constant.isIntegralNumber()) {
          obj.put("type", "integer");
        } else if (constant.isNumber()) {
          obj.put("type", "number");
        } else if (constant.isBoolean()) {
          obj.put("type", "boolean");
        } else if (constant.isTextual()) {
          obj.put("type", "string");
        }
      }
      obj.set("enum", values);
    }
    if (obj.get("examples") instanceof ArrayNode examples && !obj.has("in")) {
      if (examples.size() > 0 && !obj.has("example")) {
        obj.set("example", examples.get(0));
      }
      obj.remove("examples");
    }
    JsonNode exMin = obj.get("exclusiveMinimum");
    if (exMin != null && exMin.isNumber()) {
      obj.set("minimum", exMin);
      obj.put("exclusiveMinimum", true);
    }
    JsonNode exMax = obj.get("exclusiveMaximum");
    if (exMax != null && exMax.isNumber()) {
      obj.set("maximum", exMax);
      obj.put("exclusiveMaximum", true);
    }
  }

  private OpenApi31To30() {}
}
