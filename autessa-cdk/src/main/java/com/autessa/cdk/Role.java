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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;

/**
 * An AutessaDB role, which table rows and columns people see: {@code
 * project.role("agents").name("Support agents").permissions("TICKETS_READ")}.
 */
public final class Role extends Construct {

  private String name;
  private String description;
  private final List<String[]> assignments = new ArrayList<>();
  private final List<String> permissions = new ArrayList<>();
  private Table memberTable;
  private String emailColumn;
  private final List<String[]> memberRules = new ArrayList<>();
  private Function<String, Construct> lookup = id -> null;

  Role(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "role";
  }

  public Role name(String name) {
    this.name = name;
    return this;
  }

  public Role description(String description) {
    this.description = description;
    return this;
  }

  /** Gives the role to everyone with this existing company role, by name (for example {@code Support}). */
  public Role assignCompanyRole(String roleName) {
    assignments.add(new String[] {"ROLE", "name", roleName});
    return this;
  }

  /** Gives the role to everyone on a project team, whoever its managers add. */
  public Role assignTeam(Team team) {
    assignments.add(new String[] {"PROJECT_TEAM", "name", java.util.Objects.requireNonNull(team, "team").logicalId()});
    return this;
  }

  /** Gives the role to everyone on a project team, by its logical id (it may be declared later). */
  public Role assignTeam(String teamLogicalId) {
    assignments.add(new String[] {"PROJECT_TEAM", "name", java.util.Objects.requireNonNull(teamLogicalId, "teamLogicalId")});
    return this;
  }

  /** Gives the role to a company team, by name. */
  public Role assignGroup(String groupName) {
    assignments.add(new String[] {"TEAM", "name", groupName});
    return this;
  }

  /** Gives the role to one member, by a variable holding their email (so real addresses stay out of code). */
  public Role assignMember(Variable emailVariable) {
    assignments.add(new String[] {"USER", "email", emailVariable.ref()});
    return this;
  }

  /** Gives the role to the whole company. */
  public Role assignCompany() {
    assignments.add(new String[] {"COMPANY", null, null});
    return this;
  }

  /**
   * Shorthand for table policies: {@code <table>_READ} (every row, read-only) or {@code <table>_WRITE}
   * (every row, writable), where {@code <table>} is a table in this project, or {@code TABLE} for all of
   * them. The build refuses anything else.
   */
  public Role permissions(String... permissions) {
    this.permissions.addAll(Arrays.asList(permissions));
    return this;
  }

  /**
   * Also gives the role to the people in a project table, such as a team list, whose row meets every
   * {@link #memberWhere} and {@link #memberWhereContains}. Make that table {@link Table#roleOnly()}.
   *
   * @param emailColumn holds the person's account email
   */
  public Role members(Table table, String emailColumn) {
    this.memberTable = java.util.Objects.requireNonNull(table, "table");
    this.emailColumn = java.util.Objects.requireNonNull(emailColumn, "emailColumn");
    return this;
  }

  /** The column's value as text. */
  public Role memberWhere(String column, String equals) {
    memberRules.add(new String[] {column, "equals", equals});
    return this;
  }

  /** The column is text that holds a JSON list with this in it. */
  public Role memberWhereContains(String column, String contains) {
    memberRules.add(new String[] {column, "contains", contains});
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", displayName());
    putIfSet(n, "description", description, m);
    if (!assignments.isEmpty()) {
      var list = n.putArray("assignments");
      for (String[] a : assignments) {
        if ("PROJECT_TEAM".equals(a[0])) {
          list.addObject().put("type", "TEAM").put("name", Team.nameOf(lookup, a[2]));
          continue;
        }
        ObjectNode p = list.addObject().put("type", a[0]);
        if (a[1] != null) {
          p.put(a[1], a[2]);
        }
      }
    }
    if (!permissions.isEmpty()) {
      permissions.forEach(n.putArray("permissions")::add);
    }
    if ((memberTable == null) != memberRules.isEmpty()) {
      throw new IllegalArgumentException("Role " + logicalId() + " needs both members and a memberWhere, or neither");
    }
    if (memberTable != null) {
      ObjectNode members = n.putObject("members");
      members.put("table", memberTable.logicalId());
      members.put("emailColumn", emailColumn);
      var where = members.putArray("where");
      memberRules.forEach(r -> where.addObject().put("column", r[0]).put(r[1], r[2]));
    }
    return n;
  }

  @Override
  List<String> dependencies() {
    return assignments.stream().filter(a -> "PROJECT_TEAM".equals(a[0])).map(a -> a[2]).toList();
  }

  /** How the build finds a team named by logical id. */
  void bind(Function<String, Construct> lookup) {
    this.lookup = lookup;
  }

  /** The role's name in the tenant. */
  public String displayName() {
    return name != null ? name : logicalId();
  }
}
