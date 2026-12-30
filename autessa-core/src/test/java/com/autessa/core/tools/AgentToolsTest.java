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

package com.autessa.core.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.errors.ToolInvocationException;
import com.autessa.core.Waiter;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.generated.model.AgentTool;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AgentToolsTest {

  @Test
  void listsTools() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "GET",
          "/clients/agent-tools",
          "{\"tools\":[{\"name\":\"drive_search\",\"description\":\"Search Drive\",\"inputSchema\":{\"type\":\"object\"},"
              + "\"source\":\"BUILTIN\"},{\"name\":\"lookup_order\",\"description\":\"Find an order\",\"inputSchema\":{},"
              + "\"source\":\"TENANT\",\"toolId\":\"tool_1\"}]}");
      List<AgentTool> tools = new AgentTools(server.client()).list();
      assertEquals(2, tools.size());
      assertEquals("drive_search", tools.get(0).getName());
      assertEquals("TENANT", tools.get(1).getSource());
      assertEquals("builtin,tenant", server.last().query().get("include"));
      new AgentTools(server.client()).list(AgentTools.Include.BUILTIN);
      assertEquals("builtin", server.last().query().get("include"));
    }
  }

  @Test
  void invokesAToolAndReturnsOutput() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/send_sms/invoke", "{\"output\":{\"messageId\":\"m1\"},\"isError\":false}");
      JsonNode out = new AgentTools(server.client()).invoke("send_sms", Map.of("to", "+15550100", "body", "hi"), "sess-1");
      assertEquals("m1", out.get("messageId").asText());
      JsonNode sent = server.last().json();
      assertEquals("+15550100", sent.at("/input/to").asText());
      assertEquals("sess-1", sent.get("sessionId").asText());
      assertTrue(server.last().header("Idempotency-Key") != null);
    }
  }

  @Test
  void toolErrorsThrowWithOutput() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST", "/clients/agent-tools/send_email/invoke", "{\"output\":{\"message\":\"No email tool set up\"},\"isError\":true}");
      AgentTools tools = new AgentTools(server.client());
      ToolInvocationException e =
          assertThrows(ToolInvocationException.class, () -> tools.invoke("send_email", Map.of("to", "a@example.com")));
      assertEquals("TOOL_ERROR", e.getCode());
      assertTrue(e.getErrorMessage().contains("No email tool set up"));
      AgentTools.ToolResult r = tools.call("send_email", Map.of(), new AgentTools.InvokeOptions());
      assertTrue(r.isError());
      assertFalse(server.last().json().has("sessionId"));
    }
  }

  @Test
  void aCallForAnExternalAgentSaysWhichOneAndAStoppedOneIsNeverAResult() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/send_email/invoke",
          "{\"output\":{\"error\":\"Ask them to verify.\"},\"isError\":true,\"stopped\":{\"action\":\"VERIFY_FIRST\","
              + "\"phase\":\"TOOL_CALL\",\"challenge\":{\"challengeId\":\"ch_1\",\"methods\":[\"A_NEW_ONE\"]}}}");
      AgentTools tools = new AgentTools(server.client());
      AgentTools.InvokeOptions options = new AgentTools.InvokeOptions()
          .sessionId("aafs1.x").firewallId("fw_1").subjectId("ana").voice(true).maxAttempts(1);
      ToolInvocationException e =
          assertThrows(ToolInvocationException.class, () -> tools.invoke("send_email", Map.of("to", "a@example.com"), options));
      assertTrue(e.getErrorMessage().contains("Ask them to verify."));
      assertEquals("ch_1", e.getStopped().getChallenge().getChallengeId());
      assertEquals("{\"input\":{\"to\":\"a@example.com\"},\"sessionId\":\"aafs1.x\",\"firewallId\":\"fw_1\","
          + "\"subjectId\":\"ana\",\"voice\":true}", server.last().bodyText());

      // Whatever isError says, and however odd "stopped" is.
      server.onJson("POST", "/clients/agent-tools/list/invoke", "{\"output\":[1],\"isError\":false,\"stopped\":[\"?\"]}");
      assertThrows(ToolInvocationException.class, () -> tools.invoke("list", Map.of()));

      server.onJson("POST", "/clients/agent-tools/note/invoke",
          "{\"output\":1,\"isError\":false,\"changed\":{\"input\":{\"note\":\"[REDACTED]\"}}}");
      AgentTools.ToolResult r = tools.call("note", Map.of("note", "key"), new AgentTools.InvokeOptions());
      assertEquals(Map.of("note", "[REDACTED]"), r.changed().getInput());
      assertEquals(null, r.stopped());
      assertEquals("{\"input\":{\"note\":\"key\"}}", server.last().bodyText());
    }
  }

  @Test
  void waiterPollsUntilDoneOrTimesOut() {
    AtomicInteger n = new AtomicInteger();
    List<Duration> slept = new java.util.ArrayList<>();
    int v = Waiter.poll(n::incrementAndGet, x -> x >= 3, Duration.ofSeconds(1), Duration.ofSeconds(10), slept::add, "job");
    assertEquals(3, v);
    assertEquals(2, slept.size());
    AutessaTimeoutException e =
        assertThrows(
            AutessaTimeoutException.class,
            () -> Waiter.poll(() -> 0, x -> false, Duration.ofSeconds(2), Duration.ofSeconds(5), d -> {}, "job j1"));
    assertTrue(e.getErrorMessage().contains("job j1"));
  }
}
