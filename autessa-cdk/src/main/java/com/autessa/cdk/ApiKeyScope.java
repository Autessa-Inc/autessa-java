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
import java.util.Arrays;

/**
 * A named set of permissions for API keys, so keys you create later can be limited to just these
 * resources: {@code project.apiKeyScope("website").name("Website widget").allow(support, "USE")}.
 */
public final class ApiKeyScope extends Construct {

  private String name;
  private final ObjectMapper mapper = new ObjectMapper();
  private final ArrayNode grants = mapper.createArrayNode();

  ApiKeyScope(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "apiKeyScope";
  }

  public ApiKeyScope name(String name) {
    this.name = name;
    return this;
  }

  /** Lets keys with this scope do these things on a resource. */
  public ApiKeyScope allow(Construct resource, String... permissions) {
    ObjectNode g = grants.addObject();
    g.put("resource", resource.logicalId());
    ArrayNode p = g.putArray("permissions");
    Arrays.stream(permissions).forEach(p::add);
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("keyName", name != null ? name : logicalId());
    java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
    grants.forEach(g -> ids.add(g.path("resource").asText()));
    com.fasterxml.jackson.databind.node.ArrayNode resources = n.putArray("resources");
    ids.forEach(resources::add);
    return n;
  }
}
