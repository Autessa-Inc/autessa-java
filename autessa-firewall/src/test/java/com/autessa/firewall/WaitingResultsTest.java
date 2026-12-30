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

import com.autessa.firewall.WaitingResults.Asked;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(60)
class WaitingResultsTest {

  private final TestClock clock = new TestClock();
  private final WaitingResults waiting = new WaitingResults(clock, Trees::of);

  private static WaitingCall call(Object n, String conversationId) {
    return new WaitingCall(conversationId, null, null, null, "list", Map.of("n", n));
  }

  private static WaitingCall call(Object n) {
    return call(n, "support-chat-42");
  }

  private Object out(WaitingCall call) throws InterruptedException {
    return waiting.release(call, r -> new Asked<>(true, r)).map(Asked::value).orElse(null);
  }

  @Test
  void theyBelongToOneCall() throws Exception {
    Map<String, Object> deep = new LinkedHashMap<>();
    deep.put("c", 2);
    deep.put("d", null);
    Map<String, Object> args = new LinkedHashMap<>();
    args.put("a", 1);
    args.put("b", List.of(deep));
    WaitingCall mine = new WaitingCall("c-1", "ana", "fw_1", "s", "list", args);
    assertTrue(waiting.keep(mine, "secret"));
    for (WaitingCall other : List.of(
        new WaitingCall("c-2", "ana", "fw_1", "s", "list", args),
        new WaitingCall("c-1", "ben", "fw_1", "s", "list", args),
        new WaitingCall("c-1", null, "fw_1", "s", "list", args),
        new WaitingCall("c-1", "ana", "fw_2", "s", "list", args),
        new WaitingCall("c-1", "ana", "fw_1", null, "list", args),
        new WaitingCall("c-1", "ana", "fw_1", "s", "lists", args),
        new WaitingCall("c-1", "ana", "fw_1", "s", "list", Map.of("a", 1)),
        new WaitingCall("c-1", "ana", "fw_1", "s", "list", Map.of("a", "1", "b", args.get("b"))),
        new WaitingCall("c-1", "ana", "fw_1", "s", "list", Map.of("a", 1, "b", List.of(Map.of("c", 2)))),
        new WaitingCall("c-1", "ana", "fw_1", "s", "list", null))) {
      assertFalse(waiting.has(other), other.toString());
    }
    Map<String, Object> turned = new LinkedHashMap<>();
    Map<String, Object> deepTurned = new LinkedHashMap<>();
    deepTurned.put("d", null);
    deepTurned.put("c", 2L);
    turned.put("b", Arrays.asList(deepTurned));
    turned.put("a", 1L);
    WaitingCall same = new WaitingCall("c-1", "ana", "fw_1", "s", "list", turned);
    assertTrue(waiting.has(same));
    assertEquals("secret", out(same));
    assertFalse(waiting.has(mine));
  }

  @Test
  void theyAreFewSmallAndShortLived() throws Exception {
    for (int n = 0; n < WaitingResults.MAX_PER_CONVERSATION; n++) {
      assertTrue(waiting.keep(call(n), n));
    }
    assertFalse(waiting.keep(call("one more"), 1));
    assertTrue(waiting.keep(call(0), "again"), "the same call is already there");
    assertFalse(waiting.keep(call(0, "other-chat"), "x".repeat(WaitingResults.MAX_CHARS)));
    assertTrue(waiting.keep(call(0, "other-chat"), "x".repeat(WaitingResults.MAX_CHARS - 2)), "with its quotes");
    assertFalse(waiting.keep(call(1, "other-chat"), new Object() {
      public Object getSelf() {
        return this;
      }
    }), "can't be sent, so it can't be asked about");
    assertEquals(0, out(call(0)), "the first one stayed");
    for (int n = 0; n < WaitingResults.MAX; n++) {
      waiting.keep(call(0, "chat-" + n), n);
    }
    assertFalse(waiting.has(call(1)), "the oldest went first");
    WaitingCall last = call(0, "chat-" + (WaitingResults.MAX - 1));
    clock.advance(Duration.ofMinutes(59));
    assertTrue(waiting.has(last));
    clock.advance(Duration.ofMinutes(1));
    assertFalse(waiting.has(last));
    assertEquals(Optional.empty(), waiting.release(last, r -> new Asked<>(true, r)));
  }

  @Test
  void oneCallerAtATimeAndHandedOutOnce() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      for (int round = 0; round < 50; round++) {
        WaitingCall c = call(round);
        waiting.keep(c, "r");
        AtomicInteger asking = new AtomicInteger();
        AtomicInteger asked = new AtomicInteger();
        List<Future<Boolean>> all = new ArrayList<>();
        for (int n = 0; n < 8; n++) {
          all.add(pool.submit(() -> waiting.release(c, r -> {
            assertEquals(1, asking.incrementAndGet());
            Thread.yield();
            asking.decrementAndGet();
            // The first three get a no.
            return new Asked<>(asked.incrementAndGet() > 3, r);
          }).map(Asked::released).orElse(false)));
        }
        int got = 0;
        for (Future<Boolean> f : all) {
          got += f.get() ? 1 : 0;
        }
        assertEquals(1, got);
        assertEquals(4, asked.get());
      }
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void oneThatBreaksWhileItIsAskedAboutGoesOnWaiting() throws Exception {
    waiting.keep(call(1), "r");
    assertThrows(IllegalStateException.class, () -> waiting.release(call(1), r -> {
      throw new IllegalStateException("x");
    }));
    assertEquals("r", out(call(1)));
  }
}
