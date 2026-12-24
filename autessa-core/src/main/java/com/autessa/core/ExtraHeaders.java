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

import com.autessa.core.errors.AutessaException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Extra headers for every API request, from {@code AUTESSA_EXTRA_HEADERS} or {@link
 * AutessaClient.Builder#headers}: for a proxy or gateway in front of the API that needs a header of
 * its own. An error names the header and never its value, which can be a secret.
 */
public final class ExtraHeaders {

  /** The environment variable with extra headers: a JSON object of header names to values. */
  public static final String ENV = "AUTESSA_EXTRA_HEADERS";

  private static final String EXAMPLE = "{\"X-Example\": \"value\"}";
  private static final Pattern NAME = Pattern.compile("[A-Za-z0-9!#$%&'*+.^_`|~-]+");

  /** Printable ASCII on one line, with no space at either end. */
  private static final Pattern VALUE = Pattern.compile("[\\x21-\\x7e](?:[\\x20-\\x7e\\t]*[\\x21-\\x7e])?");

  /** Set by the client for each request. An extra one would break the request or change who it signs in as. */
  private static final Set<String> RESERVED =
      Set.of(
          "authorization", "connection", "content-length", "content-type", "expect", "host", "idempotency-key",
          "keep-alive", "proxy-authorization", "proxy-connection", "te", "trailer", "transfer-encoding", "upgrade",
          "x-autessa-api-key");

  private ExtraHeaders() {}

  /** The headers in {@code AUTESSA_EXTRA_HEADERS}, checked. Empty when it isn't set. */
  public static Map<String, String> fromEnv(Function<String, String> env) {
    String text = env.apply(ENV);
    if (text == null || text.isBlank()) {
      return Map.of();
    }
    JsonNode parsed = null;
    try {
      parsed = Json.newMapper().reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text);
    } catch (JsonProcessingException e) {
      // Not passed on: the parser's own message can quote the text.
    }
    if (parsed == null || !parsed.isObject()) {
      throw invalid(ENV + " must be a JSON object of header names to values, like " + EXAMPLE + ".");
    }
    Map<String, String> headers = new LinkedHashMap<>();
    parsed.properties().forEach(e -> headers.put(e.getKey(), e.getValue().isTextual() ? e.getValue().textValue() : null));
    return check(headers, ENV);
  }

  /** The environment's extra headers with the client's own over them, by name in any letter case. */
  static Map<String, String> resolve(Function<String, String> env, Map<String, String> option) {
    Map<String, String> merged = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    merged.putAll(fromEnv(env));
    merged.putAll(check(option, "The headers option"));
    return Collections.unmodifiableMap(merged);
  }

  private static Map<String, String> check(Map<String, String> headers, String source) {
    Map<String, String> seen = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    headers.forEach(
        (name, value) -> {
          if (name == null || !NAME.matcher(name).matches()) {
            throw invalid(source + " has a name that is not a valid header name.");
          }
          String lower = name.toLowerCase(Locale.ROOT);
          if (RESERVED.contains(lower) || lower.startsWith("sec-")) {
            throw invalid(source + " can't set " + name + ".");
          }
          if (seen.containsKey(name)) {
            throw invalid(source + " sets " + name + " twice.");
          }
          if (value == null || !VALUE.matcher(value).matches()) {
            throw invalid(
                source + ": the value of " + name + " must be plain ASCII text on one line, with no space at either end.");
          }
          seen.put(name, value);
        });
    return seen;
  }

  private static AutessaException invalid(String message) {
    return new AutessaException(0, "INVALID_HEADERS", message, null, null, null);
  }
}
