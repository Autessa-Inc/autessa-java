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

package com.autessa.spring.boot.firewall;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.autessa.core.errors.ValidationException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.core.testing.Scenarios;
import com.autessa.firewall.Firewall;
import com.autessa.spring.boot.AutessaAutoConfiguration;
import com.autessa.spring.boot.firewall.ai.AutessaFirewallAdvisor;
import com.autessa.spring.boot.firewall.ai.FirewallSpringAiAutoConfiguration;
import com.autessa.spring.boot.firewall.ai.ToolDefinitionCheck;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import reactor.core.publisher.Flux;

class FirewallAdvisorMissingSessionTest {

  private MockAutessaServer server;
  private final List<Prompt> modelCalls = Collections.synchronizedList(new ArrayList<>());
  private ListAppender<ILoggingEvent> logs;
  private Logger advisorLog;

  private final ChatModel model =
      new ChatModel() {
        @Override
        public ChatResponse call(Prompt prompt) {
          modelCalls.add(prompt);
          return new ChatResponse(List.of(new Generation(new AssistantMessage("Hello."))));
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
          modelCalls.add(prompt);
          return Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("Hello.")))));
        }

        @Override
        public ChatOptions getDefaultOptions() {
          return ToolCallingChatOptions.builder().build();
        }
      };

  @BeforeEach
  void setUp() {
    server = Scenarios.startsSessions(MockAutessaServer.start());
    server.on("POST", "/clients/aaf/inspect", (RecordedRequest r) -> Response.ok("{\"action\":\"ALLOW\",\"enforced\":true}"));
    logs = new ListAppender<>();
    logs.start();
    advisorLog = (Logger) LoggerFactory.getLogger(AutessaFirewallAdvisor.class);
    advisorLog.addAppender(logs);
  }

  @AfterEach
  void tearDown() {
    advisorLog.detachAppender(logs);
    server.close();
  }

  private ChatClient client(AutessaFirewallProperties.Advisor settings) {
    Firewall fw = new Firewall(server.clientBuilder().maxAttempts(1).build());
    return ChatClient.builder(model)
        .defaultAdvisors(new AutessaFirewallAdvisor(fw, settings, new ToolDefinitionCheck(fw, "demo-app"), null))
        .build();
  }

  private static AutessaFirewallProperties.Advisor perCall() {
    AutessaFirewallProperties.Advisor s = new AutessaFirewallProperties.Advisor();
    s.setMissingSession(AutessaFirewallProperties.MissingSession.PER_CALL);
    return s;
  }

  private Set<String> sessionIdsSeen() {
    Set<String> ids = new HashSet<>();
    server.requests("POST", "/clients/aaf/inspect").forEach(r -> ids.add(r.json().get("sessionId").asText()));
    return ids;
  }

  private long missingSessionWarnings() {
    return logs.list.stream()
        .filter(e -> e.getLevel() == Level.WARN && e.getFormattedMessage().contains("no conversation id"))
        .count();
  }

  @Test
  void refusesByDefaultBeforeAnyFirewallCall() {
    ChatClient c = client(new AutessaFirewallProperties.Advisor());
    assertThatThrownBy(() -> c.prompt().user("hi").call().content())
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("AutessaFirewallAdvisor.SESSION_ID")
        .hasMessageContaining("autessa.firewall.advisor.missing-session=per-call");
    assertThat(server.requests("POST", "/clients/aaf/inspect")).isEmpty();
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void refusesOnStreamToo() {
    ChatClient c = client(new AutessaFirewallProperties.Advisor());
    assertThatThrownBy(() -> c.prompt().user("hi").stream().content().collectList().block())
        .isInstanceOf(IllegalStateException.class);
    assertThat(server.requests("POST", "/clients/aaf/inspect")).isEmpty();
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void refusalIsNotTurnedIntoAnAllowByFailOpen() {
    AutessaFirewallProperties.Advisor s = new AutessaFirewallProperties.Advisor();
    s.setFailOpen(true);
    ChatClient c = client(s);
    assertThatThrownBy(() -> c.prompt().user("hi").call().content()).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> c.prompt().user("hi").stream().content().collectList().block())
        .isInstanceOf(IllegalStateException.class);
    assertThat(server.requests("POST", "/clients/aaf/inspect")).isEmpty();
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void anIdThatCannotStandForOneConversationIsThrownToo() {
    AutessaFirewallProperties.Advisor s = new AutessaFirewallProperties.Advisor();
    s.setFailOpen(true);
    for (String id : List.of("default", "42")) {
      assertThatThrownBy(() -> client(s).prompt().user("hi")
          .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, id)).call().content())
          .isInstanceOf(ValidationException.class).hasMessageContaining("onversation id");
    }
    assertThat(server.requests("POST", "/clients/aaf/inspect")).isEmpty();
    assertThat(modelCalls).isEmpty();
  }

  @Test
  void perCallUsesANewIdEachCallAndWarnsOnce() {
    ChatClient c = client(perCall());
    c.prompt().user("one").call().content();
    c.prompt().user("two").call().content();
    c.prompt().user("three").stream().content().collectList().block();
    assertThat(sessionIdsSeen()).hasSize(3);
    assertThat(missingSessionWarnings()).isEqualTo(1);
  }

  @Test
  void anExplicitIdIsUsed() {
    ChatClient c = client(new AutessaFirewallProperties.Advisor());
    c.prompt().user("hi").advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, "aafs1.conv-1")).call().content();
    assertThat(sessionIdsSeen()).containsExactly("aafs1.conv-1");
    assertThat(missingSessionWarnings()).isZero();
  }

  @Test
  void theChatMemoryConversationIdIsUsed() {
    ChatClient c = client(new AutessaFirewallProperties.Advisor());
    c.prompt().user("hi").advisors(a -> a.param(ChatMemory.CONVERSATION_ID, "aafs1.memory-1")).call().content();
    assertThat(sessionIdsSeen()).containsExactly("aafs1.memory-1");
  }

  @Test
  void theExplicitIdWinsOverTheChatMemoryId() {
    ChatClient c = client(new AutessaFirewallProperties.Advisor());
    c.prompt().user("hi")
        .advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, "aafs1.conv-1").param(ChatMemory.CONVERSATION_ID, "aafs1.memory-1"))
        .call().content();
    assertThat(sessionIdsSeen()).containsExactly("aafs1.conv-1");
  }

  @Test
  void concurrentConversationsNeverShareAnId() throws Exception {
    ChatClient c = client(new AutessaFirewallProperties.Advisor());
    int n = 8;
    ExecutorService pool = Executors.newFixedThreadPool(n);
    CountDownLatch go = new CountDownLatch(1);
    List<Future<?>> done = new ArrayList<>();
    for (int i = 0; i < n; i++) {
      String id = "aafs1.conv-" + i;
      done.add(pool.submit(() -> {
        go.await();
        c.prompt().user("hi").advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, id)).call().content();
        return null;
      }));
    }
    go.countDown();
    for (Future<?> f : done) {
      f.get();
    }
    pool.shutdown();
    assertThat(server.requests("POST", "/clients/aaf/inspect")).hasSize(n * 2);
    assertThat(sessionIdsSeen()).hasSize(n);
  }

  @Test
  void theSettingIsBoundFromConfigurationAndRejectsOtherValues() {
    ApplicationContextRunner runner = new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(
            AutessaAutoConfiguration.class, FirewallAutoConfiguration.class, FirewallSpringAiAutoConfiguration.class))
        .withPropertyValues("autessa.api-key=k:s", "autessa.base-url=" + server.baseUrl());
    runner.run(ctx -> assertThat(ctx.getBean(AutessaFirewallProperties.class).getAdvisor().getMissingSession())
        .isEqualTo(AutessaFirewallProperties.MissingSession.REFUSE));
    runner.withPropertyValues("autessa.firewall.advisor.missing-session=per-call")
        .run(ctx -> assertThat(ctx.getBean(AutessaFirewallProperties.class).getAdvisor().getMissingSession())
            .isEqualTo(AutessaFirewallProperties.MissingSession.PER_CALL));
    runner.withPropertyValues("autessa.firewall.advisor.missing-session=sometimes")
        .run(ctx -> assertThat(ctx).hasFailed());
  }
}
