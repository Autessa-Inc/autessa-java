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

package com.autessa.core.webhooks;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Checks that a webhook really came from Autessa.
 *
 * <p>Autessa signs each webhook with your webhook secret:
 *
 * <ul>
 *   <li>{@code X-Autessa-Timestamp}: epoch seconds
 *   <li>{@code X-Autessa-Signature}: {@code sha256=<hex HMAC-SHA256(secret, "<timestamp>.<raw body>")>}
 * </ul>
 *
 * <pre>{@code
 * Webhooks.verify(rawBody, request.getHeader("X-Autessa-Signature"),
 *     request.getHeader("X-Autessa-Timestamp"), secret);   // throws if it is not genuine
 * }</pre>
 *
 * <p>Always pass the raw body bytes exactly as received, before any JSON parsing.
 *
 * <p>The same check serves a project's notify targets (notices its scripts send with {@code notify.send}). Those are
 * delivered at least once: {@code X-Autessa-Delivery} is the same on every attempt, so drop a delivery id you have seen.
 */
public final class Webhooks {

  public static final String SIGNATURE_HEADER = "X-Autessa-Signature";
  public static final String TIMESTAMP_HEADER = "X-Autessa-Timestamp";
  public static final String EVENT_HEADER = "X-Autessa-Event";
  /** The same on every attempt of one delivery, so a receiver can drop repeats. */
  public static final String DELIVERY_HEADER = "X-Autessa-Delivery";
  /** Webhooks older (or newer) than this are rejected, to stop replays. */
  public static final Duration DEFAULT_TOLERANCE = Duration.ofSeconds(300);

  private Webhooks() {}

  /** Verifies with the default 5-minute tolerance. Throws {@link WebhookVerificationException} when invalid. */
  public static void verify(byte[] rawBody, String signatureHeader, String timestampHeader, String secret) {
    verify(rawBody, signatureHeader, timestampHeader, secret, DEFAULT_TOLERANCE, Instant.now());
  }

  public static void verify(String rawBody, String signatureHeader, String timestampHeader, String secret) {
    verify(bytes(rawBody), signatureHeader, timestampHeader, secret);
  }

  public static void verify(
      byte[] rawBody, String signatureHeader, String timestampHeader, String secret, Duration tolerance) {
    verify(rawBody, signatureHeader, timestampHeader, secret, tolerance, Instant.now());
  }

  /** The full form, with an explicit "now" (handy in tests). */
  public static void verify(
      byte[] rawBody,
      String signatureHeader,
      String timestampHeader,
      String secret,
      Duration tolerance,
      Instant now) {
    if (secret == null || secret.isEmpty()) {
      throw new WebhookVerificationException("No webhook secret was given");
    }
    if (signatureHeader == null || signatureHeader.isBlank()) {
      throw new WebhookVerificationException("The " + SIGNATURE_HEADER + " header is missing");
    }
    if (timestampHeader == null || timestampHeader.isBlank()) {
      throw new WebhookVerificationException("The " + TIMESTAMP_HEADER + " header is missing");
    }
    long ts;
    try {
      ts = Long.parseLong(timestampHeader.trim());
    } catch (NumberFormatException e) {
      throw new WebhookVerificationException("The " + TIMESTAMP_HEADER + " header is not a number");
    }
    long tsSeconds = ts > 100_000_000_000L ? ts / 1000 : ts; // tolerate milliseconds
    long age = Math.abs(now.getEpochSecond() - tsSeconds);
    if (tolerance != null && age > tolerance.getSeconds()) {
      throw new WebhookVerificationException(
          "The webhook timestamp is " + age + " s away from now (limit " + tolerance.getSeconds() + " s)");
    }
    String expected = sign(rawBody == null ? new byte[0] : rawBody, secret, timestampHeader.trim());
    String given = signatureHeader.trim();
    boolean match = false;
    // A header may carry several comma-separated signatures (for secret rotation).
    for (String candidate : given.split(",")) {
      String c = candidate.trim();
      if (!c.toLowerCase(Locale.ROOT).startsWith("sha256=")) {
        c = "sha256=" + c;
      }
      if (MessageDigest.isEqual(
          expected.getBytes(StandardCharsets.US_ASCII), c.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII))) {
        match = true;
      }
    }
    if (!match) {
      throw new WebhookVerificationException("The webhook signature does not match");
    }
  }

  /** True when the webhook is genuine. Same checks as {@link #verify(byte[], String, String, String)}. */
  public static boolean isValid(byte[] rawBody, String signatureHeader, String timestampHeader, String secret) {
    try {
      verify(rawBody, signatureHeader, timestampHeader, secret);
      return true;
    } catch (WebhookVerificationException e) {
      return false;
    }
  }

  /** Computes {@code sha256=<hex>} for a body. Useful to test your own webhook handler. */
  public static String sign(byte[] rawBody, String secret, String timestamp) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
      mac.update(rawBody);
      return "sha256=" + HexFormat.of().formatHex(mac.doFinal());
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HMAC-SHA256 is not available", e);
    }
  }

  public static String sign(byte[] rawBody, String secret, long epochSeconds) {
    return sign(rawBody, secret, Long.toString(epochSeconds));
  }

  private static byte[] bytes(String s) {
    return s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
  }
}
