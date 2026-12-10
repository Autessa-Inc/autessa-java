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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code autessa.*} settings.
 *
 * <pre>
 * autessa.api-key=${AUTESSA_API_KEY}     # optional: the env var is read anyway
 * autessa.base-url=https://api.autessa.com
 * autessa.timeout=30s
 * autessa.max-attempts=5
 * autessa.agent-tools.enabled=true        # Autessa agent tools as Spring AI tool callbacks
 * autessa.spring-ai.anthropic.clear-default-temperature=true   # opt in: drop Spring AI's default temperature
 * </pre>
 */
@ConfigurationProperties(prefix = "autessa")
public class AutessaProperties {

  /** Your API key (keyId:secret). When empty, the AUTESSA_API_KEY environment variable is used. Startup fails when neither is set. */
  private String apiKey;

  /** When empty, AUTESSA_BASE_URL or https://api.autessa.com. */
  private String baseUrl;

  /** Per-request timeout. */
  private Duration timeout = Duration.ofSeconds(30);

  /** Attempts per request, including the first (1 turns retries off). */
  private int maxAttempts = 5;

  private final AgentToolsProperties agentTools = new AgentToolsProperties();

  private final SpringAi springAi = new SpringAi();

  public String getApiKey() {
    return apiKey;
  }

  public void setApiKey(String apiKey) {
    this.apiKey = apiKey;
  }

  public String getBaseUrl() {
    return baseUrl;
  }

  public void setBaseUrl(String baseUrl) {
    this.baseUrl = baseUrl;
  }

  public Duration getTimeout() {
    return timeout;
  }

  public void setTimeout(Duration timeout) {
    this.timeout = timeout;
  }

  public int getMaxAttempts() {
    return maxAttempts;
  }

  public void setMaxAttempts(int maxAttempts) {
    this.maxAttempts = maxAttempts;
  }

  public AgentToolsProperties getAgentTools() {
    return agentTools;
  }

  public SpringAi getSpringAi() {
    return springAi;
  }

  /** {@code autessa.spring-ai.*}: adjustments to Spring AI's own defaults. All are off unless you turn them on. */
  public static class SpringAi {

    private final Anthropic anthropic = new Anthropic();

    public Anthropic getAnthropic() {
      return anthropic;
    }

    /** {@code autessa.spring-ai.anthropic.*}. */
    public static class Anthropic {

      /**
       * Spring AI's Anthropic starter sends temperature=0.8 by default, which some Claude models reject.
       * When true and you have not set spring.ai.anthropic.chat.options.temperature yourself, that default is
       * cleared so requests carry no temperature.
       */
      private boolean clearDefaultTemperature = false;

      public boolean isClearDefaultTemperature() {
        return clearDefaultTemperature;
      }

      public void setClearDefaultTemperature(boolean clearDefaultTemperature) {
        this.clearDefaultTemperature = clearDefaultTemperature;
      }
    }
  }

  /** {@code autessa.agent-tools.*}: Autessa agent tools as Spring AI tool callbacks. */
  public static class AgentToolsProperties {

    /** Register the tools as a Spring AI ToolCallbackProvider bean. */
    private boolean enabled = false;

    /** Which tools: builtin, tenant, or both. */
    private List<String> include = new ArrayList<>(List.of("builtin", "tenant"));

    /** Only these tool names (empty means all). */
    private List<String> names = new ArrayList<>();

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public List<String> getInclude() {
      return include;
    }

    public void setInclude(List<String> include) {
      this.include = include;
    }

    public List<String> getNames() {
      return names;
    }

    public void setNames(List<String> names) {
      this.names = names;
    }
  }
}
