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
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A React app, deployed the same way as {@code autessa app push}.
 *
 * <p>Build the app first (for example {@code npm run build}); build packages the folder you name
 * with {@link #buildDir(String)} (or {@link #dir(String)} when there is no build step). {@code
 * node_modules} and {@code .git} are always skipped.
 *
 * <pre>{@code
 * project.app("portal").dir("apps/portal").buildDir("apps/portal/dist").entry("index.html")
 *     .agents(support).tables(tickets);
 * }</pre>
 */
public final class App extends Construct {

  /**
   * Something an app's code does for the people using it, declared for a company Admin to approve.
   * PERSONAL_CONNECTIONS: connect the person's own accounts (needs no approval). CONNECTORS: manage connectors.
   * CONTENT: build and publish tools and agents. AUTOMATIONS: set up automations. SHARING: share or transfer ownership.
   * MEMBERS: invite or remove company members. TEAM_MEMBERS: add or remove team members. CREDENTIALS: manage API keys
   * and Secrets. APPS: build and publish apps. PHONE: manage phone numbers.
   */
  public enum Capability {
    PERSONAL_CONNECTIONS,
    CONNECTORS,
    CONTENT,
    AUTOMATIONS,
    SHARING,
    MEMBERS,
    TEAM_MEMBERS,
    CREDENTIALS,
    APPS,
    PHONE
  }

  private static final String COMPANY_MEMBERS = "COMPANY_MEMBERS";
  private static final List<String> AUTH_MODES = List.of(COMPANY_MEMBERS, "PUBLIC", "CUSTOM_AUTH", "TOKEN");
  private static final List<String> AUTH_PROVIDERS = List.of("PASSWORD", "GOOGLE", "MICROSOFT");
  private static final Set<String> AUTH_KEYS =
      Set.of("mode", "publicSlug", "authTableName", "requireEmailVerification", "enabledProviders", "sessionDurationHours");

  private String name;
  private String description;
  private String dir;
  private String buildDir;
  private String entry;
  private String customDomain;
  private Map<String, Object> auth;
  private final List<Construct> agents = new ArrayList<>();
  private final List<Construct> tools = new ArrayList<>();
  private final List<Construct> tables = new ArrayList<>();
  private AppGrants grants;
  private boolean publish = true;
  private Boolean deleteMissingFiles;
  private List<Capability> capabilities;

  App(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "app";
  }

  public App name(String name) {
    this.name = name;
    return this;
  }

  public App description(String description) {
    this.description = description;
    return this;
  }

  /** The app's source folder, relative to the project folder. */
  public App dir(String dir) {
    this.dir = dir;
    return this;
  }

  /** The built output to package (defaults to {@link #dir(String)}). */
  public App buildDir(String buildDir) {
    this.buildDir = buildDir;
    return this;
  }

  /** The file served as the app's page, one of its files. Default {@code index.html}. */
  public App entry(String entry) {
    this.entry = entry;
    return this;
  }

  /** The company's own address for the app. Needs an auth mode other than {@code COMPANY_MEMBERS}. */
  public App customDomain(String domain) {
    this.customDomain = domain;
    return this;
  }

  /**
   * Who can open the app, e.g. {@code Map.of("mode", "PUBLIC", "publicSlug", "orders")}. {@code mode} is
   * {@code COMPANY_MEMBERS}, {@code PUBLIC}, {@code CUSTOM_AUTH} or {@code TOKEN}; every mode but
   * {@code COMPANY_MEMBERS} needs {@code publicSlug}. {@code CUSTOM_AUTH} also takes {@code
   * authTableName}, {@code requireEmailVerification} and {@code enabledProviders}, and {@code
   * sessionDurationHours} sets how long visitors stay signed in. Leave it out to keep the app's
   * settings as they are.
   *
   * @throws IllegalArgumentException for anything a deploy would refuse, including {@code AUTH_CODE}:
   *     the access code would be in the project, so turn it on in the app's settings
   */
  public App auth(Map<String, Object> auth) {
    this.auth = checkedAuth(auth);
    return this;
  }

  private Map<String, Object> checkedAuth(Map<String, Object> auth) {
    Map<String, Object> out = new LinkedHashMap<>(auth);
    List<String> unknown = out.keySet().stream().filter(k -> !AUTH_KEYS.contains(k)).sorted().toList();
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException("App " + logicalId() + ": auth has unknown settings " + unknown + ".");
    }
    String mode = String.valueOf(out.get("mode")).strip().toUpperCase(Locale.ROOT);
    if (mode.equals("AUTH_CODE")) {
      throw new IllegalArgumentException(
          "App " + logicalId() + ": a deploy can't turn on AUTH_CODE, because the access code would be in the project. "
              + "Turn it on in the app's settings and leave auth out of this app.");
    }
    if (!AUTH_MODES.contains(mode)) {
      throw new IllegalArgumentException("App " + logicalId() + ": auth mode must be one of " + String.join(", ", AUTH_MODES) + ".");
    }
    out.put("mode", mode);
    Object slug = out.get("publicSlug");
    if (!mode.equals(COMPANY_MEMBERS) && (slug == null || slug.toString().isBlank())) {
      throw new IllegalArgumentException("App " + logicalId() + ": auth publicSlug is required for " + mode + ".");
    }
    if (out.get("enabledProviders") instanceof Collection<?> providers) {
      List<String> names = providers.stream().map(p -> String.valueOf(p).strip().toUpperCase(Locale.ROOT)).toList();
      if (!AUTH_PROVIDERS.containsAll(names)) {
        throw new IllegalArgumentException(
            "App " + logicalId() + ": auth enabledProviders can name " + String.join(", ", AUTH_PROVIDERS) + ".");
      }
      out.put("enabledProviders", names);
    }
    return out;
  }

  /**
   * Publish the pushed files, so visitors get them (the default), or only push them, to publish from Autessa later.
   */
  public App publish(boolean publish) {
    this.publish = publish;
    return this;
  }

  /**
   * Whether a deploy deletes the app's files that are no longer in its folder. The platform does unless this is
   * {@code false}.
   */
  public App deleteMissingFiles(boolean delete) {
    this.deleteMissingFiles = delete;
    return this;
  }

  /** Deploy order only: the app is deployed after these. Not a grant; see {@link #grants}. */
  public App agents(Agent... agents) {
    this.agents.addAll(Arrays.asList(agents));
    return this;
  }

  /** Deploy order only: the app is deployed after these. Not a grant; see {@link #grants}. */
  public App tools(Tool... tools) {
    this.tools.addAll(Arrays.asList(tools));
    return this;
  }

  /** Deploy order only: the app is deployed after these. Not a grant; see {@link #grants}. */
  public App tables(Table... tables) {
    this.tables.addAll(Arrays.asList(tables));
    return this;
  }

  public App analyticsTables(AnalyticsTable... tables) {
    this.tables.addAll(Arrays.asList(tables));
    return this;
  }

  /**
   * What the app's visitors may reach. A deploy saves exactly these as the app's hosting permissions; leave
   * them out to keep the app's grants as they are. {@link #agents}, {@link #tools} and {@link #tables} are
   * not grants.
   */
  public App grants(java.util.function.Consumer<AppGrants> spec) {
    if (grants == null) {
      grants = new AppGrants();
    }
    spec.accept(grants);
    return this;
  }

  /**
   * What the app's code does for the people using it, declared on every deploy as the app's settings do. A company
   * Admin still approves each one there; a deploy never does. Dropping one withdraws the declaration. Leave it out to
   * keep the app's declarations as they are.
   */
  public App capabilities(Capability... capabilities) {
    if (this.capabilities == null) {
      this.capabilities = new ArrayList<>();
    }
    this.capabilities.addAll(Arrays.asList(capabilities));
    return this;
  }

  /** The folder build packages. */
  public String bundleDir() {
    return buildDir != null ? buildDir : dir;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", name != null ? name : logicalId());
    putIfSet(n, "description", description, m);
    // The source folder; build replaces it with the folder's files (by content hash), like `autessa app push`.
    putIfSet(n, "dir", dir != null ? dir : buildDir, m);
    if (customDomain != null && auth != null && COMPANY_MEMBERS.equals(auth.get("mode"))) {
      throw new IllegalArgumentException(
          "App " + logicalId() + ": a custom domain needs an auth mode other than " + COMPANY_MEMBERS + ".");
    }
    n.put("publish", publish);
    putIfSet(n, "deleteMissingFiles", deleteMissingFiles, m);
    putIfSet(n, "entry", entry, m);
    putIfSet(n, "customDomain", customDomain, m);
    putIfSet(n, "auth", auth, m);
    if (grants != null) {
      n.set("grants", grants.toManifest(m));
    }
    if (capabilities != null) {
      ArrayNode a = n.putArray("capabilities");
      capabilities.forEach(c -> a.add(c.name()));
    }
    return n;
  }

  /** Deploy order: {@link #agents}, {@link #tools} and {@link #tables}, then what the grants name. */
  @Override
  List<String> dependencies() {
    List<String> out = new ArrayList<>();
    for (List<Construct> list : List.of(agents, tools, tables)) {
      list.forEach(c -> out.add(c.logicalId()));
    }
    if (grants != null) {
      out.addAll(grants.ids());
    }
    return out;
  }

  private static void refs(ObjectNode n, String field, List<Construct> list) {
    if (!list.isEmpty()) {
      ArrayNode a = n.putArray(field);
      list.forEach(c -> a.add(c.logicalId()));
    }
  }
}
