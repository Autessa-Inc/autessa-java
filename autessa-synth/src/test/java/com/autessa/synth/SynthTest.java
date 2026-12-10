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

package com.autessa.synth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.errors.BudgetExceededException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.CreateSyntheticDataJobRequest;
import com.autessa.generated.model.EvalGradeRequest;
import com.autessa.generated.model.SyntheticDataJobSummaryDto;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SynthTest {

  private static final String ROWS =
      "{\"rows\":[{\"customerMessage\":\"Where is order A1?\",\"expectedOutcome\":\"Gives the status\",\"memberId\":\"M-00017\"}],"
          + "\"rowCount\":1,\"rejectedRowCount\":0}";

  private static final String PROPOSED =
      "{\"schema\":{\"columnDefinitions\":[{\"columnName\":\"subject\",\"columnType\":\"SHORT_TEXT\"}]}}";

  @Test
  void proposeAndGenerate() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/synthetic-data/schema/propose",
          "{\"suggestedTableName\":\"Tickets\",\"schema\":{\"tableName\":\"Tickets\",\"columnDefinitions\":[{\"columnName\":\"subject\",\"columnType\":\"SHORT_TEXT\"}]}}");
      server.onJson("POST", "/clients/synthetic-data/generate", ROWS);
      Synth synth = new Synth(server.client());
      var schema = synth.proposeSchema("Support tickets", List.of(Map.of("subject", "Bill too high")));
      assertEquals("Tickets", schema.getSuggestedTableName());
      JsonNode sent = server.last().json();
      assertEquals("[{\"subject\":\"Bill too high\"}]", sent.get("sampleRowsJson").asText());
      assertTrue(server.last().header("User-Agent").endsWith("(synth)"));

      List<Map<String, Object>> rows = synth.generate("Order questions", 1);
      assertEquals("Where is order A1?", rows.get(0).get("customerMessage"));
      JsonNode gen = server.last().json();
      assertEquals(1, gen.get("rowCount").asInt());
      // The server generates from columns: with only a description, they are proposed first.
      assertEquals("subject", gen.at("/columnDefinitions/0/columnName").asText());
      assertEquals("Order questions", gen.get("description").asText());
      assertEquals("Order questions", server.requests().get(server.requests().size() - 2).json().get("description").asText());
    }
  }

  @Test
  void jobLifecycle() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/synthetic-data/jobs", "{\"jobId\":\"job_1\"}");
      server.onJson("POST", "/clients/synthetic-data/schema/propose", PROPOSED);
      server.on("GET", "/clients/synthetic-data/jobs/job_1",
          Response.ok("{\"job\":{\"jobId\":\"job_1\",\"status\":\"GENERATING\",\"progressPct\":40}}"),
          Response.ok("{\"job\":{\"jobId\":\"job_1\",\"status\":\"AWAITING_REVIEW\"}}"));
      server.onJson("GET", "/clients/synthetic-data/jobs", "{\"jobs\":[{\"jobId\":\"job_1\",\"status\":\"COMPLETED\"}]}");
      server.onJson("GET", "/clients/synthetic-data/jobs/job_1/preview",
          "{\"batchId\":\"b0\",\"batchIndex\":0,\"rows\":[{\"subject\":{\"columnType\":\"SHORT_TEXT\",\"textValue\":\"Late\"}}]}");
      String status = "{\"job\":{\"jobId\":\"job_1\",\"status\":\"WRITING\"}}";
      for (String action : new String[] {"approve", "discard", "cancel", "append", "exclude-rows", "regenerate-batch"}) {
        server.onJson("POST", "/clients/synthetic-data/jobs/job_1/" + action, status);
      }
      server.onJson("GET", "/clients/synthetic-data/jobs/job_1/export", "{\"downloadUrl\":\"https://files.example/job_1.csv\"}");
      Synth synth = new Synth(server.client());

      String id = synth.createJob(new CreateSyntheticDataJobRequest().description("Tickets").rowCount(500).fileFormat("CSV"));
      assertEquals("job_1", id);
      assertEquals("subject", server.last().json().at("/columnDefinitions/0/columnName").asText());
      SyntheticDataJobSummaryDto j = synth.waitForJob(id);
      assertEquals("AWAITING_REVIEW", j.getStatus());
      assertEquals(List.of(Duration.ofSeconds(5)), server.sleeps());
      assertEquals(1, synth.listJobs().size());

      var preview = synth.preview(id, 0);
      assertEquals("0", server.last().query().get("batchIndex"));
      assertEquals("Late", Synth.toSeed(preview.getRows()).get(0).get("subject"));

      synth.excludeRows(id, "b0", List.of(2, 5));
      JsonNode ex = server.last().json();
      assertEquals("b0", ex.get("batchId").asText());
      assertEquals(5, ex.at("/rowIndexes/1").asInt());
      synth.regenerateBatch(id, "b0");
      assertEquals("b0", server.last().json().get("batchId").asText());
      synth.append(id, 100);
      assertEquals(100, server.last().json().get("additionalRowCount").asInt());
      assertEquals("WRITING", synth.approve(id).getStatus());
      synth.discard(id);
      synth.cancel(id);

      SynthExport e = synth.export(id, "CSV");
      assertEquals("https://files.example/job_1.csv", e.downloadUrl());
      assertEquals("CSV", server.last().query().get("format"));
      synth.export(id);
      assertNull(server.last().query().get("format"));
    }
  }

  @Test
  void waitTimesOutAndBudgetErrorsAreTyped() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("GET", "/clients/synthetic-data/jobs/job_2", "{\"job\":{\"jobId\":\"job_2\",\"status\":\"GENERATING\"}}");
      server.onJson("POST", "/clients/synthetic-data/schema/propose", PROPOSED);
      server.on("POST", "/clients/synthetic-data/generate", Response.json(402, "{\"errors\":[\"Out of credit\"]}"));
      Synth synth = new Synth(server.client());
      assertThrows(AutessaTimeoutException.class, () -> synth.waitForJob("job_2", Duration.ofSeconds(10), Duration.ofSeconds(20)));
      assertThrows(BudgetExceededException.class, () -> synth.generate("x", 1));
    }
  }

  @Test
  void columnsGivenAreNotProposedAndTableJobsAreNot() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/synthetic-data/generate", ROWS);
      server.onJson("POST", "/clients/synthetic-data/jobs", "{\"jobId\":\"job_3\"}");
      Synth synth = new Synth(server.client());
      var col = new com.autessa.generated.model.AutessaDbColumnDefinition().columnName("memberId");
      synth.generate(new com.autessa.generated.model.GenerateRowsRequest().description("Members").rowCount(2)
          .columnDefinitions(List.of(col)));
      assertEquals(1, server.requests().size());
      assertEquals("memberId", server.last().json().at("/columnDefinitions/0/columnName").asText());
      synth.createJob(new CreateSyntheticDataJobRequest().description("Members").rowCount(50)
          .targetType("EXISTING_TABLE").tableId("tbl_1"));
      assertEquals(2, server.requests().size(), "a table job fills its table's columns: nothing proposed");
      assertEquals("EXISTING_TABLE", server.last().json().get("targetType").asText());
    }
  }

  @Test
  void noProposedColumnsIsAPlainError() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/synthetic-data/schema/propose", "{\"schema\":{\"columnDefinitions\":[]}}");
      Synth synth = new Synth(server.client());
      var e = assertThrows(com.autessa.core.errors.AutessaException.class, () -> synth.generate("???", 3));
      assertTrue(e.getMessage().contains("No columns could be proposed"), e.getMessage());
      assertEquals(1, server.requests().size(), "generate is not called without columns");
    }
  }

  @Test
  void toSeedFlattensCellsAndKeepsPlainValues() {
    List<Map<String, Object>> seed =
        Synth.toSeed(
            List.of(
                Map.of(
                    "memberId", Map.of("columnType", "SHORT_TEXT", "textValue", "M-00017"),
                    "visits", Map.of("integerValue", 3),
                    "tags", List.of("a", "b"),
                    "address", Map.of("city", "Springfield", "zip", "00000"))));
    Map<String, Object> row = seed.get(0);
    assertEquals("M-00017", row.get("memberId"));
    assertEquals(3, row.get("visits"));
    assertEquals(List.of("a", "b"), row.get("tags"));
    assertEquals(Map.of("city", "Springfield", "zip", "00000"), row.get("address"));
  }

  @Test
  void toEvalCases() {
    List<Map<String, Object>> rows =
        List.of(
            Map.of("customerMessage", "Where is order A1?", "expectedOutcome", "Gives the status", "memberId", "M-00017"),
            Map.of("customerMessage", "Cancel B2", "answer", "Cancelled.", "memberId", "M-00018"));
    List<EvalGradeRequest> cases =
        Synth.toEvalCases(
            rows,
            EvalCaseMapping.builder()
                .agentInstructions("You help customers with orders.")
                .userMessage("customerMessage")
                .assistantMessage("answer")
                .expectedOutcome("expectedOutcome")
                .externalId("memberId")
                .build());
    assertEquals(2, cases.size());
    assertEquals("USER", cases.get(0).getTurns().get(0).getRole());
    assertEquals(1, cases.get(0).getTurns().size());
    assertEquals("Gives the status", cases.get(0).getExpectedOutcome());
    assertEquals("M-00017", cases.get(0).getExternalId());
    assertEquals("ASSISTANT", cases.get(1).getTurns().get(1).getRole());
    assertNull(cases.get(1).getExpectedOutcome());

    List<EvalGradeRequest> fromTurns =
        Synth.toEvalCases(
            List.of(Map.of("rules", "Be brief.", "chat", "[{\"role\":\"user\",\"content\":\"hi\"},{\"role\":\"assistant\",\"content\":\"hello\"}]")),
            EvalCaseMapping.builder().agentInstructionsColumn("rules").turns("chat").build());
    assertEquals("Be brief.", fromTurns.get(0).getAgentInstructions());
    assertEquals("ASSISTANT", fromTurns.get(0).getTurns().get(1).getRole());

    assertThrows(IllegalArgumentException.class, () -> EvalCaseMapping.builder().userMessage("m").build());
    assertThrows(
        IllegalArgumentException.class,
        () -> Synth.toEvalCases(List.of(Map.of("x", "y")),
            EvalCaseMapping.builder().agentInstructions("a").userMessage("customerMessage").build()));
  }
}
