# Autessa CDK for Java: reference

The full reference for [autessa-cdk](../autessa-cdk/README.md), the [Maven plugin](../autessa-cdk-maven-plugin/README.md) and the [Gradle plugin](../gradle-plugin/README.md). Start with the [quickstart](../autessa-cdk/README.md).

## The short path: an agent

```bash
mvn com.autessa:autessa-cdk-maven-plugin:0.5.0:init -Dautessa.template=agent -Dautessa.name=order-helper
cd order-helper
mvn autessa-cdk:test                                  # offline: the model is stubbed
mvn autessa-cdk:chat -Dautessa.agent=OrderHelper      # your tools locally; Autessa answers as the deployed agent would
mvn autessa-cdk:diff -Dautessa.stage=dev
mvn autessa-cdk:deploy -Dautessa.stage=dev
```

`init` writes the project class with one `Agent`, with its firewall config, and one `Tool` (`tools/lookup.as`), `autessa.stages.yaml` with a `dev` stage, `tests/agent.test.yaml` and a README. It refuses to overwrite files. Gradle: `gradle autessaInit -Pautessa.template=agent -Pautessa.name=order-helper`.

The agent itself is a few lines:

```java
p.agent("OrderHelper")
    .instructions("You help customers check on their orders.")
    .model("small")                       // small, large or a model catalog slug
    .tools(lookup)
    .firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK")));  // every other check only records, or is off
```

`chat` runs the agent in the local runner against the project's tools and prints each tool call with its result, and it behaves as the deployed agent would. Each turn goes to Autessa with the agent's settings exactly as the project defines them, the conversation, the tools' schemas and the variables' values (each default). Autessa answers it the same way it answers a turn for the deployed agent: same instructions and variables, same model (yours too, through `customModel`). The agent's firewall config isn't used here; `chat` with a stage uses it. Only the tool calls run here. The key is `AUTESSA_API_KEY`: a developer key made by a company admin (the free key from [Get a free API key](https://builder.autessa.com/get-api-key), if you signed up yourself) or an API key from Settings → API keys with the "Run agents locally" permission. `-Dautessa.asUser=<email>` sets the signed-in app user the agent sees; `-Dautessa.models=stub` uses stubbed replies with no key. Some agents only run in a tenant (ones that search a knowledge table, use an MCP server, or call built-in tools such as email or the phone keypad); for those, `chat` stops with "This agent uses features that run only in Autessa. Run it with --stage <name> to chat with it in that stage's tenant." When a model turn fails, `chat` stops with the reason; it never falls back to stubs on its own.

**Chat in a stage's tenant:** `mvn autessa-cdk:chat -Dautessa.agent=OrderHelper -Dautessa.stage=dev` (Gradle: `-Pautessa.stage`) chats with the agent in that stage's tenant, where its tools, knowledge table and MCP server are the ones you deployed there and run in Autessa. It uses the stage's deploy key, which needs the "Chat with agents from your machine" permission. The first time, it creates one chat agent in the tenant; after that it gives that agent the settings of whichever agent you chat with. Nothing is deployed: deploy history and rollback don't change. Deploy the project to the stage first, so the agent's tools are there. The output is the same as local chat: the reply, and any tool calls the response reports. In `mvn autessa-cdk:test`, a case runs an agent with `run: <Agent>` and `inputs: { message: ... }`, answered by `stubs.agents` (`when: { agent, turn }`), or by Autessa's models when the case or file sets `models: autessa`. `dev` uses Autessa's models when there is a key, else stubs.

## Add it to an existing project

**1. Add the CDK and the build plugin:**

```xml
<dependencies>
  <dependency>
    <groupId>com.autessa</groupId>
    <artifactId>autessa-cdk</artifactId>
    <version>0.5.0</version>
  </dependency>
</dependencies>
<build>
  <plugins>
    <plugin>
      <groupId>com.autessa</groupId>
      <artifactId>autessa-cdk-maven-plugin</artifactId>
      <version>0.5.0</version>
    </plugin>
  </plugins>
</build>
```

(Using Gradle? See the [Gradle plugin](../gradle-plugin/README.md).)

**2. Set the deploy key for your stage** (a company admin creates deploy keys in Settings → Deploy keys):

```bash
export AUTESSA_DEPLOY_KEY_DEV="autessa_deploy:..."   # the whole key, sent as-is
```

and list your stages in `autessa.stages.yaml`:

```yaml
stages:
  - name: dev
    tenant: YOUR_DEV_COMPANY_ID
    deployKeyEnv: AUTESSA_DEPLOY_KEY_DEV
```

**3. Define the project and deploy it:**

```java
package com.example;

import com.autessa.cdk.*;

public class SupportDesk implements AutessaProject {
  public Project define() {
    Project p = Project.create("support-desk");
    Table tickets = p.table("tickets").column("subject", ColumnType.SHORT_TEXT).column("body", ColumnType.LONG_TEXT);
    Tool triage = p.tool("triage").description("Sorts a ticket").source("tools/triage.as");
    p.agent("support").instructions("Help with billing. Be brief.").tools(triage).knowledge(tickets);
    return p;
  }
}
```

List it in `src/main/resources/META-INF/services/com.autessa.cdk.AutessaProject` (one line: `com.example.SupportDesk`), then:

```bash
mvn autessa-cdk:diff -Dautessa.stage=dev
```

Expected output:

```
Built 3 resource(s) and 1 file(s) to .autessa/manifest.json
Stage dev (YOUR_DEV_COMPANY_ID): 3 to create, 0 to update, 0 to delete, 0 unchanged
  + table            tickets
  + tool             triage
  + agent            support
```

```bash
mvn autessa-cdk:deploy -Dautessa.stage=dev
```

A complete project is in [examples/cdk-project](../examples/cdk-project).

<!-- local-testing -->
## Test locally

Run a project's tools, click through its apps, and catch deploy failures on your own machine, with no account, keys or network.

**Quickstart**

1. Add a test file, `tests/refunds.test.yaml`:

   ```yaml
   name: Refunds
   clock: 2026-03-01T12:00:00Z
   seed:
     Orders:
       - { orderId: A1, customerEmail: ana@example.test, total: 20 }
   cases:
     - name: a recent order can be refunded
       run: CheckRefundEligibility
       inputs: { total: 20, daysSinceDelivery: 3 }
       expect:
         response: { eligible: true, needsApproval: false }
   ```

2. Run it:

   ```bash
   mvn autessa-cdk:test             # Gradle: gradle autessaTest
   ```

   ```
   Refunds
     ok   a recent order can be refunded

   1 passed, 0 failed
   ```

3. Before you deploy, check for what a deploy would refuse:

   ```bash
   mvn autessa-cdk:test -Dautessa.beforeDeploy=true   # Gradle: gradle autessaTest -Pautessa.beforeDeploy=true
   ```

4. Click through your apps, with sample data from `autessa.dev.yaml`:

   ```bash
   mvn autessa-cdk:dev              # Gradle: gradle autessaDev
   ```

**What the fake gives your tools**

| Your code uses | Locally |
|---|---|
| Tables | In-memory, built from your `Table` definitions: column types, required columns, select options, append-only, masked columns, row security |
| `tools.invokeById`, `tools.invokeAll` | Calls between project tools, through `{{ref:<logicalId>}}`. Nested tools inherit the caller's variables |
| Table triggers | A tool trigger runs after the tool that wrote the row |
| `variables`, `response`, `console` | As on the platform: inputs arrive as strings, and logs are captured |
| `secrets.*` | Values come from `.env.test`, by the name in your `SecretRef` (`carrier-api-token=...`). Keep this file out of git |
| `llm`, `agents`, `api.*`, SMS, email, `autessa.*` | Stubs you define. Every call is recorded, and a call nothing answers fails as a failed call would |
| `Date`, `Math.random`, `waitUtils.sleep` | A fake clock: set it, move it, and sleep costs no real time. It moves 1 ms per tool run, so ids built from the time stay unique. `Math.random` repeats |

Production rules that apply locally: scripts are synchronous with no filesystem, network, `fetch`, timers or `require`; a script time limit (60 seconds by default); requests to private addresses are blocked; a tool, table or secret that the project doesn't declare fails the way it would in a tenant; and script failures get the same categories (`JS_REFERENCE_ERROR` and so on).

**Test files**

Every SDK reads the same format: `tests/**/*.test.yaml` (or `.yml`, `.json`). Each case starts from empty tables, then applies the file's `seed`, `stubs` and `clock`, then its own.

```yaml
cases:
  - name: a customer sees only their own orders
    as: { role: Customer, user: { email: ana@example.test } }   # a role name also works
    seed:
      Orders:
        - { orderId: B2, customerEmail: ben@example.test }
    stubs:
      llm: [{ when: { userContains: refund }, reply: "yes" }]
      agents: { ReturnsAgent: "Hello" }
      http: [{ when: { method: POST, url: "https://carrier.example/*" }, reply: { status: 200, body: { ok: true } } }]
      tools: { SendReceipt: { sent: true } }        # replaces a tool
      sdk: { payments.createInvoice: { id: inv_1 } }
    run: GetOrder
    inputs: { orderId: B2 }
    expect:
      response: { found: false }        # matches the keys you list
      rows: { Orders: { count: 1, contains: [{ orderId: B2 }] } }
      calls: { llm: { count: 0 } }
      changes: { Orders: { inserted: 0 } }
      logs: looked up B2
```

- `as`: a project role, `{role, user}`, `{teams}`, `{anonymous: true}` or `{system: true}`. `teams` lists team names (or a project team's logical id); the person holds every project role assigned to one of them, as on the platform. `user: { department, title }` puts the person on every project team whose directory rule matches them. With no `as`, the tool runs as the table owner, who sees everything.
- `steps:` runs several tools in turn on the same data; each step takes `run`, `inputs`, `as`, `advance` (`1d`), `seed` and `expect`.
- `expect.error`: text, or `{category, contains}`. Without it, a failed run fails the case.
- Matchers: `{ $contains: text }`, `{ $matches: regex }`, `{ $any: true }`, `{ $absent: true }`, `{ $gte: 1 }`, `{ $lte: 1 }`.
- An unknown key is an error, so a typo can't pass silently.

**Tests in code**

```java
AutessaCommands commands = AutessaCommands.builder().projectDir(Path.of(".")).build();
try (Harness h = Harness.of(commands.harnessInput(null))) {
  h.table("Orders").seed(Map.of("orderId", "A1", "total", 20));
  h.stub("llm", "yes", Map.of("userContains", "refund"));    // also agent, http, tool, sdk
  h.clock.set("2026-03-01T12:00:00Z");

  RunResult r = h.run("GetOrder", Map.of("orderId", "A1"), "SupportStaff");
  assertTrue(r.json().path("found").asBoolean());

  h.table("Orders").rows(Map.of("orderId", "A1"));
  h.calls("llm");
  h.changes();                                               // since the last h.snapshot()
}
```

A stub's reply can be a `Function<JsonNode, Object>` of the request.

**Before you deploy**

`mvn autessa-cdk:test -Dautessa.beforeDeploy=true   # Gradle: gradle autessaTest -Pautessa.beforeDeploy=true` builds the project, then checks offline for: bad `{{ref:...}}` and `{{secret:...}}`, tables, tools and secrets the project doesn't declare, a `SecretRef` missing from `.env.test` (a note when there is no `.env.test`), scripts that don't parse or use what the sandbox lacks, `tools.invoke` (the helper is `tools.invokeById`), `seedData` (a deploy refuses it), indexes that name a missing column, resources (500) and tools (200 unless the stage sets `limits: { maxTools: N }`), missing required variables, and permissions, apps, app keys or verify-before-use gates that name something that isn't there. It exits with code 7 on a problem.

`deploy` runs the same checks first and stops before anything is sent. If Autessa has raised your company's tool limit, say so on the stage with `limits: { maxTools: N }`, and the checks use it. The server still enforces the real limit on every preview. `-Dautessa.skipChecks=true` (`-P` for Gradle) turns the checks off, for the rare day they are wrong.

**Apps**

`mvn autessa-cdk:dev` (Gradle: `gradle autessaDev`) builds each app and serves it from port 5400 upward against the fake, so an app's tool, table and agent calls run locally. Each app gets a small bar for picking who you are signed in as, and for resetting the data. The bar only exists in `dev`.

Sample data comes from `autessa.dev.yaml`:

```yaml
seed:
  Orders:
    - { orderId: A1, customerEmail: ana@example.test }
run:                    # tools to run after seeding
  - { tool: LoadStarterData }
actors:                 # who the picker offers. Default: the owner, each role and a member of each project team
  - { id: ana, label: Ana, group: Customers, as: { role: Customer, user: { email: ana@example.test } } }
```

If an app's source has no `src/autessa` library, `dev` writes the platform's app kit there, the same files Autessa writes when it publishes (`services/tool.ts`, `components/`...), so an app that imports them builds and runs locally with nothing hand-made. It is never uploaded, and a later run refreshes it. A library you put there yourself is left alone. Sign-in is the one local difference: you are whoever the bar says, and the kit's signed-in admin calls answer `{}`.

**What local testing can't prove**

Passing locally doesn't prove a tool works in a tenant. Run it there before you rely on it.

- **Engine.** Here scripts run in a locked-down local sandbox inside your JVM, not the engine a tenant uses. Error wording can differ, and so can what `console.log` prints for an object.
- **Performance.** Nothing here measures speed, cold starts, real timeouts or platform rate limits. The time limit is a local default, not your tenant's.
- **Models and agents.** Stubs return what you wrote. No model runs, so prompts, tool choice, the firewall and voice are untested.
- **Outside services.** HTTP, SMS, email, connectors and payments are stubbed, so a stub proves your code handles that reply, not that the service sends it. Secret allowed-hosts aren't modeled: locally a secret goes to any https host.
- **Database.** Filters, sorting and paging follow AutessaDB's rules on an in-memory list. There's no real SQL, so joins, aggregates, vector and semantic search, computed columns and file storage aren't run (stub those tools). Tables and writes aren't concurrent, and paging cursors are simple offsets.
- **Permissions.** Row security and column rules are checked from your project's roles, including the roles a run's `teams` (or a `user` department or title that matches a team's directory rule) hold through team assignments. Grants, API key scopes, app sign-in, and anything set in the tenant outside the project aren't enforced, and a tenant's existing data and limits aren't known.
- **Schedules and webhooks.** Scheduled events don't fire on their own; run their tools from a test. Agent and manager triggers don't run. Tool triggers run right after the tool that wrote the row, not on a queue.
- **`autessa.*` methods.** Apart from table calls and `user.role`, these need a stub, and a misspelled method isn't caught.
- **Helpers.** `queues`, `vault`, `computePlan` and `telehealth` throw unless stubbed.
- **`beforeDeploy`** never contacts a tenant, so it can't see drift, existing resources, or anything `diff` shows. Run `diff` too.
<!-- local-testing -->

## Reference

`mvn autessa-cdk:test`, `mvn autessa-cdk:test -Dautessa.beforeDeploy=true` and `mvn autessa-cdk:dev` (Gradle: `autessaTest`, `autessaDev`) run locally with no account; see [Test locally](#test-locally).

### Project layout

```
pom.xml (or build.gradle.kts)
autessa.stages.yaml         # where to deploy
tools/*.as                  # AutessaScript tool sources
types/*.as
apps/<name>/                # React apps (build them first)
src/main/java/...           # your AutessaProject
.autessa/                   # build output; add it to .gitignore
```

Instead of Java, you can describe the project in `autessa.yaml` (the Manifest v2 shape); `pull` writes one for you.

### Constructs

Every construct takes a logical id: unique in the project, letters, digits, `_` and `-`, starting with a letter. Keep ids stable; renaming one means delete and create.

| Construct | Example |
|---|---|
| `AnalyticsTable` | `p.analyticsTable("web-events").column("seen_at", AnalyticsType.TIMESTAMPTZ, c -> c.nullable(false)).column("client", AnalyticsType.STRUCT, c -> c.field("ip", AnalyticsType.IP)).partitionBy("seen_at", AnalyticsTable.Transform.DAY).sortBy("seen_at", AnalyticsTable.Direction.DESC)`. Column options: `nullable`, `masked`, `comment`, `pii`, `unit`, `synonyms`, `sourceName` |
| `Table` | `p.table("tickets").column("body", LONG_TEXT, c -> c.sensitive().comment("...")).select("status", "OPEN", "CLOSED").vectorize("body").knowledgeBase(true).index(true, "externalId")`, `.tags("hr")`, `.appendOnly()`. A column's `defaultValue(...)` is a plain value of its type (a number, a list for `MULTI_SELECT`), written as the platform's typed value |
| Row-level security | `tickets.rowLevelSecurity("own-rows", List.of(READ), Map.of(...predicate...), staffRole)`; with column rules or its own write check: `tickets.rowLevelSecurity("staff", List.of(READ, WRITE), predicate, r -> r.hide("salary").mask("ssn", MaskStrategy.LAST_FOUR).readOnly("status").writePredicate(Map.of(...)), staffRole)`. One policy per role and table |
| `Trigger` | `p.trigger("on-new").table(tickets).on("ROW_INSERTED").runTool(triage)`; also `.runAgent(agent)`, `.runManager(manager)`, `.updateDb(Map)`, `.condition(Map)`, `.enabled(false)`. It deploys in its table's schema |
| `Type` | `p.type("Order").source("types/order.as")`: a shared AutessaScript type, shipped by content hash like tool sources (or `.script("...")` inline) |
| `Tool` | `p.tool("triage").source("tools/triage.as").description("...").inputSchema("{...}")`, `.authGate(...)`, `.disclosure(Map)`, `.toolCallChecks(Map)` (see [The firewall](#the-firewall)), `.connectors(inbox)`, `.secrets(token)`. Each `inputSchema` property also deploys as one of the tool's arguments (its description, or its name; `required` from the schema), which is what an agent calls it with; `arguments` set with `.property(...)` win |
| Saved payment tools | `p.saveMethodLinkTool(id)`, `p.listMethodsTool(id)`, `p.revokeMethodTool(id)`, `p.chargeSavedMethodTool(id)`. See [below](#saved-payments-caller-checks-and-app-keys) |
| `AppKey` | `p.appKey("site-key").secretName("...").allowedHost("...").boundTool(tool).scope(table, "READ")` |
| `WorkQueue` | `p.workQueue("reads").maxConcurrency(5).stages("read", "check").pauseForUpgrades()`; see [App updates](#app-updates) for `.staleAfterUpgrade()` and `.refuseWhileUpdateRequired(false)` |
| `UpgradeStep` | `p.upgradeStep("fill-status").tool(fillStatus)`, `.required()` |
| `LiveCount` | `p.liveCount("by-status").table(files).columns("batch", "status")` |
| `ChangeLog` | `p.changeLog("history").table(files).columns("status")` |
| `BucketFeed` | `p.bucketFeed("buckets").queue(intake).tool(takeIn).connectionTools(manageBuckets)` |
| `Check` | `p.check("stuck").queue(checks).tool(findStuck).everySeconds(20)` |
| `UploadTable` | `p.uploadTable("incoming").table(files).handOver(intake, takeIn).uploadKeysOnly()`, with upload keys `.uploadKeys(staff, keysRole)` ([below](#upload-keys)) |
| `NotifyTarget` | `p.notifyTarget("order-events").description("...").senderTools(ship).adminTools(settings)` ([below](#notify-targets)) |
| `Metric` | `p.metric("finished").name("RecordsFinished").dimensions("Lane")`, `.gauge()`, `.unit(Metric.Unit.SECONDS)` ([below](#metrics-and-alarms)) |
| `Alarm` | `p.alarm("stalled").metric(finished).comparison(Alarm.Comparison.LT).threshold(1).periods(3).periodSeconds(600)` |
| A role for the people in a table | `p.role("reviewer").members(team, "email").memberWhere("role", "reviewer")`, with `team.roleOnly()` |
| Rows shared with each person | `p.table("requests").rowShares("myapp:request", "request_id").rowLevelSecurity("shared", List.of(Operation.READ, Operation.WRITE), Table.ROW_SHARED, staff)`; `.rowShares()` shares rows one by one. A new row is shared with whoever wrote it; scripts share with `autessa.autessadb.shares` |
| `Content` | `p.content("library").table(prompts).key("prompt_key").source("prompts.json")`; `.whenAddedLater("enabled", false)` for rows a later deploy adds |
| `Agent` | `p.agent("support").instructions("...").model("small").tools(triage).firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK"))).memory(Map.of(...))`; `.tools(...)` attaches them to the agent, `.tool(refund, "WAIT_FOR_APPROVAL")` also says what this agent may do with one, `.firewall(Map)` is its firewall config (see [The firewall](#the-firewall)), `.knowledge(tickets)`, and any other setting with `.agent(Map)` or `.property(key, value)`, which win over the shorthand |
| `Manager` | `p.manager("desk").instructions("...").agents(billing, support)`: one entry point that hands each request to one of its agents |
| `McpServer` | `p.mcpServer("docs").url("https://...").authType(McpServer.AuthType.BEARER_TOKEN).authSecret(token)`, used with `agent.mcpServer(docs)` |
| `ScheduledEvent` | `p.scheduledEvent("nightly").target(tool).cron("0 2 * * *").timeZone("UTC")`; the target is a tool, agent or manager |
| `Webhook` | `p.webhook("inbound").target(agent)`; the target is a tool, agent, manager or table |
| `ExternalConnector` | `p.externalConnector("inbox").connectorType("GMAIL").connectorName("Support inbox")`: links to the company's own connection; a deploy never makes one |
| `App` | `p.app("portal").dir("apps/portal").buildDir("apps/portal/dist").entry("index.html").grants(g -> g.tools(lookup).agents(agent).table(orders, "READ"))`, `.description("...")`, `.publish(false)` (push only; apps are published by default), `.deleteMissingFiles(false)`, `.capabilities(App.Capability.TEAM_MEMBERS)` (what its code does for its users; see [App capabilities](#app-capabilities)) |
| `PhoneNumber` | `p.phoneNumber("main").areaCode("206").routeTo(agent).greeting("...")`, an existing number with `.number("+12065550100")`, or your own agent: `.routeToExternalAgent(PhoneNumber.externalAgent("wss://...", "TEXT").authSecret(secret).firewallId(voiceBot).redactAfterCall(true))` (`firewallId`: the `ExternalAgent` whose firewall config checks the calls) |
| `ExternalAgent` | `p.externalAgent("VoiceBot").name("Voice bot").firewall(Map.of("userInputs", Map.of("promptInjection", "BLOCK")))`: an agent that runs in your own app; `{{ref:<logicalId>}}` gives its `firewallId`. See [External agents](#external-agents) |
| `CompanyFirewallSettings` | `p.companyFirewallSettings("Security", Map.of("maxAttempts", 5))`: `wordOfTheDay`, `methods`, `passphrase`, `verifiedForMinutes`, `maxAttempts`, `lockoutMinutes`, `lockoutEnds`. One per project. See [Company Firewall Settings](#company-firewall-settings) |
| `Role` | `p.role("staff").name("Support staff").description("...").permissions("TICKETS_READ")`: which table rows people see. Held by `.assignCompanyRole("Support")`, `.assignTeam(team)` (everyone on a project `Team`), `.assignGroup("name")` (a company team), `.assignMember(emailVariable)` or `.assignCompany()`. Not a company role, so it can't be a `Grant` principal. |
| `Team` | `p.team("tm_agents").name("Support: Agents").description("...").managedBy(leads).leads(leadEmail).directory(d -> d.members(m -> m.departments("Support")))`: an Autessa team the project owns. `name` is unique in the project (roles and grants name the team by it); `managedBy` is the project team (a `Team` or its logical id, or the team itself) whose members also run it; `leads` are the emails of its first leads, used only when the deploy creates it; `directory` puts people on it (`members`) or makes them its leads (`leads`) by directory department or job title. A deploy creates it, renames it, sets who manages it and keeps its directory rule; it never adds or removes members or leads by hand. See [Teams](#teams). |
| `Grant` | `p.grant("devs-use").companyRole("Developer").on(agent).level(Grant.Level.USE)`; also `.team(team)` (a project `Team`), `.group("name")` (a company team), `.member(emailVariable)` and `.company()`. `Grant.Level` is `VIEW`, `USE`, `EDIT`, `ADMIN`, or `REVEAL` on a `SecretRef` (see [Grants on every kind](#grants-on-every-kind)) |
| `ApiKeyScope` | `p.apiKeyScope("website").allow(agent, "USE")` |
| `SecretRef` | `p.secret("crm-token", "CRM_API_TOKEN")`: a name only, never a value; set the value in Autessa. Deploy checks it exists in the tenant. Use `secret.ref()` (`{{secret:crm-token}}`) in fields |
| `Variable` | `p.variable("model").defaultValue("small")`; use `model.ref()` (it is `{{model}}`) anywhere a string goes |

`build` writes tables, tools, agents, managers, MCP servers, schedules, webhooks and external connectors under `resources`, apps in the top-level `apps` list (with each file of the app folder by content hash, and its `grants`), and roles, grants, row-level security and API key scopes under `permissions`. Types, secret references, phone numbers, external agents and Company Firewall Settings go under `resources` too (`types`, `secretRefs`, `phoneNumbers`, `externalAgents`, `companyFirewallSettings`). A table's triggers go in its schema (`dbTriggers`, named in `triggerRefs`). What each resource refers to (an agent's tools, an app's `agents`, `tools` and `tables`, a table's foreign keys...) is written to `resourceDependencies`, which orders the deploy; a reference to something not in the project is refused. A manifest larger than 4 MB is uploaded as a file and sent by its hash.

**Phone numbers.** Deploy binds the explicit `number`, else an unrouted company number that meets the requirement (country, area code, `sms()`), then sets its routing, voice and greeting. It buys a number only when none fits and both of these hold: the stage sets `allowPhonePurchase: true`, and deploy runs with `allowPurchase` (`-Dautessa.allowPurchase=true`, `-Pautessa.allowPurchase=true`, or `cmd.deploy(stage, prune, wait, allowWiden, true)`). The diff marks that change `WILL PURCHASE`. Deploy never releases a number.

**App settings.** An app's `entry`, `customDomain` and `auth` show up in `diff` as ordinary changes, are undone by `rollback` and come back from `pull`. Anything that widens access is flagged.

```java
p.app("portal").dir("apps/portal").entry("home.html").customDomain("orders.example.com")
    .auth(Map.of("mode", "CUSTOM_AUTH", "publicSlug", "orders", "authTableName", "Customers",
        "enabledProviders", List.of("PASSWORD", "GOOGLE"), "sessionDurationHours", 12));
```

- `mode` is `COMPANY_MEMBERS`, `PUBLIC`, `CUSTOM_AUTH` or `TOKEN`. Every mode but `COMPANY_MEMBERS` needs `publicSlug`. A `customDomain` needs a mode other than `COMPANY_MEMBERS`.
- `entry` is one of the app's files. It ships as `index.html`, because apps are served from there.
- Leave `auth` or `customDomain` out and the app's settings stay as they are. If an earlier deploy set them, Autessa undoes only what the project set; a domain added by hand is never removed.
- `AUTH_CODE` is refused: the access code would be in the project. Turn it on in the app's settings and leave `auth` out of the app.

**App grants.** `grants(...)` lists what the app's visitors may reach: tools, agents, managers and tables with the operations allowed (`READ`, `WRITE`, `DELETE`). Every deploy saves exactly these as the app's hosting permissions, so they are reviewed in the diff (a grant that adds access is marked `WIDENS`). Leave `grants` out and the app's grants stay as they are. The app's `agents(...)`, `tools(...)` and `tables(...)` are not grants: they only order the deploy. The build refuses a grant to a name that isn't in the project, and grants on a `COMPANY_MEMBERS` app, which acts as each viewer.

**Role permissions.** `.permissions("TICKETS_READ", "FAQ_WRITE")` is shorthand for table policies: `<table>_READ` (every row, read-only) or `<table>_WRITE` (every row, writable). `<table>` is a table in the project (case, dashes and underscores don't matter), or `TABLE` for all of them. The build refuses anything else. A policy written out for the same table wins, and `pull` returns these as `tablePolicies`. Use row-level security for finer access.

Settings the CDK has no method for go through `.property(key, value)` on tools, agents, managers, schedules and webhooks.

### The firewall

The AI Application Firewall checks what an agent hears, does and says. Each agent has its own firewall config, and in the CDK it is on the agent:

```java
Tool lookup = p.tool("LookupOrder").source("tools/lookup-order.as")
    .disclosure(Map.of("returnsSensitiveData", "YES"))
    .toolCallChecks(Map.of("promptInjectionInResults", "BLOCK", "secretsInToolCalls", "REDACT"));
Tool refund = p.tool("Refund").source("tools/refund.as")
    .authGate(AuthGate.methods("AUTHENTICATOR_CODE").verifiedForMinutes(10));

p.agent("SupportAgent")
    .instructions("Help with orders.")
    .tool(lookup)
    .tool(refund, "WAIT_FOR_APPROVAL")
    .firewall(Map.of(
        "userInputs", Map.of("promptInjection", "BLOCK"),
        "data", Map.of("sensitiveRecordLimits", List.of(
            Map.of("toolId", lookup, "max", 20, "scope", "PERSON", "window", "DAY", "action", "VERIFY_FIRST"))),
        "verification", Map.of("skipMethods", List.of("WORD_OF_THE_DAY"))));
```

| Where | What it has |
|---|---|
| `.firewall(Map)` on an `Agent` | Its whole config: `status`, `ifACheckCantRun`, `blockedResponseText`, `userInputs`, `tools` (MCP tools it gets straight from a server), `data`, `destinations`, `aiJudge`, `verification`. A name or a value that isn't a setting is refused with the ones there are. `Map.of()` is a firewall with every default: it only records |
| The second argument of `.tool(tool, permission)` | What this agent may do with the tool: `ALLOWED` (the default), `VERIFY_FIRST`, `WAIT_FOR_APPROVAL` or `BLOCKED`. It counts even when the firewall is off |
| `.authGate(...)`, `.disclosure(Map)`, `.toolCallChecks(Map)` on a `Tool` | Verify before use, whether it returns sensitive data, and the checks on its calls and results, for every agent that uses the tool. A gate you write is `ON` unless you set `.status(...)`. `AuthGate.on()` asks for one of the agent's own methods |
| `ExternalAgent` | An agent that runs in your own app, with its config |
| `CompanyFirewallSettings` | How people verify, for every agent of the company |

- **Settings are Maps** with the names the manifest has, so they read the same in every CDK and in `autessa.yaml`. Any value can be a variable's `ref()`.
- **References.** `toolId` and `mcpServerId` take a `Tool` or `McpServer` of the project, or its logical id. They are for Autessa agents: an external agent names a tool by `tool`, as the app calls it, also in `sensitiveRecordLimits`, and a server by `mcpServer`. A passphrase is the name of one in the company: the phrase itself never goes in a project.
- **Where data may go.** `destinations.websites` and `destinations.email` each have `allow` (`ANY`, `ONLY_LISTED` or `ALL_EXCEPT_LISTED`), a `list`, and `ifNotAllowed`: what happens with a call that sends data anywhere else. In the list, a website is a name such as `example.com`, which covers its subdomains. For email it is one address, such as `ana@example.com`, or `*@example.com` for everyone at that domain and its subdomains.
- **Verifying.** How people verify is set for the whole company, in [Company Firewall Settings](#company-firewall-settings). An agent only says which of the company's ways don't fit it, such as the word of the day for one that talks to customers: `"verification", Map.of("skipMethods", List.of("WORD_OF_THE_DAY"))`.
- **The code says everything.** A setting you take out of `firewall` goes back to its default. Leave `firewall` out and the project doesn't manage it: what is set in the tenant stays. Take it out of a project that had it, and the config is deleted, so nothing is checked for that agent; `diff` warns about it. The same goes for a permission and for each of a tool's three settings.
- **It counts at once.** Unlike the rest of an agent or tool, these settings apply as soon as the deploy has saved them, and going back to an earlier version of the agent doesn't undo them. `rollback` deploys the earlier project again, so it does bring back that project's settings.
- **Changed by hand.** `diff` shows a config that was changed in the tenant since the last deploy, and the deploy puts the project's version back. `pull` brings the tenant's version into the project.
- **Checked first.** `build` refuses a setting or value that Autessa doesn't have. The deploy preview checks the rest, before anything changes, and warns about settings that may not do what you meant. After a deploy the CDK prints the warnings that need the deployed agent, such as nobody being able to verify.
- **A passphrase that isn't there.** The deploy goes on with a warning, and nobody can verify with it until the company adds one with that name.
- **Listings.** `publish` carries an agent's config and its tools' settings. External agents and Company Firewall Settings aren't part of a listing. After an install, the config belongs to the installer: an update doesn't change it.

#### External agents

```java
ExternalAgent voiceBot = p.externalAgent("VoiceBot").name("Voice bot")
    .firewall(Map.of(
        "userInputs", Map.of("promptInjection", "BLOCK"),
        "agentResponseChecks", Map.of("secrets", "REDACT")));
p.phoneNumber("MainLine").number("+12065550100")
    .routeToExternalAgent(PhoneNumber.externalAgent("wss://agent.example.com/ws", "AUDIO").firewallId(voiceBot));
```

Autessa makes the `firewallId` the first time you deploy, and the CDK prints it. It stays the same after that, also when you change `name`. A new logical id is a new external agent. Write `{{ref:VoiceBot}}` in a tool or an app's files to get it there. Your own app needs it as `AUTESSA_FIREWALL_ID`.

Take the external agent out of the project and it stays, until you deploy with `prune`. Then it is deleted: its `firewallId` stops working, so checks that your app sends are refused, and calls to phone numbers connected to it come through unchecked. If the company already has an external agent with this name, the deploy needs `adopt` and keeps its `firewallId`.

An external agent can't use `WAIT_FOR_APPROVAL`: approving needs a company admin who signs in to Autessa.

#### Company Firewall Settings

```java
p.companyFirewallSettings("Security", Map.of(
    "wordOfTheDay", Map.of(
        "status", "ON",
        "timeZone", "America/New_York",
        "visibleTo", List.of("Developer"),
        "duressWord", Map.of("status", "ON", "alsoAlert", List.of(securityEmail.ref()))),
    "methods", List.of("AUTHENTICATOR_CODE", "PASSPHRASE", "WORD_OF_THE_DAY"),
    "passphrase", "Support team",
    "verifiedForMinutes", 30));
```

They are for the whole company, so only a company admin can deploy them, and a project has them once. If the company already set some, the deploy needs `adopt`. Taken out of the project, a deploy with `prune` puts them back to their defaults, unless the company had them first. `methods` are the ways to verify, in order: each person is asked for the first one that works for them. With `PASSPHRASE` in it, `passphrase` is the name of the passphrase to ask for. Add the phrase itself in Autessa or with an API key, never here. An empty `methods` means nobody can verify, so whatever asks for it doesn't run. `lockoutEnds` says when a person who gave too many wrong answers can try again: `AFTER_TIME` (the default) after `lockoutMinutes`, or `ADMIN_UNLOCKS` once an admin unlocks them. With `ADMIN_UNLOCKS`, someone who gives wrong answers in another person's name locks that person out until then.

### Saved payments, caller checks and app keys

**Saved payment methods.** Four small tools, one per job. Required settings become arguments. `input` adds optional ones, and `fixed` gives a setting one value that callers can't change:

```java
p.saveMethodLinkTool("save-card").input("customerEmail").input("terms").fixed("connectorId", connector);
p.listMethodsTool("list-cards").fixed("connectorId", connector);
p.revokeMethodTool("remove-card").fixed("connectorId", connector);
p.chargeSavedMethodTool("charge-bill").fixed("connectorId", connector).input("description");
```

The customer sets their own maximum on the hosted page. `idempotencyKey` is one per bill, so calling again can't charge twice.

**Check a caller against your own records.** A tool with an `APP_RECORD` gate runs only after the caller keys in what you ask for. Your verifier tool gets it as private arguments and answers `{verified, subject}`. `subject` always fills `subjectArg`, so the agent can't open anyone else's record, and the digits stay out of transcripts and tool history:

```java
Tool verifyCaller = p.tool("verify-caller").source("tools/verify-caller.as");
p.tool("get-balance").source("tools/get-balance.as").authGate(
    AuthGate.appRecord(verifyCaller)
        .field("pin", "Key in your six digit PIN.", 6, 6)
        .subjectArg("accountRef")
        .verifiedForMinutes(15));
```

**App keys.** A deploy makes a scoped key, as the admin deploying, and seals it in a Secret. Nobody sees the value, and it shows as `WIDENS` in the diff. Tools read it with `secrets.ref('portal-site-key')`, or `{{secret:<logicalId>}}` in settings. Change `rotation` to make a new key. The deploy key's owner must be a company admin:

```java
p.appKey("site-key").secretName("portal-site-key").allowedHost("api.autessa.com")
    .boundTool(getLogo).scope(assets, "READ").rateLimitPerMinute(600);
```

### Teams

A `Team` is an Autessa team the project owns. Give it roles and grants, and let its managers decide who is on it:

```java
Team leads = p.team("tm_leads").name("Support: Leads").managedBy("tm_leads");
Team agents = p.team("tm_agents").name("Support: Agents").managedBy(leads);
p.role("r_agent").name("Support agent").assignTeam(agents).permissions("Tickets_WRITE");
p.grant("g_desk").team(agents).on(desk).level(Grant.Level.VIEW);
```

- Everyone on `Support: Agents` holds `r_agent` and can view the `desk` app. The leads add and remove agents, and each other (the team manages itself).
- A deploy creates a team, renames it, sets who manages it and keeps its directory rule; it never adds or removes members or leads by hand. Members and leads changed in the app or on the Teams page survive every deploy.
- `leads` lists company members' emails (use variables, so emails stay out of code) who become the first leads when the deploy creates the team. Later deploys never change leads: the team's leads run that in the app. `managedBy` names a project team whose members also run this one.
- `directory` puts people on the team (`members`) or makes them its leads (`leads`) by the department or job title their own organization's directory reported at their latest sign-in. A side matches when the department is in its `departments` OR the title is in its `titles` (exact, ignoring case and surrounding spaces). People leave when they stop matching; nobody removes them by hand. Each side is optional, but the rule must name at least one value.

```java
p.team("tm_ops").name("Operations").leads(opsLeadEmail)
    .directory(d -> d.members(m -> m.departments("Operations").titles("Dispatcher"))
        .leads(l -> l.titles("Operations Manager")));
```

- The build refuses two teams with the same name, a `managedBy` that isn't a team in the project, a lead that isn't an email address, a directory rule or side that names no department or title, and a team nobody would run: give it `leads`, `managedBy`, or a directory rule with a `leads` side.
- In local tests, `as: { teams: [Support: Agents] }` (or `Map.of("teams", List.of("Support: Agents"))` in `Harness.run`) runs as someone on that team, holding the roles assigned to it. `as: { user: { department: Operations } }` (or `Map.of("user", Map.of("department", "Operations"))`, or `title`) runs as someone whose directory profile says so: they are on every project team whose rule matches them, holding its roles, and a team whose `leads` side matches lists them in the identity's `leadOf`.

### App capabilities

An app's `capabilities` declare what its code does for the people using it (`App.Capability` lists them):

```java
p.app("desk").dir("apps/desk").capabilities(App.Capability.TEAM_MEMBERS, App.Capability.SHARING);
```

- The capabilities are `PERSONAL_CONNECTIONS` (connect the person's own accounts; needs no approval), `CONNECTORS` (manage connectors), `CONTENT` (build and publish tools and agents), `AUTOMATIONS` (set up automations), `SHARING` (share or transfer ownership), `MEMBERS` (invite or remove company members), `TEAM_MEMBERS` (add or remove team members), `CREDENTIALS` (manage API keys and Secrets), `APPS` (build and publish apps) and `PHONE` (manage phone numbers).
- A deploy declares them, as the app's settings do. A company Admin still approves each one there; a deploy never does. Dropping one withdraws the declaration the project made. Leave `capabilities` out to keep the app's declarations as they are.
- The build refuses an unknown capability and one listed twice.

### Grants on every kind

A grant may name a table, tool, agent, manager, MCP server, webhook or app, and also a `Type`, `SecretRef`, `AppKey`, `PhoneNumber` or `WorkQueue`. Each grant is applied after its resource, and the project team it names, exist.

```java
p.grant("g_intake").team(agents).on(intake).level(Grant.Level.USE);
p.grant("g_vendor").team(leads).on(vendorKey).level(Grant.Level.REVEAL);
```

- A grant on a `SecretRef` is for use: `VIEW` or `USE` give Use. `REVEAL` also lets people see the value, and only on a secret marked revealable: the deploy preview refuses `REVEAL` on a sealed secret, whose value nobody can ever see. The build refuses `EDIT` and `ADMIN`: manage a secret in Autessa.
- An `AppKey` is use-only: give `USE`. Nobody can view, rotate or widen a key through a grant, so the build refuses `EDIT`, `ADMIN` and `REVEAL`.
- `REVEAL` is only for a `SecretRef`; the build refuses it on every other kind.
- A work queue a deploy creates is private: only the person deploying, company admins and whoever the project's grants share it with can reach it. Each item runs as the person who added it, so grant `USE` on the queue to whoever runs the tools that add its work (and `USE` on those tools).
- Content, upgrade steps, live counts, change logs, bucket feeds, checks, upload tables, notify targets, metrics, alarms, external agents and Company Firewall Settings have no sharing, so the build refuses a grant on one.
- Up to 0.4.0 the build refused every grant on a work queue. `ManifestValidator.workQueueGrantRefusal` is kept for code that names it, but it is deprecated and no longer used.

### Notify targets

A notify target is a named place the project's scripts send notices to: an outbound webhook, signed and retried with backoff. The project names it and says which tools may use it; the company sets its https address in the tenant, from a script of one of its `adminTools`. A deploy never sets or reads the address.

```java
Tool ship = p.tool("ship").source("tools/ship.as");
Tool settings = p.tool("settings").source("tools/settings.as");
p.notifyTarget("order-events").description("Where order updates go").senderTools(ship).adminTools(settings);
```

- `senderTools` may send to it (`notify.send(target, eventJson, dedupKey?)`); `adminTools` may also set, clear and re-key its address (`notify.setUrl`, `notify.clearUrl`, `notify.rotateSecret`). It needs at least one tool, each named once, at most 50 in each list. `description` is at most 500 characters.
- The receiver checks each notice with `Webhooks.verify(rawBody, signatureHeader, timestampHeader, secret)` from `autessa-core`: `X-Autessa-Signature` is `sha256=<hex HMAC-SHA256(secret, "<X-Autessa-Timestamp>.<body>")>`. Notices arrive at least once, and `X-Autessa-Delivery` is the same on every attempt, so drop one you have seen.

### Metrics and alarms

A metric is a number the project's scripts send, charted per company and project. An alarm watches one and says when it needs a person; its state shows on the tenant's Deployments page.

```java
Metric finished = p.metric("finished").name("RecordsFinished").dimensions("Lane");
p.alarm("stalled").metric(finished).dimension("Lane", "long")
    .comparison(Alarm.Comparison.LT).threshold(1).periods(3).periodSeconds(600);
```

- Scripts call `metrics.count(name, dims?, n?)` for a `COUNT` metric and `metrics.gauge(name, value)` or `metrics.gauge(name, dims, value)` for a `GAUGE` (`.gauge()`). A name the project doesn't declare is dropped with a warning in the run's log, and the call returns `false`.
- A name (the logical id when not set) starts with a letter and has only letters, digits and `_`, at most 64; no two metrics share one, whatever the case, and the deploy refuses names the platform keeps for its own metrics. `unit` is `COUNT` (the default), `SECONDS`, `MILLISECONDS`, `BYTES`, `PERCENT` or `NONE`.
- At most 3 dimensions, named like metrics (at most 32). `Stage`, `Project`, `Company` and `Pool` are added by the platform and refused. A script's dimension values are short codes, and a run may use at most 25 values of each.
- An alarm is in ALARM while each of its last `periods` (1 to 60, default 1) whole periods breaches. `periodSeconds` is whole minutes, 60 to 86400 (default 300), and `periods × periodSeconds` is at most one day. `statistic` is `SUM` (the default; no data is 0) or `MAX` (no data never breaches). `comparison` (`GT`, `GTE`, `LT`, `LTE`) and `threshold` are required. `dimension(name, value)` narrows it to values of the metric's own dimensions.
- At most 50 metrics and 50 alarms. Company admins see each alarm's state in the tenant.

### Upload keys

Upload keys are the company's keys for sending files into one upload table and nothing else, made, rotated and revoked by people from the project's apps. The upload table needs `uploadKeysOnly()`, and names two different roles: the people who may make keys, and the role the keys act under.

```java
Role staff = p.role("staff").permissions("FILES_READ");
Role keys = p.role("upload-keys").permissions("FILES_WRITE");
p.uploadTable("incoming").table(files).uploadKeysOnly().uploadKeys(staff, keys);
```

The keys act with no person behind them, so the build refuses a wider `actsAs` role, as a deploy would: it may have only `<table>_WRITE` on this table (one policy, as a permission or one row-level security entry), nobody may hold it (no `members`), and it must have that policy. Rows a key sends carry `uploaded_by = "upload-key:<keyId>"`.

### App updates

When a deploy brings a project's tenants work that must happen before new work, say so on the project:

- `upgradeStep(...).required()`: the project's queues take no new work until the step is done. A failed one shows in the app's update status, and a company admin's Update click tries it again.
- Every queue refuses new work while a required update or upgrade step is pending (HTTP 409, code `APP_UPDATE_REQUIRED`); work queued by running items still goes on. `.refuseWhileUpdateRequired(false)` keeps a queue taking new work.
- `workQueue(...).staleAfterUpgrade()`: an item queued before a deploy that changed an agent or tool it names completes without running, with result `{skipped: STALE_AFTER_UPGRADE}`, and the project queues it again.

### Stages

```yaml
stages:
  - name: dev
    tenant: YOUR_DEV_COMPANY_ID
    deployKeyEnv: AUTESSA_DEPLOY_KEY_DEV
    variables: { model: "small", greeting: "Hi from dev" }
    allowPhonePurchase: true         # deploy may buy a phone number here (still needs allowPurchase)
  - name: prod
    tenant: YOUR_PROD_COMPANY_ID
    deployKeyEnv: AUTESSA_DEPLOY_KEY_PROD
    variables: { model: "large" }
    permissions: { drift: report }
    allowPhonePurchase: false        # the default
fanout:                              # the same project to many tenants
  - name: customers
    tenants: [COMPANY_A, COMPANY_B]
    deployKeyEnv: AUTESSA_DEPLOY_KEY_FANOUT_{TENANT}   # becomes AUTESSA_DEPLOY_KEY_FANOUT_COMPANY_A, ...
```

Each stage's `allowPhonePurchase` is sent with `diff` and `deploy`. Deploy keys only ever come from the environment, and are never printed. Each stage reads its key from its own `deployKeyEnv` (`AUTESSA_DEPLOY_KEY` for a stage without one) and never falls back to another variable. Autessa doesn't tell the CDK which tenant a key belongs to: the key alone decides which tenant a command reads or changes. So before it sends anything, the CDK refuses a stage with no `tenant`, a `tenant` that is still a placeholder (`<tenant id>`, or an id with a word such as `your`, `tenant`, `company` or `example` in it, like `YOUR_DEV_COMPANY_ID` above), and a key that is also the key in another tenant's variable in `autessa.stages.yaml` (the same key id). It can't tell whether two different keys were swapped, so keep each tenant's key in its own variable. Placeholders are written `{{name}}` (in `autessa.yaml` too; `${var.name}` is rewritten at build). The manifest keeps them, the stage's values are sent with `diff` and `deploy`, and the server fills them in. A placeholder with no variable, or a required variable with no value, stops the command before anything is sent.

### Deploy keys

A company admin creates a key per tenant in Settings → Deploy keys, or from the terminal with the [Autessa CLI](https://docs.autessa.com/docs/cli):

```bash
autessa deploy-keys create --name "CI main" --scopes DEPLOY_DIFF,DEPLOY_APPLY --stageName production
autessa deploy-keys list
autessa deploy-keys rotate --keyId <keyId>
autessa deploy-keys revoke --keyId <keyId>
```

In Settings the scopes read "Preview changes" (`DEPLOY_DIFF`, for `diff`), "Deploy" (`DEPLOY_APPLY`), "Run agents locally", "Chat with agents from your machine" and "Publish to Marketplace" (`MARKETPLACE_PUBLISH`, for `publish`). `create` and `rotate` print the secret once, so save it straight into your CI's secret store. Scripts, agents and apps can't run these commands.

### Commands

The same in Maven (`mvn autessa-cdk:<command>`), Gradle (`gradle autessa<Command>`) and Java (`AutessaCommands`):

| Command | What it does |
|---|---|
| `init` | Writes a new project from a template (`agent`). Refuses to overwrite files |
| `build` | Writes `.autessa/manifest.json` and `.autessa/files/` (sources and app bundles, named by content hash). Checks the manifest against the Manifest v2 schema and that every reference points at a resource in the project |
| `diff` | A server-side preview: creates, updates, deletes, permission changes, and drift. Changes that give anyone more access are marked `WIDENS`. Add `failOnWiden` to fail CI on them. `deploy` runs the same preview first and refuses widening changes unless `allowWiden` is set. Changes that cost money (buying a phone number) are marked `WILL PURCHASE`, with a banner above the plan; `deploy` refuses them unless `allowPurchase` is set |
| `deploy` | Uploads only new files, previews, applies, and waits. Then it prints what Autessa made, such as an external agent's `firewallId`, and warnings the preview couldn't give yet. `prune` also deletes resources removed from the project |
| `rollback` | Back to the last good deployment, or `to=<deploymentId>` |
| `remove` | Removes the whole project from a stage. It previews first and prints each step: `REMOVE` (deleted; a deploy key is revoked), `RELEASE` (left in the tenant, no longer tracked, such as what the project adopted), `FORGET` and `KEEP`, with table row counts, and `DELETES DATA` on each step that deletes data people may have written. Then you type the project's name; in a pipeline, pass it as `confirm=<project name>` instead. The removal sends the preview's fingerprint, so it does exactly what was shown, and is followed like a deploy (`wait=false` to return at once). Running it again finishes a removal that stopped part-way. `revokeDeployKeys` also revokes the company's deploy keys that deploy only this project. A deploy key kept by Autessa operators needs an operator to approve the removal first |
| `deployments` | Recent deployments |
| `publish` | Publishes what one stage has deployed to the Marketplace, as the listing in `autessa.listing.yaml` (below): created the first time, then a new version each time. `listingVersion=1.2.0` (default 1.0.0, then the next patch; one the listing already has changes nothing), `changelog`, `release=draft` (default, private to your company's listing editors), `company` (shown to your company) or `review` (submitted; public listings wait for Autessa's review), `notes` (for the reviewers). Not a fanout group: a listing comes from one tenant |
| `test` | Runs `tests/*.test.yaml` against the local runner, with no account. `beforeDeploy` runs the offline deploy checks |
| `dev` | Serves the project's apps locally against the local runner, with sample data |
| `chat` | Chats with one of the project's agents: locally (Autessa's models, or stubbed replies), or in a stage's tenant |
| `pull` | Writes the tenant into `autessa.yaml` (or `autessa.pulled.yaml` if one exists) plus sources; `resources` takes logical ids or kinds (`tables`, `tools`, ...), and what they depend on comes too; `force` overwrites. An agent's firewall config comes back as `firewall` on the agent, and the company's external agents and Company Firewall Settings under `externalAgents` and `companyFirewallSettings`, so the file deploys back unchanged. |

```java
AutessaCommands cmd = AutessaCommands.builder().projectDir(Path.of(".")).build();
cmd.diff("prod", false, true);
cmd.deploy("prod", false, true);
cmd.deploy("prod", false, true, false, true);   // allowWiden = false, allowPurchase = true
cmd.deploy("prod", false, true, false, false, true, true);   // ... adopt = true, allowDestructive = true
cmd.remove("dev", "support-desk", false, true, null);   // confirm, revokeDeployKeys, wait, typed input
PublishResult r = cmd.publish("prod", "1.2.0", "New tools", "review", null);   // version, changelog, release, notes
```

**The listing file.** `publish` reads `autessa.listing.yaml` (or `.yml`) in the project folder:

```yaml
slug: support-desk            # required: 3 to 100 lowercase letters, digits and dashes
name: Support desk
description: Answers support tickets
longDescription: |
  The full description.
tags: [support, helpdesk]
thumbnail: https://img.example.com/cover.png   # a full https URL, or a key from autessa marketplace upload-listing-image
screenshots: [https://img.example.com/1.png]
audience: PUBLIC              # PUBLIC (default), ORGANIZATION or PARTNER_CLIENTS
```

Any other field is an error, and so are a bad slug, an audience other than these three, and `tags` or `screenshots` that aren't lists of strings. `publish` checks these, the release and the version before it sends anything. It prints `prod (<tenant>) -> support-desk created with version 1.0.0` (or `published`, or `already has`), with the review status after `review` and any warnings from Autessa; `PublishResult` carries the same fields (`slug`, `version`, `created`, `unchanged`, `release`, `reviewStatus`, `deploymentId`, `resourceCount`, `warnings`).

Deploys and rollbacks say where they come from, on the tenant's Deployments page: `GITHUB_ACTION` in a GitHub Actions run (with the repo, ref, commit, actor and run link), else `CLI`. A program can say `API` with `AutessaCommands.builder().source(DeploySource.API)` or `new DeployClient(client, DeploySource.API)`.

### Diff output

```
Stage prod (YOUR_PROD_COMPANY_ID): 1 to create, 2 to update, 0 to delete, 9 unchanged
  + table            invoices
  ~ tool             triage                 source
  ~ grant            staff-use              level VIEW -> ADMIN   WIDENS

1 change widens access (marked WIDENS). Review before you deploy.
```

A change that costs money gets a banner and a `WILL PURCHASE` line:

```
!! WILL PURCHASE: this deploy would buy a phone number (costs money) on dev !!
Stage dev (YOUR_DEV_COMPANY_ID): 1 to create, 0 to update, 0 to delete, 9 unchanged
  + phoneNumber      main-line              WILL PURCHASE a number in area code 206

1 change WILL PURCHASE (costs money). deploy refuses it unless allowPurchase is set, and the stage must set allowPhonePurchase: true.
```

### Existing resources and dropped columns

The first deploy to a tenant may find a table, tool, agent or app already there under a project name. `diff` marks it `ADOPT`, and `deploy` stops until you set `adopt`: the project's version then replaces it, and the stage owns it from then on.

`diff` compares each table with what is in the tenant now:

- A column you added is added, an index you turn on or off is applied, and a select option you add is added.
- A column you dropped is marked `DELETES DATA`, and `deploy` stops until you set `allowDestructive`. A column the project never declared (added by hand, or on an adopted table) is left alone, and `diff` names it.
- Masking an existing column is a change like any other: the deploy seals its values in the background. Unmasking a column, a new column type, or turning on word search for an existing column can't be made in place, and stop the preview with what to do instead.

```
  + tables           orders                 Already in this tenant under this name.   ADOPT
  ~ tables           notes                  -column old (deletes its data), +column fresh   DELETES DATA
```

A resource changed in the tenant since the last deploy shows `edited in the tenant` in `diff`, and the deploy replaces those edits with the project's version.

Refusals have their own exit codes, the same in every Autessa deploy CLI: 3 widens access, 4 costs money, 5 `ADOPT`, 6 `DELETES DATA`, 7 the offline checks found a problem (`deploy` without `skipChecks`). `DeployRefusedException.exitCode()` gives the code, and the lowest wins when several apply.

### References in scripts and apps

A tool's source and an app's files can't hold an id you don't know yet. Write `{{ref:<logicalId>}}` there, and the deploy fills in the tenant id once everything exists, so tools can call each other in a circle. In code, `tool.idRef()` gives you the token.

```js
// tools/escalate.as
const LOOKUP_TOOL_ID = "{{ref:lookup-order}}";
```

A reference can name a table, tool, agent, external agent (its `firewallId`), manager, schedule, webhook, MCP server, work queue or app in the project. The build refuses any other name and says which file has it. `diff` still compares the tokens, so a new id somewhere else is not a change to your source.

### Lower-level APIs

- `ManifestBuilder` (`new ManifestBuilder(dir).build(project)`), `ManifestValidator`, `Variables.resolve(...)`, `ProjectLoader`.
- `DeployClient`: the deploy endpoints (`preview`, `apply`, `rollback`, `removePreview`, `remove`, `deployments`, `export`, `missingFiles`, `uploadFiles`, `schema`). `RemovalPreview` reads and prints a removal's preview.
- `DiffPrinter`: formats a preview.
