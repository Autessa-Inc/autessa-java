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

import java.lang.reflect.Method;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

/**
 * Opt in with {@code autessa.spring-ai.anthropic.clear-default-temperature=true}. Spring AI's Anthropic
 * starter sends {@code temperature=0.8} by default, and some Claude models reject that default temperature.
 * When it is on and you have not set {@code spring.ai.anthropic.chat.options.temperature} yourself, this
 * clears that default so requests carry no temperature. Off by default: the starter does not change another
 * library's settings unless you ask.
 */
@AutoConfiguration
@ConditionalOnClass(name = AnthropicSamplingDefaults.PROPERTIES_CLASS)
@ConditionalOnProperty(
    prefix = "autessa.spring-ai.anthropic",
    name = "clear-default-temperature",
    havingValue = "true",
    matchIfMissing = false)
public class AnthropicSamplingDefaults {

  static final String PROPERTIES_CLASS = "org.springframework.ai.model.anthropic.autoconfigure.AnthropicChatProperties";
  static final String TEMPERATURE_PROPERTY = "spring.ai.anthropic.chat.options.temperature";

  @Bean
  static BeanPostProcessor autessaAnthropicNoDefaultTemperature(Environment env) {
    return new BeanPostProcessor() {
      @Override
      public Object postProcessAfterInitialization(Object bean, String name) {
        if (PROPERTIES_CLASS.equals(bean.getClass().getName()) && !env.containsProperty(TEMPERATURE_PROPERTY)) {
          clearTemperature(bean);
        }
        return bean;
      }
    };
  }

  /** Calls {@code getOptions().setTemperature(null)}; does nothing if the shape is different. */
  static void clearTemperature(Object properties) {
    try {
      Object options = properties.getClass().getMethod("getOptions").invoke(properties);
      if (options != null) {
        Method set = options.getClass().getMethod("setTemperature", Double.class);
        set.invoke(options, (Object) null);
      }
    } catch (ReflectiveOperationException | RuntimeException e) {
      // A Spring AI version without this shape: leave its options as they are.
    }
  }
}
