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
import com.autessa.cdk.deploy.DeployRefusedException;
import org.apache.maven.plugins.annotations.Execute;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.plugins.annotations.ResolutionScope;

/**
 * Runs {@code tests/*.test.yaml} against a fake Autessa, with no account. Usage: {@code mvn autessa-cdk:test}.
 * With {@code -Dautessa.beforeDeploy=true}, runs the offline deploy checks instead.
 */
@Mojo(name = "test", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class TestMojo extends AbstractAutessaMojo {

  /** Run the offline deploy checks instead of the test cases. */
  @Parameter(property = "autessa.beforeDeploy", defaultValue = "false")
  boolean beforeDeploy;

  /** Only cases whose name contains this. */
  @Parameter(property = "autessa.only")
  String only;

  /** The company's tool limit. Default 200. */
  @Parameter(property = "autessa.maxTools")
  Integer maxTools;

  @Override
  protected void run(AutessaCommands commands) {
    if (beforeDeploy) {
      var r = commands.beforeDeploy(stage, maxTools);
      getLog().info(r.report());
      if (!r.ok()) {
        throw new DeployRefusedException(DeployRefusedException.Reason.CHECKS, String.valueOf(stage), r.errors().size(),
            "Found " + r.errors().size() + " problem(s), listed above.");
      }
      return;
    }
    if (!commands.test(stage, only).passed()) {
      throw new IllegalStateException("Some test cases failed, listed above.");
    }
  }
}
