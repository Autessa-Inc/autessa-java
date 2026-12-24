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
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;

/**
 * Removes the whole project from a stage: previews it, prints each step (marking the ones that delete data {@code DELETES
 * DATA}), asks you to type the project's name, then removes it and follows the removal. Usage: {@code mvn
 * autessa-cdk:remove -Dautessa.stage=dev}; in a pipeline add {@code -Dautessa.confirm=<project name>} instead of typing it.
 */
@Mojo(name = "remove", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class RemoveMojo extends AbstractAutessaMojo {

  /** The project's name, for pipelines: no prompt. */
  @Parameter(property = "autessa.confirm")
  String confirm;

  /** Also revoke the company's deploy keys that deploy only this project. */
  @Parameter(property = "autessa.revokeDeployKeys", defaultValue = "false")
  boolean revokeDeployKeys;

  /** Follow the removal until it finishes. */
  @Parameter(property = "autessa.wait", defaultValue = "true")
  boolean waitForResult = true;

  /** For tests: where the typed name comes from. */
  Supplier<Reader> input = () -> new InputStreamReader(System.in, StandardCharsets.UTF_8);

  @Override
  protected void run(AutessaCommands commands) {
    if (stage == null || stage.isBlank()) {
      throw new IllegalStateException("Name the stage to remove the project from: -Dautessa.stage=<stage>.");
    }
    commands.remove(stage, confirm, revokeDeployKeys, waitForResult, new BufferedReader(input.get()));
  }
}
