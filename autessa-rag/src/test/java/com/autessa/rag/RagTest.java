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

package com.autessa.rag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AuthException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.DriveNode;
import com.autessa.generated.model.TableRow;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RagTest {

  private MockAutessaServer server;
  private Rag rag;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    rag = new Rag(server.client());
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void tableSearchBuildsUniformHits() {
    server.onJson(
        "POST",
        "/clients/autessadb/search",
        "{\"results\":[{\"recordId\":7,\"score\":0.88,\"rank\":1,\"rowData\":{"
            + "\"body\":{\"columnType\":\"LONG_TEXT\",\"textValue\":\"Late fees are waived once a year.\"},"
            + "\"team\":{\"columnType\":\"SINGLE_SELECT\",\"textValue\":\"billing\"}}},"
            + "{\"recordId\":8,\"score\":0.5,\"rowData\":{\"body\":{\"textValue\":\"Other\"},\"team\":{\"textValue\":\"support\"}}}]}");
    SearchResult r = rag.search(SearchRequest.table("tbl_1", "late fees").column("body").topK(5).filter("team", "billing"));
    assertEquals(1, r.hits().size());
    Hit h = r.hits().get(0);
    assertEquals("7", h.id());
    assertEquals(0.88, h.score());
    assertEquals("Late fees are waived once a year.", h.text());
    assertEquals("table:tbl_1", h.source());
    assertEquals("billing", h.metadata().get("team"));
    assertEquals("tbl_1", server.last().query().get("resourceId"));
    JsonNode sent = server.last().json();
    assertEquals("body", sent.get("columnName").asText());
    assertEquals(5, sent.get("limit").asInt());
    assertTrue(r.context().startsWith("[table:tbl_1]\nLate fees"));
  }

  @Test
  void tableSearchNeedsAColumn() {
    assertThrows(IllegalArgumentException.class, () -> rag.search(SearchRequest.table("t", "q")));
  }

  @Test
  void driveSearchPassesServerFilters() {
    server.onJson(
        "POST",
        "/clients/autessadb-drive/search",
        "{\"results\":[{\"nodeId\":\"n1\",\"path\":\"/Policies/fees.md\",\"page\":2,\"lineStart\":10,\"score\":0.7,"
            + "\"snippet\":\"Fees are...\",\"source\":\"semantic\"}]}");
    SearchResult r =
        rag.search(SearchRequest.drive("drv_1", "fees").topK(3).filter("path", "/Policies").filter("mode", "HYBRID"));
    Hit h = r.hits().get(0);
    assertEquals("n1:2:10", h.id());
    assertEquals("/Policies/fees.md", h.source());
    assertEquals("Fees are...", h.text());
    assertEquals(2, h.metadata().get("page"));
    JsonNode sent = server.last().json();
    assertEquals("/Policies", sent.get("path").asText());
    assertEquals("hybrid", sent.get("mode").asText());
    assertEquals(3, sent.get("topK").asInt());
    assertEquals("drv_1", server.last().query().get("resourceId"));
  }

  @Test
  void queryPagesWithCursorInTheBody() {
    server.on(
        "POST",
        "/clients/autessadb/query",
        req ->
            req.json().hasNonNull("cursor")
                ? Response.ok("{\"rows\":[{\"id\":2}],\"hasMore\":false}")
                : Response.ok("{\"rows\":[{\"id\":1}],\"nextCursor\":\"c2\",\"hasMore\":true}"));
    List<TableRow> rows = rag.query("tbl_1", Values.all(Values.eq("status", "OPEN"))).toList();
    assertEquals(List.of(1, 2), rows.stream().map(TableRow::getId).toList());
    JsonNode last = server.last().json();
    assertEquals("c2", last.get("cursor").asText());
    assertEquals("EQUALS", last.at("/whereGroups/0/conditions/0/operator").asText());
  }

  @Test
  void rowCrud() {
    server.onJson("POST", "/clients/autessadb/get-single-row", "{\"row\":{\"id\":5}}");
    server.onJson("POST", "/clients/autessadb/insert", "{\"insertedId\":6}");
    server.onJson("POST", "/clients/autessadb/update", "{\"updatedId\":6}");
    server.onJson("POST", "/clients/autessadb/index-record", "{\"recordId\":6,\"vectorsCreated\":3}");
    assertEquals(5, rag.getRow("tbl_1", 5).getId());
    assertEquals(6, rag.insertRow("tbl_1", Map.of("subject", Values.text("Card declined"))).getInsertedId());
    assertEquals("Card declined", server.last().json().at("/values/subject/textValue").asText());
    assertEquals(6, rag.updateRow("tbl_1", 6, Map.of("open", Values.bool(false))).getUpdatedId());
    assertEquals(3, rag.indexRecord("tbl_1", 6).getVectorsCreated());
    assertEquals("tbl_1", server.last().query().get("resourceId"));
  }

  @Test
  void keyResourceMismatchIsAuthErrorWithHint() {
    server.on("POST", "/clients/autessadb/search", Response.json(401, "{\"errors\":[\"Invalid API Key\"]}"));
    AuthException e =
        assertThrows(AuthException.class, () -> rag.search(SearchRequest.table("tbl_x", "q").column("body")));
    assertTrue(e.getHint().startsWith("This key can't search or read this table (RAG (tables))."), e.getHint());
    assertTrue(e.getHint().contains("reaches only the tables you can open"), e.getHint());
    assertTrue(e.getMessage().startsWith("Invalid API Key"), e.getMessage());
  }

  @Test
  void driveCalls() {
    Drive d = rag.drive("drv_1");
    server.on(
        "POST",
        "/clients/autessadb-drive/ls",
        req ->
            req.json().hasNonNull("cursor")
                ? Response.ok("{\"items\":[{\"path\":\"/b\"}],\"hasMore\":false}")
                : Response.ok("{\"items\":[{\"path\":\"/a\"}],\"nextCursor\":\"x\",\"hasMore\":true}"));
    server.onJson("POST", "/clients/autessadb-drive/find", "{\"items\":[{\"path\":\"/a.pdf\"}]}");
    server.onJson("POST", "/clients/autessadb-drive/stat", "{\"path\":\"/a.pdf\",\"versionsCount\":2}");
    server.onJson("POST", "/clients/autessadb-drive/grep", "{\"matches\":[{\"path\":\"/a.md\",\"line\":3,\"text\":\"fee\"}]}");
    server.onJson("POST", "/clients/autessadb-drive/read", "{\"path\":\"/a.md\",\"text\":\"hello\"}");
    server.onJson("POST", "/clients/autessadb-drive/search", "{\"results\":[]}");
    server.onJson("POST", "/clients/autessadb-drive/download-url", "{\"url\":\"https://example.com/d\"}");
    assertEquals(List.of("/a", "/b"), d.ls("/").stream().map(DriveNode::getPath).toList());
    assertEquals("/a.pdf", d.find("/", "*.pdf").toList().get(0).getPath());
    assertEquals("*.pdf", server.last().json().get("glob").asText());
    assertEquals(2, d.stat("/a.pdf").getVersionsCount());
    assertEquals(3, d.grep("fee", "/").getMatches().get(0).getLine());
    assertEquals("hello", d.read("/a.md").getText());
    assertTrue(d.search("x", 2).getResults().isEmpty());
    assertEquals("https://example.com/d", d.downloadUrl("/a.md").getUrl());
    assertEquals("drv_1", server.last().query().get("resourceId"));
  }

  @Test
  void rowTextJoinsTheTextColumns() {
    java.util.Map<String, com.autessa.generated.model.ColumnValue> row = new java.util.LinkedHashMap<>();
    row.put("title", Values.text("Refunds"));
    row.put("views", Values.integer(3));
    row.put("body", Values.longText("Within 30 days."));
    org.junit.jupiter.api.Assertions.assertEquals("Refunds\nWithin 30 days.", Values.rowText(row));
    org.junit.jupiter.api.Assertions.assertEquals("Within 30 days.", Values.rowText(row, "body"));
    org.junit.jupiter.api.Assertions.assertEquals("", Values.rowText(row, "views"));
    org.junit.jupiter.api.Assertions.assertEquals("", Values.rowText(null));
  }
}
