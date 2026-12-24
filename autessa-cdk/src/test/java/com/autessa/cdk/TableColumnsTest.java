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

import com.autessa.cdk.build.ManifestBuilder;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TableColumnsTest {

  @TempDir Path dir;

  @Test
  void foreignKeysWordSearchAndBuiltInIndexColumnsAreWritten() {
    Project p = Project.create("fk");
    Table requests = p.table("Requests").column("title", ColumnType.SHORT_TEXT);
    p.table("Documents")
        .column("request_ref", ColumnType.INTEGER, c -> c.references(requests))
        .column("stage", ColumnType.SHORT_TEXT)
        .column("words", ColumnType.LONG_TEXT, c -> c.masked().wordSearch())
        .index(false, "request_ref", "stage", "updated_at", "id");
    JsonNode docs = new ManifestBuilder(dir).build(p).manifest().at("/resources/tables/1/schema");
    JsonNode fk = docs.at("/columnDefinitions/0");
    assertTrue(fk.get("isForeignKey").asBoolean());
    assertEquals("Requests", fk.get("foreignKeyTableId").asText());
    assertTrue(docs.at("/columnDefinitions/2/wordSearch").asBoolean());
    assertEquals("[\"request_ref\",\"stage\",\"updated_at\",\"id\"]", docs.at("/indexes/0/columns").toString());
  }

  @Test
  void badColumnsAreRefusedWhereTheyAreWritten() {
    Project p = Project.create("bad");
    assertThrows(IllegalArgumentException.class,
        () -> p.table("A").column("r", ColumnType.INTEGER, c -> c.masked().references("B")));
    assertThrows(IllegalArgumentException.class,
        () -> p.table("B").column("r", ColumnType.INTEGER, c -> c.references("B")));
    assertThrows(IllegalArgumentException.class,
        () -> p.table("C").column("w", ColumnType.LONG_TEXT, c -> c.wordSearch()));
    assertThrows(IllegalArgumentException.class,
        () -> p.table("D").column("w", ColumnType.LONG_TEXT, c -> c.masked().wordSearch().indexed()));
    Table e = p.table("E").column("a", ColumnType.SHORT_TEXT);
    assertThrows(IllegalArgumentException.class, () -> e.index(false, "updated_at", "id"));
    assertThrows(IllegalArgumentException.class, () -> e.index(false, "a", "nope"));
    assertThrows(IllegalArgumentException.class,
        () -> p.table("F").column("s", ColumnType.SHORT_TEXT, c -> c.integerBits64()));
  }

  @Test
  void integerBits64UpgradesAnOlder32BitColumnAndIsOtherwiseLeftOut() {
    Project p = Project.create("widen");
    p.table("Counts")
        .column("n", ColumnType.INTEGER, c -> c.integerBits64())
        .column("m", ColumnType.INTEGER);
    JsonNode cols = new ManifestBuilder(dir).build(p).manifest().at("/resources/tables/0/schema/columnDefinitions");
    assertEquals(64, cols.at("/0/integerBits").asInt());
    // Left out, it says nothing: new columns are 64-bit on the platform anyway.
    assertTrue(cols.at("/1/integerBits").isMissingNode());
  }
}
