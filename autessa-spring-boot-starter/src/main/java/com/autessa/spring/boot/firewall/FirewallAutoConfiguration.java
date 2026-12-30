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

import com.autessa.core.AutessaClient;
import com.autessa.firewall.Firewall;
import com.autessa.spring.boot.AutessaAutoConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

/** Registers a {@link Firewall} bean configured from {@code autessa.firewall.*}. */
@AutoConfiguration(after = AutessaAutoConfiguration.class)
@ConditionalOnClass(Firewall.class)
@EnableConfigurationProperties(AutessaFirewallProperties.class)
public class FirewallAutoConfiguration {

  private static final Logger log = LoggerFactory.getLogger(FirewallAutoConfiguration.class);

  @Bean
  @ConditionalOnMissingBean
  public Firewall autessaFirewall(AutessaClient client, AutessaFirewallProperties props) {
    String secret = props.getSessionSecret();
    if (secret == null || secret.isBlank()) {
      secret = System.getenv(Firewall.ENV_SESSION_SECRET);
    }
    Firewall f = new Firewall(client, secret, props.getSessionEnvironment());
    if (props.getFirewallId() != null && !props.getFirewallId().isBlank()) {
      f = f.withFirewallId(props.getFirewallId());
    }
    if (f.firewallId() == null) {
      log.warn("The Autessa firewall doesn't know which external agent this is, so every check fails. Set "
          + "autessa.firewall.firewall-id, or the {} environment variable. The ID is on the agent's page in Autessa.",
          Firewall.ENV_FIREWALL_ID);
    }
    return f;
  }
}
