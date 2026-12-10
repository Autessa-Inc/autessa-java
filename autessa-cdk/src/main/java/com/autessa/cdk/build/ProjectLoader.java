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
import com.autessa.cdk.AutessaProject;
import com.autessa.cdk.Project;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.ServiceLoader;

/**
 * Finds your project definition, in this order:
 *
 * <ol>
 *   <li>the class you name ({@code -Dautessa.projectClass=com.example.SupportDesk})
 *   <li>an {@link AutessaProject} listed in {@code META-INF/services/com.autessa.cdk.AutessaProject}
 *   <li>{@code autessa.yaml} (or {@code .yml} / {@code .json}) in the project folder, in Manifest v2 shape
 * </ol>
 */
public final class ProjectLoader {

  public static final String[] FILES = {"autessa.yaml", "autessa.yml", "autessa.json"};

  private ProjectLoader() {}

  public static ObjectNode load(Path projectDir, String projectClass, ClassLoader classLoader) {
    ClassLoader cl = classLoader != null ? classLoader : Thread.currentThread().getContextClassLoader();
    if (projectClass != null && !projectClass.isBlank()) {
      return fromClass(projectClass.trim(), cl);
    }
    Iterator<AutessaProject> found = ServiceLoader.load(AutessaProject.class, cl).iterator();
    if (found.hasNext()) {
      AutessaProject p = found.next();
      if (found.hasNext()) {
        throw new IllegalStateException(
            "More than one AutessaProject is listed in META-INF/services. Pick one with autessa.projectClass.");
      }
      return define(p);
    }
    for (String name : FILES) {
      Path f = projectDir.resolve(name);
      if (Files.isRegularFile(f)) {
        return fromFile(f);
      }
    }
    throw new IllegalStateException(
        "No Autessa project found. Either set autessa.projectClass to a class that implements"
            + " com.autessa.cdk.AutessaProject, list one in META-INF/services/com.autessa.cdk.AutessaProject,"
            + " or add autessa.yaml to " + projectDir);
  }

  /** Reads a manifest-shaped {@code autessa.yaml} / {@code .json}. */
  public static ObjectNode fromFile(Path file) {
    ObjectMapper m = file.toString().endsWith(".json") ? Json.newMapper() : new ObjectMapper(new YAMLFactory());
    try {
      JsonNode n = m.readTree(file.toFile());
      if (!(n instanceof ObjectNode o)) {
        throw new IllegalStateException(file + " must be a mapping (resources:, permissions:, ...)");
      }
      return o;
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + file + ": " + e.getMessage(), e);
    }
  }

  private static ObjectNode fromClass(String name, ClassLoader cl) {
    try {
      Class<?> c = Class.forName(name, true, cl);
      if (!AutessaProject.class.isAssignableFrom(c)) {
        throw new IllegalStateException(name + " does not implement com.autessa.cdk.AutessaProject");
      }
      return define((AutessaProject) c.getDeclaredConstructor().newInstance());
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("Project class " + name + " was not found. Did the project compile?", e);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Could not create " + name + ": it needs a public no-argument constructor", e);
    }
  }

  private static ObjectNode define(AutessaProject p) {
    Project project = p.define();
    if (project == null) {
      throw new IllegalStateException(p.getClass().getName() + ".define() returned null");
    }
    return project.toManifest();
  }
}
