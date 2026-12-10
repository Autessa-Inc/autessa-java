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

package com.autessa.cdk.harness;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * {@code autessa dev} for Java: serves each app on its own port against the fake, with sample data
 * from {@code autessa.dev.yaml}. The fake runs on one thread, as scripts do.
 */
public final class DevServer implements AutoCloseable {

  private static final Map<String, String> TYPES = Map.of(
      "html", "text/html; charset=utf-8", "js", "text/javascript", "mjs", "text/javascript", "css", "text/css",
      "json", "application/json", "svg", "image/svg+xml", "png", "image/png", "ico", "image/x-icon", "woff2", "font/woff2");

  /** An app to serve: its logicalId and the folder of built files. */
  public record App(String logicalId, Path dir, String outDir) {}

  private final List<HttpServer> servers = new ArrayList<>();
  private final List<String> urls = new ArrayList<>();
  private final Harness harness;

  private DevServer(Harness harness) {
    this.harness = harness;
  }

  /** Builds each app that has a build script and serves it, from {@code port} upward. */
  public static DevServer start(Harness harness, Path projectDir, List<App> apps, int port, boolean skipBuild, Consumer<String> out) throws IOException {
    if (apps.isEmpty()) {
      throw new HarnessException("This project has no apps to serve.");
    }
    Path seed = projectDir.resolve("autessa.dev.yaml");
    JsonNode doc = Files.exists(seed) ? new ObjectMapper(new YAMLFactory()).readTree(seed.toFile()) : Harness.object();
    harness.call("devInit", doc, apps.stream().map(App::logicalId).toList());
    DevServer server = new DevServer(harness);
    for (int i = 0; i < apps.size(); i++) {
      App app = apps.get(i);
      Path root = prepare(harness, projectDir, app, skipBuild, out);
      HttpServer http = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port + i), 0);
      http.createContext("/", ex -> server.handle(ex, app, root));
      http.setExecutor(Executors.newSingleThreadExecutor());
      http.start();
      server.servers.add(http);
      String url = "http://localhost:" + (port + i) + "/";
      server.urls.add(url);
      out.accept("  " + app.logicalId() + ": " + url);
    }
    return server;
  }

  /** Where each app is. */
  public List<String> urls() {
    return List.copyOf(urls);
  }

  private static Path prepare(Harness harness, Path projectDir, App app, boolean skipBuild, Consumer<String> out) throws IOException {
    Path dir = projectDir.resolve(app.dir()).normalize();
    if (!Files.exists(dir.resolve("package.json"))) {
      return app.outDir() == null ? dir : dir.resolve(app.outDir());
    }
    Path library = dir.resolve("src/autessa");
    if (Files.isDirectory(dir.resolve("src")) && (!Files.exists(library) || isDevLibrary(library))) {
      deleteTree(library);
      JsonNode written = harness.call("devLibrary", loadKit());
      for (var it = written.path("files").fields(); it.hasNext();) {
        var e = it.next();
        Path file = library.resolve(e.getKey());
        Files.createDirectories(file.getParent());
        Files.writeString(file, e.getValue().asText());
      }
      Files.writeString(library.resolve(written.path("marker").asText()), "");
      out.accept("  " + app.logicalId() + ": wrote the app kit to src/autessa for the local build (never uploaded)");
    }
    if (!skipBuild) {
      if (!Files.isDirectory(dir.resolve("node_modules"))) {
        npm(dir, "install", "--no-audit", "--no-fund");
      }
      npm(dir, "run", "build");
    }
    Path built = dir.resolve(app.outDir() == null ? "dist" : app.outDir());
    if (!Files.isDirectory(built)) {
      throw new HarnessException("App " + app.logicalId() + ": nothing to serve at " + built + ". Build it first.");
    }
    return built;
  }

  /** The platform's app kit, as Autessa writes it when it publishes. */
  private static JsonNode loadKit() throws IOException {
    try (InputStream in = DevServer.class.getResourceAsStream("app-kit.json")) {
      if (in == null) {
        throw new HarnessException("The Autessa app kit (app-kit.json) is missing from this install.");
      }
      return new ObjectMapper().readTree(in);
    }
  }

  /** A library this tool wrote: it can be replaced. Anything else in {@code src/autessa} is the app's own, and stays. */
  private static boolean isDevLibrary(Path library) throws IOException {
    if (Files.exists(library.resolve(".autessa-dev"))) {
      return true;
    }
    Path index = library.resolve("services/index.ts");
    if (!Files.exists(index)) {
      return false;
    }
    String text = Files.readString(index);
    return text.startsWith("// Written by autessa-cdk dev") || text.startsWith("// Written by autessa dev");
  }

  private static void deleteTree(Path dir) throws IOException {
    if (!Files.exists(dir)) {
      return;
    }
    try (var walk = Files.walk(dir)) {
      for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(p);
      }
    }
  }

  private static void npm(Path dir, String... args) throws IOException {
    boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    List<String> command = new ArrayList<>(windows ? List.of("cmd", "/c", "npm") : List.of("npm"));
    command.addAll(List.of(args));
    try {
      int code = new ProcessBuilder(command).directory(dir.toFile()).inheritIO().start().waitFor();
      if (code != 0) {
        throw new HarnessException("\"npm " + String.join(" ", args) + "\" failed in " + dir + " (exit " + code + ").");
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new HarnessException("Interrupted while building " + dir + ".");
    }
  }

  private void handle(HttpExchange ex, App app, Path root) throws IOException {
    try (ex) {
      String path = ex.getRequestURI().getPath();
      String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      JsonNode reply;
      synchronized (harness) {
        reply = harness.call("devHttp", app.logicalId(), ex.getRequestMethod(), path, body);
      }
      if (!reply.isNull()) {
        send(ex, reply.path("status").asInt(200), "application/json", reply.path("body").toString().getBytes(StandardCharsets.UTF_8));
        return;
      }
      Path file = root.resolve(URLDecoder.decode(path, StandardCharsets.UTF_8).replaceFirst("^/+", "")).normalize();
      boolean asset = file.startsWith(root) && Files.isRegularFile(file) && !path.endsWith(".html");
      if (asset) {
        String name = file.getFileName().toString();
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        send(ex, 200, TYPES.getOrDefault(extension, "application/octet-stream"), Files.readAllBytes(file));
        return;
      }
      if (path.matches(".*\\.[a-zA-Z0-9]+$") && !path.endsWith(".html")) {
        send(ex, 404, "text/plain", new byte[0]);
        return;
      }
      String html;
      synchronized (harness) {
        html = harness.call("devPage", Files.readString(root.resolve("index.html"))).asText();
      }
      send(ex, 200, TYPES.get("html"), html.getBytes(StandardCharsets.UTF_8));
    } catch (UncheckedIOException | HarnessException e) {
      send(ex, 500, "application/json", ("{\"errors\":[" + Harness.JSON.valueToTree(String.valueOf(e.getMessage())) + "]}").getBytes(StandardCharsets.UTF_8));
    }
  }

  private static void send(HttpExchange ex, int status, String type, byte[] bytes) throws IOException {
    ex.getResponseHeaders().set("Content-Type", type);
    ex.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
    if (bytes.length > 0) {
      ex.getResponseBody().write(bytes);
    }
  }

  @Override
  public void close() {
    servers.forEach(s -> s.stop(0));
  }
}
