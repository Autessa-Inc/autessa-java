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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * A columnar table for large volumes of events or records, queried with SQL. Use {@link Table} for rows people edit.
 *
 * <pre>{@code
 * AnalyticsTable events = project.analyticsTable("web-events")
 *     .name("web_events")
 *     .column("seen_at", AnalyticsType.TIMESTAMPTZ, c -> c.nullable(false))
 *     .column("bytes", AnalyticsType.LONG, c -> c.unit("bytes"))
 *     .column("client", AnalyticsType.STRUCT, c -> c.field("ip", AnalyticsType.IP))
 *     .partitionBy("seen_at", AnalyticsTable.Transform.DAY)
 *     .sortBy("seen_at", AnalyticsTable.Direction.DESC);
 * }</pre>
 */
public final class AnalyticsTable extends Construct {

  /** How a column splits rows into files. */
  public enum Transform {
    IDENTITY,
    YEAR,
    MONTH,
    DAY,
    HOUR,
    BUCKET,
    TRUNCATE
  }

  public enum Direction {
    ASC,
    DESC
  }

  public enum NullOrder {
    NULLS_FIRST,
    NULLS_LAST
  }

  /** How a load reads a number into a timestamp. */
  public enum SourceFormat {
    EPOCH_SECONDS,
    EPOCH_MILLIS,
    EPOCH_MICROS
  }

  private static final Pattern SQL_NAME = Pattern.compile("^[a-z_][a-z0-9_]{0,62}$");

  private record Partition(String column, Transform transform, Integer width) {}

  private record Sort(String column, Direction direction, NullOrder nullOrder) {}

  private final Project project;
  private String name;
  private String sqlName;
  private final Map<String, Column> columns = new LinkedHashMap<>();
  private final List<Partition> partitions = new ArrayList<>();
  private final List<Sort> sorts = new ArrayList<>();

  AnalyticsTable(Project project, String logicalId) {
    super(logicalId);
    this.project = project;
  }

  @Override
  public String kind() {
    return "analytics table";
  }

  /** The display name. Defaults to the logical id. */
  public AnalyticsTable name(String name) {
    this.name = name;
    return this;
  }

  /** The name SQL queries use. Defaults to the table name in snake_case. */
  public AnalyticsTable sqlName(String sqlName) {
    checkName("sqlName", sqlName);
    this.sqlName = sqlName;
    return this;
  }

  public AnalyticsTable column(String name, AnalyticsType type) {
    return column(name, type, c -> {});
  }

  /** Adds a column. Its name is the one SQL uses: lowercase letters, digits and underscores. */
  public AnalyticsTable column(String name, AnalyticsType type, Consumer<Column> options) {
    checkName("column", name);
    Column c = new Column(name, type);
    options.accept(c);
    if (Boolean.TRUE.equals(c.masked) && type != AnalyticsType.STRING) {
      throw fail("column \"" + name + "\" can't be masked: only STRING columns can.");
    }
    if (columns.putIfAbsent(name, c) != null) {
      throw fail("has two columns named \"" + name + "\".");
    }
    return this;
  }

  /** Splits rows into files by this column. A query that filters on it reads less data. At most two. */
  public AnalyticsTable partitionBy(String column, Transform transform) {
    return addPartition(new Partition(column, transform, null));
  }

  /** {@code BUCKET} (width = number of buckets) or {@code TRUNCATE} (width = length kept). */
  public AnalyticsTable partitionBy(String column, Transform transform, int width) {
    return addPartition(new Partition(column, transform, width));
  }

  private AnalyticsTable addPartition(Partition p) {
    boolean needsWidth = p.transform == Transform.BUCKET || p.transform == Transform.TRUNCATE;
    if (needsWidth && (p.width == null || p.width <= 0)) {
      throw fail("partitionBy \"" + p.column + "\" with " + p.transform + " needs a width above 0.");
    }
    if (partitions.size() == 2) {
      throw fail("can be partitioned by at most two columns.");
    }
    partitions.add(p);
    return this;
  }

  /** The order rows are kept in inside each file. Call it once per column, most important first. */
  public AnalyticsTable sortBy(String column, Direction direction) {
    return sortBy(column, direction, null);
  }

  public AnalyticsTable sortBy(String column, Direction direction, NullOrder nullOrder) {
    sorts.add(new Sort(column, direction, nullOrder));
    return this;
  }

  /** A row-level security policy on this table, like {@link Table#rowLevelSecurity}. */
  public AnalyticsTable rowLevelSecurity(
      String name, List<Table.Operation> operations, Map<String, Object> predicate, Role... roles) {
    project.addRls(new Table.RlsPolicy(logicalId() + "-" + name, this, name, operations, predicate, new Table.Policy(), roles));
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (columns.isEmpty()) {
      throw fail("needs at least one column.");
    }
    partitions.forEach(p -> checkLayout("partitionBy", p.column));
    sorts.forEach(s -> checkLayout("sortBy", s.column));
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    ObjectNode schema = n.putObject("schema");
    schema.put("tableName", name != null ? name : logicalId());
    schema.put("dbType", "ANALYTICS");
    ArrayNode cols = schema.putArray("columnDefinitions");
    columns.values().forEach(c -> cols.add(c.toManifest(m)));
    ObjectNode layout = m.createObjectNode();
    putIfSet(layout, "sqlName", sqlName, m);
    for (Partition p : partitions) {
      ObjectNode f = layout.withArray("partitionSpec").addObject();
      f.put("column", p.column);
      f.put("transform", p.transform.name());
      putIfSet(f, "width", p.width, m);
    }
    for (Sort s : sorts) {
      ObjectNode f = layout.withArray("sortOrder").addObject();
      f.put("column", s.column);
      f.put("direction", s.direction.name());
      putIfSet(f, "nullOrder", s.nullOrder, m);
    }
    if (!layout.isEmpty()) {
      schema.set("analytics", layout);
    }
    return n;
  }

  private void checkLayout(String setting, String column) {
    Column c = columns.get(column);
    if (c == null) {
      throw fail(setting + " column \"" + column + "\" is not a column.");
    }
    if (Boolean.TRUE.equals(c.masked)) {
      throw fail(setting + " can't use the masked column \"" + column + "\".");
    }
  }

  private void checkName(String what, String value) {
    if (value == null || !SQL_NAME.matcher(value).matches()) {
      throw fail(what + " \"" + value + "\" must use lowercase letters, digits and underscores.");
    }
  }

  private IllegalArgumentException fail(String why) {
    return new IllegalArgumentException("AnalyticsTable " + logicalId() + ": " + why);
  }

  /**
   * What a type needs: precision and scale for DECIMAL, fields for STRUCT, an element type for ARRAY, a value type
   * for MAP.
   *
   * @param <S> the type the setters return, so a column's own options can follow them
   */
  public abstract static class Shape<S extends Shape<S>> {
    private final AnalyticsType type;
    private Integer precision;
    private Integer scale;
    private final List<Field> fields = new ArrayList<>();
    private Nested elementType;
    private Nested valueType;
    private SourceFormat sourceFormat;

    private record Field(String name, Nested shape, String sourceName) {}

    Shape(AnalyticsType type) {
      this.type = type;
    }

    abstract S self();

    /** DECIMAL: total digits (1 to 38) and digits after the decimal point. */
    public S decimal(int precision, int scale) {
      this.precision = precision;
      this.scale = scale;
      return self();
    }

    /** STRUCT: adds a named field. */
    public S field(String name, AnalyticsType type) {
      return field(name, type, f -> {});
    }

    public S field(String name, AnalyticsType type, Consumer<Nested> options) {
      return field(name, type, null, options);
    }

    /** STRUCT: adds a field that a load reads from {@code sourceName}, when the key isn't the field's name. */
    public S field(String name, AnalyticsType type, String sourceName, Consumer<Nested> options) {
      fields.add(new Field(name, nested(type, options), sourceName));
      return self();
    }

    /** ARRAY: what each item is. */
    public S elementType(AnalyticsType type) {
      return elementType(type, e -> {});
    }

    public S elementType(AnalyticsType type, Consumer<Nested> options) {
      this.elementType = nested(type, options);
      return self();
    }

    /** MAP: what each value is. Keys are always text. */
    public S valueType(AnalyticsType type) {
      return valueType(type, v -> {});
    }

    public S valueType(AnalyticsType type, Consumer<Nested> options) {
      this.valueType = nested(type, options);
      return self();
    }

    /** TIMESTAMP and TIMESTAMPTZ: how a load reads a number. Without it, numbers are refused. */
    public S sourceFormat(SourceFormat format) {
      this.sourceFormat = format;
      return self();
    }

    private static Nested nested(AnalyticsType type, Consumer<Nested> options) {
      Nested s = new Nested(type);
      options.accept(s);
      return s;
    }

    ObjectNode shapeManifest(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      n.put("type", type.name());
      putIfSet(n, "precision", precision, m);
      putIfSet(n, "scale", scale, m);
      for (Field f : fields) {
        ObjectNode e = n.withArray("fields").addObject();
        e.put("name", f.name);
        e.set("analytics", f.shape.shapeManifest(m));
        putIfSet(e, "sourceName", f.sourceName, m);
      }
      if (elementType != null) {
        n.set("elementType", elementType.shapeManifest(m));
      }
      if (valueType != null) {
        n.set("valueType", valueType.shapeManifest(m));
      }
      putIfSet(n, "sourceFormat", sourceFormat, m);
      return n;
    }
  }

  /** A type inside a STRUCT, ARRAY or MAP. */
  public static final class Nested extends Shape<Nested> {
    Nested(AnalyticsType type) {
      super(type);
    }

    @Override
    Nested self() {
      return this;
    }
  }

  /** One column's options. */
  public static final class Column extends Shape<Column> {
    private final String name;
    private final String columnType;
    private Boolean nullable;
    private Boolean masked;
    private String comment;
    private String sourceName;
    private List<String> synonyms;
    private Boolean pii;
    private String unit;

    Column(String name, AnalyticsType type) {
      super(type);
      this.name = name;
      this.columnType = type.columnType;
    }

    @Override
    Column self() {
      return this;
    }

    public Column nullable(boolean nullable) {
      this.nullable = nullable;
      return this;
    }

    /** Encrypted, and hidden from people and keys without unmask permission. STRING only. */
    public Column masked() {
      this.masked = true;
      return this;
    }

    public Column comment(String comment) {
      this.comment = comment;
      return this;
    }

    /** The key a load reads this column from, when it isn't the column name. */
    public Column sourceName(String sourceName) {
      this.sourceName = sourceName;
      return this;
    }

    /** Other names agents may use for this column. */
    public Column synonyms(String... synonyms) {
      this.synonyms = List.of(synonyms);
      return this;
    }

    /** Holds personal data. */
    public Column pii() {
      this.pii = true;
      return this;
    }

    /** Unit of measure, such as {@code USD} or {@code ms}. */
    public Column unit(String unit) {
      this.unit = unit;
      return this;
    }

    ObjectNode toManifest(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      n.put("columnName", name);
      n.put("columnType", columnType);
      putIfSet(n, "columnComment", comment, m);
      if (Boolean.FALSE.equals(nullable)) {
        n.put("required", true);
      }
      putIfSet(n, "masked", masked, m);
      ObjectNode analytics = shapeManifest(m);
      putIfSet(analytics, "synonyms", synonyms, m);
      putIfSet(analytics, "pii", pii, m);
      putIfSet(analytics, "unit", unit, m);
      putIfSet(analytics, "sourceName", sourceName, m);
      n.set("analytics", analytics);
      return n;
    }
  }
}
