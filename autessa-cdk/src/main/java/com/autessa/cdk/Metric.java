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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * A number the project's scripts send: {@code metrics.count(name, dims?, n?)} for a {@link Kind#COUNT} metric, {@code
 * metrics.gauge(name, value)} or {@code metrics.gauge(name, dims, value)} for a {@link Kind#GAUGE}. It is charted per
 * company and project, and an {@link Alarm} can watch it. Only declared names are kept: a script that sends an undeclared
 * name gets {@code false} and a warning in its log.
 *
 * <pre>{@code
 * Metric finished = project.metric("finished").name("RecordsFinished").dimensions("Lane");
 * }</pre>
 */
public final class Metric extends Construct {

  /** How the value reads on a chart. */
  public enum Unit {
    COUNT,
    SECONDS,
    MILLISECONDS,
    BYTES,
    PERCENT,
    NONE
  }

  /** {@code COUNT} is added up; {@code GAUGE} is set to a value (the last in each minute wins). */
  public enum Kind {
    COUNT,
    GAUGE
  }

  static final Pattern NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");
  static final Pattern DIMENSION = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,31}$");
  static final int MAX_DIMENSIONS = 3;
  /** Dimensions the platform adds itself. */
  static final Set<String> RESERVED_DIMENSIONS = Set.of("stage", "project", "company", "pool");

  private String name;
  private Unit unit;
  private Kind kind;
  private final List<String> dimensions = new ArrayList<>();
  private String description;

  Metric(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "metric";
  }

  /**
   * What scripts call it: a letter, then letters, digits and {@code _}, at most 64. The logical id when not set (which then
   * must fit the same rule).
   */
  public Metric name(String name) {
    this.name = checkName(Objects.requireNonNull(name, "name"));
    return this;
  }

  /** {@code COUNT} when not set. */
  public Metric unit(Unit unit) {
    this.unit = Objects.requireNonNull(unit, "unit");
    return this;
  }

  /** {@code COUNT} when not set. */
  public Metric kind(Kind kind) {
    this.kind = Objects.requireNonNull(kind, "kind");
    return this;
  }

  /** Shorthand for {@code kind(Kind.GAUGE)}. */
  public Metric gauge() {
    return kind(Kind.GAUGE);
  }

  /**
   * Names a script may split it by, at most 3. Each value a script sends is a short code; a run may use at most 25 values of
   * each. {@code Stage}, {@code Project}, {@code Company} and {@code Pool} are added by the platform and can't be used.
   */
  public Metric dimensions(String... dimensions) {
    for (String d : dimensions) {
      String dim = Objects.requireNonNull(d, "dimension").trim();
      if (!DIMENSION.matcher(dim).matches()) {
        throw new IllegalArgumentException("Metric " + logicalId() + ": the dimension \"" + dim
            + "\" must start with a letter and have only letters, digits and _ (at most 32).");
      }
      if (RESERVED_DIMENSIONS.contains(dim.toLowerCase(Locale.ROOT))) {
        throw new IllegalArgumentException("Metric " + logicalId() + ": the platform adds the dimension \"" + dim + "\" itself.");
      }
      if (this.dimensions.stream().anyMatch(x -> x.equalsIgnoreCase(dim))) {
        throw new IllegalArgumentException("Metric " + logicalId() + " lists the dimension \"" + dim + "\" twice.");
      }
      this.dimensions.add(dim);
    }
    if (this.dimensions.size() > MAX_DIMENSIONS) {
      throw new IllegalArgumentException("Metric " + logicalId() + " has " + this.dimensions.size() + " dimensions; at most "
          + MAX_DIMENSIONS + ".");
    }
    return this;
  }

  public Metric description(String description) {
    this.description = description;
    return this;
  }

  /** What scripts call it: {@link #name(String)}, or the logical id. */
  public String metricName() {
    return name != null ? name : logicalId();
  }

  /** The names it may be split by. */
  public List<String> dimensionNames() {
    return List.copyOf(dimensions);
  }

  private String checkName(String n) {
    if (!NAME.matcher(n).matches()) {
      throw new IllegalArgumentException("Metric " + logicalId() + ": the name \"" + n
          + "\" must start with a letter and have only letters, digits and _ (at most 64).");
    }
    return n;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (name == null) {
      checkName(logicalId());
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    putIfSet(n, "name", name, m);
    putIfSet(n, "unit", unit, m);
    putIfSet(n, "kind", kind, m);
    if (!dimensions.isEmpty()) {
      ArrayNode a = n.putArray("dimensions");
      dimensions.forEach(a::add);
    }
    putIfSet(n, "description", description, m);
    return n;
  }
}
