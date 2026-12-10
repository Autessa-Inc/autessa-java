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

package com.autessa.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.PermissionException;
import com.autessa.core.errors.ToolInvocationException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

class MessagingTest {

  @Test
  void sendsSmsThroughTheTool() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/send_sms/invoke", "{\"output\":{\"messageId\":\"msg_1\"},\"isError\":false}");
      Messaging m = new Messaging(server.client());
      assertEquals("msg_1", m.sendSms("+15555550100", "Confirmed").messageId());
      JsonNode in = server.last().json().get("input");
      assertEquals("+15555550100", in.get("to").asText());
      assertFalse(in.has("from"));
      m.sendSms("+15555550100", "Hi", "+15555550199");
      assertEquals("+15555550199", server.last().json().at("/input/from").asText());
      assertTrue(server.last().header("User-Agent").endsWith("(messaging)"));
    }
  }

  @Test
  void sendsEmail() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/send_email/invoke", "{\"output\":{\"id\":\"e1\"}}");
      Messaging m = new Messaging(server.client());
      assertEquals("e1", m.sendEmail("pat@example.com", "Receipt", "<b>Thanks</b>", true).messageId());
      JsonNode in = server.last().json().get("input");
      assertEquals("Receipt", in.get("subject").asText());
      assertTrue(in.get("html").asBoolean());
      assertNull(new Messaging.MessageResult(null).messageId());
      m.sendEmail("pat@example.com", "Hi", "Plain");
      assertFalse(server.last().json().get("input").has("html"));
    }
  }

  @Test
  void toolErrorsAndPermissionErrors() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/agent-tools/send_sms/invoke", "{\"output\":\"No SMS number set up\",\"isError\":true}");
      server.on("POST", "/clients/agent-tools/send_email/invoke", Response.json(403, "{\"errors\":[\"Key may not send email\"]}"));
      Messaging m = new Messaging(server.client());
      ToolInvocationException e = assertThrows(ToolInvocationException.class, () -> m.sendSms("+15555550100", "x"));
      assertTrue(e.getErrorMessage().contains("No SMS number set up"));
      assertThrows(PermissionException.class, () -> m.sendEmail("a@example.com", "s", "b"));
    }
  }
}
