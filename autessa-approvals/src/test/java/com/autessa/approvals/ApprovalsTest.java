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

package com.autessa.approvals;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.ApprovalDecision;
import com.autessa.generated.model.ApprovalDecision.DecisionEnum;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ApprovalsTest {

  @Test
  void requestThenWaitForTheDecision() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/request_approval/invoke", "{\"output\":{\"approvalId\":\"ap_1\"}}");
      server.on(
          "POST",
          "/clients/agent-tools/get_approval/invoke",
          Response.ok("{\"output\":{\"approvalId\":\"ap_1\",\"decision\":\"PENDING\"}}"),
          Response.ok("{\"output\":{\"approvalId\":\"ap_1\",\"decision\":\"APPROVED\",\"by\":\"lead@example.com\",\"at\":\"2026-01-01T10:00:00Z\"}}"));
      Approvals approvals = new Approvals(server.client());
      String id = approvals.request("Refund $120", "Double charge", List.of("billing-leads"), Duration.ofMinutes(15));
      assertEquals("ap_1", id);
      JsonNode in = server.requests("POST", "/clients/agent-tools/request_approval/invoke").get(0).json().get("input");
      assertEquals(900, in.get("timeoutSec").asInt());
      assertEquals("billing-leads", in.at("/approvers/0").asText());
      ApprovalDecision d = approvals.wait(id);
      assertEquals(DecisionEnum.APPROVED, d.getDecision());
      assertEquals("lead@example.com", d.getBy());
      assertEquals(List.of(Duration.ofSeconds(5)), server.sleeps());
    }
  }

  @Test
  void deniedAndExpiredEndTheWait() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/request_approval/invoke", "{\"output\":{\"approvalId\":\"ap_2\"}}");
      server.onJson("POST", "/clients/agent-tools/get_approval/invoke", "{\"output\":{\"approvalId\":\"ap_2\",\"decision\":\"EXPIRED\"}}");
      ApprovalDecision d = new Approvals(server.client()).requestAndWait("Wire transfer", null, null, Duration.ofSeconds(60));
      assertEquals(DecisionEnum.EXPIRED, d.getDecision());
      assertFalse(server.requests("POST", "/clients/agent-tools/request_approval/invoke").get(0).json().get("input").has("approvers"));
    }
  }

  @Test
  void localTimeout() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/get_approval/invoke", "{\"output\":{\"approvalId\":\"ap_3\",\"decision\":\"PENDING\"}}");
      Approvals approvals = new Approvals(server.client());
      assertThrows(
          AutessaTimeoutException.class, () -> approvals.await("ap_3", Duration.ofSeconds(10), Duration.ofSeconds(30)));
      assertEquals(DecisionEnum.PENDING, approvals.get("ap_3").getDecision());
    }
  }
}
