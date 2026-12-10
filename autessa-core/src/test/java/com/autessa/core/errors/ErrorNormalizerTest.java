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

package com.autessa.core.errors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.Json;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class ErrorNormalizerTest {

  private final ObjectMapper mapper = Json.newMapper();

  private AutessaException n(int status, String body) {
    return ErrorNormalizer.normalize(
        status, body == null ? null : body.getBytes(StandardCharsets.UTF_8), "req-1", null, mapper);
  }

  @Test
  void errorsArrayShape() {
    AutessaException e = n(400, "{\"errors\":[\"tableId is required\",\"query is required\"]}");
    assertInstanceOf(ValidationException.class, e);
    assertEquals("VALIDATION", e.getCode());
    assertEquals("tableId is required", e.getErrorMessage());
    assertEquals(List.of("tableId is required", "query is required"), e.getDetails().get("errors"));
    assertEquals("req-1", e.getRequestId());
  }

  @Test
  void callRedactionShape() {
    AutessaException e = n(404, "{\"errorCode\":\"ITEM_NOT_FOUND\",\"errorMessage\":\"No such item\"}");
    assertInstanceOf(NotFoundException.class, e);
    assertEquals("ITEM_NOT_FOUND", e.getCode());
    assertEquals("No such item", e.getErrorMessage());
  }

  @Test
  void extraTopLevelFieldsAreDetails() {
    AutessaException e =
        n(422, "{\"errorCode\":\"MISSING_CHUNKS\",\"errorMessage\":\"Chunks are missing\","
            + "\"missing\":[{\"channel\":1,\"seq\":3}],\"missingSeqs\":[3]}");
    assertEquals("MISSING_CHUNKS", e.getCode());
    assertEquals(List.of(java.util.Map.of("channel", 1, "seq", 3)), e.getDetails().get("missing"));
    assertEquals(List.of(3), e.getDetails().get("missingSeqs"));
    assertTrue(!e.getDetails().containsKey("errorCode"));
  }

  @Test
  void codedErrorShapeWithHintAndDetails() {
    AutessaException e =
        n(
            422,
            "{\"error\":{\"code\":\"MISSING_CHUNKS\",\"message\":\"Chunks are missing\",\"hint\":\"Upload them\","
                + "\"details\":{\"missing\":[3,4]}}}");
    assertInstanceOf(ValidationException.class, e);
    assertEquals("MISSING_CHUNKS", e.getCode());
    assertEquals("Chunks are missing", e.getErrorMessage());
    assertEquals("Upload them", e.getHint());
    assertEquals(List.of(3, 4), e.getDetails().get("missing"));
    assertTrue(e.getMessage().contains("Hint: Upload them"));
  }

  @Test
  void frameworkDefaultShape() {
    AutessaException e =
        n(400, "{\"timestamp\":\"2026-01-01\",\"status\":400,\"error\":\"Bad Request\",\"path\":\"/x\"}");
    assertEquals("Bad Request", e.getErrorMessage());
  }

  @Test
  void invalidApiKeyGetsResourceHint() {
    AutessaException e = n(401, "{\"errors\":[\"Invalid API Key\"]}");
    assertInstanceOf(AuthException.class, e);
    assertEquals("UNAUTHORIZED", e.getCode());
    assertEquals(ErrorNormalizer.RESOURCE_KEY_HINT, e.getHint());
  }

  @Test
  void tablePermissionOn400GetsHint() {
    AutessaException e = n(400, "{\"errors\":[\"API key does not have WRITE permission on this table\"]}");
    assertInstanceOf(ValidationException.class, e);
    assertTrue(e.getHint().contains("READ or WRITE"));
  }

  @Test
  void emptyAndNonJsonBodies() {
    AutessaException empty = n(503, "");
    assertInstanceOf(ServerException.class, empty);
    assertEquals("SERVER_ERROR", empty.getCode());
    AutessaException text = n(502, "Bad gateway from upstream");
    assertEquals("Bad gateway from upstream", text.getErrorMessage());
    AutessaException html = n(504, "<html>timeout</html>");
    assertEquals("The server had a problem", html.getErrorMessage());
    AutessaException none = n(403, null);
    assertInstanceOf(PermissionException.class, none);
    assertEquals("FORBIDDEN", none.getCode());
  }

  @Test
  void otherStatusesUseTheBaseType() {
    AutessaException e = n(409, "{\"errors\":[\"busy\"]}");
    assertEquals(AutessaException.class, e.getClass());
    assertEquals("CONFLICT", e.getCode());
  }

  @Test
  void budgetCallRedactionShapeKeepsTheServerCode() {
    AutessaException e = n(402, "{\"errorCode\":\"OVER_BUDGET\",\"errorMessage\":\"Out of credit\"}");
    assertInstanceOf(BudgetExceededException.class, e);
    assertEquals("OVER_BUDGET", e.getCode());
    assertEquals("Out of credit", e.getErrorMessage());
    assertEquals("This account is out of credit. Add credit to the account, then try again.", e.getHint());
  }

  @Test
  void budgetWithoutACodeUsesBudgetExceeded() {
    AutessaException errors = n(402, "{\"errors\":[\"No credit left\"]}");
    assertInstanceOf(BudgetExceededException.class, errors);
    assertEquals("BUDGET_EXCEEDED", errors.getCode());
    assertEquals(BudgetExceededException.HINT, errors.getHint());
    AutessaException empty = n(402, "");
    assertEquals("BUDGET_EXCEEDED", empty.getCode());
    assertEquals(BudgetExceededException.HINT, empty.getHint());
  }

  @Test
  void rateLimitKeepsRetryAfter() {
    AutessaException e = ErrorNormalizer.normalize(429, new byte[0], null, Duration.ofSeconds(9), mapper);
    assertEquals(Duration.ofSeconds(9), ((RateLimitException) e).getRetryAfter());
    assertNull(e.getRequestId());
  }

  @Test
  void clientThrowsNormalizedErrorsEndToEnd() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on(
          "GET",
          "/clients/call-redaction/items/x",
          Response.json(404, "{\"errorCode\":\"NOT_FOUND\",\"errorMessage\":\"Item x not found\"}")
              .withHeader("X-Request-Id", "abc"));
      NotFoundException e =
          assertThrows(
              NotFoundException.class, () -> server.client().get("/clients/call-redaction/items/x", JsonNode.class));
      assertEquals("abc", e.getRequestId());
      assertEquals("Item x not found", e.getErrorMessage());
    }
  }

  @Test
  void keyHintOnlyForAutessaErrorBodies() {
    byte[] json = "{\"errors\":[\"This key can't call this API.\"]}".getBytes(StandardCharsets.UTF_8);
    AutessaException fromApi = ErrorNormalizer.normalize(403, json, null, null, mapper, "/clients/aaf/inspect");
    assertTrue(fromApi.getHint() != null && fromApi.getHint().startsWith("This key can't"), fromApi.getHint());

    byte[] html = "<html><body>403 Forbidden</body></html>".getBytes(StandardCharsets.UTF_8);
    assertNull(ErrorNormalizer.normalize(403, html, null, null, mapper, "/clients/aaf/inspect").getHint());
    byte[] plain = "Forbidden".getBytes(StandardCharsets.UTF_8);
    assertNull(ErrorNormalizer.normalize(401, plain, null, null, mapper, "/clients/aaf/inspect").getHint());
    assertNull(ErrorNormalizer.normalize(403, new byte[0], null, null, mapper, "/clients/aaf/inspect").getHint());
  }
}
