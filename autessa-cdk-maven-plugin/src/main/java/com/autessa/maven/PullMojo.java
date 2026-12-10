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

import com.autessa.cdk.deploy.AutessaCommands;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;

/** Exports a stage's tenant into autessa.yaml plus tool, type and app sources. Usage: {@code mvn autessa-cdk:pull -Dautessa.stage=dev} */
@Mojo(name = "pull", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class PullMojo extends AbstractAutessaMojo {

  /** Comma-separated logical ids to pull (default: everything). */
  @Parameter(property = "autessa.resources")
  String resources;

  /** Overwrite files that already exist. */
  @Parameter(property = "autessa.force", defaultValue = "false")
  boolean force;

  @Override
  protected void run(AutessaCommands commands) {
    commands.pull(stage, resources == null || resources.isBlank() ? null : java.util.Arrays.asList(resources.split("\s*,\s*")), force);
  }
}
