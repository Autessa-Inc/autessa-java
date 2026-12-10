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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One API call: method, path, query, and an optional body. Build it with the static helpers, then
 * pass it to {@link com.autessa.core.AutessaClient#execute(ApiRequest, Class)}.
 */
public final class ApiRequest {

  private final String method;
  private final String path;
  private final Map<String, String> query;
  private final Object jsonBody;
  private final byte[] rawBody;
  private final String contentType;
  private final RequestOptions options;

  private ApiRequest(Builder b) {
    this.method = b.method;
    this.path = b.path;
    this.query = Collections.unmodifiableMap(new LinkedHashMap<>(b.query));
    this.jsonBody = b.jsonBody;
    this.rawBody = b.rawBody;
    this.contentType = b.contentType;
    this.options = b.options == null ? RequestOptions.none() : b.options;
  }

  public static Builder get(String path) {
    return new Builder("GET", path);
  }

  public static Builder post(String path) {
    return new Builder("POST", path);
  }

  public static Builder put(String path) {
    return new Builder("PUT", path);
  }

  public static Builder delete(String path) {
    return new Builder("DELETE", path);
  }

  public String method() {
    return method;
  }

  public String path() {
    return path;
  }

  public Map<String, String> query() {
    return query;
  }

  /** An object serialized as JSON, or {@code null}. */
  public Object jsonBody() {
    return jsonBody;
  }

  /** Raw bytes sent as-is, or {@code null}. */
  public byte[] rawBody() {
    return rawBody;
  }

  public String contentType() {
    return contentType;
  }

  public RequestOptions options() {
    return options;
  }

  public static final class Builder {
    private final String method;
    private final String path;
    private final Map<String, String> query = new LinkedHashMap<>();
    private Object jsonBody;
    private byte[] rawBody;
    private String contentType;
    private RequestOptions options;

    private Builder(String method, String path) {
      if (path == null || !path.startsWith("/")) {
        throw new IllegalArgumentException("path must start with '/': " + path);
      }
      this.method = method;
      this.path = path;
    }

    /** Adds a query parameter. {@code null} values are skipped. */
    public Builder query(String name, Object value) {
      if (value != null) {
        query.put(name, String.valueOf(value));
      }
      return this;
    }

    public Builder json(Object body) {
      this.jsonBody = body;
      this.rawBody = null;
      this.contentType = "application/json";
      return this;
    }

    public Builder body(byte[] body, String contentType) {
      this.rawBody = body;
      this.jsonBody = null;
      this.contentType = contentType;
      return this;
    }

    public Builder multipart(Multipart multipart) {
      return body(multipart.toBytes(), multipart.contentType());
    }

    public Builder options(RequestOptions options) {
      this.options = options;
      return this;
    }

    public ApiRequest build() {
      return new ApiRequest(this);
    }
  }
}
