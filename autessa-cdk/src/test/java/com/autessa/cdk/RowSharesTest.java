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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.Table.Operation;
import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.harness.Harness;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Row sharing: {@code rowShares} writes {@code schema.rowShares}, {@link Table#ROW_SHARED} limits a role to the rows
 * shared with each person, and the build warns about masked columns a role writes but reads masked. The same cases are
 * in the JavaScript and Python SDKs (row-shares.test.ts / test_row_shares.py).
 */
class RowSharesTest {

  @TempDir Path dir;

  @Test
  void writesRowSharesAndTheRowSharePredicate() {
    Project p = Project.create("rs");
    Role staff = p.role("Staff");
    p.table("Requests").column("request_id", ColumnType.SHORT_TEXT, c -> c.indexed()).column("title", ColumnType.SHORT_TEXT)
        .rowShares("app:request", "request_id")
        .rowLevelSecurity("shared", List.of(Operation.READ, Operation.WRITE), Table.ROW_SHARED, staff);
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertEquals("app:request", m.at("/resources/tables/0/schema/rowShares/group").asText());
    assertEquals("request_id", m.at("/resources/tables/0/schema/rowShares/groupColumn").asText());
    assertEquals("ROW_SHARE", m.at("/permissions/rowLevelSecurity/0/rowPredicate/kind").asText());
  }

  private static Table table() {
    return Project.create("x").table("T").column("k", ColumnType.SHORT_TEXT).column("secret", ColumnType.SHORT_TEXT, c -> c.masked())
        .column("n", ColumnType.FLOAT);
  }

  @Test
  void refusesABadSetting() {
    assertThrows(IllegalArgumentException.class, () -> table().rowShares("g", null));
    IllegalArgumentException bad = assertThrows(IllegalArgumentException.class, () -> table().rowShares("Bad Name", "k"));
    assertTrue(bad.getMessage().contains("must be 1-100"));
    for (String[] c : new String[][] {{"nope", "is not a column"}, {"n", "must be SHORT_TEXT"}, {"secret", "can't be masked"},
        {"k", "must be indexed"}}) {
      Project p = Project.create("x");
      p.table("T").column("k", ColumnType.SHORT_TEXT).column("secret", ColumnType.SHORT_TEXT, col -> col.masked())
          .column("n", ColumnType.FLOAT).rowShares("g", c[0]);
      Exception e = assertThrows(RuntimeException.class, () -> new ManifestBuilder(dir).build(p));
      assertTrue(String.valueOf(e.getMessage()).contains(c[1]), e.getMessage());
    }
  }

  @Test
  void rowSharedNeedsRowSharesOnTheTable() {
    Project p = Project.create("y");
    Role r = p.role("R");
    p.table("T").column("k", ColumnType.SHORT_TEXT).rowLevelSecurity("s", List.of(Operation.READ), Table.ROW_SHARED, r);
    Exception e = assertThrows(RuntimeException.class, () -> new ManifestBuilder(dir).build(p));
    assertTrue(String.valueOf(e.getMessage()).contains("needs rowShares"), e.getMessage());
  }

  private List<String> maskedWarnings(Consumer<Table.Policy> rules, String... permissions) {
    Project p = Project.create("m");
    Role r = p.role("Reviewer");
    if (permissions.length > 0) {
      r.permissions(permissions);
    }
    Table t = p.table("Docs").column("body", ColumnType.LONG_TEXT, c -> c.masked()).column("name", ColumnType.SHORT_TEXT);
    if (rules != null) {
      t.rowLevelSecurity("all", List.of(Operation.READ, Operation.WRITE), Map.of("column", "name", "operator", "IS_NOT_NULL"), rules, r);
    }
    return new ManifestBuilder(dir).build(p).warnings().stream().filter(w -> w.contains("masked column")).toList();
  }

  @Test
  void warnsWhenARoleWritesAMaskedColumnItReadsMasked() {
    List<String> w = maskedWarnings(x -> {});
    assertEquals(1, w.size());
    assertTrue(w.get(0).contains("Role Reviewer: ") && w.get(0).contains("\"body\" of table \"Docs\""), w.get(0));
    assertEquals(1, maskedWarnings(null, "DOCS_WRITE").size());
  }

  @Test
  void quietOnceEachMaskedColumnIsVisibleOrNotWritable() {
    assertEquals(List.of(), maskedWarnings(x -> x.columnRule("body", Table.Visibility.VISIBLE, null, null)));
    assertEquals(List.of(), maskedWarnings(x -> x.readOnly("body")));
    assertEquals(List.of(), maskedWarnings(null, "DOCS_READ"));
  }

  /** The local runner shares rows as the platform does (the same case as row-shares.test.ts and test_row_shares.py). */
  @Test
  void theLocalRunnerSharesRowsAsThePlatformDoes() throws IOException {
    Path fixture = Path.of("src/test/resources/row-shares");
    try (Stream<Path> walk = Files.walk(fixture)) {
      for (Path p : walk.toList()) {
        Path to = dir.resolve(fixture.relativize(p).toString());
        if (Files.isDirectory(p)) {
          Files.createDirectories(to);
        } else {
          Files.copy(p, to);
        }
      }
    }
    try (Harness h = Harness.of(AutessaCommands.builder().projectDir(dir).output(s -> {}).build().harnessInput(null))) {
      Map<String, Object> ana = Map.of("role", "Staff", "user", Map.of("id", "ana"));
      Map<String, Object> ben = Map.of("role", "Staff", "user", Map.of("id", "ben"), "teams", List.of("Legal"));
      Map<String, Object> officer = Map.of("role", "Officer", "user", Map.of("id", "olu"));
      assertTrue(h.run("Add", Map.of("key", "R1"), ana).json().path("ok").asBoolean());
      assertEquals(1, h.run("Mine", Map.of(), ana).json().path("n").asInt());
      assertEquals(0, h.run("Mine", Map.of(), ben).json().path("n").asInt());
      // Ben can't see it, so to him it doesn't exist.
      assertEquals(404, h.run("Share", Map.of("key", "R1", "role", "VIEWER", "team", "Legal"), ben).json().path("status").asInt());
      assertTrue(h.run("Share", Map.of("key", "R1", "role", "VIEWER", "team", "Legal"), ana).json().path("ok").asBoolean());
      assertEquals(1, h.run("Mine", Map.of(), ben).json().path("n").asInt());
      assertEquals(403, h.run("Share", Map.of("key", "R1", "role", "EDITOR", "team", "Legal"), ben).json().path("status").asInt());
      assertTrue(h.run("Share", Map.of("key", "R1", "role", "EDITOR", "team", "Legal"), officer).json().path("ok").asBoolean());
      // The first share listed is Ana's; Legal is also an editor now, so it can go.
      assertTrue(h.run("Unshare", Map.of("key", "R1"), ana).json().path("ok").asBoolean());
      assertEquals(0, h.run("Mine", Map.of(), ana).json().path("n").asInt());
      assertEquals(409, h.run("Unshare", Map.of("key", "R1"), officer).json().path("status").asInt());
    }
  }
}
