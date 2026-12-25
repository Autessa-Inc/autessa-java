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
import com.autessa.cdk.deploy.DiffPrinter;
import com.autessa.cdk.harness.Harness;
import com.autessa.core.Json;
import com.autessa.generated.model.PreviewResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Project teams: {@code project.team(...)} writes {@code permissions.teams}, {@code assignTeam} and {@code Grant.team}
 * name it by its name, and the build refuses what the deploy API would. The same cases are in the JavaScript and Python
 * SDKs (team.test.ts / test_team.py).
 */
class TeamTest {

  @TempDir Path dir;

  private static final ObjectMapper JSON = Json.newMapper();

  private JsonNode manifest(Project p) {
    return new ManifestBuilder(dir).build(p).manifest();
  }

  private static JsonNode json(String text) throws Exception {
    return JSON.readTree(text);
  }

  private static String problems(Project p, Path dir) {
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(p));
    return String.join("\n", e.problems());
  }

  private record Support(Project p, Table tickets, Team leads, Team agents) {}

  private static Support support() {
    Project p = Project.create("support-desk");
    Table tickets = p.table("Tickets").column("subject", ColumnType.SHORT_TEXT);
    Team leads = p.team("tm_leads").name("Support: Leads").description("Runs the desk").managedBy("tm_leads");
    Team agents = p.team("tm_agents").name("Support: Agents").managedBy(leads);
    return new Support(p, tickets, leads, agents);
  }

  @Test
  void writesPermissionsTeamsAndATeamMayManageItself() throws Exception {
    Support s = support();
    s.p().team("tm_guests").name("Support: Guests").leads("ada@example.com");
    assertEquals(json("""
        [{"logicalId":"tm_leads","name":"Support: Leads","description":"Runs the desk","managedBy":"tm_leads"},
         {"logicalId":"tm_agents","name":"Support: Agents","managedBy":"tm_leads"},
         {"logicalId":"tm_guests","name":"Support: Guests","leads":["ada@example.com"]}]"""),
        manifest(s.p()).at("/permissions/teams"));
  }

  @Test
  void isNamedByItsNameInAssignmentsAndGrantsAndTheyDependOnIt() throws Exception {
    Support s = support();
    Role role = s.p().role("r_agent").name("Support agent").assignTeam(s.agents()).assignTeam("tm_leads")
        .assignGroup("Company IT").permissions("Tickets_WRITE");
    Grant grant = s.p().grant("g_desk").team(s.agents()).on(s.tickets()).level(Grant.Level.VIEW);
    JsonNode m = manifest(s.p());
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    assertEquals(json("""
        [{"type":"TEAM","name":"Support: Agents"},{"type":"TEAM","name":"Support: Leads"},
         {"type":"TEAM","name":"Company IT"}]"""), m.at("/permissions/roles/0/assignments"));
    assertEquals(json("""
        [{"resource":"Tickets","principal":{"type":"TEAM","name":"Support: Agents"},"level":"VIEW"}]"""),
        m.at("/permissions/grants"));
    assertEquals(List.of("tm_agents", "tm_leads"), role.dependencies());
    assertEquals(List.of("Tickets", "tm_agents"), grant.dependencies());
    assertEquals(List.of("tm_leads"), s.agents().dependencies());
    // Teams are applied by the deploy API itself, so they have no resourceDependencies entry.
    assertTrue(m.at("/resourceDependencies/tm_agents").isMissingNode());
  }

  @Test
  void refusesManagedByThatIsNotAProjectTeam() {
    Project p = Project.create("a");
    p.role("r_x").name("X");
    p.team("tm_a").name("A").managedBy("r_x");
    assertTrue(problems(p, dir).contains("team tm_a: managedBy names \"r_x\", which isn't a project team"));
    Project q = Project.create("b");
    q.team("tm_a").name("A").managedBy("tm_missing");
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new ManifestBuilder(dir).build(q));
    assertTrue(e.getMessage().contains("\"tm_missing\", which is not in the project"), e.getMessage());
  }

  @Test
  void refusesTwoTeamsWithTheSameName() {
    Project p = Project.create("a");
    p.team("tm_a").name("Support: Leads");
    p.team("tm_b").name(" support: leads ");
    assertTrue(problems(p, dir).contains("teams tm_a and tm_b are both named"));
  }

  @Test
  void needsANameAndATeamPrincipalMustNameAProjectTeam() throws Exception {
    Project p = Project.create("a");
    p.team("tm_a");
    IllegalArgumentException noName = assertThrows(IllegalArgumentException.class, () -> new ManifestBuilder(dir).build(p));
    assertTrue(noName.getMessage().contains("needs a name"), noName.getMessage());
    Project q = Project.create("b");
    q.table("T").column("x", ColumnType.SHORT_TEXT);
    q.role("r_x").name("X").assignTeam("T");
    IllegalArgumentException notTeam = assertThrows(IllegalArgumentException.class, () -> new ManifestBuilder(dir).build(q));
    assertTrue(notTeam.getMessage().contains("names \"T\", which is not a project Team"), notTeam.getMessage());
    // A team given by logical id may be declared after the role that names it.
    Project r = Project.create("c");
    r.role("r_x").name("X").assignTeam("tm_late");
    r.team("tm_late").name("Late").managedBy("tm_late");
    assertEquals(json("[{\"type\":\"TEAM\",\"name\":\"Late\"}]"), manifest(r).at("/permissions/roles/0/assignments"));
  }

  @Test
  void isCheckedTheSameWayInAutessaYaml() throws Exception {
    ObjectNode ok = Project.create("y").toManifest();
    ok.withObject("/permissions").withArray("teams").addObject().put("logicalId", "tm_a").put("name", "A").put("managedBy", "tm_a");
    assertEquals(json("[{\"logicalId\":\"tm_a\",\"name\":\"A\",\"managedBy\":\"tm_a\"}]"),
        new ManifestBuilder(dir).build(ok).manifest().at("/permissions/teams"));

    ObjectNode bad = Project.create("y").toManifest();
    var teams = bad.withObject("/permissions").withArray("teams");
    teams.addObject().put("logicalId", "tm_a").put("name", "A").put("managedBy", "tm_b");
    teams.addObject().put("logicalId", "tm_c").put("name", "a");
    teams.addObject().put("logicalId", "tm_c").put("name", "B");
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(bad));
    String all = String.join("\n", e.problems());
    assertTrue(all.contains("isn't a project team"), all);
    assertTrue(all.contains("both named \"a\""), all);
    assertTrue(all.contains("logical id 'tm_c' is used more than once"), all);
  }

  @Test
  void aTeamIsNotAGrantResource() {
    Project p = Project.create("a");
    Team t = p.team("tm_a").name("A");
    p.grant("g").company().on(t).level(Grant.Level.VIEW);
    assertTrue(problems(p, dir).contains("a team is who a grant is for"));
  }

  private static final String OPS_TEAMS = """
      [{"logicalId":"tm_ops","name":"Operations","leads":["ada@example.com"],
        "directory":{"members":{"departments":["Operations"],"titles":["Dispatcher"]}}},
       {"logicalId":"tm_field","name":"Field",
        "directory":{"members":{"departments":["Field Services"]},"leads":{"titles":["Field Supervisor"]}}}]""";

  private static Project ops() {
    Project p = Project.create("ops");
    p.team("tm_ops").name("Operations").leads("ada@example.com")
        .directory(d -> d.members(m -> m.departments("Operations").titles("Dispatcher")));
    p.team("tm_field").name("Field")
        .directory(d -> d.members(m -> m.departments("Field Services")).leads(l -> l.titles("Field Supervisor")));
    return p;
  }

  @Test
  void writesLeadsAndTheDirectoryRule() throws Exception {
    JsonNode m = manifest(ops());
    assertEquals(json(OPS_TEAMS), m.at("/permissions/teams"));
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
  }

  @Test
  void refusesATeamNobodyWouldRun() {
    Project p = Project.create("a");
    p.team("tm_a").name("A");
    assertTrue(problems(p, dir).contains("team tm_a would have nobody to run it: give it leads (company members' emails), "
        + "a managedBy team, or a directory rule with a leads side"));
    Project q = Project.create("b");
    q.team("tm_a").name("A").directory(d -> d.members(m -> m.departments("Sales")));
    assertTrue(problems(q, dir).contains("would have nobody to run it"));
  }

  @Test
  void refusesLeadsThatAreNotEmailAddresses() {
    Project p = Project.create("a");
    p.team("tm_a").name("A").leads("not-an-email");
    assertTrue(problems(p, dir).contains("team tm_a: leads lists \"not-an-email\", which isn't an email address"));
  }

  @Test
  void refusesADirectoryRuleThatNamesNothing() {
    Map<java.util.function.Consumer<Team.Directory>, String> cases = new java.util.LinkedHashMap<>();
    cases.put(d -> { }, "team tm_a: a directory rule needs at least one department or title, for members or for leads");
    cases.put(d -> d.leads(l -> { }), "team tm_a: directory leads names no department or title");
    cases.put(d -> d.members(m -> m.titles(" ")), "team tm_a: directory members.titles has an empty value");
    cases.put(d -> d.members(m -> m.departments("Ops", "ops")), "team tm_a: directory members.departments lists \"ops\" twice");
    cases.forEach((directory, message) -> {
      Project p = Project.create("a");
      p.team("tm_a").name("A").managedBy("tm_a").directory(directory);
      String all = problems(p, dir);
      assertTrue(all.contains(message), all);
    });
  }

  @Test
  void leadsAndDirectoryAreCheckedTheSameWayInAutessaYaml() throws Exception {
    ObjectNode ok = Project.create("y").toManifest();
    ok.withObject("/permissions").set("teams", json(OPS_TEAMS));
    assertEquals(json(OPS_TEAMS), new ManifestBuilder(dir).build(ok).manifest().at("/permissions/teams"));
    ObjectNode nobody = Project.create("y").toManifest();
    nobody.withObject("/permissions").set("teams", json("[{\"logicalId\":\"tm_a\",\"name\":\"A\"}]"));
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(nobody));
    assertTrue(String.join("\n", e.problems()).contains("would have nobody to run it"), e.problems().toString());
    ObjectNode empty = Project.create("y").toManifest();
    empty.withObject("/permissions").set("teams",
        json("[{\"logicalId\":\"tm_a\",\"name\":\"A\",\"managedBy\":\"tm_a\",\"directory\":{}}]"));
    e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(empty));
    assertTrue(String.join("\n", e.problems()).contains("a directory rule needs at least one department or title"),
        e.problems().toString());
  }

  private static final String WORK_QUEUE_REFUSAL = "A grant names work queue \"q_jobs\". Work queues have no sharing: "
      + "anyone in the company may add work to one, and each item runs as the person who added it, so grant USE on the "
      + "tools its items run instead.";

  @Test
  void workQueueGrantsAreRefusedAtBuildAndInAutessaYaml() throws Exception {
    Project p = Project.create("q");
    WorkQueue q = p.workQueue("q_jobs");
    p.grant("g_jobs").company().on(q).level(Grant.Level.USE);
    assertTrue(problems(p, dir).contains(WORK_QUEUE_REFUSAL), problems(p, dir));
    ObjectNode doc = Project.create("y").toManifest();
    doc.withObject("/resources").set("workQueues", json("[{\"logicalId\":\"q_jobs\",\"name\":\"q_jobs\"}]"));
    doc.withObject("/permissions").set("grants",
        json("[{\"resource\":\"q_jobs\",\"principal\":{\"type\":\"COMPANY\"},\"level\":\"USE\"}]"));
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(doc));
    assertTrue(e.problems().contains(WORK_QUEUE_REFUSAL), e.problems().toString());
  }

  private JsonNode app(App.Capability... capabilities) throws Exception {
    java.nio.file.Files.createDirectories(dir.resolve("apps/portal"));
    java.nio.file.Files.writeString(dir.resolve("apps/portal/index.html"), "<html></html>");
    Project p = Project.create("c");
    App a = p.app("Portal").dir("apps/portal");
    if (capabilities != null) {
      a.capabilities(capabilities);
    }
    return manifest(p).at("/apps/0");
  }

  @Test
  void appWritesCapabilitiesAndLeavesThemOutWhenNotGiven() throws Exception {
    assertEquals(json("[\"TEAM_MEMBERS\",\"SHARING\"]"),
        app(App.Capability.TEAM_MEMBERS, App.Capability.SHARING).get("capabilities"));
    assertFalse(app((App.Capability[]) null).has("capabilities"));
    assertEquals(List.of("PERSONAL_CONNECTIONS", "CONNECTORS", "CONTENT", "AUTOMATIONS", "SHARING", "MEMBERS",
        "TEAM_MEMBERS", "CREDENTIALS", "APPS", "PHONE"),
        java.util.Arrays.stream(App.Capability.values()).map(Enum::name).toList());
  }

  @Test
  void appRefusesAnUnknownCapabilityOrOneListedTwiceAlsoInAutessaYaml() throws Exception {
    ManifestValidationException e = assertThrows(ManifestValidationException.class,
        () -> app(App.Capability.SHARING, App.Capability.SHARING));
    assertTrue(String.join("\n", e.problems()).contains("app Portal: capabilities lists SHARING twice"), e.problems().toString());
    ObjectNode ok = Project.create("y").toManifest();
    ok.withArray("apps").add(json("{\"logicalId\":\"Portal\",\"name\":\"Portal\",\"capabilities\":[\"PHONE\"]}"));
    assertEquals(json("[\"PHONE\"]"), new ManifestBuilder(dir).build(ok).manifest().at("/apps/0/capabilities"));
    ObjectNode bad = Project.create("y").toManifest();
    bad.withArray("apps").add(json("{\"logicalId\":\"Portal\",\"name\":\"Portal\",\"capabilities\":[\"ROOT\"]}"));
    e = assertThrows(ManifestValidationException.class, () -> new ManifestBuilder(dir).build(bad));
    assertTrue(String.join("\n", e.problems()).contains("app Portal: \"ROOT\" is not an app capability"), e.problems().toString());
  }

  @Test
  void diffShowsTeamCreatesUpdatesAndDeletes() throws Exception {
    PreviewResponse preview = JSON.readValue("""
        {"changes":[{"logicalId":"tm_leads","kind":"Team","action":"CREATE"},
                    {"logicalId":"tm_agents","kind":"Team","action":"UPDATE","fields":["managedBy"]},
                    {"logicalId":"tm_old","kind":"Team","action":"DELETE"}]}""", PreviewResponse.class);
    String out = DiffPrinter.print("dev", preview);
    assertTrue(out.contains("+ Team") && out.contains("tm_leads"), out);
    assertTrue(out.contains("~ Team") && out.contains("managedBy"), out);
    assertTrue(out.contains("- Team") && out.contains("tm_old"), out);
  }

  @Test
  void harnessGivesATeamMemberTheRolesAssignedToTheTeam() {
    Support s = support();
    s.p().role("r_reader").name("Reader").assignTeam(s.agents()).permissions("Tickets_READ");
    s.p().tool("Update").property("toolConfig", Map.of("toolType", "AUTESSADB_UPDATE", "config",
        Map.of("tableId", s.tickets().idRef(), "rowId", "@@{rowId}", "values", "@@{values}")));
    ObjectNode input = JSON.createObjectNode();
    input.set("manifest", manifest(s.p()));
    input.putObject("sources");
    input.putObject("secrets");
    input.putObject("variables");
    Map<String, Object> inputs = Map.of("rowId", 1, "values",
        Map.of("subject", Map.of("columnType", "SHORT_TEXT", "textValue", "hi")));
    try (Harness h = Harness.of(input)) {
      h.table("Tickets").seed(Map.of("subject", "first"));
      String agent = h.run("Update", inputs, Map.of("teams", List.of("Support: Agents"))).response();
      assertTrue(agent != null && agent.contains("read-only"), agent);
      String byId = h.run("Update", inputs, Map.of("teams", List.of("tm_agents"))).response();
      assertTrue(byId != null && byId.contains("read-only"), byId);
      String lead = h.run("Update", inputs, Map.of("teams", List.of("Support: Leads"))).response();
      assertFalse(lead != null && lead.contains("read-only"), lead);
    }
  }

  @Test
  void harnessPutsAPersonOnATeamOrMakesThemALeadByDirectoryDepartmentOrTitle() {
    Project p = ops();
    Table jobs = p.table("Jobs").column("subject", ColumnType.SHORT_TEXT);
    p.role("r_ops").name("Ops").assignTeam("tm_ops").permissions("Jobs_READ");
    p.role("r_field").name("Field").assignTeam("tm_field").permissions("Jobs_READ");
    p.tool("Update").property("toolConfig", Map.of("toolType", "AUTESSADB_UPDATE", "config",
        Map.of("tableId", jobs.idRef(), "rowId", "@@{rowId}", "values", "@@{values}")));
    ObjectNode input = JSON.createObjectNode();
    input.set("manifest", manifest(p));
    input.putObject("sources");
    input.putObject("secrets");
    input.putObject("variables");
    Map<String, Object> inputs = Map.of("rowId", 1, "values",
        Map.of("subject", Map.of("columnType", "SHORT_TEXT", "textValue", "hi")));
    try (Harness h = Harness.of(input)) {
      h.table("Jobs").seed(Map.of("subject", "first"));
      java.util.function.Function<Map<String, Object>, String> save =
          user -> String.valueOf(h.run("Update", inputs, Map.of("user", user)).response());
      assertTrue(save.apply(Map.of("department", " operations ")).contains("read-only"));
      assertTrue(save.apply(Map.of("title", "DISPATCHER")).contains("read-only"));
      assertTrue(save.apply(Map.of("department", "Field Services")).contains("read-only"));
      assertTrue(save.apply(Map.of("title", "Field Supervisor")).contains("read-only"));
      assertFalse(save.apply(Map.of("department", "Sales", "title", "Rep")).contains("read-only"));
    }
  }
}
