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

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Results of tools that already ran, kept in this process until the firewall says that the model may have them. So the
 * tool never runs a second time for the same call. Nothing is written to disk, and a restart forgets them: the same call
 * then runs the tool again. {@link Firewall#runTool} uses it for you. Any thread may use it.
 */
public final class WaitingResults {

  /** Most results kept for one conversation, and in all. The oldest go first when there are too many in all. */
  static final int MAX_PER_CONVERSATION = 10;
  static final int MAX = 200;
  /** The longest result that is kept, in characters of JSON. */
  static final int MAX_CHARS = 500_000;
  /** How long a result is kept. After that, the same call runs the tool again. */
  static final Duration KEPT_FOR = Duration.ofHours(1);

  private final Clock clock;
  private final Function<Object, JsonNode> json;
  private final Map<List<Object>, Waiting> kept = new LinkedHashMap<>();

  private static final class Waiting {
    final Object conversation;
    final Object result;
    final Instant until;
    /** Somebody asks about it now. */
    boolean busy;

    Waiting(Object conversation, Object result, Instant until) {
      this.conversation = conversation;
      this.result = result;
      this.until = until;
    }
  }

  /**
   * What came of asking about a kept result.
   *
   * @param released the model may have it. It is then forgotten, and otherwise it goes on waiting
   * @param value what {@link WaitingResults#release} gives back
   */
  public record Asked<T>(boolean released, T value) {}

  public WaitingResults() {
    this(Clock.systemUTC(), Trees::of);
  }

  /** @param json a value as it is sent */
  WaitingResults(Clock clock, Function<Object, JsonNode> json) {
    this.clock = clock;
    this.json = json;
  }

  /** Keeps a result. False when it is too large, or the conversation has too many waiting already. */
  public boolean keep(WaitingCall call, Object result) {
    List<Object> key = key(call);
    int size;
    try {
      size = json.apply(result).toString().length();
    } catch (IllegalArgumentException e) {
      return false;
    }
    synchronized (this) {
      dropOld();
      if (kept.containsKey(key)) {
        return true; // the first one stays
      }
      Object conversation = key.get(0);
      if (size > MAX_CHARS
          || kept.values().stream().filter(w -> w.conversation.equals(conversation)).count() >= MAX_PER_CONVERSATION) {
        return false;
      }
      kept.put(key, new Waiting(conversation, result, clock.instant().plus(KEPT_FOR)));
      Iterator<Waiting> oldest = kept.values().iterator();
      while (kept.size() > MAX) {
        oldest.next();
        oldest.remove();
      }
      return true;
    }
  }

  /** Whether the result of this same call waits. */
  public synchronized boolean has(WaitingCall call) {
    dropOld();
    return kept.containsKey(key(call));
  }

  /**
   * Asks about the kept result of this call, one caller at a time. {@code ask} gets the result and says whether it was
   * handed out. Empty when nothing waits for this call.
   *
   * @throws InterruptedException when this thread was interrupted while another one asked
   */
  public <T> Optional<Asked<T>> release(WaitingCall call, Function<Object, Asked<T>> ask) throws InterruptedException {
    List<Object> key = key(call);
    Waiting waiting;
    synchronized (this) {
      while (true) {
        dropOld();
        waiting = kept.get(key);
        if (waiting == null) {
          return Optional.empty();
        }
        if (!waiting.busy) {
          waiting.busy = true;
          break;
        }
        wait();
      }
    }
    boolean released = false;
    try {
      Asked<T> asked = ask.apply(waiting.result);
      released = asked.released();
      return Optional.of(asked);
    } finally {
      synchronized (this) {
        waiting.busy = false;
        if (released) {
          kept.remove(key, waiting);
        }
        notifyAll();
      }
    }
  }

  private void dropOld() {
    Instant now = clock.instant();
    kept.values().removeIf(w -> !now.isBefore(w.until));
  }

  private static List<Object> key(WaitingCall c) {
    List<Object> conversation = Arrays.asList(or(c.firewallId()), or(c.conversationId()), or(c.subjectId()));
    JsonNode args = c.args() == null ? Trees.of(Map.of()) : Trees.of(c.args());
    return Arrays.asList(conversation, or(c.toolServer()), or(c.toolName()), Trees.canonical(args));
  }

  private static String or(String s) {
    return s == null ? "" : s;
  }
}
