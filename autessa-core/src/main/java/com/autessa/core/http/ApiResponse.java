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

import java.net.http.HttpHeaders;
import java.nio.charset.StandardCharsets;

/** A raw HTTP response: status, headers and body bytes. */
public final class ApiResponse {

  private final int status;
  private final HttpHeaders headers;
  private final byte[] body;

  public ApiResponse(int status, HttpHeaders headers, byte[] body) {
    this.status = status;
    this.headers = headers;
    this.body = body == null ? new byte[0] : body;
  }

  public int status() {
    return status;
  }

  public HttpHeaders headers() {
    return headers;
  }

  public byte[] body() {
    return body;
  }

  public String bodyText() {
    return new String(body, StandardCharsets.UTF_8);
  }

  /** The {@code X-Request-Id} header, or {@code null}. */
  public String requestId() {
    return headers.firstValue("X-Request-Id").orElse(null);
  }
}
