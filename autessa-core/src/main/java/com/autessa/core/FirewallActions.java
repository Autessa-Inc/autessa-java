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
package com.autessa.core;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;

/**
 * What each firewall action does at each phase, from the API spec this version was built from. The firewall library
 * reads it when an answer carries no instructions; you rarely need it.
 */
public final class FirewallActions {

  private static final JsonNode TABLE = load();

  private FirewallActions() {}

  /** The whole table: {@code phases.<PHASE>.actions.<ACTION>} and {@code texts}. Don't change it. */
  public static JsonNode table() {
    return TABLE;
  }

  private static JsonNode load() {
    try (InputStream in = FirewallActions.class.getResourceAsStream("firewall-actions.json")) {
      if (in == null) {
        throw new IllegalStateException("autessa-core is incomplete: firewall-actions.json is missing from the jar");
      }
      return Json.newMapper().readTree(in);
    } catch (IOException e) {
      throw new IllegalStateException("autessa-core is incomplete: firewall-actions.json can't be read", e);
    }
  }
}
