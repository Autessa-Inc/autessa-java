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

package com.autessa.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.testing.MockAutessaServer;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MojoTest {

  @TempDir Path dir;
  private MockAutessaServer server;

  @BeforeEach
  void setUp() throws Exception {
    server = MockAutessaServer.start();
    Files.createDirectories(dir.resolve("tools"));
    Files.writeString(dir.resolve("tools/hello.as"), "function main(i) { return { hi: i.name }; }\n");
    Files.writeString(
        dir.resolve("autessa.yaml"),
        "metadata: { name: demo }\nvariables:\n  - { name: model, default: small }\nresources:\n"
            + "  tools:\n    - { logicalId: hello, name: hello, source: tools/hello.as }\n"
            + "  agents:\n    - logicalId: bot\n      agent: { model: '${var.model}' }\n      toolRefs: [hello]\n");
    Files.writeString(
        dir.resolve("autessa.stages.yaml"),
        "stages:\n  - name: dev\n    tenant: t1\n    deployKeyEnv: DK_DEV\n    variables: { model: tiny }\n");
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  private <T extends AbstractAutessaMojo> T configure(T mojo) {
    mojo.projectDir = dir.toFile();
    mojo.stage = "dev";
    mojo.classpathElements = List.of();
    mojo.environment = Map.of("DK_DEV", "dk:secret")::get;
    mojo.clientFactory = t -> server.clientBuilder().apiKey(t.deployKey()).build();
    return mojo;
  }

  @Test
  void buildGoal() throws Exception {
    configure(new BuildMojo()).execute();
    assertTrue(Files.isRegularFile(dir.resolve(".autessa/manifest.json")));
  }

  /** A project with a firewall setting that isn't one. */
  public static final class Mistake implements com.autessa.cdk.AutessaProject {
    @Override
    public com.autessa.cdk.Project define() {
      var p = com.autessa.cdk.Project.create("demo");
      p.agent("A").firewall(Map.of("status", "MAYBE"));
      return p;
    }
  }

  @Test
  void aMistakeInTheProjectClassFailsTheBuildWithItsMessageOnly() {
    BuildMojo build = configure(new BuildMojo());
    build.projectClass = Mistake.class.getName();
    MojoFailureException e = assertThrows(MojoFailureException.class, build::execute);
    assertEquals("Agent A, firewall: status must be ON or OFF, not \"MAYBE\".", e.getMessage());
  }

  @Test
  void diffGoalFailsOnWidensWhenAsked() throws Exception {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson(
        "POST",
        "/clients/deploy/preview",
        "{\"changes\":[{\"logicalId\":\"g\",\"kind\":\"grant\",\"action\":\"CREATE\",\"permission\":{\"after\":{\"level\":\"ADMIN\"},\"widens\":true}}]}");
    DiffMojo diff = configure(new DiffMojo());
    diff.execute();
    JsonNode body = server.last().json();
    assertEquals("{{model}}", body.at("/manifest/resources/agents/0/agent/model").asText(), "the server fills in placeholders");
    assertEquals("tiny", body.at("/variables/model").asText());
    assertEquals("dk:secret", server.last().header("Authorization"));
    diff.failOnWiden = true;
    MojoFailureException e = assertThrows(MojoFailureException.class, diff::execute);
    assertTrue(e.getMessage().contains("widen access"));
    assertTrue(e.getMessage().contains("rerun with -Dautessa.allowWiden=true"), e.getMessage());
  }

  @Test
  void deployRollbackDeploymentsPull() throws Exception {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", "{\"changes\":[{\"logicalId\":\"bot\",\"kind\":\"agent\",\"action\":\"UPDATE\"}]}");
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"d1\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/d1", "{\"deploymentId\":\"d1\",\"status\":\"SUCCEEDED\"}");
    server.onJson("POST", "/clients/deploy/rollback", "{\"deploymentId\":\"d2\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments", "{\"items\":[{\"deploymentId\":\"d1\",\"status\":\"SUCCEEDED\"}]}");
    server.onJson("GET", "/clients/deploy/export", "{\"manifest\":{\"schemaVersion\":2,\"resources\":{}},\"files\":[]}");

    configure(new DeployMojo()).execute();
    assertEquals(1, server.requests("POST", "/clients/deploy/apply").size());
    RollbackMojo rb = configure(new RollbackMojo());
    rb.to = "d0";
    rb.execute();
    assertEquals("d0", server.last().json().get("toDeploymentId").asText());
    configure(new DeploymentsMojo()).execute();
    assertEquals("dev", server.last().query().get("stage"));
    PullMojo pull = configure(new PullMojo());
    pull.resources = "bot, hello";
    pull.execute();
    assertEquals("bot,hello", server.last().query().get("resources"));
    assertTrue(Files.exists(dir.resolve("autessa.pulled.yaml")));
  }

  @Test
  void removeGoalAsksForTheProjectNameThenRemoves() throws Exception {
    server.onJson("POST", "/clients/deploy/remove/preview",
        "{\"project\":\"demo\",\"stage\":\"dev\",\"fingerprint\":\"" + "a".repeat(64) + "\",\"deletesData\":true,"
            + "\"steps\":[{\"kind\":\"tables\",\"logicalId\":\"notes\",\"action\":\"REMOVE\",\"rows\":12,\"destructive\":true}]}");
    server.onJson("POST", "/clients/deploy/remove", "{\"deploymentId\":\"r1\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/r1", "{\"deploymentId\":\"r1\",\"status\":\"SUCCEEDED\"}");

    RemoveMojo wrong = configure(new RemoveMojo());
    wrong.input = () -> new java.io.StringReader("other\n");
    MojoFailureException e = assertThrows(MojoFailureException.class, wrong::execute);
    assertTrue(e.getMessage().contains("doesn't match"), e.getMessage());
    assertTrue(server.requests("POST", "/clients/deploy/remove").isEmpty(), "nothing was removed");

    RemoveMojo typed = configure(new RemoveMojo());
    typed.input = () -> new java.io.StringReader("demo\n");
    typed.execute();
    JsonNode body = server.requests("POST", "/clients/deploy/remove").get(0).json();
    assertEquals("demo", body.get("confirm").asText());
    assertEquals("a".repeat(64), body.get("fingerprint").asText());

    RemoveMojo pipeline = configure(new RemoveMojo());
    pipeline.confirm = "demo";
    pipeline.input = () -> new java.io.StringReader("");
    pipeline.execute();
    assertEquals(2, server.requests("POST", "/clients/deploy/remove").size());
  }

  @Test
  void publishGoal() throws Exception {
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: demo-bot\nname: Demo bot\n");
    server.onJson("POST", "/clients/deploy/marketplace/publish", "{\"slug\":\"demo-bot\",\"version\":\"1.0.1\"}");
    PublishMojo publish = configure(new PublishMojo());
    publish.listingVersion = "1.0.1";
    publish.changelog = "Faster";
    publish.release = "company";
    publish.execute();
    JsonNode body = server.last().json();
    assertEquals("dk:secret", server.last().header("Authorization"));
    assertEquals("dev", body.get("stage").asText());
    assertEquals("demo", body.get("project").asText());
    assertEquals("demo-bot", body.get("slug").asText());
    assertEquals("Demo bot", body.get("name").asText());
    assertEquals("1.0.1", body.get("version").asText());
    assertEquals("Faster", body.get("changelog").asText());
    assertEquals("COMPANY", body.get("release").asText());
    publish.release = "public";
    MojoFailureException e = assertThrows(MojoFailureException.class, publish::execute);
    assertTrue(e.getMessage().contains("release must be draft, company or review"), e.getMessage());
    assertEquals(1, server.requests("POST", "/clients/deploy/marketplace/publish").size());
  }

  @Test
  void deployNeedsAllowPurchaseForCostBearingChanges() throws Exception {
    Files.writeString(
        dir.resolve("autessa.stages.yaml"),
        "stages:\n  - name: dev\n    tenant: t1\n    deployKeyEnv: DK_DEV\n    allowPhonePurchase: true\n");
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson(
        "POST",
        "/clients/deploy/preview",
        "{\"changes\":[{\"logicalId\":\"line\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\",\"costBearing\":true,"
            + "\"note\":\"WILL PURCHASE a number in area code 206\"}],\"costBearing\":true}");
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"d1\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/d1", "{\"deploymentId\":\"d1\",\"status\":\"SUCCEEDED\"}");
    DeployMojo refused = configure(new DeployMojo());
    MojoFailureException e = assertThrows(MojoFailureException.class, refused::execute);
    assertTrue(e.getMessage().startsWith("Refused: a change costs money"), e.getMessage());
    assertTrue(e.getMessage().contains("rerun with -Dautessa.allowPurchase=true"), e.getMessage());
    assertTrue(!e.getMessage().contains("allowWiden"), e.getMessage());
    assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty());
    assertTrue(server.last().json().get("allowPhonePurchase").asBoolean());
    DeployMojo allowed = configure(new DeployMojo());
    allowed.allowPurchase = true;
    allowed.execute();
    assertEquals(1, server.requests("POST", "/clients/deploy/apply").size());
  }

  @Test
  void widenIsReportedBeforePurchase() throws Exception {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson(
        "POST",
        "/clients/deploy/preview",
        "{\"changes\":[{\"logicalId\":\"g\",\"kind\":\"grant\",\"action\":\"CREATE\",\"permission\":{\"after\":\"ADMIN\",\"widens\":true}},"
            + "{\"logicalId\":\"line\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\",\"costBearing\":true}]}");
    DeployMojo deploy = configure(new DeployMojo());
    MojoFailureException e = assertThrows(MojoFailureException.class, deploy::execute);
    assertTrue(e.getMessage().startsWith("Refused: a change widens access"), e.getMessage());
    assertTrue(e.getMessage().contains("rerun with -Dautessa.allowWiden=true"), e.getMessage());
    deploy.allowWiden = true;
    e = assertThrows(MojoFailureException.class, deploy::execute);
    assertTrue(e.getMessage().contains("rerun with -Dautessa.allowPurchase=true"), e.getMessage());
    assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty());
  }

  @Test
  void clearFailuresAndSkip() throws Exception {
    DeployMojo noStage = configure(new DeployMojo());
    noStage.stage = null;
    MojoFailureException e = assertThrows(MojoFailureException.class, noStage::execute);
    assertTrue(e.getMessage().contains("-Dautessa.stage=dev"));
    DeployMojo noKey = configure(new DeployMojo());
    noKey.environment = n -> null;
    assertTrue(assertThrows(MojoFailureException.class, noKey::execute).getMessage().contains("DK_DEV"));
    DeployMojo skipped = configure(new DeployMojo());
    skipped.skip = true;
    skipped.execute();
    assertTrue(server.requests().isEmpty());
  }

  @Test
  void initGoalWritesANewProjectAndRefusesToOverwrite() throws Exception {
    InitMojo init = new InitMojo();
    init.template = "agent";
    init.name = "order-helper";
    init.baseDir = dir;
    init.execute();
    Path project = dir.resolve("order-helper");
    assertTrue(Files.isRegularFile(project.resolve("pom.xml")));
    assertTrue(Files.isRegularFile(project.resolve("tests/agent.test.yaml")));
    MojoFailureException e = assertThrows(MojoFailureException.class, init::execute);
    assertTrue(e.getMessage().contains("Not overwriting"), e.getMessage());
  }

  @Test
  void chatGoal() throws Exception {
    ChatMojo stubbed = configure(new ChatMojo());
    stubbed.stage = null;
    stubbed.agent = "bot";
    stubbed.models = "stub";
    stubbed.input = () -> new java.io.StringReader("hello\n");
    stubbed.execute();

    ChatMojo real = configure(new ChatMojo());
    real.stage = null;
    real.agent = "bot";
    real.environment = Map.of("AUTESSA_API_KEY", "k:s", "AUTESSA_BASE_URL", server.baseUrl())::get;
    real.input = () -> new java.io.StringReader("hello\n");
    MojoFailureException e = assertThrows(MojoFailureException.class, real::execute);
    assertEquals("The model turn failed (404): No mock for POST /clients/agents/model-turn", e.getMessage());

    // With a stage: the tenant's local-harness-agent answers, set up with the stage's deploy key.
    server.onJson("PUT", "/clients/deploy/harness-agent", "{\"agentId\":\"ag_h\",\"created\":true}");
    server.onJson("POST", "/clients/deploy/harness-agent/messages",
        "{\"conversationId\":\"conv_1\",\"output\":[{\"outputType\":\"TEXT\",\"content\":\"Hello from dev.\"}]}");
    server.onJson("POST", "/clients/deploy/harness-agent/close", "{\"closed\":true}");
    ChatMojo deployed = configure(new ChatMojo());
    deployed.agent = "bot";
    deployed.input = () -> new java.io.StringReader("hello\n");
    deployed.execute();
    assertEquals("dev", server.requests("PUT", "/clients/deploy/harness-agent").get(0).json().path("stage").asText());
    assertEquals("bot", server.requests("PUT", "/clients/deploy/harness-agent").get(0).json().at("/agent/logicalId").asText());
    assertEquals("tiny", server.requests("PUT", "/clients/deploy/harness-agent").get(0).json().at("/variables/model").asText());
    assertEquals("dk:secret", server.requests("PUT", "/clients/deploy/harness-agent").get(0).header("Authorization"));
    assertEquals(1, server.requests("POST", "/clients/deploy/harness-agent/messages").size());
    assertEquals(1, server.requests("POST", "/clients/deploy/harness-agent/close").size());
  }
}
