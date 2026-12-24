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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What an app's visitors may reach: tools, agents, managers and tables (with the operations allowed). A deploy
 * saves these as the app's hosting permissions every time, so they live in the project and show in the diff.
 *
 * <pre>{@code
 * project.app("portal").dir("apps/portal").auth(Map.of("mode", "PUBLIC", "publicSlug", "orders"))
 *     .grants(g -> g.tools(lookup).agents(support).table(orders, "READ"));
 * }</pre>
 *
 * <p>Grants don't apply to a {@code COMPANY_MEMBERS} app: it acts as each viewer.
 */
public final class AppGrants {

  /** The operations a table grant can allow. */
  public static final List<String> OPERATIONS = List.of("READ", "WRITE", "DELETE");

  private final Set<String> tools = new LinkedHashSet<>();
  private final Set<String> agents = new LinkedHashSet<>();
  private final Set<String> managers = new LinkedHashSet<>();
  private final Map<String, Set<String>> tables = new LinkedHashMap<>();

  AppGrants() {}

  public AppGrants tools(Tool... tools) {
    for (Tool t : tools) {
      this.tools.add(t.logicalId());
    }
    return this;
  }

  public AppGrants agents(Agent... agents) {
    for (Agent a : agents) {
      this.agents.add(a.logicalId());
    }
    return this;
  }

  public AppGrants managers(Manager... managers) {
    for (Manager mgr : managers) {
      this.managers.add(mgr.logicalId());
    }
    return this;
  }

  /** Managers, by logical id. */
  public AppGrants managers(String... logicalIds) {
    this.managers.addAll(List.of(logicalIds));
    return this;
  }

  /** A table, with the operations visitors may use: {@code READ}, {@code WRITE}, {@code DELETE}. */
  public AppGrants table(Table table, String... operations) {
    return table(table.logicalId(), operations);
  }

  /** An analytics table, with the operations visitors may use. */
  public AppGrants table(AnalyticsTable table, String... operations) {
    return table(table.logicalId(), operations);
  }

  /** A table by logical id, with the operations visitors may use. */
  public AppGrants table(String logicalId, String... operations) {
    if (operations.length == 0) {
      throw new IllegalArgumentException("Table grant " + logicalId + ": name at least one of " + OPERATIONS + ".");
    }
    Set<String> ops = tables.computeIfAbsent(logicalId, k -> new LinkedHashSet<>());
    for (String op : operations) {
      String o = op.strip().toUpperCase(Locale.ROOT);
      if (!OPERATIONS.contains(o)) {
        throw new IllegalArgumentException("Table grant " + logicalId + ": operation must be one of " + OPERATIONS + ". Got: " + op);
      }
      ops.add(o);
    }
    return this;
  }

  /** Every logical id the grants name: tools, agents, managers, then tables. */
  List<String> ids() {
    List<String> out = new ArrayList<>(tools);
    out.addAll(agents);
    out.addAll(managers);
    out.addAll(tables.keySet());
    return out;
  }

  ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    list(n, "tools", tools);
    list(n, "agents", agents);
    list(n, "managers", managers);
    if (!tables.isEmpty()) {
      ArrayNode a = n.putArray("tables");
      tables.forEach((id, ops) -> {
        ObjectNode t = a.addObject();
        t.put("table", id);
        ArrayNode o = t.putArray("operations");
        new ArrayList<>(ops).forEach(o::add);
      });
    }
    return n;
  }

  private static void list(ObjectNode n, String field, Set<String> ids) {
    if (!ids.isEmpty()) {
      ArrayNode a = n.putArray(field);
      ids.forEach(a::add);
    }
  }
}
