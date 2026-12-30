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

import com.autessa.core.errors.ApiConnectionException;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.ErrorNormalizer;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.ApiResponse;
import com.autessa.core.http.RequestOptions;
import com.autessa.core.http.RetryPolicy;
import com.autessa.core.http.Sleeper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * The Autessa API client. Every feature library (firewall, redact, rag, ...) is built on one of these.
 *
 * <pre>{@code
 * AutessaClient client = AutessaClient.fromEnv();          // reads AUTESSA_API_KEY
 * AutessaClient custom = AutessaClient.builder()
 *     .apiKey("keyId:secret")
 *     .timeout(Duration.ofSeconds(60))
 *     .build();
 * }</pre>
 *
 * <p>What it does for you on every call:
 *
 * <ul>
 *   <li>sends your key in the {@code Authorization} header (no {@code Bearer} prefix)
 *   <li>adds an {@code Idempotency-Key} (a random UUID) to every POST, so POSTs can be retried safely
 *   <li>retries 429, 502, 503, 504 and network errors with backoff, honoring {@code Retry-After}
 *   <li>adds {@code ?resourceId=} to table, drive and agent calls from the body's {@code tableId} or
 *       {@code agentId}
 *   <li>turns every error response into an {@link AutessaException} subtype; a 401 or 403 says which key
 *       works for the feature ({@link Keys})
 *   <li>never follows redirects, so your key is only sent to the base URL
 * </ul>
 *
 * <p>Instances are immutable and thread-safe. Create one and share it.
 */
public final class AutessaClient {

  public static final String DEFAULT_BASE_URL = "https://api.autessa.com";
  public static final String ENV_API_KEY = "AUTESSA_API_KEY";
  public static final String ENV_BASE_URL = "AUTESSA_BASE_URL";
  public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

  private static final String[] RESOURCE_ID_PATHS = {
    "/clients/autessadb/", "/clients/autessadb-drive/", "/clients/agents/"
  };
  private static final String[] RESOURCE_ID_FIELDS = {"tableId", "agentId"};

  private final String apiKey;
  private final String baseUrl;
  private final String feature;
  private final Map<String, String> extraHeaders;
  private final Duration timeout;
  private final RetryPolicy retryPolicy;
  private final Sleeper sleeper;
  private final HttpClient http;
  private final ObjectMapper mapper;
  /** Signs every request when set (RFC 9421, {@code sig-b1}); null = requests are sent exactly as before. */
  private final com.autessa.core.signing.RequestSigningKey signingKey;

  private AutessaClient(
      String apiKey,
      String baseUrl,
      String feature,
      Map<String, String> extraHeaders,
      Duration timeout,
      RetryPolicy retryPolicy,
      Sleeper sleeper,
      HttpClient http,
      ObjectMapper mapper,
      com.autessa.core.signing.RequestSigningKey signingKey) {
    this.apiKey = apiKey;
    this.baseUrl = baseUrl;
    this.feature = feature;
    this.extraHeaders = extraHeaders;
    this.timeout = timeout;
    this.retryPolicy = retryPolicy;
    this.sleeper = sleeper;
    this.http = http;
    this.mapper = mapper;
    this.signingKey = signingKey;
  }

  public static Builder builder() {
    return new Builder();
  }

  /** A client configured from {@code AUTESSA_API_KEY} and (optionally) {@code AUTESSA_BASE_URL}. */
  public static AutessaClient fromEnv() {
    return builder().build();
  }

  /**
   * The same client, labeled with a feature name in its {@code User-Agent}. Feature libraries call
   * this; you rarely need to.
   */
  public AutessaClient forFeature(String featureName) {
    return new AutessaClient(
        apiKey, baseUrl, featureName, extraHeaders, timeout, retryPolicy, sleeper, http, mapper, signingKey);
  }

  public String baseUrl() {
    return baseUrl;
  }

  public String feature() {
    return feature;
  }

  public Duration timeout() {
    return timeout;
  }

  public RetryPolicy retryPolicy() {
    return retryPolicy;
  }

  /** The sleeper used for retries and {@code waitFor...} polling. */
  public Sleeper sleeper() {
    return sleeper;
  }

  /** The JSON mapper used for every request and response. */
  public ObjectMapper json() {
    return mapper;
  }

  public String userAgent() {
    return "autessa-java/" + Version.get() + " (" + feature + ")";
  }

  // ---------------------------------------------------------------- convenience calls

  public <T> T get(String path, Class<T> type) {
    return execute(ApiRequest.get(path).build(), type);
  }

  public <T> T post(String path, Object body, Class<T> type) {
    return execute(ApiRequest.post(path).json(body).build(), type);
  }

  /** Converts a parsed value (a map or {@link JsonNode}) into a typed model. */
  public <T> T convert(Object value, Class<T> type) {
    return value == null ? null : mapper.convertValue(value, type);
  }

  // ---------------------------------------------------------------- execution

  /** Sends the request and maps a JSON response body onto {@code type}. */
  public <T> T execute(ApiRequest request, Class<T> type) {
    return read(execute(request), mapper.constructType(type));
  }

  public <T> T execute(ApiRequest request, TypeReference<T> type) {
    return read(execute(request), mapper.constructType(type));
  }

  /**
   * Sends the request with retries and returns the raw response. Non-2xx responses throw an {@link
   * AutessaException}.
   */
  public ApiResponse execute(ApiRequest request) {
    Objects.requireNonNull(request, "request");
    RequestOptions options = request.options();
    byte[] body = request.rawBody();
    Map<String, String> query = new LinkedHashMap<>(request.query());
    if (request.jsonBody() != null) {
      JsonNode tree = mapper.valueToTree(request.jsonBody());
      injectResourceId(request.path(), tree, query);
      try {
        body = mapper.writeValueAsBytes(tree);
      } catch (IOException e) {
        throw new IllegalArgumentException("Could not serialize the request body", e);
      }
    }
    String idempotencyKey = null;
    if ("POST".equals(request.method())) {
      idempotencyKey =
          options.idempotencyKey() != null ? options.idempotencyKey() : UUID.randomUUID().toString();
    }
    int maxAttempts = options.maxAttempts() != null ? options.maxAttempts() : retryPolicy.maxAttempts();
    HttpRequest httpRequest = buildHttpRequest(request, query, body, idempotencyKey, options);
    Deadline deadline = options.totalTimeout() == null ? null : new Deadline(options.totalTimeout());

    for (int attempt = 1; ; attempt++) {
      HttpResponse<byte[]> response;
      try {
        // A fresh signature (nonce, created) on every attempt: the server refuses a reused nonce.
        HttpRequest toSend = signingKey == null ? httpRequest : signed(httpRequest, body);
        response = deadline == null ? http.send(toSend, HttpResponse.BodyHandlers.ofByteArray())
            : sendWithin(toSend, deadline.left());
      } catch (java.net.http.HttpTimeoutException e) {
        Duration wait = retryPolicy.backoff(attempt, null);
        if (attempt < maxAttempts && inTime(deadline, wait)) {
          sleeper.sleep(wait);
          continue;
        }
        throw new com.autessa.core.errors.AutessaTimeoutException(
            "No response from " + baseUrl + " in time: " + e.getMessage(), e);
      } catch (IOException e) {
        Duration wait = retryPolicy.backoff(attempt, null);
        if (attempt < maxAttempts && inTime(deadline, wait)) {
          sleeper.sleep(wait);
          continue;
        }
        throw new ApiConnectionException(
            "Could not reach " + baseUrl + ": " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()),
            e);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new ApiConnectionException("Interrupted while calling " + baseUrl, e);
      }
      ApiResponse apiResponse = new ApiResponse(response.statusCode(), response.headers(), response.body());
      int status = apiResponse.status();
      if (status >= 200 && status < 300) {
        return apiResponse;
      }
      Duration retryAfter = parseRetryAfter(apiResponse.headers().firstValue("Retry-After").orElse(null));
      if (attempt < maxAttempts && retryPolicy.isRetryableStatus(status)) {
        Duration wait = retryPolicy.backoff(attempt, retryAfter);
        if (inTime(deadline, wait)) {
          sleeper.sleep(wait);
          continue;
        }
      }
      throw ErrorNormalizer.normalize(status, apiResponse.body(), apiResponse.requestId(), retryAfter, mapper, request.path());
    }
  }

  /** When a request with a total timeout has to be done. */
  private static final class Deadline {
    private final long began = System.nanoTime();
    private final Duration total;

    Deadline(Duration total) {
      this.total = total;
    }

    Duration left() {
      Duration left = total.minusNanos(System.nanoTime() - began);
      return left.compareTo(Duration.ofMillis(1)) < 0 ? Duration.ofMillis(1) : left;
    }
  }

  /** Whether there is time left to try again after this wait. */
  private static boolean inTime(Deadline deadline, Duration wait) {
    return deadline == null || wait.compareTo(deadline.left()) < 0;
  }

  /** Sends one try, and stops waiting for its whole answer after {@code limit}. Its own timeout counts too. */
  private HttpResponse<byte[]> sendWithin(HttpRequest request, Duration limit) throws IOException, InterruptedException {
    CompletableFuture<HttpResponse<byte[]>> answer = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
    try {
      return answer.get(limit.toNanos(), TimeUnit.NANOSECONDS);
    } catch (TimeoutException e) {
      throw new java.net.http.HttpTimeoutException("no answer in time");
    } catch (ExecutionException e) {
      if (e.getCause() instanceof IOException io) {
        throw io;
      }
      throw new IOException(e.getCause());
    } finally {
      answer.cancel(true); // does nothing once it is done
    }
  }

  /** {@code request} plus the four signature headers, over the exact bytes it sends. */
  private HttpRequest signed(HttpRequest request, byte[] body) {
    URI uri = request.uri();
    String authority = uri.getPort() == -1 ? uri.getHost() : uri.getHost() + ":" + uri.getPort();
    Map<String, String> sig;
    try {
      sig =
          signingKey.signRequest(
              request.method(), authority, uri.getRawPath(), uri.getRawQuery() == null ? "" : uri.getRawQuery(), body);
    } catch (RuntimeException e) {
      throw new AutessaException(
          0, "SIGNING_FAILED", "Could not sign the request: " + e.getMessage(), null, null, null, e);
    }
    HttpRequest.Builder b = HttpRequest.newBuilder(request, (name, value) -> true);
    sig.forEach(b::setHeader);
    return b.build();
  }

  private HttpRequest buildHttpRequest(
      ApiRequest request, Map<String, String> query, byte[] body, String idempotencyKey, RequestOptions options) {
    StringBuilder url = new StringBuilder(baseUrl).append(request.path());
    if (!query.isEmpty()) {
      char sep = request.path().contains("?") ? '&' : '?';
      for (Map.Entry<String, String> e : query.entrySet()) {
        url.append(sep).append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        sep = '&';
      }
    }
    HttpRequest.Builder b =
        HttpRequest.newBuilder(URI.create(url.toString()))
            .timeout(options.timeout() != null ? options.timeout() : timeout)
            .header("Authorization", apiKey)
            .header("User-Agent", userAgent())
            .header("Accept", "application/json");
    extraHeaders.forEach(b::setHeader);
    if (idempotencyKey != null) {
      b.header("Idempotency-Key", idempotencyKey);
    }
    for (Map.Entry<String, String> h : options.headers().entrySet()) {
      b.setHeader(h.getKey(), h.getValue());
    }
    HttpRequest.BodyPublisher publisher =
        body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(body);
    if (body != null && request.contentType() != null) {
      b.header("Content-Type", request.contentType());
    }
    b.method(request.method(), publisher);
    return b.build();
  }

  private static void injectResourceId(String path, JsonNode body, Map<String, String> query) {
    if (query.containsKey("resourceId") || !(body instanceof ObjectNode)) {
      return;
    }
    for (String prefix : RESOURCE_ID_PATHS) {
      if (path.startsWith(prefix)) {
        for (String field : RESOURCE_ID_FIELDS) {
          JsonNode id = body.get(field);
          if (id != null && !id.isNull() && !id.asText().isEmpty()) {
            query.put("resourceId", id.asText());
            return;
          }
        }
        return;
      }
    }
  }

  private <T> T read(ApiResponse response, JavaType type) {
    if (type.getRawClass() == ApiResponse.class) {
      @SuppressWarnings("unchecked")
      T same = (T) response;
      return same;
    }
    if (type.getRawClass() == Void.class) {
      return null;
    }
    if (type.getRawClass() == byte[].class) {
      @SuppressWarnings("unchecked")
      T bytes = (T) response.body();
      return bytes;
    }
    if (response.body().length == 0) {
      return type.getRawClass() == JsonNode.class ? mapper.convertValue(mapper.createObjectNode(), type) : null;
    }
    try {
      return mapper.readValue(response.body(), type);
    } catch (IOException e) {
      throw new AutessaException(
          response.status(),
          "INVALID_RESPONSE",
          "The response could not be read as " + type.getRawClass().getSimpleName() + ": " + e.getMessage(),
          response.requestId(),
          null,
          null,
          e);
    }
  }

  static Duration parseRetryAfter(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String v = value.trim();
    try {
      return Duration.ofSeconds(Long.parseLong(v));
    } catch (NumberFormatException ignored) {
      // Not seconds: try an HTTP date.
    }
    try {
      ZonedDateTime when = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME);
      Duration d = Duration.between(ZonedDateTime.now(when.getZone()), when);
      return d.isNegative() ? Duration.ZERO : d;
    } catch (Exception ignored) {
      return null;
    }
  }

  private static String encode(String s) {
    return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
  }

  /** Builds an {@link AutessaClient}. Anything you do not set falls back to the environment, then defaults. */
  public static final class Builder {
    private String apiKey;
    private String baseUrl;
    private String feature = "core";
    private Map<String, String> headers = Map.of();
    private Duration timeout = DEFAULT_TIMEOUT;
    private RetryPolicy retryPolicy = RetryPolicy.defaults();
    private Sleeper sleeper = Sleeper.SYSTEM;
    private HttpClient httpClient;
    private ObjectMapper mapper;
    private Function<String, String> env = System::getenv;
    private com.autessa.core.signing.RequestSigningKey requestSigningKey;
    private String requestSigningKeyText;

    /** Your key ({@code keyId:secret}) or a temporary credential. Default: env {@code AUTESSA_API_KEY}. */
    public Builder apiKey(String apiKey) {
      this.apiKey = apiKey;
      return this;
    }

    /** Default: env {@code AUTESSA_BASE_URL}, else {@code https://api.autessa.com}. */
    public Builder baseUrl(String baseUrl) {
      this.baseUrl = baseUrl;
      return this;
    }

    /** Per-request timeout. Default 30 seconds. Long operations are jobs you poll instead. */
    public Builder timeout(Duration timeout) {
      this.timeout = Objects.requireNonNull(timeout, "timeout");
      return this;
    }

    public Builder retryPolicy(RetryPolicy retryPolicy) {
      this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
      return this;
    }

    /** Total attempts per request, including the first. Default 5; use 1 to turn retries off. */
    public Builder maxAttempts(int maxAttempts) {
      this.retryPolicy = retryPolicy.withMaxAttempts(maxAttempts);
      return this;
    }

    public Builder sleeper(Sleeper sleeper) {
      this.sleeper = Objects.requireNonNull(sleeper, "sleeper");
      return this;
    }

    /** Bring your own {@link HttpClient} (proxy, SSL context, executor). */
    public Builder httpClient(HttpClient httpClient) {
      this.httpClient = httpClient;
      return this;
    }

    public Builder objectMapper(ObjectMapper mapper) {
      this.mapper = mapper;
      return this;
    }

    /** The label in the {@code User-Agent} header. */
    public Builder feature(String feature) {
      this.feature = Objects.requireNonNull(feature, "feature");
      return this;
    }

    /**
     * Extra headers on every request to Autessa, for example for a proxy in front of it. Added to the
     * ones in env {@code AUTESSA_EXTRA_HEADERS} (a JSON object of names to values); for the same
     * header, these win. They can't set {@code Authorization} or the headers the client sets for each
     * request, such as {@code Content-Type}.
     */
    public Builder headers(Map<String, String> headers) {
      this.headers = new java.util.LinkedHashMap<>(Objects.requireNonNull(headers, "headers"));
      return this;
    }

    /**
     * Signs every request with this {@code sig-b1} key (RFC 9421, Autessa Identity "Request signatures"). Default:
     * env {@code AUTESSA_REQUEST_SIGNING_KEY}. Unset, requests are sent exactly as before. Register the key's public
     * key for your API key first ({@code autessa api-keys signing-key}). Needs {@code
     * org.bouncycastle:bcprov-jdk18on} on the class path.
     */
    public Builder requestSigningKey(com.autessa.core.signing.RequestSigningKey key) {
      this.requestSigningKey = Objects.requireNonNull(key, "key");
      this.requestSigningKeyText = null;
      return this;
    }

    /** {@link #requestSigningKey(com.autessa.core.signing.RequestSigningKey)} from the key's JSON or a file path. */
    public Builder requestSigningKey(String jsonOrPath) {
      this.requestSigningKeyText = Objects.requireNonNull(jsonOrPath, "jsonOrPath");
      this.requestSigningKey = null;
      return this;
    }

    /** Where to read environment variables from. Default {@link System#getenv(String)}. */
    public Builder environment(Function<String, String> env) {
      this.env = Objects.requireNonNull(env, "env");
      return this;
    }

    public AutessaClient build() {
      String key = firstNonBlank(apiKey, env.apply(ENV_API_KEY));
      if (key == null) {
        throw new IllegalStateException(
            "No Autessa API key. Set the " + ENV_API_KEY + " environment variable or call .apiKey(...). Developer keys"
                + " (from Get a free API key) cover the firewall, SecurePass, evals, synthetic data, agent tools, RAG and"
                + " agents, and phone when a company admin made the key: get one at " + Keys.DEVELOPER_KEY_URL + ".");
      }
      key = key.trim();
      if (key.regionMatches(true, 0, "Bearer ", 0, 7)) {
        key = key.substring(7).trim();
      }
      String url = firstNonBlank(baseUrl, env.apply(ENV_BASE_URL), DEFAULT_BASE_URL);
      while (url.endsWith("/")) {
        url = url.substring(0, url.length() - 1);
      }
      HttpClient http = httpClient;
      if (http == null) {
        HttpClient.Builder hb =
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER);
        if (url.toLowerCase(Locale.ROOT).startsWith("http://")) {
          hb.version(HttpClient.Version.HTTP_1_1);
        }
        http = hb.build();
      }
      com.autessa.core.signing.RequestSigningKey signer = requestSigningKey;
      if (signer == null) {
        String text = firstNonBlank(requestSigningKeyText, env.apply(com.autessa.core.signing.RequestSigningKey.ENV));
        if (text != null) {
          try {
            signer = com.autessa.core.signing.RequestSigningKey.load(text);
          } catch (IllegalArgumentException | IllegalStateException e) {
            // Names the problem, never the key.
            throw new AutessaException(
                0,
                "INVALID_SIGNING_KEY",
                "The request signing key could not be loaded: " + e.getMessage(),
                null,
                null,
                null,
                e);
          }
        }
      }
      return new AutessaClient(
          key, url, feature, ExtraHeaders.resolve(env, headers), timeout, retryPolicy, sleeper, http,
          mapper != null ? mapper : Json.newMapper(), signer);
    }

    private static String firstNonBlank(String... values) {
      for (String v : values) {
        if (v != null && !v.isBlank()) {
          return v;
        }
      }
      return null;
    }
  }
}
