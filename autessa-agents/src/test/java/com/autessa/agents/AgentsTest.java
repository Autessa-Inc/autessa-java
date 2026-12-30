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

package com.autessa.agents;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AuthException;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AgentsTest {

  private static final String REPLY =
      "{\"output\":[{\"outputType\":\"TEXT\",\"content\":\"Order A1 \"},{\"outputType\":\"TEXT\",\"content\":\"has shipped.\"}]}";

  @Test
  void startOpensThenSendsTheFirstMessage() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agents/execute-create", "{\"conversationId\":\"conv_1\"}");
      server.onJson("POST", "/clients/agents/execute", REPLY);
      Agents agents = new Agents(server.client());
      AgentReply r =
          agents.start(
              StartRequest.builder()
                  .agentId("agt_1")
                  .message("Where is A1?")
                  .externalId("ticket-9")
                  .metadata(Map.of("plan", "pro"))
                  .build());
      assertEquals("conv_1", r.conversationId());
      assertEquals("Order A1 has shipped.", r.text());
      assertEquals(2, r.output().size());

      RecordedRequest create = server.requests("POST", "/clients/agents/execute-create").get(0);
      assertEquals("agt_1", create.query().get("resourceId"));
      assertEquals("{\"agentId\":\"agt_1\"}", create.bodyText());
      assertEquals(MockAutessaServer.TEST_KEY, create.header("Authorization"));
      assertTrue(create.header("User-Agent").endsWith("(agents)"));

      JsonNode exec = server.requests("POST", "/clients/agents/execute").get(0).json();
      assertEquals("conv_1", exec.get("conversationId").asText());
      assertEquals("TEXT", exec.at("/input/0/inputType").asText());
      assertEquals("Where is A1?", exec.at("/input/0/content").asText());
      assertEquals("ticket-9", exec.at("/environmentVariables/externalId").asText());
      assertEquals("pro", exec.at("/environmentVariables/plan").asText());

      // Later calls need only the conversation id.
      agents.send("conv_1", "Thanks");
      assertEquals("agt_1", server.last().query().get("resourceId"));
    }
  }

  @Test
  void conversationHelperAndLifecycle() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agents/execute-create", "{\"conversationId\":\"conv_2\"}");
      server.onJson("POST", "/clients/agents/execute", REPLY);
      server.onJson("POST", "/clients/agents/conversation-status", "{\"conversationId\":\"conv_2\",\"status\":\"IN_PROGRESS\"}");
      server.onJson("POST", "/clients/agents/conversation", "{\"conversation\":{\"conversationId\":\"conv_2\",\"channel\":\"API\"}}");
      server.onJson("POST", "/clients/agents/execute-close", "{}");
      server.onJson("POST", "/clients/agents/revive-conversation", "{\"conversationId\":\"conv_2\",\"status\":\"IN_PROGRESS\"}");
      Agents agents = new Agents(server.client());
      Conversation c = agents.conversation("agt_2");
      assertNull(c.id());
      assertThrows(IllegalStateException.class, c::status);
      assertEquals("Order A1 has shipped.", c.send("hi").text());
      c.send("again");
      assertEquals(1, server.requests("POST", "/clients/agents/execute-create").size(), "opened once");
      assertEquals(2, server.requests("POST", "/clients/agents/execute").size());
      assertEquals("IN_PROGRESS", String.valueOf(c.status().getStatus()));
      assertEquals("API", c.get().getConversation().getChannel());
      c.close();
      assertEquals("conv_2", server.last().json().get("conversationId").asText());
      assertEquals("agt_2", server.last().json().get("agentId").asText());
      assertEquals("IN_PROGRESS", agents.revive("conv_2").getStatus());
    }
  }

  @Test
  void whoUsesTheAgentIsSaidWhenTheConversationStartsAndOnlyThen() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agents/execute-create", "{\"conversationId\":\"conv_1\"}");
      server.onJson("POST", "/clients/agents/execute", REPLY);
      Agents agents = new Agents(server.client());
      agents.start(StartRequest.builder().agentId("agt_1").message("hi").subjectId("customer-42").externalId("ticket-9").build());
      agents.create("agt_1", null, null, "customer-42");
      Conversation c = agents.conversation("agt_1").subjectId("customer-42");
      c.send("hi");
      agents.create("agt_1", "ticket-9", null);
      agents.create("agt_1", null, null, null);
      agents.conversation("agt_1").send("hi");
      String who = "{\"agentId\":\"agt_1\",\"subjectId\":\"customer-42\"}";
      String nobody = "{\"agentId\":\"agt_1\"}";
      assertEquals(List.of(who, who, who, nobody, nobody, nobody),
          server.requests("POST", "/clients/agents/execute-create").stream().map(RecordedRequest::bodyText).toList());
      JsonNode turn = server.requests("POST", "/clients/agents/execute").get(0).json();
      assertFalse(turn.has("subjectId"));
      assertEquals("{\"externalId\":\"ticket-9\"}", turn.get("environmentVariables").toString());
      assertThrows(IllegalStateException.class, () -> c.subjectId("customer-43"));
      assertThrows(IllegalStateException.class, () -> agents.conversation("agt_1", "conv_1").subjectId("customer-42"));
    }
  }

  @Test
  void anUnknownConversationNeedsItsAgent() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agents/execute", "{\"content\":\"plain\"}");
      Agents agents = new Agents(server.client());
      assertThrows(IllegalStateException.class, () -> agents.send("conv_x", "hi"));
      assertEquals("plain", agents.conversation("agt_3", "conv_x").send("hi").text());
      assertEquals("agt_3", server.last().query().get("resourceId"));
    }
  }

  @Test
  void uploadsPutWithTheExpectedContentTypeThenAttach() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      String base = server.baseUrl();
      server.onJson(
          "POST",
          "/clients/agents/generate-image-upload-link",
          "{\"uploadUrl\":\"" + base + "/upload/img\",\"s3Uri\":\"s3://bucket/img.png\",\"mimeType\":\"image/png\",\"expiresInSeconds\":300}");
      server.onJson(
          "POST",
          "/clients/agents/generate-audio-upload-link",
          "{\"uploadUrl\":\"" + base + "/upload/audio\",\"s3Uri\":\"s3://bucket/a.wav\",\"expiresInSeconds\":300}");
      server.onJson(
          "POST",
          "/clients/agents/generate-file-upload-link",
          "{\"uploadUrl\":\"" + base + "/upload/doc\",\"s3Uri\":\"s3://bucket/d.pdf\",\"mimeType\":\"application/pdf\"}");
      server.on("PUT", "/upload/*", Response.empty(200));
      server.onJson("POST", "/clients/agents/execute", REPLY);
      Agents agents = new Agents(server.client());

      UploadedFile img = agents.uploadImage("agt_1", "png-bytes".getBytes(StandardCharsets.UTF_8), ".png");
      RecordedRequest link = server.requests("POST", "/clients/agents/generate-image-upload-link").get(0);
      assertEquals("png", link.json().get("fileExtension").asText());
      assertEquals("agt_1", link.query().get("resourceId"));
      RecordedRequest put = server.requests("PUT", "/upload/img").get(0);
      assertEquals("image/png", put.header("Content-Type"));
      assertNull(put.header("Authorization"), "the signed link takes no Autessa key");
      assertArrayEquals("png-bytes".getBytes(StandardCharsets.UTF_8), put.body());

      UploadedFile audio = agents.uploadAudio("agt_1", new byte[] {1, 2});
      assertEquals("audio/wav", server.requests("PUT", "/upload/audio").get(0).header("Content-Type"));
      assertFalse(server.requests("POST", "/clients/agents/generate-audio-upload-link").get(0).json().has("fileExtension"));
      UploadedFile doc = agents.uploadFile("agt_1", new byte[] {3}, "pdf");
      assertEquals("application/pdf", server.requests("PUT", "/upload/doc").get(0).header("Content-Type"));

      agents.send("agt_1", "conv_9", "What is in these?", List.of(img, audio, doc));
      JsonNode in = server.last().json().get("input");
      assertEquals(4, in.size());
      assertEquals("IMAGE", in.at("/1/inputType").asText());
      assertEquals("s3://bucket/img.png", in.at("/1/s3Uri").asText());
      assertEquals("AUDIO", in.at("/2/inputType").asText());
      assertEquals("FILE", in.at("/3/inputType").asText());
      assertEquals("application/pdf", in.at("/3/mimeType").asText());
    }
  }

  @Test
  void aRefusedUploadAndTypedErrors() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST",
          "/clients/agents/generate-file-upload-link",
          "{\"uploadUrl\":\"" + server.baseUrl() + "/upload/x\",\"s3Uri\":\"s3://b/x\",\"mimeType\":\"text/plain\"}");
      server.on("PUT", "/upload/x", Response.text(403, "expired"));
      server.on("POST", "/clients/agents/execute-create", Response.json(401, "{\"errors\":[\"Invalid API Key\"]}"));
      Agents agents = new Agents(server.client());
      AutessaException e = assertThrows(AutessaException.class, () -> agents.uploadFile("agt_1", new byte[] {1}, "txt"));
      assertEquals(403, e.getStatus());
      assertEquals("UPLOAD_FAILED", e.getCode());
      assertThrows(AuthException.class, () -> agents.start("agt_1", "hi"));
    }
  }

  @Test
  void yourIdGoesOutOnceAndTurnOptionsAreSent() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agents/execute-create", "{\"conversationId\":\"conv_9\"}");
      server.onJson("POST", "/clients/agents/execute", REPLY);
      server.onJson("POST", "/clients/agents/revive-conversation", "{\"conversationId\":\"conv_9\",\"status\":\"IN_PROGRESS\"}");
      Agents agents = new Agents(server.client());
      String id = agents.create("agt_9", "ticket-9", Map.of("vip", true));
      agents.send(id, "one", java.util.List.of(),
          new SendOptions().environmentVariable("region", "west").promptVariable("tone", "brief").outputMode(SendOptions.OutputMode.TEXT));
      JsonNode first = server.last().json();
      assertEquals("ticket-9", first.at("/environmentVariables/externalId").asText());
      assertEquals("true", first.at("/environmentVariables/vip").asText());
      assertEquals("west", first.at("/environmentVariables/region").asText());
      assertEquals("brief", first.at("/promptTemplateVariables/tone").asText());
      assertEquals("TEXT", first.get("executionOutputMode").asText());
      agents.send(id, "two");
      assertTrue(server.last().json().path("environmentVariables").isMissingNode());
      assertTrue(server.last().json().path("executionOutputMode").isMissingNode());
      assertEquals("IN_PROGRESS", agents.conversation("agt_9", id).revive().getStatus());
    }
  }
}
