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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.ApiConnectionException;
import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.errors.BudgetExceededException;
import com.autessa.core.errors.RateLimitException;
import com.autessa.core.errors.ServerException;
import com.autessa.core.errors.ValidationException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.RequestOptions;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AutessaClientTest {

  private MockAutessaServer server;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void sendsKeyWithoutBearerAndUserAgent() {
    server.onJson("GET", "/clients/aaf/events", "{\"events\":[]}");
    AutessaClient client = server.clientBuilder().apiKey("Bearer abc:def").build().forFeature("firewall");
    client.get("/clients/aaf/events", JsonNode.class);
    RecordedRequest r = server.last();
    assertEquals("abc:def", r.header("Authorization"));
    assertTrue(r.header("User-Agent").startsWith("autessa-java/"));
    assertTrue(r.header("User-Agent").endsWith("(firewall)"));
    assertNull(r.header("Idempotency-Key"), "GET has no idempotency key");
  }

  @Test
  void readsAFirewallConfigNobodySavedAndWordsFromANewerServer() {
    String config = "{\"config\":{\"autessaAgentId\":\"a1\",\"settings\":{},\"effective\":{\"status\":\"OFF\"},\"version\":0,"
        + "\"companyVerificationMethods\":[\"AUTHENTICATOR_CODE\",\"BY_LETTER\"],\"warnings\":[{\"code\":\"NEW_ONE\"}],\"later\":1}}";
    server.onJson("POST", "/clients/aaf/configs/get", config);
    AutessaClient client = server.clientBuilder().apiKey("abc:def").build();
    assertEquals(config, client.post("/clients/aaf/configs/get", Map.of("autessaAgentId", "a1"), JsonNode.class).toString());
    server.onJson("POST", "/clients/aaf/verification-settings/get", "{\"effective\":{\"methods\":[\"BY_LETTER\"]},\"later\":1}");
    assertEquals(java.util.List.of("BY_LETTER"), client.post("/clients/aaf/verification-settings/get", Map.of(),
        com.autessa.generated.model.VerificationSettingsResponse.class).getEffective().getMethods());
  }

  @Test
  void readsKeyAndBaseUrlFromEnvironment() {
    server.onJson("GET", "/ping", "{}");
    Map<String, String> env =
        Map.of(AutessaClient.ENV_API_KEY, "envKey:secret", AutessaClient.ENV_BASE_URL, server.baseUrl() + "/");
    AutessaClient client = AutessaClient.builder().environment(env::get).build();
    assertEquals(server.baseUrl(), client.baseUrl());
    client.get("/ping", JsonNode.class);
    assertEquals("envKey:secret", server.last().header("Authorization"));
  }

  @Test
  void defaultsToProductionBaseUrl() {
    AutessaClient client = AutessaClient.builder().apiKey("k:s").environment(n -> null).build();
    assertEquals("https://api.autessa.com", client.baseUrl());
  }

  @Test
  void missingKeyFailsFastWithAPlainMessage() {
    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> AutessaClient.builder().environment(n -> null).build());
    assertTrue(e.getMessage().contains("AUTESSA_API_KEY"));
  }

  @Test
  void everyPostGetsAnIdempotencyKeyReusedAcrossRetries() {
    server.on(
        "POST",
        "/clients/aaf/inspect",
        Response.json(503, "{\"errors\":[\"busy\"]}"),
        Response.json(502, "{}"),
        Response.ok("{\"action\":\"ALLOW\"}"));
    JsonNode res = server.client().post("/clients/aaf/inspect", Map.of("sessionId", "s1"), JsonNode.class);
    assertEquals("ALLOW", res.get("action").asText());
    List<RecordedRequest> calls = server.requests("POST", "/clients/aaf/inspect");
    assertEquals(3, calls.size());
    String key = calls.get(0).header("Idempotency-Key");
    assertNotNull(key);
    assertEquals(36, key.length(), "a UUID");
    for (RecordedRequest r : calls) {
      assertEquals(key, r.header("Idempotency-Key"));
    }
    assertEquals(2, server.sleeps().size());
  }

  @Test
  void callerCanSetTheIdempotencyKey() {
    server.onJson("POST", "/x", "{}");
    server.client().execute(
        ApiRequest.post("/x").json(Map.of()).options(RequestOptions.builder().idempotencyKey("my-key").build()).build());
    assertEquals("my-key", server.last().header("Idempotency-Key"));
  }

  @Test
  void honorsRetryAfterSeconds() {
    server.on(
        "GET",
        "/r",
        Response.json(429, "{\"errors\":[\"slow down\"]}").withHeader("Retry-After", "3"),
        Response.ok("{}"));
    server.client().get("/r", JsonNode.class);
    assertEquals(List.of(Duration.ofSeconds(3)), server.sleeps());
  }

  @Test
  void givesUpAfterFiveAttemptsAndKeepsTheRequestId() {
    server.on("GET", "/down", Response.json(503, "{\"errors\":[\"down\"]}").withHeader("X-Request-Id", "req-123"));
    ServerException e = assertThrows(ServerException.class, () -> server.client().get("/down", JsonNode.class));
    assertEquals(5, server.requests("GET", "/down").size());
    assertEquals(503, e.getStatus());
    assertEquals("req-123", e.getRequestId());
    assertEquals("down", e.getErrorMessage());
    assertEquals(4, server.sleeps().size());
    for (Duration d : server.sleeps()) {
      assertTrue(d.toMillis() <= 8000, "backoff is capped");
    }
  }

  @Test
  void rateLimitAfterRetriesCarriesRetryAfter() {
    server.on("GET", "/rl", Response.json(429, "{}").withHeader("Retry-After", "1"));
    RateLimitException e =
        assertThrows(RateLimitException.class, () -> server.clientBuilder().maxAttempts(2).build().get("/rl", JsonNode.class));
    assertEquals(Duration.ofSeconds(1), e.getRetryAfter());
    assertEquals(2, server.requests().size());
  }

  @Test
  void doesNotRetry500Or400() {
    server.on("GET", "/e500", Response.json(500, "{\"errors\":[\"boom\"]}"));
    server.on("POST", "/e400", Response.json(400, "{\"errors\":[\"bad field\"]}"));
    assertThrows(ServerException.class, () -> server.client().get("/e500", JsonNode.class));
    assertThrows(ValidationException.class, () -> server.client().post("/e400", Map.of(), JsonNode.class));
    assertEquals(2, server.requests().size());
    assertTrue(server.sleeps().isEmpty());
  }

  @Test
  void neverRetries402() {
    server.on("GET", "/budget", Response.json(402, "{\"errorCode\":\"OVER_BUDGET\",\"errorMessage\":\"Out of credit\"}"));
    server.on("POST", "/budget", Response.json(402, "{\"error\":{\"message\":\"Out of credit\"}}"));
    BudgetExceededException get =
        assertThrows(BudgetExceededException.class, () -> server.client().get("/budget", JsonNode.class));
    assertEquals("OVER_BUDGET", get.getCode());
    BudgetExceededException post =
        assertThrows(BudgetExceededException.class, () -> server.client().post("/budget", Map.of(), JsonNode.class));
    assertEquals("BUDGET_EXCEEDED", post.getCode());
    assertEquals(BudgetExceededException.HINT, post.getHint());
    assertEquals(2, server.requests().size());
    assertTrue(server.sleeps().isEmpty());
  }

  @Test
  void maxAttemptsOneTurnsRetriesOff() {
    server.on("GET", "/once", Response.json(503, "{}"));
    assertThrows(ServerException.class, () -> server.clientBuilder().maxAttempts(1).build().get("/once", JsonNode.class));
    assertEquals(1, server.requests().size());
  }

  @Test
  void addsResourceIdFromTableIdOrAgentId() {
    server.onJson("POST", "/clients/autessadb/search", "{}");
    server.onJson("POST", "/clients/autessadb-drive/ls", "{}");
    server.onJson("POST", "/clients/agents/execute", "{}");
    server.onJson("POST", "/clients/aaf/inspect", "{}");
    AutessaClient c = server.client();
    c.post("/clients/autessadb/search", Map.of("tableId", "tbl_1", "query", "q"), JsonNode.class);
    assertEquals("tbl_1", server.last().query().get("resourceId"));
    c.post("/clients/autessadb-drive/ls", Map.of("tableId", 42), JsonNode.class);
    assertEquals("42", server.last().query().get("resourceId"));
    c.post("/clients/agents/execute", Map.of("agentId", "ag_9", "conversationId", "c"), JsonNode.class);
    assertEquals("ag_9", server.last().query().get("resourceId"));
    c.post("/clients/aaf/inspect", Map.of("tableId", "tbl_1"), JsonNode.class);
    assertFalse(server.last().query().containsKey("resourceId"), "only table, drive and agent paths");
  }

  @Test
  void explicitResourceIdWins() {
    server.onJson("POST", "/clients/autessadb/query", "{}");
    server.client().execute(
        ApiRequest.post("/clients/autessadb/query").query("resourceId", "explicit").json(Map.of("tableId", "t")).build());
    assertEquals("explicit", server.last().query().get("resourceId"));
  }

  @Test
  void encodesQueryParameters() {
    server.onJson("GET", "/q", "{}");
    server.client().execute(ApiRequest.get("/q").query("externalId", "a b&c").query("skip", null).build());
    assertEquals("a b&c", server.last().query().get("externalId"));
    assertFalse(server.last().query().containsKey("skip"));
  }

  @Test
  void networkErrorsAreRetriedThenThrowConnectionError() {
    String deadUrl = server.baseUrl();
    server.close();
    AutessaClient c = AutessaClient.builder().apiKey("k:s").baseUrl(deadUrl).environment(n -> null).sleeper(d -> {}).build();
    ApiConnectionException e = assertThrows(ApiConnectionException.class, () -> c.get("/x", JsonNode.class));
    assertEquals(0, e.getStatus());
    assertEquals("CONNECTION_ERROR", e.getCode());
    server = MockAutessaServer.start(); // for tearDown
  }

  @Test
  void aTotalTimeoutCoversEveryTryAndTheWaitsBetweenThem() throws Exception {
    // It takes every connection and never answers.
    try (ServerSocket silent = new ServerSocket(0, 200, InetAddress.getLoopbackAddress())) {
      AtomicInteger waits = new AtomicInteger();
      AutessaClient c = AutessaClient.builder().apiKey("k:s").environment(n -> null).maxAttempts(100)
          .baseUrl("http://127.0.0.1:" + silent.getLocalPort()).timeout(Duration.ofMillis(100))
          .sleeper(d -> waits.incrementAndGet()).build();
      long began = System.nanoTime();
      AutessaTimeoutException e = assertThrows(AutessaTimeoutException.class, () -> c.execute(ApiRequest.get("/x")
          .options(RequestOptions.builder().totalTimeout(Duration.ofSeconds(9)).build()).build()));
      assertTrue(e.getMessage().contains("in time"), e.getMessage());
      assertTrue(Duration.ofNanos(System.nanoTime() - began).compareTo(Duration.ofSeconds(20)) < 0);
      assertTrue(waits.get() > 0);
      // One try may not take longer than what is left either.
      AutessaClient patient = AutessaClient.builder().apiKey("k:s").environment(n -> null).baseUrl(c.baseUrl()).build();
      began = System.nanoTime();
      assertThrows(AutessaTimeoutException.class, () -> patient.execute(ApiRequest.get("/x")
          .options(RequestOptions.builder().totalTimeout(Duration.ofMillis(200)).build()).build()));
      assertTrue(Duration.ofNanos(System.nanoTime() - began).compareTo(Duration.ofSeconds(10)) < 0);
    }
  }

  @Test
  void givesUpWithTheLastAnswerWhenThereIsNoTimeLeftToWait() {
    server.on("GET", "/x", Response.json(503, "{\"errors\":[\"busy\"]}").withHeader("Retry-After", "20"));
    ServerException e = assertThrows(ServerException.class, () -> server.client().execute(ApiRequest.get("/x")
        .options(RequestOptions.builder().totalTimeout(Duration.ofSeconds(5)).build()).build()));
    assertEquals("busy", e.getErrorMessage());
    assertEquals(List.of(), server.sleeps());
  }

  @Test
  void parsesRetryAfterHttpDate() {
    assertNull(AutessaClient.parseRetryAfter("soon"));
    assertEquals(Duration.ZERO, AutessaClient.parseRetryAfter("Wed, 21 Oct 2015 07:28:00 GMT"));
    assertEquals(Duration.ofSeconds(7), AutessaClient.parseRetryAfter(" 7 "));
  }

  @Test
  void emptyBodyMapsToEmptyJson() {
    server.on("DELETE", "/d", Response.empty(204));
    JsonNode n = server.client().execute(ApiRequest.delete("/d").build(), JsonNode.class);
    assertTrue(n.isObject());
  }
}
