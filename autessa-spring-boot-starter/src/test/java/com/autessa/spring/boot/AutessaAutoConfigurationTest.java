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

package com.autessa.spring.boot;

import static org.assertj.core.api.Assertions.assertThat;

import com.autessa.core.AutessaClient;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.spring.boot.ai.AutessaAgentToolsAutoConfiguration;
import com.autessa.spring.boot.ai.AutessaToolCallbackProvider;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import com.autessa.core.Keys;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class AutessaAutoConfigurationTest {

  private MockAutessaServer server;
  private ApplicationContextRunner runner;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    runner =
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(AutessaAutoConfiguration.class, AutessaAgentToolsAutoConfiguration.class))
            .withPropertyValues("autessa.api-key=springKey:secret", "autessa.base-url=" + server.baseUrl());
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void clientFromProperties() {
    runner.withPropertyValues("autessa.timeout=5s", "autessa.max-attempts=2").run(ctx -> {
      AutessaClient c = ctx.getBean(AutessaClient.class);
      assertThat(c.baseUrl()).isEqualTo(server.baseUrl());
      assertThat(c.timeout()).isEqualTo(Duration.ofSeconds(5));
      assertThat(c.retryPolicy().maxAttempts()).isEqualTo(2);
      assertThat(ctx).doesNotHaveBean(AutessaToolCallbackProvider.class);
    });
  }

  @Test
  void missingKeyFailsStartupNamingTheProperty() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AutessaAutoConfiguration.class))
        .withPropertyValues("AUTESSA_API_KEY=")
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          Throwable root = ctx.getStartupFailure();
          while (root.getCause() != null && !(root instanceof MissingApiKeyException)) {
            root = root.getCause();
          }
          assertThat(root).isInstanceOf(MissingApiKeyException.class).hasMessageContaining("autessa.api-key");
          FailureAnalysis analysis = new MissingApiKeyFailureAnalyzer().analyze(ctx.getStartupFailure());
          assertThat(analysis).isNotNull();
          assertThat(analysis.getDescription()).contains("autessa.api-key");
          assertThat(analysis.getAction()).contains("autessa.api-key").contains("AUTESSA_API_KEY").contains(Keys.DEVELOPER_KEY_URL);
        });
  }

  @Test
  void theKeyCanComeFromTheEnvironmentVariable() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(AutessaAutoConfiguration.class))
        .withPropertyValues("AUTESSA_API_KEY=envKey:secret", "autessa.base-url=" + server.baseUrl())
        .run(ctx -> assertThat(ctx).hasSingleBean(AutessaClient.class));
  }

  @Test
  void theFailureAnalyzerIsRegistered() throws Exception {
    var factories = getClass().getClassLoader().getResources("META-INF/spring.factories");
    StringBuilder all = new StringBuilder();
    while (factories.hasMoreElements()) {
      try (var in = factories.nextElement().openStream()) {
        all.append(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
      }
    }
    assertThat(all.toString()).contains(MissingApiKeyFailureAnalyzer.class.getName());
  }

  @Test
  void eachFeatureBeanNeedsItsLibraryOnTheClasspath() {
    ApplicationContextRunner all = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(
            AutessaAutoConfiguration.class,
            com.autessa.spring.boot.firewall.FirewallAutoConfiguration.class,
            com.autessa.spring.boot.redact.RedactAutoConfiguration.class,
            com.autessa.spring.boot.synth.SynthAutoConfiguration.class))
        .withPropertyValues("autessa.api-key=k:s");
    all.run(ctx -> assertThat(ctx)
        .hasSingleBean(com.autessa.firewall.Firewall.class)
        .hasSingleBean(com.autessa.redact.Redact.class)
        .hasSingleBean(com.autessa.synth.Synth.class));
    all.withClassLoader(new FilteredClassLoader(com.autessa.redact.Redact.class, com.autessa.synth.Synth.class))
        .run(ctx -> assertThat(ctx)
            .hasNotFailed()
            .hasSingleBean(com.autessa.firewall.Firewall.class)
            .doesNotHaveBean(com.autessa.redact.Redact.class)
            .doesNotHaveBean(com.autessa.synth.Synth.class));
  }

  @Test
  void agentToolsBecomeSpringAiTools() {
    server.onJson(
        "GET",
        "/clients/agent-tools",
        "{\"tools\":[{\"name\":\"drive_search\",\"description\":\"Search Drive\",\"inputSchema\":{\"type\":\"object\","
            + "\"properties\":{\"query\":{\"type\":\"string\"}}},\"source\":\"BUILTIN\"},"
            + "{\"name\":\"send_sms\",\"description\":\"Send SMS\",\"inputSchema\":{},\"source\":\"BUILTIN\"}]}");
    server.onJson("POST", "/clients/agent-tools/drive_search/invoke", "{\"output\":{\"hits\":[\"Refunds take 5 days\"]},\"isError\":false}");
    server.onJson("POST", "/clients/agent-tools/send_sms/invoke", "{\"output\":\"No SMS number\",\"isError\":true}");
    runner.withPropertyValues("autessa.agent-tools.enabled=true", "autessa.agent-tools.include=builtin").run(ctx -> {
      ToolCallback[] cbs = ctx.getBean(AutessaToolCallbackProvider.class).getToolCallbacks();
      assertThat(cbs).hasSize(2);
      assertThat(cbs[0].getToolDefinition().name()).isEqualTo("drive_search");
      assertThat(cbs[0].getToolDefinition().inputSchema()).contains("\"query\"");
      String out = cbs[0].call("{\"query\":\"refunds\"}", new ToolContext(Map.of(AutessaToolCallbackProvider.SESSION_ID, "s-9")));
      assertThat(out).contains("Refunds take 5 days");
      assertThat(server.last().json().get("sessionId").asText()).isEqualTo("s-9");
      assertThat(server.last().header("Authorization")).isEqualTo("springKey:secret");
      assertThat(cbs[1].call("{}")).isEqualTo("{\"error\":\"No SMS number\"}");
      assertThat(cbs[1].call("not json")).startsWith("{\"error\":\"Invalid tool input");
      assertThat(server.requests("GET", "/clients/agent-tools")).hasSize(1);
      assertThat(server.requests("GET", "/clients/agent-tools").get(0).query().get("include")).isEqualTo("builtin");
    });
  }

  @Test
  void agentToolsCanBeFilteredByName() {
    server.onJson(
        "GET",
        "/clients/agent-tools",
        "{\"tools\":[{\"name\":\"a\",\"description\":\"A\",\"inputSchema\":{},\"source\":\"TENANT\"},"
            + "{\"name\":\"b\",\"description\":\"B\",\"inputSchema\":{},\"source\":\"TENANT\"}]}");
    runner.withPropertyValues("autessa.agent-tools.enabled=true", "autessa.agent-tools.names=b").run(ctx ->
        assertThat(ctx.getBean(AutessaToolCallbackProvider.class).getToolCallbacks()).extracting(t -> t.getToolDefinition().name()).containsExactly("b"));
  }
}
