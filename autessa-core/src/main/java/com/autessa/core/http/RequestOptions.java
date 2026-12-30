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

package com.autessa.core.http;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Per-call overrides. Every field is optional. */
public final class RequestOptions {

  private static final RequestOptions NONE = new RequestOptions(null, null, null, null, Map.of());

  private final String idempotencyKey;
  private final Duration timeout;
  private final Duration totalTimeout;
  private final Integer maxAttempts;
  private final Map<String, String> headers;

  private RequestOptions(String idempotencyKey, Duration timeout, Duration totalTimeout, Integer maxAttempts,
      Map<String, String> headers) {
    this.idempotencyKey = idempotencyKey;
    this.timeout = timeout;
    this.totalTimeout = totalTimeout;
    this.maxAttempts = maxAttempts;
    this.headers = Collections.unmodifiableMap(headers);
  }

  public static RequestOptions none() {
    return NONE;
  }

  public static Builder builder() {
    return new Builder();
  }

  /** The {@code Idempotency-Key} to send on a POST. When unset, a random UUID is used. */
  public String idempotencyKey() {
    return idempotencyKey;
  }

  /** The longest one try may take, or {@code null} for the client's own. */
  public Duration timeout() {
    return timeout;
  }

  /** The longest the whole request may take, with its tries and the waits between them, or {@code null} for no such limit. */
  public Duration totalTimeout() {
    return totalTimeout;
  }

  public Integer maxAttempts() {
    return maxAttempts;
  }

  public Map<String, String> headers() {
    return headers;
  }

  public static final class Builder {
    private String idempotencyKey;
    private Duration timeout;
    private Duration totalTimeout;
    private Integer maxAttempts;
    private final Map<String, String> headers = new LinkedHashMap<>();

    /** Reuse the same key to make a retried POST (even from another process) run only once. */
    public Builder idempotencyKey(String key) {
      this.idempotencyKey = key;
      return this;
    }

    /** The longest one try may take. Default: the client's own timeout. */
    public Builder timeout(Duration timeout) {
      this.timeout = timeout;
      return this;
    }

    /** The longest the whole request may take, with its tries and the waits between them. Default: no such limit. */
    public Builder totalTimeout(Duration totalTimeout) {
      this.totalTimeout = totalTimeout;
      return this;
    }

    public Builder maxAttempts(int maxAttempts) {
      this.maxAttempts = maxAttempts;
      return this;
    }

    public Builder header(String name, String value) {
      headers.put(name, value);
      return this;
    }

    public RequestOptions build() {
      return new RequestOptions(idempotencyKey, timeout, totalTimeout, maxAttempts, new LinkedHashMap<>(headers));
    }
  }
}
