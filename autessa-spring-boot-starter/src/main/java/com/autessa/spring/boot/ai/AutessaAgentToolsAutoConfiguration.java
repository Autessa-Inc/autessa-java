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

package com.autessa.spring.boot.ai;

import com.autessa.core.tools.AgentTools;
import com.autessa.spring.boot.AutessaAutoConfiguration;
import com.autessa.spring.boot.AutessaProperties;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

/** With {@code autessa.agent-tools.enabled=true} and Spring AI present, Autessa agent tools become Spring AI tools. */
@AutoConfiguration(after = AutessaAutoConfiguration.class)
@ConditionalOnClass(ToolCallbackProvider.class)
@ConditionalOnProperty(prefix = "autessa.agent-tools", name = "enabled", havingValue = "true")
public class AutessaAgentToolsAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public AutessaToolCallbackProvider autessaToolCallbackProvider(AgentTools tools, AutessaProperties props) {
    return new AutessaToolCallbackProvider(tools, props.getAgentTools().getInclude(), props.getAgentTools().getNames());
  }
}
