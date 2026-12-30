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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns any error response into an {@link AutessaException}.
 *
 * <p>Handles every body shape the API sends:
 *
 * <ul>
 *   <li>{@code {"errors": ["message", ...]}} (most endpoints)
 *   <li>{@code {"errorCode": "...", "errorMessage": "..."}} (call redaction)
 *   <li>{@code {"error": {"code", "message", "hint", "details"}}} (coded errors)
 *   <li>anything else, including an empty or non-JSON body
 * </ul>
 *
 * <p>A 402 becomes {@link BudgetExceededException}, with the out-of-credit hint.
 */
public final class ErrorNormalizer {

  /** The hint added to a 401 "invalid api key" on a path the key table does not cover. */
  public static final String RESOURCE_KEY_HINT =
      "This key may not have access to this resource. Check that the key was created for this table, drive or"
          + " agent, and that it belongs to the same company.";

  /** Top-level fields that carry the error itself (or a framework's envelope), not details. */
  private static final java.util.Set<String> ENVELOPE = java.util.Set.of(
      "error", "errors", "errorCode", "errorMessage", "message", "hint", "code", "status", "timestamp", "path",
      "exception", "sessionToken", "deprecationWarnings");

  private ErrorNormalizer() {}

  public static AutessaException normalize(
      int status, byte[] body, String requestId, Duration retryAfter, ObjectMapper mapper) {
    return normalize(status, body, requestId, retryAfter, mapper, null);
  }

  /**
   * Like {@link #normalize(int, byte[], String, Duration, ObjectMapper)}, for a call to {@code path}: a 401 or
   * 403 gets a hint naming the feature, the key that works for it and where to set it ({@link
   * com.autessa.core.Keys}). The server's message stays the error's message, and a hint the server sent wins.
   */
  public static AutessaException normalize(
      int status, byte[] body, String requestId, Duration retryAfter, ObjectMapper mapper, String path) {
    String code = null;
    String message = null;
    String hint = null;
    Map<String, Object> details = new LinkedHashMap<>();

    JsonNode root = parse(body, mapper);
    if (root != null && root.isObject()) {
      JsonNode error = root.get("error");
      if (error != null && error.isObject()) {
        code = text(error, "code");
        message = text(error, "message");
        hint = text(error, "hint");
        JsonNode d = error.get("details");
        if (d != null && d.isObject()) {
          details.putAll(mapper.convertValue(d, Map.class));
        }
      } else if (error != null && error.isTextual() && root.has("status")) {
        // A framework-default error body: {timestamp, status, error: "Bad Request", message, path}.
        message = text(root, "message");
        if (message == null || message.isBlank()) {
          message = error.asText();
        }
      }
      if (code == null) {
        code = text(root, "errorCode");
      }
      if (message == null) {
        message = text(root, "errorMessage");
      }
      JsonNode errors = root.get("errors");
      if (errors != null && errors.isArray() && errors.size() > 0) {
        List<String> all = new ArrayList<>();
        for (JsonNode e : errors) {
          all.add(e.isTextual() ? e.asText() : e.toString());
        }
        if (message == null) {
          message = all.get(0);
        }
        details.put("errors", all);
      }
      if (hint == null) {
        hint = text(root, "hint");
      }
      if (message == null) {
        message = text(root, "message");
      }
      // Other top-level fields (for example missing chunks next to errorCode) are details too.
      for (Map.Entry<String, JsonNode> f : root.properties()) {
        if (!ENVELOPE.contains(f.getKey()) && !details.containsKey(f.getKey())) {
          details.put(f.getKey(), mapper.convertValue(f.getValue(), Object.class));
        }
      }
    } else if (body != null && body.length > 0) {
      String raw = new String(body, StandardCharsets.UTF_8).trim();
      if (!raw.isEmpty() && !raw.startsWith("<")) {
        message = raw.length() > 500 ? raw.substring(0, 500) + "..." : raw;
      }
    }

    if (message == null || message.isBlank()) {
      message = defaultMessage(status);
    }
    if (code == null || code.isBlank()) {
      code = defaultCode(status);
    }
    // Only Autessa's own error bodies get the which-key hint: an HTML or plain 403 from a proxy or the edge
    // is not about the key. Neither is a refused session: that is about the conversation.
    if ((status == 401 || status == 403) && hint == null && isAutessaErrorBody(root) && !code.startsWith("SESSION_")) {
      hint = com.autessa.core.Keys.keyHintFor(path, com.autessa.core.Keys.Reason.REACH, message, status);
    }
    if (status == 401 && hint == null && message.toLowerCase(Locale.ROOT).contains("invalid api key")) {
      hint = RESOURCE_KEY_HINT;
    }
    if (status == 402 && hint == null) {
      hint = BudgetExceededException.HINT;
    }
    if (status == 400 && hint == null && looksLikePermission(message)) {
      hint = "The key may be missing READ or WRITE access on this table.";
    }
    return build(status, code, message, requestId, hint, details, retryAfter);
  }

  /** True for the error shapes Autessa's API sends: {@code errors}, {@code errorCode}/{@code errorMessage}, or {@code error}. */
  static boolean isAutessaErrorBody(JsonNode root) {
    if (root == null || !root.isObject()) {
      return false;
    }
    JsonNode errors = root.get("errors");
    if (errors != null && errors.isArray() && errors.size() > 0) {
      return true;
    }
    if (root.hasNonNull("errorCode") || root.hasNonNull("errorMessage")) {
      return true;
    }
    JsonNode error = root.get("error");
    return error != null && (error.isObject() || (error.isTextual() && !error.asText().isBlank()));
  }

  static AutessaException build(
      int status,
      String code,
      String message,
      String requestId,
      String hint,
      Map<String, Object> details,
      Duration retryAfter) {
    if (status == 401) {
      return new AuthException(status, code, message, requestId, hint, details);
    }
    if (status == 402) {
      return new BudgetExceededException(status, code, message, requestId, hint, details);
    }
    if (status == 403) {
      return new PermissionException(status, code, message, requestId, hint, details);
    }
    if (status == 404) {
      return new NotFoundException(status, code, message, requestId, hint, details);
    }
    if (status == 429) {
      return new RateLimitException(status, code, message, requestId, hint, details, retryAfter);
    }
    if (status == 400 || status == 422) {
      return new ValidationException(status, code, message, requestId, hint, details);
    }
    if (status >= 500) {
      return new ServerException(status, code, message, requestId, hint, details);
    }
    return new AutessaException(status, code, message, requestId, hint, details);
  }

  /** The code used when the server did not send one. */
  public static String defaultCode(int status) {
    switch (status) {
      case 400:
      case 422:
        return "VALIDATION";
      case 401:
        return "UNAUTHORIZED";
      case 402:
        return BudgetExceededException.DEFAULT_CODE;
      case 403:
        return "FORBIDDEN";
      case 404:
        return "NOT_FOUND";
      case 409:
        return "CONFLICT";
      case 429:
        return "RATE_LIMITED";
      default:
        return status >= 500 ? "SERVER_ERROR" : "HTTP_" + status;
    }
  }

  private static String defaultMessage(int status) {
    switch (status) {
      case 401:
        return "The API key is missing or invalid";
      case 402:
        return "This account is out of credit";
      case 403:
        return "This key is not allowed to do this";
      case 404:
        return "Not found";
      case 429:
        return "Too many requests";
      default:
        return status >= 500 ? "The server had a problem" : "Request failed with HTTP " + status;
    }
  }

  private static boolean looksLikePermission(String message) {
    String m = message.toLowerCase(Locale.ROOT);
    return m.contains("permission") || m.contains("not authorized") || m.contains("access denied");
  }

  private static JsonNode parse(byte[] body, ObjectMapper mapper) {
    if (body == null || body.length == 0) {
      return null;
    }
    try {
      return mapper.readTree(body);
    } catch (Exception e) {
      return null;
    }
  }

  private static String text(JsonNode node, String field) {
    JsonNode v = node.get(field);
    if (v == null || v.isNull()) {
      return null;
    }
    String s = v.isTextual() ? v.asText() : v.toString();
    return s.isBlank() ? null : s;
  }
}
