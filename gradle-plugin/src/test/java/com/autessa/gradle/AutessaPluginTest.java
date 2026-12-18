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

package com.autessa.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.testing.MockAutessaServer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AutessaPluginTest {

  @TempDir Path dir;

  private Project project() throws Exception {
    Files.createDirectories(dir.resolve("tools"));
    Files.writeString(dir.resolve("tools/hello.as"), "function main(i) { return {}; }\n");
    Files.writeString(
        dir.resolve("autessa.yaml"),
        "metadata: { name: demo }\nresources:\n  tools:\n    - { logicalId: hello, source: tools/hello.as }\n");
    Files.writeString(dir.resolve("autessa.stages.yaml"), "stages:\n  - name: dev\n    tenant: tenantDev1\n    deployKeyEnv: DK_DEV\n");
    Project p = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
    p.getPlugins().apply("com.autessa.cdk");
    return p;
  }

  @Test
  void registersEveryTask() throws Exception {
    Project p = project();
    for (String t : new String[] {"autessaBuild", "autessaDiff", "autessaDeploy", "autessaPull", "autessaRollback", "autessaDeployments", "autessaPublish"}) {
      AutessaTask task = (AutessaTask) p.getTasks().getByName(t);
      assertNotNull(task);
      assertEquals("autessa", task.getGroup());
    }
    assertEquals(20, ((AutessaTask) p.getTasks().getByName("autessaDeployments")).getLimit().get());
  }

  @Test
  void buildAndDiffRun() throws Exception {
    Project p = project();
    ((AutessaTask) p.getTasks().getByName("autessaBuild")).run();
    assertTrue(Files.isRegularFile(dir.resolve(".autessa/manifest.json")));

    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
      server.onJson(
          "POST",
          "/clients/deploy/preview",
          "{\"changes\":[{\"logicalId\":\"hello\",\"kind\":\"tool\",\"action\":\"CREATE\"}]}");
      AutessaTask diff = (AutessaTask) p.getTasks().getByName("autessaDiff");
      diff.getStage().set("dev");
      diff.getBaseUrl().set(server.baseUrl());
      diff.getExtraEnvironment().set(Map.of("DK_DEV", "dk:secret"));
      diff.run();
      assertEquals("dk:secret", server.last().header("Authorization"));
      assertEquals("dev", server.last().json().get("stage").asText());
    }
  }

  @Test
  void deployNeedsAllowPurchaseForCostBearingChanges() throws Exception {
    Project p = project();
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
      server.onJson(
          "POST",
          "/clients/deploy/preview",
          "{\"changes\":[{\"logicalId\":\"line\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\",\"costBearing\":true,"
              + "\"note\":\"WILL PURCHASE a number in area code 206\"}]}");
      server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"d1\",\"status\":\"RUNNING\"}");
      server.onJson("GET", "/clients/deploy/deployments/d1", "{\"deploymentId\":\"d1\",\"status\":\"SUCCEEDED\"}");
      AutessaTask deploy = (AutessaTask) p.getTasks().getByName("autessaDeploy");
      deploy.getStage().set("dev");
      deploy.getBaseUrl().set(server.baseUrl());
      deploy.getExtraEnvironment().set(Map.of("DK_DEV", "dk:secret"));
      assertEquals(false, deploy.getAllowPurchase().get());
      GradleException e = assertThrows(GradleException.class, deploy::run);
      assertTrue(e.getMessage().startsWith("Refused: a change costs money"), e.getMessage());
      assertTrue(e.getMessage().contains("rerun with -Pautessa.allowPurchase=true"), e.getMessage());
      assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty());
      deploy.getAllowPurchase().set(true);
      deploy.run();
      assertEquals(1, server.requests("POST", "/clients/deploy/apply").size());
    }
  }

  @Test
  void widenRefusalNamesTheGradleFlag() throws Exception {
    Project p = project();
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("GET", "/clients/deploy/files/missing", "{\"missing\":[]}");
      server.onJson(
          "POST",
          "/clients/deploy/preview",
          "{\"changes\":[{\"logicalId\":\"g\",\"kind\":\"grant\",\"action\":\"CREATE\",\"permission\":{\"after\":\"ADMIN\",\"widens\":true}}]}");
      AutessaTask deploy = (AutessaTask) p.getTasks().getByName("autessaDeploy");
      deploy.getStage().set("dev");
      deploy.getBaseUrl().set(server.baseUrl());
      deploy.getExtraEnvironment().set(Map.of("DK_DEV", "dk:secret"));
      GradleException e = assertThrows(GradleException.class, deploy::run);
      assertTrue(e.getMessage().startsWith("Refused: a change widens access"), e.getMessage());
      assertTrue(e.getMessage().contains("rerun with -Pautessa.allowWiden=true"), e.getMessage());
    }
  }

  @Test
  void publishSendsTheListingWithTheStageKey() throws Exception {
    Project p = project();
    Files.writeString(dir.resolve("autessa.listing.yaml"), "slug: demo-tool\nname: Demo\n");
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/deploy/marketplace/publish", "{\"slug\":\"demo-tool\",\"version\":\"2.0.0\",\"created\":true}");
      AutessaTask publish = (AutessaTask) p.getTasks().getByName("autessaPublish");
      publish.getStage().set("dev");
      publish.getBaseUrl().set(server.baseUrl());
      publish.getExtraEnvironment().set(Map.of("DK_DEV", "dk:secret"));
      publish.getListingVersion().set("2.0.0");
      publish.getRelease().set("review");
      publish.getNotes().set("New listing");
      publish.run();
      assertEquals("dk:secret", server.last().header("Authorization"));
      assertEquals("dev", server.last().json().get("stage").asText());
      assertEquals("demo-tool", server.last().json().get("slug").asText());
      assertEquals("2.0.0", server.last().json().get("version").asText());
      assertEquals("REVIEW", server.last().json().get("release").asText());
      assertEquals("New listing", server.last().json().get("submissionNotes").asText());
      publish.getListingVersion().set("two");
      GradleException e = assertThrows(GradleException.class, publish::run);
      assertTrue(e.getMessage().contains("version must look like 1.2.0"), e.getMessage());
    }
  }

  @Test
  void missingStageIsAClearBuildFailure() throws Exception {
    AutessaTask deploy = (AutessaTask) project().getTasks().getByName("autessaDeploy");
    GradleException e = assertThrows(GradleException.class, deploy::run);
    assertTrue(e.getMessage().contains("autessa.stage"));
  }

  @Test
  void initWritesAGradleProjectAndChatNeverFallsBackToStubs() throws Exception {
    Project p = project();
    AutessaTask init = (AutessaTask) p.getTasks().getByName("autessaInit");
    assertEquals("agent", init.getTemplate().get());
    init.getProjectName().set("order-helper");
    init.run();
    assertTrue(Files.isRegularFile(dir.resolve("order-helper/build.gradle.kts")));
    assertTrue(Files.isRegularFile(dir.resolve("order-helper/tests/agent.test.yaml")));
    GradleException again = assertThrows(GradleException.class, init::run);
    assertTrue(again.getMessage().contains("Not overwriting"), again.getMessage());

    AutessaTask chat = (AutessaTask) p.getTasks().getByName("autessaChat");
    assertEquals("autessa", chat.getModels().get());
    chat.getAgent().set("nobody");
    GradleException e = assertThrows(GradleException.class, chat::run);
    assertTrue(e.getMessage().contains("No agent nobody"), e.getMessage());
  }
}
