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
import com.autessa.cdk.harness.ChatSession;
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
 * Chats with one of the project's agents on your machine: Autessa answers each turn the way it answers the
 * deployed agent, the agent's tools run locally, and each tool call is printed as it runs. Usage: {@code mvn
 * autessa-cdk:chat -Dautessa.agent=Assistant}; add {@code -Dautessa.models=stub} for stubbed replies with no key, and
 * {@code -Dautessa.asUser=ana@example.com} for the signed-in app user the agent sees. With {@code
 * -Dautessa.stage=dev} it chats with the agent in that stage's tenant instead, with the stage's deploy key: it sets
 * up a chat copy of the agent in the tenant (nothing is deployed), and the agent's tools run in Autessa.
 */
@Mojo(name = "chat", requiresDependencyResolution = ResolutionScope.RUNTIME, threadSafe = true)
@Execute(phase = LifecyclePhase.COMPILE)
public class ChatMojo extends AbstractAutessaMojo {

  /** The agent's logicalId. */
  @Parameter(property = "autessa.agent", required = true)
  String agent;

  /** {@code autessa} (Autessa's models, the default) or {@code stub}. */
  @Parameter(property = "autessa.models", defaultValue = "autessa")
  String models = "autessa";

  /** The signed-in app user's email the agent sees (local chat). */
  @Parameter(property = "autessa.asUser")
  String asUser;

  /** For tests: where messages come from. */
  Supplier<Reader> input = () -> new InputStreamReader(System.in, StandardCharsets.UTF_8);

  @Override
  protected void run(AutessaCommands commands) {
    if (stage != null && !stage.isBlank()) {
      commands.chatDeployed(stage, agent, new BufferedReader(input.get()));
      return;
    }
    commands.chat(null, agent, ChatSession.Models.parse(models), asUser, new BufferedReader(input.get()));
  }
}
