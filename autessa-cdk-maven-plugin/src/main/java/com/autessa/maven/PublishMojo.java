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

/**
 * Publishes what a stage has deployed to the Marketplace, as the listing in {@code autessa.listing.yaml} (created the
 * first time, then a new version each time). Needs the stage's deploy key with the "Publish to Marketplace"
 * permission. Usage: {@code mvn autessa-cdk:publish -Dautessa.stage=prod [-Dautessa.listingVersion=1.2.0]
 * [-Dautessa.changelog=...] [-Dautessa.release=draft|company|review] [-Dautessa.notes=...]}
 */
@Mojo(name = "publish", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class PublishMojo extends AbstractAutessaMojo {

  /** The version, e.g. 1.2.0 (default 1.0.0, then the next patch); one the listing already has changes nothing. */
  @Parameter(property = "autessa.listingVersion")
  String listingVersion;

  /** What changed in this version. */
  @Parameter(property = "autessa.changelog")
  String changelog;

  /**
   * {@code draft} (default, private to your company's listing editors), {@code company} (shown to your company) or
   * {@code review} (submitted; public listings wait for Autessa's review).
   */
  @Parameter(property = "autessa.release")
  String release;

  /** With {@code release=review}: notes for the reviewers. */
  @Parameter(property = "autessa.notes")
  String notes;

  @Override
  protected void run(AutessaCommands commands) {
    commands.publish(stage, listingVersion, changelog, release, notes);
  }
}
