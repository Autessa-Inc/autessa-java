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

package com.autessa.spring.boot.cards;

import com.autessa.core.AutessaClient;
import com.autessa.cards.AutessaCards;
import com.autessa.spring.boot.AutessaAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

/** With autessa-cards on the classpath, registers an {@link AutessaCards} bean that uses the shared Autessa client ({@code autessa.api-key}). */
@AutoConfiguration(after = AutessaAutoConfiguration.class)
@ConditionalOnClass(AutessaCards.class)
public class CardsAutoConfiguration {

  @Bean
  @ConditionalOnMissingBean
  public AutessaCards autessaCards(AutessaClient client) {
    return new AutessaCards(client);
  }
}
