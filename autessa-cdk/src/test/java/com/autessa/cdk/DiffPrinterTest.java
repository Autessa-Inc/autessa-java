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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.Json;
import com.autessa.cdk.deploy.DeployClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.autessa.generated.model.PreviewResponse;
import com.autessa.cdk.deploy.DiffPrinter;
import org.junit.jupiter.api.Test;

class DiffPrinterTest {

  private static PreviewResponse preview(String json) throws Exception {
    return Json.newMapper().readValue(json, PreviewResponse.class);
  }

  @Test
  void printsChangesAndMarksWidens() throws Exception {
    PreviewResponse p =
        preview(
            "{\"changes\":["
                + "{\"logicalId\":\"tickets\",\"kind\":\"table\",\"action\":\"CREATE\"},"
                + "{\"logicalId\":\"triage\",\"kind\":\"tool\",\"action\":\"UPDATE\",\"fields\":[\"source\",\"inputSchema\"]},"
                + "{\"logicalId\":\"old-bot\",\"kind\":\"agent\",\"action\":\"DELETE\"},"
                + "{\"logicalId\":\"support\",\"kind\":\"agent\",\"action\":\"NOOP\"},"
                + "{\"logicalId\":\"agents-use\",\"kind\":\"grant\",\"action\":\"UPDATE\","
                + "\"permission\":{\"before\":\"VIEW\",\"after\":\"ADMIN\",\"widens\":true}},"
                + "{\"logicalId\":\"narrowed\",\"kind\":\"grant\",\"action\":\"UPDATE\","
                + "\"permission\":{\"before\":\"EDIT\",\"after\":\"VIEW\",\"widens\":false}}],"
                + "\"warnings\":[\"Secret CRM_API_TOKEN is not set in this tenant\"],"
                + "\"driftedPermissions\":[{\"logicalId\":\"tickets\",\"subject\":\"USER:ana@example.com\","
                + "\"level\":\"EDIT\",\"resolution\":\"REPORT\"}],\"widens\":true}");
    String out = DiffPrinter.print("dev", p);
    assertTrue(out.startsWith("Stage dev: 1 to create, 3 to update, 1 to delete, 1 unchanged\n"), out);
    assertTrue(out.contains("  + table            tickets"), out);
    assertTrue(out.contains("  ~ tool             triage                 source, inputSchema"), out);
    assertTrue(out.contains("  - agent            old-bot"), out);
    assertFalse(out.contains("support "), "NOOP lines are hidden");
    assertTrue(out.contains("agents-use             level VIEW -> ADMIN   WIDENS"), out);
    assertTrue(out.contains("narrowed               level EDIT -> VIEW\n"), out);
    assertTrue(out.contains("1 change widens access (marked WIDENS)"), out);
    assertTrue(out.contains("  ! Secret CRM_API_TOKEN is not set"), out);
    assertTrue(out.contains("(drift):\n  ! tickets                USER:ana@example.com level EDIT (REPORT)"), out);
    DiffPrinter.Summary s = DiffPrinter.summarize(p);
    assertEquals(new DiffPrinter.Summary(1, 3, 1, 1, 1, 1), s);
  }

  @Test
  void namesWhatStaysWithoutPrune() throws Exception {
    String out = DiffPrinter.print("dev", preview("{\"changes\":["
        + "{\"logicalId\":\"ShopBot\",\"kind\":\"externalAgents\",\"action\":\"NOOP\","
        + "\"note\":\"Removed from the project; kept because prune is off.\"},"
        + "{\"logicalId\":\"Faq\",\"kind\":\"tables\",\"action\":\"NOOP\"}]}"));
    assertTrue(out.contains("only when prune is set:\n  - externalAgents ShopBot\n"), out);
    assertFalse(out.contains("Faq"), out);
    assertFalse(DiffPrinter.print("dev", preview("{\"changes\":[]}")).contains("prune"));
  }

  @Test
  void computesWidensWhenTheServerLeavesItOut() throws Exception {
    PreviewResponse p =
        preview(
            "{\"changes\":["
                + "{\"logicalId\":\"g1\",\"kind\":\"grant\",\"action\":\"UPDATE\",\"permission\":{\"before\":\"USE\",\"after\":\"EDIT\"}},"
                + "{\"logicalId\":\"g2\",\"kind\":\"grant\",\"action\":\"CREATE\",\"permission\":{\"after\":\"VIEW\"}},"
                + "{\"logicalId\":\"g3\",\"kind\":\"grant\",\"action\":\"DELETE\",\"permission\":{\"before\":\"VIEW\"}}]}");
    String out = DiffPrinter.print("prod", p);
    assertTrue(out.contains("g1                     level USE -> EDIT   WIDENS"), out);
    assertTrue(out.contains("g2                     level none -> VIEW   WIDENS"), out);
    assertTrue(out.contains("g3                     level VIEW -> none\n"), out);
    assertTrue(out.contains("2 changes widen access"), out);
  }

  @Test
  void readsTheOlderObjectShape() throws Exception {
    JsonNode raw =
        Json.newMapper()
            .readTree(
                "{\"changes\":[{\"logicalId\":\"g\",\"kind\":\"Grant\",\"action\":\"CREATE\","
                    + "\"permission\":{\"before\":null,\"after\":{\"principal\":\"ROLE:Support\",\"level\":\"USE\"},\"widens\":true}}]}");
    PreviewResponse p = Json.newMapper().convertValue(DeployClient.normalizePermissions(raw), PreviewResponse.class);
    String out = DiffPrinter.print("dev", p);
    assertTrue(out.contains("ROLE:Support level none -> USE   WIDENS"), out);
  }

  @Test
  void aPermissionLeftAsItIsIsNoAccessChange() throws Exception {
    // A role kept because prune is off: NOOP, with the same permissions before and after.
    JsonNode raw = Json.newMapper().readTree("{\"changes\":["
        + "{\"logicalId\":\"OldRole\",\"kind\":\"Role\",\"action\":\"NOOP\",\"permission\":{\"subject\":\"ROLE Old\","
        + "\"before\":{\"permissions\":[\"A\",\"B\"]},\"after\":{\"permissions\":[\"B\",\"A\"]}}},"
        + "{\"logicalId\":\"KeptGrant\",\"kind\":\"Grant\",\"action\":\"UPDATE\",\"fields\":[\"note\"],"
        + "\"permission\":{\"before\":\"USE\",\"after\":\"USE\"}},"
        + "{\"logicalId\":\"Faq\",\"kind\":\"Table\",\"action\":\"NOOP\"}]}");
    PreviewResponse p = Json.newMapper().convertValue(DeployClient.normalizePermissions(raw), PreviewResponse.class);
    assertFalse(DiffPrinter.changesAccess(p.getChanges().get(0)));
    assertFalse(DiffPrinter.changesAccess(p.getChanges().get(1)));
    String out = DiffPrinter.print("dev", p);
    assertFalse(out.contains("OldRole"), out);
    assertFalse(out.contains("USE -> USE"), out);
    assertTrue(out.contains("KeptGrant              note"), out);
    assertFalse(out.contains("widen"), out);
    assertEquals(0, DiffPrinter.summarize(p).widens());
  }

  @Test
  void aRoleThatGainsAPermissionWidens() throws Exception {
    JsonNode raw = Json.newMapper().readTree("{\"changes\":["
        + "{\"logicalId\":\"Agents\",\"kind\":\"Role\",\"action\":\"UPDATE\",\"permission\":{\"subject\":\"ROLE Agents\","
        + "\"before\":{\"permissions\":[\"A\"]},\"after\":{\"permissions\":[\"A\",\"B\"]}}}]}");
    PreviewResponse p = Json.newMapper().convertValue(DeployClient.normalizePermissions(raw), PreviewResponse.class);
    assertTrue(DiffPrinter.changesAccess(p.getChanges().get(0)));
    String out = DiffPrinter.print("dev", p);
    assertTrue(out.contains("ROLE Agents permissions A -> permissions A, B   WIDENS"), out);
    assertEquals(1, DiffPrinter.summarize(p).widens());
  }

  @Test
  void marksCostBearingChangesWillPurchase() throws Exception {
    PreviewResponse p =
        preview(
            "{\"changes\":["
                + "{\"logicalId\":\"main-line\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\",\"costBearing\":true,"
                + "\"fields\":[\"number\"],\"note\":\"WILL PURCHASE a number in area code 206\"},"
                + "{\"logicalId\":\"second\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\",\"costBearing\":true},"
                + "{\"logicalId\":\"bound\",\"kind\":\"phoneNumber\",\"action\":\"CREATE\",\"note\":\"binds +12065550100\"}],"
                + "\"costBearing\":true}");
    String out = DiffPrinter.print("dev", p);
    assertTrue(out.startsWith("!! WILL PURCHASE: this deploy would buy 2 phone numbers (costs money) on dev !!\n"), out);
    assertTrue(out.contains("  + phoneNumber      main-line              WILL PURCHASE a number in area code 206\n"), out);
    assertTrue(out.contains("  + phoneNumber      second                 WILL PURCHASE\n"), out);
    assertTrue(out.contains("  + phoneNumber      bound                  binds +12065550100\n"), out);
    assertTrue(out.contains("2 changes WILL PURCHASE (costs money). deploy refuses them unless allowPurchase"), out);
    assertEquals(2, DiffPrinter.summarize(p).purchases());
    assertEquals(0, DiffPrinter.summarize(preview("{\"changes\":[]}")).purchases());
    assertEquals(1, DiffPrinter.summarize(preview("{\"changes\":[],\"costBearing\":true}")).purchases());
  }

  @Test
  void marksAdoptAndDeletesData() throws Exception {
    PreviewResponse p =
        preview(
            "{\"adopts\":true,\"destructive\":true,\"changes\":["
                + "{\"logicalId\":\"orders\",\"kind\":\"tables\",\"action\":\"CREATE\",\"adopted\":true,"
                + "\"fields\":[\"ADOPT existing resource\"],\"note\":\"Already in this tenant under this name.\"},"
                + "{\"logicalId\":\"notes\",\"kind\":\"tables\",\"action\":\"UPDATE\",\"destructive\":true,"
                + "\"fields\":[\"-column old (deletes its data)\",\"+column fresh\"]}]}");
    String out = DiffPrinter.print("dev", p);
    assertTrue(out.contains("orders                 Already in this tenant under this name.   ADOPT\n"), out);
    assertTrue(out.contains("notes                  -column old (deletes its data), +column fresh   DELETES DATA\n"), out);
    assertFalse(out.contains("ADOPT existing resource"), out);
    assertTrue(out.contains("1 change takes over an existing resource (marked ADOPT)"), out);
    assertTrue(out.contains("unless adopt is set"), out);
    assertTrue(out.contains("1 change deletes columns and their data (marked DELETES DATA)"), out);
    assertTrue(out.contains("unless allowDestructive is set"), out);
    assertEquals(1, DiffPrinter.summarize(p).adopts());
    assertEquals(1, DiffPrinter.summarize(p).destructive());
    assertEquals(1, DiffPrinter.summarize(preview("{\"changes\":[],\"adopts\":true}")).adopts());
    assertEquals(1, DiffPrinter.summarize(preview("{\"changes\":[],\"destructive\":true}")).destructive());
    assertEquals(0, DiffPrinter.summarize(preview("{\"changes\":[]}")).adopts());
  }

  @Test
  void noChanges() throws Exception {
    String out = DiffPrinter.print("dev", preview("{\"changes\":[{\"logicalId\":\"a\",\"kind\":\"table\",\"action\":\"NOOP\"}]}"));
    assertEquals("Stage dev: no changes (1 unchanged)\n", out);
    assertFalse(DiffPrinter.summarize(preview("{}")).hasChanges());
  }
}
