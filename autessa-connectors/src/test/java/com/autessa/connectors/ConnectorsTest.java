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
package com.autessa.connectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ConnectorsTest {

  private static final String ROOT = "/autessa_poweruser/connectors/";
  private static final String CUSTOM = ROOT + "custom-api/";
  private static final String CONNECTION = "{\"connectorId\":\"cn_1\",\"connectorName\":\"NinjaOne\",\"isActive\":true,\"needsReconnect\":false}";
  private static final String SETUP = "{\"providerId\":\"p_1\",\"name\":\"NinjaOne\",\"method\":\"CLIENT_CREDENTIALS\",\"isOwner\":true}";

  private MockAutessaServer server;
  private Connectors connectors;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    connectors = new Connectors(server.client());
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void createsASetupSharesItConnectsAndCallsTheService() {
    server.onJson("POST", CUSTOM + "setup-create", "{\"provider\":" + SETUP + "}");
    server.onJson("POST", CUSTOM + "set-access", "{\"applied\":true}");
    server.onJson("POST", CUSTOM + "connect", "{\"connector\":" + CONNECTION + "}");
    server.onJson("POST", CUSTOM + "request", "{\"status\":200,\"headers\":{},\"body\":\"[1]\"}");

    Setup setup = connectors.setups().create(SetupInput.of("NinjaOne", "CLIENT_CREDENTIALS").secret("s").scopes(null));
    assertTrue(setup.isOwner());
    assertEquals("{\"name\":\"NinjaOne\",\"method\":\"CLIENT_CREDENTIALS\",\"secret\":\"s\"}", server.last().bodyText());
    connectors.setups().share("p_1", List.of(AccessChange.team("t_1", "READ"), AccessChange.company(null)));
    assertEquals(
        "{\"providerId\":\"p_1\",\"changes\":[{\"principal\":{\"type\":\"TEAM\",\"id\":\"t_1\"},\"level\":\"READ\"},"
            + "{\"principal\":{\"type\":\"COMPANY\"},\"level\":null}],\"mode\":\"MERGE\"}",
        server.last().bodyText());
    ConnectResult result = connectors.connect("p_1", "Main");
    assertNull(result.authorizationUrl());
    assertEquals("{\"providerId\":\"p_1\",\"connectorName\":\"Main\"}", server.last().bodyText());

    ServiceResponse res = connectors.request(result.connection().connectorId(), ServiceRequest.get("/v2/devices").query("pageSize", 5));
    assertTrue(res.ok());
    assertEquals("[1]", res.body());
    assertEquals(
        "{\"connectorId\":\"cn_1\",\"method\":\"GET\",\"path\":\"/v2/devices\",\"query\":{\"pageSize\":5}}", server.last().bodyText());
  }

  @Test
  void givesBackTheServicesOwnErrorAndNeverSendsTwice() {
    server.on("POST", CUSTOM + "request",
        Response.json(200, "{\"status\":404,\"headers\":{},\"body\":\"nope\"}"),
        Response.json(502, "{\"errors\":[\"No answer.\"]}"));
    ServiceResponse res = connectors.request("cn_1", ServiceRequest.get("/x"));
    assertFalse(res.ok());
    assertEquals(404, res.status());
    Map<String, Object> body = new HashMap<>();
    body.put("assignee", null);
    assertThrows(AutessaException.class, () -> connectors.request("cn_1", ServiceRequest.post("/orders").json(body)));
    assertTrue(server.last().bodyText().contains("\"body\":{\"assignee\":null}"));
    assertEquals(2, server.requests().size());
  }

  @Test
  void sendsFilesAndFormsAndGivesAFileBack() {
    server.onJson("POST", CUSTOM + "request", "{\"status\":200,\"headers\":{},\"body\":\"AAH/\",\"bodyEncoding\":\"base64\"}");
    ServiceResponse res = connectors.request("cn_1", ServiceRequest.post("/files").file(new byte[] {0, 1, -1}).binary());
    org.junit.jupiter.api.Assertions.assertArrayEquals(new byte[] {0, 1, -1}, res.bytes());
    assertEquals(
        "{\"connectorId\":\"cn_1\",\"method\":\"POST\",\"path\":\"/files\",\"bodyBase64\":\"AAH/\",\"responseEncoding\":\"base64\"}",
        server.last().bodyText());
    connectors.request("cn_1", ServiceRequest.post("/up").formField("note", "hi").formFile("doc", "a.txt", null, "hello".getBytes()));
    assertTrue(server.last().bodyText().endsWith(
        "\"form\":[{\"name\":\"note\",\"value\":\"hi\"},{\"name\":\"doc\",\"contentBase64\":\"aGVsbG8=\",\"fileName\":\"a.txt\"}]}"));
  }

  @Test
  void connectsWithThePersonsOwnKey() {
    server.onJson("POST", CUSTOM + "connect", "{\"connector\":" + CONNECTION + "}");
    server.onJson("POST", CUSTOM + "reconnect", "{\"connector\":" + CONNECTION + "}");
    connectors.connect("p_1", null, new OwnCredentials("me", "mine"));
    assertEquals("{\"providerId\":\"p_1\",\"clientId\":\"me\",\"secret\":\"mine\"}", server.last().bodyText());
    connectors.reconnect("cn_1", OwnCredentials.of("new"));
    assertEquals("{\"connectorId\":\"cn_1\",\"secret\":\"new\"}", server.last().bodyText());
    assertFalse(OwnCredentials.of("new").toString().contains("new"));
  }

  @Test
  void listsReadsAndDeletesWithTheConnectorType() {
    server.onJson("POST", ROOT + "all", "{\"connectors\":[" + CONNECTION + "]}");
    server.onJson("POST", ROOT + "get", "{\"connector\":" + CONNECTION + "}");
    server.onJson("POST", ROOT + "delete", "{\"message\":\"ok\"}");
    assertEquals("NinjaOne", connectors.list().get(0).connectorName());
    assertEquals("{\"connectorType\":\"CUSTOM_API\"}", server.last().bodyText());
    assertEquals("cn_1", connectors.get(" cn_1 ").connectorId());
    connectors.delete("cn_1");
    assertEquals("{\"connectorId\":\"cn_1\",\"connectorType\":\"CUSTOM_API\"}", server.last().bodyText());
  }

  @Test
  void givesASignInAddressAndNeedsIds() {
    server.onJson("POST", CUSTOM + "connect", "{\"authorizationUrl\":\"https://login.example.com\"}");
    ConnectResult result = connectors.connect("p_1");
    assertEquals("https://login.example.com", result.authorizationUrl());
    assertNull(result.connection());
    assertThrows(IllegalArgumentException.class, () -> connectors.request(" ", ServiceRequest.get("/x")));
    assertThrows(IllegalArgumentException.class, () -> AccessChange.team(null, "READ"));
  }
}
