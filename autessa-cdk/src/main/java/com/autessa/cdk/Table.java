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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * An AutessaDB table.
 *
 * <pre>{@code
 * Table tickets = project.table("tickets")
 *     .name("Support tickets")
 *     .column("subject", ColumnType.SHORT_TEXT)
 *     .column("body", ColumnType.LONG_TEXT, c -> c.sensitive())
 *     .select("status", "OPEN", "CLOSED")
 *     .vectorize("body");
 * }</pre>
 */
public final class Table extends Construct {

  /** What a row-level security policy covers. */
  public enum Operation {
    READ,
    WRITE,
    DELETE
  }

  private final Project project;
  private String name;
  private final List<Column> columns = new ArrayList<>();
  private final List<Map<String, Object>> indexes = new ArrayList<>();
  private Boolean knowledgeBase;
  private final List<String> vectorize = new ArrayList<>();
  private final List<Map<String, Object>> seedData = new ArrayList<>();

  Table(Project project, String logicalId) {
    super(logicalId);
    this.project = project;
  }

  @Override
  public String kind() {
    return "table";
  }

  /** The display name. Defaults to the logical id. */
  public Table name(String name) {
    this.name = name;
    return this;
  }

  public Table column(String name, ColumnType type) {
    return column(name, type, c -> {});
  }

  /** Adds a column and sets its options, e.g. {@code c -> c.nullable(false).indexed()}. */
  public Table column(String name, ColumnType type, Consumer<Column> options) {
    Column c = new Column(name, type);
    options.accept(c);
    columns.add(c);
    return this;
  }

  /** A single-select column with its choices. */
  public Table select(String name, String... options) {
    return column(name, ColumnType.SINGLE_SELECT, c -> c.options(options));
  }

  /** An index on one or more columns. */
  public Table index(boolean unique, String... columnNames) {
    Map<String, Object> idx = new LinkedHashMap<>();
    idx.put("columns", Arrays.asList(columnNames));
    idx.put("unique", unique);
    indexes.add(idx);
    return this;
  }

  /** Makes the table a knowledge base agents can search. */
  public Table knowledgeBase(boolean on) {
    this.knowledgeBase = on;
    return this;
  }

  /** Columns to embed for semantic search. */
  public Table vectorize(String... columnNames) {
    vectorize.addAll(Arrays.asList(columnNames));
    return this;
  }

  /** A row to insert when the table is created (column name to plain value). */
  public Table seed(Map<String, Object> row) {
    seedData.add(new LinkedHashMap<>(row));
    return this;
  }

  /**
   * A row-level security policy on this table. Its logical id is {@code <table>-<name>}.
   *
   * @param predicate the filter rows must match, e.g. {@code Map.of("column", "ownerEmail", "equals",
   *     "{{user.email}}")}
   */
  public Table rowLevelSecurity(String name, List<Operation> operations, Map<String, Object> predicate, Role... roles) {
    project.addRls(new RlsPolicy(logicalId() + "-" + name, this, name, operations, predicate, roles));
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    // The AutessaDB table schema, as the bundle format carries it.
    ObjectNode schema = n.putObject("schema");
    schema.put("tableName", name != null ? name : logicalId());
    ArrayNode cols = schema.putArray("columnDefinitions");
    for (Column c : columns) {
      ObjectNode col = c.toManifest(m);
      if (vectorize.contains(c.name)) {
        col.put("vectorizeField", true);
      }
      cols.add(col);
    }
    if (!indexes.isEmpty()) {
      schema.set("indexes", m.valueToTree(indexes));
    }
    putIfSet(schema, "knowledgeBase", knowledgeBase, m);
    if (!vectorize.isEmpty()) {
      schema.set("vectorize", m.valueToTree(vectorize));
    }
    if (!seedData.isEmpty()) {
      n.set("seedData", m.valueToTree(seedData));
    }
    return n;
  }

  /** One column's options. */
  public static final class Column {
    private final String name;
    private final ColumnType type;
    private Boolean nullable;
    private Object defaultValue;
    private Boolean indexed;
    private Boolean masked;
    private Boolean sensitive;
    private List<String> options;

    Column(String name, ColumnType type) {
      this.name = name;
      this.type = type;
    }

    public Column nullable(boolean nullable) {
      this.nullable = nullable;
      return this;
    }

    public Column defaultValue(Object value) {
      this.defaultValue = value;
      return this;
    }

    public Column indexed() {
      this.indexed = true;
      return this;
    }

    /** Shown masked to people without access to the raw value. */
    public Column masked() {
      this.masked = true;
      return this;
    }

    /** Holds sensitive data (stricter handling and auditing). */
    public Column sensitive() {
      this.sensitive = true;
      return this;
    }

    public Column options(String... options) {
      this.options = Arrays.asList(options);
      return this;
    }

    ObjectNode toManifest(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      n.put("columnName", name);
      n.put("columnType", type.name());
      if (nullable != null) {
        n.put("required", !nullable);
      }
      putIfSet(n, "defaultValue", defaultValue, m);
      putIfSet(n, "indexed", indexed, m);
      putIfSet(n, "masked", masked, m);
      putIfSet(n, "sensitive", sensitive, m);
      putIfSet(n, "allowedValues", options, m);
      return n;
    }
  }

  /** A row-level security policy. Created with {@link Table#rowLevelSecurity}. */
  static final class RlsPolicy extends Construct {
    private final Table table;
    private final String name;
    private final List<Operation> operations;
    private final Map<String, Object> predicate;
    private final Role[] roles;

    RlsPolicy(String logicalId, Table table, String name, List<Operation> ops, Map<String, Object> predicate, Role[] roles) {
      super(logicalId);
      this.table = table;
      this.name = name;
      this.operations = ops;
      this.predicate = predicate;
      this.roles = roles;
    }

    @Override
    public String kind() {
      return "rowLevelSecurity";
    }

    @Override
    protected ObjectNode toManifest(ObjectMapper m) {
      // permissions.rowLevelSecurity takes one {table, role, rowPredicate, writeCheck} entry per role; the
      // project writes each of these entries there.
      ObjectNode n = m.createObjectNode();
      ArrayNode entries = n.putArray("entries");
      boolean writes = operations.contains(Operation.WRITE) || operations.contains(Operation.DELETE);
      for (Role role : roles) {
        ObjectNode e = entries.addObject();
        e.put("table", table.logicalId());
        e.put("role", role.logicalId());
        putIfSet(e, "rowPredicate", predicate, m);
        e.put("writeCheck", writes ? "SAME_AS_READ" : "NONE");
      }
      return n;
    }
  }
}
