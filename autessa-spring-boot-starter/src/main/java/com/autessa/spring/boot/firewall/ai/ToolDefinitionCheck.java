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

import com.autessa.core.Json;
import com.autessa.firewall.Firewall;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.generated.model.ToolDefinitionDto;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * Sends Spring AI tool definitions to the firewall's TOOL_DEFINITIONS check. Results are
 * cached by the exact definitions, so the same set is only checked once; any change (a "rug pull")
 * is checked again and flagged by the firewall.
 */
public final class ToolDefinitionCheck {

  private static final ObjectMapper MAPPER = Json.newMapper();
  private static final int CACHE_SIZE = 256;

  private final Firewall firewall;
  private final String server;
  private final Map<String, InspectResponse> cache =
      Collections.synchronizedMap(
          new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, InspectResponse> eldest) {
              return size() > CACHE_SIZE;
            }
          });

  public ToolDefinitionCheck(Firewall firewall, String server) {
    this.firewall = firewall;
    this.server = server;
  }

  /** The name the tools are sent under. */
  public String server() {
    return server;
  }

  /**
   * Checks the callbacks' definitions (cached). Returns {@code null} when there are none.
   *
   * @param subjectId the end user's id, or {@code null}
   */
  public InspectResponse check(String sessionId, String subjectId, List<ToolCallback> callbacks) {
    if (callbacks == null || callbacks.isEmpty()) {
      return null;
    }
    StringBuilder key = new StringBuilder();
    for (ToolCallback cb : callbacks) {
      ToolDefinition d = cb.getToolDefinition();
      key.append(d.name()).append('\u0000').append(d.description()).append('\u0000').append(d.inputSchema()).append('\u0001');
    }
    String k = key.toString();
    InspectResponse cached = cache.get(k);
    if (cached != null) {
      return cached;
    }
    InspectResponse r = firewall.checkToolDefinitions(
        sessionId, definitions(callbacks), new InspectRequest().subjectId(subjectId));
    cache.put(k, r);
    return r;
  }

  /**
   * The names of the tools the model must not get: all of them when the verdict stops without naming one, and none in
   * monitor mode. See {@link Firewall#withheldToolNames}.
   */
  public Set<String> withheld(InspectResponse r, List<ToolCallback> callbacks) {
    return Firewall.withheldToolNames(r, definitions(callbacks));
  }

  private List<ToolDefinitionDto> definitions(List<ToolCallback> callbacks) {
    List<ToolDefinitionDto> defs = new ArrayList<>();
    for (ToolCallback cb : callbacks) {
      ToolDefinition d = cb.getToolDefinition();
      defs.add(Firewall.toolDefinition(server, d.name(), d.description(), schema(d.inputSchema())));
    }
    return defs;
  }

  private static Map<String, Object> schema(String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {});
    } catch (Exception e) {
      return Map.of("unparsed", json);
    }
  }
}
