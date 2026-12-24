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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.RequestOptions;
import com.autessa.core.testing.MockAutessaServer;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExtraHeadersTest {

  private static Map<String, String> read(String text) {
    return ExtraHeaders.fromEnv(Map.of(ExtraHeaders.ENV, text)::get);
  }

  @Test
  void readsAJsonObjectOfNamesToValues() {
    assertTrue(ExtraHeaders.fromEnv(n -> null).isEmpty());
    assertTrue(read("  ").isEmpty());
    assertEquals(Map.of("X-Example", "a b", "x-two", "2"), read("{\"X-Example\": \"a b\", \"x-two\": \"2\"}"));
  }

  /** Same cases in the JavaScript and Python SDKs. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "secret",
        "[\"secret\"]",
        "\"secret\"",
        "null",
        "{\"X-A\": \"secret\"",
        "{} secret",
        "{\"X A\": \"secret\"}",
        "{\"X-A\\r\\nX-B\": \"secret\"}",
        "{\"\": \"secret\"}",
        "{\"X-A\": \"secret\\r\\nAuthorization: x\"}",
        "{\"X-A\": \"secret\\n\"}",
        "{\"X-A\": \"secr\\u0000et\"}",
        "{\"X-A\": \" secret\"}",
        "{\"X-A\": \"\"}",
        "{\"X-A\": [\"secret\"]}",
        "{\"X-A\": 1}",
        "{\"X-A\": \"secr\\u00e9t\"}",
        "{\"X-A\": \"secret\", \"x-a\": \"secret\"}",
        "{\"authorization\": \"secret\"}",
        "{\"Proxy-Authorization\": \"secret\"}",
        "{\"Host\": \"secret\"}",
        "{\"Content-Type\": \"secret\"}",
        "{\"Content-Length\": \"secret\"}",
        "{\"Transfer-Encoding\": \"secret\"}",
        "{\"Idempotency-Key\": \"secret\"}",
        "{\"X-Autessa-Api-Key\": \"secret\"}",
        "{\"Sec-WebSocket-Key\": \"secret\"}"
      })
  void refusesWithoutShowingTheValue(String text) {
    AutessaException e =
        assertThrows(
            AutessaException.class,
            () -> AutessaClient.builder().apiKey("k:s").environment(Map.of(ExtraHeaders.ENV, text)::get).build());
    assertEquals("INVALID_HEADERS", e.getCode());
    assertTrue(e.getMessage().contains(ExtraHeaders.ENV), e.getMessage());
    assertFalse(e.getMessage().contains("secr"), e.getMessage());
    assertNull(e.getCause());
  }

  @Test
  void checksTheBuilderTheSameWay() {
    for (Map<String, String> headers : java.util.List.of(Map.of("Authorization", "secret"), Map.of("X-A", "secret\r\nX-B: 1"))) {
      AutessaException e =
          assertThrows(AutessaException.class, () -> AutessaClient.builder().apiKey("k:s").headers(headers).build());
      assertTrue(e.getMessage().contains("The headers option") && !e.getMessage().contains("secret"), e.getMessage());
    }
  }

  @Test
  void sentOnEveryRequestTheBuilderOverTheEnvironmentAndTheKeyStays() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("GET", "/a", "{}");
      Map<String, String> env = Map.of(ExtraHeaders.ENV, "{\"X-Example\": \"env\", \"X-Env\": \"1\"}");
      AutessaClient client =
          server.clientBuilder().apiKey("k:s").environment(env::get).headers(Map.of("x-example", "option")).build().forFeature("rag");
      client.get("/a", JsonNode.class);
      assertEquals("option", server.last().header("X-Example"));
      assertEquals("1", server.last().header("X-Env"));
      assertEquals("k:s", server.last().header("Authorization"));
      client.execute(
          ApiRequest.get("/a").options(RequestOptions.builder().header("X-EXAMPLE", "request").build()).build(), JsonNode.class);
      assertEquals("request", server.last().header("X-Example"));
    }
  }
}
