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

package com.autessa.cdk.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;

/**
 * The local runner: a fake Autessa running one built project, with no account and no network. The
 * fake is shared by every Autessa CDK; here it runs inside the JVM, and each tool runs in its own
 * locked-down local sandbox.
 *
 * <pre>{@code
 * try (Harness h = Harness.of(commands.harnessInput(null))) {
 *   h.table("Orders").seed(Map.of("orderId", "A1", "total", 20));
 *   RunResult r = h.run("CheckRefund", Map.of("orderId", "A1"), "SupportStaff");
 *   assertTrue(r.json().get("eligible").asBoolean());
 * }
 * }</pre>
 */
public final class Harness implements AutoCloseable {

  static final ObjectMapper JSON = new ObjectMapper();
  private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
  private static final String CORE = "/com/autessa/cdk/harness/harness-core.js";

  private final Context core;
  private final Value session;
  private final GraalHost host;
  private int nextCallback;

  /** Clock controls. */
  public final Clock clock = new Clock();

  private Harness(ObjectNode input) {
    host = new GraalHost();
    core = Context.newBuilder("js").allowHostAccess(HostAccess.EXPLICIT).option("engine.WarnInterpreterOnly", "false").build();
    try (InputStream in = Harness.class.getResourceAsStream(CORE)) {
      if (in == null) {
        throw new IllegalStateException("The local runner is missing from this install of autessa-cdk.");
      }
      String text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      core.eval(Source.newBuilder("js", text + "\nAutessaHarness;", "harness-core.js").buildLiteral());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    Value api = core.getBindings("js").getMember("AutessaHarness");
    if (api == null) {
      api = core.eval("js", "AutessaHarness");
    }
    session = api.getMember("createSession").execute(input.toString(), core.eval("js", HOST_WRAPPER).execute(host));
  }

  /**
   * The core's {@code HostApi} over {@link GraalHost}. {@code modelTurn} is optional in that interface and the core
   * checks for it, so it is only there while model turns can be sent (a key was given).
   */
  private static final String HOST_WRAPPER = String.join("\n",
      "(h) => {",
      "  const host = {",
      "    runScript: (prelude, source, filename, config, timeoutMs, bridge) => h.runScript(prelude, source, filename, config, timeoutMs, bridge),",
      "    parseScript: (source) => h.parseScript(source),",
      "    hmac: (algorithm, key, message, encoding) => h.hmac(algorithm, key, message, encoding),",
      "    sha256: (message, encoding) => h.sha256(message, encoding),",
      "    encode: (text, encoding) => h.encode(text, encoding),",
      "    callback: (id, request) => h.callback(id, request),",
      "  };",
      "  Object.defineProperty(host, 'modelTurn', { get: () => (h.hasModelTurns() ? (request) => h.modelTurn(request) : undefined) });",
      "  return host;",
      "}");

  /** Starts the fake on what {@code AutessaCommands.harnessInput} built. */
  public static Harness of(ObjectNode input) {
    return new Harness(input);
  }

  JsonNode call(String method, Object... args) {
    Value r = session.invokeMember("call", method, JSON.valueToTree(args).toString());
    JsonNode out;
    try {
      out = JSON.readTree(r.asString());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    if (out.hasNonNull("error")) {
      throw new HarnessException(out.get("error").asText());
    }
    return out.path("result");
  }

  /** Whether this build of the shared core has a method (newer cores add them). */
  public boolean supports(String method) {
    try {
      call(method);
      return true;
    } catch (HarnessException e) {
      return !String.valueOf(e.getMessage()).startsWith("Unknown local runner method");
    }
  }

  GraalHost host() {
    return host;
  }

  /**
   * Where model turns go when an agent runs on Autessa's models: in {@code chat}, in a case with {@code models:
   * autessa}, and in {@code dev}. Pass a {@link ModelTurnClient} (or any function answering {@code {status,
   * body}}), or null for none: then such a run stops and says it needs a key.
   */
  public Harness modelTurns(java.util.function.Function<JsonNode, JsonNode> modelTurns) {
    host.modelTurns = modelTurns;
    return this;
  }

  /**
   * A local conversation with one of the project's agents. Model turns go where {@link #modelTurns} says.
   *
   * @param devDoc {@code autessa.dev.yaml} (seed, clock, run steps), or null
   */
  public ChatSession chat(String agent, ChatSession.Models models, JsonNode devDoc) {
    return new ChatSession(this, agent, models, devDoc);
  }

  /** One table in the fake. */
  public TableHandle table(String name) {
    call("rows", name, Map.of());
    return new TableHandle(name);
  }

  /** Runs one tool as the table owner. */
  public RunResult run(String tool, Map<String, ?> inputs) {
    return run(tool, inputs, null);
  }

  /**
   * Runs one tool.
   *
   * @param as a project role name, or a map such as {@code {role, user: {email}}}, {@code {teams: [name]}} (the roles
   *     assigned to those teams), {@code {anonymous: true}} or {@code {system: true}}
   */
  public RunResult run(String tool, Map<String, ?> inputs, Object as) {
    Map<String, Object> options = new HashMap<>();
    if (as != null) {
      options.put("as", as);
    }
    return new RunResult(call("run", tool, inputs == null ? Map.of() : inputs, options));
  }

  /** Answers calls of {@code kind} (llm, agent, http, sms, email, tool, sdk, helper). The newest stub wins. */
  public Harness stub(String kind, Object reply, Map<String, ?> when) {
    Map<String, Object> spec = new LinkedHashMap<>();
    spec.put("kind", kind);
    if (when != null) {
      spec.put("when", when);
    }
    if (reply instanceof Function<?, ?> f) {
      String id = "cb" + nextCallback++;
      @SuppressWarnings("unchecked")
      Function<JsonNode, Object> fn = (Function<JsonNode, Object>) f;
      host.callbacks.put(id, fn);
      spec.put("callback", id);
    } else {
      spec.put("reply", reply);
    }
    call("stub", spec);
    return this;
  }

  /** The reply to LLM calls: text, or a {@code Function<JsonNode, Object>} of the request. */
  public Harness llm(Object reply) {
    return stub("llm", reply, null);
  }

  public Harness agent(Object reply) {
    return stub("agent", reply, null);
  }

  public Harness http(Map<String, ?> when, Object reply) {
    return stub("http", reply, when);
  }

  public Harness tool(String name, Object reply) {
    return stub("tool", reply, Map.of("tool", name));
  }

  public Harness sdk(String path, Object reply) {
    return stub("sdk", reply, Map.of("path", path));
  }

  /** Every recorded call, or those of one kind. */
  public JsonNode calls(String kind) {
    return call("calls", kind);
  }

  /** Marks now as the point {@link #changes()} compares against. */
  public void snapshot() {
    call("snapshot");
  }

  /** What changed in each table since the last snapshot. */
  public JsonNode changes() {
    return call("changes");
  }

  /** Empty tables, no stubs or calls, the default clock. */
  public void reset() {
    call("reset");
  }

  @Override
  public void close() {
    core.close();
  }

  /** {@code tests/**\/*.test.yaml} (or .yml, .json). */
  public static List<Path> findCaseFiles(Path projectDir) {
    Path tests = projectDir.resolve("tests");
    if (!Files.isDirectory(tests)) {
      return List.of();
    }
    try (Stream<Path> walk = Files.walk(tests)) {
      return walk.filter(Files::isRegularFile).filter(p -> p.getFileName().toString().matches(".*\\.test\\.(ya?ml|json)")).sorted().toList();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** Runs every case file against this fake. */
  public TestRun runCaseFiles(Path projectDir, String only) {
    List<Path> files = findCaseFiles(projectDir);
    if (files.isEmpty()) {
      return new TestRun(true, "No test files found. Add tests/<name>.test.yaml.");
    }
    JsonNode problems = call("problems");
    if (!problems.isEmpty()) {
      List<String> list = new ArrayList<>();
      problems.forEach(p -> list.add(p.asText()));
      throw new HarnessException(String.join(" ", list));
    }
    for (Path f : files) {
      try {
        JsonNode doc = YAML.readTree(f.toFile());
        call("runCases", doc, projectDir.relativize(f).toString().replace('\\', '/'), only);
      } catch (IOException e) {
        throw new HarnessException(f + ": " + e.getMessage());
      }
    }
    JsonNode r = call("report");
    return new TestRun(r.path("passed").asBoolean(), r.path("text").asText());
  }

  /** The offline checks, on what {@code AutessaCommands} built. */
  public CheckRun check(ObjectNode input) {
    JsonNode r = call("check", input);
    return new CheckRun(r.path("errors"), r.path("warnings"), r.path("text").asText());
  }

  static ObjectNode object() {
    return JSON.createObjectNode();
  }

  static ArrayNode array() {
    return JSON.createArrayNode();
  }

  /** The outcome of a test run. */
  public record TestRun(boolean passed, String report) {}

  /** The outcome of the offline checks. */
  public record CheckRun(JsonNode errors, JsonNode warnings, String report) {
    public boolean ok() {
      return errors.isEmpty();
    }
  }

  /** The fake clock. */
  public final class Clock {
    public void set(String iso) {
      call("setClock", iso);
    }

    /** Moves on by {@code 500ms}, {@code 30s}, {@code 5m}, {@code 2h} or {@code 3d}. */
    public void advance(String by) {
      call("advance", by);
    }

    public String now() {
      return call("now").asText();
    }
  }

  /** One table in the fake. */
  public final class TableHandle {
    private final String name;

    TableHandle(String name) {
      this.name = name;
    }

    /** Adds rows directly, with no access checks. Returns them with their ids. */
    @SafeVarargs
    public final JsonNode seed(Map<String, ?>... rows) {
      return call("seed", name, rows);
    }

    public JsonNode rows() {
      return call("rows", name, Map.of());
    }

    public JsonNode rows(Map<String, ?> where) {
      return call("rows", name, where);
    }

    public int count() {
      return rows().size();
    }
  }
}
