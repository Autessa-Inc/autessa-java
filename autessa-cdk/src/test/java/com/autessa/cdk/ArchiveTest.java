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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.ManifestValidator;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ArchiveTest {

  @TempDir Path dir;

  private Project p;
  private Table events;
  private ChangeLog history;
  private AnalyticsTable eventsArchive;
  private AnalyticsTable historyArchive;

  private void project() {
    p = Project.create("audit");
    events = p.table("events").column("action", ColumnType.SHORT_TEXT).appendOnly();
    Table records = p.table("records").column("status", ColumnType.SHORT_TEXT);
    history = p.changeLog("history").table(records).columns("status");
    eventsArchive = p.analyticsTable("events-archive").name("events_archive")
        .column("id", AnalyticsType.LONG).column("created_at", AnalyticsType.TIMESTAMP).column("action", AnalyticsType.STRING)
        .partitionBy("created_at", AnalyticsTable.Transform.DAY);
    historyArchive = p.analyticsTable("history-archive").name("history_archive")
        .column("entry_id", AnalyticsType.LONG).column("at", AnalyticsType.TIMESTAMPTZ).column("after", AnalyticsType.JSON)
        .partitionBy("at", AnalyticsTable.Transform.DAY);
  }

  @Test
  void goesInResourcesArchivesWithItsSourceAndAnalyticsTable() {
    project();
    p.archive("events-audit").table(events).analyticsTable(eventsArchive).hotDays(90).archiveYears(7);
    p.archive("history-audit").changeLog(history).analyticsTable(historyArchive).partitionByDay().hotDays(30).archiveYears(10)
        .lock(Archive.Lock.COMPLIANCE);
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    assertEquals("[{\"logicalId\":\"events-audit\",\"source\":{\"table\":\"events\"},\"analyticsTable\":\"events-archive\","
        + "\"hotDays\":90,\"archiveYears\":7},{\"logicalId\":\"history-audit\",\"source\":{\"changeLog\":\"history\"},"
        + "\"analyticsTable\":\"history-archive\",\"partitionBy\":\"day\",\"hotDays\":30,\"archiveYears\":10,"
        + "\"lock\":\"COMPLIANCE\"}]", m.at("/resources/archives").toString());
  }

  @Test
  void refusesWhatTheDeployApiRefuses() {
    project();
    assertThrows(IllegalArgumentException.class, () -> p.archive("a").hotDays(0));
    assertThrows(IllegalArgumentException.class, () -> p.archive("b").archiveYears(100));
    p.archive("both").table(events).changeLog(history).analyticsTable(eventsArchive).hotDays(1).archiveYears(1);
    assertThrows(RuntimeException.class, () -> new ManifestBuilder(dir).build(p));
  }

  @Test
  void checksItsReferencesAndOneArchivePerAnalyticsTable() {
    project();
    p.archive("one").table(events).analyticsTable(eventsArchive).hotDays(90).archiveYears(7);
    p.archive("two").changeLog(history).analyticsTable(eventsArchive).hotDays(90).archiveYears(7);
    RuntimeException e = assertThrows(RuntimeException.class, () -> new ManifestBuilder(dir).build(p));
    assertTrue(e.getMessage().contains("table 'events-archive' is in archives twice"), e.getMessage());
  }
}
