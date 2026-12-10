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
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A scoped app or site key. A deploy makes it as the admin deploying and seals it in a Secret; nobody sees the value.
 *
 * <pre>{@code
 * project.appKey("site-key")
 *     .secretName("portal-site-key")
 *     .allowedHost("api.autessa.com")
 *     .boundTool(getLogo)
 *     .scope(assets, "READ")
 *     .rateLimitPerMinute(600);
 * }</pre>
 */
public final class AppKey extends Construct {

  private record Scope(Construct resource, List<String> operations) {}

  private String name;
  private String secretName;
  private final List<String> allowedHosts = new ArrayList<>();
  private final List<Tool> boundTools = new ArrayList<>();
  private final List<Scope> scopes = new ArrayList<>();
  private Integer rateLimitPerMinute;
  private Integer rateLimitPerDay;
  private String rotation;

  AppKey(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "appKey";
  }

  public AppKey name(String name) {
    this.name = name;
    return this;
  }

  /** The SEALED Secret the deploy puts the key in. */
  public AppKey secretName(String secretName) {
    this.secretName = secretName;
    return this;
  }

  /** A host the sealed key may be sent to. */
  public AppKey allowedHost(String host) {
    allowedHosts.add(Objects.requireNonNull(host, "host"));
    return this;
  }

  /** A tool that may use the sealed key. */
  public AppKey boundTool(Tool tool) {
    boundTools.add(Objects.requireNonNull(tool, "tool"));
    return this;
  }

  /** Something the key may reach. A table needs its operations: {@code READ}, {@code WRITE}, {@code DELETE}. */
  public AppKey scope(Construct resource, String... operations) {
    scopes.add(new Scope(Objects.requireNonNull(resource, "resource"), List.of(operations)));
    return this;
  }

  public AppKey rateLimitPerMinute(int limit) {
    this.rateLimitPerMinute = limit;
    return this;
  }

  public AppKey rateLimitPerDay(int limit) {
    this.rateLimitPerDay = limit;
    return this;
  }

  /** Any label. Change it to make a new key. */
  public AppKey rotation(String rotation) {
    this.rotation = rotation;
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (secretName == null || secretName.isBlank()) {
      throw new IllegalArgumentException("App key " + logicalId() + " needs a secretName");
    }
    if (allowedHosts.isEmpty()) {
      throw new IllegalArgumentException("App key " + logicalId() + " needs an allowedHost");
    }
    if (boundTools.isEmpty()) {
      throw new IllegalArgumentException("App key " + logicalId() + " needs a boundTool");
    }
    if (scopes.isEmpty()) {
      throw new IllegalArgumentException("App key " + logicalId() + " needs a scope");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    putIfSet(n, "name", name, m);
    n.put("secretName", secretName);
    ArrayNode hosts = n.putArray("allowedHosts");
    allowedHosts.forEach(hosts::add);
    ArrayNode tools = n.putArray("boundTools");
    boundTools.forEach(t -> tools.add(t.logicalId()));
    ArrayNode list = n.putArray("scopes");
    for (Scope s : scopes) {
      ObjectNode o = list.addObject().put("ref", s.resource().logicalId());
      if (!s.operations().isEmpty()) {
        ArrayNode ops = o.putArray("operations");
        s.operations().forEach(ops::add);
      }
    }
    putIfSet(n, "rateLimitPerMinute", rateLimitPerMinute, m);
    putIfSet(n, "rateLimitPerDay", rateLimitPerDay, m);
    putIfSet(n, "rotation", rotation, m);
    return n;
  }
}
