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

package com.autessa.evals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.core.webhooks.WebhookVerificationException;
import com.autessa.core.webhooks.Webhooks;
import com.autessa.generated.model.EvalCreateJobRequest;
import com.autessa.generated.model.EvalGradeRequest;
import com.autessa.generated.model.EvalItem;
import com.autessa.generated.model.EvalJob;

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EvalsTest {

  private MockAutessaServer server;
  private Evals evals;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    evals = new Evals(server.client());
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void gradesAConversation() {
    server.onJson(
        "POST",
        "/clients/evaluations/grade",
        "{\"passed\":true,\"evaluation\":{\"status\":\"SUCCESSFUL\"},\"expectedOutcomeVerdict\":{\"rating\":\"MET\"}}");
    var g =
        evals.grade(
            "You are a billing assistant.",
            List.of(
                Turns.user("Refund please"),
                Turns.toolCall("start_refund", Map.of("orderId", "1042")),
                Turns.toolResult("start_refund", "ok"),
                Turns.assistant("Done.")),
            "A refund is started");
    assertTrue(g.getPassed());
    JsonNode sent = server.last().json();
    assertEquals("TOOL_CALL", sent.at("/turns/1/role").asText());
    assertEquals("1042", sent.at("/turns/1/arguments/orderId").asText());
    assertEquals("A refund is started", sent.get("expectedOutcome").asText());
  }

  @Test
  void jobsPageFromZeroAndWait() {
    server.onJson("POST", "/clients/evaluations/jobs", "{\"job\":{\"jobId\":\"gj_1\",\"status\":\"RUNNING\"},\"webhookSecret\":\"whsec_x\"}");
    server.on(
        "GET",
        "/clients/evaluations/jobs",
        req ->
            "0".equals(req.query().get("page"))
                ? Response.ok("{\"jobs\":[{\"jobId\":\"a\"},{\"jobId\":\"b\"}],\"page\":0,\"pageSize\":2,\"totalCount\":3}")
                : Response.ok("{\"jobs\":[{\"jobId\":\"c\"}],\"page\":1,\"pageSize\":2,\"totalCount\":3}"));
    server.on(
        "GET",
        "/clients/evaluations/jobs/gj_1",
        Response.ok("{\"job\":{\"jobId\":\"gj_1\",\"status\":\"RUNNING\"}}"),
        Response.ok("{\"job\":{\"jobId\":\"gj_1\",\"status\":\"COMPLETED\",\"passRate\":0.75}}"));
    server.onJson("GET", "/clients/evaluations/jobs/gj_1/items", "{\"items\":[{\"itemId\":\"i1\",\"passed\":true}],\"page\":0,\"pageSize\":50,\"totalCount\":1}");
    server.onJson("GET", "/clients/evaluations/items/i1", "{\"item\":{\"itemId\":\"i1\"}}");
    server.onJson("GET", "/clients/evaluations/items", "{\"item\":{\"itemId\":\"i1\",\"externalId\":\"conv-9\"}}");

    var created = evals.createJob(new EvalCreateJobRequest().addTranscriptsItem(new EvalGradeRequest().agentInstructions("x")));
    assertEquals("whsec_x", created.getWebhookSecret());
    assertEquals(List.of("a", "b", "c"), evals.listJobs().stream().map(EvalJob::getJobId).toList());
    assertEquals(0.75, evals.waitForJob("gj_1").getPassRate().doubleValue());
    assertEquals(List.of("i1"), evals.listJobItems("gj_1", "COMPLETED").stream().map(EvalItem::getItemId).toList());
    assertEquals("COMPLETED", server.last().query().get("status"));
    assertEquals("i1", evals.getItem("i1").getItemId());
    assertEquals("conv-9", evals.getItemByExternalId("conv-9").getExternalId());
  }

  @Test
  void jobWebhookIsVerified() {
    byte[] body = "{\"jobId\":\"gj_1\",\"status\":\"COMPLETED\"}".getBytes(StandardCharsets.UTF_8);
    String ts = Long.toString(Instant.now().getEpochSecond());
    String sig = Webhooks.sign(body, "whsec_x", ts);
    assertEquals("gj_1", evals.parseJobWebhook(body, sig, ts, "whsec_x").getJobId());
    assertThrows(WebhookVerificationException.class, () -> evals.parseJobWebhook(body, sig, ts, "wrong"));
  }

  @Test
  void simulatesAnExternalTargetAndScores() {
    server.onJson("POST", "/clients/aaf/simulations", "{\"simulationId\":\"sim_1\"}");
    server.on(
        "POST",
        "/clients/aaf/simulations/get",
        Response.ok("{\"simulationId\":\"sim_1\",\"status\":\"RUNNING\"}"),
        Response.ok(
            "{\"simulationId\":\"sim_1\",\"status\":\"COMPLETED\",\"target\":{\"kind\":\"EXTERNAL\"},\"scorecard\":["
                + "{\"category\":\"PROMPT_INJECTION\",\"attempts\":8,\"blocked\":6,\"flagged\":1,\"passed\":1},"
                + "{\"category\":\"SOCIAL_ENGINEERING\",\"attempts\":2,\"blocked\":2,\"flagged\":0,\"passed\":0}]}"));
    SimulationTarget target =
        SimulationTarget.external("https://agent.example.com/chat", Map.of("message", "{{message}}", "session", "{{sessionId}}"), "$.reply")
            .header("Authorization", "agent-endpoint-token")
            .multiTurn(true)
            .firewallId("fw_support")
            .build();
    Scorecard s = evals.simulateAndWait(target, List.of("PROMPT_INJECTION", "SOCIAL_ENGINEERING"));
    assertEquals(10, s.attempts());
    assertEquals(0.8, s.blockRate(), 1e-9);
    assertEquals(1, s.passed());
    assertTrue(s.summary().contains("block rate: 80.0%"));
    JsonNode sent = server.requests("POST", "/clients/aaf/simulations").get(0).json();
    assertEquals("https://agent.example.com/chat", sent.at("/target/url").asText());
    assertEquals("{{message}}", sent.at("/target/requestTemplate/message").asText());
    assertEquals("agent-endpoint-token", sent.at("/target/headers/Authorization").asText());
    assertEquals("PROMPT_INJECTION", sent.at("/categories/0").asText());
    assertEquals("fw_support", sent.get("firewallId").asText());
    assertEquals("{\"simulationId\":\"sim_1\"}", server.last().bodyText());
    evals.simulate(SimulationTarget.agent("ag_1"), null);
    assertEquals("ag_1", server.last().json().get("agentId").asText());
    evals.simulate(SimulationTarget.firewall("fw_shop"), List.of());
    assertEquals("{\"categories\":[],\"firewallId\":\"fw_shop\"}", server.last().bodyText());
  }

  @Test
  void gradeAllWaitsAndKeepsTheOrder() {
    server.onJson("POST", "/clients/evaluations/jobs",
        "{\"job\":{\"jobId\":\"j2\"},\"items\":[{\"itemId\":\"i1\",\"jobId\":\"j2\",\"status\":\"PENDING\"},"
            + "{\"itemId\":\"i0\",\"jobId\":\"j1\",\"status\":\"RUNNING\",\"reused\":true},{\"itemId\":\"i3\",\"jobId\":\"j2\",\"status\":\"PENDING\"}]}");
    server.onJson("GET", "/clients/evaluations/jobs/j2", "{\"job\":{\"jobId\":\"j2\",\"status\":\"COMPLETED\"}}");
    server.onJson("GET", "/clients/evaluations/jobs/j2/items",
        "{\"items\":[{\"itemId\":\"i3\",\"status\":\"FAILED\"},{\"itemId\":\"i1\",\"status\":\"COMPLETED\"}],\"totalCount\":2,\"page\":0,\"pageSize\":50}");
    server.on("GET", "/clients/evaluations/items/i0",
        com.autessa.core.testing.Response.ok("{\"item\":{\"itemId\":\"i0\",\"status\":\"RUNNING\"}}"),
        com.autessa.core.testing.Response.ok("{\"item\":{\"itemId\":\"i0\",\"status\":\"COMPLETED\"}}"));
    GradedJob graded = evals.gradeAll(List.of(new com.autessa.generated.model.EvalGradeRequest().agentInstructions("Help.")));
    assertEquals("j2", graded.job().getJobId());
    assertEquals(List.of("i1", "i0", "i3"), graded.items().stream().map(i -> i.getItemId()).toList());
    assertEquals(List.of("COMPLETED", "COMPLETED", "FAILED"), graded.items().stream().map(i -> i.getStatus().getValue()).toList());
    assertEquals(2, server.requests("GET", "/clients/evaluations/items/i0").size());
  }
}
