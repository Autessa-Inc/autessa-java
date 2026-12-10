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

import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.http.Sleeper;
import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Polls until a job is done. Used by every {@code waitFor...} method. */
public final class Waiter {

  /** How often {@code waitFor...} methods poll unless you say otherwise. */
  public static final Duration DEFAULT_INTERVAL = Duration.ofSeconds(2);

  private Waiter() {}

  /**
   * Calls {@code fetch} until {@code done} returns true, sleeping {@code interval} between calls.
   *
   * @throws AutessaTimeoutException when {@code timeout} passes first; the job keeps running on the server
   */
  public static <T> T poll(
      Supplier<T> fetch,
      Predicate<T> done,
      Duration interval,
      Duration timeout,
      Sleeper sleeper,
      String what) {
    Objects.requireNonNull(fetch, "fetch");
    Objects.requireNonNull(done, "done");
    long waitedMs = 0;
    long limitMs = timeout.toMillis();
    long stepMs = Math.max(1, interval.toMillis());
    while (true) {
      T value = fetch.get();
      if (done.test(value)) {
        return value;
      }
      if (waitedMs + stepMs > limitMs) {
        throw new AutessaTimeoutException(
            what + " was not finished after " + timeout.toSeconds() + " s", Map.of("waitedMs", waitedMs));
      }
      sleeper.sleep(interval);
      waitedMs += stepMs;
    }
  }
}
