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
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Gives a company role, team or member access to a resource.
 *
 * <pre>{@code
 * project.grant("developers-use-support").companyRole("Developer").on(support).level(Grant.Level.USE);
 * project.grant("owner-admin").member(ownerEmail).on(tickets).level(Grant.Level.ADMIN);
 * }</pre>
 *
 * <p>A grant may name a type, {@link SecretRef}, {@link AppKey}, {@link PhoneNumber} or {@link WorkQueue} as well as
 * tables, tools, agents, managers, MCP servers, webhooks and apps. It is applied after its resource, and the project
 * team it names, exist.
 *
 * <p>Diffs mark any grant change that gives more access than before as {@code WIDENS}.
 */
public final class Grant extends Construct {

  /**
   * Access levels, from least to most. A grant on a {@link SecretRef} or {@link AppKey} is use-only: {@code VIEW} or
   * {@code USE} give Use; a SecretRef may also be given {@code REVEAL} (only on a secret marked revealable).
   * {@code REVEAL} is refused on every other kind.
   */
  public enum Level {
    VIEW,
    USE,
    EDIT,
    ADMIN,
    /** See a secret's value as well as use it. Only on a {@link SecretRef} whose Secret is marked revealable. */
    REVEAL
  }

  private String principalKind;
  private String principalRef;
  private Construct resource;
  private Level level;
  private Function<String, Construct> lookup = id -> null;

  Grant(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "grant";
  }

  /** An existing company role, by name (for example {@code Developer}). */
  public Grant companyRole(String roleName) {
    this.principalKind = "ROLE";
    this.principalRef = roleName;
    return this;
  }

  /**
   * Not supported: a {@link Role} controls which table rows people see, so it can't be given access to a resource.
   *
   * @throws IllegalArgumentException always, naming what to use instead
   */
  public Grant role(Role role) {
    throw new IllegalArgumentException("grant " + logicalId() + ": a Role controls which table rows people see, so it "
        + "can't be given access to a resource. Use companyRole(\"" + role.displayName() + "\"), team(...) or group(...).");
  }

  /** Everyone on a project team, whoever its managers add. */
  public Grant team(Team team) {
    this.principalKind = "PROJECT_TEAM";
    this.principalRef = Objects.requireNonNull(team, "team").logicalId();
    return this;
  }

  /** Everyone on a project team, by its logical id (it may be declared later). */
  public Grant team(String teamLogicalId) {
    this.principalKind = "PROJECT_TEAM";
    this.principalRef = Objects.requireNonNull(teamLogicalId, "teamLogicalId");
    return this;
  }

  /** A company team, by name. */
  public Grant group(String groupName) {
    this.principalKind = "GROUP";
    this.principalRef = groupName;
    return this;
  }

  /** A member, by a variable holding their email (so real addresses stay out of code). */
  public Grant member(Variable emailVariable) {
    this.principalKind = "MEMBER";
    this.principalRef = emailVariable.ref();
    return this;
  }

  /** The whole company. */
  public Grant company() {
    this.principalKind = "COMPANY";
    this.principalRef = null;
    return this;
  }

  public Grant on(Construct resource) {
    this.resource = resource;
    return this;
  }

  public Grant level(Level level) {
    this.level = level;
    return this;
  }

  /** Deploy order: the resource, then the project team the grant is for. */
  @Override
  List<String> dependencies() {
    List<String> out = new java.util.ArrayList<>();
    if (resource != null) {
      out.add(resource.logicalId());
    }
    if ("PROJECT_TEAM".equals(principalKind)) {
      out.add(principalRef);
    }
    return out;
  }

  /** How the build finds a team named by logical id. */
  void bind(Function<String, Construct> lookup) {
    this.lookup = lookup;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    Objects.requireNonNull(principalKind, "grant " + logicalId() + " needs companyRole(), team(), group(), member() or company()");
    Objects.requireNonNull(resource, "grant " + logicalId() + " needs on(resource)");
    Objects.requireNonNull(level, "grant " + logicalId() + " needs level()");
    ObjectNode n = m.createObjectNode();
    n.put("resource", resource.logicalId());
    ObjectNode p = n.putObject("principal");
    switch (principalKind) {
      case "ROLE" -> p.put("type", "ROLE").put("name", principalRef);
      case "PROJECT_TEAM" -> p.put("type", "TEAM").put("name", Team.nameOf(lookup, principalRef));
      case "GROUP" -> p.put("type", "TEAM").put("name", principalRef);
      case "MEMBER" -> p.put("type", "USER").put("email", principalRef);
      default -> p.put("type", principalKind);
    }
    n.put("level", level.name());
    return n;
  }
}
