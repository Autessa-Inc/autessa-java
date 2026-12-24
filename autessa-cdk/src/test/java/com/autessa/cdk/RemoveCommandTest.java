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

import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.DeployTarget;
import com.autessa.cdk.deploy.RemovalPreview;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.generated.model.DeploymentResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.StringReader;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Removing a whole project from a stage: preview, typed confirmation, then the removal by the preview's fingerprint. */
class RemoveCommandTest {

  private static final String FINGERPRINT = "0123456789abcdef".repeat(4);
  private static final String PREVIEW =
      "{\"project\":\"support-desk\",\"stage\":\"dev\",\"fingerprint\":\"" + FINGERPRINT + "\",\"deletesData\":true,"
          + "\"steps\":[{\"kind\":\"tables\",\"logicalId\":\"tickets\",\"action\":\"REMOVE\",\"rows\":42,\"destructive\":true},"
          + "{\"kind\":\"tools\",\"logicalId\":\"triage\",\"action\":\"REMOVE\"},"
          + "{\"kind\":\"agents\",\"logicalId\":\"legacy\",\"action\":\"RELEASE\",\"note\":\"adopted, so it stays\"}],"
          + "\"warnings\":[\"Deploy keys stay; add revokeDeployKeys to revoke them.\"]}";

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
    return AutessaCommands.builder()
        .projectDir(dir)
        .projectClass(SampleProject.class.getName())
        .classLoader(getClass().getClassLoader())
        .environment(Map.of("AUTESSA_DEPLOY_KEY_DEV", "dk_dev:secret")::get)
        .output(out::add)
        .pollInterval(Duration.ofSeconds(1))
        .clientFactory((DeployTarget t) -> server.clientBuilder().apiKey(t.deployKey()).build())
        .build();
  }

  private static BufferedReader typed(String text) {
    return new BufferedReader(new StringReader(text));
  }

  @Test
  void previewsThenRemovesWhenTheNameIsTyped() {
    server.onJson("POST", "/clients/deploy/remove/preview", PREVIEW);
    server.onJson("POST", "/clients/deploy/remove", "{\"deploymentId\":\"rm_1\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/rm_1", "{\"deploymentId\":\"rm_1\",\"status\":\"SUCCEEDED\"}");

    List<DeploymentResponse> done = commands().remove("dev", null, false, true, typed("support-desk\n"));
    assertEquals(DeploymentResponse.StatusEnum.SUCCEEDED, done.get(0).getStatus());

    JsonNode preview = server.requests("POST", "/clients/deploy/remove/preview").get(0).json();
    assertEquals("support-desk", preview.get("project").asText());
    assertEquals("dev", preview.get("stage").asText());
    assertFalse(preview.has("revokeDeployKeys"));
    JsonNode remove = server.requests("POST", "/clients/deploy/remove").get(0).json();
    assertEquals("support-desk", remove.get("confirm").asText());
    assertEquals(FINGERPRINT, remove.get("fingerprint").asText());

    String printed = String.join("\n", out);
    assertTrue(printed.contains("tickets") && printed.contains("42 rows") && printed.contains("DELETES DATA"), printed);
    assertTrue(printed.contains("1 of them DELETES DATA"), printed);
    assertTrue(printed.contains("RELEASE") && printed.contains("adopted, so it stays"), printed);
    assertTrue(printed.contains("note: Deploy keys stay"), printed);
    assertTrue(printed.contains("Type the project's name (support-desk)"), printed);
    assertTrue(printed.contains("Removal rm_1 on dev"), printed);
  }

  @Test
  void aWrongNameRemovesNothing() {
    server.onJson("POST", "/clients/deploy/remove/preview", PREVIEW);
    var e = assertThrows(IllegalStateException.class, () -> commands().remove("dev", null, false, true, typed("support\n")));
    assertTrue(e.getMessage().contains("doesn't match"), e.getMessage());
    assertThrows(IllegalStateException.class, () -> commands().remove("dev", null, false, true, typed("")));
    var flag = assertThrows(IllegalStateException.class, () -> commands().remove("dev", "other", false, true, null));
    assertTrue(flag.getMessage().contains("the project is \"support-desk\""), flag.getMessage());
    assertTrue(server.requests("POST", "/clients/deploy/remove").isEmpty(), "nothing was removed");
  }

  @Test
  void confirmForPipelinesAndRevokingKeys() {
    server.onJson("POST", "/clients/deploy/remove/preview", PREVIEW);
    server.onJson("POST", "/clients/deploy/remove", "{\"deploymentId\":\"rm_2\",\"status\":\"RUNNING\"}");
    List<DeploymentResponse> started = commands().remove("dev", "support-desk", true, false, null);
    assertEquals("rm_2", started.get(0).getDeploymentId());
    assertTrue(server.requests("POST", "/clients/deploy/remove/preview").get(0).json().get("revokeDeployKeys").asBoolean());
    assertTrue(server.requests("POST", "/clients/deploy/remove").get(0).json().get("revokeDeployKeys").asBoolean());
    assertTrue(server.requests("GET", "/clients/deploy/deployments/rm_2").isEmpty(), "wait=false returns at once");
  }

  @Test
  void nothingToRemoveSendsNoRemoval() {
    server.onJson("POST", "/clients/deploy/remove/preview",
        "{\"project\":\"support-desk\",\"stage\":\"dev\",\"fingerprint\":\"" + FINGERPRINT + "\",\"nothingToRemove\":true,\"steps\":[]}");
    assertTrue(commands().remove("dev", "support-desk", false, true, null).isEmpty());
    assertTrue(server.requests("POST", "/clients/deploy/remove").isEmpty());
    assertTrue(String.join("\n", out).contains("Nothing to remove"), out.toString());
  }

  @Test
  void aFailedRemovalSaysToRunItAgain() {
    server.onJson("POST", "/clients/deploy/remove/preview", PREVIEW);
    server.onJson("POST", "/clients/deploy/remove", "{\"deploymentId\":\"rm_3\",\"status\":\"RUNNING\"}");
    server.onJson("GET", "/clients/deploy/deployments/rm_3", "{\"deploymentId\":\"rm_3\",\"status\":\"FAILED\",\"error\":\"busy\"}");
    var e = assertThrows(IllegalStateException.class, () -> commands().remove("dev", "support-desk", false, true, null));
    assertTrue(e.getMessage().contains("ended FAILED: busy") && e.getMessage().contains("Run remove again"), e.getMessage());
  }

  @Test
  void previewReadsEveryField() throws Exception {
    RemovalPreview p = RemovalPreview.from(new ObjectMapper().readTree(
        "{\"project\":\"x\",\"stage\":\"dev\",\"fingerprint\":\"f\",\"needsOperatorApproval\":true,"
            + "\"steps\":[{\"kind\":\"workQueues\",\"logicalId\":\"q\",\"action\":\"KEEP\",\"rows\":1}]}"));
    assertTrue(p.needsOperatorApproval());
    assertFalse(p.deletesData());
    assertEquals(1L, p.steps().get(0).rows());
    String printed = p.print("dev");
    assertTrue(printed.contains("1 row") && printed.contains("operator must approve"), printed);
    assertFalse(printed.contains("DELETES DATA"), printed);
  }
}
