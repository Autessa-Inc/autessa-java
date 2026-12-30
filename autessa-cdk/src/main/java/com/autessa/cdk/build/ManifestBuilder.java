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

package com.autessa.cdk.build;

import com.autessa.core.Json;
import com.autessa.cdk.Project;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Turns a project into {@code .autessa/manifest.json} plus {@code .autessa/files/} (tool and type
 * sources, packaged apps), each file named by its content hash.
 *
 * <pre>{@code
 * BuildResult r = new ManifestBuilder(Path.of(".")).build(project);
 * }</pre>
 *
 * <p>The output is the same for the same inputs, so diffs only show real changes.
 */
public final class ManifestBuilder {

  /** The output folder, relative to the project. Add it to {@code .gitignore}. */
  public static final String OUT_DIR = ".autessa";
  private static final String DEFAULT_APP_ENTRY = "index.html";
  private static final String ALL_TABLES = "TABLE";
  /** What a project can name with {@code {{ref:...}}}. */
  private static final List<String> REFERABLE_KINDS =
      List.of("tables", "tools", "agents", "managers", "scheduledEvents", "webhooks", "mcpServers", "externalConnectors",
          "workQueues", "externalAgents");
  private static final Pattern REF_TOKEN = Pattern.compile("\\{\\{\\s*ref:([A-Za-z][A-Za-z0-9_.-]*)\\s*}}");

  /** A fixed timestamp for zip entries, so app packages are reproducible. */

  private final Path projectDir;
  private final ObjectMapper mapper = Json.newMapper().enable(SerializationFeature.INDENT_OUTPUT);

  public ManifestBuilder(Path projectDir) {
    this.projectDir = projectDir.toAbsolutePath().normalize();
  }

  public BuildResult build(Project project) {
    return build(project.toManifest());
  }

  /** Builds a manifest-shaped document (from code, or from {@code autessa.yaml}). */
  public BuildResult build(ObjectNode skeleton) {
    ObjectNode manifest = Variables.normalize(skeleton);
    if (!manifest.has("schemaVersion")) {
      manifest.put("schemaVersion", 2);
    }
    if (!manifest.has("resources")) {
      manifest.putObject("resources");
    }
    List<String> problems = new ArrayList<>();
    Map<String, byte[]> contents = new LinkedHashMap<>();
    Map<String, ObjectNode> fileEntries = new LinkedHashMap<>();

    shorthand(manifest);
    List<String> warnings = new ArrayList<>();
    if (manifest.path("metadata").get("notDeployed") instanceof ArrayNode nd) {
      nd.forEach(w -> warnings.add(w.asText()));
      ((ObjectNode) manifest.get("metadata")).remove("notDeployed");
    }

    // Tool and type sources (.as files) and content rows (JSON files) ship by content hash.
    for (String[] list : new String[][] {{"/resources/tools", "tool"}, {"/resources/types", "type"},
        {"/resources/content", "content"}}) {
      for (JsonNode n : manifest.at(list[0])) {
        ObjectNode r = (ObjectNode) n;
        if (!(r.get("source") instanceof ObjectNode source) || !source.hasNonNull("path")) {
          continue;
        }
        String what = list[1] + " " + r.path("logicalId").asText();
        String rel = source.get("path").asText().replace('\\', '/');
        Path file = projectDir.resolve(rel).normalize();
        if (!file.startsWith(projectDir)) {
          problems.add(what + ": source '" + rel + "' is outside the project");
          continue;
        }
        if (!Files.isRegularFile(file)) {
          problems.add(what + ": source file '" + rel + "' was not found");
          continue;
        }
        byte[] bytes = read(file);
        String hash = hash(bytes);
        source.put("path", rel);
        source.put("hash", hash);
        // A sourceHash from a pulled autessa.yaml is stale once the file is hashed again: source.hash is the one sent.
        r.remove("sourceHash");
        addFile(fileEntries, contents, rel, hash, bytes);
      }
    }
    for (JsonNode n : manifest.path("apps")) {
      ObjectNode app = (ObjectNode) n;
      if (!app.has("publish")) {
        // Pushed and published, like `autessa app push` + `publish`, unless the project says otherwise.
        app.put("publish", true);
      }
      if (!app.hasNonNull("dir")) {
        continue;
      }
      String rel = app.remove("dir").asText().replace('\\', '/');
      Path dir = projectDir.resolve(rel).normalize();
      if (!dir.startsWith(projectDir) || !Files.isDirectory(dir)) {
        problems.add("app " + app.path("logicalId").asText() + ": folder '" + rel + "' was not found");
        continue;
      }
      // The app's source files, pushed and published like `autessa app push` + `publish`.
      ArrayNode appFiles = app.putArray("files");
      for (Path f : appFiles(dir)) {
        byte[] bytes = read(f);
        String hash = hash(bytes);
        String inApp = dir.relativize(f).toString().replace('\\', '/');
        appFiles.addObject().put("path", inApp).put("hash", hash).put("size", bytes.length);
        addFile(fileEntries, contents, rel + "/" + inApp, hash, bytes);
      }
      checkEntry(app, appFiles, problems);
    }
    checkRolePermissions(manifest, problems, warnings);
    checkReferences(manifest, contents, problems);
    checkAppGrants(manifest, problems);
    ArrayNode files = manifest.putArray("files");
    fileEntries.values().forEach(files::add);

    problems.addAll(ManifestValidator.problems(manifest));
    if (!problems.isEmpty()) {
      throw new ManifestValidationException(problems);
    }

    Path out = projectDir.resolve(OUT_DIR);
    Path filesDir = out.resolve("files");
    Map<String, Path> written = new LinkedHashMap<>();
    try {
      deleteTree(filesDir);
      Files.createDirectories(filesDir);
      for (Map.Entry<String, byte[]> e : contents.entrySet()) {
        Path p = filesDir.resolve(e.getKey().substring("sha256:".length()));
        Files.write(p, e.getValue());
        written.put(e.getKey(), p);
      }
      Path manifestPath = out.resolve("manifest.json");
      Files.write(manifestPath, mapper.writeValueAsBytes(manifest));
      return new BuildResult(manifest, written, manifestPath, warnings);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not write " + out, e);
    }
  }

  /** The default entry is left out; any other must be one of the app's files, or a deploy would refuse it. */
  private static void checkEntry(ObjectNode app, ArrayNode appFiles, List<String> problems) {
    String entry = app.path("entry").asText(null);
    if (entry == null) {
      return;
    }
    if (entry.equals(DEFAULT_APP_ENTRY)) {
      app.remove("entry");
      return;
    }
    for (JsonNode f : appFiles) {
      if (entry.equals(f.path("path").asText())) {
        return;
      }
    }
    problems.add("app " + app.path("logicalId").asText() + ": entry '" + entry + "' is not one of its files");
  }

  /** Case, dashes and underscores don't matter when a permission names a table. */
  private static String squash(String logicalId) {
    return logicalId.replace("-", "").replace("_", "").toUpperCase(Locale.ROOT);
  }

  private static List<String> maskedColumns(JsonNode table) {
    List<String> out = new ArrayList<>();
    for (JsonNode c : table.at("/schema/columnDefinitions")) {
      if (c.path("masked").asBoolean(false)) {
        out.add(c.path("columnName").asText());
      }
    }
    return out;
  }

  /** A role that can write a masked column it reads masked: an app that saves the whole row writes the placeholder. */
  private static String maskedWriterWarning(String role, String table, List<String> columns) {
    boolean many = columns.size() > 1;
    StringBuilder named = new StringBuilder();
    for (String c : columns) {
      named.append(named.length() > 0 ? ", " : "").append('"').append(c).append('"');
    }
    return "Role " + role + ": it can write the masked column" + (many ? "s " : " ") + named + " of table \"" + table
        + "\" but reads " + (many ? "them" : "it") + " masked, so an app that saves the whole row it read writes the "
        + "placeholder over the real value. Give the table a rowLevelSecurity policy for this role with a column rule "
        + "for each: visibility VISIBLE to read and write it, or writable: false to leave it unread and unchanged.";
  }

  /**
   * Refuses a role's permission strings here, the way the deploy API would, so it isn't a 400 at deploy. Warns about
   * masked columns a role can write but reads masked.
   */
  private static void checkRolePermissions(ObjectNode manifest, List<String> problems, List<String> warnings) {
    Map<String, JsonNode> tables = new LinkedHashMap<>();
    for (JsonNode t : manifest.at("/resources/tables")) {
      tables.put(squash(t.path("logicalId").asText()), t);
    }
    for (JsonNode role : manifest.at("/permissions/roles")) {
      String id = role.path("logicalId").asText();
      List<String> policies = new ArrayList<>();
      List<JsonNode> written = new ArrayList<>();
      role.path("tablePolicies").forEach(written::add);
      for (JsonNode p : manifest.at("/permissions/rowLevelSecurity")) {
        if (id.equals(p.path("role").asText())) {
          written.add(p);
        }
      }
      written.forEach(p -> policies.add(p.path("table").asText()));
      for (JsonNode p : written) {
        boolean writes = p.has("writeCheck");
        for (JsonNode o : p.path("operations")) {
          writes |= "WRITE".equals(o.asText());
        }
        JsonNode t = tables.get(squash(p.path("table").asText()));
        if (!writes || t == null) {
          continue;
        }
        Map<String, JsonNode> rules = new LinkedHashMap<>();
        p.path("columnRules").forEach(r -> rules.put(r.path("columnName").asText(), r));
        List<String> blind = new ArrayList<>();
        for (String c : maskedColumns(t)) {
          JsonNode r = rules.get(c);
          if (r == null || (r.path("writable").asBoolean(true) && !"VISIBLE".equalsIgnoreCase(r.path("visibility").asText()))) {
            blind.add(c);
          }
        }
        if (!blind.isEmpty()) {
          warnings.add(maskedWriterWarning(id, t.path("logicalId").asText(), blind));
        }
      }
      for (JsonNode raw : role.path("permissions")) {
        String permission = raw.asText().strip().toUpperCase(Locale.ROOT);
        boolean write = permission.endsWith("_WRITE");
        String table = write || permission.endsWith("_READ")
            ? permission.substring(0, permission.lastIndexOf('_')) : null;
        boolean all = ALL_TABLES.equals(table);
        if (table == null || (!all && !tables.containsKey(squash(table)))) {
          problems.add("role " + id + ": permission \"" + raw.asText() + "\" must be <table>_READ or <table>_WRITE, "
              + "where <table> is a table in this project, or TABLE for all of them");
          continue;
        }
        if (write) {
          for (JsonNode t : all ? tables.values() : List.of(tables.get(squash(table)))) {
            List<String> masked = maskedColumns(t);
            if (!policies.contains(t.path("logicalId").asText()) && !masked.isEmpty()) {
              warnings.add(maskedWriterWarning(id, t.path("logicalId").asText(), masked));
            }
          }
          continue;
        }
        // A read-only policy names every column.
        for (JsonNode t : all ? tables.values() : List.of(tables.get(squash(table)))) {
          if (!policies.contains(t.path("logicalId").asText()) && t.at("/schema/columnDefinitions").isEmpty()) {
            problems.add("role " + id + ": table \"" + t.path("logicalId").asText()
                + "\" lists no columns, so it can't be made read-only. Write out its table policy");
          }
        }
      }
    }
  }

  /** The logical ids a text's {@code {{ref:...}}} tokens name, each once. */
  public static Set<String> referencesIn(String text) {
    Set<String> out = new LinkedHashSet<>();
    Matcher m = REF_TOKEN.matcher(text);
    while (m.find()) {
      out.add(m.group(1));
    }
    return out;
  }

  /**
   * Refuses a {@code {{ref:...}}} that names nothing in the project, in a tool (its settings and its source)
   * or in an app's files. The deploy API refuses these too, but for an app only partway through the deploy.
   */
  private static void checkReferences(ObjectNode manifest, Map<String, byte[]> contents, List<String> problems) {
    Set<String> known = new HashSet<>();
    REFERABLE_KINDS.forEach(kind -> manifest.path("resources").path(kind).forEach(r -> known.add(r.path("logicalId").asText())));
    manifest.path("apps").forEach(a -> known.add(a.path("logicalId").asText()));
    for (JsonNode tool : manifest.path("resources").path("tools")) {
      String where = "Tool \"" + tool.path("logicalId").asText() + "\"";
      checkReferences(where, tool.toString(), known, problems);
      checkReferences(where, textOf(contents, tool.path("source").path("hash").asText()), known, problems);
    }
    for (JsonNode app : manifest.path("apps")) {
      for (JsonNode f : app.path("files")) {
        String where = "App \"" + app.path("logicalId").asText() + "\", file " + f.path("path").asText() + ",";
        checkReferences(where, textOf(contents, f.path("hash").asText()), known, problems);
      }
    }
  }

  /**
   * An app's grants name project resources of the right kind, and don't sit on a {@code COMPANY_MEMBERS} app
   * (it acts as each viewer, so grants don't apply).
   */
  static void checkAppGrants(ObjectNode manifest, List<String> problems) {
    for (JsonNode app : manifest.path("apps")) {
      JsonNode grants = app.get("grants");
      if (grants == null || grants.isNull()) {
        continue;
      }
      String where = "App \"" + app.path("logicalId").asText() + "\"";
      if ("COMPANY_MEMBERS".equalsIgnoreCase(app.path("auth").path("mode").asText())) {
        problems.add(where + " has grants, but its auth mode is COMPANY_MEMBERS: it acts as each viewer, so grants"
            + " don't apply. Remove the grants or change the auth mode.");
      }
      for (String[] kind : new String[][] {{"tools", "tool"}, {"agents", "agent"}, {"managers", "manager"}}) {
        Set<String> known = idsOf(manifest.path("resources").path(kind[0]));
        for (JsonNode id : grants.path(kind[0])) {
          if (!known.contains(id.asText())) {
            problems.add(where + " grants " + kind[1] + " \"" + id.asText() + "\", which is not a project " + kind[1] + ".");
          }
        }
      }
      Set<String> tables = idsOf(manifest.path("resources").path("tables"));
      for (JsonNode t : grants.path("tables")) {
        String id = t.path("table").asText();
        if (!tables.contains(id)) {
          problems.add(where + " grants table \"" + id + "\", which is not a project table.");
        }
        if (t.path("operations").isEmpty()) {
          problems.add(where + " grants table \"" + id + "\" with no operations: name READ, WRITE or DELETE.");
        }
      }
    }
  }

  private static Set<String> idsOf(JsonNode list) {
    Set<String> ids = new HashSet<>();
    list.forEach(r -> ids.add(r.path("logicalId").asText()));
    return ids;
  }

  private static void checkReferences(String where, String text, Set<String> known, List<String> problems) {
    for (String name : referencesIn(text)) {
      if (!known.contains(name)) {
        problems.add(where + " names {{ref:" + name + "}}, which is not a project table, tool, agent, external agent, "
            + "manager, schedule, webhook, MCP server, work queue or app.");
      }
    }
  }

  /** Latin-1: the tokens are ASCII, and an app's binary files must not fail to decode. */
  private static String textOf(Map<String, byte[]> contents, String hash) {
    byte[] bytes = contents.get(hash);
    return bytes == null ? "" : new String(bytes, StandardCharsets.ISO_8859_1);
  }

  private static void addFile(
      Map<String, ObjectNode> entries, Map<String, byte[]> contents, String path, String hash, byte[] bytes) {
    ObjectNode f = Json.newMapper().createObjectNode();
    f.put("path", path);
    f.put("hash", hash);
    f.put("size", bytes.length);
    entries.put(path, f);
    contents.put(hash, bytes);
  }

  /** {@code sha256:<hex>} of the bytes. */
  public static String hash(byte[] bytes) {
    try {
      return "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Shorthands a hand-written {@code autessa.yaml} may use, written out in the Manifest v2 shape: a tool's or
   * type's {@code source: tools/x.as} becomes {@code source: {path}}, and a {@code variables} list of {@code {name,
   * default, ...}} becomes the map of name to {@code {description, defaultValue, required}}.
   */
  static void shorthand(ObjectNode manifest) {
    for (String list : new String[] {"/resources/tools", "/resources/types", "/resources/content"}) {
      for (JsonNode n : manifest.at(list)) {
        if (n instanceof ObjectNode r && r.path("source").isTextual()) {
          String path = r.get("source").asText();
          r.putObject("source").put("path", path);
        }
      }
    }
    if (manifest.get("variables") instanceof ArrayNode list) {
      ObjectNode map = manifest.objectNode();
      for (JsonNode v : list) {
        ObjectNode e = map.putObject(v.path("name").asText());
        if (v.hasNonNull("description")) {
          e.set("description", v.get("description"));
        }
        JsonNode def = v.hasNonNull("defaultValue") ? v.get("defaultValue") : v.get("default");
        if (def != null && !def.isNull()) {
          e.put("defaultValue", def.asText());
        }
        if (v.hasNonNull("required")) {
          e.set("required", v.get("required"));
        }
      }
      manifest.set("variables", map);
    }
  }

  /** The files of an app folder, in path order, without node_modules, .git or build output. */
  static List<Path> appFiles(Path dir) {
    List<Path> paths = new ArrayList<>();
    try (Stream<Path> walk = Files.walk(dir)) {
      walk.filter(Files::isRegularFile)
          .filter(p -> {
            Path rel = dir.relativize(p);
            for (Path part : rel) {
              String s = part.toString();
              if (s.equals("node_modules") || s.equals(".git") || s.equals(OUT_DIR)) {
                return false;
              }
            }
            return true;
          })
          .forEach(paths::add);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    paths.sort(Comparator.comparing(p -> dir.relativize(p).toString().replace('\\', '/')));
    return paths;
  }

  private static byte[] read(Path p) {
    try {
      return Files.readAllBytes(p);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + p, e);
    }
  }

  private static void deleteTree(Path p) throws IOException {
    if (!Files.exists(p)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(p)) {
      for (Path x : walk.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(x);
      }
    }
  }
}
