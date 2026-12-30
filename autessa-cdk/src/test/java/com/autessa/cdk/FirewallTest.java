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
import com.autessa.cdk.build.ProjectLoader;
import com.autessa.cdk.harness.Harness;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** What a project says about the AI Application Firewall: written to the manifest, and refused in the deploy API's words. */
class FirewallTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
  private static final String GONE = "Firewall policies are gone: each agent has its own firewall config. Set it on the agent, for example "
      + "firewall: { userInputs: { promptInjection: 'BLOCK' } }.";

  @TempDir Path dir;

  /** The same project and the same mistakes in every language's CDK, and in the deploy API's tests. */
  private static JsonNode fixtures() {
    try (var in = FirewallTest.class.getResourceAsStream("/firewall-parity.json")) {
      return JSON.readTree(in);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private JsonNode manifest(Project p) {
    return new ManifestBuilder(dir).build(p).manifest();
  }

  /** Builds a project written as {@code autessa.yaml}: through YAML text, so what YAML does to a value counts too. */
  private JsonNode yaml(JsonNode project) throws IOException {
    return new ManifestBuilder(dir).build((ObjectNode) YAML.readTree(YAML.writeValueAsString(project))).manifest();
  }

  private JsonNode yaml(String project) throws IOException {
    return new ManifestBuilder(dir).build((ObjectNode) YAML.readTree(project)).manifest();
  }

  private static String refused(Executable code) {
    return assertThrows(IllegalArgumentException.class, code).getMessage();
  }

  private static Harness.CheckRun offlineChecks(JsonNode manifest) {
    ObjectNode input = JSON.createObjectNode();
    input.set("manifest", manifest);
    input.putObject("sources");
    try (Harness h = Harness.of(input)) {
      return h.check(input);
    }
  }

  /** The project of firewall-parity.json. */
  static Project everything() {
    Map<String, Object> apiCall = Map.of("toolType", "API_CALL", "config", Map.of());
    Project p = Project.create("support-desk");
    McpServer docs = p.mcpServer("Docs").url("https://mcp.example.test");
    Tool check = p.tool("CheckCaller").property("toolConfig", apiCall);
    Tool pay = p.tool("Pay").property("toolConfig", apiCall)
        .authGate(AuthGate.methods("PASSPHRASE", "APP_RECORD").passphrase("Support team").verifiedForMinutes(10).verifierTool(check)
            .field("pin", "Key in your PIN", 4, 6).subjectArg("account"))
        .disclosure(Map.of("returnsSensitiveData", "YES", "countBy", "DISTINCT_VALUES", "recordPath", "rows[].id", "label", "customers"))
        .toolCallChecks(Map.of("promptInjectionInResults", "BLOCK", "secretsInToolCalls", "REDACT", "sensitiveDataInToolCalls",
            Map.of("creditCard", "BLOCK", "ssn", "BLOCK", "bankAccount", "REDACT", "iban", "REDACT", "driversLicense", "MONITOR",
                "email", "MONITOR", "phone", "OFF", "ipAddress", "OFF")));
    Map<String, Object> checks = Map.of(
        "permission", "VERIFY_FIRST",
        "returnsSensitiveData", "UNKNOWN",
        "verification", Map.of("methods", List.of("AUTHENTICATOR_CODE"), "verifiedForMinutes", 5),
        "toolCallChecks", Map.of("promptInjectionInResults", "BLOCK", "secretsInToolCalls", "BLOCK", "sensitiveDataInToolCalls",
            Map.of("creditCard", "BLOCK", "ssn", "BLOCK", "bankAccount", "BLOCK", "iban", "BLOCK", "driversLicense", "BLOCK",
                "email", "OFF", "phone", "OFF", "ipAddress", "OFF")),
        "descriptionChecks", Map.of("promptInjection", "BLOCK", "tooMuchAccess", "MONITOR"));
    Map<String, Object> shared = Map.of(
        "status", "ON",
        "ifACheckCantRun", "BLOCK_SENSITIVE_TOOLS",
        "blockedResponseText", "Please call us.",
        "userInputs", Map.of("promptInjection", "BLOCK", "pressureTactics", "MONITOR", "syntheticVoice", "VERIFY_FIRST",
            "callerId", "MONITOR", "unusualBehavior", "MONITOR"),
        "aiJudge", Map.of("status", "ON", "checks", List.of("promptInjection", "pressureTactics")),
        "verification", Map.of("skipMethods", List.of("WORD_OF_THE_DAY", "PASSPHRASE")));

    Map<String, Object> listed = new LinkedHashMap<>(checks);
    listed.putAll(Map.of("tool", "search_docs", "mcpServerId", docs, "recordPath", "results", "permission", "ALLOWED"));
    Map<String, Object> helper = new LinkedHashMap<>(shared);
    helper.put("tools", Map.of("defaults", checks, "list", List.of(listed)));
    helper.put("data", Map.of("sensitiveRecordLimits", List.of(
        Map.of("toolId", pay, "max", 20, "scope", "PERSON", "window", "DAY", "action", "WAIT_FOR_APPROVAL"),
        Map.of("tool", "search_docs", "mcpServerId", "Docs", "max", 5, "scope", "CONVERSATION"))));
    helper.put("destinations", Map.of(
        "websites", Map.of("allow", "ONLY_LISTED", "list", List.of("example.com"), "ifNotAllowed", "WAIT_FOR_APPROVAL"),
        "email", Map.of("allow", "ALL_EXCEPT_LISTED", "list", List.of("*@example.org"), "ifNotAllowed", "BLOCK"),
        "afterReadingSensitiveData", "VERIFY_FIRST"));
    p.agent("Helper").instructions("Help.").tool(pay, "WAIT_FOR_APPROVAL").tool(check).mcpServer(docs).firewall(helper);

    Map<String, Object> voiceBot = new LinkedHashMap<>(shared);
    voiceBot.put("agentResponseChecks", Map.of(
        "secrets", "REDACT",
        "sensitiveData", Map.of("creditCard", "REDACT", "ssn", "REDACT", "bankAccount", "REDACT", "iban", "REDACT",
            "driversLicense", "REDACT", "email", "OFF", "phone", "OFF", "ipAddress", "OFF"),
        "toolLeak", "BLOCK",
        "policy", Map.of("rules", List.of(Map.of("rule", "Never give medical advice.", "action", "BLOCK")))));
    voiceBot.put("tools", Map.of("list", List.of(Map.of("tool", "refund", "mcpServer", "shop", "permission", "VERIFY_FIRST"))));
    voiceBot.put("data", Map.of("sensitiveRecordLimits", List.of(
        Map.of("tool", "refund", "mcpServer", "shop", "max", 3, "scope", "AGENT", "window", "HOUR", "action", "MONITOR"))));
    ExternalAgent bot = p.externalAgent("VoiceBot").name("Voice bot").firewall(voiceBot);
    p.externalAgent("Plain");
    p.phoneNumber("MainLine").number("+12065550100")
        .routeToExternalAgent(PhoneNumber.externalAgent("wss://agent.example.test/ws", "AUDIO").firewallId(bot));
    Variable alertEmail = p.variable("alertEmail").required();
    p.companyFirewallSettings("Security", Map.of(
        "wordOfTheDay", Map.of("status", "ON", "visibleTo", List.of("Developer"), "timeZone", "America/New_York", "dailyReminder", "ON",
            "duressWord", Map.of("status", "ON", "alsoAlert", List.of(alertEmail.ref()))),
        "methods", List.of("PASSPHRASE", "AUTHENTICATOR_CODE"),
        "passphrase", "Support team",
        "verifiedForMinutes", 20,
        "maxAttempts", 5,
        "lockoutMinutes", 30,
        "lockoutEnds", "ADMIN_UNLOCKS"));
    return p;
  }

  /** Everything that can be set, as {@code tools.list[].permission}. */
  private static void settable(JsonNode schema, String at, Set<String> out) {
    JsonNode properties = schema.has("properties") ? schema.get("properties") : schema.at("/items/properties");
    if (properties.isMissingNode()) {
      out.add(at);
    }
    String inside = schema.has("properties") ? at : at + "[]";
    properties.properties().forEach(e -> settable(e.getValue(), inside.isEmpty() ? e.getKey() : inside + "." + e.getKey(), out));
  }

  private static void written(JsonNode value, String at, Set<String> out) {
    if (value.isArray() && value.path(0).isObject()) {
      value.forEach(v -> written(v, at + "[]", out));
    } else if (value.isObject()) {
      value.properties().forEach(e -> written(e.getValue(), at.isEmpty() ? e.getKey() : at + "." + e.getKey(), out));
    } else {
      out.add(at);
    }
  }

  private static void usesEverySetting(String settings, JsonNode... configs) {
    Set<String> left = new TreeSet<>();
    settable(FirewallChecks.settings(settings), "", left);
    assertTrue(left.size() > 2, settings);
    Set<String> used = new TreeSet<>();
    for (JsonNode c : configs) {
      written(c, "", used);
    }
    left.removeAll(used);
    assertEquals(Set.of(), left, settings);
  }

  /** Compared the way JSON is read: 5 and 5.0 are one number, and an entry the build adds itself ({@code files: []}) is left out. */
  private static JsonNode comparable(JsonNode manifest) throws IOException {
    ObjectNode copy = (ObjectNode) JSON.readTree(manifest.toString());
    if (copy.path("files").isEmpty()) {
      copy.remove("files");
    }
    return copy;
  }

  @Test
  void everySettingCanBeWrittenInCodeAndArrivesAsEveryLanguageWritesIt() throws IOException {
    JsonNode m = manifest(everything());
    JsonNode expected = fixtures().get("manifest");
    assertEquals(comparable(expected), comparable(m));
    JsonNode resources = m.get("resources");
    usesEverySetting("agentFirewall", resources.at("/agents/0/firewall"), resources.at("/externalAgents/0/firewall"));
    usesEverySetting("companyFirewallSettings", resources.at("/companyFirewallSettings/0/settings"));
    for (String block : List.of("authGate", "disclosure", "toolCallChecks")) {
      usesEverySetting(block, resources.at("/tools/1/tool/" + block));
    }
    Harness.CheckRun checks = offlineChecks(m);
    assertTrue(checks.ok(), checks.report());
  }

  @Test
  void theSettingsComeBackFromAPulledYamlUnchanged() throws IOException {
    ObjectNode project = JSON.createObjectNode().put("project", "y");
    project.set("resources", fixtures().at("/manifest/resources"));
    project.set("variables", fixtures().at("/manifest/variables"));
    assertEquals(fixtures().at("/manifest/resources"), yaml(project).get("resources"));
  }

  static Stream<Arguments> mistakes() {
    return StreamSupport.stream(fixtures().get("mistakes").spliterator(), false).map(m -> Arguments.of(m.get("name").asText(), m));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("mistakes")
  void aMistakeIsRefusedInTheDeployApisWords(String name, JsonNode mistake) {
    ObjectNode project = mistake.deepCopy();
    project.remove(List.of("name", "message"));
    String message = mistake.get("message").asText();
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> yaml(project));
    assertEquals(List.of(message), e.problems());
    project.put("schemaVersion", 2);
    List<String> found = StreamSupport.stream(offlineChecks(project).errors().spliterator(), false)
        .filter(x -> x.path("code").asText().equals("BAD_FIREWALL")).map(x -> x.path("message").asText()).toList();
    assertTrue(found.contains(message), found.toString());
  }

  @Test
  void aMistakeIsRefusedWhereItIsWritten() {
    Project p = Project.create("x");
    assertEquals("Agent A, firewall: userInputs.promptInjection must be OFF, MONITOR, VERIFY_FIRST, WAIT_FOR_APPROVAL or BLOCK, not \"STOP\".",
        refused(() -> p.agent("A").firewall(Map.of("userInputs", Map.of("promptInjection", "STOP")))));
    assertEquals("ExternalAgent B, firewall: userInputs.callerId can't be WAIT_FOR_APPROVAL on an external agent, because approving needs a "
        + "company admin who signs in to Autessa. Use VERIFY_FIRST or BLOCK.",
        refused(() -> p.externalAgent("B").firewall(Map.of("userInputs", Map.of("callerId", "WAIT_FOR_APPROVAL")))));
    assertEquals("ExternalAgent C: name must be 1 to 120 characters.", refused(() -> p.externalAgent("C").name("\u00a0")));
    assertEquals("Tool D: toolCallChecks.secretsInToolCalls must be OFF, MONITOR, REDACT, VERIFY_FIRST, WAIT_FOR_APPROVAL or BLOCK, not \"YES\".",
        refused(() -> p.tool("D").toolCallChecks(Map.of("secretsInToolCalls", "YES"))));
    p.companyFirewallSettings("S", Map.of());
    assertEquals("CompanyFirewallSettings T: the project has them already, as S. A company has one set of them.",
        refused(() -> p.companyFirewallSettings("T", Map.of())));
  }

  @Test
  void anAgentHasNoRulesOfItsOwn() {
    Project p = Project.create("y");
    String no = "\"customRules\" isn't a setting. The settings are status, ifACheckCantRun, blockedResponseText, agentResponseChecks, "
        + "userInputs, tools, data, destinations, aiJudge, verification.";
    assertEquals("Agent A, firewall: " + no, refused(() -> p.agent("A").firewall(Map.of("customRules", List.of()))));
    assertEquals("ExternalAgent B, firewall: " + no, refused(() -> p.externalAgent("B").firewall(Map.of("customRules", List.of()))));
  }

  @Test
  void aValueOfTheCompanyFirewallSettingsIsNeverRepeated() throws IOException {
    String secret = "open sesame";
    for (Map<String, Object> settings : List.<Map<String, Object>>of(
        Map.of("passphrases", List.of(secret)),
        Map.of("passphrase", secret.repeat(10)),
        Map.of("methods", List.of(secret)),
        Map.of("wordOfTheDay", Map.of("status", secret)),
        Map.of("wordOfTheDay", secret),
        Map.of("wordOfTheDay", Map.of("word", secret)),
        Map.of("maxAttempts", secret),
        Map.of("wordOfTheDay", Map.of("timeZone", secret.repeat(20))),
        Map.of("wordOfTheDay", new StringBuilder(secret), "maxAttempts", new java.util.concurrent.atomic.AtomicReference<>(secret)))) {
      String message = refused(() -> Project.create("y").companyFirewallSettings("S", settings));
      assertTrue(message.startsWith("CompanyFirewallSettings S: "), message);
      assertFalse(message.contains("sesame"), message);
    }
    assertEquals("CompanyFirewallSettings S: wordOfTheDay.status must be ON or OFF.",
        refused(() -> Project.create("y").companyFirewallSettings("S", Map.of("wordOfTheDay", Map.of("status", secret)))));
    ManifestValidationException e = assertThrows(ManifestValidationException.class,
        () -> yaml("resources: {companyFirewallSettings: [{logicalId: S, settings: {wordOfTheDay: {status: open sesame}}}]}"));
    assertEquals(List.of("Company Firewall Settings \"S\": wordOfTheDay.status must be ON or OFF."), e.problems());
    JsonNode manifest = JSON.createObjectNode().put("schemaVersion", 2).set("resources", YAML.readTree(
        "{companyFirewallSettings: [{logicalId: S, settings: {wordOfTheDay: {status: open sesame}}}]}"));
    String report = offlineChecks(manifest).report();
    assertTrue(report.contains("wordOfTheDay.status must be ON or OFF."), report);
    assertFalse(report.contains("sesame"), report);
    // Nor when the file can't be read at all.
    Path file = Files.writeString(dir.resolve("autessa.yaml"), "resources:\n  a: [open sesame\n  b: }\n");
    String unreadable = assertThrows(IllegalStateException.class, () -> ProjectLoader.fromFile(file)).getMessage();
    assertTrue(unreadable.contains("it isn't valid YAML near line "), unreadable);
    assertFalse(unreadable.contains("sesame"), unreadable);
  }

  @Test
  void aVariableOrNullInPlaceOfAListOrOfAnEntryIsLeftToTheDeploy() {
    for (boolean external : List.of(false, true)) {
      for (Object list : java.util.Arrays.asList("{{entries}}", null, List.of("{{entry}}"), Collections.singletonList(null))) {
        Map<String, Object> config = Map.of("tools", Collections.singletonMap("list", list),
            "data", Collections.singletonMap("sensitiveRecordLimits", list));
        Project p = Project.create("x");
        String kind = external ? "externalAgents" : "agents";
        if (external) {
          p.externalAgent("A").firewall(config);
        } else {
          p.agent("A").firewall(config);
        }
        JsonNode m = manifest(p);
        assertEquals(JSON.valueToTree(config), m.at("/resources/" + kind + "/0/firewall"));
        assertTrue(offlineChecks(m).ok(), offlineChecks(m).report());
      }
    }
  }

  @Test
  void onOffYesAndNoNeedNoQuotesInYaml() throws IOException {
    Path file = Files.writeString(dir.resolve("autessa.yaml"), """
        project: y
        resources:
          tools:
            - logicalId: Pay
              tool:
                toolConfig: { toolType: API_CALL, config: {} }
                authGate: { status: ON }
                disclosure: { returnsSensitiveData: YES }
                toolCallChecks: { secretsInToolCalls: OFF }
            - logicalId: Look
              tool:
                toolConfig: { toolType: API_CALL, config: {} }
                authGate: { status: OFF }
                disclosure: { returnsSensitiveData: NO }
          agents:
            - logicalId: A
              agent: { name: A, voiceConfig: { voiceWatermark: OFF, other: ON } }
              firewall: { status: ON, userInputs: { callerId: OFF } }
            - logicalId: B
              agent: { name: B }
          externalAgents:
            - { logicalId: Bot, name: NO, firewall: { status: OFF } }
          companyFirewallSettings:
            - logicalId: Security
              settings: { wordOfTheDay: { status: ON, dailyReminder: OFF } }
        """);
    JsonNode r = new ManifestBuilder(dir).build(ProjectLoader.fromFile(file)).manifest().get("resources");
    for (String[] at : new String[][] {
        {"/tools/0/tool/authGate/status", "ON"}, {"/tools/0/tool/disclosure/returnsSensitiveData", "YES"},
        {"/tools/0/tool/toolCallChecks/secretsInToolCalls", "OFF"}, {"/tools/1/tool/authGate/status", "OFF"},
        {"/tools/1/tool/disclosure/returnsSensitiveData", "NO"}, {"/agents/0/firewall/status", "ON"},
        {"/agents/0/firewall/userInputs/callerId", "OFF"}, {"/agents/0/agent/voiceConfig/voiceWatermark", "OFF"},
        {"/externalAgents/0/name", "NO"}, {"/externalAgents/0/firewall/status", "OFF"}, {"/companyFirewallSettings/0/settings/wordOfTheDay/status", "ON"},
        {"/companyFirewallSettings/0/settings/wordOfTheDay/dailyReminder", "OFF"}}) {
      assertTrue(r.at(at[0]).isTextual(), at[0]);
      assertEquals(at[1], r.at(at[0]).textValue(), at[0]);
    }
    assertTrue(r.at("/agents/0/agent/voiceConfig/other").isBoolean(), "everything else is read as before");
    // A real true is still no choice.
    Files.writeString(file, "resources: {agents: [{logicalId: A, firewall: {status: true}}]}");
    ManifestValidationException e = assertThrows(ManifestValidationException.class,
        () -> new ManifestBuilder(dir).build(ProjectLoader.fromFile(file)));
    assertEquals(List.of("Agent \"A\", firewall: status must be ON or OFF."), e.problems());
  }

  @Test
  void aVariableStandsInForAnyValueAndIsLeftToTheDeploy() {
    Project p = Project.create("x");
    Variable on = p.variable("on");
    p.agent("A").firewall(Map.of(
        "status", on.ref(),
        "verification", Map.of("skipMethods", "{{methods}}"),
        "tools", Map.of("list", "{{tools}}"),
        "data", Map.of("sensitiveRecordLimits", List.of(Map.of("max", "{{max}}", "scope", "AGENT", "window", "DAY")))));
    p.tool("T").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()))
        .authGate(AuthGate.on().status(on.ref()).verifiedForMinutes("{{minutes}}"));
    JsonNode m = manifest(p);
    assertEquals("{{on}}", m.at("/resources/agents/0/firewall/status").asText());
    assertEquals("{\"status\":\"{{on}}\",\"verifiedForMinutes\":\"{{minutes}}\"}", m.at("/resources/tools/0/tool/authGate").toString());
  }

  @Test
  void nullPutsASettingBackToItsDefaultSoItIsNeverWrong() {
    Project p = Project.create("x");
    p.agent("A").firewall(new java.util.HashMap<>(Collections.singletonMap("status", null)));
    Map<String, Object> tools = Collections.singletonMap("tools", Collections.singletonMap("list", Collections.singletonList(null)));
    p.agent("B").firewall(tools);
    JsonNode agents = manifest(p).at("/resources/agents");
    assertEquals("{\"status\":null}", agents.at("/0/firewall").toString());
    assertEquals("{\"tools\":{\"list\":[null]}}", agents.at("/1/firewall").toString());
  }

  @Test
  void onlyTheFieldsForAnIdTakeAConstruct() {
    Project p = Project.create("x");
    Tool pay = p.tool("Pay");
    assertEquals("Agent A, firewall: tools.list[0].tool can't be a Tool. Use text, a number, a List or a Map. For a variable, use its "
        + "ref(). Only toolId and mcpServerId take a construct.",
        refused(() -> p.agent("A").firewall(Map.of("tools", Map.of("list", List.of(Map.of("tool", pay)))))));
  }

  @Test
  void theConfigsToolsAndServersAreDeployedFirst() throws IOException {
    Project p = Project.create("x");
    Tool look = p.tool("Look").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
    Tool pay = p.tool("Pay").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
    McpServer docs = p.mcpServer("Docs").url("https://mcp.example.test");
    p.agent("A").tools(look).firewall(Map.of(
        "tools", Map.of("list", List.of(Map.of("tool", "search", "mcpServerId", docs))),
        "data", Map.of("sensitiveRecordLimits", List.of(
            Map.of("toolId", look, "max", 1, "scope", "CONVERSATION"), Map.of("toolId", pay, "max", 1, "scope", "CONVERSATION")))));
    assertEquals(JSON.readTree("{\"A\":[\"Look\",\"Pay\",\"Docs\"]}"), manifest(p).get("resourceDependencies"));
  }

  @Test
  @SuppressWarnings("deprecation")
  void aFirewallPolicySaysWhatToWriteInstead() throws IOException {
    Project p = Project.create("x");
    assertEquals(GONE, refused(() -> p.firewallPolicy("Strict")));
    assertEquals(GONE, refused(() -> new FirewallPolicy("Strict")));
    assertEquals("Agent A, firewall: " + GONE, refused(() -> p.agent("A").firewall(Map.of("policy", Map.of("mode", "ENFORCE")))));
    Supplier<ObjectNode> project = () -> JSON.createObjectNode().put("project", "y");
    ObjectNode with = project.get();
    with.putArray("firewallPolicies").addObject().put("logicalId", "f").put("agent", "A");
    assertEquals(List.of(GONE), assertThrows(ManifestValidationException.class, () -> yaml(with)).problems());
    for (String agent : List.of("firewall: Strict", "firewallPolicy: Strict")) {
      List<String> said = assertThrows(ManifestValidationException.class,
          () -> yaml("resources: {agents: [{logicalId: A, agent: {name: A}, " + agent + "}]}")).problems();
      assertEquals(List.of("Agent \"A\"" + (agent.startsWith("firewall:") ? ", firewall" : "") + ": " + GONE), said);
    }
    ObjectNode empty = project.get();
    empty.putArray("firewallPolicies");
    assertTrue(yaml(empty).path("resources").isEmpty());
  }

  @Test
  void theOldNamesOnATool() {
    Project p = Project.create("x");
    String end = " On and off are ON and OFF, and returnsSensitiveData is YES, NO or UNKNOWN.";
    assertEquals("Tool Pay has settings with their old names: the method TOTP is now AUTHENTICATOR_CODE." + end,
        refused(() -> p.tool("Pay").authGate(AuthGate.methods("TOTP"))));
    assertEquals("Tool Look has settings with their old names: disclosure.path is now disclosure.recordPath, disclosure.sensitive is now "
        + "disclosure.returnsSensitiveData." + end,
        refused(() -> p.tool("Look").disclosure(Map.of("sensitive", true, "path", "rows"))));
  }

  @Test
  void anExternalAgentGivesItsFirewallIdAsAReference() throws IOException {
    Files.createDirectories(dir.resolve("portal"));
    Files.writeString(dir.resolve("portal/index.html"), "<script>window.firewallId = \"{{ref:VoiceBot}}\"</script>");
    Project p = Project.create("x");
    ExternalAgent bot = p.externalAgent("VoiceBot");
    SecretRef token = p.secret("Token", "ws-token");
    assertEquals("{{ref:VoiceBot}}", bot.firewallId());
    p.tool("Who").property("toolConfig", Map.of("toolType", "AUTESSA_SCRIPT",
        "config", Map.of("script", "response.setResponse(\"" + bot.firewallId() + "\")")));
    p.app("Portal").dir("portal");
    p.phoneNumber("Line").number("+12065550100")
        .routeToExternalAgent(PhoneNumber.externalAgent("wss://a.example.test", "TEXT").firewallId(bot).authSecret(token));
    JsonNode m = manifest(p);
    assertEquals("{{ref:VoiceBot}}", m.at("/resources/phoneNumbers/0/routing/externalAgent/firewallId").asText());
    assertEquals(JSON.readTree("{\"Line\":[\"Token\",\"VoiceBot\"]}"), m.get("resourceDependencies"));
    assertEquals(JSON.readTree("[{\"logicalId\":\"VoiceBot\",\"name\":\"VoiceBot\",\"firewall\":{}}]"), m.at("/resources/externalAgents"));
  }

  @Test
  void aMultiAgentUsesTheConfigsOfItsAgentsSoItHasNone() {
    ManifestValidationException e = assertThrows(ManifestValidationException.class, () -> yaml(
        "resources: {agents: [{logicalId: A}], managers: [{logicalId: Desk, agentRefs: [A], firewall: {}}]}"));
    assertEquals(List.of("Multi-Agent \"Desk\" can't have a firewall. A Multi-Agent uses the firewall configs of its agents."), e.problems());
  }

  @Test
  void neitherNewKindCanBeShared() {
    Project p = Project.create("x");
    ExternalAgent bot = p.externalAgent("VoiceBot");
    CompanyFirewallSettings security = p.companyFirewallSettings("Security", Map.of());
    p.grant("g1").company().on(bot).level(Grant.Level.USE);
    p.grant("g2").company().on(security).level(Grant.Level.USE);
    List<String> problems = ManifestValidator.problems(p.toManifest());
    assertEquals(2, problems.size(), problems.toString());
    assertTrue(problems.get(0).startsWith("A grant names \"VoiceBot\" (externalAgents), which has no sharing."), problems.toString());
    assertTrue(problems.get(1).startsWith("A grant names \"Security\" (companyFirewallSettings), which has no sharing."), problems.toString());
  }

  @Test
  void aProjectThatSaysNothingAboutTheFirewallHasNothingAboutItInItsManifest() throws IOException {
    Project p = Project.create("x");
    Tool t = p.tool("T").property("toolConfig", Map.of("toolType", "API_CALL", "config", Map.of()));
    p.agent("A").instructions("Help.").tools(t);
    assertEquals(JSON.readTree("""
        {"tools":[{"logicalId":"T","tool":{"name":"T","toolConfig":{"toolType":"API_CALL","config":{}}}}],
         "agents":[{"logicalId":"A","agent":{"name":"A","agentInstructions":"Help.","agentType":"SIMPLE","tools":[{"toolId":"T"}]},
                    "toolRefs":["T"]}]}"""), manifest(p).get("resources"));
  }
}
