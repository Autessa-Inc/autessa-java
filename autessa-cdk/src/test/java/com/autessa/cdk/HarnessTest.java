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

package com.autessa.cdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.DeployRefusedException;
import com.autessa.cdk.harness.DevServer;
import com.autessa.cdk.harness.GraalHost;
import com.autessa.cdk.harness.Harness;
import com.autessa.cdk.harness.HarnessException;
import com.autessa.cdk.harness.RunResult;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.graalvm.polyglot.Context;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HarnessTest {

  private static final Path FIXTURE = Path.of("src/test/resources/harness-conformance");

  @TempDir Path dir;

  @BeforeEach
  void copyFixture() throws IOException {
    try (Stream<Path> walk = Files.walk(FIXTURE)) {
      for (Path p : walk.toList()) {
        Path to = dir.resolve(FIXTURE.relativize(p).toString());
        if (Files.isDirectory(p)) {
          Files.createDirectories(to);
        } else {
          Files.copy(p, to);
        }
      }
    }
  }

  private AutessaCommands commands() {
    return AutessaCommands.builder().projectDir(dir).output(s -> {}).build();
  }

  private Harness harness() {
    return Harness.of(commands().harnessInput(null));
  }

  private static void seed(Harness h) {
    h.table("Orders").seed(
        Map.of("orderId", "A1", "ownerEmail", "ana@example.test", "total", 12.5, "cardToken", "tok-4111", "state", "OPEN"),
        Map.of("orderId", "B2", "ownerEmail", "ben@example.test", "total", 30, "cardToken", "tok-5555", "state", "OPEN"));
    h.snapshot();
  }

  @Test
  void conformanceFilePasses() {
    Harness.TestRun run = commands().test(null, null);
    assertTrue(run.passed(), run.report());
    assertTrue(run.report().contains("0 failed"));
  }

  /** What the prelude removes must match what the local sandbox really lacks. */
  @Test
  void engineSurfaceMatchesThePrelude() {
    try (Context raw = sandboxForTest()) {
      for (String name : List.of("setTimeout", "fetch", "require", "process", "window", "WebAssembly")) {
        assertEquals("undefined", raw.eval("js", "typeof " + name).asString(), name);
      }
      for (String name : List.of("Intl", "SharedArrayBuffer", "Atomics")) {
        assertFalse("undefined".equals(raw.eval("js", "typeof " + name).asString()), name);
      }
    }
  }

  private static Context sandboxForTest() {
    return Context.newBuilder("js").allowHostClassLookup(c -> false).option("engine.WarnInterpreterOnly", "false").build();
  }

  @Test
  void rowSecurityAndMasking() {
    try (Harness h = harness()) {
      seed(h);
      Map<String, Object> ana = Map.of("role", "Customer", "user", Map.of("email", "ana@example.test"));
      RunResult mine = h.run("GetOrder", Map.of("orderId", "A1"), ana);
      assertTrue(mine.json().path("cells").path("cardToken").path("textValue").asText().contains("masked"));
      assertFalse(h.run("GetOrder", Map.of("orderId", "B2"), ana).json().path("found").asBoolean());
    }
  }

  @Test
  void aJavaFunctionAnswersAStub() {
    try (Harness h = harness()) {
      Function<JsonNode, Object> reply = r -> "heard " + r.path("user").asText();
      h.llm(reply).agent("fine");
      assertEquals("heard ping", h.run("Ask", Map.of("question", "ping")).json().path("llm").asText());
      assertEquals("Ask", h.calls("llm").get(0).path("by").asText());
    }
  }

  @Test
  void clockAndChanges() {
    try (Harness h = harness()) {
      seed(h);
      h.clock.set("2030-01-01T00:00:00Z");
      h.clock.advance("1d");
      assertEquals("2030-01-02T00:00", h.run("Clock", Map.of()).json().path("before").asText());
      h.run("SaveNote", Map.of("rowId", 1, "note", "x"));
      assertEquals("x", h.changes().path("Orders").path("updated").get(0).path("after").path("note").asText());
    }
  }

  @Test
  void badNamesThrow() {
    try (Harness h = harness()) {
      assertTrue(assertThrows(HarnessException.class, () -> h.table("Nope")).getMessage().contains("Tables: Orders"));
      assertTrue(assertThrows(HarnessException.class, () -> h.run("GetOrder", Map.of(), "Ghost")).getMessage().contains("Roles: Customer, Viewer"));
    }
  }

  @Test
  void aRunawayScriptStopsAtTheTimeLimit() throws IOException {
    Files.writeString(dir.resolve("tools/throws.as"), "while (true) {}");
    var input = commands().harnessInput(null);
    input.put("timeLimitSeconds", 1);
    try (Harness h = Harness.of(input)) {
      RunResult r = h.run("Throws", Map.of());
      assertEquals("SCRIPT_TIMEOUT", r.errorCategory());
    }
  }

  @Test
  void aScriptCannotReachJava() throws IOException {
    Files.writeString(dir.resolve("tools/throws.as"),
        "let r; try { r = typeof Java.type('java.lang.System'); } catch (e) { r = 'blocked'; } response.setResponse(r);");
    try (Harness h = harness()) {
      assertEquals("blocked", h.run("Throws", Map.of()).response());
    }
  }

  @Test
  void beforeDeployFindsProblemsOffline() throws IOException {
    assertTrue(commands().beforeDeploy(null, null).ok());
    Files.writeString(dir.resolve("tools/throws.as"), "tools.invoke('x');");
    Harness.CheckRun r = commands().beforeDeploy(null, null);
    assertEquals("UNKNOWN_HELPER", r.errors().get(0).path("code").asText());
  }

  @Test
  void deployStopsAtTheChecksBeforeAnyCall() throws IOException {
    Files.writeString(dir.resolve("tools/throws.as"), "tools.invoke('x');");
    Files.writeString(dir.resolve("autessa.stages.yaml"), "stages:\n  - { name: dev, tenant: t, deployKeyEnv: K }\n");
    AutessaCommands c = AutessaCommands.builder().projectDir(dir).output(s -> {}).environment(k -> "K".equals(k) ? "key" : null)
        .clientFactory(t -> { throw new AssertionError("deploy reached the client"); }).build();
    DeployRefusedException e = assertThrows(DeployRefusedException.class, () -> c.deploy("dev", false, true));
    assertEquals(DeployRefusedException.Reason.CHECKS, e.reason());
    assertEquals(7, e.reason().exitCode());
  }

  @Test
  void devServesAnAppAsThePickedPerson() throws Exception {
    Files.createDirectories(dir.resolve("web"));
    Files.writeString(dir.resolve("web/index.html"), "<html><head></head><body>hello</body></html>");
    Files.writeString(dir.resolve("autessa.dev.yaml"), String.join("\n",
        "seed:", "  Orders:", "    - { orderId: A1, ownerEmail: ana@example.test, cardToken: tok-4111 }", "actors:",
        "  - { id: owner, label: Owner, as: null }",
        "  - { id: ben, label: Ben, as: { role: Customer, user: { email: ben@example.test } } }"));
    HttpClient client = HttpClient.newHttpClient();
    try (Harness h = harness();
        DevServer server = DevServer.start(h, dir, List.of(new DevServer.App("Web", Path.of("web"), null)), 5498, true, s -> {})) {
      String base = server.urls().get(0);
      assertTrue(client.send(HttpRequest.newBuilder(URI.create(base + "x/y")).build(), HttpResponse.BodyHandlers.ofString()).body().contains("autessa-dev-bar"));
      assertEquals(200, client.send(HttpRequest.newBuilder(URI.create(base + "__autessa/actor")).POST(HttpRequest.BodyPublishers.ofString("{\"id\":\"ben\"}")).build(), HttpResponse.BodyHandlers.ofString()).statusCode());
      assertTrue(client.send(HttpRequest.newBuilder(URI.create(base + "__autessa/state")).build(), HttpResponse.BodyHandlers.ofString()).body().contains("\"actor\":\"ben\""));
    }
  }

  @Test
  void hostCrypto() {
    GraalHost host = new GraalHost();
    assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", host.sha256("abc", "HEX"));
    assertEquals("YWJj", host.encode("abc", "BASE64"));
  }
}
