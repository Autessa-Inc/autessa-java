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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.model.anthropic.autoconfigure.AnthropicChatProperties;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class AnthropicSamplingDefaultsTest {

  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(AnthropicChatProperties.class)
  static class AnthropicProperties {}

  private final ApplicationContextRunner runner = new ApplicationContextRunner()
      .withConfiguration(AutoConfigurations.of(AnthropicSamplingDefaults.class))
      .withUserConfiguration(AnthropicProperties.class);

  @Test
  void offByDefaultSoSpringAiKeepsItsOwnDefault() {
    runner.run(ctx -> {
      assertThat(ctx).doesNotHaveBean("autessaAnthropicNoDefaultTemperature");
      assertThat(ctx.getBean(AnthropicChatProperties.class).getOptions().getTemperature()).isEqualTo(0.8);
    });
  }

  @Test
  void optInClearsTheDefaultTemperature() {
    runner.withPropertyValues("autessa.spring-ai.anthropic.clear-default-temperature=true")
        .run(ctx -> assertThat(ctx.getBean(AnthropicChatProperties.class).getOptions().getTemperature()).isNull());
  }

  @Test
  void aTemperatureYouSetIsKept() {
    runner.withPropertyValues(
            "autessa.spring-ai.anthropic.clear-default-temperature=true", "spring.ai.anthropic.chat.options.temperature=0.3")
        .run(ctx -> assertThat(ctx.getBean(AnthropicChatProperties.class).getOptions().getTemperature()).isEqualTo(0.3));
  }
}
