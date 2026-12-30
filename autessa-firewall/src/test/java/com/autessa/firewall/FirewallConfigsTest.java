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

package com.autessa.firewall;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.ServerException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.FirewallConfig;
import com.autessa.generated.model.FirewallConfigDeleteResponse;
import com.autessa.generated.model.FirewallConfigWhichRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Agents' firewall configs: add, change, read, list and delete. */
class FirewallConfigsTest {

  private static final String CONFIGS = "/clients/aaf/configs/";
  private static final FirewallConfigWhichRequest SHOP = new FirewallConfigWhichRequest().firewallId("fw_1");

  private MockAutessaServer server;
  private Firewall.Configs configs;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    configs = new Firewall(server.client()).configs();
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  private void sent(String body) throws IOException {
    assertEquals(new ObjectMapper().readTree(body), server.last().json());
  }

  @Test
  void createAddsAnExternalAgentAndGivesItsFirewallId() throws IOException {
    server.onJson("POST", CONFIGS + "create", "{\"config\":{\"firewallId\":\"fw_1\",\"version\":1,\"warnings\":[{\"code\":\"NEW_ONE\"}]}}");
    FirewallConfig config = configs.create("Shop", Map.of("userInputs", Map.of("promptInjection", "BLOCK"))).getConfig();
    assertEquals("fw_1", config.getFirewallId());
    assertEquals(1, config.getVersion());
    assertEquals("NEW_ONE", config.getWarnings().get(0).getCode());
    sent("{\"config\":{\"userInputs\":{\"promptInjection\":\"BLOCK\"},\"name\":\"Shop\"}}");
  }

  @Test
  void saveSendsOnlyWhatIsGivenAndNullAsNull() throws IOException {
    server.onJson("POST", CONFIGS + "save", "{\"config\":{\"version\":2}}");
    Map<String, Object> inputs = new HashMap<>();
    inputs.put("promptInjection", null);
    Map<String, Object> settings = new HashMap<>();
    settings.put("userInputs", inputs);
    settings.put("destinations", null);
    assertEquals(2, configs.save(new FirewallConfigWhichRequest().firewallId("fw_1").name("New name"), settings).getConfig().getVersion());
    sent("{\"config\":{\"userInputs\":{\"promptInjection\":null},\"destinations\":null,\"firewallId\":\"fw_1\",\"name\":\"New name\"}}");
    configs.save(new FirewallConfigWhichRequest().autessaAgentId("a1"),
        Map.of("destinations", Map.of("websites", Map.of("list", List.of()))), 0);
    sent("{\"config\":{\"destinations\":{\"websites\":{\"list\":[]}},\"autessaAgentId\":\"a1\"},\"version\":0}");
  }

  @Test
  void aSaveThatSomeoneElseWasAheadOfThrowsWhatTheServerSays() {
    String message = "Someone else changed userInputs.promptInjection since you opened this config. Read it again, then save.";
    server.on("POST", CONFIGS + "save", Response.json(409, "{\"errors\":[\"" + message + "\"]}"));
    AutessaException e = assertThrows(AutessaException.class,
        () -> configs.save(SHOP, Map.of("userInputs", Map.of("promptInjection", "BLOCK")), 3));
    assertEquals(409, e.getStatus());
    assertEquals(message, e.getErrorMessage());
  }

  @Test
  void whatWouldFailTheSecondTimeIsSentOnce() {
    for (String path : List.of("create", "save", "delete")) {
      server.on("POST", CONFIGS + path, Response.json(503, "{\"errors\":[\"busy\"]}"));
    }
    assertThrows(ServerException.class, () -> configs.create("Shop", null));
    assertThrows(ServerException.class, () -> configs.save(SHOP, Map.of(), 0));
    assertThrows(ServerException.class, () -> configs.delete(SHOP));
    assertEquals(3, server.requests().size());
    assertThrows(ServerException.class, () -> configs.save(SHOP, Map.of()));
    assertTrue(server.requests().size() > 4);
  }

  @Test
  void getReadsAnAgentThatNeverHadAConfig() throws IOException {
    server.onJson("POST", CONFIGS + "get", "{\"config\":{\"autessaAgentId\":\"a1\",\"settings\":{},\"effective\":{\"status\":\"OFF\"},"
        + "\"version\":0,\"companyVerificationMethods\":[\"BY_LETTER\"],\"later\":1}}");
    FirewallConfig config = configs.get(new FirewallConfigWhichRequest().autessaAgentId("a1")).getConfig();
    assertEquals(0, config.getVersion());
    assertEquals(Map.of(), config.getSettings());
    assertEquals(Map.of("status", "OFF"), config.getEffective());
    assertNull(config.getUpdatedAt());
    assertEquals(List.of("BY_LETTER"), config.getCompanyVerificationMethods());
    sent("{\"autessaAgentId\":\"a1\"}");
  }

  @Test
  void listAndDelete() throws IOException {
    server.onJson("POST", CONFIGS + "list", "{\"configs\":[{\"firewallId\":\"fw_1\"},{\"autessaAgentId\":\"a1\"}]}");
    assertEquals(2, configs.list().getConfigs().size());
    sent("{}");
    server.onJson("POST", CONFIGS + "delete", "{\"deleted\":true,\"phoneNumbers\":[\"+12065550100\"],\"warning\":\"Calls still come through.\"}");
    FirewallConfigDeleteResponse deleted = configs.delete(new FirewallConfigWhichRequest().name("Shop"));
    assertTrue(deleted.getDeleted());
    assertEquals(List.of("+12065550100"), deleted.getPhoneNumbers());
    sent("{\"name\":\"Shop\"}");
  }
}
