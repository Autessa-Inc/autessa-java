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
import com.autessa.core.http.RequestOptions;
import com.autessa.generated.model.AgentTool;
import com.autessa.generated.model.AgentToolsListResponse;
import com.autessa.generated.model.ChangedToolCall;
import com.autessa.generated.model.StoppedToolCall;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
   * @throws ToolInvocationException when the tool reported an error, or the call was stopped
   */
  public JsonNode invoke(String name, Object input) {
    return invoke(name, input, new InvokeOptions());
  }

  /** Like {@link #invoke(String, Object)}, tied to a conversation by its session id. */
  public JsonNode invoke(String name, Object input, String sessionId) {
    return invoke(name, input, new InvokeOptions().sessionId(sessionId));
  }

  /** Like {@link #invoke(String, Object)}, with options. */
  public JsonNode invoke(String name, Object input, InvokeOptions options) {
    ToolResult result = call(name, input, options);
    if (result.isError() || result.stopped() != null) {
      Map<String, Object> details = new LinkedHashMap<>();
      details.put("output", client.json().convertValue(result.output(), Object.class));
      throw new ToolInvocationException(name, describe(result.output()), details, result.stopped());
    }
    return result.output();
  }

  /** Runs a tool and returns the output and error flag without throwing on a tool error. */
  public ToolResult call(String name, Object input, String sessionId) {
    return call(name, input, new InvokeOptions().sessionId(sessionId));
  }

  /** Like {@link #call(String, Object, String)}, with options. */
  public ToolResult call(String name, Object input, InvokeOptions options) {
    JsonNode res = callRaw(name, input, options);
    JsonNode output = res.get("output");
    return new ToolResult(
        output == null ? client.json().nullNode() : output,
        res.path("isError").asBoolean(false),
        read(res.get("stopped"), StoppedToolCall.class, new StoppedToolCall()),
        read(res.get("changed"), ChangedToolCall.class, new ChangedToolCall()));
  }

  /** Runs a tool and returns the server's whole answer. You rarely need it. */
  public JsonNode callRaw(String name, Object input, InvokeOptions options) {
    InvokeOptions o = options == null ? new InvokeOptions() : options;
    ObjectNode body = client.json().createObjectNode();
    body.set("input", input == null ? client.json().createObjectNode() : client.json().valueToTree(input));
    put(body, "sessionId", o.sessionId);
    put(body, "firewallId", o.firewallId);
    put(body, "subjectId", o.subjectId);
    if (o.voice) {
      body.put("voice", true);
    }
    RequestOptions.Builder request = RequestOptions.builder().idempotencyKey(o.idempotencyKey).timeout(o.timeout).totalTimeout(o.totalTimeout);
    if (o.maxAttempts != null) {
      request.maxAttempts(o.maxAttempts);
    }
    String path = "/clients/agent-tools/" + URLEncoder.encode(name, StandardCharsets.UTF_8) + "/invoke";
    return client.execute(ApiRequest.post(path).json(body).options(request.build()).build(), JsonNode.class);
  }

  private static void put(ObjectNode body, String field, String value) {
    if (value != null && !value.isEmpty()) {
      body.put(field, value);
    }
  }

  /** Null when it isn't there. Something this version can't read is still there, so it is {@code unread} then. */
  private <T> T read(JsonNode node, Class<T> type, T unread) {
    if (node == null || node.isNull()) {
      return null;
    }
    try {
      return client.json().convertValue(node, type);
    } catch (IllegalArgumentException e) {
      return unread;
    }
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

  /**
   * What came back.
   *
   * @param output what the tool returned, or an error the model can read
   * @param isError the tool reported an error, or the call was stopped
   * @param stopped why the call was stopped, or {@code null} when it wasn't. Never use {@code output} as a result then
   * @param changed what the tool ran with, or {@code null} when that is what you sent
   */
  public record ToolResult(JsonNode output, boolean isError, StoppedToolCall stopped, ChangedToolCall changed) {}

  /** Options for one call. */
  public static final class InvokeOptions {
    private String sessionId;
    private String firewallId;
    private String subjectId;
    private boolean voice;
    private String idempotencyKey;
    private Duration timeout;
    private Duration totalTimeout;
    private Integer maxAttempts;

    /**
     * Ties the call to a conversation, for history. With a {@code firewallId}, or for a tool that needs a verified
     * person, it is the signed session id: {@code Firewall.runAutessaTool} in autessa-firewall gets one and asks the
     * person for you.
     */
    public InvokeOptions sessionId(String sessionId) {
      this.sessionId = sessionId;
      return this;
    }

    /**
     * Which external agent runs the tool: its firewall config decides, on Autessa's side. Without it there is no
     * firewall.
     */
    public InvokeOptions firewallId(String firewallId) {
      this.firewallId = firewallId;
      return this;
    }

    /** Your own id for the person, exactly as the session was started with. From your server, never from the model. */
    public InvokeOptions subjectId(String subjectId) {
      this.subjectId = subjectId;
      return this;
    }

    /** The person speaks their answers, as on a phone call. */
    public InvokeOptions voice(boolean voice) {
      this.voice = voice;
      return this;
    }

    /** Reuse the same key to make a repeated call run only once. */
    public InvokeOptions idempotencyKey(String idempotencyKey) {
      this.idempotencyKey = idempotencyKey;
      return this;
    }

    /** The longest the whole call may take, with its tries. Default: no such limit. */
    public InvokeOptions totalTimeout(Duration totalTimeout) {
      this.totalTimeout = totalTimeout;
      return this;
    }

    /** How long to wait for one answer. Default: the client's own timeout. */
    public InvokeOptions timeout(Duration timeout) {
      this.timeout = timeout;
      return this;
    }

    /** How often to try in all. Default: the client's own setting. */
    public InvokeOptions maxAttempts(int maxAttempts) {
      this.maxAttempts = maxAttempts;
      return this;
    }
  }
}
