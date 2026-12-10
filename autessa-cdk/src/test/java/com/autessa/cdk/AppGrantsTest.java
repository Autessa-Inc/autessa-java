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

import com.autessa.cdk.build.ManifestValidationException;
import com.autessa.cdk.build.ManifestBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AppGrantsTest {

  @TempDir Path dir;

  @org.junit.jupiter.api.BeforeEach
  void tool() throws Exception {
    java.nio.file.Files.createDirectories(dir.resolve("tools"));
    java.nio.file.Files.writeString(dir.resolve("tools/lookup.as"), "response.setResponse('{}');");
  }

  private static Project project(String mode) {
    Project p = Project.create("portal");
    Table orders = p.table("Orders").column("orderId", ColumnType.SHORT_TEXT);
    Tool lookup = p.tool("lookup").source("tools/lookup.as");
    Agent helper = p.agent("Helper").instructions("Help.");
    Agent other = p.agent("Other").instructions("Other.");
    p.app("portal").auth(mode.equals("COMPANY_MEMBERS") ? Map.of("mode", mode) : Map.of("mode", mode, "publicSlug", "orders"))
        .agents(other) // a dependency, not a grant
        .grants(g -> g.tools(lookup).agents(helper).table(orders, "read", "WRITE"));
    return p;
  }

  @Test
  void buildWritesGrantsWithLogicalIds() {
    JsonNode app = new ManifestBuilder(dir).build(project("PUBLIC")).manifest().at("/apps/0");
    JsonNode g = app.get("grants");
    assertEquals("lookup", g.at("/tools/0").asText());
    assertEquals(1, g.get("agents").size(), "app.agents(...) is not a grant");
    assertEquals("Helper", g.at("/agents/0").asText());
    assertEquals("Orders", g.at("/tables/0/table").asText());
    assertEquals("[\"READ\",\"WRITE\"]", g.at("/tables/0/operations").toString());
    assertFalse(g.has("managers"));
  }

  @Test
  void noGrantsMeansNoField() {
    Project p = Project.create("x");
    p.app("portal").auth(Map.of("mode", "PUBLIC", "publicSlug", "x"));
    assertFalse(new ManifestBuilder(dir).build(p).manifest().at("/apps/0").has("grants"));
  }

  @Test
  void grantsOnACompanyMembersAppAreRefused() {
    ManifestValidationException e =
        assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(project("COMPANY_MEMBERS")));
    assertTrue(String.join(" | ", e.problems()).contains("COMPANY_MEMBERS"), String.join(" | ", e.problems()));
  }

  @Test
  void unknownNamesAreRefused() throws Exception {
    ObjectNode doc = (ObjectNode) new ObjectMapper().readTree(
        "{\"resources\":{\"tables\":[{\"logicalId\":\"Orders\",\"schema\":{\"tableName\":\"Orders\",\"columnDefinitions\":[]}}]},"
            + "\"apps\":[{\"logicalId\":\"portal\",\"name\":\"portal\",\"auth\":{\"mode\":\"PUBLIC\",\"publicSlug\":\"p\"},"
            + "\"grants\":{\"tools\":[\"nope\"],\"managers\":[\"Boss\"],\"tables\":[{\"table\":\"Orderz\",\"operations\":[\"READ\"]}]}}]}");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(doc));
    assertTrue(String.join(" | ", e.problems()).contains("tool \"nope\""), String.join(" | ", e.problems()));
    assertTrue(String.join(" | ", e.problems()).contains("manager \"Boss\""), String.join(" | ", e.problems()));
    assertTrue(String.join(" | ", e.problems()).contains("table \"Orderz\""), String.join(" | ", e.problems()));
  }

  @Test
  void badOperationsAreRefused() {
    Project p = Project.create("x");
    Table t = p.table("T");
    assertThrows(IllegalArgumentException.class, () -> p.app("a").grants(g -> g.table(t, "UPSERT")));
    assertThrows(IllegalArgumentException.class, () -> p.app("b").grants(g -> g.table(t)));
  }
}
