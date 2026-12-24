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
import com.autessa.cdk.build.ManifestValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Analytics tables: what they put in the manifest, and the definitions they refuse. */
class AnalyticsTableTest {

  @TempDir Path dir;

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  @Test
  void manifestHasAnAnalyticsTableWithItsLayoutAndNestedColumns() throws Exception {
    Project p = Project.create("guard");
    p.analyticsTable("WebEvents").name("web_events").sqlName("web_events")
        .column("seen_at", AnalyticsType.TIMESTAMPTZ, c -> c.sourceFormat(AnalyticsTable.SourceFormat.EPOCH_MILLIS).nullable(false))
        .column("visitor", AnalyticsType.STRING, c -> c.masked().pii().comment("Who asked"))
        .column("bytes", AnalyticsType.LONG, c -> c.unit("bytes").synonyms("size"))
        .column("cost", AnalyticsType.DECIMAL, c -> c.decimal(12, 4))
        .column("client", AnalyticsType.STRUCT, c -> c.field("ip", AnalyticsType.IP, "clientIp", f -> {})
            .field("tags", AnalyticsType.ARRAY, f -> f.elementType(AnalyticsType.STRING)))
        .column("headers", AnalyticsType.MAP, c -> c.valueType(AnalyticsType.STRING).sourceName("requestHeaders"))
        .partitionBy("seen_at", AnalyticsTable.Transform.DAY)
        .partitionBy("bytes", AnalyticsTable.Transform.BUCKET, 8)
        .sortBy("seen_at", AnalyticsTable.Direction.DESC);
    JsonNode want = new ObjectMapper().readTree("""
        [{"logicalId": "WebEvents", "schema": {
          "tableName": "web_events", "dbType": "ANALYTICS",
          "columnDefinitions": [
            {"columnName": "seen_at", "columnType": "DATETIME", "required": true, "analytics": {"type": "TIMESTAMPTZ", "sourceFormat": "EPOCH_MILLIS"}},
            {"columnName": "visitor", "columnType": "LONG_TEXT", "columnComment": "Who asked", "masked": true, "analytics": {"type": "STRING", "pii": true}},
            {"columnName": "bytes", "columnType": "INTEGER", "analytics": {"type": "LONG", "unit": "bytes", "synonyms": ["size"]}},
            {"columnName": "cost", "columnType": "FLOAT", "analytics": {"type": "DECIMAL", "precision": 12, "scale": 4}},
            {"columnName": "client", "columnType": "LONG_TEXT", "analytics": {"type": "STRUCT", "fields": [
              {"name": "ip", "analytics": {"type": "IP"}, "sourceName": "clientIp"},
              {"name": "tags", "analytics": {"type": "ARRAY", "elementType": {"type": "STRING"}}}]}},
            {"columnName": "headers", "columnType": "LONG_TEXT", "analytics": {"type": "MAP", "valueType": {"type": "STRING"}, "sourceName": "requestHeaders"}}],
          "analytics": {
            "sqlName": "web_events",
            "partitionSpec": [{"column": "seen_at", "transform": "DAY"}, {"column": "bytes", "transform": "BUCKET", "width": 8}],
            "sortOrder": [{"column": "seen_at", "direction": "DESC"}]}}}]
        """);
    // Read back, so a number is the same kind of number on both sides.
    assertEquals(want, new ObjectMapper().readTree(manifest(p).at("/resources/tables").toString()));
  }

  @Test
  void grantsAndRowLevelSecurityTakeAnAnalyticsTable() throws Exception {
    Files.createDirectories(dir.resolve("app"));
    Files.writeString(dir.resolve("app/index.html"), "<!doctype html>");
    Project p = Project.create("guard");
    Role analyst = p.role("Analyst");
    AnalyticsTable t = p.analyticsTable("Events").column("team", AnalyticsType.STRING)
        .rowLevelSecurity("own", List.of(Table.Operation.READ), Map.of("column", "team"), analyst);
    p.app("Console").dir("app").grants(g -> g.table(t, "READ"));
    JsonNode m = manifest(p);
    assertEquals("Events", m.at("/permissions/rowLevelSecurity/0/table").asText());
    assertEquals("Events", m.at("/apps/0/grants/tables/0/table").asText());
  }

  @Test
  void badDefinitionsAreRefused() {
    refused("at least one column", t -> {});
    refused("column \"firstPacket\" must use lowercase", t -> t.column("firstPacket", AnalyticsType.STRING));
    refused("sqlName \"Web-Events\"", t -> t.sqlName("Web-Events"));
    refused("two columns named \"a\"", t -> t.column("a", AnalyticsType.STRING).column("a", AnalyticsType.STRING));
    refused("only STRING columns can", t -> t.column("n", AnalyticsType.INT, c -> c.masked()));
    refused("at most two columns", t -> t.partitionBy("a", AnalyticsTable.Transform.DAY)
        .partitionBy("b", AnalyticsTable.Transform.DAY).partitionBy("c", AnalyticsTable.Transform.DAY));
    refused("needs a width", t -> t.partitionBy("a", AnalyticsTable.Transform.BUCKET));
    refused("sortBy column \"b\" is not a column",
        t -> t.column("a", AnalyticsType.STRING).sortBy("b", AnalyticsTable.Direction.ASC));
    refused("partitionBy can't use the masked column", t -> t.column("a", AnalyticsType.STRING, c -> c.masked())
        .partitionBy("a", AnalyticsTable.Transform.IDENTITY));
  }

  private void refused(String message, Consumer<AnalyticsTable> define) {
    Project p = Project.create("x");
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> {
      define.accept(p.analyticsTable("T"));
      manifest(p);
    });
    assertTrue(e.getMessage().contains(message), e.getMessage());
  }
}
