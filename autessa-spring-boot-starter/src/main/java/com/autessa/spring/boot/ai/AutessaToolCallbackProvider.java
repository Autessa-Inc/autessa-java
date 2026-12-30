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

import com.autessa.core.Json;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.tools.AgentTools;
import com.autessa.generated.model.AgentTool;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * Autessa agent tools (table and Drive search, SMS, email, approvals, and your company's own tools)
 * as Spring AI tools.
 *
 * <pre>{@code
 * chatClient.prompt("Find our refund policy and text it to +15555550100")
 *     .toolCallbacks(autessaTools)
 *     .call().content();
 * }</pre>
 *
 * <p>The list is fetched on first use. In a chat call that the firewall advisor handles, the external agent's firewall
 * config applies to them. Without the advisor there is no firewall: put {@code autessa.sessionId} in the tool context to
 * tie the calls to a conversation. Tool errors come back to the model as {@code {"error": "..."}} so it can recover.
 */
public class AutessaToolCallbackProvider implements ToolCallbackProvider {

  /** Tool-context key for the session id sent with each call. */
  public static final String SESSION_ID = "autessa.sessionId";

  private final AgentTools tools;
  private final List<String> include;
  private final List<String> names;
  private volatile ToolCallback[] callbacks;

  public AutessaToolCallbackProvider(AgentTools tools, List<String> include, List<String> names) {
    this.tools = tools;
    this.include = include == null ? List.of() : include;
    this.names = names == null ? List.of() : names;
  }

  @Override
  public ToolCallback[] getToolCallbacks() {
    ToolCallback[] c = callbacks;
    if (c == null) {
      synchronized (this) {
        if (callbacks == null) {
          callbacks = load();
        }
        c = callbacks;
      }
    }
    return c.clone();
  }

  /** Fetches the tool list again (for example after tools were added in Autessa). */
  public void refresh() {
    callbacks = null;
  }

  private ToolCallback[] load() {
    List<AgentTools.Include> inc = new ArrayList<>();
    for (String i : include) {
      inc.add(AgentTools.Include.valueOf(i.trim().toUpperCase(Locale.ROOT)));
    }
    List<ToolCallback> out = new ArrayList<>();
    for (AgentTool t : tools.list(inc.toArray(new AgentTools.Include[0]))) {
      if (names.isEmpty() || names.contains(t.getName())) {
        out.add(new AutessaToolCallback(tools, t));
      }
    }
    return out.toArray(new ToolCallback[0]);
  }

  /** One Autessa agent tool as a Spring AI tool. */
  static final class AutessaToolCallback implements ToolCallback {

    private static final ObjectMapper MAPPER = Json.newMapper();

    private final AgentTools tools;
    private final ToolDefinition definition;

    AutessaToolCallback(AgentTools tools, AgentTool tool) {
      this.tools = tools;
      String schema;
      try {
        schema = MAPPER.writeValueAsString(tool.getInputSchema() == null ? java.util.Map.of("type", "object") : tool.getInputSchema());
      } catch (Exception e) {
        schema = "{\"type\":\"object\"}";
      }
      this.definition =
          DefaultToolDefinition.builder()
              .name(tool.getName())
              .description(tool.getDescription() == null ? tool.getName() : tool.getDescription())
              .inputSchema(schema)
              .build();
    }

    @Override
    public ToolDefinition getToolDefinition() {
      return definition;
    }

    @Override
    public String call(String toolInput) {
      return call(toolInput, null);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
      String sessionId = null;
      if (toolContext != null && toolContext.getContext() != null) {
        Object s = toolContext.getContext().get(SESSION_ID);
        sessionId = s == null ? null : s.toString();
      }
      try {
        JsonNode input = toolInput == null || toolInput.isBlank() ? MAPPER.createObjectNode() : MAPPER.readTree(toolInput);
        AgentTools.ToolResult r = tools.call(definition.name(), input, sessionId);
        if (r.isError() || r.stopped() != null) {
          JsonNode said = r.output().path("error").isTextual() ? r.output().get("error") : r.output();
          return error(said.isTextual() ? said.asText() : said.toString());
        }
        return r.output().isTextual() ? r.output().asText() : MAPPER.writeValueAsString(r.output());
      } catch (AutessaException e) {
        return error(e.getErrorMessage());
      } catch (Exception e) {
        return error("Invalid tool input: " + e.getMessage());
      }
    }

    private static String error(String message) {
      ObjectNode n = MAPPER.createObjectNode();
      n.put("error", message);
      return n.toString();
    }
  }
}
