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

package com.autessa.core.testing;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** A canned response for the {@link MockAutessaServer}. */
public record Response(int status, String contentType, byte[] body, Map<String, String> headers) {

  public static Response json(int status, String json) {
    return new Response(status, "application/json", json.getBytes(StandardCharsets.UTF_8), new LinkedHashMap<>());
  }

  public static Response ok(String json) {
    return json(200, json);
  }

  public static Response text(int status, String text) {
    return new Response(status, "text/plain", text.getBytes(StandardCharsets.UTF_8), new LinkedHashMap<>());
  }

  public static Response empty(int status) {
    return new Response(status, null, new byte[0], new LinkedHashMap<>());
  }

  /** No answer at all: the connection is closed. */
  public static Response down() {
    return empty(0);
  }

  public Response withHeader(String name, String value) {
    Map<String, String> h = new LinkedHashMap<>(headers);
    h.put(name, value);
    return new Response(status, contentType, body, h);
  }
}
