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

package com.autessa.spring.boot.connectors;

import static org.assertj.core.api.Assertions.assertThat;

import com.autessa.spring.boot.AutessaAutoConfiguration;
import com.autessa.connectors.Connectors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ConnectorsAutoConfigurationTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(AutessaAutoConfiguration.class, ConnectorsAutoConfiguration.class))
          .withPropertyValues("autessa.api-key=k:s");

  @Test
  void registersTheBean() {
    runner.run(ctx -> assertThat(ctx).hasSingleBean(Connectors.class));
  }

  @Test
  void yourOwnBeanWins() {

    runner.withBean("custom", Connectors.class, () -> new Connectors(com.autessa.core.AutessaClient.builder().apiKey("other:key").build()))
        .run(ctx -> assertThat(ctx).hasSingleBean(Connectors.class).getBean("custom").isNotNull());
  }
}
