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
package com.autessa.connectors;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** One call to the service. The path is on the setup's API address, such as {@code /v2/devices}. */
public final class ServiceRequest {

  static final int DEFAULT_TIMEOUT_SECONDS = 60;

  private final String method;
  private final String path;
  private final Map<String, Object> query = new LinkedHashMap<>();
  private final Map<String, String> headers = new LinkedHashMap<>();
  private final List<Map<String, Object>> form = new ArrayList<>();
  private Object json;
  private byte[] file;
  private boolean binary;
  private Integer timeoutSeconds;

  private ServiceRequest(String method, String path) {
    this.method = Objects.requireNonNull(method, "method");
    this.path = path;
  }

  public static ServiceRequest get(String path) {
    return new ServiceRequest("GET", path);
  }

  public static ServiceRequest post(String path) {
    return new ServiceRequest("POST", path);
  }

  public static ServiceRequest put(String path) {
    return new ServiceRequest("PUT", path);
  }

  public static ServiceRequest patch(String path) {
    return new ServiceRequest("PATCH", path);
  }

  public static ServiceRequest delete(String path) {
    return new ServiceRequest("DELETE", path);
  }

  /** Adds a query parameter. {@code null} values are skipped. */
  public ServiceRequest query(String name, Object value) {
    if (value != null) query.put(name, value);
    return this;
  }

  public ServiceRequest header(String name, String value) {
    headers.put(name, value);
    return this;
  }

  /** The body, sent as JSON. */
  public ServiceRequest json(Object body) {
    this.json = body;
    return this;
  }

  /** A file as the whole body, instead of {@link #json}. Up to 25 MB. */
  public ServiceRequest file(byte[] content) {
    this.file = content.clone();
    return this;
  }

  /** Adds a field to a form (multipart/form-data), sent instead of {@link #json}. */
  public ServiceRequest formField(String name, String value) {
    form.add(part(name, "value", value));
    return this;
  }

  /** Adds a file to a form (multipart/form-data). {@code contentType} may be {@code null}. */
  public ServiceRequest formFile(String name, String fileName, String contentType, byte[] content) {
    Map<String, Object> part = part(name, "contentBase64", Base64.getEncoder().encodeToString(content));
    if (fileName != null) part.put("fileName", fileName);
    if (contentType != null) part.put("contentType", contentType);
    form.add(part);
    return this;
  }

  private static Map<String, Object> part(String name, String key, String value) {
    Map<String, Object> part = new LinkedHashMap<>();
    part.put("name", Objects.requireNonNull(name, "name"));
    part.put(key, value);
    return part;
  }

  /** Gets a file back: read it with {@link ServiceResponse#bytes()}. */
  public ServiceRequest binary() {
    this.binary = true;
    return this;
  }

  /** How long to wait for the service (default 60). */
  public ServiceRequest timeoutSeconds(int seconds) {
    this.timeoutSeconds = seconds;
    return this;
  }

  int timeoutSeconds() {
    return timeoutSeconds == null ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds;
  }

  Map<String, Object> toBody(String connectorId) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("connectorId", connectorId);
    body.put("method", method);
    if (path != null) body.put("path", path);
    if (!query.isEmpty()) body.put("query", query);
    if (!headers.isEmpty()) body.put("headers", headers);
    if (json != null) body.put("body", json);
    if (file != null) body.put("bodyBase64", Base64.getEncoder().encodeToString(file));
    if (!form.isEmpty()) body.put("form", form);
    if (binary) body.put("responseEncoding", "base64");
    if (timeoutSeconds != null) body.put("timeoutSeconds", timeoutSeconds);
    return body;
  }
}
