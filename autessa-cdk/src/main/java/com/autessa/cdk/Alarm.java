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
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * When one of the project's {@link Metric}s needs a person. Autessa looks at it every minute for each company the project
 * is deployed to: it is in ALARM while each of the last {@code periods} whole periods breaches, OK otherwise. Its state
 * shows on the tenant's Deployments page.
 *
 * <pre>{@code
 * project.alarm("stalled").metric(finished).dimension("Lane", "long")
 *     .comparison(Alarm.Comparison.LT).threshold(1).periods(3).periodSeconds(600);
 * }</pre>
 */
public final class Alarm extends Construct {

  /** {@code SUM}: added up over a period, no data is 0. {@code MAX}: the highest value in it, no data never breaches. */
  public enum Statistic {
    SUM,
    MAX
  }

  /** How the period's value compares with the threshold when it breaches. */
  public enum Comparison {
    GT,
    GTE,
    LT,
    LTE
  }

  static final int MAX_PERIODS = 60;
  static final int MAX_WINDOW_SECONDS = 86_400;
  static final int MAX_VALUE_LENGTH = 64;
  static final Pattern VALUE = Pattern.compile("^[A-Za-z0-9_.:/-]{1," + MAX_VALUE_LENGTH + "}$");

  private Metric metric;
  private final Map<String, String> dimensions = new LinkedHashMap<>();
  private Statistic statistic;
  private Double threshold;
  private Comparison comparison;
  private Integer periods;
  private Integer periodSeconds;
  private String description;

  Alarm(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "alarm";
  }

  /** The project metric it watches. */
  public Alarm metric(Metric metric) {
    this.metric = Objects.requireNonNull(metric, "metric");
    return this;
  }

  /**
   * Only the values where this dimension of the metric is {@code value} (a short code: letters, digits, {@code _ - . : /},
   * at most 64). Without any, all values together.
   */
  public Alarm dimension(String name, String value) {
    Objects.requireNonNull(name, "name");
    String v = value == null ? "" : value.trim();
    if (!VALUE.matcher(v).matches()) {
      throw new IllegalArgumentException("Alarm " + logicalId() + ": the value of " + name
          + " must be a short code (letters, digits, _ - . : /, at most " + MAX_VALUE_LENGTH + ").");
    }
    dimensions.put(name, v);
    return this;
  }

  /** {@code SUM} when not set. */
  public Alarm statistic(Statistic statistic) {
    this.statistic = Objects.requireNonNull(statistic, "statistic");
    return this;
  }

  public Alarm threshold(double threshold) {
    if (!Double.isFinite(threshold)) {
      throw new IllegalArgumentException("Alarm " + logicalId() + " needs threshold, a number.");
    }
    this.threshold = threshold;
    return this;
  }

  public Alarm comparison(Comparison comparison) {
    this.comparison = Objects.requireNonNull(comparison, "comparison");
    return this;
  }

  /** How many periods in a row must breach, 1 to 60. 1 when not set. */
  public Alarm periods(int periods) {
    if (periods < 1 || periods > MAX_PERIODS) {
      throw new IllegalArgumentException("Alarm " + logicalId() + ": periods is a whole number from 1 to " + MAX_PERIODS + ".");
    }
    this.periods = periods;
    return this;
  }

  /** How long a period is: whole minutes, 60 to 86400. 300 when not set. */
  public Alarm periodSeconds(int seconds) {
    if (seconds < 60 || seconds > MAX_WINDOW_SECONDS) {
      throw new IllegalArgumentException(
          "Alarm " + logicalId() + ": periodSeconds is a whole number from 60 to " + MAX_WINDOW_SECONDS + ".");
    }
    if (seconds % 60 != 0) {
      throw new IllegalArgumentException("Alarm " + logicalId() + ": periodSeconds is whole minutes (a multiple of 60).");
    }
    this.periodSeconds = seconds;
    return this;
  }

  public Alarm description(String description) {
    this.description = description;
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (metric == null) {
      throw new IllegalArgumentException("Alarm " + logicalId() + " needs metric, the project metric it watches.");
    }
    if (comparison == null) {
      throw new IllegalArgumentException("Alarm " + logicalId() + ": comparison is GT, GTE, LT or LTE.");
    }
    if (threshold == null) {
      throw new IllegalArgumentException("Alarm " + logicalId() + " needs threshold, a number.");
    }
    long window = (long) (periods == null ? 1 : periods) * (periodSeconds == null ? 300 : periodSeconds);
    if (window > MAX_WINDOW_SECONDS) {
      throw new IllegalArgumentException("Alarm " + logicalId() + " looks " + window + " seconds back; at most "
          + MAX_WINDOW_SECONDS + " (one day).");
    }
    for (String dim : dimensions.keySet()) {
      if (!metric.dimensionNames().contains(dim)) {
        throw new IllegalArgumentException("Alarm " + logicalId() + ": the metric \"" + metric.metricName()
            + "\" has no dimension \"" + dim + "\".");
      }
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("metric", metric.metricName());
    if (!dimensions.isEmpty()) {
      ObjectNode d = n.putObject("dimensions");
      dimensions.forEach(d::put);
    }
    putIfSet(n, "statistic", statistic, m);
    BigDecimal t = BigDecimal.valueOf(threshold).stripTrailingZeros();
    if (t.scale() <= 0 && t.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE)) < 0) {
      n.put("threshold", t.longValueExact());
    } else {
      n.put("threshold", threshold);
    }
    n.put("comparison", comparison.name());
    putIfSet(n, "periods", periods, m);
    putIfSet(n, "periodSeconds", periodSeconds, m);
    putIfSet(n, "description", description, m);
    return n;
  }
}
