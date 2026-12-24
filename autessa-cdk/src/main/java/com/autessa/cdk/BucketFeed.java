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
import java.util.List;
import java.util.Objects;

/**
 * What to do with files that arrive in a bucket the company connects. The company adds its buckets in the tenant, through
 * one of {@link #connectionTools}; a deploy never changes them.
 *
 * <pre>{@code
 * project.bucketFeed("buckets").queue(intake).tool(takeIn).connectionTools(manageBuckets);
 * }</pre>
 */
public final class BucketFeed extends Construct {

  private WorkQueue queue;
  private Tool tool;
  private String stage;
  private List<Tool> fileTools = List.of();
  private List<Tool> connectionTools = List.of();
  private Integer checkEveryMinutes;
  private Integer fullCheckEveryHours;
  private Integer maxAttempts;
  private Integer timeoutSeconds;

  BucketFeed(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "bucketFeed";
  }

  /** Each new file is put here once. */
  public BucketFeed queue(WorkQueue queue) {
    this.queue = Objects.requireNonNull(queue, "queue");
    return this;
  }

  /** Handles one file. */
  public BucketFeed tool(Tool tool) {
    this.tool = Objects.requireNonNull(tool, "tool");
    return this;
  }

  /** The queue stage its items get. */
  public BucketFeed stage(String stage) {
    this.stage = Objects.requireNonNull(stage, "stage");
    return this;
  }

  /** Tools whose scripts may read, tag and write files. The handling tool always may. */
  public BucketFeed fileTools(Tool... tools) {
    this.fileTools = List.of(tools);
    return this;
  }

  /** Tools whose scripts may add, change, test and stop bucket connections. */
  public BucketFeed connectionTools(Tool... tools) {
    this.connectionTools = List.of(tools);
    return this;
  }

  /** How often a watched bucket is checked; 5 when not set. */
  public BucketFeed checkEveryMinutes(int checkEveryMinutes) {
    this.checkEveryMinutes = whole("checkEveryMinutes", checkEveryMinutes, 1, 1440);
    return this;
  }

  /** How often all of a watched bucket is read again; 24 when not set. */
  public BucketFeed fullCheckEveryHours(int fullCheckEveryHours) {
    this.fullCheckEveryHours = whole("fullCheckEveryHours", fullCheckEveryHours, 1, 720);
    return this;
  }

  /** Tries for each file. */
  public BucketFeed maxAttempts(int maxAttempts) {
    this.maxAttempts = whole("maxAttempts", maxAttempts, 1, 100);
    return this;
  }

  /** Time limit for each try. */
  public BucketFeed timeoutSeconds(int timeoutSeconds) {
    this.timeoutSeconds = whole("timeoutSeconds", timeoutSeconds, 1, 43200);
    return this;
  }

  private int whole(String field, int value, int least, int most) {
    if (value < least || value > most) {
      throw new IllegalArgumentException("Bucket feed " + logicalId() + ": " + field + " is from " + least + " to " + most);
    }
    return value;
  }

  private void need(Object value, String what) {
    if (value == null) {
      throw new IllegalArgumentException("Bucket feed " + logicalId() + " needs " + what);
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    need(queue, "a queue");
    need(tool, "a tool");
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("queue", queue.logicalId());
    n.put("tool", tool.logicalId());
    putIfSet(n, "stage", stage, m);
    if (!fileTools.isEmpty()) {
      n.set("fileTools", m.valueToTree(fileTools.stream().map(Construct::logicalId).toList()));
    }
    if (!connectionTools.isEmpty()) {
      n.set("connectionTools", m.valueToTree(connectionTools.stream().map(Construct::logicalId).toList()));
    }
    putIfSet(n, "checkEveryMinutes", checkEveryMinutes, m);
    putIfSet(n, "fullCheckEveryHours", fullCheckEveryHours, m);
    putIfSet(n, "maxAttempts", maxAttempts, m);
    putIfSet(n, "timeoutSeconds", timeoutSeconds, m);
    return n;
  }
}
