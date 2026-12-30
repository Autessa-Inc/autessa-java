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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The one error type every Autessa library throws.
 *
 * <p>The server sends errors in a few different body shapes. They are all normalized into the same
 * fields here, so you only ever need to read {@link #getStatus()}, {@link #getCode()}, {@link
 * #getErrorMessage()}, {@link #getRequestId()} and {@link #getDetails()}.
 *
 * <p>Catch a subtype when you want to handle one case:
 *
 * <ul>
 *   <li>{@link AuthException} (401): the key is missing, wrong, or not allowed this resource
 *   <li>{@link PermissionException} (403): the key is valid but lacks a permission
 *   <li>{@link NotFoundException} (404)
 *   <li>{@link RateLimitException} (429): slow down; {@link RateLimitException#getRetryAfter()}
 *   <li>{@link ValidationException} (400 or 422): the request is invalid
 *   <li>{@link ServerException} (5xx)
 *   <li>{@link ApiConnectionException} ({@code ConnectionError}): no HTTP response at all (network, DNS)
 *   <li>{@link AutessaTimeoutException} ({@code TimeoutError}): a request or a wait ran out of time
 *   <li>{@link ToolInvocationException} ({@code AgentToolError}): an agent tool reported an error, or the call was stopped
 * </ul>
 *
 * <p>{@link #getHint()} carries a suggestion on how to fix the problem, when there is one.
 */
public class AutessaException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final int status;
  private final String code;
  private final String errorMessage;
  private final String requestId;
  private final String hint;
  private final Map<String, Object> details;

  public AutessaException(
      int status,
      String code,
      String message,
      String requestId,
      String hint,
      Map<String, Object> details,
      Throwable cause) {
    super(format(status, code, message, requestId, hint), cause);
    this.status = status;
    this.code = code;
    this.errorMessage = message;
    this.requestId = requestId;
    this.hint = hint;
    this.details =
        details == null
            ? Collections.emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<>(details));
  }

  public AutessaException(
      int status, String code, String message, String requestId, String hint, Map<String, Object> details) {
    this(status, code, message, requestId, hint, details, null);
  }

  /** The HTTP status, or 0 when there was no response. */
  public int getStatus() {
    return status;
  }

  /**
   * A machine-readable code: the server's code when it sent one, otherwise one derived from the
   * status (UNAUTHORIZED, FORBIDDEN, NOT_FOUND, RATE_LIMITED, VALIDATION, SERVER_ERROR).
   */
  public String getCode() {
    return code;
  }

  /** The plain-language message from the server (the first one, when there were several). */
  public String getErrorMessage() {
    return errorMessage;
  }

  /** The request id from the {@code X-Request-Id} response header, when present. Quote it to support. */
  public String getRequestId() {
    return requestId;
  }

  /** A suggestion on how to fix the problem, when there is one. */
  public String getHint() {
    return hint;
  }

  /**
   * Machine-readable facts about the failure. When the server sent several messages they are under
   * {@code "errors"}.
   */
  public Map<String, Object> getDetails() {
    return details;
  }

  private static String format(int status, String code, String message, String requestId, String hint) {
    StringBuilder sb = new StringBuilder();
    sb.append(message == null ? "Request failed" : message);
    sb.append(" (");
    if (status > 0) {
      sb.append("HTTP ").append(status).append(", ");
    }
    sb.append(code);
    if (requestId != null) {
      sb.append(", request ").append(requestId);
    }
    sb.append(')');
    if (hint != null) {
      sb.append(". Hint: ").append(hint);
    }
    return sb.toString();
  }
}
