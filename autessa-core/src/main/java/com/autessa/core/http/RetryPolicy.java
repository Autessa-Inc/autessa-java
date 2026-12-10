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

package com.autessa.core.http;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * When and how long to retry.
 *
 * <p>Defaults: up to 5 attempts in total on 429, 502, 503, 504 and network errors, with exponential
 * backoff (0.5 s, 1 s, 2 s, 4 s, capped at 8 s) plus jitter. A {@code Retry-After} header always wins
 * (capped at {@link #maxRetryAfter()}). A POST is only retried when it carries an {@code
 * Idempotency-Key}, which the client adds to every POST.
 */
public final class RetryPolicy {

  /** The statuses that are retried. */
  public static final Set<Integer> RETRY_STATUSES = Set.of(429, 502, 503, 504);

  private final int maxAttempts;
  private final Duration initialBackoff;
  private final Duration maxBackoff;
  private final Duration maxRetryAfter;

  private RetryPolicy(int maxAttempts, Duration initialBackoff, Duration maxBackoff, Duration maxRetryAfter) {
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("maxAttempts must be at least 1");
    }
    this.maxAttempts = maxAttempts;
    this.initialBackoff = initialBackoff;
    this.maxBackoff = maxBackoff;
    this.maxRetryAfter = maxRetryAfter;
  }

  public static RetryPolicy defaults() {
    return new RetryPolicy(5, Duration.ofMillis(500), Duration.ofSeconds(8), Duration.ofSeconds(60));
  }

  /** No retries: every request is sent once. */
  public static RetryPolicy none() {
    return defaults().withMaxAttempts(1);
  }

  public RetryPolicy withMaxAttempts(int attempts) {
    return new RetryPolicy(attempts, initialBackoff, maxBackoff, maxRetryAfter);
  }

  public RetryPolicy withBackoff(Duration initial, Duration max) {
    return new RetryPolicy(maxAttempts, initial, max, maxRetryAfter);
  }

  public RetryPolicy withMaxRetryAfter(Duration max) {
    return new RetryPolicy(maxAttempts, initialBackoff, maxBackoff, max);
  }

  public int maxAttempts() {
    return maxAttempts;
  }

  public Duration maxRetryAfter() {
    return maxRetryAfter;
  }

  /** The wait after failed attempt number {@code attempt} (starting at 1). */
  public Duration backoff(int attempt, Duration retryAfter) {
    if (retryAfter != null && !retryAfter.isNegative()) {
      return retryAfter.compareTo(maxRetryAfter) > 0 ? maxRetryAfter : retryAfter;
    }
    long base = initialBackoff.toMillis() << Math.min(attempt - 1, 20);
    long capped = Math.min(base, maxBackoff.toMillis());
    long half = capped / 2;
    long jitter = half > 0 ? ThreadLocalRandom.current().nextLong(half + 1) : 0;
    return Duration.ofMillis(half + jitter);
  }

  public boolean isRetryableStatus(int status) {
    return RETRY_STATUSES.contains(status);
  }
}
