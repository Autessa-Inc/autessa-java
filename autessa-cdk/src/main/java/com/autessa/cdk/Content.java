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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Rows the project ships into one of its tables, such as prompts or rules the tenant may edit. A deploy adds a row
 * once, never deletes one, and never brings back one the tenant deleted.
 *
 * <pre>{@code
 * project.content("library").table(prompts).key("prompt_key").source("prompts.json")
 *     .column("body", ContentPolicy.UPDATE_UNLESS_EDITED);
 * }</pre>
 */
public final class Content extends Construct {

  private Table table;
  private String key;
  private ContentPolicy policy;
  private final Map<String, ContentPolicy> columns = new LinkedHashMap<>();
  private String source;
  private final List<Map<String, Object>> rows = new ArrayList<>();

  Content(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "content";
  }

  /** The project table the rows go in. */
  public Content table(Table table) {
    this.table = Objects.requireNonNull(table, "table");
    return this;
  }

  /** The {@code SHORT_TEXT} column that names each row for good, like a prompt's key. */
  public Content key(String column) {
    this.key = column;
    return this;
  }

  /** For every column without its own policy. {@link ContentPolicy#OFFER} when not set. */
  public Content policy(ContentPolicy policy) {
    this.policy = Objects.requireNonNull(policy, "policy");
    return this;
  }

  /** A column's own policy, where it differs. */
  public Content column(String column, ContentPolicy policy) {
    columns.put(Objects.requireNonNull(column, "column"), Objects.requireNonNull(policy, "policy"));
    return this;
  }

  /** A JSON file with the list of rows, relative to the project folder. Use it for text that contains <code>{{...}}</code>. */
  public Content source(String path) {
    this.source = path;
    return this;
  }

  /** One row, instead of a file. */
  public Content row(Map<String, ?> values) {
    rows.add(new LinkedHashMap<>(values));
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    String where = "Content " + logicalId();
    if (table == null) {
      throw new IllegalArgumentException(where + " needs a table");
    }
    if (key == null || key.isBlank()) {
      throw new IllegalArgumentException(where + " needs a key, the column that names each row");
    }
    if ((source == null) == rows.isEmpty()) {
      throw new IllegalArgumentException(where + " needs either a source or rows");
    }
    if (columns.containsKey(key)) {
      throw new IllegalArgumentException(where + ": the key column " + key + " never changes, so it takes no policy");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("table", table.logicalId());
    n.put("key", key);
    putIfSet(n, "policy", policy, m);
    putIfSet(n, "columns", columns.isEmpty() ? null : columns, m);
    if (source != null) {
      n.putObject("source").put("path", source);
    } else {
      n.set("rows", m.valueToTree(rows));
    }
    return n;
  }
}
