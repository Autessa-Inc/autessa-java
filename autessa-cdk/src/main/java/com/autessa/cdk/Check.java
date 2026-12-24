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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Objects;

/**
 * A tool the platform runs again and again, to find and fix what got stuck. Never two runs at once. After failures it runs
 * less often, until one works.
 *
 * <pre>{@code
 * project.check("stuck").queue(checks).tool(findStuck).everySeconds(20);
 * }</pre>
 */
public final class Check extends Construct {

  private WorkQueue queue;
  private Tool tool;
  private Integer everySeconds;
  private Integer timeoutSeconds;

  Check(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "check";
  }

  /** Best a queue of its own, so other work can't hold it up. */
  public Check queue(WorkQueue queue) {
    this.queue = Objects.requireNonNull(queue, "queue");
    return this;
  }

  /** Gets {@code event} ({@code CHECK}) and {@code check}, the logical id. */
  public Check tool(Tool tool) {
    this.tool = Objects.requireNonNull(tool, "tool");
    return this;
  }

  /** 15 seconds to a day. */
  public Check everySeconds(int everySeconds) {
    this.everySeconds = whole("everySeconds", everySeconds, 15, 86400);
    return this;
  }

  /** Time limit for a run. */
  public Check timeoutSeconds(int timeoutSeconds) {
    this.timeoutSeconds = whole("timeoutSeconds", timeoutSeconds, 1, 43200);
    return this;
  }

  private int whole(String field, int value, int least, int most) {
    if (value < least || value > most) {
      throw new IllegalArgumentException("Check " + logicalId() + ": " + field + " is from " + least + " to " + most);
    }
    return value;
  }

  private void need(Object value, String what) {
    if (value == null) {
      throw new IllegalArgumentException("Check " + logicalId() + " needs " + what);
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    need(queue, "a queue");
    need(tool, "a tool");
    need(everySeconds, "everySeconds");
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("queue", queue.logicalId());
    n.put("tool", tool.logicalId());
    n.put("everySeconds", everySeconds);
    putIfSet(n, "timeoutSeconds", timeoutSeconds, m);
    return n;
  }
}
