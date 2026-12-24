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

package com.autessa.cdk.deploy;

import com.autessa.core.AutessaClient;
import com.autessa.core.Json;
import com.autessa.generated.model.DeploymentResponse;
import com.autessa.generated.model.ExportResponseDraft;
import com.autessa.generated.model.ExportFile;
import com.autessa.generated.model.PreviewResponse;
import com.autessa.cdk.build.ProjectLoader;
import com.autessa.cdk.build.BuildResult;
import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.Variables;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The deploy commands: {@code build}, {@code diff}, {@code deploy}, {@code rollback}, {@code
 * deployments}, {@code pull} and {@code publish}. The Maven and Gradle plugins are thin wrappers around this class,
 * so they behave the same.
 *
 * <pre>{@code
 * AutessaCommands cmd = AutessaCommands.builder().projectDir(Path.of(".")).build();
 * cmd.diff("dev", false, false);
 * cmd.deploy("dev", false, true);
 * }</pre>
 */
public final class AutessaCommands {

  /** How long {@code deploy} waits for a deployment to finish. */
  public static final Duration DEPLOY_TIMEOUT = Duration.ofMinutes(30);

  private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

  private final Path projectDir;
  private final String projectClass;
  private final ClassLoader classLoader;
  private final Path stagesFile;
  private final String baseUrl;
  private final Function<String, String> env;
  private final Consumer<String> out;
  private final Function<DeployTarget, AutessaClient> clientFactory;
  private final Duration pollInterval;
  private final boolean skipChecks;
  private final DeploySource source;

  private AutessaCommands(Builder b) {
    this.source = b.source;
    this.skipChecks = b.skipChecks;
    this.projectDir = b.projectDir.toAbsolutePath().normalize();
    this.projectClass = b.projectClass;
    this.classLoader = b.classLoader;
    this.stagesFile = b.stagesFile;
    this.baseUrl = b.baseUrl;
    this.env = b.env;
    this.out = b.out;
    this.pollInterval = b.pollInterval;
    this.clientFactory =
        b.clientFactory != null
            ? b.clientFactory
            : t -> AutessaClient.builder().apiKey(t.deployKey()).baseUrl(baseUrl).environment(env).feature("deploy").build();
  }

  public static Builder builder() {
    return new Builder();
  }

  /** Writes {@code .autessa/manifest.json} and {@code .autessa/files/}. */
  public BuildResult build() {
    ObjectNode skeleton = ProjectLoader.load(projectDir, projectClass, classLoader);
    BuildResult r = new ManifestBuilder(projectDir).build(skeleton);
    int resources = 0;
    for (var list : r.manifest().path("resources")) {
      resources += list.size();
    }
    resources += r.manifest().path("apps").size();
    out.accept(
        "Built " + resources + " resource(s) and " + r.files().size() + " file(s) to "
            + projectDir.relativize(r.manifestPath()).toString().replace('\\', '/'));
    r.warnings().forEach(w -> out.accept("  note: " + w));
    return r;
  }

  /**
   * What the local runner needs: the built project, its tool sources, the stage's variables
   * and the secrets in {@code .env.test}.
   *
   * @param stage a stage for its variables, or null
   */
  public ObjectNode harnessInput(String stage) {
    return harnessInput(build(), stage);
  }

  private ObjectNode harnessInput(BuildResult built, String stage) {
    ObjectNode input = JSON.createObjectNode();
    input.set("manifest", built.manifest());
    ObjectNode sources = input.putObject("sources");
    for (var f : built.manifest().path("files")) {
      Path file = built.files().get(f.path("hash").asText());
      if (file != null && f.path("path").asText().endsWith(".as")) {
        sources.put(f.path("hash").asText(), new String(read(file), java.nio.charset.StandardCharsets.UTF_8));
      }
    }
    Map<String, String> env = readEnvTest();
    ObjectNode secrets = input.putObject("secrets");
    if (env != null) {
      env.forEach(secrets::put);
    }
    ObjectNode vars = input.putObject("variables");
    if (stage != null) {
      // Local runs need no deploy key, so this reads the stage without asking for one.
      StagesConfig.load(projectDir, stagesFile).variablesOf(stage).forEach((k, v) -> vars.set(k, JSON.valueToTree(v)));
    }
    Path stagesPath = stagesFile != null ? stagesFile : projectDir.resolve(StagesConfig.FILE);
    if (Files.isRegularFile(stagesPath)) {
      // Messages that suggest a stage name the project's first one.
      var names = input.putArray("stages");
      StagesConfig.load(projectDir, stagesFile).stageNames().forEach(names::add);
    }
    return input;
  }

  private Map<String, String> readEnvTest() {
    Path file = projectDir.resolve(".env.test");
    if (!java.nio.file.Files.exists(file)) {
      return null;
    }
    Map<String, String> out = new java.util.LinkedHashMap<>();
    for (String line : new String(read(file), java.nio.charset.StandardCharsets.UTF_8).split("\\R")) {
      var m = java.util.regex.Pattern.compile("^\\s*(?:export\\s+)?([^#=\\s][^=\\s]*)\\s*=\\s*(.*?)\\s*$").matcher(line);
      if (m.matches()) {
        out.put(m.group(1), m.group(2).replaceAll("^(['\"])(.*)\\1$", "$2"));
      }
    }
    return out;
  }

  /**
   * Runs {@code tests/*.test.yaml} against a fake Autessa: no account, no network.
   *
   * @param stage a stage for its variables, or null
   * @param only only cases whose name contains this, or null
   */
  public com.autessa.cdk.harness.Harness.TestRun test(String stage, String only) {
    // Cases stay stubbed unless a case or file sets models: autessa; those use AUTESSA_API_KEY or the stage's key.
    try (var h = com.autessa.cdk.harness.Harness.of(harnessInput(stage)).modelTurns(modelTurns(stage))) {
      var run = h.runCaseFiles(projectDir, only);
      out.accept(run.report());
      return run;
    }
  }

  /**
   * Builds, then every check that doesn't need a tenant. Nothing leaves this machine.
   *
   * @param stage a stage for its variables, or null
   * @param maxTools the company's tool limit, or null for the stage's {@code limits.maxTools}, then the default
   */
  public com.autessa.cdk.harness.Harness.CheckRun beforeDeploy(String stage, Integer maxTools) {
    BuildResult built = build();
    ObjectNode input = harnessInput(built, stage);
    ObjectNode check = JSON.createObjectNode();
    check.set("manifest", built.manifest());
    check.set("sources", input.get("sources"));
    ObjectNode appText = check.putObject("appText");
    for (var app : built.manifest().path("apps")) {
      for (var f : app.path("files")) {
        Path file = built.files().get(f.path("hash").asText());
        if (file != null && f.path("path").asText().matches(".*\\.(html?|js|jsx|ts|tsx|json|css)")) {
          appText.put(f.path("hash").asText(), new String(read(file), java.nio.charset.StandardCharsets.ISO_8859_1));
        }
      }
    }
    Map<String, String> env = readEnvTest();
    if (env == null) {
      check.putNull("localSecrets");
    } else {
      var names = check.putArray("localSecrets");
      env.keySet().forEach(names::add);
    }
    if (stage == null) {
      check.putNull("variables");
    } else {
      check.set("variables", input.get("variables"));
    }
    Integer limit = maxTools != null || stage == null ? maxTools : StagesConfig.load(projectDir, stagesFile).maxTools(stage);
    if (limit != null) {
      check.put("maxTools", limit);
    }
    try (var h = com.autessa.cdk.harness.Harness.of(input)) {
      return h.check(check);
    }
  }

  /**
   * Serves the project's apps against a fake Autessa, with sample data from {@code autessa.dev.yaml},
   * until the process stops.
   */
  public void dev(String stage, int port, List<String> apps, boolean skipBuild) {
    ObjectNode input = harnessInput(stage);
    input.put("lenientStubs", true);
    var turns = modelTurns(stage);
    // Agents answer on Autessa's models when there is a key, else from stubs (said once).
    input.put("models", turns != null ? "autessa" : "stub");
    List<com.autessa.cdk.harness.DevServer.App> list = new ArrayList<>();
    for (var a : ProjectLoader.load(projectDir, projectClass, classLoader).path("apps")) {
      String id = a.path("logicalId").asText();
      if (a.hasNonNull("dir") && (apps == null || apps.isEmpty() || apps.contains(id))) {
        list.add(new com.autessa.cdk.harness.DevServer.App(id, Path.of(a.path("dir").asText()), a.path("outDir").isTextual() ? a.path("outDir").asText() : null));
      }
    }
    if (input.path("manifest").path("resources").path("agents").size() > 0) {
      out.accept(turns != null ? "  agents: on Autessa's models" : "  agents: stubbed replies. Set AUTESSA_API_KEY to run them on Autessa's models.");
    }
    try (var h = com.autessa.cdk.harness.Harness.of(input).modelTurns(turns);
        var server = com.autessa.cdk.harness.DevServer.start(h, projectDir, list, port, skipBuild, out)) {
      out.accept("Serving " + server.urls().size() + " app(s) on a fake Autessa. Press Ctrl+C to stop.");
      Thread.currentThread().join();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  /**
   * Talks to one of the project's agents locally, reading messages from {@code in} until an empty line, {@code
   * exit} or the end of input. The agent's tools run on the fake; each tool call is printed with its result.
   *
   * @param stage a stage for its variables (and, for Autessa's models, its deploy key when AUTESSA_API_KEY isn't
   *     set), or null
   * @param models {@code AUTESSA} (the default) sends each model turn to Autessa; {@code STUB} uses stubbed replies
   * @return how many messages were sent
   * @throws com.autessa.cdk.harness.HarnessException when a turn fails (no key, a refused key, ...); never a fallback
   *     to stubbed replies
   */
  public int chat(String stage, String agent, com.autessa.cdk.harness.ChatSession.Models models, java.io.BufferedReader in) {
    return chat(stage, agent, models, null, in);
  }

  /**
   * Like {@link #chat(String, String, com.autessa.cdk.harness.ChatSession.Models, java.io.BufferedReader)}, with
   * the signed-in app user the agent sees ({@code asUser}, an email, or null). Autessa answers each turn the way it
   * answers the deployed agent; only the tool calls run here.
   */
  public int chat(String stage, String agent, com.autessa.cdk.harness.ChatSession.Models models, String asUser, java.io.BufferedReader in) {
    com.autessa.cdk.harness.ChatSession.Models mode = models == null ? com.autessa.cdk.harness.ChatSession.Models.AUTESSA : models;
    if (agent == null || agent.isBlank()) {
      throw new IllegalStateException("Name the agent to chat with, e.g. -Dautessa.agent=Assistant");
    }
    BuildResult built = build();
    List<String> agents = new ArrayList<>();
    built.manifest().path("resources").path("agents").forEach(a -> agents.add(a.path("logicalId").asText()));
    if (!agents.contains(agent)) {
      throw new IllegalStateException(
          "No agent " + agent + " in this project." + (agents.isEmpty() ? " It has no agents." : " Its agents: " + String.join(", ", agents) + "."));
    }
    ObjectNode input = harnessInput(built, stage);
    if (mode == com.autessa.cdk.harness.ChatSession.Models.STUB) {
      input.put("lenientStubs", true);
    }
    com.fasterxml.jackson.databind.JsonNode devDoc = null;
    Path devFile = projectDir.resolve("autessa.dev.yaml");
    if (Files.exists(devFile)) {
      try {
        devDoc = new ObjectMapper(new YAMLFactory()).readTree(devFile.toFile());
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    try (var h = com.autessa.cdk.harness.Harness.of(input)) {
      if (mode == com.autessa.cdk.harness.ChatSession.Models.AUTESSA) {
        h.modelTurns(modelTurns(stage));
      }
      var session = h.chat(agent, mode, devDoc).appUser(asUser);
      out.accept("Chatting with " + agent + " ("
          + (mode == com.autessa.cdk.harness.ChatSession.Models.AUTESSA ? "Autessa, as the deployed agent would answer" : "stubbed replies")
          + "). Its tools run here. Type a message; an empty line or exit stops.");
      return converse(agent, in, session::send);
    }
  }

  /** Reads messages until an empty line, {@code exit} or the end of input, printing each turn the same way. */
  private int converse(String agent, java.io.BufferedReader in,
      java.util.function.Function<String, com.autessa.cdk.harness.ChatSession.Turn> send) {
    int sent = 0;
    while (true) {
      String line;
      try {
        line = in.readLine();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      if (line == null || line.isBlank() || line.strip().equalsIgnoreCase("exit")) {
        return sent;
      }
      var turn = send.apply(line);
      sent++;
      for (var call : turn.toolCalls()) {
        out.accept("  [tool] " + call.path("name").asText() + " " + call.path("arguments") + " -> "
            + (call.path("ok").asBoolean() ? call.path("result").asText("") : "error: " + call.path("error").asText()));
      }
      turn.logs().forEach(l -> out.accept("  [log] " + l));
      if (!turn.ok()) {
        throw new com.autessa.cdk.harness.HarnessException(turn.error());
      }
      String note = turn.blocked()
          ? "  (blocked by the firewall policy; this is its safe reply)"
          : "max_iterations".equals(turn.stopReason()) ? "  (stopped after " + turn.turns() + " model turns: the agent's maxIterations)" : "";
      out.accept(agent + ": " + (turn.reply() == null ? "(no reply)" : turn.reply()) + note);
    }
  }

  /** The tenant's agent that chat with a stage sets up and talks to. */
  public static final String HARNESS_AGENT_NAME = "local-harness-agent";

  private static final String HARNESS_AGENT_PATH = "/clients/deploy/harness-agent";

  /** What chat with a stage says when the deploy key may not chat. */
  public static String noHarnessScope(String stage) {
    return "The " + stage + " deploy key can't chat with agents. A company admin can give it the \"Chat with agents from"
        + " your machine\" permission in Settings > Deploy keys, then try again.";
  }

  /**
   * Chats with {@code agent} in {@code stage}'s tenant. With the stage's deploy key (it needs the "Chat with agents from
   * your machine" permission), sets up a chat copy of this agent in the tenant with this agent's settings (it is
   * created the first time), then talks to it. Its tools, table and MCP server are the ones deployed to the stage, and they run in
   * Autessa. Nothing is deployed: deploy history and rollback don't change. Output is the same as local chat: the
   * reply, and any tool calls the response reports.
   *
   * @param agent the agent's logicalId (or name)
   * @return how many messages were sent
   * @throws com.autessa.cdk.harness.HarnessException when there is no key, or Autessa refuses the setup or a turn
   */
  public int chatDeployed(String stage, String agent, java.io.BufferedReader in) {
    if (agent == null || agent.isBlank()) {
      throw new IllegalStateException("Name the agent to chat with, e.g. -Dautessa.agent=Assistant");
    }
    if (!StagesConfig.load(projectDir, stagesFile).stageNames().contains(stage)) {
      throw new IllegalStateException("No stage " + stage + " in " + StagesConfig.FILE + ".");
    }
    DeployTarget target;
    try {
      // The same deploy key a deploy to this stage uses.
      target = targets(stage).get(0);
    } catch (IllegalStateException e) {
      throw new com.autessa.cdk.harness.HarnessException(e.getMessage());
    }

    // The agent's entry exactly as the deploy sends it, with the stage's variable values and firewall setting.
    ObjectNode manifest = build().manifest();
    com.fasterxml.jackson.databind.JsonNode entry = null;
    List<String> ids = new ArrayList<>();
    for (var a : manifest.path("resources").path("agents")) {
      ids.add(a.path("logicalId").asText());
      if (entry == null && agent.equals(a.path("logicalId").asText())) {
        entry = a;
      }
    }
    for (var a : manifest.path("resources").path("agents")) {
      if (entry == null && agent.equals(a.path("name").asText(null))) {
        entry = a;
      }
    }
    if (entry == null) {
      throw new IllegalStateException(
          "No agent " + agent + " in this project." + (ids.isEmpty() ? " It has no agents." : " Its agents: " + String.join(", ", ids) + "."));
    }
    String logicalId = entry.path("logicalId").asText();
    ObjectNode body = JSON.createObjectNode();
    body.put("stage", target.stage());
    body.set("agent", entry);
    body.set("variables", variableValues(manifest, stage));
    for (var f : manifest.path("firewallPolicies")) {
      if (logicalId.equals(f.path("agent").asText(null)) && f.has("setting")) {
        body.set("firewall", f.get("setting"));
        break;
      }
    }

    AutessaClient client = clientFactory.apply(target).forFeature("harness-chat");
    try {
      client.execute(com.autessa.core.http.ApiRequest.put(HARNESS_AGENT_PATH).json(body).options(tenantOf(target)).build());
    } catch (com.autessa.core.errors.AutessaException e) {
      throw new com.autessa.cdk.harness.HarnessException(deployedError(e, stage));
    }

    String[] conversation = {null};
    out.accept("Chatting with " + agent + " in " + stage + " (key from " + target.deployKeyEnv()
        + "). Its tools run in Autessa.");
    out.accept("Type a message; an empty line or exit stops.");
    try {
      return converse(agent, in, message -> {
        ObjectNode m = JSON.createObjectNode();
        m.put("message", message);
        if (conversation[0] != null) {
          m.put("conversationId", conversation[0]);
        }
        try {
          var raw = client.execute(com.autessa.core.http.ApiRequest.post(HARNESS_AGENT_PATH + "/messages").json(m)
              .options(tenantOf(target)).build(), com.fasterxml.jackson.databind.JsonNode.class);
          if (raw.path("conversationId").isTextual()) {
            conversation[0] = raw.path("conversationId").asText();
          }
          return deployedTurn(conversation[0], raw);
        } catch (com.autessa.core.errors.AutessaException e) {
          return new com.autessa.cdk.harness.ChatSession.Turn(conversation[0], null, false, "error", deployedError(e, stage),
              "AGENT_FAILED", List.of(), 0, List.of());
        }
      });
    } finally {
      if (conversation[0] != null) {
        try {
          client.execute(com.autessa.core.http.ApiRequest.post(HARNESS_AGENT_PATH + "/close")
              .json(Map.of("conversationId", conversation[0])).options(tenantOf(target)).build());
        } catch (RuntimeException e) {
          // The conversation ends on its own.
        }
      }
    }
  }

  /** The variable values a deploy to the stage would use: each declared default, then the stage's values. */
  private ObjectNode variableValues(ObjectNode manifest, String stage) {
    ObjectNode vars = JSON.createObjectNode();
    manifest.path("variables").properties().forEach(e -> {
      var d = e.getValue().get("defaultValue");
      if (d != null && !d.isNull()) {
        vars.set(e.getKey(), d);
      }
    });
    StagesConfig.load(projectDir, stagesFile).variablesOf(stage).forEach((k, v) -> vars.set(k, JSON.valueToTree(v)));
    return vars;
  }

  /** Names the stage's tenant, so the server refuses a key that belongs to another tenant. */
  private static com.autessa.core.http.RequestOptions tenantOf(DeployTarget target) {
    return com.autessa.core.http.RequestOptions.builder().header(DeployClient.TENANT_HEADER, target.tenant()).build();
  }

  private static String deployedError(com.autessa.core.errors.AutessaException e, String stage) {
    String message = e.getErrorMessage() != null ? e.getErrorMessage() : e.getMessage();
    if (e.getStatus() == 401) {
      return "Autessa refused the " + stage + " deploy key (401). Check the key, then try again.";
    }
    String all = (message + " " + e.getDetails().getOrDefault("errors", "")).toLowerCase(java.util.Locale.ROOT);
    if (e.getStatus() == 403 && (all.contains("harness_chat") || all.contains("scope"))) {
      return noHarnessScope(stage);
    }
    return message;
  }

  /**
   * A reply as a chat turn: every TEXT part of {@code output}, joined; the safe reply when blocked; tool calls when
   * the response reports them ({@code toolCalls}). An {@code errors} array fails the turn with those messages.
   */
  private static com.autessa.cdk.harness.ChatSession.Turn deployedTurn(String conversationId, com.fasterxml.jackson.databind.JsonNode raw) {
    var errors = raw.path("errors");
    if (errors.isArray() && errors.size() > 0) {
      List<String> messages = new ArrayList<>();
      errors.forEach(x -> messages.add(x.isTextual() ? x.asText() : x.toString()));
      return new com.autessa.cdk.harness.ChatSession.Turn(conversationId, null, false, "error", String.join("; ", messages),
          "AGENT_FAILED", List.of(), 0, List.of());
    }
    List<com.fasterxml.jackson.databind.JsonNode> calls = new ArrayList<>();
    int i = 0;
    for (var t : raw.path("toolCalls")) {
      i++;
      ObjectNode c = JSON.createObjectNode();
      c.put("id", t.path("id").asText("call-" + i));
      c.put("name", t.path("name").asText(""));
      c.putNull("tool");
      c.set("arguments", t.has("arguments") ? t.get("arguments") : JSON.createObjectNode());
      boolean ok = !t.hasNonNull("error");
      c.put("ok", ok);
      var result = t.get("result");
      if (result == null || result.isNull()) {
        c.putNull("result");
      } else {
        c.put("result", result.isTextual() ? result.asText() : result.toString());
      }
      if (ok) {
        c.putNull("error");
      } else {
        c.put("error", t.get("error").isObject() ? t.get("error").path("message").asText() : t.get("error").asText());
      }
      calls.add(c);
    }
    StringBuilder text = new StringBuilder();
    for (var o : raw.path("output")) {
      if (o.path("outputType").asText("TEXT").equals("TEXT") && o.path("content").isTextual()) {
        text.append(o.path("content").asText());
      }
    }
    boolean blocked = raw.path("blocked").asBoolean(false);
    String reply = blocked && raw.path("safeReply").isTextual() ? raw.path("safeReply").asText() : text.toString();
    return new com.autessa.cdk.harness.ChatSession.Turn(conversationId, reply, blocked, blocked ? "blocked" : "end_turn",
        null, null, List.copyOf(calls), 1, List.of());
  }

  /** Sends model turns with AUTESSA_API_KEY, else with the stage's deploy key; null when there is neither. */
  private java.util.function.Function<com.fasterxml.jackson.databind.JsonNode, com.fasterxml.jackson.databind.JsonNode> modelTurns(String stage) {
    com.autessa.core.ExtraHeaders.fromEnv(env); // A malformed setting stops the run; it isn't a missing key.
    String key = env.apply(AutessaClient.ENV_API_KEY);
    if (key != null && !key.isBlank()) {
      return new com.autessa.cdk.harness.ModelTurnClient(AutessaClient.builder().apiKey(key).baseUrl(baseUrl).environment(env).build());
    }
    if (stage != null && !stage.isBlank()) {
      try {
        List<DeployTarget> ts = targets(stage);
        if (!ts.isEmpty()) {
          return new com.autessa.cdk.harness.ModelTurnClient(clientFactory.apply(ts.get(0)));
        }
      } catch (RuntimeException e) {
        // No deploy key in the stage's variable; AUTESSA_DEPLOY_KEY below.
      }
    }
    String deployKey = env.apply(StagesConfig.DEFAULT_KEY_ENV);
    if (deployKey != null && !deployKey.isBlank()) {
      return new com.autessa.cdk.harness.ModelTurnClient(AutessaClient.builder().apiKey(deployKey).baseUrl(baseUrl).environment(env).build());
    }
    return null;
  }

  /**
   * Prints what deploying would change on each target of a stage. Nothing is changed.
   *
   * @param failOnWiden throw when any change widens access (useful in CI)
   */
  public List<DiffPrinter.Summary> diff(String stage, boolean prune, boolean failOnWiden) {
    BuildResult built = build();
    List<DiffPrinter.Summary> summaries = new ArrayList<>();
    int widening = 0;
    for (DeployTarget t : targets(stage)) {
      DeployClient dc = deployClient(t);
      ObjectNode manifest = resolve(built, t);
      uploadMissing(dc, built, t);
      String hash = uploadIfLarge(dc, manifest, t);
      PreviewResponse preview =
          hash == null
              ? dc.preview(manifest, t.stage(), prune, t.variables(), t.permissionsDrift(), t.allowPhonePurchase())
              : dc.previewUploaded(hash, t.stage(), prune, t.variables(), t.permissionsDrift(), t.allowPhonePurchase());
      out.accept(DiffPrinter.print(t.label(), preview));
      DiffPrinter.Summary s = DiffPrinter.summarize(preview);
      widening += s.widens();
      summaries.add(s);
    }
    if (failOnWiden && widening > 0) {
      throw new DeployRefusedException(DeployRefusedException.Reason.WIDENS, null, widening,
          widening + " change(s) widen access. Review them, or run without failOnWiden.");
    }
    return summaries;
  }

  /**
   * Deploys to every target of a stage: build, upload new files, preview, apply, and (when {@code
   * wait}) wait for the result.
   *
   * @param prune also delete resources that are no longer in the project
   * @throws IllegalStateException when a deployment fails, or a change widens access; later targets are
   *     not deployed
   */
  public List<DeploymentResponse> deploy(String stage, boolean prune, boolean wait) {
    return deploy(stage, prune, wait, false);
  }

  /**
   * Same as {@link #deploy(String, boolean, boolean)}. Every deploy runs a preview first and refuses when any
   * change widens access, unless {@code allowWiden} is set, and when any change costs money ({@code WILL
   * PURCHASE}), which needs {@link #deploy(String, boolean, boolean, boolean, boolean) allowPurchase}.
   */
  public List<DeploymentResponse> deploy(String stage, boolean prune, boolean wait, boolean allowWiden) {
    return deploy(stage, prune, wait, allowWiden, false);
  }

  /**
   * Same as {@link #deploy(String, boolean, boolean, boolean)}, and also deploys changes that cost money
   * (buying a phone number, marked {@code WILL PURCHASE}) when {@code allowPurchase} is set. The server buys
   * only when the stage also sets {@code allowPhonePurchase: true}.
   */
  public List<DeploymentResponse> deploy(
      String stage, boolean prune, boolean wait, boolean allowWiden, boolean allowPurchase) {
    return deploy(stage, prune, wait, allowWiden, allowPurchase, false, false);
  }

  /**
   * Same as {@link #deploy(String, boolean, boolean, boolean, boolean)}, and also takes over resources already
   * in the tenant under the project's names (marked {@code ADOPT}; the project's version replaces them) when
   * {@code adopt} is set, and deletes the columns the project dropped, with their data (marked {@code DELETES
   * DATA}), when {@code allowDestructive} is set.
   */
  public List<DeploymentResponse> deploy(
      String stage, boolean prune, boolean wait, boolean allowWiden, boolean allowPurchase, boolean adopt, boolean allowDestructive) {
    if (!skipChecks) {
      var checked = beforeDeploy(stage, null);
      if (!checked.ok()) {
        out.accept(checked.report());
        throw new DeployRefusedException(DeployRefusedException.Reason.CHECKS, stage, checked.errors().size(),
            "Not deploying to " + stage + ": the offline checks found " + checked.errors().size() + " problem(s), listed above.");
      }
    }
    BuildResult built = build();
    List<DeploymentResponse> results = new ArrayList<>();
    for (DeployTarget t : targets(stage)) {
      DeployClient dc = deployClient(t);
      ObjectNode manifest = resolve(built, t);
      uploadMissing(dc, built, t);
      String hash = uploadIfLarge(dc, manifest, t);
      PreviewResponse preview =
          hash == null
              ? dc.preview(manifest, t.stage(), prune, t.variables(), t.permissionsDrift(), t.allowPhonePurchase(), adopt, allowDestructive)
              : dc.previewUploaded(hash, t.stage(), prune, t.variables(), t.permissionsDrift(), t.allowPhonePurchase(), adopt, allowDestructive);
      out.accept(DiffPrinter.print(t.label(), preview));
      DiffPrinter.Summary summary = DiffPrinter.summarize(preview);
      if (!summary.hasChanges()) {
        out.accept("Nothing to deploy to " + t.label() + ".");
        continue;
      }
      if (!allowWiden && (summary.widens() > 0 || Boolean.TRUE.equals(preview.getWidens()))) {
        int n = Math.max(summary.widens(), 1);
        throw new DeployRefusedException(DeployRefusedException.Reason.WIDENS, t.label(), n,
            "Not deploying to " + t.label() + ": " + n
                + " change(s) widen access (marked WIDENS above). Review them, then deploy with allowWiden.");
      }
      if (!allowPurchase && (summary.purchases() > 0 || Boolean.TRUE.equals(preview.getCostBearing()))) {
        int n = Math.max(summary.purchases(), 1);
        throw new DeployRefusedException(DeployRefusedException.Reason.PURCHASE, t.label(), n,
            "Not deploying to " + t.label() + ": " + n
                + " change(s) cost money (marked WILL PURCHASE above). Review them, then deploy with allowPurchase.");
      }
      if (!adopt && summary.adopts() > 0) {
        throw new DeployRefusedException(DeployRefusedException.Reason.ADOPT, t.label(), summary.adopts(),
            "Not deploying to " + t.label() + ": " + summary.adopts()
                + " change(s) take over existing resources (marked ADOPT above), and the project's version replaces them."
                + " Review them, then deploy with adopt.");
      }
      if (!allowDestructive && summary.destructive() > 0) {
        throw new DeployRefusedException(DeployRefusedException.Reason.DESTRUCTIVE, t.label(), summary.destructive(),
            "Not deploying to " + t.label() + ": " + summary.destructive()
                + " change(s) delete columns and their data (marked DELETES DATA above). Review them, then deploy with allowDestructive.");
      }
      DeploymentResponse started =
          hash == null
              ? dc.apply(manifest, t.stage(), prune, t.variables(), t.permissionsDrift(), t.allowPhonePurchase(), adopt, allowDestructive)
              : dc.applyUploaded(hash, t.stage(), prune, t.variables(), t.permissionsDrift(), t.allowPhonePurchase(), adopt, allowDestructive);
      out.accept("Deployment " + started.getDeploymentId() + " started on " + t.label());
      if (!wait) {
        results.add(new DeploymentResponse().deploymentId(started.getDeploymentId()).status(DeploymentResponse.StatusEnum.RUNNING).stage(t.stage()));
        continue;
      }
      DeploymentResponse d = dc.waitForDeployment(started.getDeploymentId(), pollInterval, DEPLOY_TIMEOUT);
      results.add(d);
      if (d.getStatus() != DeploymentResponse.StatusEnum.SUCCEEDED) {
        throw new IllegalStateException(
            "Deployment " + d.getDeploymentId() + " on " + t.label() + " ended " + d.getStatus()
                + (d.getError() == null ? "" : ": " + d.getError()));
      }
      out.accept("Deployment " + d.getDeploymentId() + " on " + t.label() + " SUCCEEDED");
    }
    return results;
  }

  /** Rolls each target of a stage back to its last good deployment (or {@code toDeploymentId}). */
  public List<String> rollback(String stage, String toDeploymentId) {
    List<String> ids = new ArrayList<>();
    for (DeployTarget t : targets(stage)) {
      DeploymentResponse r = deployClient(t).rollback(t.stage(), toDeploymentId);
      out.accept("Rollback " + r.getDeploymentId() + " started on " + t.label());
      ids.add(r.getDeploymentId());
    }
    return ids;
  }

  /**
   * Removes the whole project from each target of a stage: deletes what the stage's deploys made (tables with all their
   * rows) and releases what they adopted. Each target is previewed first, its steps printed (each one that deletes data
   * marked {@code DELETES DATA}), and nothing is removed until the project's name is typed on {@code in}, or given as
   * {@code confirm} (for pipelines). The removal sends the preview's fingerprint, so it does exactly what was shown.
   *
   * @param confirm the project's name, or null to ask for it on {@code in}
   * @param revokeDeployKeys also revoke the company's deploy keys that deploy only this project
   * @param wait follow each removal until it finishes
   * @param in where the typed name comes from when {@code confirm} is null
   * @throws IllegalStateException when the name doesn't match (nothing is removed from that target or any after it), or a
   *     removal fails
   */
  public List<DeploymentResponse> remove(String stage, String confirm, boolean revokeDeployKeys, boolean wait, java.io.BufferedReader in) {
    String name = projectName();
    if (name == null) {
      throw new IllegalStateException("Can't read the project's name, so there is nothing to remove. Check that the project loads.");
    }
    if (confirm != null && !confirm.trim().equals(name)) {
      throw new IllegalStateException("Not removing: confirm is \"" + confirm.trim() + "\", but the project is \"" + name + "\".");
    }
    List<DeploymentResponse> results = new ArrayList<>();
    for (DeployTarget t : targets(stage)) {
      DeployClient dc = deployClient(t);
      RemovalPreview preview = dc.removePreview(name, t.stage(), revokeDeployKeys);
      if (preview.nothingToRemove()) {
        out.accept("Nothing to remove: project " + name + " has nothing left on " + t.label() + ".");
        continue;
      }
      out.accept(preview.print(t.label()));
      if (preview.deletesData()) {
        out.accept("This DELETES DATA on " + t.label() + ", and it can't be undone.");
      }
      if (confirm == null) {
        out.accept("Type the project's name (" + name + ") to remove it from " + t.label() + ":");
        String typed;
        try {
          typed = in == null ? null : in.readLine();
        } catch (java.io.IOException e) {
          typed = null;
        }
        if (typed == null || !typed.trim().equals(name)) {
          throw new IllegalStateException("Not removing project " + name + " from " + t.label() + ": the name typed doesn't match.");
        }
      }
      DeploymentResponse started = dc.remove(preview, name, revokeDeployKeys);
      out.accept("Removal " + started.getDeploymentId() + " started on " + t.label());
      if (!wait) {
        results.add(started);
        continue;
      }
      DeploymentResponse d = dc.waitForDeployment(started.getDeploymentId(), pollInterval, DEPLOY_TIMEOUT);
      results.add(d);
      if (d.getStatus() != DeploymentResponse.StatusEnum.SUCCEEDED) {
        throw new IllegalStateException("Removal " + d.getDeploymentId() + " on " + t.label() + " ended " + d.getStatus()
            + (d.getError() == null ? "" : ": " + d.getError()) + ". Run remove again to finish it.");
      }
      out.accept("Removal " + d.getDeploymentId() + " on " + t.label() + " SUCCEEDED");
    }
    return results;
  }

  /** Lists recent deployments for each target of a stage. */
  public List<DeploymentResponse> deployments(String stage, int limit) {
    List<DeploymentResponse> all = new ArrayList<>();
    for (DeployTarget t : targets(stage)) {
      List<DeploymentResponse> list = deployClient(t).deployments(t.stage()).take(limit);
      out.accept("Deployments on " + t.label() + ":");
      for (DeploymentResponse d : list) {
        out.accept(String.format("  %-24s %-12s %s", d.getDeploymentId(), d.getStatus(), d.getStartedAt() == null ? "" : d.getStartedAt()));
      }
      if (list.isEmpty()) {
        out.accept("  (none yet)");
      }
      all.addAll(list);
    }
    return all;
  }

  private static final Pattern LISTING_VERSION = Pattern.compile("^\\d{1,6}\\.\\d{1,6}\\.\\d{1,6}$");

  /**
   * Publishes what a stage has deployed as a version of the company's Marketplace listing, as described in {@code
   * autessa.listing.yaml}: the listing is created the first time, then gets a new version each time. Uses the stage's
   * deploy key, which needs the "Publish to Marketplace" permission ({@code MARKETPLACE_PUBLISH}). One stage only: a
   * fanout group is many tenants, and a listing comes from one.
   *
   * @param version the version, e.g. {@code 1.2.0}, or null for 1.0.0, then the next patch; one the listing already
   *     has changes nothing
   * @param changelog what changed in this version, or null
   * @param release {@code draft} (the default when null: private to the company's listing editors), {@code company}
   *     (shown to the company) or {@code review} (submitted; public listings wait for Autessa's review)
   * @param notes notes for the reviewers ({@code review}), or null
   * @throws IllegalStateException before anything is sent when the stage is a fanout group, the release or version is
   *     not valid, or {@code autessa.listing.yaml} is missing or invalid
   */
  public PublishResult publish(String stage, String version, String changelog, String release, String notes) {
    return publish(stage, version, changelog, release, notes, null);
  }

  /** Same, with the listing given here instead of read from {@code autessa.listing.yaml} (when {@code listing} is not null). */
  public PublishResult publish(String stage, String version, String changelog, String release, String notes, Listing listing) {
    if (stage == null || stage.isBlank() || StagesConfig.load(projectDir, stagesFile).isFanout(stage)) {
      throw new IllegalStateException(
          "publish takes one stage (the stage whose last deploy becomes the listing version), e.g. -Dautessa.stage=prod; not a fanout group.");
    }
    Listing.Release how = Listing.Release.parse(release);
    if (version != null && !version.isBlank() && !LISTING_VERSION.matcher(version).matches()) {
      throw new IllegalStateException("version must look like 1.2.0, not \"" + version + "\".");
    }
    Listing l = listing != null ? listing : Listing.load(projectDir);
    List<DeployTarget> ts = targets(stage);
    if (ts.size() != 1) {
      throw new IllegalStateException("publish takes one stage, not a fanout (" + stage + " has " + ts.size() + " tenants)");
    }
    DeployTarget t = ts.get(0);
    ObjectNode body = JSON.createObjectNode();
    body.put("stage", t.stage());
    String project = projectName();
    if (project != null) {
      body.put("project", project);
    }
    body.put("slug", l.slug());
    putIf(body, "name", l.name());
    putIf(body, "description", l.description());
    putIf(body, "longDescription", l.longDescription());
    if (l.tags() != null) {
      l.tags().forEach(body.putArray("tags")::add);
    }
    putIf(body, "thumbnailUrl", l.thumbnail());
    if (l.screenshots() != null) {
      l.screenshots().forEach(body.putArray("previewImageUrls")::add);
    }
    putIf(body, "audience", l.audience());
    putIf(body, "version", version == null || version.isBlank() ? null : version);
    putIf(body, "changelog", changelog == null || changelog.isEmpty() ? null : changelog);
    body.put("release", how.name());
    putIf(body, "submissionNotes", notes == null || notes.isEmpty() ? null : notes);
    out.accept("Publishing " + t.label() + " as " + l.slug() + (body.has("version") ? " " + version : ""));
    PublishResult r = PublishResult.from(t.label(), deployClient(t).publish(body));
    String what = r.unchanged() ? "already has" : r.created() ? "created with" : "published";
    out.accept(t.label() + " -> " + r.slug() + " " + what + " version " + r.version()
        + (r.reviewStatus() != null ? " (" + r.reviewStatus() + ")" : ""));
    r.warnings().forEach(w -> out.accept("  warning: " + w));
    return r;
  }

  private static void putIf(ObjectNode body, String key, String value) {
    if (value != null) {
      body.put(key, value);
    }
  }

  /** The project's name (its {@code name}, {@code project} or {@code metadata.name}), or null when it can't be read. */
  private String projectName() {
    try {
      ObjectNode p = ProjectLoader.load(projectDir, projectClass, classLoader);
      for (String ptr : List.of("/name", "/project", "/metadata/name")) {
        var n = p.at(ptr);
        if (n.isTextual() && !n.asText().isBlank()) {
          return n.asText();
        }
      }
    } catch (RuntimeException e) {
      // The server names the listing's project from the stage alone.
    }
    return null;
  }

  /**
   * Exports a stage's tenant into project files: {@code autessa.yaml} (or {@code
   * autessa.pulled.yaml} when one exists) plus tool, type and app sources.
   *
   * @param resources logical ids to pull, or {@code null} for everything
   * @param force overwrite files that already exist
   * @return the manifest file written
   */
  public Path pull(String stage, List<String> resources, boolean force) {
    List<DeployTarget> ts = targets(stage);
    if (ts.size() != 1) {
      throw new IllegalStateException("Pull from a single stage, not a fanout (" + stage + " has " + ts.size() + " tenants)");
    }
    DeployClient dc = deployClient(ts.get(0));
    ExportResponseDraft export = dc.export(resources, ts.get(0).stage());
    Path manifestFile = projectDir.resolve("autessa.yaml");
    if (Files.exists(manifestFile) && !force) {
      manifestFile = projectDir.resolve("autessa.pulled.yaml");
    }
    int written = 0;
    int skipped = 0;
    try {
      ObjectMapper yaml =
          new ObjectMapper(new YAMLFactory().disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER))
              .setSerializationInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL);
      Object manifest = Json.newMapper().convertValue(export.getManifest(), Object.class);
      Files.writeString(manifestFile, yaml.writeValueAsString(manifest));
      if (export.getFiles() != null) {
        for (ExportFile f : export.getFiles()) {
          if (f.getPath() == null || f.getUrl() == null) {
            continue;
          }
          Path target = projectDir.resolve(f.getPath()).normalize();
          if (!target.startsWith(projectDir)) {
            out.accept("Skipped " + f.getPath() + ": outside the project folder");
            continue;
          }
          if (Files.exists(target) && !force) {
            skipped++;
            continue;
          }
          Files.createDirectories(target.getParent());
          Files.write(target, dc.download(f.getUrl()));
          written++;
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    out.accept(
        "Pulled " + ts.get(0).label() + " into " + projectDir.relativize(manifestFile) + " and " + written + " file(s)"
            + (skipped > 0 ? " (" + skipped + " existing file(s) kept; use force to overwrite)" : ""));
    return manifestFile;
  }

  /** A deploy API client for a target; deploys and rollbacks say where they come from. */
  private DeployClient deployClient(DeployTarget t) {
    return new DeployClient(clientFactory.apply(t), DeploySource.headers(source, env), t.tenant());
  }

  private List<DeployTarget> targets(String stage) {
    if (stage == null || stage.isBlank()) {
      throw new IllegalStateException("Name a stage, e.g. -Dautessa.stage=dev");
    }
    return StagesConfig.load(projectDir, stagesFile).resolve(stage, env);
  }

  /** Uploads the project files this tenant doesn't have yet: a preview reads them too. */
  private void uploadMissing(DeployClient dc, BuildResult built, DeployTarget t) {
    List<String> missing = dc.missingFiles(new ArrayList<>(built.files().keySet()));
    if (missing.isEmpty()) {
      return;
    }
    Map<String, byte[]> upload = new LinkedHashMap<>();
    for (String h : missing) {
      Path p = built.files().get(h);
      if (p != null) {
        upload.put(h, read(p));
      }
    }
    dc.uploadFiles(upload);
    out.accept("Uploaded " + upload.size() + " new file(s) to " + t.label());
  }

  /** Manifests larger than this are uploaded as a file and sent by {@code manifestHash}. */
  static final int INLINE_MANIFEST_LIMIT = 4 * 1024 * 1024;

  /**
   * Uploads the manifest as a file when it is too large to send inline, and returns its {@code sha256:<hex>}
   * hash; {@code null} when it goes inline.
   */
  private String uploadIfLarge(DeployClient dc, ObjectNode manifest, DeployTarget t) {
    byte[] bytes = DeployClient.manifestBytes(manifest);
    if (bytes.length <= INLINE_MANIFEST_LIMIT) {
      return null;
    }
    String hash = DeployClient.manifestHash(bytes);
    if (!dc.missingFiles(List.of(hash)).isEmpty()) {
      dc.uploadFiles(Map.of(hash, bytes));
    }
    out.accept("Uploaded the manifest (" + bytes.length / 1024 + " KB) to " + t.label() + " as " + hash);
    return hash;
  }

  /** The manifest as sent: {@code {{name}}} placeholders stay in; the stage's values go alongside. */
  private static ObjectNode resolve(BuildResult built, DeployTarget t) {
    Variables.check(built.manifest(), t.variables(), Json.newMapper());
    return built.manifest();
  }

  private static byte[] read(Path p) {
    try {
      return Files.readAllBytes(p);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static final class Builder {
    private Path projectDir = Path.of(".");
    private String projectClass;
    private ClassLoader classLoader;
    private Path stagesFile;
    private String baseUrl;
    private Function<String, String> env = System::getenv;
    private Consumer<String> out = System.out::println;
    private Function<DeployTarget, AutessaClient> clientFactory;
    private Duration pollInterval = Duration.ofSeconds(3);
    private boolean skipChecks;
    private DeploySource source;

    /**
     * Where deploys and rollbacks come from, shown on the tenant's Deployments page. Default: {@code
     * GITHUB_ACTION} when {@code GITHUB_ACTIONS=true}, else {@code CLI}. A program may say {@code API}.
     */
    public Builder source(DeploySource source) {
      this.source = source;
      return this;
    }

    /** Don't run the offline checks before a deploy. */
    public Builder skipChecks(boolean skip) {
      this.skipChecks = skip;
      return this;
    }

    public Builder projectDir(Path dir) {
      this.projectDir = Objects.requireNonNull(dir);
      return this;
    }

    /** The {@link com.autessa.cdk.AutessaProject} class, when not found automatically. */
    public Builder projectClass(String className) {
      this.projectClass = className;
      return this;
    }

    /** Where to load the project class from (your compiled classes and dependencies). */
    public Builder classLoader(ClassLoader cl) {
      this.classLoader = cl;
      return this;
    }

    /** Default: {@code autessa.stages.yaml} in the project folder. */
    public Builder stagesFile(Path file) {
      this.stagesFile = file;
      return this;
    }

    /** Default: env {@code AUTESSA_BASE_URL}, else {@code https://api.autessa.com}. */
    public Builder baseUrl(String url) {
      this.baseUrl = url;
      return this;
    }

    public Builder environment(Function<String, String> env) {
      this.env = Objects.requireNonNull(env);
      return this;
    }

    /** Where progress lines go. Default {@code System.out}. */
    public Builder output(Consumer<String> out) {
      this.out = Objects.requireNonNull(out);
      return this;
    }

    /** How to build the API client for a target (tests and custom HTTP setups). */
    public Builder clientFactory(Function<DeployTarget, AutessaClient> factory) {
      this.clientFactory = factory;
      return this;
    }

    public Builder pollInterval(Duration interval) {
      this.pollInterval = Objects.requireNonNull(interval);
      return this;
    }

    public AutessaCommands build() {
      return new AutessaCommands(this);
    }
  }
}
