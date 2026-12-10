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

import com.autessa.core.AutessaClient;
import com.autessa.core.tools.AgentTools;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Registers the shared {@link AutessaClient} every Autessa feature bean uses, from {@code autessa.api-key}
 * (else the {@code AUTESSA_API_KEY} environment variable). Without a key the app does not start, and the
 * startup report says to set {@code autessa.api-key}.
 */
@AutoConfiguration
@EnableConfigurationProperties(AutessaProperties.class)
public class AutessaAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public AutessaClient autessaClient(AutessaProperties props, Environment env) {
    String key = props.getApiKey();
    if (key == null || key.isBlank()) {
      key = env.getProperty(AutessaClient.ENV_API_KEY);
    }
    if (key == null || key.isBlank()) {
      throw new MissingApiKeyException();
    }
    return AutessaClient.builder()
        .environment(env::getProperty)
        .apiKey(key)
        .baseUrl(props.getBaseUrl())
        .timeout(props.getTimeout())
        .maxAttempts(props.getMaxAttempts())
        .feature("spring")
        .build();
  }

  @Bean
  @ConditionalOnMissingBean
  public AgentTools autessaAgentTools(AutessaClient client) {
    return new AgentTools(client);
  }
}
