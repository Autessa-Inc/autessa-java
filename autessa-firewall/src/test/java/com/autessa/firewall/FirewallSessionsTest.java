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

package com.autessa.firewall;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.ValidationException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.InspectRequest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/** Signed session ids: the shared signing vectors, and how a session is started, kept and renewed. */
class FirewallSessionsTest {

  private static final JsonNode V = vectors();

  private final MockAutessaServer server = MockAutessaServer.start();
  private final TestClock clock = new TestClock();
  private Function<JsonNode, Response> onInspect = b -> Response.ok("{\"action\":\"ALLOW\",\"enforced\":true}");
  private Response onStart;

  FirewallSessionsTest() {
    server.on("POST", "/clients/aaf/inspect", (RecordedRequest r) -> onInspect.apply(r.json()));
    server.on("POST", "/clients/aaf/session/start", (RecordedRequest r) -> onStart != null ? onStart
        : Response.ok("{\"sessionId\":\"aafs1.k." + starts().size() + ".1.s\",\"expiresAt\":\""
            + clock.instant().plus(Duration.ofDays(8)) + "\"}"));
  }

  @AfterEach
  void close() {
    server.close();
  }

  private static JsonNode vectors() {
    try {
      return new ObjectMapper().readTree(Path.of("src/test/fixtures/session-tokens.json").toFile());
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private static Stream<DynamicTest> each(String name, Consumer<JsonNode> test) {
    assertFalse(V.get(name).isEmpty());
    return StreamSupport.stream(V.get(name).spliterator(), false)
        .map(v -> DynamicTest.dynamicTest(v.get("name").asText(), () -> test.accept(v)));
  }

  private static String subject(JsonNode v) {
    return v.path("subjectId").asText(null);
  }

  private static String hex(byte[] b) {
    return HexFormat.of().formatHex(b);
  }

  @TestFactory
  Stream<DynamicTest> parses() {
    return each("parseSecret", v -> {
      SessionSecret s = SessionSecret.parse(v.get("secret").asText());
      assertEquals(v.get("company").asText(), s.company());
      assertEquals(v.get("kid").asText(), s.kid());
      assertEquals(v.get("signingKeyHex").asText(), hex(s.signingKey()));
      assertEquals(v.get("conversationKeyHex").asText(), hex(s.conversationKey()));
      assertEquals("SessionSecret[company=" + s.company() + ", kid=" + s.kid() + "]", s.toString());
    });
  }

  @TestFactory
  Stream<DynamicTest> refusesWhatIsNotASecret() {
    return each("parseSecretRefused", v -> {
      String secret = v.get("secret").asText();
      AutessaException e = assertThrows(AutessaException.class, () -> SessionSecret.parse(secret));
      assertEquals("SESSION_SECRET_INVALID", e.getCode());
      assertTrue(secret.isBlank() || !e.getMessage().contains(secret.trim()));
    });
  }

  @TestFactory
  Stream<DynamicTest> signs() {
    return each("sign", v -> {
      SessionSecret s = SessionSecret.parse(v.get("secret").asText());
      String rid = v.get("rid").asText();
      long iat = v.get("iat").asLong();
      assertEquals(v.get("signedInputHex").asText(), hex(s.signedInput(rid, iat, subject(v))));
      assertEquals(v.get("token").asText(), s.sign(rid, iat, subject(v)));
    });
  }

  @TestFactory
  Stream<DynamicTest> derivesTheSession() {
    return each("derive", v -> assertEquals(v.get("rid").asText(),
        SessionSecret.parse(v.get("secret").asText()).session(v.get("conversationId").asText())));
  }

  @TestFactory
  Stream<DynamicTest> refusesABadConversationId() {
    return each("deriveRefused", v -> {
      SessionSecret s = SessionSecret.parse(v.get("secret").asText());
      ValidationException e =
          assertThrows(ValidationException.class, () -> s.session(v.get("conversationId").asText()));
      assertEquals(v.get("code").asText(), e.getCode());
    });
  }

  /** The server checks tokens, not this library: signing the same session again must give the token it accepts. */
  @TestFactory
  Stream<DynamicTest> makesTheTokensTheServerAccepts() {
    return each("verify", v -> {
      if (!v.hasNonNull("rid")) {
        return; // a token the server refuses
      }
      String[] part = v.get("token").asText().split("\\.");
      SessionSecret s = StreamSupport.stream(v.get("secrets").spliterator(), false).map(JsonNode::asText)
          .filter(x -> x.contains("." + part[1] + ".")).map(SessionSecret::parse).findFirst().orElseThrow();
      assertEquals(v.get("token").asText(), s.sign(part[2], Long.parseLong(part[3]), subject(v)));
    });
  }

  @Test
  void thePlaceholdersAreTheSharedOnes() {
    Set<String> shared = new TreeSet<>();
    V.path("constants").path("placeholders").forEach(p -> shared.add(p.asText()));
    assertEquals(shared, new TreeSet<>(ConversationIds.PLACEHOLDERS));
  }

  // ---------------------------------------------------------------- the client

  private Firewall firewall() {
    return firewall(null, null);
  }

  private Firewall firewall(String secret, String environment) {
    return new Firewall(server.clientBuilder().maxAttempts(1).build(), secret, environment, clock, null)
        .withFirewallId("fw_test");
  }

  private List<JsonNode> starts() {
    return server.requests("POST", "/clients/aaf/session/start").stream().map(RecordedRequest::json).toList();
  }

  private List<String> sentIds() {
    List<String> out = new ArrayList<>();
    server.requests("POST", "/clients/aaf/inspect").forEach(r -> out.add(r.json().get("sessionId").asText()));
    return out;
  }

  private static InspectRequest person(String id) {
    return new InspectRequest().subjectId(id);
  }

  @Test
  void oneSessionPerConversationAndPersonAndOnlySignedIdsAreSent() {
    Firewall fw = firewall();
    InspectRequest mine =
        new InspectRequest().sessionId("support-chat-1").subjectId("ana").phase("USER_INPUT").text("a");
    fw.inspect(mine);
    assertEquals("support-chat-1", mine.getSessionId(), "the caller's request isn't changed");
    fw.withFirewallId("fw_other").checkOutput("support-chat-1", "b", person("ana"));
    fw.checkInput("support-chat-2", "c", person("ana"));
    fw.checkInput("support-chat-1", "d");
    server.onJson("POST", "/clients/aaf/challenge/start", "{\"challengeId\":\"c\"}");
    fw.challenge().start("support-chat-1", "ana");
    assertEquals("aafs1.k.1.1.s", server.last().json().get("sessionId").asText());
    assertEquals(
        List.of("{\"conversationId\":\"support-chat-1\",\"subjectId\":\"ana\"}",
            "{\"conversationId\":\"support-chat-2\",\"subjectId\":\"ana\"}",
            "{\"conversationId\":\"support-chat-1\"}"),
        starts().stream().map(JsonNode::toString).toList());
    assertEquals(List.of("aafs1.k.1.1.s", "aafs1.k.1.1.s", "aafs1.k.2.1.s", "aafs1.k.3.1.s"), sentIds());
  }

  @Test
  void aConversationIdMayBeLongerThanASignedId() {
    String id = "support-chat-" + "x".repeat(1024 - 13);
    firewall().checkInput(id, "a");
    assertEquals(id, starts().get(0).get("conversationId").asText());
    assertEquals(List.of("aafs1.k.1.1.s"), sentIds());
  }

  @Test
  void anIdThatIsAlreadySignedIsSentAsItIs() {
    firewall().checkInput("aafs1.mine", "x");
    assertTrue(starts().isEmpty());
    assertEquals(List.of("aafs1.mine"), sentIds());
  }

  @Test
  void signsHereWhenThereIsASecret() {
    JsonNode v = V.get("derive").get(0);
    String secret = v.get("secret").asText();
    firewall(secret, null).checkInput(v.get("conversationId").asText(), "x", person("ana"));
    assertTrue(starts().isEmpty());
    assertEquals(List.of(SessionSecret.parse(secret).sign(v.get("rid").asText(), clock.now.getEpochSecond(), "ana")),
        sentIds());
  }

  @Test
  void renewsShortlyBeforeTheEndAndKeepsTheOldIdWhileAutessaIsDown() {
    FirewallSessions s = firewall(null, "SANDBOX").sessions();
    assertEquals("aafs1.k.1.1.s", s.get("support-chat-1", null));
    assertEquals("SANDBOX", starts().get(0).get("environment").asText());
    clock.skip(Duration.ofDays(7));
    assertEquals("aafs1.k.1.1.s", s.get("support-chat-1", null));
    clock.skip(Duration.ofMinutes(23 * 60 + 30));
    onStart = Response.json(503, "{}");
    assertEquals("aafs1.k.1.1.s", s.get("support-chat-1", null));
    onStart = refused(429, "SESSION_RATE_LIMITED");
    assertEquals("aafs1.k.1.1.s", s.get("support-chat-1", null));
    onStart = null;
    assertEquals("aafs1.k.4.1.s", s.get("support-chat-1", null));
    onStart = Response.json(503, "{}");
    clock.skip(Duration.ofDays(9));
    AutessaException e = assertThrows(AutessaException.class, () -> s.get("support-chat-1", null));
    assertTrue(Firewall.failModeApplies(e));
  }

  private static Response refused(int status, String code) {
    return Response.json(status, "{\"errorCode\":\"" + code + "\",\"errors\":[\"refused\"]}");
  }

  @Test
  void anExpiredIdIsReplacedOnce() {
    onInspect = b -> b.get("sessionId").asText().equals("aafs1.k.1.1.s")
        ? refused(403, "SESSION_EXPIRED") : Response.ok("{\"action\":\"ALLOW\"}");
    assertFalse(firewall().checkInput("support-chat-1", "x").stops());
    assertEquals(2, starts().size());

    onInspect = b -> refused(403, "SESSION_EXPIRED");
    int before = sentIds().size();
    assertThrows(AutessaException.class, () -> firewall().checkInput("support-chat-1", "x"));
    assertEquals(before + 2, sentIds().size());
    assertThrows(AutessaException.class, () -> firewall().checkInput("aafs1.mine", "x"));
    assertEquals(before + 3, sentIds().size());
  }

  @TestFactory
  Stream<DynamicTest> aRefusalIsThrownAndFailOpenDoesNotApply() {
    return Stream.of("400 SESSION_NOT_SIGNED", "403 SESSION_INVALID", "403 SESSION_SUBJECT_MISMATCH",
            "403 SESSION_NEEDS_SUBJECT", "503 SESSION_CHECK_UNAVAILABLE")
        .map(c -> DynamicTest.dynamicTest(c, () -> {
          String code = c.substring(4);
          onInspect = b -> refused(Integer.parseInt(c.substring(0, 3)), code);
          int before = sentIds().size();
          AutessaException e = assertThrows(AutessaException.class, () -> firewall().checkInput("support-chat-1", "x"));
          assertEquals(code, e.getCode());
          assertFalse(Firewall.failModeApplies(e));
          assertEquals(before + 1, sentIds().size(), "not tried again");
        }));
  }

  @Test
  void aKeyWithoutThePermissionIsToldWhichOne() {
    onStart = Response.json(403, "{\"errors\":[\"Forbidden\"]}");
    AutessaException e = assertThrows(AutessaException.class, () -> firewall().checkInput("support-chat-1", "x"));
    assertTrue(e.getMessage().contains("AAF_SESSION_START"));
    assertFalse(Firewall.failModeApplies(e));
    assertTrue(sentIds().isEmpty());
  }

  @TestFactory
  Stream<DynamicTest> anAnswerWithNoSessionIdIsNotTrusted() {
    return Stream.of("", "{}", "{\"sessionId\":\"plain\"}", "[\"aafs1.x\"]", "<html>")
        .map(answer -> DynamicTest.dynamicTest("body " + answer, () -> {
          onStart = Response.ok(answer);
          AutessaException e = assertThrows(AutessaException.class, () -> firewall().checkInput("support-chat-1", "x"));
          assertFalse(Firewall.failModeApplies(e));
          assertTrue(sentIds().isEmpty());
        }));
  }

  private static final class TestClock extends Clock {
    private Instant now = Instant.parse("2026-12-16T12:00:00Z");

    void skip(Duration d) {
      now = now.plus(d);
    }

    @Override
    public Instant instant() {
      return now;
    }

    @Override
    public ZoneId getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }
  }
}
