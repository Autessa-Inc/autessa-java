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

/** Shows what a deploy would change, and marks changes that widen access with WIDENS. Usage: {@code mvn autessa-cdk:diff -Dautessa.stage=dev} */
@Mojo(name = "diff", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class DiffMojo extends AbstractAutessaMojo {

  /** Include deletes for resources removed from the project. */
  @Parameter(property = "autessa.prune", defaultValue = "false")
  boolean prune;

  /** Fail the build when any change widens access (for CI). */
  @Parameter(property = "autessa.failOnWiden", defaultValue = "false")
  boolean failOnWiden;

  @Override
  protected void run(AutessaCommands commands) {
    commands.diff(stage, prune, failOnWiden);
  }
}
