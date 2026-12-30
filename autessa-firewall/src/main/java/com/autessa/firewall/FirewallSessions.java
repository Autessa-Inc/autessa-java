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

import com.autessa.core.AutessaClient;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.PermissionException;
import com.autessa.core.errors.RateLimitException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.RequestOptions;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns your conversation ids into signed session ids and keeps them in memory until shortly before they end.
 * {@link Firewall} uses it on every check, so you only need it to hand a browser the signed id.
 */
public final class FirewallSessions {

  private static final Duration MAX_AGE = Duration.ofDays(8);

  /** A new id is fetched this long before the old one ends. */
  private static final Duration RENEW_BEFORE = Duration.ofHours(1);

  /** Ids kept in memory; the least recently used goes first. A dropped one is started again when needed. */
  private static final int MAX_KEPT = 10_000;

  private final AutessaClient client;
  private final SessionSecret secret;
  private final String environment;
  private final Clock clock;
  private final Map<Key, Kept> kept = new LinkedHashMap<>(16, 0.75f, true) {
    @Override
    protected boolean removeEldestEntry(Map.Entry<Key, Kept> eldest) {
      return size() > MAX_KEPT;
    }
  };

  private record Key(String conversationId, String subjectId) {}

  private record Kept(String sessionId, Instant ends) {}

  FirewallSessions(AutessaClient client, SessionSecret secret, String environment, Clock clock) {
    this.client = client;
    this.secret = secret;
    this.environment = environment;
    this.clock = clock;
  }

  /** True for an id made by {@code session/start} or signed by your server, not your own conversation id. */
  static boolean isSigned(String id) {
    return id != null && id.startsWith("aafs1.");
  }

  /**
   * The signed id for a conversation and the person in it. Send the same {@code subjectId} with every check of the
   * conversation. An id that is already signed is returned as it is.
   *
   * @param subjectId your id for the signed-in person, or {@code null}
   */
  public String get(String conversationId, String subjectId) {
    return get(conversationId, subjectId, client.timeout());
  }

  /** @param limit the longest to wait for a new id, retries included */
  String get(String conversationId, String subjectId, Duration limit) {
    if (isSigned(conversationId)) {
      return conversationId;
    }
    Key key = key(ConversationIds.check(conversationId), subjectId);
    Kept have = find(key);
    Instant now = clock.instant();
    if (have != null && now.isBefore(have.ends.minus(RENEW_BEFORE))) {
      return have.sessionId;
    }
    try {
      return start(key, limit);
    } catch (AutessaException e) {
      // There is no new one right now, and the old id still works.
      if (have != null && now.isBefore(have.ends) && (Firewall.failModeApplies(e) || e instanceof RateLimitException)) {
        return have.sessionId;
      }
      throw e;
    }
  }

  /** A new id after {@code SESSION_EXPIRED}. {@code used} is the id that was refused. */
  String renew(String conversationId, String subjectId, String used, Duration limit) {
    Key key = key(conversationId, subjectId);
    Kept have = find(key);
    // Another check may have renewed it already.
    return have != null && !have.sessionId.equals(used) ? have.sessionId : start(key, limit);
  }

  private static Key key(String conversationId, String subjectId) {
    return new Key(conversationId, subjectId == null ? "" : subjectId);
  }

  private Kept find(Key key) {
    synchronized (kept) {
      return kept.get(key);
    }
  }

  private String start(Key key, Duration limit) {
    Kept made = secret != null
        ? new Kept(secret.sign(secret.session(key.conversationId), clock.instant().getEpochSecond(), key.subjectId),
            clock.instant().plus(MAX_AGE))
        : ask(key, limit);
    synchronized (kept) {
      kept.put(key, made);
    }
    return made.sessionId;
  }

  private Kept ask(Key key, Duration limit) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("conversationId", key.conversationId);
    if (!key.subjectId.isEmpty()) {
      body.put("subjectId", key.subjectId);
    }
    if (environment != null) {
      body.put("environment", environment);
    }
    JsonNode answer;
    try {
      answer = client.execute(ApiRequest.post("/clients/aaf/session/start").json(body)
          .options(RequestOptions.builder().timeout(limit).totalTimeout(limit).build()).build(), JsonNode.class);
    } catch (PermissionException e) {
      throw explain(e);
    }
    String id = answer == null ? null : answer.path("sessionId").asText(null);
    if (!isSigned(id)) {
      throw Firewall.badResponse("session/start returned no session id");
    }
    Instant ends;
    try {
      ends = OffsetDateTime.parse(answer.path("expiresAt").asText()).toInstant();
    } catch (DateTimeException e) {
      ends = clock.instant().plus(MAX_AGE);
    }
    return new Kept(id, ends);
  }

  private static PermissionException explain(PermissionException e) {
    if (e.getCode() != null && e.getCode().startsWith("SESSION_")) {
      return e;
    }
    return new PermissionException(e.getStatus(), "SESSION_START_NOT_ALLOWED",
        "This API key can't start firewall sessions: it needs the AAF_SESSION_START permission. (" + e.getErrorMessage()
            + ")", e.getRequestId(),
        "Add AAF_SESSION_START to the key in Autessa, or set AUTESSA_SESSION_SECRET to sign session ids on your own "
            + "server.", e.getDetails());
  }
}
