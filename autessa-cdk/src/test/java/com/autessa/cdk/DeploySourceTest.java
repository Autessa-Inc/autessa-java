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

import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.DeployClient;
import com.autessa.cdk.deploy.DeploySource;
import com.autessa.cdk.deploy.DeployTarget;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DeploySourceTest {

  private static final Map<String, String> ACTION_ENV =
      Map.of(
          "GITHUB_ACTIONS", "true",
          "GITHUB_REPOSITORY", "acme/desk",
          "GITHUB_REF", "refs/heads/main",
          "GITHUB_SHA", "abc123",
          "GITHUB_ACTOR", "octo",
          "GITHUB_RUN_ID", "42",
          "GITHUB_SERVER_URL", "https://github.com/");

  @TempDir Path dir;

  @Test
  void cliByDefault() {
    Map<String, String> h = DeploySource.headers(null, Map.<String, String>of()::get);
    assertEquals(Map.of("X-Autessa-Deploy-Source", "CLI"), h);
  }

  @Test
  void githubActionWithContext() throws Exception {
    Map<String, String> h = DeploySource.headers(null, ACTION_ENV::get);
    assertEquals("GITHUB_ACTION", h.get("X-Autessa-Deploy-Source"));
    JsonNode ctx = new ObjectMapper().readTree(h.get("X-Autessa-Deploy-Context"));
    assertEquals("acme/desk", ctx.get("repo").asText());
    assertEquals("refs/heads/main", ctx.get("ref").asText());
    assertEquals("abc123", ctx.get("sha").asText());
    assertEquals("octo", ctx.get("actor").asText());
    assertEquals("https://github.com/acme/desk/actions/runs/42", ctx.get("runUrl").asText());
  }

  @Test
  void apiCallerSendsNoContextAndRunUrlNeedsHttps() {
    assertEquals(Map.of("X-Autessa-Deploy-Source", "API"), DeploySource.headers(DeploySource.API, ACTION_ENV::get));
    Map<String, String> env = new HashMap<>(ACTION_ENV);
    env.put("GITHUB_SERVER_URL", "http://evil.test");
    env.remove("GITHUB_REF");
    env.remove("GITHUB_SHA");
    env.remove("GITHUB_ACTOR");
    assertEquals("{\"repo\":\"acme/desk\"}", DeploySource.headers(null, env::get).get("X-Autessa-Deploy-Context"));
  }

  @Test
  void contextOmittedWhenEmptyOrTooLong() {
    assertNull(DeploySource.headers(null, Map.of("GITHUB_ACTIONS", "true")::get).get("X-Autessa-Deploy-Context"));
    Map<String, String> env = new HashMap<>(ACTION_ENV);
    env.put("GITHUB_REF", "r".repeat(2100));
    Map<String, String> h = DeploySource.headers(null, env::get);
    assertEquals("GITHUB_ACTION", h.get("X-Autessa-Deploy-Source"));
    assertFalse(h.containsKey("X-Autessa-Deploy-Context"));
  }

  @Test
  void applyAndRollbackCarryTheHeaders() {
    TestProjects.copySample(dir);
    Map<String, String> env = new HashMap<>(ACTION_ENV);
    env.put("AUTESSA_DEPLOY_KEY_DEV", "dk_dev:secret");
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("GET", "/clients/deploy/files/missing", req -> Response.ok("{\"missing\":[]}"));
      server.onJson("POST", "/clients/deploy/preview", "{\"changes\":[{\"logicalId\":\"tickets\",\"kind\":\"table\",\"action\":\"CREATE\"}]}");
      server.onJson("POST", "/clients/deploy/apply", "{\"deploymentId\":\"dep_1\",\"status\":\"RUNNING\"}");
      server.onJson("GET", "/clients/deploy/deployments/dep_1", "{\"deploymentId\":\"dep_1\",\"status\":\"SUCCEEDED\"}");
      server.onJson("POST", "/clients/deploy/rollback", "{\"deploymentId\":\"dep_r\",\"status\":\"RUNNING\"}");
      AutessaCommands cmd =
          AutessaCommands.builder()
              .projectDir(dir)
              .projectClass(SampleProject.class.getName())
              .classLoader(getClass().getClassLoader())
              .environment(env::get)
              .output(s -> {})
              .pollInterval(Duration.ofSeconds(1))
              .clientFactory((DeployTarget t) -> server.clientBuilder().apiKey(t.deployKey()).build())
              .build();
      cmd.deploy("dev", false, true, true);
      cmd.rollback("dev", null);
      for (RecordedRequest r : new RecordedRequest[] {
        server.requests("POST", "/clients/deploy/apply").get(0), server.requests("POST", "/clients/deploy/rollback").get(0)
      }) {
        assertEquals("GITHUB_ACTION", r.header("X-Autessa-Deploy-Source"));
        assertEquals(DeploySource.headers(null, ACTION_ENV::get).get("X-Autessa-Deploy-Context"), r.header("X-Autessa-Deploy-Context"));
      }
      assertNull(server.requests("POST", "/clients/deploy/preview").get(0).header("X-Autessa-Deploy-Source"), "only apply and rollback");
      for (RecordedRequest r : server.requests()) {
        assertEquals("tenantDev1", r.header(DeployClient.TENANT_HEADER), "every deploy request names the stage's tenant");
      }

      new DeployClient(server.client(), DeploySource.API).rollback("dev", null);
      assertEquals("API", server.last().header("X-Autessa-Deploy-Source"));
      assertNull(server.last().header("X-Autessa-Deploy-Context"));
    }
  }

  @Test
  void aKeyForAnotherTenantIsRefusedAndTheReasonShown() {
    TestProjects.copySample(dir);
    String refusal = "This deploy key belongs to a different company, not tenantDev1 (the tenant this stage names). "
        + "Nothing was changed.";
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("GET", "/clients/deploy/files/missing", req -> Response.json(403, "{\"errors\":[\"" + refusal + "\"]}"));
      server.on("POST", "/clients/deploy/preview", req -> Response.json(403, "{\"errors\":[\"" + refusal + "\"]}"));
      AutessaCommands cmd =
          AutessaCommands.builder()
              .projectDir(dir)
              .projectClass(SampleProject.class.getName())
              .classLoader(getClass().getClassLoader())
              .environment(Map.of("AUTESSA_DEPLOY_KEY_DEV", "dk_other:secret")::get)
              .output(s -> {})
              .clientFactory((DeployTarget t) -> server.clientBuilder().apiKey(t.deployKey()).build())
              .build();
      RuntimeException e = assertThrows(RuntimeException.class, () -> cmd.diff("dev", false, false));
      assertTrue(e.getMessage().contains(refusal), e.getMessage());
      assertTrue(server.requests("POST", "/clients/deploy/apply").isEmpty());
    }
  }
}
