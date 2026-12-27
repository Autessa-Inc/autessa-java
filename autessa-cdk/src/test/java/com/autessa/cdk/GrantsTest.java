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

import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.ManifestValidationException;
import com.autessa.cdk.build.ProjectLoader;
import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.DiffPrinter;
import com.autessa.cdk.harness.Harness;
import com.autessa.core.Json;
import com.autessa.generated.model.Change;
import com.autessa.generated.model.PermissionDelta;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Grants on every kind the deploy API shares: types, secretRefs (USE or REVEAL), appKeys (use-only), phoneNumbers and
 * workQueues, each with the resource in deploy order, and the levels the deploy API refuses. The same cases are in the
 * JavaScript and Python SDKs (grants.test.ts / test_grants.py).
 */
class GrantsTest {

  @TempDir Path dir;

  private static final ObjectMapper JSON = Json.newMapper();
  private static final String EXPECTED_GRANTS = """
      [{"resource":"library","principal":{"type":"TEAM","name":"Reviewers"},"level":"USE"},
       {"resource":"vendor","principal":{"type":"TEAM","name":"Reviewers"},"level":"REVEAL"},
       {"resource":"siteKey","principal":{"type":"TEAM","name":"Reviewers"},"level":"USE"},
       {"resource":"line","principal":{"type":"TEAM","name":"Reviewers"},"level":"VIEW"},
       {"resource":"intake","principal":{"type":"TEAM","name":"Reviewers"},"level":"USE"}]""";
  private static final String SECRET_LEVELS = "Grant on \"vendor\": Secrets are shared for use: give USE, or REVEAL on "
      + "a secret marked revealable. Manage a secret in Autessa.";
  private static final String APP_KEY_LEVELS = "Grant on \"siteKey\": App keys are use-only: give USE. Nobody can view, "
      + "rotate or widen a key through a grant.";
  private static final String REVEAL_ONLY = "Grant on \"intake\": REVEAL is only for secretRefs.";
  private static final String NO_SHARING = "A grant names \"done\" (metrics), which has no sharing. Grants can name "
      + "types, secretRefs, appKeys, phoneNumbers and workQueues among the project's other resources.";

  private record Share(Project p, List<Grant> grants) {}

  private static Share share(Map<String, Grant.Level> levels) {
    Project p = Project.create("share");
    Team reviewers = p.team("tm_reviewers").name("Reviewers").leads("ada@example.com");
    Table visits = p.table("Visits").column("page", ColumnType.SHORT_TEXT);
    Tool track = p.tool("Track").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
    Map<String, Construct> kinds = new LinkedHashMap<>();
    kinds.put("library", p.type("library").script("class Order {}"));
    kinds.put("vendor", p.secret("vendor", "VENDOR_KEY"));
    kinds.put("siteKey", p.appKey("siteKey").secretName("SITE_KEY").allowedHost("example.com").boundTool(track)
        .scope(visits, "WRITE"));
    kinds.put("line", p.phoneNumber("line").number("+12065550100").routeToExternalAgent("wss://agent.example.com/calls", "TEXT"));
    kinds.put("intake", p.workQueue("intake"));
    Map<String, Grant.Level> want = new LinkedHashMap<>(Map.of("library", Grant.Level.USE, "vendor", Grant.Level.REVEAL,
        "siteKey", Grant.Level.USE, "line", Grant.Level.VIEW, "intake", Grant.Level.USE));
    want.putAll(levels);
    List<Grant> grants = new ArrayList<>();
    kinds.forEach((k, r) -> grants.add(p.grant("g_" + k).team(reviewers).on(r).level(want.get(k))));
    return new Share(p, grants);
  }

  /** The same project as autessa.yaml, with one grant. */
  private static ObjectNode doc(String resource, String level) throws Exception {
    return (ObjectNode) JSON.readTree("""
        {"metadata":{"name":"share"},"resources":{
          "tables":[{"logicalId":"Visits","schema":{"tableName":"Visits","columnDefinitions":[{"columnName":"page","columnType":"SHORT_TEXT"}]}}],
          "tools":[{"logicalId":"Track","tool":{"name":"Track","toolConfig":{"toolType":"API_CALL","config":{}}}}],
          "secretRefs":[{"logicalId":"vendor","name":"VENDOR_KEY"}],
          "appKeys":[{"logicalId":"siteKey","secretName":"SITE_KEY","allowedHosts":["example.com"],"boundTools":["Track"],"scopes":[{"ref":"Visits","operations":["WRITE"]}]}],
          "workQueues":[{"logicalId":"intake","name":"intake"}],
          "metrics":[{"logicalId":"done","name":"Done"}]},
         "permissions":{"grants":[{"resource":"%s","principal":{"type":"COMPANY"},"level":"%s"}]}}""".formatted(resource, level));
  }

  private List<String> refused(Project p) {
    return assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(p)).problems();
  }

  /** Writes the project as autessa.yaml and loads it, as the CLI does. */
  private ObjectNode yamlProject(String resource, String level) throws Exception {
    Files.writeString(dir.resolve("autessa.yaml"), doc(resource, level).toString());
    return ProjectLoader.load(dir, null, getClass().getClassLoader());
  }

  private JsonNode yamlBuild(String resource, String level) throws Exception {
    return new ManifestBuilder(dir).build(yamlProject(resource, level)).manifest();
  }

  private List<String> yamlRefused(String resource, String level) throws Exception {
    ObjectNode d = yamlProject(resource, level);
    return assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(d)).problems();
  }

  /** What the shared local checks say about the project, with no .env.test. */
  private static List<String> checked(String resource, String level) throws Exception {
    ObjectNode m = doc(resource, level);
    m.put("schemaVersion", 2);
    ObjectNode input = JSON.createObjectNode();
    input.set("manifest", m);
    input.putObject("sources");
    input.putObject("variables");
    ObjectNode check = input.deepCopy();
    check.putNull("localSecrets");
    try (Harness h = Harness.of(input)) {
      List<String> out = new ArrayList<>();
      h.check(check).errors().forEach(e -> out.add(e.path("message").asText()));
      return out;
    }
  }

  @Test
  void grantsBuildForEverySharedKindEachAfterItsResource() throws Exception {
    Share s = share(Map.of());
    assertEquals(JSON.readTree(EXPECTED_GRANTS), new ManifestBuilder(dir).build(s.p()).manifest().at("/permissions/grants"));
    List<List<String>> deps = new ArrayList<>();
    s.grants().forEach(g -> deps.add(g.dependencies()));
    List<List<String>> want = new ArrayList<>();
    JSON.readTree(EXPECTED_GRANTS).forEach(g -> want.add(List.of(g.path("resource").asText(), "tm_reviewers")));
    assertEquals(want, deps);
  }

  @Test
  void aWorkQueueGrantBuildsInAutessaYamlTooAndTheLocalChecksTakeIt() throws Exception {
    assertEquals(JSON.readTree("[{\"resource\":\"intake\",\"principal\":{\"type\":\"COMPANY\"},\"level\":\"USE\"}]"),
        yamlBuild("intake", "USE").at("/permissions/grants"));
    assertEquals(List.of(), checked("intake", "USE"));
    assertEquals(List.of(), checked("vendor", "REVEAL"));
  }

  @Test
  void theBuildRefusesLevelsAKindDoesNotOffer() {
    assertTrue(refused(share(Map.of("vendor", Grant.Level.ADMIN)).p()).contains(SECRET_LEVELS));
    assertTrue(refused(share(Map.of("vendor", Grant.Level.EDIT)).p()).contains(SECRET_LEVELS));
    assertTrue(refused(share(Map.of("siteKey", Grant.Level.EDIT)).p()).contains(APP_KEY_LEVELS));
    assertTrue(refused(share(Map.of("siteKey", Grant.Level.REVEAL)).p()).contains(APP_KEY_LEVELS));
    assertTrue(refused(share(Map.of("intake", Grant.Level.REVEAL)).p()).contains(REVEAL_ONLY));
  }

  @Test
  void autessaYamlAndTheLocalChecksRefuseThemToo() throws Exception {
    String[][] cases = {
      {"vendor", "ADMIN", SECRET_LEVELS},
      {"siteKey", "EDIT", APP_KEY_LEVELS},
      {"siteKey", "REVEAL", APP_KEY_LEVELS},
      {"intake", "REVEAL", REVEAL_ONLY},
      {"done", "VIEW", NO_SHARING},
    };
    for (String[] c : cases) {
      List<String> built = yamlRefused(c[0], c[1]);
      assertTrue(built.contains(c[2]), built.toString());
      List<String> local = checked(c[0], c[1]);
      assertTrue(local.contains(c[2]), local.toString());
    }
  }

  @Test
  void revealOnASealedSecretAndEditOnAnAppKeyAreRefusedBeforeDeploy() throws Exception {
    // An app key's Secret is sealed: nobody can ever see its value.
    for (String level : List.of("REVEAL", "EDIT")) {
      Files.writeString(dir.resolve("autessa.yaml"), doc("siteKey", level).toString());
      AutessaCommands commands = AutessaCommands.builder().projectDir(dir).output(s -> {}).build();
      ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> commands.beforeDeploy(null, null));
      assertTrue(e.problems().contains(APP_KEY_LEVELS), e.problems().toString());
    }
  }

  @Test
  void useToRevealWidens() {
    assertTrue(DiffPrinter.widens(change("USE", "REVEAL")));
    assertFalse(DiffPrinter.widens(change("REVEAL", "USE")));
  }

  private static Change change(String before, String after) {
    Change c = new Change();
    PermissionDelta p = new PermissionDelta();
    p.setBefore(before);
    p.setAfter(after);
    c.setPermission(p);
    return c;
  }
}
