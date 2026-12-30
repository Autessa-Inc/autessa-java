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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.StagesConfig;
import com.autessa.cdk.harness.Harness;
import com.autessa.cdk.build.ManifestValidator;
import com.autessa.cdk.build.ManifestBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** App keys, verify-before-use gates, saved payment method tools and the stage's tool limit. */
class PrimitivesTest {

  private static final Path FIXTURE = Path.of("src/test/resources/harness-conformance");

  @TempDir Path dir;

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  private static Table prompts(Project p) {
    return p.table("prompts").column("prompt_key", ColumnType.SHORT_TEXT).column("body", ColumnType.LONG_TEXT);
  }

  @Test
  void workQueueIsAResourceAToolCanName() {
    Project p = Project.create("library");
    WorkQueue q = p.workQueue("reads").maxConcurrency(5).stages("read", "check");
    p.tool("send").property("toolConfig",
        java.util.Map.of("toolType", "API_CALL", "config", java.util.Map.of("queueId", q.idRef())));
    JsonNode n = manifest(p).at("/resources/workQueues/0");
    assertEquals("reads", n.path("name").asText());
    assertEquals(5, n.path("maxConcurrency").asInt());
    assertEquals("check", n.at("/stages/1").asText());
    assertThrows(IllegalArgumentException.class, () -> p.workQueue("zero").maxConcurrency(0));
  }

  @Test
  void largeTablesAndBackgroundWork() {
    Project p = Project.create("library");
    Table files = p.table("files").column("batch", ColumnType.SHORT_TEXT).column("status", ColumnType.SHORT_TEXT);
    Tool take = p.tool("take").property("toolConfig", java.util.Map.of("toolType", "API_CALL", "config", java.util.Map.of()));
    WorkQueue queue = p.workQueue("intake").workers(WorkQueue.Workers.INTAKE);
    p.liveCount("counts").table(files).columns("batch").only("status");
    p.changeLog("history").table(files).columns("status");
    p.bucketFeed("buckets").queue(queue).tool(take).connectionTools(take).checkEveryMinutes(10);
    p.check("stuck").queue(queue).tool(take).everySeconds(20);
    p.uploadTable("incoming").table(files).handOver(queue, take).uploadKeysOnly();
    JsonNode r = manifest(p).at("/resources");
    assertEquals("INTAKE", r.at("/workQueues/0/workers").asText());
    assertEquals("[{\"logicalId\":\"counts\",\"table\":\"files\",\"columns\":[\"batch\",{\"column\":\"status\",\"only\":[]}]}]", r.at("/liveCounts").toString());
    assertEquals("[{\"logicalId\":\"history\",\"table\":\"files\",\"columns\":[\"status\"]}]", r.at("/changeLogs").toString());
    assertEquals("take", r.at("/bucketFeeds/0/connectionTools/0").asText());
    assertEquals(20, r.at("/checks/0/everySeconds").asInt());
    assertEquals("intake", r.at("/uploadTables/0/queue").asText());
    assertEquals(true, r.at("/uploadTables/0/uploadKeysOnly").asBoolean());
    assertThrows(IllegalArgumentException.class, () -> p.check("fast").everySeconds(5));
    Project none = Project.create("none");
    none.uploadTable("nothing").table(none.table("t").column("a", ColumnType.SHORT_TEXT));
    assertThrows(IllegalArgumentException.class, none::toManifest);
  }

  @Test
  void aRoleForThePeopleInATable() {
    Project p = Project.create("team");
    Table team = p.table("team").column("email", ColumnType.SHORT_TEXT).column("role", ColumnType.SHORT_TEXT);
    p.role("reviewer").members(team, "email").memberWhere("role", "reviewer");
    assertEquals(1, ManifestValidator.problems(p.toManifest()).size());
    team.roleOnly();
    JsonNode m = p.toManifest();
    assertEquals(0, ManifestValidator.problems(m).size());
    assertEquals("team", m.at("/permissions/roleOnlyTables/0").asText());
    assertEquals("{\"table\":\"team\",\"emailColumn\":\"email\",\"where\":[{\"column\":\"role\",\"equals\":\"reviewer\"}]}",
        m.at("/permissions/roles/0/members").toString());
  }

  @Test
  void upgradeStepsKeepTheirOrder() {
    Project p = Project.create("library");
    Tool fill = p.tool("fill").property("toolConfig", java.util.Map.of("toolType", "API_CALL", "config", java.util.Map.of()));
    p.workQueue("reads").pauseForUpgrades();
    p.upgradeStep("z-fill-first").tool(fill);
    p.upgradeStep("a-index-next").tool(fill).background().newTenants();
    JsonNode r = manifest(p).at("/resources");
    assertEquals(true, r.at("/workQueues/0/pauseForUpgrades").asBoolean());
    assertEquals("z-fill-first", r.at("/upgradeSteps/0/logicalId").asText());
    assertEquals("fill", r.at("/upgradeSteps/0/tool").asText());
    assertEquals(true, r.at("/upgradeSteps/0/background").isMissingNode());
    assertEquals(true, r.at("/upgradeSteps/1/background").asBoolean());
    Project none = Project.create("none");
    none.upgradeStep("u");
    assertThrows(IllegalArgumentException.class, none::toManifest);
  }

  @Test
  void contentShipsItsFileByHash() throws IOException {
    Files.writeString(dir.resolve("prompts.json"), "[{\"prompt_key\":\"a\",\"body\":\"Read {{page}}\"}]");
    Project p = Project.create("library");
    p.content("library-rows").table(prompts(p)).key("prompt_key").source("prompts.json")
        .column("body", ContentPolicy.UPDATE_UNLESS_EDITED);
    JsonNode m = manifest(p);
    JsonNode n = m.at("/resources/content/0");
    assertEquals("prompts", n.path("table").asText());
    assertEquals("UPDATE_UNLESS_EDITED", n.at("/columns/body").asText());
    assertEquals(m.at("/files/0/hash").asText(), n.at("/source/hash").asText());
  }

  @Test
  void contentTakesRowsAndRefusesWhatADeployWould() {
    Project p = Project.create("library");
    Table t = prompts(p);
    p.content("inline").table(t).key("prompt_key").policy(ContentPolicy.ADD).row(java.util.Map.of("prompt_key", "a"));
    assertEquals("a", manifest(p).at("/resources/content/0/rows/0/prompt_key").asText());
    Project none = Project.create("none");
    none.content("c").table(prompts(none)).key("prompt_key");
    assertThrows(IllegalArgumentException.class, none::toManifest);
    Project keyed = Project.create("keyed");
    keyed.content("c").table(prompts(keyed)).key("prompt_key").source("x.json").column("prompt_key", ContentPolicy.ADD);
    assertThrows(IllegalArgumentException.class, keyed::toManifest);
  }

  @Test
  void contentWhenAddedLaterArrivesSwitchedOff() {
    Project p = Project.create("rules");
    Table t = p.table("rules").column("code", ColumnType.SHORT_TEXT).column("enabled", ColumnType.BOOLEAN)
        .column("review_state", ColumnType.SHORT_TEXT);
    java.util.Map<String, Object> rule = java.util.Map.of("code", "6c", "enabled", true);
    p.content("rule-set").table(t).key("code").row(rule).column("enabled", ContentPolicy.ADD)
        .whenAddedLater("enabled", false).whenAddedLater("review_state", "NEW");
    JsonNode n = manifest(p).at("/resources/content/0/whenAddedLater");
    assertEquals(false, n.path("enabled").asBoolean(true));
    assertEquals("NEW", n.path("review_state").asText());

    Project keyed = Project.create("keyed");
    keyed.content("c").table(prompts(keyed)).key("prompt_key").policy(ContentPolicy.ADD)
        .row(java.util.Map.of("prompt_key", "a")).whenAddedLater("prompt_key", "x");
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, keyed::toManifest);
    assertTrue(e.getMessage().contains("whenAddedLater can't set the key column \"prompt_key\""), e.getMessage());

    Project offered = Project.create("offered");
    Table o = offered.table("rules").column("code", ColumnType.SHORT_TEXT).column("enabled", ColumnType.BOOLEAN);
    offered.content("c").table(o).key("code").row(rule).whenAddedLater(java.util.Map.of("enabled", false));
    e = assertThrows(IllegalArgumentException.class, offered::toManifest);
    assertTrue(e.getMessage().contains("whenAddedLater sets \"enabled\", whose policy is OFFER. A column the rows also have takes policy ADD."),
        e.getMessage());

    // A column no row has needs no policy.
    Project later = Project.create("later");
    Table l = later.table("rules").column("code", ColumnType.SHORT_TEXT).column("review_state", ColumnType.SHORT_TEXT);
    later.content("c").table(l).key("code").row(java.util.Map.of("code", "x")).whenAddedLater("review_state", "NEW");
    assertEquals("NEW", manifest(later).at("/resources/content/0/whenAddedLater/review_state").asText());
  }

  @Test
  void appKeyGoesInResourcesWithNoValue() {
    Project p = Project.create("keys");
    Table assets = p.table("assets").column("title", ColumnType.SHORT_TEXT);
    Tool logo = p.tool("get-logo").property("toolConfig", java.util.Map.of("toolType", "API_CALL", "config", java.util.Map.of()));
    p.appKey("site-key").name("Site").secretName("site-secret").allowedHost("api.autessa.com").boundTool(logo)
        .scope(assets, "READ").rateLimitPerMinute(60).rateLimitPerDay(1000).rotation("r1");
    JsonNode k = manifest(p).at("/resources/appKeys/0");
    assertEquals("site-key", k.path("logicalId").asText());
    assertEquals("site-secret", k.path("secretName").asText());
    assertEquals("api.autessa.com", k.at("/allowedHosts/0").asText());
    assertEquals("get-logo", k.at("/boundTools/0").asText());
    assertEquals("assets", k.at("/scopes/0/ref").asText());
    assertEquals("READ", k.at("/scopes/0/operations/0").asText());
    assertEquals(60, k.path("rateLimitPerMinute").asInt());
    assertEquals("r1", k.path("rotation").asText());
    assertFalse(k.has("value"));
  }

  @Test
  void appKeyNeedsAllItsBindings() {
    Project p = Project.create("keys");
    Table assets = p.table("assets").column("title", ColumnType.SHORT_TEXT);
    Tool logo = p.tool("get-logo").property("toolConfig", java.util.Map.of("toolType", "API_CALL", "config", java.util.Map.of()));
    AppKey k = p.appKey("site-key");
    assertTrue(assertThrows(IllegalArgumentException.class, () -> manifest(p)).getMessage().contains("secretName"));
    k.secretName("s");
    assertTrue(assertThrows(IllegalArgumentException.class, () -> manifest(p)).getMessage().contains("allowedHost"));
    k.allowedHost("h");
    assertTrue(assertThrows(IllegalArgumentException.class, () -> manifest(p)).getMessage().contains("boundTool"));
    k.boundTool(logo);
    assertTrue(assertThrows(IllegalArgumentException.class, () -> manifest(p)).getMessage().contains("scope"));
    k.scope(assets, "READ");
    manifest(p);
  }

  @Test
  void appRecordGateNamesTheVerifier() {
    Project p = Project.create("gate");
    Tool verifier = p.listMethodsTool("check-caller");
    p.revokeMethodTool("get-balance").authGate(AuthGate.appRecord(verifier)
        .field("pin", "Key in your PIN", 6, 6).field("note", "Anything else").subjectArg("customerId").verifiedForMinutes(15));
    JsonNode g = manifest(p).at("/resources/tools/1/tool/authGate");
    assertEquals("ON", g.path("status").asText());
    assertEquals("APP_RECORD", g.at("/methods/0").asText());
    assertEquals("check-caller", g.path("verifierToolId").asText());
    assertEquals("pin", g.at("/verifyFields/0/name").asText());
    assertEquals(6, g.at("/verifyFields/0/minDigits").asInt());
    assertFalse(g.at("/verifyFields/1").has("minDigits"));
    assertEquals("customerId", g.path("subjectArg").asText());
    assertEquals(15, g.path("verifiedForMinutes").asInt());
  }

  @Test
  void gateRefusesWhatTheServerWould() {
    Project p = Project.create("gate");
    Tool v = p.listMethodsTool("v");
    Tool t = p.revokeMethodTool("t");
    java.util.function.Function<AuthGate, String> refused =
        g -> assertThrows(IllegalArgumentException.class, () -> t.authGate(g)).getMessage();
    assertEquals("Tool t: authGate needs verifyFields with APP_RECORD: what the caller keys in.", refused.apply(AuthGate.appRecord(v)));
    assertEquals("Tool t: authGate needs verifierTool with APP_RECORD.", refused.apply(AuthGate.methods("APP_RECORD").field("x", "p")));
    AuthGate tooMany = AuthGate.appRecord(v);
    for (int i = 0; i < 5; i++) {
      tooMany.field("f" + i, "p");
    }
    assertEquals("Tool t: authGate.verifyFields can have at most 4 entries.", refused.apply(tooMany));
    assertEquals("Tool t: each authGate.verifyFields entry needs a name (letters, digits, _) and a prompt.",
        refused.apply(AuthGate.appRecord(v).field("1x", "p")));
    assertEquals("Tool t: authGate.verifyFields \"x\" takes between 1 and 32 digits.",
        refused.apply(AuthGate.appRecord(v).field("x", "p", 9, 3)));
    assertEquals("Tool t: authGate.subjectArg works with APP_RECORD.",
        refused.apply(AuthGate.methods("AUTHENTICATOR_CODE").subjectArg("x")));
    assertEquals("Tool t: authGate.methods[0] must be AUTHENTICATOR_CODE, APPROVE_ON_PHONE, WORD_OF_THE_DAY, PASSPHRASE or APP_RECORD, "
        + "not \"SMS\".", refused.apply(AuthGate.methods("SMS")));
    assertEquals("Tool t: authGate.methods is empty. Leave it out for the usual methods.", refused.apply(AuthGate.methods()));
    assertEquals("Tool t: authGate needs passphrase with PASSPHRASE: its name, never the phrase itself.",
        refused.apply(AuthGate.methods("PASSPHRASE")));
    assertEquals("Tool t: authGate.verifiedForMinutes must be 1 to 1440.", refused.apply(AuthGate.on().verifiedForMinutes(2000)));
    t.authGate(AuthGate.methods("AUTHENTICATOR_CODE").verifiedForMinutes(30));
    t.authGate(AuthGate.on().status("{{gate}}").verifiedForMinutes("{{minutes}}"));
  }

  @Test
  void savedMethodTools() {
    Project p = Project.create("pay");
    p.listMethodsTool("list");
    p.revokeMethodTool("revoke");
    p.chargeSavedMethodTool("charge").fixed("connectorId", "V1StGXR8Z5").input("description").description("Charges one bill");
    p.saveMethodLinkTool("link").input("customerEmail").input("terms").input("expiresInHours");
    JsonNode tools = manifest(p).at("/resources/tools");
    assertEquals("AUTESSA_PAYMENTS_LIST_METHODS", tools.at("/0/tool/toolConfig/toolType").asText());
    assertEquals("@@{customerId}", tools.at("/0/tool/toolConfig/config/customerId").asText());
    assertEquals("AUTESSA_PAYMENTS_REVOKE_METHOD", tools.at("/1/tool/toolConfig/toolType").asText());
    assertTrue(tools.at("/1/tool/arguments/methodId/isRequired").asBoolean());
    JsonNode charge = tools.at("/2/tool");
    assertEquals("AUTESSA_PAYMENTS_CHARGE_SAVED_METHOD", charge.at("/toolConfig/toolType").asText());
    assertEquals("V1StGXR8Z5", charge.at("/toolConfig/config/connectorId").asText());
    assertFalse(charge.path("arguments").has("connectorId"));
    assertEquals("integer", charge.at("/arguments/amountCents/argumentSchema/type").asText());
    assertFalse(charge.at("/arguments/description/isRequired").asBoolean());
    assertEquals("Charges one bill", charge.path("description").asText());
    assertEquals("AUTESSA_PAYMENTS_SAVE_METHOD_LINK", tools.at("/3/tool/toolConfig/toolType").asText());
    assertEquals("integer", tools.at("/3/tool/arguments/expiresInHours/argumentSchema/type").asText());
  }

  @Test
  void savedMethodToolsRefuseWhatTheyDoNotHave() {
    Project p = Project.create("pay");
    assertThrows(IllegalArgumentException.class, () -> p.listMethodsTool("a").input("amountCents"));
    assertThrows(IllegalStateException.class, () -> p.tool("b").source("tools/b.as").input("x"));
    Project q = Project.create("pay");
    q.saveMethodLinkTool("c");
    assertTrue(assertThrows(IllegalArgumentException.class, () -> manifest(q)).getMessage().contains("customerEmail"));
  }

  private AutessaCommands commands() throws IOException {
    try (Stream<Path> walk = Files.walk(FIXTURE)) {
      for (Path p : walk.toList()) {
        Path to = dir.resolve(FIXTURE.relativize(p).toString());
        if (Files.isDirectory(p)) {
          Files.createDirectories(to);
        } else if (!Files.exists(to)) {
          Files.copy(p, to);
        }
      }
    }
    return AutessaCommands.builder().projectDir(dir).output(s -> {}).environment(k -> null).build();
  }

  private static boolean overLimit(Harness.CheckRun r) {
    for (JsonNode e : r.errors()) {
      if ("TOOL_LIMIT".equals(e.path("code").asText())) {
        return true;
      }
    }
    return false;
  }

  @Test
  void theStageSetsTheToolLimit() throws IOException {
    AutessaCommands c = commands();
    Files.writeString(dir.resolve("autessa.stages.yaml"),
        "stages:\n  - { name: small, tenant: t, limits: { maxTools: 1 } }\n  - { name: big, tenant: t, limits: { maxTools: 900 } }\n  - { name: plain, tenant: t }\n");
    assertTrue(overLimit(c.beforeDeploy("small", null)));
    assertFalse(overLimit(c.beforeDeploy("big", null)));
    assertFalse(overLimit(c.beforeDeploy("plain", null)));
    assertFalse(overLimit(c.beforeDeploy("small", 900)));
  }

  @Test
  void aFanoutGroupHasALimitAndABadOneIsRefused() throws IOException {
    ObjectMapper yaml = new ObjectMapper(new YAMLFactory());
    StagesConfig s = StagesConfig.parse(yaml.readTree(
        "fanout:\n  - { name: customers, tenants: [a], limits: { maxTools: 300 } }\nstages:\n  - { name: x, tenant: t, limits: { maxTools: lots } }\n  - { name: y, tenant: t }\n"));
    assertEquals(300, s.maxTools("customers"));
    assertNull(s.maxTools("y"));
    assertThrows(IllegalStateException.class, () -> s.maxTools("x"));
  }

  @Test
  void theAppKitShipsWithTheHarness() throws IOException {
    try (InputStream in = Harness.class.getResourceAsStream("app-kit.json")) {
      assertTrue(new ObjectMapper().readTree(in).has("services/_poweruserClient.ts"));
    }
  }
}
