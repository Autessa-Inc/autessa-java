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

package com.autessa.core.tools;

import com.autessa.core.AutessaClient;
import com.autessa.core.errors.ToolInvocationException;
import com.autessa.core.http.ApiRequest;
import com.autessa.generated.model.AgentTool;
import com.autessa.generated.model.AgentToolsListResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The curated tools an external agent may call: built-ins ({@code autessadb_search}, {@code
 * drive_search}, {@code send_sms}, {@code request_approval}, ...) plus your company's own tools.
 *
 * <pre>{@code
 * AgentTools tools = new AgentTools(AutessaClient.fromEnv());
 * for (AgentTool t : tools.list()) System.out.println(t.getName());
 * JsonNode out = tools.invoke("drive_search", Map.of("query", "refund policy"));
 * }</pre>
 */
public final class AgentTools {

  /** Which tools to list. */
  public enum Include {
    BUILTIN,
    TENANT
  }

  private final AutessaClient client;

  public AgentTools(AutessaClient client) {
    this.client = client;
  }

  /** Every tool this key may call (built-in and your company's). */
  public List<AgentTool> list() {
    return list(Include.BUILTIN, Include.TENANT);
  }

  public List<AgentTool> list(Include... include) {
    List<String> parts = new ArrayList<>();
    for (Include i : include) {
      parts.add(i.name().toLowerCase(java.util.Locale.ROOT));
    }
    AgentToolsListResponse res =
        client.execute(
            ApiRequest.get("/clients/agent-tools").query("include", String.join(",", parts)).build(),
            AgentToolsListResponse.class);
    return res.getTools() == null ? List.of() : res.getTools();
  }

  /**
   * Runs a tool and returns its output.
   *
   * @throws ToolInvocationException when the tool ran but reported an error
   */
  public JsonNode invoke(String name, Object input) {
    return invoke(name, input, null);
  }

  public JsonNode invoke(String name, Object input, String sessionId) {
    ToolResult result = call(name, input, sessionId);
    if (result.isError()) {
      Map<String, Object> details = new LinkedHashMap<>();
      details.put("output", client.json().convertValue(result.output(), Object.class));
      throw new ToolInvocationException(name, describe(result.output()), details);
    }
    return result.output();
  }

  /** Runs a tool and returns the output and error flag without throwing on a tool error. */
  public ToolResult call(String name, Object input, String sessionId) {
    ObjectNode body = client.json().createObjectNode();
    body.set("input", input == null ? client.json().createObjectNode() : client.json().valueToTree(input));
    if (sessionId != null) {
      body.put("sessionId", sessionId);
    }
    String path = "/clients/agent-tools/" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "/invoke";
    JsonNode res = client.execute(ApiRequest.post(path).json(body).build(), JsonNode.class);
    JsonNode output = res.get("output");
    boolean isError = res.path("isError").asBoolean(false);
    return new ToolResult(output == null ? client.json().nullNode() : output, isError);
  }

  private static String describe(JsonNode output) {
    if (output == null || output.isNull()) {
      return "no details";
    }
    if (output.isTextual()) {
      return output.asText();
    }
    for (String f : new String[] {"message", "error", "errorMessage"}) {
      if (output.path(f).isTextual()) {
        return output.get(f).asText();
      }
    }
    return output.toString();
  }

  /** A tool's output and whether it reported an error. */
  public record ToolResult(JsonNode output, boolean isError) {}
}
