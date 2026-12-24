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

import com.autessa.cdk.deploy.AutessaCommands;
import java.io.File;
import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;

/** One Autessa command. The plugin registers one task per command. */
public abstract class AutessaTask extends DefaultTask {

  /** build, diff, deploy, pull, rollback, remove, deployments, publish, test, dev, chat or init. */
  @Input
  public abstract Property<String> getCommand();

  @Input
  @Optional
  public abstract Property<String> getStage();

  @Input
  @Optional
  public abstract Property<String> getProjectClass();

  @Internal
  public abstract DirectoryProperty getProjectDir();

  @Internal
  public abstract RegularFileProperty getStagesFile();

  @Input
  @Optional
  public abstract Property<String> getBaseUrl();

  @Input
  public abstract Property<Boolean> getPrune();

  @Input
  public abstract Property<Boolean> getFailOnWidens();

  @Input
  public abstract Property<Boolean> getAllowWiden();

  /** Deploy changes that cost money (WILL PURCHASE, such as buying a phone number): {@code -Pautessa.allowPurchase=true}. */
  @Input
  public abstract Property<Boolean> getAllowPurchase();

  /** Take over resources already in the tenant under the project's names (ADOPT): {@code -Pautessa.adopt=true}. */
  @Input
  public abstract Property<Boolean> getAdopt();

  /** Delete the columns the project dropped, with their data (DELETES DATA): {@code -Pautessa.allowDestructive=true}. */
  @Input
  public abstract Property<Boolean> getAllowDestructive();

  @Input
  public abstract Property<Boolean> getWaitForResult();

  @Input
  public abstract Property<Boolean> getForce();

  @Input
  @Optional
  public abstract Property<String> getResources();

  @Input
  @Optional
  public abstract Property<String> getTo();

  @Input
  public abstract Property<Integer> getLimit();

  /** test: run the offline deploy checks instead of the test cases ({@code -Pautessa.beforeDeploy}). */
  @Input
  public abstract Property<Boolean> getBeforeDeploy();

  /** deploy: don't run the offline checks first ({@code -Pautessa.skipChecks}). */
  @Input
  public abstract Property<Boolean> getSkipChecks();

  /** test: only cases whose name contains this ({@code -Pautessa.only=...}). */
  @Input
  @Optional
  public abstract Property<String> getOnly();

  /** dev: the first app's port ({@code -Pautessa.port=5400}). */
  @Input
  public abstract Property<Integer> getPort();

  /** init: the template ({@code -Pautessa.template=agent}). */
  @Input
  @Optional
  public abstract Property<String> getTemplate();

  /** init: the new project's name ({@code -Pautessa.name=order-helper}). */
  @Input
  @Optional
  public abstract Property<String> getProjectName();

  /** init: where to write it ({@code -Pautessa.dir=...}); default a new folder named after it. */
  @Input
  @Optional
  public abstract Property<String> getTargetDir();

  /** chat: the agent's logicalId ({@code -Pautessa.agent=Assistant}). */
  @Input
  @Optional
  public abstract Property<String> getAgent();

  /** chat: {@code autessa} (Autessa's models, the default) or {@code stub} ({@code -Pautessa.models=stub}). */
  @Input
  @Optional
  public abstract Property<String> getModels();

  /** chat: the signed-in app user's email the agent sees ({@code -Pautessa.asUser=...}). */
  @Input
  @Optional
  public abstract Property<String> getAsUser();

  /** publish: the version, e.g. 1.2.0 ({@code -Pautessa.listingVersion}); default 1.0.0, then the next patch. */
  @Input
  @Optional
  public abstract Property<String> getListingVersion();

  /** publish: what changed in this version ({@code -Pautessa.changelog}). */
  @Input
  @Optional
  public abstract Property<String> getChangelog();

  /** publish: {@code draft} (default), {@code company} or {@code review} ({@code -Pautessa.release}). */
  @Input
  @Optional
  public abstract Property<String> getRelease();

  /** publish with release review: notes for the reviewers ({@code -Pautessa.notes}). */
  @Input
  @Optional
  public abstract Property<String> getNotes();

  /** remove: the project's name, so it doesn't ask ({@code -Pautessa.confirm=...}). */
  @Input
  @Optional
  public abstract Property<String> getConfirm();

  /** remove: also revoke the company's deploy keys that deploy only this project ({@code -Pautessa.revokeDeployKeys}). */
  @Input
  public abstract Property<Boolean> getRevokeDeployKeys();

  /** Your compiled classes and dependencies, to load the project class from. */
  @Classpath
  public abstract ConfigurableFileCollection getProjectClasspath();

  /** Extra environment variables (tests); real ones are read from the process. */
  @Internal
  public abstract MapProperty<String, String> getExtraEnvironment();

  public AutessaTask() {
    getOutputs().upToDateWhen(t -> false);
  }

  @TaskAction
  public void run() {
    if ("init".equals(getCommand().get())) {
      init();
      return;
    }
    Map<String, String> extra = getExtraEnvironment().getOrElse(Map.of());
    List<URL> urls = new ArrayList<>();
    for (File f : getProjectClasspath().getFiles()) {
      try {
        urls.add(f.toURI().toURL());
      } catch (MalformedURLException e) {
        throw new GradleException("Bad classpath entry " + f, e);
      }
    }
    ClassLoader previous = Thread.currentThread().getContextClassLoader();
    try (URLClassLoader cl = new URLClassLoader(urls.toArray(new URL[0]), getClass().getClassLoader())) {
      Thread.currentThread().setContextClassLoader(cl);
      AutessaCommands cmd =
          AutessaCommands.builder()
              .projectDir(getProjectDir().get().getAsFile().toPath())
              .projectClass(getProjectClass().getOrNull())
              .classLoader(cl)
              .stagesFile(getStagesFile().isPresent() ? getStagesFile().get().getAsFile().toPath() : null)
              .baseUrl(getBaseUrl().getOrNull())
              .environment(name -> extra.containsKey(name) ? extra.get(name) : System.getenv(name))
              .output(text -> getLogger().lifecycle(text))
              .skipChecks(getSkipChecks().get())
              .build();
      String stage = getStage().getOrNull();
      switch (getCommand().get()) {
        case "build" -> cmd.build();
        case "diff" -> cmd.diff(stage, getPrune().get(), getFailOnWidens().get());
        case "deploy" -> cmd.deploy(
            stage, getPrune().get(), getWaitForResult().get(), getAllowWiden().get(), getAllowPurchase().get(),
            getAdopt().get(), getAllowDestructive().get());
        case "pull" -> cmd.pull(stage, resources(), getForce().get());
        case "rollback" -> cmd.rollback(stage, getTo().getOrNull());
        case "remove" -> {
          if (stage == null || stage.isBlank()) {
            throw new GradleException("Name the stage to remove the project from: -Pautessa.stage=<stage>.");
          }
          var in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
          cmd.remove(stage, getConfirm().getOrNull(), getRevokeDeployKeys().get(), getWaitForResult().get(), in);
        }
        case "deployments" -> cmd.deployments(stage, getLimit().get());
        case "publish" -> cmd.publish(
            stage, getListingVersion().getOrNull(), getChangelog().getOrNull(), getRelease().getOrNull(), getNotes().getOrNull());
        case "test" -> {
          if (getBeforeDeploy().get()) {
            var checked = cmd.beforeDeploy(stage, null);
            getLogger().lifecycle(checked.report());
            if (!checked.ok()) {
              throw new GradleException("The offline checks found problems, listed above.");
            }
          } else if (!cmd.test(stage, getOnly().getOrNull()).passed()) {
            throw new GradleException("Some test cases failed, listed above.");
          }
        }
        case "dev" -> cmd.dev(stage, getPort().get(), List.of(), false);
        case "chat" -> {
          var in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, java.nio.charset.StandardCharsets.UTF_8));
          if (stage != null && !stage.isBlank()) {
            cmd.chatDeployed(stage, getAgent().getOrNull(), in);
            return;
          }
          cmd.chat(null, getAgent().getOrNull(), com.autessa.cdk.harness.ChatSession.Models.parse(getModels().getOrNull()),
              getAsUser().getOrNull(), in);
        }
        default -> throw new GradleException("Unknown Autessa command " + getCommand().get());
      }
    } catch (GradleException e) {
      throw e;
    } catch (com.autessa.cdk.deploy.DeployRefusedException e) {
      throw new GradleException(refusal(e), e);
    } catch (RuntimeException e) {
      throw new GradleException(e.getMessage(), e);
    } catch (IOException e) {
      throw new GradleException(e.getMessage(), e);
    } finally {
      Thread.currentThread().setContextClassLoader(previous);
    }
  }

  private void init() {
    String name = getProjectName().getOrNull();
    java.nio.file.Path base = getProjectDir().get().getAsFile().toPath();
    java.nio.file.Path target = getTargetDir().isPresent() ? base.resolve(getTargetDir().get()) : base.resolve(name == null ? "" : name);
    try {
      List<java.nio.file.Path> written =
          com.autessa.cdk.scaffold.Scaffold.init(target, getTemplate().getOrNull(), name, com.autessa.cdk.scaffold.Scaffold.BuildTool.GRADLE);
      getLogger().lifecycle("Wrote " + written.size() + " files to " + target + ". Next: gradle autessaTest there; the README has the rest.");
    } catch (RuntimeException e) {
      throw new GradleException(e.getMessage(), e);
    }
  }

  private List<String> resources() {
    String r = getResources().getOrNull();
    return r == null || r.isBlank() ? null : Arrays.asList(r.split("\\s*,\\s*"));
  }

  /** A distinct build failure for each refusal, naming the flag to add. */
  static String refusal(com.autessa.cdk.deploy.DeployRefusedException e) {
    return switch (e.reason()) {
      case WIDENS -> "Refused: a change widens access. " + e.getMessage()
          + " To deploy it anyway, rerun with -Pautessa.allowWiden=true.";
      case CHECKS -> "Refused: the offline checks found problems. " + e.getMessage()
          + " Fix them, or rerun with -Pautessa.skipChecks=true.";
      case PURCHASE -> "Refused: a change costs money (WILL PURCHASE). " + e.getMessage()
          + " To deploy it anyway, rerun with -Pautessa.allowPurchase=true.";
      case ADOPT -> "Refused: a change takes over an existing resource (ADOPT). " + e.getMessage()
          + " To deploy it anyway, rerun with -Pautessa.adopt=true.";
      case DESTRUCTIVE -> "Refused: a change deletes data (DELETES DATA). " + e.getMessage()
          + " To deploy it anyway, rerun with -Pautessa.allowDestructive=true.";
    };
  }
}
