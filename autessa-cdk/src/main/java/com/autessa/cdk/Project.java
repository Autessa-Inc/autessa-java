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

import com.autessa.core.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything you deploy to a tenant, defined in code.
 *
 * <pre>{@code
 * Project project = Project.create("support-desk");
 * Table tickets = project.table("tickets").column("subject", ColumnType.SHORT_TEXT);
 * Tool triage = project.tool("triage").source("tools/triage.as");
 * project.agent("support").instructions("Help with billing.").tools(triage).knowledge(tickets);
 * }</pre>
 *
 * <p>Then run {@code mvn autessa-cdk:build} / {@code autessa-cdk:diff} / {@code autessa-cdk:deploy} (or the
 * Gradle tasks), or call {@link com.autessa.cdk.build.ManifestBuilder} yourself.
 */
public final class Project {

  private final String name;
  private String description;
  private final List<String> tags = new ArrayList<>();
  private final Map<String, Construct> constructs = new LinkedHashMap<>();
  private final Map<String, Variable> variables = new LinkedHashMap<>();

  private Project(String name) {
    this.name = name;
  }

  public static Project create(String name) {
    return new Project(name);
  }

  public String name() {
    return name;
  }

  public Project description(String description) {
    this.description = description;
    return this;
  }

  /** Free-form tags shown with the project in Autessa. */
  public Project tags(String... tags) {
    this.tags.addAll(java.util.Arrays.asList(tags));
    return this;
  }

  public Table table(String logicalId) {
    return add(new Table(this, logicalId));
  }

  /** A columnar table for large volumes of events, queried with SQL. */
  public AnalyticsTable analyticsTable(String logicalId) {
    return add(new AnalyticsTable(this, logicalId));
  }

  public Type type(String logicalId) {
    return add(new Type(logicalId));
  }

  public Tool tool(String logicalId) {
    return add(new Tool(logicalId));
  }

  /**
   * A hosted link where a customer saves a card or bank account and sets their own maximum. Name the customer with
   * {@code input("customerEmail")}, or {@code fixed("customerId", ...)}.
   */
  public Tool saveMethodLinkTool(String logicalId) {
    return add(new Tool(logicalId, "AUTESSA_PAYMENTS_SAVE_METHOD_LINK", List.of("connectorId"),
        List.of("customerId", "customerEmail", "customerName", "terms", "returnUrl", "expiresInHours")));
  }

  /** A customer's saved payment methods, as a receipt shows them. */
  public Tool listMethodsTool(String logicalId) {
    return add(new Tool(logicalId, "AUTESSA_PAYMENTS_LIST_METHODS", List.of("connectorId", "customerId"), List.of()));
  }

  /** Removes a saved payment method. It stops being chargeable at once. */
  public Tool revokeMethodTool(String logicalId) {
    return add(new Tool(logicalId, "AUTESSA_PAYMENTS_REVOKE_METHOD", List.of("connectorId", "customerId", "methodId"), List.of()));
  }

  /** Charges a variable amount to a saved method, up to the customer's maximum. {@code idempotencyKey} is one per bill. */
  public Tool chargeSavedMethodTool(String logicalId) {
    return add(new Tool(logicalId, "AUTESSA_PAYMENTS_CHARGE_SAVED_METHOD",
        List.of("connectorId", "customerId", "methodId", "amountCents", "idempotencyKey"), List.of("description")));
  }

  public Agent agent(String logicalId) {
    return add(new Agent(logicalId));
  }

  /** One entry point that hands each request to the right one of its agents. */
  public Manager manager(String logicalId) {
    return add(new Manager(logicalId));
  }

  /** An MCP server agents can use. */
  public McpServer mcpServer(String logicalId) {
    return add(new McpServer(logicalId));
  }

  /** Runs a tool, an agent or a manager, or changes rows, when a table's rows change. */
  public Trigger trigger(String logicalId) {
    return add(new Trigger(logicalId));
  }

  /** Runs a tool, an agent or a manager on a schedule. */
  public ScheduledEvent scheduledEvent(String logicalId) {
    return add(new ScheduledEvent(logicalId));
  }

  /** An incoming webhook that runs a tool, an agent or a manager. */
  public Webhook webhook(String logicalId) {
    return add(new Webhook(logicalId));
  }

  /** A connection the company already has, such as a mailbox, for tools to use. A deploy links to it, never makes one. */
  public ExternalConnector externalConnector(String logicalId) {
    return add(new ExternalConnector(logicalId));
  }

  public App app(String logicalId) {
    return add(new App(logicalId));
  }

  public PhoneNumber phoneNumber(String logicalId) {
    return add(new PhoneNumber(logicalId));
  }

  public AppKey appKey(String logicalId) {
    return add(new AppKey(logicalId));
  }

  public WorkQueue workQueue(String logicalId) {
    return add(new WorkQueue(logicalId));
  }

  /** A change to existing data that runs once per tenant, after the deploy. */
  public UpgradeStep upgradeStep(String logicalId) {
    return add(new UpgradeStep(logicalId));
  }

  /** Counts of a table's rows, kept current as rows change. */
  public LiveCount liveCount(String logicalId) {
    return add(new LiveCount(logicalId));
  }

  /** Every change to some columns of a table: old and new value, who and when. */
  public ChangeLog changeLog(String logicalId) {
    return add(new ChangeLog(logicalId));
  }

  /**
   * A table (append-only) or a change log copied into an analytics table as rows are added, kept hot for some days and
   * archived for years under a storage lock.
   */
  public Archive archive(String logicalId) {
    return add(new Archive(logicalId));
  }

  /** What to do with files that arrive in a bucket the company connects. */
  public BucketFeed bucketFeed(String logicalId) {
    return add(new BucketFeed(logicalId));
  }

  /** A tool that runs again and again, to find and fix stuck work. */
  public Check check(String logicalId) {
    return add(new Check(logicalId));
  }

  /** A table files are uploaded into. */
  public UploadTable uploadTable(String logicalId) {
    return add(new UploadTable(logicalId));
  }

  /**
   * A named place the project's scripts send notices to (an outbound webhook). The company sets its address in the
   * tenant; a deploy never sets or reads it.
   */
  public NotifyTarget notifyTarget(String logicalId) {
    return add(new NotifyTarget(logicalId));
  }

  /** A number the project's scripts count or set, charted per company and project. */
  public Metric metric(String logicalId) {
    return add(new Metric(logicalId));
  }

  /** When one of the project's metrics needs a person. */
  public Alarm alarm(String logicalId) {
    return add(new Alarm(logicalId));
  }

  /** Rows to ship into one of the project's tables. */
  public Content content(String logicalId) {
    return add(new Content(logicalId));
  }

  public FirewallPolicy firewallPolicy(String logicalId) {
    return add(new FirewallPolicy(logicalId));
  }

  public Role role(String logicalId) {
    return add(new Role(logicalId));
  }

  /** A team the project owns, for role assignments and grants. A deploy never changes who is on it. */
  public Team team(String logicalId) {
    return add(new Team(logicalId));
  }

  public Grant grant(String logicalId) {
    return add(new Grant(logicalId));
  }

  public ApiKeyScope apiKeyScope(String logicalId) {
    return add(new ApiKeyScope(logicalId));
  }

  /** A secret, by the name it has in Autessa Secrets. */
  public SecretRef secret(String logicalId, String secretName) {
    return add(new SecretRef(logicalId, secretName));
  }

  /** A per-stage value. See {@link Variable}. */
  public Variable variable(String name) {
    if (variables.containsKey(name)) {
      throw new IllegalArgumentException("Variable '" + name + "' is defined twice");
    }
    Variable v = new Variable(name);
    variables.put(name, v);
    return v;
  }

  public List<Construct> constructs() {
    return Collections.unmodifiableList(new ArrayList<>(constructs.values()));
  }

  void addRls(Table.RlsPolicy policy) {
    add(policy);
  }

  private <T extends Construct> T add(T c) {
    if (constructs.containsKey(c.logicalId())) {
      throw new IllegalArgumentException(
          "Logical id '" + c.logicalId() + "' is used twice (" + constructs.get(c.logicalId()) + " and " + c
              + "). Logical ids must be unique in a project.");
    }
    constructs.put(c.logicalId(), c);
    return c;
  }

  /**
   * The project as a Manifest v2 document, before build adds file hashes. Most code should use
   * {@link com.autessa.cdk.build.ManifestBuilder} instead.
   *
   * <p>Resources go under {@code resources} (tables, types, tools, agents, secret references, phone numbers),
   * apps in the top-level {@code apps} list,
   * roles, teams, grants, row-level security and API key scopes under {@code permissions}, and each agent's firewall
   * policy in {@code firewallPolicies}. Constructs the deploy API does not apply yet are left out; see {@link
   * #deployWarnings()}.
   */
  public ObjectNode toManifest() {
    ObjectMapper m = Json.newMapper();
    ObjectNode root = m.createObjectNode();
    root.put("schemaVersion", 2);
    root.put("project", name);
    ObjectNode meta = root.putObject("metadata");
    meta.put("name", name);
    if (description != null) {
      meta.put("description", description);
    }
    if (!tags.isEmpty()) {
      tags.forEach(meta.putArray("tags")::add);
    }
    ObjectNode resources = root.putObject("resources");
    ArrayNode apps = m.createArrayNode();
    ObjectNode permissions = m.createObjectNode();
    ArrayNode firewallPolicies = m.createArrayNode();
    Map<Table, List<Trigger>> triggers = new LinkedHashMap<>();
    for (Construct c : constructs.values()) {
      if (c instanceof Trigger t) {
        triggers.computeIfAbsent(t.table(), k -> new ArrayList<>()).add(t);
      }
    }
    for (Construct c : constructs.values()) {
      if (c instanceof FirewallPolicy || c instanceof Trigger) {
        continue;
      }
      if (c instanceof Role r) {
        r.bind(constructs::get);
      } else if (c instanceof Grant g) {
        g.bind(constructs::get);
      }
      ObjectNode entry = c.toManifest(m);
      if (c instanceof Table t && triggers.containsKey(t)) {
        // A table's triggers deploy in its schema; triggerRefs names them.
        ArrayNode defs = ((ObjectNode) entry.get("schema")).putArray("dbTriggers");
        ArrayNode refs = entry.putArray("triggerRefs");
        for (Trigger trigger : triggers.remove(t)) {
          defs.add(trigger.definition(m));
          refs.add(trigger.logicalId());
        }
      }
      if (c instanceof App) {
        apps.add(entry);
      } else if (c instanceof Role) {
        permissions.withArray("roles").add(entry);
      } else if (c instanceof Team) {
        permissions.withArray("teams").add(entry);
      } else if (c instanceof Grant) {
        permissions.withArray("grants").add(entry);
      } else if (c instanceof Table.RlsPolicy) {
        // One entry per role: row-level security is a table policy added to a project role.
        for (JsonNode perRole : entry.path("entries")) {
          permissions.withArray("rowLevelSecurity").add(perRole);
        }
      } else if (c instanceof ApiKeyScope) {
        permissions.withArray("apiKeyScopes").add(entry);
      } else {
        resources.withArray(resourceList(c)).add(entry);
        if (c instanceof Table t && t.isRoleOnly()) {
          permissions.withArray("roleOnlyTables").add(t.logicalId());
        }
      }
    }
    for (Map.Entry<Table, List<Trigger>> e : triggers.entrySet()) {
      String id = e.getKey() == null ? "" : e.getKey().logicalId();
      throw new IllegalArgumentException("Trigger " + e.getValue().get(0).logicalId()
          + (e.getKey() == null ? " needs a table." : ": its table " + id + " is not in this project."));
    }
    Map<FirewallPolicy, List<Agent>> usedBy = policyUsers();
    for (Map.Entry<FirewallPolicy, List<Agent>> e : usedBy.entrySet()) {
      ObjectNode setting = (ObjectNode) e.getKey().toManifest(m).get("setting");
      boolean one = e.getValue().size() == 1;
      for (Agent a : e.getValue()) {
        ObjectNode f = firewallPolicies.addObject();
        f.put("logicalId", one ? e.getKey().logicalId() : e.getKey().logicalId() + "." + a.logicalId());
        f.put("agent", a.logicalId());
        f.set("setting", setting.deepCopy());
      }
    }
    ObjectNode dependencies = resourceDependencies(m);
    List<String> warnings = deployWarnings();
    if (!warnings.isEmpty()) {
      ArrayNode w = meta.putArray("notDeployed");
      warnings.forEach(w::add);
    }
    if (!dependencies.isEmpty()) {
      root.set("resourceDependencies", dependencies);
    }
    if (!apps.isEmpty()) {
      root.set("apps", apps);
    }
    if (!permissions.isEmpty()) {
      root.set("permissions", permissions);
    }
    if (!firewallPolicies.isEmpty()) {
      root.set("firewallPolicies", firewallPolicies);
    }
    if (!variables.isEmpty()) {
      ObjectNode vars = root.putObject("variables");
      variables.values().forEach(v -> vars.set(v.name(), v.toManifest(m)));
      ArrayNode sensitive = m.createArrayNode();
      variables.values().stream().filter(Variable::isSensitive).forEach(v -> sensitive.add(v.name()));
      if (!sensitive.isEmpty()) {
        // Display only: lets the CLI hide these values in its output.
        meta.set("sensitiveVariables", sensitive);
      }
    }
    return root;
  }

  /**
   * What this project declares that the deploy API does not apply yet, in plain words. The build leaves these out
   * of the manifest and prints them.
   */
  public List<String> deployWarnings() {
    List<String> out = new ArrayList<>();
    Map<FirewallPolicy, List<Agent>> usedBy = policyUsers();
    for (Construct c : constructs.values()) {
      if (c instanceof FirewallPolicy fp && !usedBy.containsKey(fp)) {
        out.add("firewall policy " + c.logicalId() + " is not used by any agent, so it is not deployed");
      }
    }
    return out;
  }

  /** The kinds the deploy orders by {@code resourceDependencies}; the others it applies itself, in its own order. */
  private static final List<Class<? extends Construct>> ORDERED = List.of(Table.class, Type.class, Tool.class,
      Agent.class, Manager.class, ScheduledEvent.class, Webhook.class, McpServer.class, ExternalConnector.class, App.class,
      PhoneNumber.class, WorkQueue.class, SecretRef.class);

  /**
   * What each resource needs deployed first ({@code resourceDependencies}), from what it refers to, and a refusal for a
   * reference to something that isn't in this project.
   */
  private ObjectNode resourceDependencies(ObjectMapper m) {
    ObjectNode out = m.createObjectNode();
    // An agent's own firewall policy (firewall(Map)) is not a project construct, but it is the agent's.
    java.util.Set<String> known = new java.util.HashSet<>(constructs.keySet());
    policyUsers().keySet().forEach(fp -> known.add(fp.logicalId()));
    for (Construct c : constructs.values()) {
      List<String> needs = new ArrayList<>(new java.util.LinkedHashSet<>(c.dependencies()));
      for (String id : needs) {
        if (!known.contains(id)) {
          throw new IllegalArgumentException(c + " refers to \"" + id + "\", which is not in the project.");
        }
      }
      if (!needs.isEmpty() && ORDERED.stream().anyMatch(k -> k.isInstance(c))) {
        needs.forEach(out.withArray(c.logicalId())::add);
      }
    }
    return out;
  }

  private Map<FirewallPolicy, List<Agent>> policyUsers() {
    Map<FirewallPolicy, List<Agent>> usedBy = new LinkedHashMap<>();
    for (Construct c : constructs.values()) {
      if (c instanceof Agent a && a.policy() != null) {
        Construct same = constructs.get(a.policy().logicalId());
        if (same != null && same != a.policy()) {
          throw new IllegalArgumentException(
              "Agent " + a.logicalId() + ": its firewall policy's logical id '" + a.policy().logicalId()
                  + "' is already used by " + same + ".");
        }
        usedBy.computeIfAbsent(a.policy(), k -> new ArrayList<>()).add(a);
      }
    }
    return usedBy;
  }

  private static String resourceList(Construct c) {
    if (c instanceof Table || c instanceof AnalyticsTable) {
      return "tables";
    }
    if (c instanceof Tool) {
      return "tools";
    }
    if (c instanceof Agent) {
      return "agents";
    }
    if (c instanceof Manager) {
      return "managers";
    }
    if (c instanceof McpServer) {
      return "mcpServers";
    }
    if (c instanceof ScheduledEvent) {
      return "scheduledEvents";
    }
    if (c instanceof Webhook) {
      return "webhooks";
    }
    if (c instanceof ExternalConnector) {
      return "externalConnectors";
    }
    if (c instanceof Type) {
      return "types";
    }
    if (c instanceof SecretRef) {
      return "secretRefs";
    }
    if (c instanceof PhoneNumber) {
      return "phoneNumbers";
    }
    if (c instanceof AppKey) {
      return "appKeys";
    }
    if (c instanceof WorkQueue) {
      return "workQueues";
    }
    if (c instanceof UpgradeStep) {
      return "upgradeSteps";
    }
    if (c instanceof LiveCount) {
      return "liveCounts";
    }
    if (c instanceof ChangeLog) {
      return "changeLogs";
    }
    if (c instanceof Archive) {
      return "archives";
    }
    if (c instanceof BucketFeed) {
      return "bucketFeeds";
    }
    if (c instanceof Check) {
      return "checks";
    }
    if (c instanceof UploadTable) {
      return "uploadTables";
    }
    if (c instanceof Content) {
      return "content";
    }
    if (c instanceof NotifyTarget) {
      return "notifyTargets";
    }
    if (c instanceof Metric) {
      return "metrics";
    }
    if (c instanceof Alarm) {
      return "alarms";
    }
    throw new IllegalStateException("Unknown construct " + c);
  }
}
