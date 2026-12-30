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

package com.autessa.cdk.scaffold;

import com.autessa.core.Version;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Writes a new, working project: {@code mvn autessa-cdk:init -Dautessa.template=agent -Dautessa.name=<name>} or
 * {@code gradle autessaInit -Pautessa.template=agent -Pautessa.name=<name>}.
 *
 * <p>The {@code agent} template writes the project class with one {@code Agent}, with its firewall config, and one
 * {@code Tool} ({@code tools/lookup.as}); {@code autessa.stages.yaml} with a {@code dev} stage;
 * {@code tests/agent.test.yaml}, which stubs the model so it runs offline; and a README. It refuses to
 * overwrite files that are already there.
 */
public final class Scaffold {

  /** The templates {@link #init} knows. */
  public static final List<String> TEMPLATES = List.of("agent");

  private static final Pattern NAME = Pattern.compile("^[a-z][a-z0-9-]{0,62}$");
  private static final String RESOURCES = "/com/autessa/cdk/scaffold/";

  /** The build tool the new project uses. */
  public enum BuildTool {
    MAVEN,
    GRADLE
  }

  private Scaffold() {}

  /**
   * Writes the template into {@code dir}.
   *
   * @param name lowercase letters, digits and dashes, such as {@code order-helper}
   * @return the files written, relative to {@code dir}
   * @throws IllegalArgumentException for an unknown template or a bad name
   * @throws IllegalStateException when any of the files already exists (nothing is written)
   */
  public static List<Path> init(Path dir, String template, String name, BuildTool buildTool) {
    String t = template == null || template.isBlank() ? "agent" : template.strip().toLowerCase(Locale.ROOT);
    if (!TEMPLATES.contains(t)) {
      throw new IllegalArgumentException("Unknown template '" + template + "'. Pick one of " + TEMPLATES + ".");
    }
    if (name == null || !NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "Name the project with lowercase letters, digits and dashes, starting with a letter (like order-helper). Got: "
              + name);
    }
    String pascal = pascal(name);
    String pkg = "com.example." + name.replace("-", "");
    String projectClass = pascal + "Project";
    boolean maven = buildTool != BuildTool.GRADLE;
    Map<String, String> vars = new LinkedHashMap<>();
    vars.put("__PACKAGE_PATH__", pkg.replace('.', '/'));
    vars.put("__PACKAGE__", pkg);
    vars.put("__CLASS__", projectClass);
    vars.put("__AGENT__", pascal);
    vars.put("__NAME__", name);
    vars.put("__VERSION__", Version.get());
    for (String cmd : new String[] {"test", "chat", "diff", "deploy"}) {
      vars.put("__CMD_" + cmd.toUpperCase(Locale.ROOT) + "__",
          maven ? "mvn autessa-cdk:" + cmd : "gradle autessa" + Character.toUpperCase(cmd.charAt(0)) + cmd.substring(1));
    }
    vars.put("__CHAT_AGENT__", maven ? "-Dautessa.agent=" + pascal : "-Pautessa.agent=" + pascal);
    vars.put("__STUB_FLAG__", maven ? "-Dautessa.models=stub" : "-Pautessa.models=stub");
    vars.put("__STAGE_FLAG__", maven ? "-Dautessa.stage=dev" : "-Pautessa.stage=dev");

    Map<String, String> files = new LinkedHashMap<>();
    files.put("src/main/java/" + pkg.replace('.', '/') + "/" + projectClass + ".java", "Project.java.tmpl");
    files.put("src/main/resources/META-INF/services/com.autessa.cdk.AutessaProject", null);
    files.put("tools/lookup.as", "lookup.as.tmpl");
    files.put("autessa.stages.yaml", "autessa.stages.yaml.tmpl");
    files.put("tests/agent.test.yaml", "agent.test.yaml.tmpl");
    files.put("README.md", "README.md.tmpl");
    files.put(".gitignore", null);
    if (maven) {
      files.put("pom.xml", "pom.xml.tmpl");
    } else {
      files.put("build.gradle.kts", "build.gradle.kts.tmpl");
      files.put("settings.gradle.kts", "settings.gradle.kts.tmpl");
    }

    List<String> existing = new ArrayList<>();
    for (String rel : files.keySet()) {
      if (Files.exists(dir.resolve(rel))) {
        existing.add(rel);
      }
    }
    if (!existing.isEmpty()) {
      throw new IllegalStateException(
          "Not overwriting files that are already in " + dir + ": " + String.join(", ", existing)
              + ". Pick an empty folder or another name.");
    }

    List<Path> written = new ArrayList<>();
    try {
      for (Map.Entry<String, String> f : files.entrySet()) {
        String text;
        if (f.getKey().startsWith("src/main/resources/META-INF/services/")) {
          text = pkg + "." + projectClass + "\n";
        } else if (f.getKey().equals(".gitignore")) {
          text = ".autessa/\n" + (maven ? "target/\n" : "build/\n.gradle/\n") + ".env.test\n";
        } else {
          text = fill(read(t, f.getValue()), vars);
        }
        Path out = dir.resolve(f.getKey());
        Files.createDirectories(out.getParent());
        Files.writeString(out, text, StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW);
        written.add(Path.of(f.getKey()));
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return written;
  }

  /** {@code order-helper} becomes {@code OrderHelper}. */
  static String pascal(String name) {
    StringBuilder b = new StringBuilder();
    for (String part : name.split("-")) {
      if (!part.isEmpty()) {
        b.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
      }
    }
    return b.toString();
  }

  private static String fill(String text, Map<String, String> vars) {
    String out = text;
    for (Map.Entry<String, String> v : vars.entrySet()) {
      out = out.replace(v.getKey(), v.getValue());
    }
    return out;
  }

  private static String read(String template, String file) {
    try (InputStream in = Scaffold.class.getResourceAsStream(RESOURCES + template + "/" + file)) {
      if (in == null) {
        throw new IllegalStateException("The " + template + " template is missing " + file + " in this build.");
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
