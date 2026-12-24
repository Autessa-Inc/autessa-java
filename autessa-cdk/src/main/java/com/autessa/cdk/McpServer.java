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


package com.autessa.cdk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * An MCP server agents can use, named with {@link Agent#mcpServer(McpServer)}.
 *
 * <pre>{@code
 * SecretRef token = project.secret("docsToken", "DOCS_MCP_TOKEN");
 * McpServer docs = project.mcpServer("docs").url("https://mcp.example.com").authType(McpServer.AuthType.BEARER_TOKEN)
 *     .authSecret(token);
 * }</pre>
 */
public final class McpServer extends Construct {

  /** How Autessa signs in to the server. */
  public enum AuthType {
    NONE,
    API_KEY,
    BEARER_TOKEN,
    BASIC_AUTH,
    CUSTOM_HEADERS
  }

  /** How Autessa talks to the server. */
  public enum Transport {
    HTTP_SSE,
    STDIO
  }

  private String name;
  private String description;
  private String url;
  private AuthType authType;
  private Transport transport;
  private SecretRef authSecret;

  McpServer(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "mcpServer";
  }

  /** The display name. Defaults to the logical id. */
  public McpServer name(String name) {
    this.name = name;
    return this;
  }

  public McpServer description(String description) {
    this.description = description;
    return this;
  }

  /** The server's address. */
  public McpServer url(String url) {
    String u = Objects.requireNonNull(url, "url").strip();
    String lower = u.toLowerCase(Locale.ROOT);
    if (!lower.startsWith("https://") && !lower.startsWith("http://") && !u.startsWith("{{")) {
      throw new IllegalArgumentException("McpServer " + logicalId() + ": url must start with https:// or http://. Got: " + url);
    }
    this.url = u;
    return this;
  }

  public McpServer authType(AuthType authType) {
    this.authType = authType;
    return this;
  }

  public McpServer transport(Transport transport) {
    this.transport = transport;
    return this;
  }

  /** The secret Autessa signs in with, kept in Autessa Secrets. */
  public McpServer authSecret(SecretRef secret) {
    this.authSecret = secret;
    return this;
  }

  @Override
  List<String> dependencies() {
    return authSecret == null ? List.of() : List.of(authSecret.logicalId());
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (url == null) {
      throw new IllegalArgumentException("McpServer " + logicalId() + " needs a url.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", name != null ? name : logicalId());
    putIfSet(n, "description", description, m);
    n.put("mcpServerUrl", url);
    putIfSet(n, "authType", authType == null ? null : authType.name(), m);
    putIfSet(n, "transportType", transport == null ? null : transport.name(), m);
    if (authSecret != null) {
      n.put("authSecretRef", authSecret.logicalId());
    }
    return n;
  }
}
