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
 * Keeps every change to some columns of a table: the old and new value, who and when. Entries can't be edited or deleted.
 * One per table. A masked column's changes are kept without its value.
 *
 * <pre>{@code
 * project.changeLog("history").table(records).columns("status", "reviewer");
 * }</pre>
 */
public final class ChangeLog extends Construct {

  private Table table;
  private List<String> columns = List.of();

  ChangeLog(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "changeLog";
  }

  /** The project table to log. */
  public ChangeLog table(Table table) {
    this.table = Objects.requireNonNull(table, "table");
    return this;
  }

  public ChangeLog columns(String... columns) {
    this.columns = List.of(columns);
    return this;
  }

  private void need(Object value, String what) {
    if (value == null) {
      throw new IllegalArgumentException("Change log " + logicalId() + " needs " + what);
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    need(table, "a table");
    need(columns.isEmpty() ? null : columns, "columns");
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("table", table.logicalId());
    n.set("columns", m.valueToTree(columns));
    return n;
  }
}
