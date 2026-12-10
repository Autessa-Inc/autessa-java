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

package com.autessa.maven;

import com.autessa.cdk.scaffold.Scaffold;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Writes a new, working project into a new folder named after it. Usage: {@code mvn
 * com.autessa:autessa-cdk-maven-plugin:init -Dautessa.template=agent -Dautessa.name=order-helper} (or {@code mvn
 * autessa-cdk:init ...} once the plugin group is known to Maven). It refuses to overwrite files.
 */
@Mojo(name = "init", requiresProject = false, threadSafe = true)
public class InitMojo extends AbstractMojo {

  /** The template: {@code agent}. */
  @Parameter(property = "autessa.template", defaultValue = "agent")
  String template;

  /** The project's name: lowercase letters, digits and dashes. */
  @Parameter(property = "autessa.name", required = true)
  String name;

  /** Where to write it. Default: a new folder named after the project, in the current folder. */
  @Parameter(property = "autessa.dir")
  File dir;

  /** For tests: the folder that holds the new project's folder. */
  Path baseDir = Path.of(System.getProperty("user.dir"));

  @Override
  public void execute() throws MojoFailureException {
    Path target = dir != null ? dir.toPath() : baseDir.resolve(name == null ? "" : name);
    try {
      List<Path> written = Scaffold.init(target, template, name, Scaffold.BuildTool.MAVEN);
      getLog().info("Wrote " + written.size() + " files to " + target + ":");
      written.forEach(p -> getLog().info("  " + p.toString().replace('\\', '/')));
      getLog().info("Next: cd " + target.getFileName() + ", then mvn autessa-cdk:test. The README has the rest.");
    } catch (RuntimeException e) {
      throw new MojoFailureException(e.getMessage(), e);
    }
  }
}
