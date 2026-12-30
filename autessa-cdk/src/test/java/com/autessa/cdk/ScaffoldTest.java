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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.harness.ChatSession;
import com.autessa.cdk.harness.Harness;
import com.autessa.cdk.harness.ModelTurnClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.StringReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ScaffoldTest {

  @TempDir Path dir;

  /** Compiles the new project's Java the way its build would, and loads it. */
  private URLClassLoader compile(Path project) throws Exception {
    Path classes = project.resolve("target/classes");
    Files.createDirectories(classes);
    List<String> args = new ArrayList<>(List.of("-d", classes.toString(), "-cp", System.getProperty("java.class.path"), "--release", "17"));
    try (Stream<Path> walk = Files.walk(project.resolve("src/main/java"))) {
      walk.filter(p -> p.toString().endsWith(".java")).forEach(p -> args.add(p.toString()));
    }
    JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
    assertEquals(0, javac.run(null, null, null, args.toArray(new String[0])), "the new project compiles");
    Path services = project.resolve("src/main/resources/META-INF/services");
    Files.createDirectories(classes.resolve("META-INF/services"));
    try (Stream<Path> list = Files.list(services)) {
      for (Path f : list.toList()) {
        Files.copy(f, classes.resolve("META-INF/services").resolve(f.getFileName()));
      }
    }
    return new URLClassLoader(new URL[] {classes.toUri().toURL()}, getClass().getClassLoader());
  }

  private AutessaCommands commands(Path project, ClassLoader cl, List<String> out, Map<String, String> env, String baseUrl) {
    return AutessaCommands.builder()
        .projectDir(project)
        .classLoader(cl)
        .environment(env::get)
        .baseUrl(baseUrl)
        .output(out::add)
        .build();
  }

  @Test
  void initWritesAWorkingAgentProjectThatPassesTestAndTheChecks() throws Exception {
    Path project = dir.resolve("order-helper");
    List<Path> written = com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    for (String f : new String[] {
      "pom.xml", "autessa.stages.yaml", "tools/lookup.as", "tests/agent.test.yaml", "README.md", ".gitignore",
      "src/main/java/com/example/orderhelper/OrderHelperProject.java",
      "src/main/resources/META-INF/services/com.autessa.cdk.AutessaProject"
    }) {
      assertTrue(Files.isRegularFile(project.resolve(f)), f);
      assertTrue(written.contains(Path.of(f)), f);
    }
    String readme = Files.readString(project.resolve("README.md"));
    int test = readme.indexOf("mvn autessa-cdk:test");
    int chat = readme.indexOf("mvn autessa-cdk:chat -Dautessa.agent=OrderHelper");
    int diff = readme.indexOf("mvn autessa-cdk:diff");
    int deploy = readme.indexOf("mvn autessa-cdk:deploy");
    assertTrue(test >= 0 && test < chat && chat < diff && diff < deploy, readme);
    assertFalse(readme.contains("__"), "every placeholder is filled");
    assertTrue(Files.readString(project.resolve("pom.xml")).contains("<artifactId>autessa-cdk-maven-plugin</artifactId>"));
    assertTrue(Files.readString(project.resolve("autessa.stages.yaml")).contains("name: dev"));

    List<String> out = new ArrayList<>();
    try (URLClassLoader cl = compile(project)) {
      AutessaCommands cmd = commands(project, cl, out, Map.of(), null);
      Harness.TestRun run = cmd.test(null, null);
      assertTrue(run.passed(), run.report());
      assertTrue(run.report().contains("lookup finds a known order"), run.report());
      Harness.CheckRun checks = cmd.beforeDeploy(null, null);
      assertTrue(checks.ok(), checks.report());
      // Also with the dev stage's variables.
      assertTrue(cmd.beforeDeploy("dev", null).ok());

      JsonNode agent = new ObjectMapper().readTree(Files.readString(project.resolve(".autessa/manifest.json"))).at("/resources/agents/0");
      assertEquals("OrderHelper", agent.get("logicalId").asText());
      assertEquals("SMALL_INSTRUCTION_FOLLOWING", agent.at("/agent/model").asText());
      assertEquals("lookup", agent.at("/toolRefs/0").asText());
      assertEquals("{\"userInputs\":{\"promptInjection\":\"BLOCK\"}}", agent.get("firewall").toString());
    }
  }

  @Test
  void initRefusesToOverwriteAndBadNames() throws Exception {
    Path project = dir.resolve("helper");
    Files.createDirectories(project.resolve("tools"));
    Files.writeString(project.resolve("tools/lookup.as"), "// mine");
    IllegalStateException e = assertThrows(IllegalStateException.class,
        () -> com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN));
    assertTrue(e.getMessage().contains("tools/lookup.as"), e.getMessage());
    assertEquals("// mine", Files.readString(project.resolve("tools/lookup.as")));
    assertFalse(Files.exists(project.resolve("pom.xml")), "nothing is written when anything is in the way");
    assertThrows(IllegalArgumentException.class,
        () -> com.autessa.cdk.scaffold.Scaffold.init(dir.resolve("x"), "agent", "Bad Name", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN));
    assertThrows(IllegalArgumentException.class,
        () -> com.autessa.cdk.scaffold.Scaffold.init(dir.resolve("y"), "website", "ok", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN));
  }

  @Test
  void gradleProjectsGetGradleFilesAndTaskNames() throws Exception {
    Path project = dir.resolve("g");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.GRADLE);
    assertTrue(Files.isRegularFile(project.resolve("build.gradle.kts")));
    assertTrue(Files.isRegularFile(project.resolve("settings.gradle.kts")));
    assertFalse(Files.exists(project.resolve("pom.xml")));
    String readme = Files.readString(project.resolve("README.md"));
    assertTrue(readme.contains("gradle autessaTest"), readme);
    assertTrue(readme.contains("gradle autessaChat -Pautessa.agent=OrderHelper"), readme);
  }

  @Test
  void chatWithStubbedRepliesRunsOffline() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    List<String> out = new ArrayList<>();
    try (URLClassLoader cl = compile(project)) {
      AutessaCommands cmd = commands(project, cl, out, Map.of(), null);
      int sent = cmd.chat(null, "OrderHelper", ChatSession.Models.STUB, new BufferedReader(new StringReader("Where is A1?\nexit\n")));
      assertEquals(1, sent);
      String all = String.join("\n", out);
      assertTrue(all.contains("Chatting with OrderHelper (stubbed replies)"), all);
      assertTrue(all.contains("OrderHelper: "), all);

      IllegalStateException unknown = assertThrows(IllegalStateException.class,
          () -> cmd.chat(null, "Nobody", ChatSession.Models.STUB, new BufferedReader(new StringReader(""))));
      assertTrue(unknown.getMessage().contains("OrderHelper"), unknown.getMessage());
    }
  }

  @Test
  void chatWithAutessaModelsNeverFallsBackToStubs() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", ModelTurnClient.PATH, Response.json(404, "{\"errors\":[\"Not found\"]}"));
      List<String> out = new ArrayList<>();
      AutessaCommands cmd = commands(project, cl, out, Map.of("AUTESSA_API_KEY", "k:s"), server.baseUrl());
      var e = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> cmd.chat(null, "OrderHelper", ChatSession.Models.AUTESSA, new BufferedReader(new StringReader("hi\n"))));
      assertEquals("The model turn failed (404): Not found", e.getMessage());
      assertFalse(String.join("\n", out).contains("OrderHelper: "), "no reply was made up");
    }
  }

  /** A fake POST /clients/agents/model-turn: asks for the lookup tool first, then answers with its result. */
  private static Response modelTurn(com.autessa.core.testing.RecordedRequest req) {
    JsonNode tool = null;
    for (JsonNode m : req.json().path("messages")) {
      if ("tool".equals(m.path("role").asText())) {
        tool = m;
      }
    }
    if (tool == null) {
      return Response.ok("{\"message\":{\"content\":null,\"toolCalls\":[{\"id\":\"t1\",\"name\":\"lookup\",\"arguments\":{\"orderId\":\"a1\"}}]},"
          + "\"stopReason\":\"tool_use\",\"usage\":{\"inputTokens\":1,\"outputTokens\":1}}");
    }
    try {
      String status = new ObjectMapper().readTree(tool.path("content").asText()).path("status").asText();
      return Response.ok("{\"message\":{\"content\":\"Order A1: " + status + ".\",\"toolCalls\":[]},\"stopReason\":\"end_turn\","
          + "\"usage\":{\"inputTokens\":1,\"outputTokens\":1}}");
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @Test
  void chatRunsToolCallsLocallyAgainstAutessaModels() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", ModelTurnClient.PATH, ScaffoldTest::modelTurn);
      List<String> out = new ArrayList<>();
      AutessaCommands cmd = commands(project, cl, out, Map.of("AUTESSA_API_KEY", "k:s"), server.baseUrl());
      int sent = cmd.chat(null, "OrderHelper", ChatSession.Models.AUTESSA, new BufferedReader(new StringReader("Where is A1?\nThanks\n")));
      assertEquals(2, sent);
      String all = String.join("\n", out);
      assertTrue(all.contains("  [tool] lookup {\"orderId\":\"a1\"} -> {\"orderId\":\"A1\",\"status\":\"shipped\"}"), all);
      assertTrue(all.contains("OrderHelper: Order A1: shipped."), all);

      var turns = server.requests("POST", ModelTurnClient.PATH);
      assertEquals(3, turns.size()); // two for the lookup, one for "Thanks"
      assertEquals("k:s", turns.get(0).header("Authorization"));
      JsonNode first = turns.get(0).json();
      // The agent's settings go as the manifest has them; Autessa builds the turn as it would for the deployed agent.
      assertEquals(cmd.build().manifest().at("/resources/agents/0/agent"), first.path("agent"));
      assertEquals("SMALL_INSTRUCTION_FOLLOWING", first.at("/agent/model").asText());
      assertTrue(first.at("/agent/agentInstructions").asText().contains("Look the order up"), first.toString());
      assertTrue(first.path("variables").isObject() && first.path("variables").isEmpty(), first.toString());
      assertFalse(first.has("appUser") || first.has("model") || first.has("instructions"), first.toString());
      assertEquals("lookup", first.at("/tools/0/name").asText());
      assertEquals("orderId", first.at("/tools/0/inputSchema/required/0").asText());
      List<String> roles = new ArrayList<>();
      turns.get(2).json().path("messages").forEach(m -> roles.add(m.path("role").asText()));
      // The second message continues the same conversation.
      assertEquals(List.of("user", "assistant", "tool", "assistant", "user"), roles);
    }
  }

  @Test
  void anAgentThatNeedsTheTenantStopsWithTheStageMessage() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", ModelTurnClient.PATH, Response.json(422, "{\"error\":{\"code\":\"NEEDS_DEPLOYED_AGENT\",\"message\":\"Needs the tenant.\"}}"));
      AutessaCommands cmd = commands(project, cl, new ArrayList<>(), Map.of("AUTESSA_API_KEY", "k:s"), server.baseUrl());
      var e = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> cmd.chat(null, "OrderHelper", ChatSession.Models.AUTESSA, "ana@example.test", new BufferedReader(new StringReader("hi\n"))));
      assertEquals("This agent uses features that run only in Autessa. Run it with --stage dev to chat with it in that stage's tenant.", e.getMessage());
      assertEquals("ana@example.test", server.last().json().at("/appUser/email").asText());
    }
  }

  @Test
  void chatWithAStageSetsUpTheTenantsLocalHarnessAgentWithTheDeployKeyThenTalksToIt() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    fillTenant(project);
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("PUT", "/clients/deploy/harness-agent",
          "{\"agentId\":\"ag_h\",\"name\":\"local-harness-agent\",\"created\":true,\"from\":\"OrderHelper\"}");
      server.on("POST", "/clients/deploy/harness-agent/messages",
          Response.ok("{\"conversationId\":\"conv_1\",\"output\":[{\"outputType\":\"TEXT\",\"content\":\"Order A1: shipped.\"}],"
              + "\"toolCalls\":[{\"id\":\"t1\",\"name\":\"lookup\",\"arguments\":{\"orderId\":\"A1\"},\"result\":{\"status\":\"shipped\"}}]}"),
          Response.ok("{\"conversationId\":\"conv_1\",\"output\":[{\"outputType\":\"TEXT\",\"content\":\"You said: \"},"
              + "{\"outputType\":\"IMAGE\",\"content\":\"img\"},{\"content\":\"Thanks\"}]}"));
      server.onJson("POST", "/clients/deploy/harness-agent/close", "{\"closed\":true}");
      List<String> out = new ArrayList<>();
      AutessaCommands cmd = commands(project, cl, out, Map.of("AUTESSA_DEPLOY_KEY_DEV", "autessa_deploy:k1:secret"), server.baseUrl());
      int sent = cmd.chatDeployed("dev", "OrderHelper", new BufferedReader(new StringReader("Where is A1?\nThanks\n")));
      assertEquals(2, sent);
      String all = String.join("\n", out);
      assertTrue(out.contains("Chatting with OrderHelper in dev (key from AUTESSA_DEPLOY_KEY_DEV). Its tools run in Autessa."), all);
      assertFalse(all.contains("autessa_deploy:k1:secret"), "the key is never printed");
      assertTrue(all.contains("  [tool] lookup {\"orderId\":\"A1\"} -> {\"status\":\"shipped\"}"), all);
      assertTrue(all.contains("OrderHelper: Order A1: shipped.") && all.contains("OrderHelper: You said: Thanks"), all);

      List<String> calls = new ArrayList<>();
      server.requests().forEach(r -> calls.add(r.method() + " " + r.path()));
      assertEquals(List.of("PUT /clients/deploy/harness-agent", "POST /clients/deploy/harness-agent/messages",
          "POST /clients/deploy/harness-agent/messages", "POST /clients/deploy/harness-agent/close"), calls);
      var reqs = server.requests();
      // The agent's entry exactly as the deploy sends it, for the stage, with the stage's variable values.
      JsonNode setup = reqs.get(0).json();
      assertEquals("dev", setup.path("stage").asText());
      assertEquals(cmd.build().manifest().at("/resources/agents/0"), setup.path("agent"));
      assertEquals("OrderHelper", setup.at("/agent/logicalId").asText());
      assertEquals("lookup", setup.at("/agent/toolRefs/0").asText());
      assertTrue(setup.path("variables").isObject() && setup.path("variables").isEmpty(), setup.toString());
      // The agent's firewall config goes with it, as the project gives it.
      assertEquals("BLOCK", setup.at("/agent/firewall/userInputs/promptInjection").asText(), setup.toString());
      assertFalse(setup.has("firewall"), setup.toString());
      ObjectMapper m = new ObjectMapper();
      assertEquals(m.readTree("{\"message\":\"Where is A1?\"}"), reqs.get(1).json());
      assertEquals(m.readTree("{\"message\":\"Thanks\",\"conversationId\":\"conv_1\"}"), reqs.get(2).json());
      assertEquals(m.readTree("{\"conversationId\":\"conv_1\"}"), reqs.get(3).json());
      reqs.forEach(r -> assertEquals("autessa_deploy:k1:secret", r.header("Authorization")));
      // Nothing local: no model turns, no client agent API.
      assertTrue(reqs.stream().noneMatch(r -> r.path().startsWith("/clients/agents/")), calls.toString());
    }
  }

  @Test
  void chatWithAStageSaysPlainlyWhatIsMissingAKeyThePermissionOrADeployOfItsTools() throws Exception {
    String notDeployedText = "OrderHelper uses lookup, which isn't deployed to the dev stage yet. Deploy the project to dev, then try again.";
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      // The template's tenant is a placeholder: the deploy key may be any tenant's, so nothing is sent.
      AutessaCommands placeholder = commands(project, cl, new ArrayList<>(), Map.of("AUTESSA_DEPLOY_KEY_DEV", "autessa_deploy:k1:s"), server.baseUrl());
      var p = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> placeholder.chatDeployed("dev", "OrderHelper", new BufferedReader(new StringReader("hi\n"))));
      assertTrue(p.getMessage().startsWith("Stage dev: tenant \"YOUR_COMPANY_ID\" in autessa.stages.yaml is a placeholder."), p.getMessage());
      assertTrue(server.requests().isEmpty());
      fillTenant(project);
      AutessaCommands noKey = commands(project, cl, new ArrayList<>(), Map.of(), null);
      var e = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> noKey.chatDeployed("dev", "OrderHelper", new BufferedReader(new StringReader("hi\n"))));
      assertTrue(e.getMessage().contains("AUTESSA_DEPLOY_KEY_DEV"), e.getMessage());
      AutessaCommands withKey = commands(project, cl, new ArrayList<>(), Map.of("AUTESSA_DEPLOY_KEY_DEV", "autessa_deploy:k1:s"), null);
      assertThrows(IllegalStateException.class,
          () -> withKey.chatDeployed("nope", "OrderHelper", new BufferedReader(new StringReader("hi\n"))));

      server.on("PUT", "/clients/deploy/harness-agent", r -> "autessa_deploy:noscope:s".equals(r.header("Authorization"))
          ? Response.json(403, "{\"errors\":[\"This deploy key doesn't have the scope this call needs ([HARNESS_CHAT]).\"]}")
          : Response.json(422, "{\"code\":\"NOT_DEPLOYED\",\"message\":\"" + notDeployedText + "\",\"errors\":[\"" + notDeployedText + "\"]}"));
      AutessaCommands noScope = commands(project, cl, new ArrayList<>(), Map.of("AUTESSA_DEPLOY_KEY_DEV", "autessa_deploy:noscope:s"), server.baseUrl());
      var scope = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> noScope.chatDeployed("dev", "OrderHelper", new BufferedReader(new StringReader("hi\n"))));
      assertEquals(AutessaCommands.noHarnessScope("dev"), scope.getMessage());
      assertEquals("The dev deploy key can't chat with agents. A company admin can give it the \"Chat with agents from your machine\""
          + " permission in Settings > Deploy keys, then try again.", scope.getMessage());
      AutessaCommands notDeployed = commands(project, cl, new ArrayList<>(), Map.of("AUTESSA_DEPLOY_KEY_DEV", "autessa_deploy:k1:s"), server.baseUrl());
      var nd = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> notDeployed.chatDeployed("dev", "OrderHelper", new BufferedReader(new StringReader("hi\n"))));
      assertTrue(nd.getMessage().contains("Deploy the project to dev"), nd.getMessage());
      // Setup failed, so no message was sent and there is nothing to close.
      assertTrue(server.requests().stream().allMatch(r -> r.path().equals("/clients/deploy/harness-agent")));
    }
  }

  @Test
  void aTestCaseCanRunTheAgentOnAutessaModels() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    Files.writeString(project.resolve("tests/live.test.yaml"), String.join("\n",
        "models: autessa", "cases:", "  - name: live", "    run: OrderHelper", "    inputs: { message: 'Where is A1?' }",
        "    expect: { responseText: 'Order A1: shipped.' }", ""));
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", ModelTurnClient.PATH, ScaffoldTest::modelTurn);
      List<String> out = new ArrayList<>();
      var run = commands(project, cl, out, Map.of("AUTESSA_API_KEY", "k:s"), server.baseUrl()).test(null, null);
      assertTrue(run.passed(), run.report());
      assertEquals(2, server.requests("POST", ModelTurnClient.PATH).size());
    }
  }

  @Test
  void chatWithoutAnApiKeyUsesAutessaDeployKey() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    try (URLClassLoader cl = compile(project);
        MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", ModelTurnClient.PATH, ScaffoldTest::modelTurn);
      List<String> out = new ArrayList<>();
      AutessaCommands cmd = commands(project, cl, out, Map.of("AUTESSA_DEPLOY_KEY", "dk:s"), server.baseUrl());
      assertEquals(1, cmd.chat(null, "OrderHelper", ChatSession.Models.AUTESSA, new BufferedReader(new StringReader("Where is A1?\n"))));
      assertTrue(String.join("\n", out).contains("OrderHelper: Order A1: shipped."), String.join("\n", out));
      assertEquals("dk:s", server.requests("POST", ModelTurnClient.PATH).get(0).header("Authorization"));
    }
  }

  @Test
  void chatWithoutAKeySaysHowToGetOne() throws Exception {
    Path project = dir.resolve("order-helper");
    com.autessa.cdk.scaffold.Scaffold.init(project, "agent", "order-helper", com.autessa.cdk.scaffold.Scaffold.BuildTool.MAVEN);
    try (URLClassLoader cl = compile(project)) {
      AutessaCommands cmd = commands(project, cl, new ArrayList<>(), Map.of(), null);
      var e = assertThrows(com.autessa.cdk.harness.HarnessException.class,
          () -> cmd.chat(null, "OrderHelper", ChatSession.Models.AUTESSA, new BufferedReader(new StringReader("hi\n"))));
      assertTrue(e.getMessage().contains("AUTESSA_API_KEY") && e.getMessage().contains("--stub"), e.getMessage());
    }
  }

  @Test
  void modelTurnClientAnswersStatusAndBody() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", ModelTurnClient.PATH,
          Response.ok("{\"message\":{\"content\":\"Hi\",\"toolCalls\":[]},\"stopReason\":\"end_turn\",\"usage\":{\"inputTokens\":3,\"outputTokens\":1}}"),
          Response.json(404, "{\"errors\":[\"No route\"]}"));
      ModelTurnClient turns = new ModelTurnClient(server.client());
      JsonNode req = new ObjectMapper().valueToTree(Map.of(
          "model", "small", "instructions", "Be brief.", "messages", List.of(Map.of("role", "user", "content", "hi")), "tools", List.of()));
      JsonNode ok = turns.apply(req);
      assertEquals(200, ok.path("status").asInt());
      assertEquals("Hi", ok.at("/body/message/content").asText());
      assertEquals("small", server.last().json().get("model").asText());
      assertEquals(MockAutessaServer.TEST_KEY, server.last().header("Authorization"));
      JsonNode missing = turns.apply(req);
      assertEquals(404, missing.path("status").asInt());
      assertTrue(missing.at("/body/error/message").isTextual(), missing.toString());
    }
  }

  @Test
  void modelsOptionParses() {
    assertEquals(ChatSession.Models.AUTESSA, ChatSession.Models.parse(null));
    assertEquals(ChatSession.Models.STUB, ChatSession.Models.parse("Stub"));
    assertThrows(IllegalArgumentException.class, () -> ChatSession.Models.parse("remote"));
  }

  /** Puts a tenant id in place of the template's placeholder, as a developer does before using a stage. */
  private static void fillTenant(Path project) throws java.io.IOException {
    Path stages = project.resolve("autessa.stages.yaml");
    Files.writeString(stages, Files.readString(stages).replace("YOUR_COMPANY_ID", "tenantDev1"));
  }
}
