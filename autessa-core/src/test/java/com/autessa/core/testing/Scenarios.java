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

package com.autessa.core.testing;

import com.autessa.core.FirewallActions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Plays the firewall's server for cases written in YAML, so a library or adapter can check what it does with each
 * answer. It contains no cases: it reads a folder with {@code suite.yaml} and {@code cases/*.yaml}.
 */
public final class Scenarios {

  public static final String SAFE_REPLY = "The safe reply of the test policy.";

  private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> ACTIONS = Set.of("ALLOW", "FLAG", "CHALLENGE", "REQUIRE_APPROVAL", "BLOCK");
  private static final List<String> WORDS =
      List.of("user", "call", "result", "reply", "tools", "startChallenge", "verify", "request");

  /**
   * One inspect request of a case, and what it comes out as.
   *
   * @param name the case id and the step's number
   * @param caseId the case it belongs to
   * @param send the request
   * @param expect {@code action}, or {@code http} for a refusal, and more
   * @param enforced whether the case's policy enforces
   */
  public record Step(String name, String caseId, ObjectNode send, ObjectNode expect, boolean enforced) {

    public String phase() {
      return send.path("phase").asText();
    }

    public String action() {
      return expect.path("action").asText("ALLOW");
    }

    public int status() {
      return expect.path("http").asInt(200);
    }

    /** True when the step goes ahead: ALLOW, FLAG, or a policy that only monitors. */
    public boolean passes() {
      return !answer(false).path("enforced").asBoolean() || Set.of("ALLOW", "FLAG").contains(action());
    }

    /** The server's answer. Without {@code instructions}, as a server that doesn't send them. */
    public ObjectNode answer(boolean instructions) {
      ObjectNode body = JSON.createObjectNode();
      if (status() >= 400) {
        body.putArray("errors").add("Refused by the test server.");
        addFields(body);
        return body;
      }
      body.put("action", action());
      body.put("enforced", expect.path("enforced").asBoolean(enforced));
      body.set("reasons", expect.has("reasons") ? expect.get("reasons") : JSON.createArrayNode());
      body.put("safeReply", SAFE_REPLY);
      if (action().equals("CHALLENGE")) {
        body.putObject("challenge").put("challengeId", "ch_scenario").put("prompt", "What is the word of the day?")
            .putArray("methods").add("WORD_OF_DAY");
      }
      if (!action().equals("ALLOW")) {
        body.put("eventId", "evt_scenario");
      }
      if (phase().equals("TOOL_DEFINITIONS") && action().equals("BLOCK")) {
        ArrayNode withheld = body.putArray("withheldTools");
        for (JsonNode t : send.path("tools")) {
          String name = t.path("name").asText();
          withheld.add(t.hasNonNull("server") ? t.get("server").asText() + "/" + name : name);
        }
      }
      addFields(body);
      if (instructions) {
        body.set("instructions", instructions(body));
      }
      return body;
    }

    private void addFields(ObjectNode body) {
      if (expect.get("fields") instanceof ObjectNode fields) {
        body.setAll(fields);
      }
    }

    private ArrayNode instructions(ObjectNode answer) {
      if (!answer.path("enforced").asBoolean()) {
        ArrayNode pass = JSON.createArrayNode();
        pass.addObject().put("type", "pass");
        return pass;
      }
      JsonNode row = FirewallActions.table().path("phases").path(phase()).path("actions");
      JsonNode cell = row.path(action());
      return fill(
          cell.has("instructions") ? cell.get("instructions") : row.path(cell.path("actsAs").asText()).get("instructions"),
          answer);
    }

    @Override
    public String toString() {
      return name;
    }
  }

  private Scenarios() {}

  private static ArrayNode fill(JsonNode items, ObjectNode answer) {
    ArrayNode out = JSON.createArrayNode();
    for (JsonNode i : items) {
      ObjectNode o = out.addObject().put("type", i.get("type").asText());
      if (i.has("kind")) {
        String kind = i.get("kind").asText();
        o.put("kind", kind);
        o.put("id", kind.equals("APPROVE")
            ? answer.path("eventId").asText() : answer.path("challenge").path("challengeId").asText());
      }
      if (i.has("textKey")) {
        String key = i.get("textKey").asText();
        o.put("text", key.equals("safeReply")
            ? answer.path("safeReply").asText() : FirewallActions.table().path("texts").path(key).asText());
      }
      if (i.get("type").asText().equals("withhold_tools")) {
        o.set("tools", answer.get("withheldTools"));
      }
      if (i.has("otherwise")) {
        o.set("otherwise", fill(i.get("otherwise"), answer));
      }
    }
    return out;
  }

  /** Every inspect request on the API path with a known outcome. */
  public static List<Step> load(Path folder) {
    JsonNode suite = read(folder.resolve("suite.yaml"));
    if (suite.path("format").asInt() != 2) {
      throw new IllegalArgumentException("suite.yaml: format must be 2");
    }
    List<Path> files;
    try (Stream<Path> found = Files.list(folder.resolve("cases"))) {
      files = found.filter(f -> f.toString().endsWith(".yaml")).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<Step> out = new ArrayList<>();
    for (Path file : files) {
      for (JsonNode c : read(file)) {
        if (asList(c.get("paths")).stream().noneMatch(p -> p.asText().equals("api"))) {
          continue;
        }
        JsonNode policy = suite.path("policies").path(c.path("policy").asText());
        boolean enforced = policy.path("mode").asText().equals("ENFORCE");
        int n = 0;
        for (JsonNode step : c.get("steps")) {
          ObjectNode expect = expectation(step);
          ObjectNode send = request(step);
          for (int i = 0; i < step.path("repeat").asInt(1); i++) {
            n++;
            if (send == null || expect == null) {
              continue;
            }
            boolean refused = expect.path("http").asInt(200) >= 400;
            if (refused || (expect.has("action") && send.path("phase").isTextual())) {
              String id = c.get("id").asText();
              out.add(new Step(id + "-" + n, id, send, expect, enforced));
            }
          }
        }
      }
    }
    return out;
  }

  private static JsonNode read(Path file) {
    try {
      return YAML.readTree(file.toFile());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<JsonNode> asList(JsonNode v) {
    List<JsonNode> out = new ArrayList<>();
    if (v != null && v.isArray()) {
      v.forEach(out::add);
    } else if (v != null) {
      out.add(v);
    }
    return out;
  }

  private static ObjectNode expectation(JsonNode step) {
    for (JsonNode d : asList(step.get("differs"))) {
      if (d.has("api")) {
        return expect(d.get("api"));
      }
    }
    return step.has("expect") ? expect(step.get("expect")) : null;
  }

  /** {@code "BLOCK SECRET_IN_ARGS"} as an action with reasons. A map keeps its keys. */
  private static ObjectNode expect(JsonNode v) {
    ObjectNode out = JSON.createObjectNode();
    if (v.isTextual()) {
      String[] words = v.asText().trim().split("\\s+");
      if (!ACTIONS.contains(words[0])) {
        throw new IllegalArgumentException(v + " must start with an action");
      }
      out.put("action", words[0]);
      if (words.length > 1) {
        ArrayNode reasons = out.putArray("reasons");
        for (int i = 1; i < words.length; i++) {
          reasons.add(words[i]);
        }
      }
      return out;
    }
    out.setAll((ObjectNode) v.deepCopy());
    JsonNode decision = out.remove("decision");
    if (decision != null) {
      out.setAll(expect(decision));
    }
    return out;
  }

  /** The step's inspect request, or null when the step is something else. */
  private static ObjectNode request(JsonNode step) {
    String word = WORDS.stream().filter(step::has).findFirst().orElse(null);
    if (word == null || word.equals("startChallenge") || word.equals("verify")) {
      return null;
    }
    JsonNode value = step.get(word);
    ObjectNode out = JSON.createObjectNode();
    switch (word) {
      case "user" -> out.put("phase", "USER_INPUT").set("text", value);
      case "reply" -> out.put("phase", "FINAL_RESPONSE").set("text", value);
      case "call" -> {
        out.put("phase", "TOOL_CALL").set("toolName", value);
        if (step.has("args")) {
          out.set("args", step.get("args"));
        }
      }
      case "result" -> {
        out.put("phase", "TOOL_RESULT").set("toolName", value);
        out.set("result", step.get("output"));
      }
      case "tools" -> out.put("phase", "TOOL_DEFINITIONS").set("tools", generated(value));
      default -> out.setAll((ObjectNode) value.deepCopy());
    }
    if (step.get("with") instanceof ObjectNode more) {
      out.setAll(more.deepCopy());
    }
    return (ObjectNode) filled(out);
  }

  /** {@code {generate: 3, name: "t{n}"}} as that many tools. */
  private static JsonNode generated(JsonNode v) {
    if (!v.isObject() || !v.has("generate")) {
      return v;
    }
    ArrayNode out = JSON.createArrayNode();
    for (int n = 0; n < v.get("generate").asInt(); n++) {
      ObjectNode tool = out.addObject();
      for (var f : v.properties()) {
        if (!f.getKey().equals("generate")) {
          tool.put(f.getKey(), f.getValue().asText().replace("{n}", String.valueOf(n)));
        }
      }
    }
    return out;
  }

  /** {@code {fill: "Some words. ", length: 6000, then: " The end."}} as text, anywhere in a request. */
  private static JsonNode filled(JsonNode v) {
    if (v == null) {
      return null;
    }
    if (v.isArray()) {
      ArrayNode out = JSON.createArrayNode();
      v.forEach(e -> out.add(filled(e)));
      return out;
    }
    if (!v.isObject()) {
      return v;
    }
    if (v.has("fill")) {
      String unit = v.get("fill").asText();
      int length = v.get("length").asInt();
      String text = unit.repeat(length / unit.length() + 1).substring(0, length) + v.path("then").asText("");
      return JSON.getNodeFactory().textNode(text);
    }
    ObjectNode out = JSON.createObjectNode();
    v.properties().forEach(f -> out.set(f.getKey(), filled(f.getValue())));
    return out;
  }

  // ---------------------------------------------------------------- the server

  /** A signed session id as the test server makes them. Not a real signature. */
  public static String sessionId(String conversationId, String subjectId) {
    return "aafs1.test." + conversationId + "." + (subjectId == null ? "" : subjectId);
  }

  /** Makes {@code server} start sessions, which every check with your own conversation id needs. */
  public static MockAutessaServer startsSessions(MockAutessaServer server) {
    return server.on("POST", "/clients/aaf/session/start", r -> {
      JsonNode b = r.json();
      ObjectNode out = JSON.createObjectNode();
      out.put("sessionId", sessionId(b.path("conversationId").asText(), b.path("subjectId").asText(null)));
      out.put("expiresAt", Instant.now().plus(Duration.ofDays(8)).toString());
      return Response.ok(out.toString());
    });
  }

  /**
   * Makes {@code server} start sessions and give each inspect request that {@code match} accepts the next of {@code
   * answers}. With none left, or for any other request, the answer is ALLOW.
   */
  public static MockAutessaServer answers(MockAutessaServer server, Predicate<JsonNode> match, Response... answers) {
    Deque<Response> queue = new ArrayDeque<>(List.of(answers));
    server.on("POST", "/clients/aaf/inspect", r -> {
      synchronized (queue) {
        return !queue.isEmpty() && match.test(r.json())
            ? queue.poll()
            : Response.ok("{\"action\":\"ALLOW\",\"enforced\":true,\"instructions\":[{\"type\":\"pass\"}]}");
      }
    });
    return startsSessions(server);
  }

  /** The answer to {@code step} as a response. */
  public static Response response(Step step, boolean instructions) {
    return Response.json(step.status(), step.answer(instructions).toString());
  }
}
