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

package com.autessa.spring.boot.firewall.ai;

import com.autessa.firewall.Firewall;
import com.autessa.spring.boot.firewall.AutessaFirewallListener;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import com.autessa.spring.boot.firewall.FirewallAutoConfiguration;
import org.springframework.ai.chat.client.ChatClientCustomizer;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** Spring AI integration: the firewall advisor, auto-applied to ChatClients, and tool definition checks. */
@AutoConfiguration(after = FirewallAutoConfiguration.class)
@ConditionalOnClass({CallAdvisor.class, Firewall.class})
@ConditionalOnProperty(prefix = "autessa.firewall.advisor", name = "enabled", havingValue = "true", matchIfMissing = true)
public class FirewallSpringAiAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public AutessaFirewallAdvisor autessaFirewallAdvisor(
      Firewall firewall,
      AutessaFirewallProperties props,
      ObjectProvider<AutessaFirewallListener> listeners,
      ObjectProvider<AskPerson> askPerson,
      ObjectProvider<ToolCallbackResolver> resolver) {
    return new AutessaFirewallAdvisor(firewall, props.getAdvisor(), listeners.orderedStream().toList(),
        askPerson.getIfAvailable(), resolver::getIfAvailable);
  }

  /**
   * Wraps Spring AI's tool resolver, so a tool the model's tool execution finds by name ({@code toolNames}, or a
   * tool that isn't on the request) is checked in a turn the advisor handled. Outside such a turn it changes nothing.
   */
  @Bean
  public static BeanPostProcessor autessaFirewallToolCallbackResolverWrapper() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof ToolCallbackResolver r && !(bean instanceof FirewallToolCallbackResolver)
            ? new FirewallToolCallbackResolver(r)
            : bean;
      }
    };
  }

  /**
   * Wraps Spring AI's tool-calling manager, so the conversation's history gets what a tool ran with when something had to
   * be taken out of a call.
   */
  @Bean
  public static BeanPostProcessor autessaFirewallToolCallingManagerWrapper() {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof ToolCallingManager m && !(bean instanceof FirewallToolCallingManager)
            ? new FirewallToolCallingManager(m)
            : bean;
      }
    };
  }

  @Bean
  @ConditionalOnProperty(prefix = "autessa.firewall.advisor", name = "auto-apply", havingValue = "true", matchIfMissing = true)
  public ChatClientCustomizer autessaFirewallChatClientCustomizer(AutessaFirewallAdvisor advisor) {
    // replyCheck() runs next to the model, so a chat memory advisor stores the checked reply.
    return builder -> builder.defaultAdvisors(advisor, advisor.replyCheck());
  }

  @Bean
  @ConditionalOnProperty(prefix = "autessa.firewall.advisor", name = "inspect-tool-definitions", havingValue = "true", matchIfMissing = true)
  public StartupToolDefinitionInspector autessaStartupToolDefinitionInspector(
      Firewall firewall,
      AutessaFirewallProperties props,
      ObjectProvider<ToolCallback> callbacks,
      ObjectProvider<ToolCallbackProvider> providers) {
    return new StartupToolDefinitionInspector(firewall, props.getAdvisor(), callbacks, providers);
  }
}
