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
import java.util.Objects;

/**
 * A table files are uploaded into. Rows that an app or tool adds start the table's triggers as usual.
 *
 * <pre>{@code
 * project.uploadTable("incoming").table(files).handOver(intake, takeIn).uploadKeysOnly();
 * }</pre>
 */
public final class UploadTable extends Construct {

  private Table table;
  private WorkQueue queue;
  private Tool tool;
  private Integer priority;
  private Integer maxAttempts;
  private Integer timeoutSeconds;
  private boolean uploadKeysOnly;
  private boolean ownEvents;
  private Role keysManagedBy;
  private Role keysActAs;

  UploadTable(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "uploadTable";
  }

  /** The project table. */
  public UploadTable table(Table table) {
    this.table = Objects.requireNonNull(table, "table");
    return this;
  }

  /**
   * The rows an upload adds go on this queue in the same transaction, so none is ever missed. The tool gets {@code event}
   * ({@code UPLOADED}), {@code uploadTable} and {@code rowIds}. It can run twice for a row.
   */
  public UploadTable handOver(WorkQueue queue, Tool tool) {
    this.queue = Objects.requireNonNull(queue, "queue");
    this.tool = Objects.requireNonNull(tool, "tool");
    return this;
  }

  /** A lower number goes first. */
  public UploadTable priority(int priority) {
    this.priority = whole("priority", priority, 0, 1000);
    return this;
  }

  /** Tries for each item. */
  public UploadTable maxAttempts(int maxAttempts) {
    this.maxAttempts = whole("maxAttempts", maxAttempts, 1, 100);
    return this;
  }

  /** Time limit for each try. */
  public UploadTable timeoutSeconds(int timeoutSeconds) {
    this.timeoutSeconds = whole("timeoutSeconds", timeoutSeconds, 1, 43200);
    return this;
  }

  /** A key for this table alone may upload files and do nothing else to it. */
  public UploadTable uploadKeysOnly() {
    this.uploadKeysOnly = true;
    return this;
  }

  /** Keep its events apart from other tables' events. Needs bulk processing, which Autessa turns on for a company. */
  public UploadTable ownEvents() {
    this.ownEvents = true;
    return this;
  }

  /**
   * Upload keys: the company's keys for sending files into this table alone, made, rotated and revoked from the project's
   * apps. Needs {@link #uploadKeysOnly()}. Rows a key sends carry {@code uploaded_by = "upload-key:<keyId>"}.
   *
   * @param managedBy the project role whose people may make upload keys
   * @param actsAs the project role the keys act under: a different role, held by nobody, whose only access is
   *     {@code <table>_WRITE} on this table (one policy, no other table)
   */
  public UploadTable uploadKeys(Role managedBy, Role actsAs) {
    this.keysManagedBy = Objects.requireNonNull(managedBy, "managedBy");
    this.keysActAs = Objects.requireNonNull(actsAs, "actsAs");
    if (managedBy.logicalId().equals(actsAs.logicalId())) {
      throw new IllegalArgumentException("Upload table " + logicalId() + ": uploadKeys needs two roles: the keys can't act"
          + " under the role of the people who make them.");
    }
    return this;
  }

  private int whole(String field, int value, int least, int most) {
    if (value < least || value > most) {
      throw new IllegalArgumentException("Upload table " + logicalId() + ": " + field + " is from " + least + " to " + most);
    }
    return value;
  }

  private void need(Object value, String what) {
    if (value == null) {
      throw new IllegalArgumentException("Upload table " + logicalId() + " needs " + what);
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    need(table, "a table");
    need(queue != null || uploadKeysOnly || ownEvents ? table : null, "handOver, uploadKeysOnly or ownEvents");
    if (keysManagedBy != null && !uploadKeysOnly) {
      throw new IllegalArgumentException(
          "Upload table " + logicalId() + ": uploadKeys needs uploadKeysOnly, so its keys can only send files.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("table", table.logicalId());
    if (queue != null) {
      n.put("queue", queue.logicalId());
      n.put("tool", tool.logicalId());
    }
    putIfSet(n, "priority", priority, m);
    putIfSet(n, "maxAttempts", maxAttempts, m);
    putIfSet(n, "timeoutSeconds", timeoutSeconds, m);
    putIfSet(n, "uploadKeysOnly", uploadKeysOnly ? true : null, m);
    putIfSet(n, "ownEvents", ownEvents ? true : null, m);
    if (keysManagedBy != null) {
      ObjectNode keys = n.putObject("uploadKeys");
      keys.put("managedBy", keysManagedBy.logicalId());
      keys.put("actsAs", keysActAs.logicalId());
    }
    return n;
  }
}
