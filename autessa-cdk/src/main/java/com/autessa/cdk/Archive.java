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
 * Copies a table (append-only) or a change log into an analytics table as rows are added, once each. The analytics table
 * keeps {@code hotDays} days queryable and archives each older day for {@code archiveYears} years under the lock. A masked
 * column is never copied. One per analytics table.
 *
 * <p>The analytics table is partitioned by DAY of {@code created_at} for a table (with {@code id}, {@code created_at} and
 * some of the table's columns), or of {@code at} for a change log (with {@code entry_id}, {@code at} and any of {@code tx},
 * {@code row_id}, {@code op}, {@code before}, {@code after}, {@code actor}).
 *
 * <pre>{@code
 * project.archive("audit").table(events).analyticsTable(eventsArchive).hotDays(90).archiveYears(7)
 *     .lock(Archive.Lock.COMPLIANCE);
 * }</pre>
 */
public final class Archive extends Construct {

  /** What guards archived days until they expire. */
  public enum Lock {
    /** Nobody can delete them early without a governance bypass. The default. */
    GOVERNANCE,
    /** Nobody can delete them early, and the lock can't be weakened or shortened. */
    COMPLIANCE,
    /** No storage lock. */
    NONE
  }

  private Table table;
  private ChangeLog changeLog;
  private AnalyticsTable analyticsTable;
  private Integer hotDays;
  private Integer archiveYears;
  private Lock lock;
  private boolean partitionByDay;

  Archive(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "archive";
  }

  /** The append-only table to copy. */
  public Archive table(Table table) {
    this.table = Objects.requireNonNull(table, "table");
    return this;
  }

  /** The change log to copy. */
  public Archive changeLog(ChangeLog changeLog) {
    this.changeLog = Objects.requireNonNull(changeLog, "changeLog");
    return this;
  }

  /** Where the rows are copied. */
  public Archive analyticsTable(AnalyticsTable analyticsTable) {
    this.analyticsTable = Objects.requireNonNull(analyticsTable, "analyticsTable");
    return this;
  }

  /** Days kept queryable in the analytics table, 1 or more. */
  public Archive hotDays(int days) {
    if (days < 1) {
      throw new IllegalArgumentException("Archive " + logicalId() + " needs hotDays of 1 or more");
    }
    this.hotDays = days;
    return this;
  }

  /** Years each older day is kept in the archive, 1 to 99. */
  public Archive archiveYears(int years) {
    if (years < 1 || years > 99) {
      throw new IllegalArgumentException("Archive " + logicalId() + " needs archiveYears from 1 to 99");
    }
    this.archiveYears = years;
    return this;
  }

  public Archive lock(Lock lock) {
    this.lock = Objects.requireNonNull(lock, "lock");
    return this;
  }

  /** Writes {@code partitionBy: day}, the only partitioning (and the default). */
  public Archive partitionByDay() {
    this.partitionByDay = true;
    return this;
  }

  private void need(boolean ok, String what) {
    if (!ok) {
      throw new IllegalArgumentException("Archive " + logicalId() + " needs " + what);
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    need((table == null) != (changeLog == null), "a source: a table or a change log, not both");
    need(analyticsTable != null, "an analytics table");
    need(hotDays != null, "hotDays");
    need(archiveYears != null, "archiveYears");
    need(hotDays + (int) Math.ceil(365.25 * archiveYears) <= 36_500, "at most 36500 days in all");
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    ObjectNode source = n.putObject("source");
    if (table != null) {
      source.put("table", table.logicalId());
    } else {
      source.put("changeLog", changeLog.logicalId());
    }
    n.put("analyticsTable", analyticsTable.logicalId());
    if (partitionByDay) {
      n.put("partitionBy", "day");
    }
    n.put("hotDays", hotDays);
    n.put("archiveYears", archiveYears);
    if (lock != null) {
      n.put("lock", lock.name());
    }
    return n;
  }
}
