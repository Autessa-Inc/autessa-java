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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Runs a tool, an agent or a manager on a schedule.
 *
 * <pre>{@code
 * project.scheduledEvent("nightly").target(cleanup).cron("0 2 * * *").timeZone("UTC");
 * }</pre>
 */
public final class ScheduledEvent extends Construct {

  private Construct target;
  private final Map<String, Object> config = new LinkedHashMap<>();

  ScheduledEvent(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "scheduledEvent";
  }

  public ScheduledEvent target(Tool tool) {
    return target((Construct) tool);
  }

  public ScheduledEvent target(Agent agent) {
    return target((Construct) agent);
  }

  public ScheduledEvent target(Manager manager) {
    return target((Construct) manager);
  }

  private ScheduledEvent target(Construct c) {
    this.target = Objects.requireNonNull(c, "target");
    return this;
  }

  /** When it runs, as a cron expression, for example {@code 0 9 * * MON}. */
  public ScheduledEvent cron(String cron) {
    config.put("cron", cron);
    return this;
  }

  /** The time zone the cron expression is read in, for example {@code UTC}. */
  public ScheduledEvent timeZone(String timeZone) {
    config.put("timeZone", timeZone);
    return this;
  }

  /** Other schedule settings, passed through as-is. */
  public ScheduledEvent config(Map<String, ?> settings) {
    config.putAll(settings);
    return this;
  }

  /** One other schedule setting, passed through as-is. */
  public ScheduledEvent property(String key, Object value) {
    config.put(key, value);
    return this;
  }

  @Override
  List<String> dependencies() {
    return target == null ? List.of() : List.of(target.logicalId());
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (target == null) {
      throw new IllegalArgumentException("ScheduledEvent " + logicalId() + " needs a target: a tool, agent or manager.");
    }
    if (config.isEmpty()) {
      throw new IllegalArgumentException("ScheduledEvent " + logicalId() + " needs a schedule, for example cron(\"0 9 * * MON\").");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.set("config", m.valueToTree(config));
    n.put("targetRef", target.logicalId());
    return n;
  }
}
