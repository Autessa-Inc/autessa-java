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

package com.autessa.cdk.deploy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * {@code autessa.stages.yaml}: the tenants you deploy to.
 *
 * <pre>
 * stages:
 *   - name: dev
 *     tenant: &lt;companyId&gt;
 *     deployKeyEnv: AUTESSA_DEPLOY_KEY_DEV
 *     variables: { model: "small" }
 *   - name: prod
 *     tenant: &lt;companyId&gt;
 *     deployKeyEnv: AUTESSA_DEPLOY_KEY_PROD
 *     permissions: { drift: report }
 *     limits: { maxTools: 300 }   # the company's tool limit, when Autessa has raised it
 *     allowPhonePurchase: false   # true lets deploy buy a number (deploy still needs allowPurchase)
 * fanout:
 *   - name: customers
 *     tenants: [&lt;companyId&gt;, &lt;companyId&gt;]
 *     deployKeyEnv: AUTESSA_DEPLOY_KEY_FANOUT_{TENANT}
 * </pre>
 *
 * <p>In a fanout {@code deployKeyEnv}, {@code {TENANT}} becomes the tenant id in upper case with
 * anything other than letters and digits turned into {@code _}.
 *
 * <p>The deploy key alone decides which tenant a command reads or changes: Autessa doesn't say which tenant a key
 * belongs to. So {@link #resolve} refuses, before anything is sent, a stage with no tenant or a placeholder tenant,
 * and a key that is also the key in another tenant's variable here.
 */
public final class StagesConfig {

  public static final String FILE = "autessa.stages.yaml";
  public static final String DEFAULT_KEY_ENV = "AUTESSA_DEPLOY_KEY";

  /** Words that only appear in a tenant id left as written in a template or the docs ({@code YOUR_DEV_COMPANY_ID}). */
  private static final Set<String> PLACEHOLDER_WORDS =
      Set.of("your", "example", "placeholder", "changeme", "todo", "tbd", "xxx", "tenant", "company");

  private final List<JsonNode> stages;
  private final List<JsonNode> fanout;

  private StagesConfig(List<JsonNode> stages, List<JsonNode> fanout) {
    this.stages = stages;
    this.fanout = fanout;
  }

  /** Reads {@code autessa.stages.yaml} from the project folder (or {@code file} when given). */
  public static StagesConfig load(Path projectDir, Path file) {
    Path f = file != null ? file : projectDir.resolve(FILE);
    if (!Files.isRegularFile(f)) {
      throw new IllegalStateException("No " + f.getFileName() + " found in " + f.getParent() + ". Create it to list your stages.");
    }
    try {
      return parse(new ObjectMapper(new YAMLFactory()).readTree(f.toFile()));
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + f + ": " + e.getMessage(), e);
    }
  }

  public static StagesConfig parse(JsonNode root) {
    List<JsonNode> s = new ArrayList<>();
    root.path("stages").forEach(s::add);
    List<JsonNode> fo = new ArrayList<>();
    root.path("fanout").forEach(fo::add);
    return new StagesConfig(s, fo);
  }

  public List<String> stageNames() {
    List<String> names = new ArrayList<>();
    stages.forEach(s -> names.add(s.path("name").asText()));
    fanout.forEach(s -> names.add(s.path("name").asText()));
    return names;
  }

  /** Whether the name is a fanout group (many tenants) rather than a stage. */
  public boolean isFanout(String name) {
    for (JsonNode f : fanout) {
      if (name.equals(f.path("name").asText())) {
        return true;
      }
    }
    return false;
  }

  /** The stage or fanout group's variables. Needs no deploy key. */
  public Map<String, Object> variablesOf(String name) {
    for (List<JsonNode> list : List.of(stages, fanout)) {
      for (JsonNode s : list) {
        if (name.equals(s.path("name").asText())) {
          return variables(s);
        }
      }
    }
    throw new IllegalStateException("Unknown stage '" + name + "'. Stages in " + FILE + ": " + String.join(", ", stageNames()));
  }

  /** The stage or fanout group's {@code limits.maxTools}, or null. Needs no deploy key: the offline checks read it. */
  public Integer maxTools(String name) {
    for (List<JsonNode> list : List.of(stages, fanout)) {
      for (JsonNode s : list) {
        if (name.equals(s.path("name").asText())) {
          JsonNode v = s.path("limits").path("maxTools");
          if (v.isMissingNode() || v.isNull()) {
            return null;
          }
          if (!v.isIntegralNumber() || v.asInt() < 1) {
            throw new IllegalStateException("Stage '" + name + "': limits.maxTools must be a whole number above 0, not " + v);
          }
          return v.asInt();
        }
      }
    }
    return null;
  }

  /**
   * The targets for a stage or fanout name, with deploy keys read from the environment. Refuses a stage with no
   * tenant or a placeholder tenant, and a key that is also the key in another tenant's variable in this file.
   *
   * @throws IllegalStateException when the name is unknown, a tenant is missing or a placeholder, or a deploy key is
   *     not set or is another tenant's
   */
  public List<DeployTarget> resolve(String name, Function<String, String> env) {
    for (JsonNode s : stages) {
      if (name.equals(s.path("name").asText())) {
        String keyEnv = s.path("deployKeyEnv").asText(DEFAULT_KEY_ENV);
        String tenant = text(s, "tenant");
        if (tenant == null) {
          throw new IllegalStateException(
              "Stage " + name + " has no tenant in " + FILE + ". Add the id of the tenant it deploys to"
                  + " (Settings in Autessa shows it).");
        }
        refusePlaceholder(tenant, "Stage " + name);
        DeployTarget t = new DeployTarget(
            name, tenant, keyEnv, key(env, keyEnv, name), variables(s), drift(s), allowPhonePurchase(s));
        refuseAnotherTenantsKey(t, "stage " + name, env);
        return List.of(t);
      }
    }
    for (JsonNode f : fanout) {
      if (name.equals(f.path("name").asText())) {
        List<DeployTarget> out = new ArrayList<>();
        for (JsonNode t : f.path("tenants")) {
          refusePlaceholder(t.asText(), "Fanout group " + name);
        }
        for (JsonNode t : f.path("tenants")) {
          String tenant = t.asText();
          String keyEnv = fanoutKeyEnv(f, tenant);
          DeployTarget target = new DeployTarget(
              name, tenant, keyEnv, key(env, keyEnv, name + " (" + tenant + ")"), variables(f), drift(f),
              allowPhonePurchase(f));
          refuseAnotherTenantsKey(target, "fanout group " + name, env);
          out.add(target);
        }
        if (out.isEmpty()) {
          throw new IllegalStateException("Fanout '" + name + "' lists no tenants");
        }
        return out;
      }
    }
    throw new IllegalStateException("Unknown stage '" + name + "'. Stages in " + FILE + ": " + String.join(", ", stageNames()));
  }

  /**
   * True when {@code tenant} is a placeholder rather than a tenant id: empty, in brackets ({@code <tenant id>}), or
   * with a word such as "your", "tenant" or "company" in it ({@code YOUR_DEV_COMPANY_ID}, {@code tn_your_dev_tenant},
   * {@code DEV_TENANT_ID}).
   */
  public static boolean isPlaceholderTenant(String tenant) {
    String t = tenant == null ? "" : tenant.trim();
    if (t.isEmpty() || t.matches(".*[<>{}\\[\\]\\s].*")) {
      return true;
    }
    for (String word : t.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
      if (PLACEHOLDER_WORDS.contains(word)) {
        return true;
      }
    }
    return false;
  }

  static String envSafe(String tenant) {
    return tenant.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "_");
  }

  private static String fanoutKeyEnv(JsonNode f, String tenant) {
    return f.path("deployKeyEnv").asText(DEFAULT_KEY_ENV + "_{TENANT}").replace("{TENANT}", envSafe(tenant));
  }

  private static void refusePlaceholder(String tenant, String what) {
    if (isPlaceholderTenant(tenant)) {
      throw new IllegalStateException(
          what + ": tenant \"" + tenant + "\" in " + FILE + " is a placeholder. Put the id of the tenant it deploys"
              + " to in its place (Settings in Autessa shows it).");
    }
  }

  /** Each tenant this file names, with how messages name it and the variable its key comes from. */
  private List<String[]> everyTenant() {
    List<String[]> all = new ArrayList<>();
    for (JsonNode s : stages) {
      String tenant = text(s, "tenant");
      if (tenant != null) {
        String name = s.path("name").asText();
        all.add(new String[] {tenant, "stage " + name, s.path("deployKeyEnv").asText(DEFAULT_KEY_ENV)});
      }
    }
    for (JsonNode f : fanout) {
      for (JsonNode t : f.path("tenants")) {
        all.add(new String[] {t.asText(), "fanout group " + f.path("name").asText(), fanoutKeyEnv(f, t.asText())});
      }
    }
    return all;
  }

  /**
   * Refuses a key that is also the key in another tenant's variable (the same key id): a deploy key belongs to one
   * tenant, so one of the two is wrong, and the key would change the same tenant for both.
   */
  private void refuseAnotherTenantsKey(DeployTarget t, String what, Function<String, String> env) {
    for (String[] other : everyTenant()) {
      String otherEnv = other[2];
      if (Objects.equals(other[0], t.tenant()) || otherEnv.equals(t.deployKeyEnv()) || otherEnv.equals(DEFAULT_KEY_ENV)) {
        continue;
      }
      String theirs = env.apply(otherEnv);
      if (theirs != null && !theirs.isBlank() && keyId(theirs).equals(keyId(t.deployKey()))) {
        throw new IllegalStateException(
            "The deploy key for " + what + " (tenant " + t.tenant() + "), from " + t.deployKeyEnv()
                + ", is the same key as " + otherEnv + ", the key for " + other[1] + " (tenant " + other[0] + ")."
                + " A deploy key belongs to one tenant, so it can't be right for both. Put each tenant's own key in"
                + " its variable.");
      }
    }
  }

  /** The key's id ({@code autessa_deploy:<id>:<secret>}), so a key whose secret was rotated is still the same key. */
  private static String keyId(String key) {
    String[] parts = key.trim().split(":", -1);
    return parts.length == 3 && parts[0].equals("autessa_deploy") ? parts[1] : key.trim();
  }

  private static String key(Function<String, String> env, String keyEnv, String what) {
    String v = env.apply(keyEnv);
    if (v == null || v.isBlank()) {
      String shared = env.apply(DEFAULT_KEY_ENV);
      String unused = !keyEnv.equals(DEFAULT_KEY_ENV) && shared != null && !shared.isBlank()
          ? " " + DEFAULT_KEY_ENV + " is set, but it is not used here: the deploy key alone decides which tenant is"
              + " changed, so a shared key could change another tenant."
          : "";
      throw new IllegalStateException(
          "The deploy key for " + what + " is missing: set the " + keyEnv + " environment variable." + unused
              + " Company admins create deploy keys in Autessa.");
    }
    return v.trim();
  }

  private static Map<String, Object> variables(JsonNode s) {
    Map<String, Object> m = new LinkedHashMap<>();
    JsonNode v = s.get("variables");
    if (v != null && v.isObject()) {
      v.properties().forEach(e -> m.put(e.getKey(), new ObjectMapper().convertValue(e.getValue(), Object.class)));
    }
    return m;
  }

  private static boolean allowPhonePurchase(JsonNode s) {
    JsonNode v = s.get("allowPhonePurchase");
    if (v == null || v.isNull()) {
      return false;
    }
    if (v.isBoolean()) {
      return v.asBoolean();
    }
    String t = v.asText().trim();
    if (t.equalsIgnoreCase("true") || t.equalsIgnoreCase("false")) {
      return Boolean.parseBoolean(t);
    }
    throw new IllegalStateException(
        "Stage '" + s.path("name").asText() + "': allowPhonePurchase must be true or false, not " + v);
  }

  private static String drift(JsonNode s) {
    return s.path("permissions").path("drift").asText("report");
  }

  private static String text(JsonNode n, String f) {
    return n.hasNonNull(f) ? n.get(f).asText() : null;
  }
}
