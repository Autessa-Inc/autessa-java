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

package com.autessa.gradle;

import java.util.Map;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.SourceSetContainer;

/**
 * The Autessa CDK for Gradle. {@code plugins { id("com.autessa.cdk") }} adds these tasks (group "autessa"):
 *
 * <ul>
 *   <li>{@code autessaBuild}: write {@code .autessa/manifest.json}
 *   <li>{@code autessaDiff -Pautessa.stage=dev}: show what a deploy would change (WIDENS marks wider access)
 *   <li>{@code autessaDeploy -Pautessa.stage=dev}
 *   <li>{@code autessaPull -Pautessa.stage=dev}
 *   <li>{@code autessaRollback -Pautessa.stage=prod [-Pautessa.to=<deploymentId>]}
 *   <li>{@code autessaRemove -Pautessa.stage=dev [-Pautessa.confirm=<project name>] [-Pautessa.revokeDeployKeys]}
 *   <li>{@code autessaDeployments -Pautessa.stage=prod}
 *   <li>{@code autessaPublish -Pautessa.stage=prod [-Pautessa.listingVersion=1.2.0] [-Pautessa.release=review]}
 *   <li>{@code autessaTest [-Pautessa.beforeDeploy]}, {@code autessaDev}
 *   <li>{@code autessaChat -Pautessa.agent=Assistant [-Pautessa.models=stub]}
 *   <li>{@code autessaInit -Pautessa.template=agent -Pautessa.name=order-helper}
 * </ul>
 *
 * <p>Options: {@code -Pautessa.prune}, {@code -Pautessa.failOnWiden}, {@code -Pautessa.allowWiden}, {@code -Pautessa.allowPurchase}, {@code -Pautessa.adopt},
 * {@code -Pautessa.allowDestructive}, {@code -Pautessa.wait=false},
 * {@code -Pautessa.force}, {@code -Pautessa.resources=a,b}, {@code -Pautessa.limit=20}, {@code -Pautessa.listingVersion},
 * {@code -Pautessa.changelog}, {@code -Pautessa.release}, {@code -Pautessa.notes}, {@code -Pautessa.confirm},
 * {@code -Pautessa.revokeDeployKeys}.
 */
public class AutessaPlugin implements Plugin<Project> {

  public static final Map<String, String> TASKS =
      Map.ofEntries(
          Map.entry("build", "Writes .autessa/manifest.json and .autessa/files/ from your project."),
          Map.entry("diff", "Shows what deploying to -Pautessa.stage would change. WIDENS marks wider access."),
          Map.entry("deploy", "Deploys the project to -Pautessa.stage (every tenant of a fanout)."),
          Map.entry("pull", "Exports -Pautessa.stage's tenant into autessa.yaml and source files."),
          Map.entry("rollback", "Rolls -Pautessa.stage back to its last good deployment (or -Pautessa.to)."),
          Map.entry("remove", "Removes the whole project from -Pautessa.stage: previews it, prints each step (DELETES DATA on the ones that delete data), then asks you to type the project's name (-Pautessa.confirm=<project name> in pipelines). -Pautessa.revokeDeployKeys also revokes the company's deploy keys that deploy only this project."),
          Map.entry("deployments", "Lists recent deployments for -Pautessa.stage."),
          Map.entry("test", "Runs tests/*.test.yaml against a fake Autessa, with no account. -Pautessa.beforeDeploy runs the offline deploy checks."),
          Map.entry("dev", "Serves the project's apps locally against a fake Autessa, with sample data."),
          Map.entry("chat", "Chats with -Pautessa.agent on your machine: Autessa answers as it would the deployed agent and its tools run on a fake Autessa (-Pautessa.models=stub for stubbed replies). With -Pautessa.stage, chats with it in that stage's tenant (with the stage's deploy key)."),
          Map.entry("init", "Writes a new project from -Pautessa.template=agent, named -Pautessa.name. Refuses to overwrite files."),
          Map.entry("publish", "Publishes what -Pautessa.stage has deployed to the Marketplace, as the listing in autessa.listing.yaml (created the first time, then a new version each time). Needs the stage's deploy key with \"Publish to Marketplace\". -Pautessa.listingVersion, -Pautessa.changelog, -Pautessa.release=draft|company|review, -Pautessa.notes."));

  @Override
  public void apply(Project project) {
    AutessaExtension ext = project.getExtensions().create("autessa", AutessaExtension.class);
    for (Map.Entry<String, String> e : TASKS.entrySet()) {
      String command = e.getKey();
      String name = "autessa" + Character.toUpperCase(command.charAt(0)) + command.substring(1);
      project.getTasks().register(name, AutessaTask.class, t -> {
        t.setGroup("autessa");
        t.setDescription(e.getValue());
        t.getCommand().set(command);
        t.getStage().set(prop(project, "autessa.stage").orElse(ext.getStage()));
        t.getProjectClass().set(prop(project, "autessa.projectClass").orElse(ext.getProjectClass()));
        t.getProjectDir().set(project.getLayout().getProjectDirectory());
        t.getStagesFile().set(ext.getStagesFile());
        t.getBaseUrl().set(prop(project, "autessa.baseUrl").orElse(ext.getBaseUrl()));
        t.getPrune().set(flag(project, "autessa.prune", false));
        t.getFailOnWidens().set(flag(project, "autessa.failOnWiden", false));
        t.getAllowWiden().set(flag(project, "autessa.allowWiden", false));
        t.getAllowPurchase().set(flag(project, "autessa.allowPurchase", false));
        t.getAdopt().set(flag(project, "autessa.adopt", false));
        t.getAllowDestructive().set(flag(project, "autessa.allowDestructive", false));
        t.getWaitForResult().set(flag(project, "autessa.wait", true));
        t.getForce().set(flag(project, "autessa.force", false));
        t.getBeforeDeploy().set(flag(project, "autessa.beforeDeploy", false));
        t.getSkipChecks().set(flag(project, "autessa.skipChecks", false));
        t.getOnly().set(prop(project, "autessa.only"));
        t.getPort().set(prop(project, "autessa.port").map(Integer::parseInt).orElse(5400));
        t.getResources().set(prop(project, "autessa.resources"));
        t.getTo().set(prop(project, "autessa.to"));
        t.getLimit().set(prop(project, "autessa.limit").map(Integer::parseInt).orElse(20));
        t.getTemplate().set(prop(project, "autessa.template").orElse("agent"));
        t.getProjectName().set(prop(project, "autessa.name"));
        t.getTargetDir().set(prop(project, "autessa.dir"));
        t.getAgent().set(prop(project, "autessa.agent"));
        t.getModels().set(prop(project, "autessa.models").orElse("autessa"));
        t.getAsUser().set(prop(project, "autessa.asUser"));
        t.getListingVersion().set(prop(project, "autessa.listingVersion"));
        t.getChangelog().set(prop(project, "autessa.changelog"));
        t.getRelease().set(prop(project, "autessa.release"));
        t.getNotes().set(prop(project, "autessa.notes"));
        t.getConfirm().set(prop(project, "autessa.confirm"));
        t.getRevokeDeployKeys().set(flag(project, "autessa.revokeDeployKeys", false));
      });
    }
    // With the java plugin, load the project class from the main source set and compile first.
    project.getPlugins().withType(JavaPlugin.class, jp -> {
      SourceSetContainer sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
      project.getTasks().withType(AutessaTask.class).configureEach(t -> {
        t.getProjectClasspath().from(sourceSets.getByName("main").getRuntimeClasspath());
        t.dependsOn(JavaPlugin.CLASSES_TASK_NAME);
      });
    });
  }

  private static Provider<String> prop(Project project, String name) {
    return project.getProviders().gradleProperty(name);
  }

  private static Provider<Boolean> flag(Project project, String name, boolean dflt) {
    return project.getProviders().gradleProperty(name).map(v -> v.isBlank() || Boolean.parseBoolean(v)).orElse(dflt);
  }
}
