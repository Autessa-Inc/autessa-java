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

/** Deploys the project to a stage (every tenant of a fanout). Usage: {@code mvn autessa-cdk:deploy -Dautessa.stage=dev} */
@Mojo(name = "deploy", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class DeployMojo extends AbstractAutessaMojo {

  /** Also delete resources that were removed from the project. */
  @Parameter(property = "autessa.prune", defaultValue = "false")
  boolean prune;

  /** Wait for each deployment to finish (and fail the build when one fails). */
  @Parameter(property = "autessa.wait", defaultValue = "true")
  boolean waitForResult = true;

  /** Deploy even when a change widens access ({@code -Dautessa.allowWiden=true}). Without it, deploy refuses. */
  @Parameter(property = "autessa.allowWiden", defaultValue = "false")
  boolean allowWiden;

  /**
   * Deploy even when a change costs money, such as buying a phone number (marked {@code WILL PURCHASE};
   * {@code -Dautessa.allowPurchase=true}). Without it, deploy refuses. The stage must also set {@code
   * allowPhonePurchase: true}.
   */
  @Parameter(property = "autessa.allowPurchase", defaultValue = "false")
  boolean allowPurchase;

  /**
   * Take over resources already in the tenant under the project's names (marked {@code ADOPT}; {@code
   * -Dautessa.adopt=true}). The project's version replaces them. Without it, deploy refuses.
   */
  @Parameter(property = "autessa.adopt", defaultValue = "false")
  boolean adopt;

  /**
   * Delete the columns the project dropped, with their data (marked {@code DELETES DATA}; {@code
   * -Dautessa.allowDestructive=true}). Without it, deploy refuses.
   */
  @Parameter(property = "autessa.allowDestructive", defaultValue = "false")
  boolean allowDestructive;

  @Override
  protected void run(AutessaCommands commands) {
    commands.deploy(stage, prune, waitForResult, allowWiden, allowPurchase, adopt, allowDestructive);
  }
}
