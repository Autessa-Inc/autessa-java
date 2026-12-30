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
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.DeploymentResponse;
import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.DeployRefusedException;
import com.autessa.cdk.deploy.DeployTarget;
import com.autessa.cdk.deploy.DiffPrinter;
import com.autessa.cdk.deploy.Listing;
import com.autessa.cdk.deploy.PublishResult;
import com.autessa.cdk.deploy.StagesConfig;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CommandsTest {

  private static final Map<String, String> ENV =
      Map.of(
          "AUTESSA_DEPLOY_KEY_DEV", "dk_dev:secret",
          "AUTESSA_DEPLOY_KEY_PROD", "dk_prod:secret",
          "AUTESSA_DEPLOY_KEY_FANOUT_CUST_A", "dk_a:secret",
          "AUTESSA_DEPLOY_KEY_FANOUT_CUST_B", "dk_b:secret");

  private static final String PREVIEW_WITH_CHANGES =
      "{\"changes\":[{\"logicalId\":\"tickets\",\"kind\":\"table\",\"action\":\"CREATE\"},"
          + "{\"logicalId\":\"agents-use-support\",\"kind\":\"grant\",\"action\":\"UPDATE\","
          + "\"permission\":{\"before\":{\"level\":\"VIEW\"},\"after\":{\"level\":\"USE\"},\"widens\":true}}]}";

  @TempDir Path dir;
  private MockAutessaServer server;
  private final List<String> out = new ArrayList<>();

  @BeforeEach
  void setUp() {
    TestProjects.copySample(dir);
    server = MockAutessaServer.start();
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  private AutessaCommands commands() {
    return commands(ENV::get);
  }

  private AutessaCommands commands(java.util.function.Function<String, String> env) {
    return AutessaCommands.builder()
        .projectDir(dir)
        .projectClass(SampleProject.class.getName())
        .classLoader(getClass().getClassLoader())
        .environment(env)
        .output(out::add)
        .pollInterval(Duration.ofSeconds(1))
        .clientFactory((DeployTarget t) -> server.clientBuilder().apiKey(t.deployKey()).build())
        .build();
  }

  /** A project with one app, defined in code. */
  public static final class OneApp implements AutessaProject {
    @Override
    public Project define() {
      Project p = Project.create("desk");
      p.app("web").dir("web");
      return p;
    }
  }

  @Test
  void devServesAnAppDefinedInCode() throws Exception {
    Files.createDirectories(dir.resolve("web"));
    Files.writeString(dir.resolve("web/index.html"), "<html><head></head><body>from code</body></html>");
    var lines = new java.util.concurrent.LinkedBlockingQueue<String>();
    var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
    AutessaCommands cmd = AutessaCommands.builder().projectDir(dir).projectClass(OneApp.class.getName())
        .classLoader(getClass().getClassLoader()).environment(k -> null).output(lines::add).build();
    Thread dev = new Thread(() -> {
      try {
        cmd.dev(null, 5496, null, true);
      } catch (Throwable e) {
        failure.set(e);
        lines.add("stopped: " + e.getMessage());
      }
    });
    dev.start();
    try {
      String line;
      do {
        line = lines.poll(60, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(line != null && !line.startsWith("stopped:"), String.valueOf(line));
      } while (!line.startsWith("Serving 1 app(s)"));
      var page = java.net.http.HttpClient.newHttpClient().send(
          java.net.http.HttpRequest.newBuilder(java.net.URI.create("http://localhost:5496/")).build(),
          java.net.http.HttpResponse.BodyHandlers.ofString());
      assertTrue(page.body().contains("from code"));
    } finally {
      dev.interrupt();
      dev.join(10_000);
    }
    assertEquals(null, failure.get());
  }

  @Test
  void diffSendsResolvedManifestWithTheStageKey() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_CHANGES);
    List<DiffPrinter.Summary> s = commands().diff("dev", false, false);
    assertEquals(1, s.get(0).widens());
    RecordedRequest r = server.last();
    assertEquals("dk_dev:secret", r.header("Authorization"));
    JsonNode body = r.json();
    assertEquals("dev", body.get("stage").asText());
    assertFalse(body.get("prune").asBoolean());
    assertEquals("{{model}}", body.at("/manifest/resources/agents/0/agent/model").asText());
    assertEquals("{{greeting}}", body.at("/manifest/resources/agents/0/agent/greeting").asText());
    assertEquals("Hi from dev", body.at("/variables/greeting").asText());
    assertEquals("small", body.at("/variables/model").asText());
    assertEquals("REPORT", body.get("permissionDrift").asText());
    assertTrue(body.get("allowPhonePurchase").asBoolean(), "the dev stage allows buying a number");
    String printed = String.join("\n", out);
    assertTrue(printed.contains("Stage dev (tenantDev1): 1 to create, 1 to update"), printed);
    assertTrue(printed.contains("WIDENS"), printed);
    assertFalse(printed.contains("dk_dev"), "the deploy key is never printed");
  }

  @Test
  void diffCanFailOnWidens() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_CHANGES);
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> commands().diff("prod", true, true));
    assertTrue(e.getMessage().contains("widen access"));
    assertTrue(server.last().json().get("prune").asBoolean());
    assertEquals("large", server.last().json().at("/variables/model").asText());
    assertFalse(server.last().json().get("allowPhonePurchase").asBoolean(), "prod does not set allowPhonePurchase");
  }

  private static final String PREVIEW_ADOPT_AND_DROP =
      "{\"changes\":["
          + "{\"logicalId\":\"orders\",\"kind\":\"tables\",\"action\":\"CREATE\",\"adopted\":true,\"fields\":[\"ADOPT existing resource\"]},"
          + "{\"logicalId\":\"notes\",\"kind\":\"tables\",\"action\":\"UPDATE\",\"destructive\":true,\"fields\":[\"-column old (deletes its data)\"]}],"
          + "\"adopts\":true,\"destructive\":true}";

  @Test
  void deployRefusesAdoptAndDestructiveUnlessAllowed() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_ADOPT_AND_DROP);
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_9\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/dep_9", "{\"deploymentId\":\"dep_9\",\"status\":\"SUCCEEDED\"}");
    AutessaCommands cmd = commands();
    DeployRefusedException adopt =
        assertThrows(DeployRefusedException.class, () -> cmd.deploy("dev", false, true, false, false, false, false));
    assertEquals(DeployRefusedException.Reason.ADOPT, adopt.reason());
    assertEquals(5, adopt.exitCode());
    assertTrue(adopt.getMessage().contains("deploy with adopt"), adopt.getMessage());
    DeployRefusedException drop =
        assertThrows(DeployRefusedException.class, () -> cmd.deploy("dev", false, true, false, false, true, false));
    assertEquals(DeployRefusedException.Reason.DESTRUCTIVE, drop.reason());
    assertEquals(6, drop.exitCode());
    assertTrue(drop.getMessage().contains("deploy with allowDestructive"), drop.getMessage());
    assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty());
    cmd.deploy("dev", false, true, false, false, true, true);
    var apply = server.requests("POST", "/clients/deploy/apply").get(0).json();
    assertTrue(apply.get("adopt").asBoolean());
    assertTrue(apply.get("allowDestructive").asBoolean());
  }

  private static final String PREVIEW_WITH_PURCHASE =
      "{\"changes\":[{\"logicalId\":\"main-line\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\","
          + "\"costBearing\":true,\"note\":\"WILL PURCHASE a number in area code 206\"}],\"costBearing\":true}";

  @Test
  void deployRefusesPurchasesUnlessAllowed() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_PURCHASE);
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_9\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/dep_9", "{\"deploymentId\":\"dep_9\",\"status\":\"SUCCEEDED\"}");
    DeployRefusedException e =
        assertThrows(DeployRefusedException.class, () -> commands().deploy("dev", false, true, true));
    assertTrue(e.getMessage().contains("allowPurchase"), e.getMessage());
    assertEquals(DeployRefusedException.Reason.PURCHASE, e.reason());
    assertEquals(4, e.exitCode());
    assertTrue(e.getMessage().contains("WILL PURCHASE"), e.getMessage());
    assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty(), "nothing was applied");
    String printed = String.join("\n", out);
    assertTrue(printed.contains("!! WILL PURCHASE"), printed);
    assertTrue(printed.contains("main-line              WILL PURCHASE a number in area code 206"), printed);

    commands().deploy("dev", false, true, false, true);
    RecordedRequest apply = server.requests("POST", "/clients/deploy/apply").get(0);
    assertTrue(apply.json().get("allowPhonePurchase").asBoolean());
  }

  @Test
  void topLevelCostBearingAloneAlsoNeedsAllowPurchase() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson(
        "POST",
        "/clients/deploy/preview",
        "{\"changes\":[{\"logicalId\":\"main-line\",\"kind\":\"phoneNumber\",\"action\":\"UPDATE\"}],\"costBearing\":true}");
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> commands().deploy("prod", false, true));
    assertTrue(e.getMessage().contains("allowPurchase"), e.getMessage());
  }

  @Test
  void deployUploadsOnlyMissingFilesThenAppliesAndWaits() {
    server.on(
        "GET",
        "/clients/deploy/files/missing",
        req -> Response.ok("{\"missing\":[\"" + req.query().get("hashes").split(",")[0] + "\"]}"));
    server.onJson("POST", "/clients/deploy/files", "{\"hashes\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_CHANGES);
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_1\",\"status\":\"RUNNING\"}");
    server.on(
        "GET",
        "/clients/deploy/deployments/dep_1",
        Response.ok("{\"deploymentId\":\"dep_1\",\"status\":\"RUNNING\"}"),
        Response.ok("{\"deploymentId\":\"dep_1\",\"status\":\"SUCCEEDED\"}"));

    List<DeploymentResponse> done = commands().deploy("dev", false, true, true);
    assertEquals(DeploymentResponse.StatusEnum.SUCCEEDED, done.get(0).getStatus());

    RecordedRequest missing = server.requests("GET", "/clients/deploy/files/missing").get(0);
    assertEquals(3, missing.query().get("hashes").split(",").length, "tool source, type source and app file");
    RecordedRequest upload = server.requests("POST", "/clients/deploy/files").get(0);
    String firstHash = missing.query().get("hashes").split(",")[0];
    assertTrue(upload.bodyText().contains("name=\"" + firstHash + "\""));
    assertFalse(upload.bodyText().contains(missing.query().get("hashes").split(",")[1]), "present files are skipped");

    RecordedRequest apply = server.requests("POST", "/clients/deploy/apply").get(0);
    String key = apply.json().get("idempotencyKey").asText();
    assertEquals(key, apply.header("Idempotency-Key"));
    assertEquals(36, key.length());
    assertTrue(String.join("\n", out).contains("Deployment dep_1 on dev (tenantDev1) SUCCEEDED"));

    // The same deploy again uses the same idempotency key.
    commands().deploy("dev", false, true, true);
    List<RecordedRequest> applies = server.requests("POST", "/clients/deploy/apply");
    assertEquals(key, applies.get(1).json().get("idempotencyKey").asText());
  }

  @Test
  void deploySaysWhatAutessaMadeAndWhatThePreviewDidNotWarnAbout() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", "{\"changes\":[{\"logicalId\":\"VoiceBot\",\"kind\":\"externalAgents\","
        + "\"action\":\"CREATE\"}],\"warnings\":[\"External agent \\\"VoiceBot\\\": Only recording.\"]}");
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_1\",\"status\":\"RUNNING\"}");
    String changes = "\"changes\":[{\"logicalId\":\"VoiceBot\",\"kind\":\"externalAgents\",\"action\":\"CREATE\","
        + "\"outputs\":{\"firewallId\":\"fw_1\"},\"warnings\":[\"Only recording.\",\"Nothing received yet.\"]},"
        + "{\"logicalId\":\"Pay\",\"kind\":\"tools\",\"action\":\"NOOP\"}]}";
    server.on("GET", "/clients/deploy/deployments/dep_1",
        Response.ok("{\"deploymentId\":\"dep_1\",\"status\":\"SUCCEEDED\"," + changes),
        Response.ok("{\"deploymentId\":\"dep_1\",\"status\":\"FAILED\",\"error\":\"No.\"," + changes));
    List<String> result = List.of("  VoiceBot: firewallId fw_1", "  warning: VoiceBot: Nothing received yet.");
    commands().deploy("dev", false, true);
    int line = out.indexOf("Deployment dep_1 on dev (tenantDev1) SUCCEEDED");
    assertEquals(result, out.subList(line + 1, out.size()));

    // Also when the deploy failed after it made something.
    out.clear();
    assertThrows(IllegalStateException.class, () -> commands().deploy("dev", false, true));
    assertEquals(result, out.subList(out.size() - 2, out.size()));
  }

  @Test
  void deployRefusesWideningUnlessAllowed() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"hashes\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_CHANGES);
    DeployRefusedException e = assertThrows(DeployRefusedException.class, () -> commands().deploy("dev", false, true));
    assertTrue(e.getMessage().contains("allowWiden"), e.getMessage());
    assertEquals(DeployRefusedException.Reason.WIDENS, e.reason());
    assertEquals(3, e.exitCode());
    assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty(), "nothing was applied");
  }

  @Test
  void deploySkipsApplyWhenNothingChanged() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", "{\"changes\":[{\"logicalId\":\"tickets\",\"kind\":\"table\",\"action\":\"NOOP\"}]}");
    assertTrue(commands().deploy("dev", false, true).isEmpty());
    assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty());
    assertTrue(server.requests("POST", "/clients/deploy/files").isEmpty());
  }

  @Test
  void failedDeploymentStopsWithTheError() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_CHANGES);
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_2\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/dep_2", "{\"deploymentId\":\"dep_2\",\"status\":\"FAILED\",\"error\":\"Secret CRM_API_TOKEN is missing\"}");
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> commands().deploy("dev", false, true, true));
    assertTrue(e.getMessage().contains("FAILED: Secret CRM_API_TOKEN is missing"), e.getMessage());
  }

  @Test
  void fanoutDeploysEachTenantWithItsOwnKey() {
    server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
    server.onJson("POST", "/clients/deploy/preview", PREVIEW_WITH_CHANGES);
    server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_f\",\"status\":\"RUNNING\"}");
    List<DeploymentResponse> started = commands().deploy("customers", false, false, true);
    assertEquals(2, started.size());
    List<RecordedRequest> applies = server.requests("POST", "/clients/deploy/apply");
    assertEquals("dk_a:secret", applies.get(0).header("Authorization"));
    assertEquals("dk_b:secret", applies.get(1).header("Authorization"));
    assertEquals("customers", applies.get(0).json().get("stage").asText());
  }

  @Test
  void rollbackAndDeployments() {
    server.onJson("POST", "/clients/deploy/rollback", "{\"deploymentId\":\"dep_r\",\"status\":\"RUNNING\"}");
    server.on(
        "GET",
        "/clients/deploy/deployments",
        req ->
            req.query().containsKey("cursor")
                ? Response.ok("{\"items\":[{\"deploymentId\":\"dep_0\",\"status\":\"ROLLED_BACK\"}]}")
                : Response.ok("{\"items\":[{\"deploymentId\":\"dep_1\",\"status\":\"SUCCEEDED\",\"startedAt\":\"2026-01-01T00:00:00Z\"}],\"nextCursor\":\"n\"}"));
    assertEquals(List.of("dep_r"), commands().rollback("prod", "dep_0"));
    JsonNode rb = server.last().json();
    assertEquals("prod", rb.get("stage").asText());
    assertEquals("dep_0", rb.get("toDeploymentId").asText());
    List<DeploymentResponse> list = commands().deployments("prod", 10);
    assertEquals(2, list.size());
    assertEquals("prod", server.last().query().get("stage"));
    assertTrue(String.join("\n", out).contains("dep_1"));
  }

  @Test
  void publishSendsTheStageAndListingWithTheStageKey() throws Exception {
    Files.writeString(
        dir.resolve("autessa.listing.yaml"),
        "slug: support-desk\nname: Support desk\ntags: [support]\nthumbnail: https://img.example.test/c.png\naudience: ORGANIZATION\n");
    server.onJson(
        "POST",
        "/clients/deploy/marketplace/publish",
        "{\"templateId\":\"tpl1\",\"slug\":\"support-desk\",\"version\":\"1.2.0\",\"created\":true,"
            + "\"reviewStatus\":\"PENDING_REVIEW\",\"warnings\":[\"phone numbers are not listed\"]}");
    PublishResult r = commands().publish("prod", "1.2.0", "New tools", "review", "Please look");
    assertTrue(r.created());
    assertEquals("1.2.0", r.version());
    assertEquals("PENDING_REVIEW", r.reviewStatus());
    assertEquals(List.of("phone numbers are not listed"), r.warnings());
    assertEquals(1, server.requests().size());
    RecordedRequest req = server.last();
    assertEquals("dk_prod:secret", req.header("Authorization"));
    assertEquals("tenantProd1", req.header("X-Autessa-Tenant"));
    assertEquals(
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(
            "{\"stage\":\"prod\",\"project\":\"support-desk\",\"slug\":\"support-desk\",\"name\":\"Support desk\","
                + "\"tags\":[\"support\"],\"thumbnailUrl\":\"https://img.example.test/c.png\",\"audience\":\"ORGANIZATION\","
                + "\"version\":\"1.2.0\",\"changelog\":\"New tools\",\"release\":\"REVIEW\",\"submissionNotes\":\"Please look\"}"),
        req.json());
    String printed = String.join("\n", out);
    assertTrue(printed.contains("prod (tenantProd1) -> support-desk created with version 1.2.0 (PENDING_REVIEW)"), printed);
    assertTrue(printed.contains("warning: phone numbers are not listed"), printed);

    // Defaults: a draft, and no version (the server picks 1.0.0, then the next patch).
    server.onJson("POST", "/clients/deploy/marketplace/publish", "{\"slug\":\"support-desk\",\"version\":\"1.2.0\",\"unchanged\":true}");
    PublishResult again = commands().publish("prod", null, null, null, null);
    assertTrue(again.unchanged());
    JsonNode body = server.last().json();
    assertEquals("DRAFT", body.get("release").asText());
    assertFalse(body.has("version"));
    assertFalse(body.has("submissionNotes"));
    assertTrue(String.join("\n", out).contains("support-desk already has version 1.2.0"));
  }

  @Test
  void publishRefusesWhatTheServerWouldRefuseBeforeAnyCall() throws Exception {
    AutessaCommands cmd = commands();
    assertTrue(assertThrows(IllegalStateException.class, () -> cmd.publish("prod", null, null, null, null))
        .getMessage().contains("No autessa.listing.yaml"));
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: Bad Slug\n");
    assertTrue(assertThrows(IllegalStateException.class, () -> cmd.publish("prod", null, null, null, null))
        .getMessage().contains("slug must be"));
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: ok-slug\nprice: 5\n");
    assertTrue(assertThrows(IllegalStateException.class, () -> Listing.load(dir)).getMessage().contains("unknown field \"price\""));
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: ok-slug\ntags: support\n");
    assertTrue(assertThrows(IllegalStateException.class, () -> Listing.load(dir)).getMessage().contains("tags must be a list of strings"));
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: ok-slug\naudience: EVERYONE\n");
    assertTrue(assertThrows(IllegalStateException.class, () -> Listing.load(dir)).getMessage().contains("audience must be"));
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: ok-slug\n");
    assertTrue(assertThrows(IllegalStateException.class, () -> cmd.publish("customers", null, null, null, null))
        .getMessage().contains("one stage"));
    assertTrue(assertThrows(IllegalStateException.class, () -> cmd.publish(null, null, null, null, null))
        .getMessage().contains("one stage"));
    assertTrue(assertThrows(IllegalStateException.class, () -> cmd.publish("prod", "v2", null, null, null))
        .getMessage().contains("version must look like"));
    assertTrue(assertThrows(IllegalStateException.class, () -> cmd.publish("prod", null, null, "public", null))
        .getMessage().contains("release must be"));
    assertTrue(server.requests().isEmpty());
  }

  @Test
  void pullWritesYamlAndSources() throws Exception {
    server.onJson("GET", "/files/triage", "// pulled source\n");
    server.onJson(
        "GET",
        "/clients/deploy/export",
        "{\"manifest\":{\"schemaVersion\":2,\"resources\":{\"tools\":[{\"logicalId\":\"triage\",\"source\":\"tools/pulled.as\"}]}},"
            + "\"files\":[{\"path\":\"tools/pulled.as\",\"hash\":\"sha256:00\",\"url\":\"" + server.baseUrl() + "/files/triage\"},"
            + "{\"path\":\"../escape.as\",\"url\":\"" + server.baseUrl() + "/files/triage\"},"
            + "{\"path\":\"tools/triage.as\",\"url\":\"" + server.baseUrl() + "/files/triage\"}]}");
    Path manifest = commands().pull("dev", List.of("triage"), false);
    assertEquals("autessa.yaml", manifest.getFileName().toString());
    assertTrue(Files.readString(manifest).contains("logicalId: \"triage\"") || Files.readString(manifest).contains("logicalId: triage"));
    assertEquals("// pulled source\n", Files.readString(dir.resolve("tools/pulled.as")));
    assertFalse(Files.exists(dir.resolve("../escape.as")));
    assertTrue(Files.readString(dir.resolve("tools/triage.as")).startsWith("// Sorts"), "existing files are kept");
    RecordedRequest export = server.requests("GET", "/clients/deploy/export").get(0);
    assertEquals("triage", export.query().get("resources"));
    assertEquals("source,apps", export.query().get("include"));
    assertTrue(String.join("\n", out).contains("1 existing file(s) kept"));
    Path second = commands().pull("dev", null, false);
    assertEquals("autessa.pulled.yaml", second.getFileName().toString());
    assertThrows(IllegalStateException.class, () -> commands().pull("customers", null, false));
  }

  @Test
  void stagesConfigErrorsAreClear() {
    StagesConfig cfg = StagesConfig.load(dir, null);
    assertEquals(List.of("dev", "prod", "customers"), cfg.stageNames());
    IllegalStateException unknown = assertThrows(IllegalStateException.class, () -> cfg.resolve("qa", ENV::get));
    assertTrue(unknown.getMessage().contains("dev, prod, customers"));
    IllegalStateException noKey = assertThrows(IllegalStateException.class, () -> cfg.resolve("dev", n -> null));
    assertTrue(noKey.getMessage().contains("AUTESSA_DEPLOY_KEY_DEV"));
    DeployTarget prod = cfg.resolve("prod", ENV::get).get(0);
    assertEquals("report", prod.permissionsDrift());
    assertFalse(prod.toString().contains("secret"), "toString never shows the key");
    assertThrows(IllegalStateException.class, () -> commands().diff(null, false, false));
  }

  @Test
  void aPlaceholderTenantIsRefusedBeforeAnythingIsSent() throws Exception {
    Path stages = dir.resolve(StagesConfig.FILE);
    Files.writeString(stages, Files.readString(stages).replace("tenantDev1", "YOUR_DEV_COMPANY_ID"));
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> commands().diff("dev", false, false));
    assertEquals(
        "Stage dev: tenant \"YOUR_DEV_COMPANY_ID\" in autessa.stages.yaml is a placeholder. Put the id of the tenant"
            + " it deploys to in its place (Settings in Autessa shows it).",
        e.getMessage());
    assertThrows(IllegalStateException.class, () -> commands().deploy("dev", false, true, true));
    assertThrows(IllegalStateException.class, () -> commands().rollback("dev", null));
    assertTrue(server.requests().isEmpty(), "nothing is sent");

    Files.writeString(stages, Files.readString(stages).replace("cust-b", "COMPANY_B"));
    IllegalStateException fan = assertThrows(IllegalStateException.class, () -> commands().deploy("customers", false, true, true));
    assertTrue(fan.getMessage().startsWith("Fanout group customers: tenant \"COMPANY_B\" in autessa.stages.yaml is a placeholder."));
    assertTrue(server.requests().isEmpty(), "no tenant of the group is changed");

    for (String t : List.of("YOUR_COMPANY_ID", "your-tenant-id", "tn_your_dev_tenant", "<tenant id>", "DEV_TENANT_ID", "tn_dev_example", " ")) {
      assertTrue(StagesConfig.isPlaceholderTenant(t), t);
    }
    for (String t : List.of("tenantDev1", "tn_dev", "cust-a", "aB3dE9", "12345")) {
      assertFalse(StagesConfig.isPlaceholderTenant(t), t);
    }
  }

  @Test
  void aStageWithoutATenantIsRefused() throws Exception {
    Files.writeString(dir.resolve(StagesConfig.FILE), "stages:\n  - { name: dev, deployKeyEnv: AUTESSA_DEPLOY_KEY_DEV }\n");
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> commands().diff("dev", false, false));
    assertEquals(
        "Stage dev has no tenant in autessa.stages.yaml. Add the id of the tenant it deploys to (Settings in Autessa"
            + " shows it).",
        e.getMessage());
    assertTrue(server.requests().isEmpty());
  }

  @Test
  void aKeyThatIsAlsoAnotherTenantsKeyIsRefused() {
    Map<String, String> same = new java.util.HashMap<>(ENV);
    same.put("AUTESSA_DEPLOY_KEY_DEV", "autessa_deploy:dk1:secret");
    same.put("AUTESSA_DEPLOY_KEY_PROD", "autessa_deploy:dk1:rotated");
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> commands(same::get).deploy("prod", false, true, true));
    assertEquals(
        "The deploy key for stage prod (tenant tenantProd1), from AUTESSA_DEPLOY_KEY_PROD, is the same key as"
            + " AUTESSA_DEPLOY_KEY_DEV, the key for stage dev (tenant tenantDev1). A deploy key belongs to one tenant,"
            + " so it can't be right for both. Put each tenant's own key in its variable.",
        e.getMessage());
    assertThrows(IllegalStateException.class, () -> commands(same::get).diff("dev", false, false));
    Map<String, String> fan = new java.util.HashMap<>(ENV);
    fan.put("AUTESSA_DEPLOY_KEY_FANOUT_CUST_B", "dk_a:secret");
    IllegalStateException f = assertThrows(IllegalStateException.class, () -> commands(fan::get).rollback("customers", null));
    assertTrue(f.getMessage().contains("from AUTESSA_DEPLOY_KEY_FANOUT_CUST_A, is the same key as AUTESSA_DEPLOY_KEY_FANOUT_CUST_B, the key for fanout group customers (tenant cust-b)"));
    assertTrue(server.requests().isEmpty(), "nothing is sent");
  }

  @Test
  void theSharedKeyIsNotUsedForAStageWithItsOwnVariable() {
    StagesConfig cfg = StagesConfig.load(dir, null);
    Map<String, String> shared = Map.of("AUTESSA_DEPLOY_KEY", "dk_any:secret");
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> cfg.resolve("dev", shared::get));
    assertEquals(
        "The deploy key for dev is missing: set the AUTESSA_DEPLOY_KEY_DEV environment variable. AUTESSA_DEPLOY_KEY is"
            + " set, but it is not used here: the deploy key alone decides which tenant is changed, so a shared key could"
            + " change another tenant. Company admins create deploy keys in Autessa.",
        e.getMessage());
    StagesConfig plain = StagesConfig.parse(
        new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(
            Map.of("stages", List.of(Map.of("name", "dev", "tenant", "tenantDev1")))));
    assertEquals("dk_any:secret", plain.resolve("dev", shared::get).get(0).deployKey());
  }
}
