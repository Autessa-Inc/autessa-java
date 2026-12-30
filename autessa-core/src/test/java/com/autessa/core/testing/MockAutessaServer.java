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

import com.autessa.core.AutessaClient;
import com.autessa.core.http.Sleeper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A tiny local HTTP server for tests (JDK {@code HttpServer}, loopback only). Register canned
 * responses per method and path, then read back what the client sent.
 */
public final class MockAutessaServer implements AutoCloseable {

  public static final String TEST_KEY = "testKeyId:testSecret";

  private final HttpServer server;
  private final List<RecordedRequest> requests = Collections.synchronizedList(new ArrayList<>());
  private final List<Route> routes = Collections.synchronizedList(new ArrayList<>());
  private final List<Duration> sleeps = Collections.synchronizedList(new ArrayList<>());

  private MockAutessaServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/", this::handle);
    server.start();
  }

  public static MockAutessaServer start() {
    try {
      return new MockAutessaServer();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  public String baseUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  /** A client pointed at this server, with a test key and instant (recorded) sleeps. */
  public AutessaClient client() {
    return clientBuilder().build();
  }

  public AutessaClient.Builder clientBuilder() {
    Sleeper recording = sleeps::add;
    return AutessaClient.builder()
        .apiKey(TEST_KEY)
        .baseUrl(baseUrl())
        .sleeper(recording)
        .environment(name -> null);
  }

  /** The waits the client asked for (retries and polling), in order. */
  public List<Duration> sleeps() {
    return new ArrayList<>(sleeps);
  }

  /**
   * Responds to {@code method path} (path without the query). Several responses are served in order;
   * the last one repeats.
   */
  public MockAutessaServer on(String method, String path, Response... responses) {
    Route r = new Route(method, path, null);
    for (Response resp : responses) {
      r.queue.add(resp);
    }
    routes.add(0, r);
    return this;
  }

  /** Responds with a function of the request. */
  public MockAutessaServer on(String method, String path, Function<RecordedRequest, Response> fn) {
    routes.add(0, new Route(method, path, fn));
    return this;
  }

  public MockAutessaServer onJson(String method, String path, String json) {
    return on(method, path, Response.json(200, json));
  }

  public List<RecordedRequest> requests() {
    return new ArrayList<>(requests);
  }

  public List<RecordedRequest> requests(String method, String path) {
    List<RecordedRequest> out = new ArrayList<>();
    for (RecordedRequest r : requests()) {
      if (r.method().equals(method) && r.path().equals(path)) {
        out.add(r);
      }
    }
    return out;
  }

  public RecordedRequest last() {
    synchronized (requests) {
      if (requests.isEmpty()) {
        throw new AssertionError("No request was received");
      }
      return requests.get(requests.size() - 1);
    }
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private void handle(HttpExchange ex) throws IOException {
    try (ex) {
      byte[] body = ex.getRequestBody().readAllBytes();
      Map<String, String> headers = new LinkedHashMap<>();
      ex.getRequestHeaders().forEach((k, v) -> headers.put(k.toLowerCase(java.util.Locale.ROOT), String.join(",", v)));
      String rawQuery = ex.getRequestURI().getRawQuery();
      RecordedRequest rec =
          new RecordedRequest(ex.getRequestMethod(), ex.getRequestURI().getPath(), parseQuery(rawQuery), headers, body);
      requests.add(rec);
      Response resp = null;
      synchronized (routes) {
        for (Route r : routes) {
          if (r.method.equals(rec.method()) && r.matches(rec.path())) {
            resp = r.next(rec);
            break;
          }
        }
      }
      if (resp == null) {
        resp = Response.json(404, "{\"errors\":[\"No mock for " + rec.method() + " " + rec.path() + "\"]}");
      }
      if (resp.status() == 0) {
        return; // closes the connection without an answer
      }
      resp.headers().forEach((k, v) -> ex.getResponseHeaders().add(k, v));
      if (resp.contentType() != null) {
        ex.getResponseHeaders().set("Content-Type", resp.contentType());
      }
      byte[] out = resp.body();
      ex.sendResponseHeaders(resp.status(), out.length == 0 ? -1 : out.length);
      if (out.length > 0) {
        try (OutputStream os = ex.getResponseBody()) {
          os.write(out);
        }
      }
    }
  }

  private static Map<String, String> parseQuery(String raw) {
    Map<String, String> q = new LinkedHashMap<>();
    if (raw == null || raw.isEmpty()) {
      return q;
    }
    for (String pair : raw.split("&")) {
      int i = pair.indexOf('=');
      String k = URLDecoder.decode(i < 0 ? pair : pair.substring(0, i), StandardCharsets.UTF_8);
      String v = i < 0 ? "" : URLDecoder.decode(pair.substring(i + 1), StandardCharsets.UTF_8);
      q.put(k, v);
    }
    return q;
  }

  private static final class Route {
    final String method;
    final String path;
    final Function<RecordedRequest, Response> fn;
    final Deque<Response> queue = new ArrayDeque<>();

    Route(String method, String path, Function<RecordedRequest, Response> fn) {
      this.method = method;
      this.path = path;
      this.fn = fn;
    }

    boolean matches(String requestPath) {
      if (path.endsWith("*")) {
        return requestPath.startsWith(path.substring(0, path.length() - 1));
      }
      return path.equals(requestPath);
    }

    Response next(RecordedRequest req) {
      if (fn != null) {
        return fn.apply(req);
      }
      return queue.size() > 1 ? queue.poll() : queue.peek();
    }
  }
}
