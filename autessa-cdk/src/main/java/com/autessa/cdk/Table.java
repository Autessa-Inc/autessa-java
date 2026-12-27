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

  /** How a policy's roles see a column. */
  public enum Visibility {
    VISIBLE,
    MASKED,
    HIDDEN
  }

  /** How a masked column's value is shown. */
  public enum MaskStrategy {
    REDACT,
    LAST_FOUR,
    HASH
  }

  private final Project project;
  private String name;
  private final List<Column> columns = new ArrayList<>();
  private final List<Map<String, Object>> indexes = new ArrayList<>();
  private Boolean knowledgeBase;
  private boolean roleOnly;
  private final List<String> tags = new ArrayList<>();
  private Boolean appendOnly;
  private boolean rowShares;
  private String shareGroup;
  private String shareGroupColumn;
  private final List<String> vectorize = new ArrayList<>();
  private final List<Map<String, Object>> seedData = new ArrayList<>();
  private final List<RlsPolicy> policies = new ArrayList<>();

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
    c.check(logicalId());
    for (Column other : columns) {
      if (other.name.equals(name)) {
        throw new IllegalArgumentException("Table " + logicalId() + " has two columns named \"" + name + "\".");
      }
    }
    columns.add(c);
    return this;
  }

  private static final java.util.Set<String> BUILT_IN_COLUMNS = java.util.Set.of("id", "created_at", "updated_at");

  /** A single-select column with its choices. */
  public Table select(String name, String... options) {
    return column(name, ColumnType.SINGLE_SELECT, c -> c.options(options));
  }

  /**
   * An index on one or more columns, built by the deploy. It may also name the built-in columns {@code id},
   * {@code created_at} and {@code updated_at}, e.g. {@code index(false, "request_ref", "stage", "updated_at", "id")} to
   * page through one request's rows in order. Name the columns after adding them.
   */
  public Table index(boolean unique, String... columnNames) {
    java.util.Set<String> names = new java.util.HashSet<>();
    for (Column c : columns) {
      names.add(c.name);
    }
    boolean onlyBuiltIn = columnNames.length > 0;
    for (String n : columnNames) {
      boolean builtIn = BUILT_IN_COLUMNS.contains(n) && !names.contains(n);
      if (!names.contains(n) && !builtIn) {
        throw new IllegalArgumentException("Table " + logicalId() + ": index column \"" + n + "\" is not a column.");
      }
      onlyBuiltIn &= builtIn;
    }
    if (onlyBuiltIn) {
      throw new IllegalArgumentException("Table " + logicalId() + ": an index of only built-in columns is already there.");
    }
    Map<String, Object> idx = new LinkedHashMap<>();
    idx.put("columns", Arrays.asList(columnNames));
    idx.put("unique", unique);
    indexes.add(idx);
    return this;
  }

  /** Deploy order: the roles of its row-level security, then the tables its foreign keys name. */
  @Override
  List<String> dependencies() {
    List<String> out = new ArrayList<>();
    for (RlsPolicy p : policies) {
      out.addAll(p.dependencies());
    }
    for (Column c : columns) {
      if (c.references != null) {
        out.add(c.references);
      }
    }
    return out;
  }

  boolean hasColumn(String name) {
    return columns.stream().anyMatch(c -> c.name.equals(name));
  }

  /** Makes the table a knowledge base agents can search. */
  public Table knowledgeBase(boolean on) {
    this.knowledgeBase = on;
    return this;
  }

  /** Tags shown with the table in Autessa. */
  public Table tags(String... tags) {
    this.tags.addAll(Arrays.asList(tags));
    return this;
  }

  /** Rows can be added but never changed or deleted. */
  public Table appendOnly() {
    this.appendOnly = true;
    return this;
  }

  /**
   * Only someone with a role on it, or its admins, may use this table. Without it, anyone the table is shared with who has
   * no role sees every row. A deploy turns this on, never off.
   */
  public Table roleOnly() {
    this.roleOnly = true;
    return this;
  }

  boolean isRoleOnly() {
    return roleOnly;
  }

  /** The row predicate for "the rows shared with this person" (the table needs {@link #rowShares}). */
  public static final Map<String, Object> ROW_SHARED = Map.of("kind", "ROW_SHARE");

  private static final java.util.regex.Pattern SHARE_GROUP_NAME = java.util.regex.Pattern.compile("^[a-z0-9][a-z0-9_.:-]{0,99}$");

  /**
   * Row sharing, one row at a time: rows can be shared with people, teams or the whole company
   * ({@code autessa.autessadb.shares}). A new row is shared with whoever wrote it. A role limits the table to the rows
   * shared with each person with {@link #ROW_SHARED}. Set when the table is created; a deploy can't change it.
   */
  public Table rowShares() {
    this.rowShares = true;
    return this;
  }

  /**
   * Row sharing by share group: the row whose {@code groupColumn} holds K is in share group ({@code group}, K), and
   * sharing the group shares every such row, in every table naming the same group, including rows added later. A new
   * group is claimed by its first writer.
   *
   * @param group the share group, such as {@code myapp:request}: 1-100 of a-z, 0-9, {@code _ - . :}
   * @param groupColumn the indexed SHORT_TEXT column holding each row's group key (not masked)
   */
  public Table rowShares(String group, String groupColumn) {
    if (group == null || groupColumn == null) {
      throw new IllegalArgumentException("Table " + logicalId() + ": rowShares needs both group and groupColumn, or neither.");
    }
    if (!SHARE_GROUP_NAME.matcher(group).matches()) {
      throw new IllegalArgumentException("Table " + logicalId() + ": rowShares group \"" + group
          + "\" must be 1-100 of a-z, 0-9, '_', '-', '.' or ':', starting with a letter or digit.");
    }
    this.rowShares = true;
    this.shareGroup = group;
    this.shareGroupColumn = groupColumn;
    return this;
  }

  boolean hasRowShares() {
    return rowShares;
  }

  private void checkRowShares() {
    if (shareGroupColumn == null) {
      return;
    }
    Column col = columns.stream().filter(c -> c.name.equals(shareGroupColumn)).findFirst().orElse(null);
    String where = "Table " + logicalId() + ": rowShares groupColumn \"" + shareGroupColumn + "\"";
    if (col == null) {
      throw new IllegalArgumentException(where + " is not a column.");
    }
    if (col.type != ColumnType.SHORT_TEXT) {
      throw new IllegalArgumentException(where + " must be SHORT_TEXT.");
    }
    if (Boolean.TRUE.equals(col.masked)) {
      throw new IllegalArgumentException(where + " can't be masked: it holds the group's id.");
    }
    // The share check finds a group's rows through this index, so it stays a lookup on a table of any size.
    if (!Boolean.TRUE.equals(col.indexed)) {
      throw new IllegalArgumentException(where + " must be indexed.");
    }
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
    return rowLevelSecurity(name, operations, predicate, p -> {}, roles);
  }

  /**
   * A row-level security policy with column rules or its own write check, e.g. {@code p -> p.hide("salary").mask("ssn",
   * MaskStrategy.LAST_FOUR).readOnly("status")}.
   */
  public Table rowLevelSecurity(
      String name, List<Operation> operations, Map<String, Object> predicate, Consumer<Policy> options, Role... roles) {
    if (roles.length == 0) {
      throw new IllegalArgumentException("Table " + logicalId() + ": row-level security \"" + name + "\" needs at least one role.");
    }
    Policy policy = new Policy();
    options.accept(policy);
    boolean writes = operations.contains(Operation.WRITE) || operations.contains(Operation.DELETE);
    if (policy.writePredicate != null && !writes) {
      throw new IllegalArgumentException("Table " + logicalId() + ": row-level security \"" + name
          + "\" has a writePredicate, so it needs WRITE or DELETE.");
    }
    for (RlsPolicy other : policies) {
      for (Role role : roles) {
        if (java.util.Arrays.asList(other.roles).contains(role)) {
          throw new IllegalArgumentException("Table " + logicalId() + ": role \"" + role.logicalId()
              + "\" has two row-level security policies. Combine them into one.");
        }
      }
    }
    RlsPolicy rls = new RlsPolicy(logicalId() + "-" + name, this, name, operations, predicate, policy, roles);
    project.addRls(rls);
    policies.add(rls);
    return this;
  }

  /** A row-level security policy's column rules and write check. */
  public static final class Policy {
    private final Map<String, Map<String, Object>> columnRules = new LinkedHashMap<>();
    private Map<String, Object> writePredicate;

    Policy() {}

    /** How the roles see a column, and whether they may change it. Leave any of the three {@code null}. */
    public Policy columnRule(String column, Visibility visibility, MaskStrategy maskStrategy, Boolean writable) {
      Map<String, Object> rule = columnRules.computeIfAbsent(column, k -> new LinkedHashMap<>());
      rule.put("columnName", column);
      if (visibility != null) {
        rule.put("visibility", visibility.name());
      }
      if (maskStrategy != null) {
        rule.put("maskStrategy", maskStrategy.name());
      }
      if (writable != null) {
        rule.put("writable", writable);
      }
      return this;
    }

    /** The roles don't see these columns. */
    public Policy hide(String... columns) {
      for (String c : columns) {
        columnRule(c, Visibility.HIDDEN, null, null);
      }
      return this;
    }

    /** The roles see this column masked. */
    public Policy mask(String column, MaskStrategy strategy) {
      return columnRule(column, Visibility.MASKED, strategy, null);
    }

    /** The roles see these columns but may not change them. */
    public Policy readOnly(String... columns) {
      for (String c : columns) {
        columnRule(c, null, null, false);
      }
      return this;
    }

    /**
     * Writes are held to rows that match this filter, instead of the read filter ({@code writeCheck: CUSTOM}). Needs
     * {@code WRITE} or {@code DELETE}.
     */
    public Policy writePredicate(Map<String, Object> predicate) {
      this.writePredicate = new LinkedHashMap<>(predicate);
      return this;
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    for (String v : vectorize) {
      if (!hasColumn(v)) {
        throw new IllegalArgumentException("Table " + logicalId() + ": vectorize column \"" + v + "\" is not a column.");
      }
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    // The AutessaDB table schema, as the bundle format carries it.
    ObjectNode schema = n.putObject("schema");
    schema.put("tableName", name != null ? name : logicalId());
    if (Boolean.TRUE.equals(knowledgeBase)) {
      // The platform's kind of table; vectorizeField on each column says what is embedded.
      schema.put("dbType", "KNOWLEDGE_BASE");
    }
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
    if (!tags.isEmpty()) {
      schema.set("tags", m.valueToTree(tags));
    }
    putIfSet(schema, "appendOnly", appendOnly, m);
    if (rowShares) {
      checkRowShares();
      ObjectNode rs = schema.putObject("rowShares");
      if (shareGroup != null) {
        rs.put("group", shareGroup).put("groupColumn", shareGroupColumn);
      }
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
    private String references;
    private Boolean wordSearch;
    private Integer integerBits;
    private String comment;

    Column(String name, ColumnType type) {
      this.name = name;
      this.type = type;
    }

    public Column nullable(boolean nullable) {
      this.nullable = nullable;
      return this;
    }

    /**
     * The value a new row gets when it gives none: a plain value of the column's type (a number for {@code INTEGER},
     * a list for {@code MULTI_SELECT}...), written as the platform's typed value.
     */
    public Column defaultValue(Object value) {
      this.defaultValue = value;
      return this;
    }

    /** A note kept with the column, shown in the table editor and to AI assistants. */
    public Column comment(String comment) {
      this.comment = comment;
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

    /**
     * A foreign key: the column holds the id of a row of {@code table}, another table of this project ({@link
     * ColumnType#INTEGER} is usual). It can't be masked; the deploy creates the other table first.
     */
    public Column references(Table table) {
      return references(table.logicalId());
    }

    /** A foreign key to the project table with this logical id. */
    public Column references(String tableLogicalId) {
      this.references = tableLogicalId;
      return this;
    }

    /**
     * Word search on a masked SHORT_TEXT or LONG_TEXT column: the value is a list of words, and a CONTAINS filter finds
     * rows holding a word. Not with {@link #indexed()}. Can only be set when the column is created.
     */
    public Column wordSearch() {
      this.wordSearch = true;
      return this;
    }

    /**
     * INTEGER columns only. Every INTEGER column a deploy creates is already 64-bit, so a new column doesn't need this.
     * It upgrades a column an older install still has as 32-bit (values and linked row ids past 2,147,483,647): the
     * column's index is rebuilt in the background and no row is rewritten. A 64-bit column never goes back to 32-bit.
     */
    public Column integerBits64() {
      this.integerBits = 64;
      return this;
    }

    /** The default as the platform stores a value: {@code {columnType, integerValue | textValue | ...}}. */
    private ObjectNode columnValue(ObjectMapper m) {
      if (defaultValue instanceof Map<?, ?> typed) {
        return m.valueToTree(typed);
      }
      ObjectNode v = m.createObjectNode().put("columnType", type.name());
      Object d = defaultValue;
      String where = "Column \"" + name + "\": default " + d + " is not ";
      try {
        switch (type) {
          case INTEGER -> v.put("integerValue", d instanceof Number num ? num.longValue() : Long.parseLong(d.toString().strip()));
          case FLOAT -> v.put("floatValue", d instanceof Number num ? num.doubleValue() : Double.parseDouble(d.toString().strip()));
          case BOOLEAN -> v.put("booleanValue", Boolean.TRUE.equals(d) || "true".equalsIgnoreCase(d.toString().strip()));
          case MULTI_SELECT -> {
            ArrayNode values = v.putArray("multiSelectValue");
            if (d instanceof java.util.Collection<?> list) {
              list.forEach(x -> values.add(String.valueOf(x)));
            } else {
              values.add(d.toString());
            }
          }
          default -> v.put("textValue", d.toString());
        }
      } catch (NumberFormatException e) {
        throw new IllegalArgumentException(where + "a number.", e);
      }
      return v;
    }

    void check(String table) {
      String where = "Table " + table + ", column \"" + name + "\": ";
      if (references != null) {
        if (Boolean.TRUE.equals(masked)) {
          throw new IllegalArgumentException(where + "a foreign key can't be masked.");
        }
        if (references.equals(table)) {
          throw new IllegalArgumentException(where + "a table can't refer to itself.");
        }
      }
      if (Boolean.TRUE.equals(wordSearch)) {
        if (!Boolean.TRUE.equals(masked)) {
          throw new IllegalArgumentException(where + "wordSearch needs a masked column.");
        }
        if (type != ColumnType.SHORT_TEXT && type != ColumnType.LONG_TEXT) {
          throw new IllegalArgumentException(where + "wordSearch needs SHORT_TEXT or LONG_TEXT.");
        }
        if (Boolean.TRUE.equals(indexed)) {
          throw new IllegalArgumentException(where + "a wordSearch column can't also be indexed.");
        }
      }
      if (integerBits != null && type != ColumnType.INTEGER) {
        throw new IllegalArgumentException(where + "integerBits is for INTEGER columns.");
      }
    }

    ObjectNode toManifest(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      n.put("columnName", name);
      n.put("columnType", type.name());
      putIfSet(n, "columnComment", comment, m);
      if (nullable != null) {
        n.put("required", !nullable);
      }
      if (defaultValue != null) {
        n.set("defaultValue", columnValue(m));
      }
      putIfSet(n, "indexed", indexed, m);
      putIfSet(n, "masked", masked, m);
      putIfSet(n, "wordSearch", wordSearch, m);
      putIfSet(n, "integerBits", integerBits, m);
      if (references != null) {
        n.put("isForeignKey", true);
        n.put("foreignKeyTableId", references);
      }
      putIfSet(n, "sensitive", sensitive, m);
      putIfSet(n, "allowedValues", options, m);
      return n;
    }
  }

  /** A row-level security policy. Created with {@link Table#rowLevelSecurity}. */
  static final class RlsPolicy extends Construct {
    private final Construct table;
    private final String name;
    private final List<Operation> operations;
    private final Map<String, Object> predicate;
    private final Policy policy;
    private final Role[] roles;

    RlsPolicy(String logicalId, Construct table, String name, List<Operation> ops, Map<String, Object> predicate, Policy policy, Role[] roles) {
      super(logicalId);
      this.table = table;
      this.name = name;
      this.operations = ops;
      this.predicate = predicate;
      this.policy = policy;
      this.roles = roles;
    }

    @Override
    List<String> dependencies() {
      List<String> out = new ArrayList<>();
      for (Role r : roles) {
        out.add(r.logicalId());
      }
      return out;
    }

    Role[] roles() {
      return roles;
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
      for (String column : policy.columnRules.keySet()) {
        // Column rules come only from Table#rowLevelSecurity (an analytics table's policy has none).
        if (!(table instanceof Table t && t.hasColumn(column)) && !BUILT_IN_COLUMNS.contains(column)) {
          throw new IllegalArgumentException("Table " + table.logicalId() + ": a row-level security column rule names \""
              + column + "\", which is not a column.");
        }
      }
      if (predicate != null && "ROW_SHARE".equals(predicate.get("kind")) && !(table instanceof Table t && t.hasRowShares())) {
        throw new IllegalArgumentException("Table " + table.logicalId() + ": row-level security \"" + name
            + "\" uses ROW_SHARED, so the table needs rowShares.");
      }
      for (Role role : roles) {
        ObjectNode e = entries.addObject();
        e.put("table", table.logicalId());
        e.put("role", role.logicalId());
        putIfSet(e, "rowPredicate", predicate, m);
        if (!policy.columnRules.isEmpty()) {
          e.set("columnRules", m.valueToTree(policy.columnRules.values()));
        }
        // Read-only leaves writeCheck out: the platform stores none given as NONE.
        if (policy.writePredicate != null) {
          e.put("writeCheck", "CUSTOM");
          e.set("writePredicate", m.valueToTree(policy.writePredicate));
        } else if (writes) {
          e.put("writeCheck", "SAME_AS_READ");
        }
      }
      return n;
    }
  }
}
