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

import com.autessa.core.errors.AutessaException;
import com.autessa.firewall.Firewall;
import com.autessa.firewall.InspectResult;
import com.autessa.generated.model.FirewallFinding;
import com.autessa.generated.model.FirewallToolDefinition;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;

/**
 * When the app starts, checks the definitions of every registered Spring AI tool ({@link
 * ToolCallback} and {@link ToolCallbackProvider} beans) and logs what the firewall finds. It never
 * stops startup; the advisor leaves out what is withheld on each request.
 */
public class StartupToolDefinitionInspector implements SmartInitializingSingleton {

  private static final Logger log = LoggerFactory.getLogger(StartupToolDefinitionInspector.class);
  /** The most the server takes at a time. */
  private static final int AT_A_TIME = 200;

  private final Firewall firewall;
  private final AutessaFirewallProperties.Advisor settings;
  private final ObjectProvider<ToolCallback> callbacks;
  private final ObjectProvider<ToolCallbackProvider> providers;

  public StartupToolDefinitionInspector(
      Firewall firewall,
      AutessaFirewallProperties.Advisor settings,
      ObjectProvider<ToolCallback> callbacks,
      ObjectProvider<ToolCallbackProvider> providers) {
    this.firewall = firewall;
    this.settings = settings;
    this.callbacks = callbacks;
    this.providers = providers;
  }

  @Override
  public void afterSingletonsInstantiated() {
    if (firewall.firewallId() == null) {
      return; // said at startup already
    }
    List<ToolCallback> all = new ArrayList<>();
    try {
      callbacks.orderedStream().forEach(all::add);
      providers.orderedStream().forEach(p -> all.addAll(Arrays.asList(p.getToolCallbacks())));
    } catch (RuntimeException e) {
      log.warn("Could not list Spring AI tools for the Autessa firewall: {}", e.getMessage());
      return;
    }
    List<FirewallToolDefinition> definitions =
        all.stream().map(cb -> ToolValues.definition(cb.getToolDefinition(), settings)).toList();
    String conversation = "startup-" + UUID.randomUUID();
    try {
      for (int i = 0; i < definitions.size(); i += AT_A_TIME) {
        report(firewall.checkToolDefinitions(
            conversation, definitions.subList(i, Math.min(i + AT_A_TIME, definitions.size()))));
      }
    } catch (AutessaException e) {
      log.warn("Autessa firewall could not check tool definitions at startup: {}", e.getMessage());
    }
  }

  private static void report(InspectResult v) {
    if (v.getFindings() != null) {
      for (FirewallFinding f : v.getFindings()) {
        log.warn("Autessa firewall finding on tool {}: {} {}", f.getToolName(), f.getCode(),
            f.getDetail() == null ? "" : f.getDetail());
      }
    }
    if (v.stops()) {
      log.warn("Autessa firewall withholds some of these tools; requests go to the model without them.");
    }
  }
}
