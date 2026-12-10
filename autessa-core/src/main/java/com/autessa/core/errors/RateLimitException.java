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

import java.time.Duration;
import java.util.Map;

/** 429: too many requests. The client already retried; wait {@link #getRetryAfter()} before trying again. */
public class RateLimitException extends AutessaException {

  private static final long serialVersionUID = 1L;

  private final Duration retryAfter;

  public RateLimitException(
      int status,
      String code,
      String message,
      String requestId,
      String hint,
      Map<String, Object> details,
      Duration retryAfter) {
    super(status, code, message, requestId, hint, details);
    this.retryAfter = retryAfter;
  }

  /** How long the server asked you to wait ({@code Retry-After}), or {@code null} when it did not say. */
  public Duration getRetryAfter() {
    return retryAfter;
  }
}
