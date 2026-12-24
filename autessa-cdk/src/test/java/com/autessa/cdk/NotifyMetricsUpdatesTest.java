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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.ManifestValidationException;
import com.autessa.cdk.build.ManifestValidator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Notify targets, project metrics and alarms, upload keys, and app update settings. */
class NotifyMetricsUpdatesTest {

  @TempDir Path dir;

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  private static Tool tool(Project p, String id) {
    return p.tool(id).property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
  }

  private static String problems(JsonNode m) {
    return String.join("\n", ManifestValidator.problems(m));
  }

  // ------------------------------------------------------------------ notify targets

  @Test
  void notifyTargetNamesItsTools() {
    Project p = Project.create("orders");
    Tool ship = tool(p, "ship");
    Tool settings = tool(p, "settings");
    p.notifyTarget("order-events").description("Where order updates go").senderTools(ship).adminTools(settings);
    JsonNode n = manifest(p).at("/resources/notifyTargets/0");
    assertEquals("order-events", n.path("logicalId").asText());
    assertEquals("Where order updates go", n.path("description").asText());
    assertEquals("ship", n.at("/senderTools/0").asText());
    assertEquals("settings", n.at("/adminTools/0").asText());

    Project onlyAdmin = Project.create("o");
    onlyAdmin.notifyTarget("t").adminTools(tool(onlyAdmin, "a"));
    assertFalse(manifest(onlyAdmin).at("/resources/notifyTargets/0").has("senderTools"));
  }

  @Test
  void notifyTargetRefusesWhatADeployWould() {
    Project p = Project.create("orders");
    Tool ship = tool(p, "ship");
    p.notifyTarget("none");
    var e = assertThrows(IllegalArgumentException.class, p::toManifest);
    assertTrue(e.getMessage().contains("needs senderTools"), e.getMessage());
    assertThrows(IllegalArgumentException.class, () -> p.notifyTarget("twice").senderTools(ship, ship));
    assertThrows(IllegalArgumentException.class, () -> p.notifyTarget("long").description("x".repeat(501)));

    ObjectNode m = Project.create("x").toManifest();
    ((ObjectNode) m.get("resources")).putArray("notifyTargets").addObject().put("logicalId", "t").putArray("senderTools").add("gone");
    assertTrue(problems(m).contains("notify target t refers to tool 'gone'"), problems(m));
  }

  // ------------------------------------------------------------------ metrics and alarms

  @Test
  void metricAndAlarmWriteOnlyWhatIsSet() {
    Project p = Project.create("pipeline");
    Metric finished = p.metric("finished").name("RecordsFinished").dimensions("Lane").description("Records done");
    Metric depth = p.metric("depth").gauge().unit(Metric.Unit.NONE);
    p.alarm("stalled").metric(finished).dimension("Lane", "long").comparison(Alarm.Comparison.LT).threshold(1)
        .periods(3).periodSeconds(600).description("Nothing finished for half an hour");
    p.alarm("deep").metric(depth).statistic(Alarm.Statistic.MAX).comparison(Alarm.Comparison.GTE).threshold(2.5);
    JsonNode r = manifest(p).path("resources");

    JsonNode m0 = r.at("/metrics/0");
    assertEquals("RecordsFinished", m0.path("name").asText());
    assertEquals("Lane", m0.at("/dimensions/0").asText());
    assertFalse(m0.has("unit"), "defaults are left to the server");
    assertFalse(m0.has("kind"));
    assertEquals("GAUGE", r.at("/metrics/1/kind").asText());
    assertEquals("NONE", r.at("/metrics/1/unit").asText());
    assertFalse(r.at("/metrics/1").has("name"), "the name is the logical id");

    JsonNode a0 = r.at("/alarms/0");
    assertEquals("RecordsFinished", a0.path("metric").asText(), "an alarm names the metric by its name");
    assertEquals("long", a0.at("/dimensions/Lane").asText());
    assertEquals("LT", a0.path("comparison").asText());
    assertEquals(1, a0.path("threshold").asInt());
    assertTrue(a0.path("threshold").isIntegralNumber());
    assertEquals(3, a0.path("periods").asInt());
    assertEquals(600, a0.path("periodSeconds").asInt());
    assertFalse(a0.has("statistic"));
    JsonNode a1 = r.at("/alarms/1");
    assertEquals("depth", a1.path("metric").asText());
    assertEquals(2.5, a1.path("threshold").asDouble());
    assertEquals("MAX", a1.path("statistic").asText());
    assertFalse(a1.has("periods"));
  }

  @Test
  void metricRefusesWhatADeployWould() {
    Project p = Project.create("pipeline");
    assertThrows(IllegalArgumentException.class, () -> p.metric("a").name("1st"));
    assertThrows(IllegalArgumentException.class, () -> p.metric("b").name("has space"));
    var reserved = assertThrows(IllegalArgumentException.class, () -> p.metric("c").dimensions("Stage"));
    assertTrue(reserved.getMessage().contains("adds the dimension \"Stage\" itself"), reserved.getMessage());
    assertThrows(IllegalArgumentException.class, () -> p.metric("d").dimensions("Company"));
    assertThrows(IllegalArgumentException.class, () -> p.metric("e").dimensions("Lane", "lane"));
    assertThrows(IllegalArgumentException.class, () -> p.metric("f").dimensions("A", "B", "C", "D"));
    assertThrows(IllegalArgumentException.class, () -> p.metric("g").dimensions("9lives"));

    Project bad = Project.create("x");
    bad.metric("with-dash");
    var e = assertThrows(IllegalArgumentException.class, bad::toManifest);
    assertTrue(e.getMessage().contains("must start with a letter"), e.getMessage());

    Project same = Project.create("x");
    same.metric("one").name("Done");
    same.metric("two").name("done");
    assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(same));
    assertTrue(problems(same.toManifest()).contains("two metrics are named \"done\""), problems(same.toManifest()));
  }

  @Test
  void alarmRefusesWhatADeployWould() {
    Project p = Project.create("pipeline");
    Metric m = p.metric("finished").dimensions("Lane");
    assertThrows(IllegalArgumentException.class, () -> p.alarm("a").periods(0));
    assertThrows(IllegalArgumentException.class, () -> p.alarm("b").periods(61));
    assertThrows(IllegalArgumentException.class, () -> p.alarm("c").periodSeconds(90));
    assertThrows(IllegalArgumentException.class, () -> p.alarm("d").periodSeconds(30));
    assertThrows(IllegalArgumentException.class, () -> p.alarm("e").threshold(Double.NaN));
    assertThrows(IllegalArgumentException.class, () -> p.alarm("f").dimension("Lane", "has space"));

    Project window = Project.create("w");
    Metric wm = window.metric("finished");
    window.alarm("long").metric(wm).comparison(Alarm.Comparison.GT).threshold(0).periods(60).periodSeconds(3600);
    var e = assertThrows(IllegalArgumentException.class, window::toManifest);
    assertTrue(e.getMessage().contains("at most 86400 (one day)"), e.getMessage());

    Project dims = Project.create("d");
    Metric dm = dims.metric("finished").dimensions("Lane");
    dims.alarm("x").metric(dm).dimension("Pool", "a").comparison(Alarm.Comparison.GT).threshold(0);
    var noDim = assertThrows(IllegalArgumentException.class, dims::toManifest);
    assertTrue(noDim.getMessage().contains("has no dimension \"Pool\""), noDim.getMessage());

    Project missing = Project.create("m");
    missing.alarm("x").comparison(Alarm.Comparison.GT).threshold(0);
    assertThrows(IllegalArgumentException.class, missing::toManifest);
    Project noComparison = Project.create("n");
    noComparison.alarm("x").metric(noComparison.metric("finished")).threshold(0);
    assertThrows(IllegalArgumentException.class, noComparison::toManifest);

    ObjectNode raw = Project.create("r").toManifest();
    ArrayNode alarms = ((ObjectNode) raw.get("resources")).putArray("alarms");
    alarms.addObject().put("logicalId", "x").put("metric", "Nope").put("comparison", "GT").put("threshold", 1);
    assertTrue(problems(raw).contains("alarm x watches \"Nope\", which isn't one of the project's metrics"), problems(raw));
    assertTrue(m.dimensionNames().contains("Lane"));
  }

  // ------------------------------------------------------------------ upload keys

  private static Table files(Project p) {
    return p.table("files").column("name", ColumnType.SHORT_TEXT);
  }

  @Test
  void uploadKeysNameTwoRoles() {
    Project p = Project.create("intake");
    Table files = files(p);
    Role staff = p.role("staff").permissions("FILES_READ");
    Role keys = p.role("keys").permissions("files_WRITE");
    p.uploadTable("incoming").table(files).uploadKeysOnly().uploadKeys(staff, keys);
    JsonNode u = manifest(p).at("/resources/uploadTables/0/uploadKeys");
    assertEquals("staff", u.path("managedBy").asText());
    assertEquals("keys", u.path("actsAs").asText());
  }

  @Test
  void uploadKeysRefuseAWideRole() {
    Project p = Project.create("intake");
    Table files = files(p);
    Role staff = p.role("staff");
    assertThrows(IllegalArgumentException.class, () -> p.uploadTable("same").table(files).uploadKeysOnly().uploadKeys(staff, staff));

    Project notOnly = Project.create("intake");
    Table f2 = files(notOnly);
    notOnly.uploadTable("incoming").table(f2).ownEvents().uploadKeys(notOnly.role("staff"), notOnly.role("keys").permissions("files_WRITE"));
    var e = assertThrows(IllegalArgumentException.class, notOnly::toManifest);
    assertTrue(e.getMessage().contains("uploadKeys needs uploadKeysOnly"), e.getMessage());

    assertTrue(wide(r -> r.permissions("files_READ")).contains("it also has \"files_READ\""));
    assertTrue(wide(r -> r.permissions("files_WRITE", "other_WRITE")).contains("it also has \"other_WRITE\""));
    assertTrue(wide(r -> r).contains("it has no policy, so its keys couldn't add a file"));
    Project members = Project.create("intake");
    Table team = members.table("team").column("email", ColumnType.SHORT_TEXT).roleOnly();
    Table f3 = files(members);
    Role held = members.role("keys").permissions("files_WRITE").members(team, "email").memberWhere("email", "a@example.com");
    members.uploadTable("incoming").table(f3).uploadKeysOnly().uploadKeys(members.role("staff"), held);
    assertTrue(problems(members.toManifest()).contains("nobody may hold it but the keys"), problems(members.toManifest()));
  }

  private static String wide(java.util.function.UnaryOperator<Role> shape) {
    Project p = Project.create("intake");
    Table files = files(p);
    p.table("other").column("name", ColumnType.SHORT_TEXT);
    Role keys = shape.apply(p.role("keys"));
    p.uploadTable("incoming").table(files).uploadKeysOnly().uploadKeys(p.role("staff"), keys);
    return problems(p.toManifest());
  }

  // ------------------------------------------------------------------ app updates

  @Test
  void updateSettingsOnQueuesAndSteps() {
    Project p = Project.create("library");
    Tool fill = tool(p, "fill");
    p.upgradeStep("fill-status").tool(fill).required();
    p.upgradeStep("optional").tool(fill);
    p.workQueue("reads").staleAfterUpgrade().refuseWhileUpdateRequired(false);
    p.workQueue("plain");
    p.workQueue("strict").refuseWhileUpdateRequired(true);
    JsonNode r = manifest(p).path("resources");
    assertTrue(r.at("/upgradeSteps/0/required").asBoolean());
    assertFalse(r.at("/upgradeSteps/1").has("required"));
    assertTrue(r.at("/workQueues/0/staleAfterUpgrade").asBoolean());
    assertTrue(r.at("/workQueues/0/refuseWhileUpdateRequired").isBoolean());
    assertFalse(r.at("/workQueues/0/refuseWhileUpdateRequired").asBoolean());
    assertFalse(r.at("/workQueues/1").has("staleAfterUpgrade"));
    assertFalse(r.at("/workQueues/1").has("refuseWhileUpdateRequired"));
    assertTrue(r.at("/workQueues/2/refuseWhileUpdateRequired").asBoolean());
  }

  @Test
  void aProjectWithoutTheseWritesWhatItDidBefore() {
    TestProjects.copySample(dir);
    JsonNode m = manifest(new SampleProject().define());
    for (String kind : List.of("notifyTargets", "metrics", "alarms")) {
      assertFalse(m.path("resources").has(kind), kind);
    }
    String text = m.toString();
    for (String key : List.of("uploadKeys", "staleAfterUpgrade", "refuseWhileUpdateRequired")) {
      assertFalse(text.contains(key), key);
    }
  }
}
