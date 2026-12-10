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
import java.util.List;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;

/** Serves the project's apps locally against a fake Autessa, with sample data. Usage: {@code mvn autessa-cdk:dev} */
@Mojo(name = "dev", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class DevMojo extends AbstractAutessaMojo {

  /** The first app's port. Each further app takes the next one. */
  @Parameter(property = "autessa.port", defaultValue = "5400")
  int port = 5400;

  /** Comma list of app logicalIds. Default all. */
  @Parameter(property = "autessa.apps")
  String apps;

  /** Serve what is already built. */
  @Parameter(property = "autessa.skipBuild", defaultValue = "false")
  boolean skipBuild;

  @Override
  protected void run(AutessaCommands commands) {
    commands.dev(stage, port, apps == null ? List.of() : List.of(apps.split(",")), skipBuild);
  }
}
