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
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * An Autessa team the project owns. Use it as a principal: {@link Role#assignTeam(Team)} gives the role to everyone on
 * the team, and {@link Grant#team(Team)} shares a resource with them.
 *
 * <pre>{@code
 * Team leads = project.team("tm_leads").name("Support: Leads").managedBy("tm_leads");
 * Team agents = project.team("tm_agents").name("Support: Agents").managedBy(leads);
 * project.role("r_agent").name("Support agent").assignTeam(agents).permissions("Tickets_WRITE");
 * }</pre>
 *
 * <p>A deploy creates the team, renames it, sets who manages it and keeps its directory rule; it never adds or removes
 * members or leads by hand. {@link #leads(String...)} seeds the first leads of a team the deploy creates. The build
 * refuses a team with none of {@code leads}, {@code managedBy} or a directory rule with a {@code leads} side, since
 * nobody would run it:
 *
 * <pre>{@code
 * project.team("tm_ops").name("Operations").leads(opsLeadEmail)
 *     .directory(d -> d.members(m -> m.departments("Operations").titles("Dispatcher")));
 * }</pre>
 */
public final class Team extends Construct {

  private String name;
  private String description;
  private String managedBy;
  private List<String> leads;
  private Directory directory;

  Team(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "team";
  }

  /** The team's name in the company. Roles and grants name the team by it, so it must be unique in the project. */
  public Team name(String name) {
    this.name = name;
    return this;
  }

  /** What the team is for. Leave it out to keep the description as it is. */
  public Team description(String description) {
    this.description = description;
    return this;
  }

  /**
   * The project team whose members also run this one: they add and remove its members and leads. It may be the team
   * itself. Without it the team is run by its leads.
   */
  public Team managedBy(Team team) {
    this.managedBy = Objects.requireNonNull(team, "team").logicalId();
    return this;
  }

  /** The logical id of the project team whose members manage this one; it may be this team's own. */
  public Team managedBy(String teamLogicalId) {
    this.managedBy = Objects.requireNonNull(teamLogicalId, "teamLogicalId");
    return this;
  }

  /**
   * Emails of company members who become the first leads when the deploy creates the team. Used only then: later
   * deploys never change leads, which the team's leads run in the app. Prefer {@link #leads(Variable...)}, so emails
   * stay out of code.
   */
  public Team leads(String... emails) {
    if (leads == null) {
      leads = new ArrayList<>();
    }
    leads.addAll(Arrays.asList(emails));
    return this;
  }

  /** The first leads, by variables holding their emails. See {@link #leads(String...)}. */
  public Team leads(Variable... emailVariables) {
    return leads(Arrays.stream(emailVariables).map(Variable::ref).toArray(String[]::new));
  }

  /**
   * Puts people on the team, or makes them its leads, by their directory department or job title:
   * {@code .directory(d -> d.members(m -> m.departments("Operations")).leads(l -> l.titles("Operations Manager")))}.
   */
  public Team directory(Consumer<Directory> spec) {
    if (directory == null) {
      directory = new Directory();
    }
    spec.accept(directory);
    return this;
  }

  /**
   * A team's directory rule. People who match {@code members} are on the team, and people who match {@code leads} run
   * it, with source DIRECTORY; they leave when they stop matching, and nobody removes them by hand. Each side is
   * optional, but the rule must name at least one value. Every deploy keeps the rule as written.
   */
  public static final class Directory {
    private Match members;
    private Match leads;

    Directory() {}

    /** Who is on the team. */
    public Directory members(Consumer<Match> spec) {
      if (members == null) {
        members = new Match();
      }
      spec.accept(members);
      return this;
    }

    /** Who runs the team. */
    public Directory leads(Consumer<Match> spec) {
      if (leads == null) {
        leads = new Match();
      }
      spec.accept(leads);
      return this;
    }

    ObjectNode toManifest(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      if (members != null) {
        n.set("members", members.toManifest(m));
      }
      if (leads != null) {
        n.set("leads", leads.toManifest(m));
      }
      return n;
    }
  }

  /**
   * One side of a directory rule: a person matches when their department is one of {@code departments} OR their job
   * title is one of {@code titles} (exact, ignoring case and surrounding spaces), as their own organization's directory
   * reported it at their latest sign-in. List at least one value.
   */
  public static final class Match {
    private List<String> departments;
    private List<String> titles;

    Match() {}

    public Match departments(String... departments) {
      if (this.departments == null) {
        this.departments = new ArrayList<>();
      }
      this.departments.addAll(Arrays.asList(departments));
      return this;
    }

    public Match titles(String... titles) {
      if (this.titles == null) {
        this.titles = new ArrayList<>();
      }
      this.titles.addAll(Arrays.asList(titles));
      return this;
    }

    ObjectNode toManifest(ObjectMapper m) {
      ObjectNode n = m.createObjectNode();
      if (departments != null) {
        ArrayNode a = n.putArray("departments");
        departments.forEach(a::add);
      }
      if (titles != null) {
        ArrayNode a = n.putArray("titles");
        titles.forEach(a::add);
      }
      return n;
    }
  }

  /** The team's name, as roles and grants name it. */
  public String displayName() {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("Team " + logicalId() + " needs a name.");
    }
    return name;
  }

  /** The name of the project team with this logical id, for a role assignment or a grant. */
  static String nameOf(java.util.function.Function<String, Construct> lookup, String logicalId) {
    if (lookup.apply(logicalId) instanceof Team t) {
      return t.displayName();
    }
    throw new IllegalArgumentException("A team principal names \"" + logicalId + "\", which is not a project Team.");
  }

  @Override
  List<String> dependencies() {
    return managedBy == null || managedBy.equals(logicalId()) ? List.of() : List.of(managedBy);
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", displayName());
    putIfSet(n, "description", description, m);
    putIfSet(n, "managedBy", managedBy, m);
    if (leads != null) {
      ArrayNode a = n.putArray("leads");
      leads.forEach(a::add);
    }
    if (directory != null) {
      n.set("directory", directory.toManifest(m));
    }
    return n;
  }
}
