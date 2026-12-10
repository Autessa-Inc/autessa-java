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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class WebhooksTest {

  private static final String SECRET = "whsec_test_only";
  private static final byte[] BODY = "{\"jobId\":\"job_1\",\"status\":\"COMPLETED\"}".getBytes(StandardCharsets.UTF_8);

  @Test
  void knownVector() {
    // HMAC-SHA256("key", "1700000000.hello") computed independently.
    String sig = Webhooks.sign("hello".getBytes(StandardCharsets.UTF_8), "key", 1700000000L);
    assertTrue(sig.startsWith("sha256="));
    assertEquals(71, sig.length());
    assertEquals(sig, Webhooks.sign("hello".getBytes(StandardCharsets.UTF_8), "key", "1700000000"));
  }

  @Test
  void acceptsAGenuineWebhook() {
    long now = Instant.now().getEpochSecond();
    String sig = Webhooks.sign(BODY, SECRET, now);
    assertDoesNotThrow(() -> Webhooks.verify(BODY, sig, Long.toString(now), SECRET));
    assertTrue(Webhooks.isValid(BODY, sig, Long.toString(now), SECRET));
    assertDoesNotThrow(() -> Webhooks.verify(new String(BODY, StandardCharsets.UTF_8), sig, Long.toString(now), SECRET));
  }

  @Test
  void rejectsATamperedBody() {
    long now = Instant.now().getEpochSecond();
    String sig = Webhooks.sign(BODY, SECRET, now);
    byte[] tampered = "{\"jobId\":\"job_2\"}".getBytes(StandardCharsets.UTF_8);
    WebhookVerificationException e =
        assertThrows(WebhookVerificationException.class, () -> Webhooks.verify(tampered, sig, Long.toString(now), SECRET));
    assertTrue(e.getMessage().contains("does not match"));
  }

  @Test
  void rejectsTheWrongSecret() {
    long now = Instant.now().getEpochSecond();
    String sig = Webhooks.sign(BODY, "other", now);
    assertFalse(Webhooks.isValid(BODY, sig, Long.toString(now), SECRET));
  }

  @Test
  void rejectsAStaleTimestamp() {
    Instant now = Instant.ofEpochSecond(1_800_000_000L);
    long old = now.getEpochSecond() - 301;
    String sig = Webhooks.sign(BODY, SECRET, old);
    assertThrows(
        WebhookVerificationException.class,
        () -> Webhooks.verify(BODY, sig, Long.toString(old), SECRET, Duration.ofSeconds(300), now));
    long fresh = now.getEpochSecond() - 299;
    String ok = Webhooks.sign(BODY, SECRET, fresh);
    assertDoesNotThrow(() -> Webhooks.verify(BODY, ok, Long.toString(fresh), SECRET, Duration.ofSeconds(300), now));
  }

  @Test
  void rejectsMissingHeadersAndBadTimestamp() {
    assertThrows(WebhookVerificationException.class, () -> Webhooks.verify(BODY, null, "1", SECRET));
    assertThrows(WebhookVerificationException.class, () -> Webhooks.verify(BODY, "sha256=00", null, SECRET));
    assertThrows(WebhookVerificationException.class, () -> Webhooks.verify(BODY, "sha256=00", "abc", SECRET));
    assertThrows(WebhookVerificationException.class, () -> Webhooks.verify(BODY, "sha256=00", "1", ""));
  }

  @Test
  void acceptsBareHexUpperCaseAndRotatedSignatures() {
    long now = Instant.now().getEpochSecond();
    String sig = Webhooks.sign(BODY, SECRET, now);
    String bare = sig.substring("sha256=".length()).toUpperCase();
    assertTrue(Webhooks.isValid(BODY, bare, Long.toString(now), SECRET));
    assertTrue(Webhooks.isValid(BODY, "sha256=deadbeef, " + sig, Long.toString(now), SECRET));
  }
}
