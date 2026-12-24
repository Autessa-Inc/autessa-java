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

import com.autessa.cdk.Table.MaskStrategy;
import com.autessa.cdk.Table.Operation;
import com.autessa.cdk.Table.Visibility;
import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.ManifestValidator;
import com.autessa.core.Json;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Row-level security with column rules and write checks, and the roles and grants they go with. */
class PermissionsTest {

  @TempDir Path dir;

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  private static JsonNode json(String text) throws Exception {
    return Json.newMapper().readTree(text);
  }

  private static Table staff(Project p) {
    return p.table("Staff").column("ownerEmail", ColumnType.SHORT_TEXT).column("salary", ColumnType.INTEGER)
        .column("ssn", ColumnType.SHORT_TEXT).column("status", ColumnType.SHORT_TEXT);
  }

  @Test
  void rowLevelSecurityWritesColumnRulesAndWriteChecks() throws Exception {
    Project p = Project.create("hr");
    Role readers = p.role("Readers").permissions("STAFF_READ");
    Role editors = p.role("Editors");
    Role managers = p.role("Managers");
    Map<String, Object> own = Map.of("column", "ownerEmail", "equals", "{{principal.email}}");
    staff(p)
        .rowLevelSecurity("read", List.of(Operation.READ), own,
            r -> r.hide("salary").mask("ssn", MaskStrategy.LAST_FOUR), readers)
        .rowLevelSecurity("edit", List.of(Operation.READ, Operation.WRITE), own, r -> r.readOnly("status", "created_at"),
            editors)
        .rowLevelSecurity("approve", List.of(Operation.READ, Operation.WRITE), Map.of(),
            r -> r.writePredicate(Map.of("column", "status", "equals", "PENDING"))
                .columnRule("salary", Visibility.VISIBLE, null, true), managers);
    JsonNode rls = manifest(p).at("/permissions/rowLevelSecurity");
    assertEquals(json("""
        {"table":"Staff","role":"Readers","rowPredicate":{"column":"ownerEmail","equals":"{{principal.email}}"},
         "columnRules":[{"columnName":"salary","visibility":"HIDDEN"},
                        {"columnName":"ssn","visibility":"MASKED","maskStrategy":"LAST_FOUR"}]}"""), rls.get(0));
    assertFalse(rls.get(0).has("writeCheck"), "read-only leaves writeCheck out, as the other SDKs do");
    assertEquals(json("""
        [{"columnName":"status","writable":false},{"columnName":"created_at","writable":false}]"""),
        rls.at("/1/columnRules"));
    assertEquals("SAME_AS_READ", rls.at("/1/writeCheck").asText());
    assertEquals("CUSTOM", rls.at("/2/writeCheck").asText());
    assertEquals("PENDING", rls.at("/2/writePredicate/equals").asText());
    assertEquals(json("[{\"columnName\":\"salary\",\"visibility\":\"VISIBLE\",\"writable\":true}]"), rls.at("/2/columnRules"));
  }

  @Test
  void rowLevelSecurityRefusals() {
    Project p = Project.create("hr");
    Role r = p.role("R");
    Table t = staff(p);
    assertThrows(IllegalArgumentException.class,
        () -> t.rowLevelSecurity("none", List.of(Operation.READ), Map.of()));
    assertThrows(IllegalArgumentException.class, () -> t.rowLevelSecurity("readOnlyCustom", List.of(Operation.READ),
        Map.of(), x -> x.writePredicate(Map.of()), r));
    t.rowLevelSecurity("one", List.of(Operation.READ), Map.of(), r);
    assertThrows(IllegalArgumentException.class, () -> t.rowLevelSecurity("two", List.of(Operation.READ), Map.of(), r));
    Project q = Project.create("hr");
    staff(q).rowLevelSecurity("typo", List.of(Operation.READ), Map.of(), x -> x.hide("salry"), q.role("R"));
    assertThrows(IllegalArgumentException.class, q::toManifest);
  }

  @Test
  void rolesTakeADescriptionAndAssignments() throws Exception {
    Project p = Project.create("hr").tags("people", "internal");
    Variable owner = p.variable("ownerEmail");
    Table t = staff(p);
    p.role("Reviewers").name("Reviewers").description("Reads every record").permissions("STAFF_READ")
        .assignCompanyRole("Support team").assignGroup("Reviewers").assignMember(owner).assignCompany();
    p.grant("Everyone").company().on(t).level(Grant.Level.VIEW);
    JsonNode m = manifest(p);
    assertEquals(json("""
        {"logicalId":"Reviewers","name":"Reviewers","description":"Reads every record",
         "assignments":[{"type":"ROLE","name":"Support team"},{"type":"TEAM","name":"Reviewers"},
                        {"type":"USER","email":"{{ownerEmail}}"},{"type":"COMPANY"}],
         "permissions":["STAFF_READ"]}"""), m.at("/permissions/roles/0"));
    assertEquals(json("{\"resource\":\"Staff\",\"principal\":{\"type\":\"COMPANY\"},\"level\":\"VIEW\"}"),
        m.at("/permissions/grants/0"));
    assertEquals(json("[\"people\",\"internal\"]"), m.at("/metadata/tags"));
  }
}
