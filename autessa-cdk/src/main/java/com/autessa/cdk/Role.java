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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * An AutessaDB role, which table rows and columns people see: {@code
 * project.role("agents").name("Support agents").permissions("TICKETS_READ")}.
 */
public final class Role extends Construct {

  private String name;
  private final List<String> permissions = new ArrayList<>();

  Role(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "role";
  }

  public Role name(String name) {
    this.name = name;
    return this;
  }

  /**
   * Shorthand for table policies: {@code <table>_READ} (every row, read-only) or {@code <table>_WRITE}
   * (every row, writable), where {@code <table>} is a table in this project, or {@code TABLE} for all of
   * them. The build refuses anything else.
   */
  public Role permissions(String... permissions) {
    this.permissions.addAll(Arrays.asList(permissions));
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", displayName());
    if (!permissions.isEmpty()) {
      permissions.forEach(n.putArray("permissions")::add);
    }
    return n;
  }

  /** The role's name in the tenant. */
  public String displayName() {
    return name != null ? name : logicalId();
  }
}
