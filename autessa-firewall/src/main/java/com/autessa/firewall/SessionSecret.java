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

import com.autessa.core.errors.AutessaException;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Signs firewall session ids on your own server.
 *
 * <p>You rarely need this directly: with {@code AUTESSA_SESSION_SECRET} set, {@link Firewall} signs for you. Use it
 * to hand a browser or another service the signed id:
 *
 * <pre>{@code
 * String sessionId = SessionSecret.parse(secret).signConversation("support-chat-42", "customer-1042");
 * }</pre>
 */
public final class SessionSecret {

  private static final Pattern FORMAT = Pattern.compile(
      "aafsk1\\.([A-Za-z0-9]{1,32})\\.([A-Za-z0-9]{12})\\.([A-Za-z0-9_-]{43})\\.([A-Za-z0-9_-]{43})");
  private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();

  private final String company;
  private final String kid;
  private final byte[] signingKey;
  private final byte[] conversationKey;

  private SessionSecret(String company, String kid, byte[] signingKey, byte[] conversationKey) {
    this.company = company;
    this.kid = kid;
    this.signingKey = signingKey;
    this.conversationKey = conversationKey;
  }

  /**
   * Reads a signing secret.
   *
   * @throws AutessaException with code {@code SESSION_SECRET_INVALID} when it isn't one. It never contains the secret
   */
  public static SessionSecret parse(String secret) {
    Matcher m = secret == null ? null : FORMAT.matcher(secret);
    byte[] signing = m != null && m.matches() ? decode(m.group(3)) : null;
    byte[] conversation = signing != null ? decode(m.group(4)) : null;
    if (conversation == null) {
      throw new AutessaException(0, "SESSION_SECRET_INVALID",
          "The session signing secret is not valid. Copy it again from AI Firewall > Session signing: it starts with "
              + "\"aafsk1.\" and has no spaces around it.", null, null, null);
    }
    return new SessionSecret(m.group(1), m.group(2), signing, conversation);
  }

  /**
   * The signed session id for a conversation and the person in it.
   *
   * @param subjectId your id for the signed-in person, or {@code null}
   */
  public String signConversation(String conversationId, String subjectId) {
    return sign(session(conversationId), Instant.now().getEpochSecond(), subjectId);
  }

  /** The session a conversation id stands for: the same after a restart, on another server or after a rotation. */
  String session(String conversationId) {
    ConversationIds.check(conversationId);
    return ENCODER.encodeToString(Arrays.copyOf(hmac(conversationKey, fields("aafs1-rid", conversationId)), 16));
  }

  String sign(String rid, long issuedAt, String subjectId) {
    return "aafs1." + kid + "." + rid + "." + issuedAt + "."
        + ENCODER.encodeToString(hmac(signingKey, signedInput(rid, issuedAt, subjectId)));
  }

  /** The bytes a session id's signature covers. */
  byte[] signedInput(String rid, long issuedAt, String subjectId) {
    boolean anon = subjectId == null || subjectId.isEmpty();
    return fields(
        "aafs1", company, kid, rid, Long.toString(issuedAt), anon ? "anon" : "subject", anon ? "" : subjectId);
  }

  String company() {
    return company;
  }

  String kid() {
    return kid;
  }

  byte[] signingKey() {
    return signingKey.clone();
  }

  byte[] conversationKey() {
    return conversationKey.clone();
  }

  /** Leaves the keys out. */
  @Override
  public String toString() {
    return "SessionSecret[company=" + company + ", kid=" + kid + "]";
  }

  /** Each value as UTF-8 with its byte length in front (4 bytes, big-endian). */
  private static byte[] fields(String... values) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (String v : values) {
      byte[] b = ConversationIds.utf8(v);
      out.writeBytes(ByteBuffer.allocate(4).putInt(b.length).array());
      out.writeBytes(b);
    }
    return out.toByteArray();
  }

  private static byte[] hmac(byte[] key, byte[] data) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(key, "HmacSHA256"));
      return mac.doFinal(data);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HmacSHA256 is not available", e);
    }
  }

  private static byte[] decode(String text) {
    try {
      byte[] b = Base64.getUrlDecoder().decode(text);
      return ENCODER.encodeToString(b).equals(text) ? b : null; // one spelling per key
    } catch (IllegalArgumentException e) {
      return null;
    }
  }
}
