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

package com.autessa.phone;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.PermissionException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.ExternalAgentRouting;
import com.autessa.generated.model.PhoneNumber;
import com.autessa.generated.model.PhoneSearchRequest;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import org.junit.jupiter.api.Test;

class PhoneTest {

  private static final String NUMBER =
      "{\"numberId\":\"pn_1\",\"phoneNumber\":\"+12065550100\",\"routing\":{\"routingType\":\"EXTERNAL_AGENT\"}}";

  @Test
  void setupAssistantSearchesThenBuys() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/phone/numbers/search", "{\"available\":[{\"phoneNumber\":\"+12065550100\"}]}");
      server.onJson("POST", "/clients/phone/numbers/purchase", NUMBER);
      PhoneNumber n =
          new Phone(server.client())
              .setupAssistant(AssistantSetup.externalAgent("wss://agent.example.com/calls").areaCode("206").greeting("Hi!"));
      assertEquals("+12065550100", n.getPhoneNumber());
      JsonNode search = server.requests("POST", "/clients/phone/numbers/search").get(0).json();
      assertEquals("206", search.get("areaCode").asText());
      assertEquals("VOICE", search.at("/capabilities/0").asText());
      JsonNode buy = server.last().json();
      assertEquals("+12065550100", buy.get("phoneNumber").asText());
      assertEquals("EXTERNAL_AGENT", buy.at("/routing/routingType").asText());
      assertEquals("wss://agent.example.com/calls", buy.at("/routing/externalAgent/url").asText());
      assertEquals("TEXT", buy.at("/routing/externalAgent/mode").asText());
      assertEquals("Hi!", buy.at("/routing/greeting").asText());
    }
  }

  @Test
  void setupAssistantWithNoNumbersExplains() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/phone/numbers/search", "{\"available\":[]}");
      IllegalStateException e =
          assertThrows(
              IllegalStateException.class,
              () -> new Phone(server.client()).setupAssistant(AssistantSetup.agent("ag_1").areaCode("907")));
      assertTrue(e.getMessage().contains("907"));
    }
  }

  @Test
  void routingAndListing() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/phone/numbers/pn_1/routing", NUMBER);
      server.on(
          "GET",
          "/clients/phone/numbers",
          req ->
              req.query().containsKey("cursor")
                  ? Response.ok("{\"items\":[{\"numberId\":\"pn_2\",\"phoneNumber\":\"+12065550101\"}]}")
                  : Response.ok("{\"items\":[" + NUMBER + "],\"nextCursor\":\"c\"}"));
      Phone phone = new Phone(server.client());
      phone.connectExternalAgent("pn_1", "wss://agent.example.com/a", ExternalAgentRouting.ModeEnum.AUDIO);
      assertEquals("AUDIO", server.last().json().at("/externalAgent/mode").asText());
      phone.connectExternalAgent("pn_1", new ExternalAgentRouting().url(java.net.URI.create("wss://agent.example.com/a"))
          .mode(ExternalAgentRouting.ModeEnum.TEXT).firewallId("fw_support").redactAfterCall(true));
      JsonNode routed = server.last().json().get("externalAgent");
      assertEquals("fw_support", routed.get("firewallId").asText());
      assertEquals(4, routed.size());
      phone.routeToAgent("pn_1", "ag_7");
      assertEquals("AGENT", server.last().json().get("routingType").asText());
      assertEquals("ag_7", server.last().json().get("agentId").asText());
      assertEquals(List.of("pn_1", "pn_2"), phone.listNumbers().stream().map(PhoneNumber::getNumberId).toList());
    }
  }

  @Test
  void purchaseNeedsPermission() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/phone/numbers/purchase", Response.json(403, "{\"errors\":[\"Needs PHONE_MANAGE\"]}"));
      assertThrows(PermissionException.class, () -> new Phone(server.client()).purchaseNumber("+12065550100", null));
      server.onJson("POST", "/clients/phone/numbers/search", "{}");
      assertTrue(new Phone(server.client()).searchNumbers(new PhoneSearchRequest()).isEmpty());
    }
  }

  @Test
  void callProtocolRoundTrip() {
    CallProtocol.Message start =
        CallProtocol.parse(
            "{\"event\":\"start\",\"callId\":\"c1\",\"from\":\"+15555550100\",\"to\":\"+12065550100\",\"sampleRateHz\":8000,"
                + "\"encoding\":\"mulaw\",\"auth\":\"s3cret\"}");
    CallProtocol.Start s = assertInstanceOf(CallProtocol.Start.class, start);
    assertEquals("s3cret", s.auth());
    CallProtocol.Media m = assertInstanceOf(CallProtocol.Media.class, CallProtocol.parse("{\"event\":\"media\",\"seq\":4,\"payloadB64\":\"AQID\"}"));
    assertArrayEquals(new byte[] {1, 2, 3}, m.audio());
    assertEquals("5", ((CallProtocol.Dtmf) CallProtocol.parse("{\"event\":\"dtmf\",\"digit\":\"5\"}")).digit());
    assertEquals("greeting-done", ((CallProtocol.Mark) CallProtocol.parse("{\"event\":\"mark\",\"name\":\"greeting-done\"}")).name());
    CallProtocol.Prompt p = (CallProtocol.Prompt) CallProtocol.parse("{\"event\":\"prompt\",\"text\":\"hola\",\"final\":false}");
    assertFalse(p.isFinal());
    assertInstanceOf(CallProtocol.Stop.class, CallProtocol.parse("{\"event\":\"stop\",\"reason\":\"hangup\"}"));
    assertInstanceOf(CallProtocol.Unknown.class, CallProtocol.parse("{\"event\":\"future\"}"));
    assertEquals("{\"event\":\"media\",\"payloadB64\":\"AQID\"}", CallProtocol.media(new byte[] {1, 2, 3}));
    assertEquals("{\"event\":\"text\",\"text\":\"Hi\",\"final\":true}", CallProtocol.text("Hi", true));
    assertEquals("{\"event\":\"transfer\",\"to\":\"+15555550123\"}", CallProtocol.transfer("+15555550123"));
    assertEquals("{\"event\":\"clear\"}", CallProtocol.clear());
    assertEquals("{\"event\":\"mark\",\"name\":\"m1\"}", CallProtocol.mark("m1"));
    assertEquals("{\"event\":\"hangup\"}", CallProtocol.hangup());
    assertThrows(IllegalArgumentException.class, () -> CallProtocol.parse("not json"));
    CallProtocol.ErrorEvent err =
        assertInstanceOf(
            CallProtocol.ErrorEvent.class,
            CallProtocol.parse("{\"event\":\"error\",\"code\":\"TRANSFER_NOT_ALLOWED\",\"message\":\"+15555550199 is not on the transfer list\"}"));
    assertEquals("TRANSFER_NOT_ALLOWED", err.code());
    assertEquals("+15555550199 is not on the transfer list", err.message());
    assertTrue(err.isTransferNotAllowed());
  }

  @Test
  void refusedTransferReachesTheListenerAndTheCallGoesOn() {
    java.util.List<String> events = new java.util.ArrayList<>();
    CallProtocol.Listener agent =
        new CallProtocol.Listener() {
          @Override
          public void onPrompt(CallProtocol.Prompt p) {
            events.add("prompt:" + p.text());
          }

          @Override
          public void onTransferNotAllowed(CallProtocol.ErrorEvent e) {
            events.add("refused:" + e.message());
          }

          @Override
          public void onError(CallProtocol.ErrorEvent e) {
            events.add("error:" + e.code());
          }
        };
    CallProtocol.dispatch("{\"event\":\"prompt\",\"text\":\"Transfer me\",\"final\":true}", agent);
    CallProtocol.Message m =
        CallProtocol.dispatch(
            "{\"event\":\"error\",\"code\":\"TRANSFER_NOT_ALLOWED\",\"message\":\"That number is not allowed\"}", agent);
    CallProtocol.dispatch("{\"event\":\"error\",\"code\":\"SOMETHING_ELSE\",\"message\":\"x\"}", agent);
    CallProtocol.dispatch("{\"event\":\"prompt\",\"text\":\"OK, never mind\",\"final\":true}", agent);
    assertInstanceOf(CallProtocol.ErrorEvent.class, m);
    assertEquals(
        java.util.List.of("prompt:Transfer me", "refused:That number is not allowed", "error:SOMETHING_ELSE", "prompt:OK, never mind"),
        events);

    java.util.List<String> fallback = new java.util.ArrayList<>();
    CallProtocol.dispatch(
        "{\"event\":\"error\",\"code\":\"TRANSFER_NOT_ALLOWED\",\"message\":\"no\"}",
        new CallProtocol.Listener() {
          @Override
          public void onError(CallProtocol.ErrorEvent e) {
            fallback.add(e.code());
          }
        });
    assertEquals(java.util.List.of("TRANSFER_NOT_ALLOWED"), fallback, "onTransferNotAllowed defaults to onError");
  }
}
