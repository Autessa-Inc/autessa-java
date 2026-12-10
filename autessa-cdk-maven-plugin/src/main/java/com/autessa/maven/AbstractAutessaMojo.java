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

import com.autessa.core.AutessaClient;
import com.autessa.cdk.deploy.AutessaCommands;
import com.autessa.cdk.deploy.DeployTarget;
import java.io.File;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Parameter;

/** Shared settings for every {@code autessa-cdk:*} goal. */
public abstract class AbstractAutessaMojo extends AbstractMojo {

  /** The stage (or fanout group) from {@code autessa.stages.yaml}. */
  @Parameter(property = "autessa.stage")
  String stage;

  /** Your {@code com.autessa.cdk.AutessaProject} class. Not needed when it is listed in META-INF/services or you use autessa.yaml. */
  @Parameter(property = "autessa.projectClass")
  String projectClass;

  /** The project folder (where autessa.stages.yaml, tools/ and apps/ live). */
  @Parameter(property = "autessa.projectDir", defaultValue = "${project.basedir}")
  File projectDir;

  /** A stages file other than {@code autessa.stages.yaml}. */
  @Parameter(property = "autessa.stagesFile")
  File stagesFile;

  /** The API base URL. Default: env AUTESSA_BASE_URL, else https://api.autessa.com. */
  @Parameter(property = "autessa.baseUrl")
  String baseUrl;

  /** Don't run the offline checks before a deploy. */
  @Parameter(property = "autessa.skipChecks", defaultValue = "false")
  boolean skipChecks;

  /** Skip this goal. */
  @Parameter(property = "autessa.skip", defaultValue = "false")
  boolean skip;

  @Parameter(defaultValue = "${project.runtimeClasspathElements}", readonly = true)
  List<String> classpathElements;

  /** For tests: how to build the API client for a target. */
  Function<DeployTarget, AutessaClient> clientFactory;

  /** For tests: where environment variables come from. */
  Function<String, String> environment = System::getenv;

  @Override
  public final void execute() throws MojoExecutionException, MojoFailureException {
    if (skip) {
      getLog().info("Skipping Autessa " + getClass().getSimpleName().replace("Mojo", "").toLowerCase());
      return;
    }
    ClassLoader previous = Thread.currentThread().getContextClassLoader();
    try (URLClassLoader cl = projectClassLoader()) {
      Thread.currentThread().setContextClassLoader(cl);
      AutessaCommands.Builder b =
          AutessaCommands.builder()
              .projectDir(projectDir.toPath())
              .projectClass(projectClass)
              .classLoader(cl)
              .stagesFile(stagesFile == null ? null : stagesFile.toPath())
              .baseUrl(baseUrl)
              .environment(environment)
              .output(this::log)
              .skipChecks(skipChecks);
      if (clientFactory != null) {
        b.clientFactory(clientFactory);
      }
      run(b.build());
    } catch (com.autessa.cdk.deploy.DeployRefusedException e) {
      throw new MojoFailureException(refusal(e), e);
    } catch (RuntimeException e) {
      throw new MojoFailureException(e.getMessage(), e);
    } catch (java.io.IOException e) {
      throw new MojoExecutionException(e.getMessage(), e);
    } finally {
      Thread.currentThread().setContextClassLoader(previous);
    }
  }

  /** A distinct build failure for each refusal, naming the flag to add. */
  static String refusal(com.autessa.cdk.deploy.DeployRefusedException e) {
    return switch (e.reason()) {
      case WIDENS -> "Refused: a change widens access. " + e.getMessage()
          + " To deploy it anyway, rerun with -Dautessa.allowWiden=true.";
      case PURCHASE -> "Refused: a change costs money (WILL PURCHASE). " + e.getMessage()
          + " To deploy it anyway, rerun with -Dautessa.allowPurchase=true.";
      case ADOPT -> "Refused: a change takes over an existing resource (ADOPT). " + e.getMessage()
          + " To deploy it anyway, rerun with -Dautessa.adopt=true.";
      case DESTRUCTIVE -> "Refused: a change deletes data (DELETES DATA). " + e.getMessage()
          + " To deploy it anyway, rerun with -Dautessa.allowDestructive=true.";
      case CHECKS -> "Refused: the offline checks found problems. " + e.getMessage()
          + " Fix them, or rerun with -Dautessa.skipChecks=true.";
    };
  }

  /** Runs the goal. */
  protected abstract void run(AutessaCommands commands);

  private void log(String text) {
    for (String line : text.split("\n", -1)) {
      getLog().info(line);
    }
  }

  private URLClassLoader projectClassLoader() {
    List<URL> urls = new ArrayList<>();
    if (classpathElements != null) {
      for (String e : classpathElements) {
        try {
          urls.add(new File(e).toURI().toURL());
        } catch (MalformedURLException ex) {
          throw new IllegalStateException("Bad classpath entry " + e, ex);
        }
      }
    }
    return new URLClassLoader(urls.toArray(new URL[0]), getClass().getClassLoader());
  }
}
