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

package com.autessa.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AuthException;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.PermissionException;
import com.autessa.core.errors.ServerException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

class KeysTest {

  @Test
  void longestPrefixWins() {
    assertEquals("Agents", Keys.keyRequirementFor("/clients/agents/ag_1/messages").feature());
    assertEquals(Keys.KeyKind.DEVELOPER, Keys.keyRequirementFor("/clients/agents/model-turn").key());
    assertTrue(Keys.keyRequirementFor("/clients/agents/model-turn?x=1").feature().startsWith("Autessa CDK"));
    assertEquals("RAG (Drive)", Keys.keyRequirementFor("/clients/autessadb-drive/search").feature());
    assertEquals("RAG (tables)", Keys.keyRequirementFor("/clients/autessadb/search").feature());
    assertEquals(Keys.KeyKind.DEPLOY, Keys.keyRequirementFor("/clients/deploy/preview").key());
    assertEquals(Keys.KeyKind.DEVELOPER, Keys.keyRequirementFor("/clients/aaf").key(), "the bare prefix matches");
    assertNull(Keys.keyRequirementFor("/clients/unknown"));
    assertNull(Keys.keyRequirementFor(null));
  }

  @Test
  void theFreeKeyNowCoversRagAgentsAndPhone() {
    // The free developer key acts as its owner, so RAG, agents and phone all take the developer key.
    for (String path : new String[] {"/clients/autessadb/query", "/clients/autessadb-drive/files",
        "/clients/agents/ag_1/messages", "/clients/agents/model-turn", "/clients/phone/numbers/search"}) {
      Keys.KeyRequirement r = Keys.keyRequirementFor(path);
      assertEquals(Keys.KeyKind.DEVELOPER, r.key(), path);
      assertTrue(r.need().contains(Keys.DEVELOPER_KEY_URL), path);
      assertTrue(!Keys.keyHintFor(path).contains("Settings > API keys with"), path);
    }
    assertTrue(Keys.keyRequirementFor("/clients/agents/ag_1").need().contains("reaches only the agents you can open"));
    assertTrue(Keys.keyRequirementFor("/clients/phone/numbers").need().contains("made by a company admin"));
    assertTrue(Keys.keyRequirementFor("/clients/agents/model-turn").need()
        .contains("A deploy key with \"Run agents locally\" also works"));
    assertEquals(Keys.KeyKind.DEPLOY, Keys.keyRequirementFor("/clients/deploy/preview").key());
  }

  @Test
  void hintsReadTheSameAsTheOtherSdks() {
    assertEquals(
        "This key can't search or read this table (RAG (tables)). Use a developer key from "
            + Keys.DEVELOPER_KEY_URL + ". It acts as you, so it reaches only the tables you can open: ask whoever owns"
            + " this table to share it with you, or ask a company admin. Older free keys don't reach tables, so create a"
            + " new one. Set it as AUTESSA_API_KEY, or pass apiKey(...) to the client builder.",
        Keys.keyHintFor("/clients/autessadb/search"));
    assertEquals(
        "Firewall needs a key. Developer keys (from Get a free API key) cover the firewall, SecurePass, evals,"
            + " synthetic data, agent tools (messaging, approvals, MCP tools), RAG (tables and Drive) and agents. Made by"
            + " a company admin, they also cover phone and running agents on Autessa's models. Get one at "
            + Keys.DEVELOPER_KEY_URL + ", or create a key in Settings > API keys that is allowed to use this feature."
            + " Set it as AUTESSA_API_KEY, or pass apiKey(...) to the client builder.",
        Keys.keyHintFor("/clients/aaf/inspect", Keys.Reason.MISSING));
    assertTrue(Keys.keyHintFor("/clients/deploy/apply").contains("Settings > Deploy keys"));
    assertNull(Keys.keyHintFor("/elsewhere"));
  }

  @Test
  void agentCardsTakeAnApiKeyWithACard() {
    assertEquals(Keys.KeyKind.API, Keys.keyRequirementFor("/clients/cards/intents").key());
    assertEquals("Agent Cards", Keys.keyRequirementFor("/clients/cards").feature(), "the bare prefix matches");
    assertEquals(
        "This key can't pay with Agent Cards (Agent Cards). Agent Cards needs an API key a company admin creates in"
            + " Settings > API keys with \"Pay with Agent Cards\" turned on, and a card bound to that key in Agent Cards."
            + " Set it as AUTESSA_API_KEY, or pass apiKey(...) to the client builder.",
        Keys.keyHintFor("/clients/cards/balance"));
  }

  @Test
  void webinarsTakeAKeyThatActsAsAPersonWithTheWebinarsPermission() {
    Keys.KeyRequirement r = Keys.keyRequirementFor("/clients/webinars/save");
    assertEquals("Webinars", r.feature());
    assertEquals(Keys.KeyKind.DEVELOPER, r.key());
    String hint = Keys.keyHintFor("/clients/webinars/list");
    assertTrue(hint.startsWith("This key can't manage webinars (Webinars)."), hint);
    assertTrue(hint.contains("Webinars turned on"), hint);
    assertTrue(hint.contains("Webinars permission"), hint);
    assertTrue(hint.contains("create a new one"), hint);
  }

  @Test
  void refusedKeysGetTheHintAndKeepTheServerMessage() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/phone/numbers", Response.json(403, "{\"errors\":[\"Not allowed\"]}"));
      server.on("GET", "/clients/aaf/events", Response.json(401, "{\"error\":{\"code\":\"X\",\"message\":\"No\",\"hint\":\"Server hint\"}}"));
      server.on("GET", "/clients/aaf/dashboard", Response.json(500, "{}"));
      AutessaClient client = server.clientBuilder().apiKey("k:s").maxAttempts(1).build();

      PermissionException p = assertThrows(PermissionException.class, () -> client.post("/clients/phone/numbers", "{}", JsonNode.class));
      assertEquals("Not allowed", p.getErrorMessage());
      assertTrue(p.getHint().startsWith("This key can't manage phone numbers (Phone)."), p.getHint());
      assertTrue(p.getHint().contains("made by a company admin"), p.getHint());
      assertTrue(p.getMessage().contains("Hint: This key can't manage phone numbers"), p.getMessage());

      AuthException a = assertThrows(AuthException.class, () -> client.get("/clients/aaf/events", JsonNode.class));
      assertEquals("Server hint", a.getHint(), "a hint the server sent wins");

      ServerException s = assertThrows(ServerException.class, () -> client.get("/clients/aaf/dashboard", JsonNode.class));
      assertNull(s.getHint(), "only 401 and 403 get a key hint");
    }
  }

  @Test
  void noKeyHintWhenTheMessageAlreadySaysWhatIsWrong() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/aaf/inspect",
          Response.json(403, "{\"errors\":[\"This API key doesn't have AAF_CONFIG_MANAGE, which this API needs.\"]}"),
          Response.json(401, "{\"errors\":[\"API Key is disabled.\"]}"),
          Response.json(403, "{\"errorCode\":\"SESSION_SUBJECT_MISMATCH\",\"errorMessage\":\"Another subjectId.\"}"),
          Response.json(401, "{\"errors\":[\"Invalid API Key.\"]}"));
      for (int n = 0; n < 3; n++) {
        assertNull(assertThrows(AutessaException.class,
            () -> server.client().post("/clients/aaf/inspect", "{}", JsonNode.class)).getHint());
      }
      // A wrong key is to be checked, not replaced.
      assertEquals("The key is wrong, or it was deleted. Use the whole key, <keyId>:<secret>. Set it as AUTESSA_API_KEY, or"
              + " pass apiKey(...) to the client builder.",
          assertThrows(AuthException.class, () -> server.client().post("/clients/aaf/inspect", "{}", JsonNode.class)).getHint());
    }
    assertTrue(Keys.keyHintFor("/clients/deploy/apply", Keys.Reason.REACH, "Invalid API Key.")
        .startsWith("The key is wrong, or it was deleted. Use the whole key. Set it in"));
  }

  @Test
  void aRefusalForOneItemSaysTheKeyMayNotUseThatItem() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/agent-tools/autessadb_search/invoke",
          Response.json(403, "{\"errors\":[\"This API key doesn't have permission to use this tool\"]}"));
      server.on("POST", "/clients/agent-tools/drive_search/invoke", Response.json(403, "{\"errors\":[\"This key can't read this Drive\"]}"));
      server.on("POST", "/clients/agent-tools/x/invoke", Response.json(403, "{\"errors\":[\"This key can't call this API.\"]}"));
      server.on("POST", "/clients/agent-tools/y/invoke", Response.json(401, "{\"errors\":[\"Not allowed for this tool\"]}"));
      AutessaClient client = server.clientBuilder().apiKey("k:s").maxAttempts(1).build();

      PermissionException tool = assertThrows(PermissionException.class,
          () -> client.post("/clients/agent-tools/autessadb_search/invoke", "{}", JsonNode.class));
      assertEquals("This key can reach Agent tools (messaging, approvals, MCP tools), but isn't allowed to use this tool."
          + " Ask whoever owns it to share it with you, or ask a company admin to give the key access in Settings > API"
          + " keys.", tool.getHint());
      PermissionException drive = assertThrows(PermissionException.class,
          () -> client.post("/clients/agent-tools/drive_search/invoke", "{}", JsonNode.class));
      assertTrue(drive.getHint().contains("isn't allowed to use this Drive"), drive.getHint());
      // Refused for the whole feature, and 401s, keep the which-key advice.
      PermissionException api = assertThrows(PermissionException.class,
          () -> client.post("/clients/agent-tools/x/invoke", "{}", JsonNode.class));
      assertTrue(api.getHint().startsWith("This key can't run agent tools"), api.getHint());
      AuthException auth = assertThrows(AuthException.class, () -> client.post("/clients/agent-tools/y/invoke", "{}", JsonNode.class));
      assertTrue(auth.getHint().startsWith("This key can't run agent tools"), auth.getHint());
    }
    assertEquals("table", Keys.deniedItem("Not allowed on THAT TABLE"));
    assertNull(Keys.deniedItem("this tooling"));
    assertNull(Keys.deniedItem(null));
    assertTrue(Keys.keyHintFor("/clients/agent-tools/x/invoke", Keys.Reason.MISSING, "this tool")
        .startsWith("Agent tools (messaging, approvals, MCP tools) needs a key."), "a missing key keeps its hint");
  }

  @Test
  void aMissingKeySaysWhereToGetOne() {
    IllegalStateException e = assertThrows(IllegalStateException.class, () -> AutessaClient.builder().environment(n -> null).build());
    assertTrue(e.getMessage().contains("AUTESSA_API_KEY"), e.getMessage());
    assertTrue(e.getMessage().contains(Keys.DEVELOPER_KEY_URL), e.getMessage());
  }
}
