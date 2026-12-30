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
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Plays the firewall's server for cases written in YAML, so a library or adapter can check what it does with each
 * answer. It contains no cases: it reads a folder with {@code suite.yaml} and {@code cases/*.yaml}.
 */
public final class Scenarios {

  /** The external agent the test server is for. */
  public static final String FIREWALL_ID = "fw_scenarios";
  /** The text a stopped message or reply is answered with. */
  public static final String SAFE_REPLY = "Sorry, I can't help with that.";
  /** An answer of {@code challenge/verify}: the challenge can't be answered any more. */
  public static final String EXPIRED = "EXPIRED";

  private static final int FORMAT = 3;
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Set<String> ACTIONS =
      Set.of("ALLOW", "MONITOR", "REDACT", "VERIFY_FIRST", "WAIT_FOR_APPROVAL", "BLOCK");
  private static final List<String> WORDS =
      List.of("user", "call", "result", "reply", "tools", "startChallenge", "verify", "request");
  private static final Map<String, String> NO_VERIFYING = Map.of(
      "LOCKED_OUT", "Verification is paused for this person after too many wrong answers.",
      "NO_METHOD", "No way to verify is set up for this person.",
      "NO_SUBJECT", "The app didn't say who the person is.",
      "UNAVAILABLE", "Verifying can't be started right now.");
  private static final String RESULT_WAITS =
      "This result can't be used yet, because it goes over how many of these records can be shown. The person has to "
          + "verify who they are first, even if they did before. Tell them. Once they have verified, try the same call "
          + "again.";
  private static final AtomicInteger CHALLENGES = new AtomicInteger();

  private Scenarios() {}

  /**
   * One inspect request of a case, and what must come of it.
   *
   * @param name the case id and the step's number
   * @param caseId the case it belongs to
   * @param send the request. A null {@code firewallId} means that none is sent
   * @param expect what the server answers: {@code action}, or {@code http} for a refusal, and more. Empty with an {@code
   *     answer}
   * @param answer the server's whole answer, for one that no server gives today; else null
   * @param error the code of the error that {@code answer} must become; else null
   * @param decide what an SDK decides, for an app that can do what {@code can} lists: {@code {can, then}} each
   */
  public record Step(String name, String caseId, ObjectNode send, ObjectNode expect, ObjectNode answer, String error,
      List<JsonNode> decide) {

    public String phase() {
      return send.path("phase").asText();
    }

    public String action() {
      return expect.path("action").asText(null);
    }

    public boolean refused() {
      return expect.path("http").asInt(200) >= 400;
    }

    /** True when the step goes ahead as it is. Only for a step without an {@code answer} of its own. */
    public boolean passes() {
      return !refused() && Set.of("ALLOW", "MONITOR").contains(action());
    }

    /** The server's answer to this step. */
    public Response response() {
      return answer != null ? Response.ok(answer.toString()) : Scenarios.response(send, expect);
    }

    @Override
    public String toString() {
      return name;
    }
  }

  /**
   * One tool call from start to end.
   *
   * @param server what the server answers each inspect request, in order: an expectation, {@code {answer: {...}}}, or
   *     {@code DOWN}
   * @param returns what the tool returns when it runs
   * @param person what the person answers each question, in order: a text, or null for never mind. Null when there is
   *     nobody to ask
   * @param verify what the server answers each {@code challenge/verify}
   */
  public record Run(String tool, ObjectNode args, String toolServer, List<JsonNode> server, JsonNode returns,
      List<JsonNode> person, List<JsonNode> verify, boolean failOpen, JsonNode expect) {

    /** The server's answers to the inspect requests of this run. */
    public List<Function<JsonNode, Response>> answers() {
      List<Function<JsonNode, Response>> out = new ArrayList<>();
      for (JsonNode a : server) {
        if (a.isTextual() && a.asText().equals("DOWN")) {
          out.add(body -> Response.down());
        } else if (a.has("answer")) {
          out.add(body -> Response.ok(a.get("answer").toString()));
        } else {
          ObjectNode expect = Scenarios.expect(a);
          out.add(body -> response(body, expect));
        }
      }
      return out;
    }
  }

  /** A case with runs. They share a conversation, a person and a process. */
  public record RunCase(String id, List<Run> runs) {
    @Override
    public String toString() {
      return id;
    }
  }

  // ---------------------------------------------------------------- the cases

  /** Every inspect step an SDK can check: one with a known action or refusal, or with the server's whole answer. */
  public static List<Step> steps(Path folder) {
    List<Step> out = new ArrayList<>();
    for (JsonNode c : cases(folder)) {
      String id = c.get("id").asText();
      int n = 0;
      for (JsonNode step : c.path("steps")) {
        ObjectNode send = request(step);
        ObjectNode expect = step.has("expect") ? expect(step.get("expect")) : JSON.createObjectNode();
        ObjectNode answer = step.get("answer") instanceof ObjectNode a ? a : null;
        for (int i = 0; i < step.path("repeat").asInt(1); i++) {
          n++;
          if (send != null && (answer != null || expect.path("http").asInt(200) >= 400
              || expect.has("action") && send.path("phase").isTextual())) {
            out.add(new Step(id + " step " + n, id, send.deepCopy(), expect, answer, step.path("error").asText(null),
                list(step.get("decide"))));
          }
        }
      }
    }
    return out;
  }

  /** Every case with tool calls that run from start to end. */
  public static List<RunCase> runs(Path folder) {
    List<RunCase> out = new ArrayList<>();
    for (JsonNode c : cases(folder)) {
      List<Run> runs = new ArrayList<>();
      for (JsonNode r : c.path("runs")) {
        runs.add(new Run(r.get("tool").asText(),
            r.get("args") instanceof ObjectNode args ? args : JSON.createObjectNode(),
            r.path("toolServer").asText(null),
            list(r.get("server")),
            r.path("returns").isMissingNode() ? JSON.nullNode() : r.get("returns"),
            r.has("person") ? list(r.get("person")) : null,
            list(r.get("verify")),
            r.path("failOpen").asBoolean(),
            r.get("expect")));
      }
      if (!runs.isEmpty()) {
        out.add(new RunCase(c.get("id").asText(), runs));
      }
    }
    return out;
  }

  private static List<JsonNode> cases(Path folder) {
    if (read(folder.resolve("suite.yaml")).path("format").asInt() != FORMAT) {
      throw new IllegalArgumentException("suite.yaml: format must be " + FORMAT);
    }
    List<Path> files;
    try (Stream<Path> found = Files.list(folder.resolve("cases"))) {
      files = found.filter(f -> f.toString().endsWith(".yaml")).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    List<JsonNode> out = new ArrayList<>();
    files.forEach(f -> read(f).forEach(out::add));
    return out;
  }

  /** The file as JSON, with its aliases and merged maps written out. */
  private static JsonNode read(Path file) {
    LoaderOptions options = new LoaderOptions();
    options.setMaxAliasesForCollections(1000);
    try (Reader in = Files.newBufferedReader(file)) {
      return JSON.valueToTree(new Yaml(new SafeConstructor(options)).<Object>load(in));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<JsonNode> list(JsonNode v) {
    List<JsonNode> out = new ArrayList<>();
    if (v != null && v.isArray()) {
      v.forEach(out::add);
    } else if (v != null) {
      out.add(v);
    }
    return out;
  }

  /** {@code "BLOCK SECRET_IN_ARGS"} as an action with reasons. A map keeps its keys. */
  public static ObjectNode expect(JsonNode v) {
    ObjectNode out = JSON.createObjectNode();
    if (v.isTextual()) {
      return expect(v.asText());
    }
    out.setAll((ObjectNode) v.deepCopy());
    JsonNode decision = out.remove("decision");
    if (decision != null) {
      out.setAll(expect(decision));
    }
    return out;
  }

  /** {@code "BLOCK SECRET_IN_ARGS"} as an action with reasons. */
  public static ObjectNode expect(String line) {
    String[] words = line.trim().split("\\s+");
    if (!ACTIONS.contains(words[0])) {
      throw new IllegalArgumentException(line + " must start with an action");
    }
    ObjectNode out = JSON.createObjectNode().put("action", words[0]);
    if (words.length > 1) {
      ArrayNode reasons = out.putArray("reasons");
      for (int i = 1; i < words.length; i++) {
        reasons.add(words[i]);
      }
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

  // ---------------------------------------------------------------- the server's answers

  /** The server's answer to {@code send} when it comes out as {@code e}, built with the published action table. */
  public static Response response(JsonNode send, ObjectNode e) {
    ObjectNode body = JSON.createObjectNode();
    ObjectNode more = e.get("fields") instanceof ObjectNode fields ? fields : JSON.createObjectNode();
    int http = e.path("http").asInt(200);
    if (http >= 400) {
      body.putArray("errors").add("Refused by the test server.");
      body.setAll(more);
      return Response.json(http, body.toString());
    }
    String phase = send.path("phase").asText();
    String action = e.path("action").asText("ALLOW");
    String cant = e.path("cantVerify").asText(null);
    boolean goesOn = Set.of("ALLOW", "MONITOR").contains(action);
    String until = Instant.now().plus(Duration.ofMinutes(10)).toString();
    body.put("action", action);
    body.put("enforced", e.path("enforced").asBoolean(!goesOn));
    body.put("firewall", "ON").put("configVersion", 1);
    body.set("reasons", e.has("reasons") ? e.get("reasons") : JSON.createArrayNode());
    if (action.equals("BLOCK") || action.equals("REDACT") && phase.equals("FINAL_RESPONSE")) {
      body.put("safeReply", e.path("text").asText(SAFE_REPLY));
    }
    if (action.equals("VERIFY_FIRST") && !phase.equals("VOICE") && cant == null) {
      body.putObject("challenge").put("challengeId", "ch_" + CHALLENGES.incrementAndGet())
          .put("prompt", "What is the word of the day?").put("attemptsLeft", 2).put("expiresAt", until)
          .putArray("methods").add("WORD_OF_THE_DAY");
    }
    if (cant != null) {
      ObjectNode c = body.putObject("cantVerify").put("code", cant).put("message", NO_VERIFYING.getOrDefault(cant, ""));
      if (cant.equals("LOCKED_OUT")) {
        c.put("until", until);
      }
    }
    if (!action.equals("ALLOW")) {
      body.put("eventId", "evt_scenario");
    }
    if (phase.equals("TOOL_DEFINITIONS")) {
      body.set("withheldTools", e.has("withheld") ? e.get("withheld") : JSON.createArrayNode());
    }
    body.setAll(more);
    body.set("instructions", instructions(phase, body, e));
    return Response.ok(body.toString());
  }

  private static ArrayNode instructions(String phase, ObjectNode answer, ObjectNode e) {
    ArrayNode out = JSON.createArrayNode();
    String action = answer.get("action").asText();
    if (!answer.get("enforced").asBoolean() && answer.get("enforced").isBoolean()) {
      out.addObject().put("type", "pass");
      return out;
    }
    if (action.equals("REDACT")) {
      ObjectNode replace = out.addObject().put("type", "replace");
      if (phase.equals("TOOL_CALL")) {
        replace.set("args", e.get("args"));
        out.add(toolText(text("toolBlocked")));
      } else {
        replace.set("text", answer.get("safeReply"));
      }
      return out;
    }
    boolean verifying = action.equals("VERIFY_FIRST");
    String cant = e.path("cantVerify").asText(null);
    if (cant != null && (verifying || e.path("reasons").toString().contains("AUTH_LOCKED"))) {
      return out.add(toolText((phase.equals("TOOL_RESULT")
          ? "The tool ran, but its result was held back: the person has to verify who they are first"
          : "Not done: this needs the person to verify who they are first")
          + ", and they can't right now. " + NO_VERIFYING.get(cant) + " Don't try another way."));
    }
    if (verifying && phase.equals("TOOL_RESULT")) {
      out.addObject().put("type", "hold").put("kind", "VERIFY")
          .put("id", answer.at("/challenge/challengeId").asText())
          .putArray("otherwise").add(toolText(RESULT_WAITS));
      return out;
    }
    JsonNode row = FirewallActions.table().path("phases").path(phase).path("actions");
    JsonNode cell = row.path(action);
    return fill(
        cell.has("instructions") ? cell.get("instructions") : row.path(cell.path("actsAs").asText()).get("instructions"),
        answer);
  }

  private static ObjectNode toolText(String text) {
    return JSON.createObjectNode().put("type", "synthetic_tool_result").put("text", text);
  }

  private static String text(String key) {
    return FirewallActions.table().path("texts").path(key).asText();
  }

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
        o.put("text", key.equals("safeReply") ? answer.path("safeReply").asText() : text(key));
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

  // ---------------------------------------------------------------- the server

  /** A signed session id as the test server makes them. Not a real signature. */
  public static String sessionId(String conversationId, String subjectId) {
    return "aafs1.test." + enc(conversationId) + "." + enc(subjectId == null ? "" : subjectId);
  }

  private static String enc(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8);
  }

  /** The conversation id in a {@link #sessionId}. */
  public static String conversationOf(String sessionId) {
    return URLDecoder.decode(sessionId.split("\\.")[2], StandardCharsets.UTF_8);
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
   * Autessa for one test. It starts sessions, and gives each inspect request the next of the answers it was told; with
   * none left, or for a request {@code match} rejects, it answers ALLOW. Each {@code challenge/verify} gets the next of
   * its own, which is a pass when there is none left.
   */
  public static final class Server implements AutoCloseable {

    public final MockAutessaServer http = startsSessions(MockAutessaServer.start());
    private final Deque<Function<JsonNode, Response>> answers = new ArrayDeque<>();
    private final Deque<JsonNode> verify = new ArrayDeque<>();

    public Server() {
      this(body -> true);
    }

    public Server(Predicate<JsonNode> match) {
      http.on("POST", "/clients/aaf/inspect", r -> {
        JsonNode body = r.json();
        Function<JsonNode, Response> next;
        synchronized (this) {
          next = !answers.isEmpty() && match.test(body) ? answers.poll() : b -> response(b, expect("ALLOW"));
        }
        return next.apply(body);
      });
      http.on("POST", "/clients/aaf/challenge/verify", r -> {
        JsonNode next;
        synchronized (this) {
          next = verify.poll();
        }
        if (next != null && next.isTextual()) {
          return Response.json(404, "{\"errors\":[\"This challenge has expired or doesn't exist. Start a new one.\"]}");
        }
        return Response.ok(next == null ? "{\"status\":\"PASSED\"}" : next.toString());
      });
    }

    /** Puts more answers after the ones that are left. */
    public synchronized Server then(List<Function<JsonNode, Response>> more) {
      answers.addAll(more);
      return this;
    }

    /** More answers, each written like {@code "BLOCK SECRET_IN_ARGS"}, or {@code DOWN} for no connection. */
    public Server then(String... more) {
      for (String line : more) {
        ObjectNode e = line.equals("DOWN") ? null : expect(line);
        then(List.of(body -> e == null ? Response.down() : response(body, e)));
      }
      return this;
    }

    /** One more answer, exactly as written. */
    public Server thenJson(String json) {
      return then(List.of(body -> Response.ok(json)));
    }

    /** More answers to {@code challenge/verify}: JSON, or {@link #EXPIRED}. */
    public synchronized Server verifies(List<JsonNode> more) {
      verify.addAll(more);
      return this;
    }

    public Server verifies(String... more) {
      for (String v : more) {
        try {
          verifies(List.of(v.equals(EXPIRED) ? JSON.getNodeFactory().textNode(v) : JSON.readTree(v)));
        } catch (IOException e) {
          throw new UncheckedIOException(e);
        }
      }
      return this;
    }

    /** The bodies of the inspect requests, in order. */
    public List<JsonNode> inspected() {
      return http.requests("POST", "/clients/aaf/inspect").stream().map(RecordedRequest::json).toList();
    }

    /** The bodies of the {@code challenge/verify} requests, in order. */
    public List<JsonNode> verified() {
      return http.requests("POST", "/clients/aaf/challenge/verify").stream().map(RecordedRequest::json).toList();
    }

    /** Every request in order: the phase, or {@code verify}. */
    public List<String> sends() {
      List<String> out = new ArrayList<>();
      for (RecordedRequest r : http.requests()) {
        if (r.path().equals("/clients/aaf/inspect")) {
          out.add(r.json().path("phase").asText());
        } else if (r.path().equals("/clients/aaf/challenge/verify")) {
          out.add("verify");
        }
      }
      return out;
    }

    @Override
    public void close() {
      http.close();
    }
  }
}
