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
 * Counts of a table's rows, kept current as rows change, so counting millions of rows is quick. At most 10 per table.
 *
 * <pre>{@code
 * project.liveCount("by-status").table(records).columns("batch", "status").only("reviewer");
 * }</pre>
 */
public final class LiveCount extends Construct {

  private Table table;
  private final List<Object> columns = new ArrayList<>();

  LiveCount(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "liveCount";
  }

  /** The project table to count. */
  public LiveCount table(Table table) {
    this.table = Objects.requireNonNull(table, "table");
    return this;
  }

  /** Columns to count by, first the one most questions name one value of. Up to 12 in all. */
  public LiveCount columns(String... columns) {
    this.columns.addAll(List.of(columns));
    return this;
  }

  /** A column with many values: tells apart just not set, empty and these values. */
  public LiveCount only(String column, String... values) {
    Map<String, Object> c = new LinkedHashMap<>();
    c.put("column", Objects.requireNonNull(column, "column"));
    c.put("only", List.of(values));
    columns.add(c);
    return this;
  }

  private void need(Object value, String what) {
    if (value == null) {
      throw new IllegalArgumentException("Live count " + logicalId() + " needs " + what);
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    need(table, "a table");
    if (columns.isEmpty() || columns.size() > 12) {
      throw new IllegalArgumentException("Live count " + logicalId() + " needs 1 to 12 columns");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("table", table.logicalId());
    n.set("columns", m.valueToTree(columns));
    return n;
  }
}
