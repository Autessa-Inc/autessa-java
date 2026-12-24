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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Objects;

/**
 * A work queue. Tools and apps name it with {@link #idRef()}.
 *
 * <pre>{@code
 * project.workQueue("reads").maxConcurrency(5).stages("read", "check");
 * }</pre>
 */
public final class WorkQueue extends Construct {

  /** {@code WORKER} for long work, {@code LAMBDA} for short work. */
  public enum Runtime {
    WORKER,
    LAMBDA
  }

  /**
   * Which workers take a queue's items. {@code INTAKE} only takes new files in, {@code MODEL_CALLS} is for items that are
   * one AI model call each, {@code STANDARD} is everything else. The first two need bulk processing, which Autessa turns on
   * for a company.
   */
  public enum Workers {
    STANDARD,
    INTAKE,
    MODEL_CALLS
  }

  private String name;
  private String description;
  private Runtime runtime;
  private Integer maxConcurrency;
  private Integer maxAttempts;
  private Integer timeoutSeconds;
  private List<String> stages = List.of();
  private boolean pauseForUpgrades;
  private Workers workers;
  private boolean staleAfterUpgrade;
  private Boolean refuseWhileUpdateRequired;

  WorkQueue(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "workQueue";
  }

  /** The queue's name; the logical id when not set. */
  public WorkQueue name(String name) {
    this.name = name;
    return this;
  }

  public WorkQueue description(String description) {
    this.description = description;
    return this;
  }

  /** {@code WORKER} when not set. It can't change once the queue exists. */
  public WorkQueue runtime(Runtime runtime) {
    this.runtime = Objects.requireNonNull(runtime, "runtime");
    return this;
  }

  /** Items at once to start with; no limit when not set. Once someone changes it in the tenant, their value stays. */
  public WorkQueue maxConcurrency(int items) {
    this.maxConcurrency = positive("maxConcurrency", items);
    return this;
  }

  public WorkQueue maxAttempts(int attempts) {
    this.maxAttempts = positive("maxAttempts", attempts);
    return this;
  }

  /** Time limit for each try of an item. */
  public WorkQueue timeoutSeconds(int seconds) {
    this.timeoutSeconds = positive("timeoutSeconds", seconds);
    return this;
  }

  /** Stage names. An earlier stage's items run first. */
  public WorkQueue stages(String... stages) {
    this.stages = List.of(stages);
    return this;
  }

  /** Hold the queue while a deploy changes the project, and until its upgrade steps are done. */
  public WorkQueue pauseForUpgrades() {
    this.pauseForUpgrades = true;
    return this;
  }

  /** Left as it is in the tenant when not set. */
  public WorkQueue workers(Workers workers) {
    this.workers = Objects.requireNonNull(workers, "workers");
    return this;
  }

  /**
   * An item queued before a deploy that changed an agent or tool it names (or before a release marked as breaking queued
   * work) completes without running, with result {@code {skipped: STALE_AFTER_UPGRADE}}; the project queues it again.
   */
  public WorkQueue staleAfterUpgrade() {
    this.staleAfterUpgrade = true;
    return this;
  }

  /**
   * While the project has a required update or upgrade step pending, new work is refused (HTTP 409, code
   * {@code APP_UPDATE_REQUIRED}); work queued by running items still goes on. On when not set: pass {@code false} to keep
   * taking new work.
   */
  public WorkQueue refuseWhileUpdateRequired(boolean refuse) {
    this.refuseWhileUpdateRequired = refuse;
    return this;
  }

  private int positive(String field, int value) {
    if (value < 1) {
      throw new IllegalArgumentException("Work queue " + logicalId() + ": " + field + " must be 1 or more");
    }
    return value;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", name != null ? name : logicalId());
    putIfSet(n, "description", description, m);
    putIfSet(n, "runtime", runtime, m);
    putIfSet(n, "maxConcurrency", maxConcurrency, m);
    putIfSet(n, "maxAttempts", maxAttempts, m);
    putIfSet(n, "timeoutSeconds", timeoutSeconds, m);
    if (!stages.isEmpty()) {
      ArrayNode list = n.putArray("stages");
      stages.forEach(list::add);
    }
    putIfSet(n, "pauseForUpgrades", pauseForUpgrades ? true : null, m);
    putIfSet(n, "workers", workers, m);
    putIfSet(n, "staleAfterUpgrade", staleAfterUpgrade ? true : null, m);
    putIfSet(n, "refuseWhileUpdateRequired", refuseWhileUpdateRequired, m);
    return n;
  }
}
