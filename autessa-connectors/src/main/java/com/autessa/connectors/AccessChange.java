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
package com.autessa.connectors;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Who to share with, and what they get: {@code READ} uses it, {@code WRITE} also changes it, {@code
 * ADMIN} also shares it. A {@code null} level takes their access away.
 */
public record AccessChange(String type, String id, String level) {

  public AccessChange {
    Objects.requireNonNull(type, "type");
    if (!"COMPANY".equals(type) && (id == null || id.isBlank())) throw new IllegalArgumentException("id is required");
  }

  public static AccessChange user(String userId, String level) {
    return new AccessChange("USER", userId, level);
  }

  public static AccessChange team(String teamId, String level) {
    return new AccessChange("TEAM", teamId, level);
  }

  /** Everyone with a company role. */
  public static AccessChange role(String roleId, String level) {
    return new AccessChange("ROLE", roleId, level);
  }

  /** The whole company. */
  public static AccessChange company(String level) {
    return new AccessChange("COMPANY", null, level);
  }

  Map<String, Object> toBody() {
    Map<String, Object> principal = new LinkedHashMap<>();
    principal.put("type", type);
    if (id != null) principal.put("id", id);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("principal", principal);
    body.put("level", level);
    return body;
  }
}
