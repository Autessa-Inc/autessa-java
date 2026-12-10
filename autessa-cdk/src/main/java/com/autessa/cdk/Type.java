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

/**
 * A shared AutessaScript type, defined in a {@code .as} file and kept in the tenant's script library
 * under its name. The build hashes the source file and ships it with the deploy, like a tool's source.
 *
 * <pre>{@code
 * project.type("Order").description("An order line").source("types/order.as");
 * }</pre>
 */
public final class Type extends Construct {

  private String name;
  private String description;
  private String source;
  private String script;

  Type(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "type";
  }

  /** The library name; the logical id when not set. */
  public Type name(String name) {
    this.name = name;
    return this;
  }

  public Type description(String description) {
    this.description = description;
    return this;
  }

  /** The {@code .as} file, relative to the project folder (for example {@code types/order.as}). */
  public Type source(String path) {
    this.source = path;
    this.script = null;
    return this;
  }

  /** The source written inline, instead of a file. */
  public Type script(String script) {
    this.script = script;
    this.source = null;
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", name != null ? name : logicalId());
    putIfSet(n, "description", description, m);
    if (source != null) {
      n.putObject("source").put("path", source);
    }
    putIfSet(n, "script", script, m);
    return n;
  }
}
