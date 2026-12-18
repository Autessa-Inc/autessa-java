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
import com.autessa.generated.model.FindingDto;
import com.autessa.generated.model.InspectResponse;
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
 * stops startup; the advisor enforces the verdict on each request.
 */
public class StartupToolDefinitionInspector implements SmartInitializingSingleton {

  private static final Logger log = LoggerFactory.getLogger(StartupToolDefinitionInspector.class);

  private final ToolDefinitionCheck check;
  private final ObjectProvider<ToolCallback> callbacks;
  private final ObjectProvider<ToolCallbackProvider> providers;
  private volatile InspectResponse lastVerdict;

  public StartupToolDefinitionInspector(
      ToolDefinitionCheck check, ObjectProvider<ToolCallback> callbacks, ObjectProvider<ToolCallbackProvider> providers) {
    this.check = check;
    this.callbacks = callbacks;
    this.providers = providers;
  }

  @Override
  public void afterSingletonsInstantiated() {
    List<ToolCallback> all = new ArrayList<>();
    try {
      callbacks.orderedStream().forEach(all::add);
      providers.orderedStream().forEach(p -> all.addAll(Arrays.asList(p.getToolCallbacks())));
    } catch (RuntimeException e) {
      log.warn("Could not list Spring AI tools for the Autessa firewall: {}", e.getMessage());
      return;
    }
    if (all.isEmpty()) {
      return;
    }
    try {
      InspectResponse v = check.check("startup-" + UUID.randomUUID(), null, all);
      lastVerdict = v;
      if (v != null && v.getFindings() != null) {
        for (FindingDto f : v.getFindings()) {
          log.warn(
              "Autessa firewall finding on tool {}: {} {}",
              f.getToolName(),
              f.getKind() != null ? f.getKind() : f.getCode(),
              f.getDetail() == null ? "" : f.getDetail());
        }
      }
      if (Firewall.stops(v, "TOOL_DEFINITIONS")) {
        log.warn("Autessa firewall withholds some of these tools; requests go to the model without them.");
      }
    } catch (AutessaException e) {
      log.warn("Autessa firewall could not check tool definitions at startup: {}", e.getMessage());
    }
  }

  /** The verdict from startup, or {@code null}. */
  public InspectResponse lastVerdict() {
    return lastVerdict;
  }
}
