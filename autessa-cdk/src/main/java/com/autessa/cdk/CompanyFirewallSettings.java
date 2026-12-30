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
import java.util.Map;

/**
 * The Company Firewall Settings: how people verify who they are, for every agent in the company. One per project, and only a
 * company admin can deploy them. A setting that isn't here has its default. A passphrase itself is never here: add it in Autessa, and
 * give its name in {@code passphrase}. An agent leaves out a way that doesn't fit it with {@code verification.skipMethods} in its firewall
 * config.
 *
 * <pre>{@code
 * project.companyFirewallSettings("Security", Map.of(
 *     "wordOfTheDay", Map.of("status", "ON", "timeZone", "America/New_York"),
 *     "methods", List.of("AUTHENTICATOR_CODE", "WORD_OF_THE_DAY")));
 * }</pre>
 *
 * <p>Taken out of the project, a deploy with prune puts every setting back to its default, unless the company had them before the project.
 */
public final class CompanyFirewallSettings extends Construct {

  private final ObjectNode settings;

  CompanyFirewallSettings(String logicalId, Map<String, ?> settings) {
    super(logicalId);
    String where = "CompanyFirewallSettings " + logicalId + ": ";
    this.settings = FirewallChecks.tree(where, settings, new ObjectMapper());
    FirewallChecks.refuse(where, FirewallChecks.companyFirewallProblems(this.settings));
  }

  @Override
  public String kind() {
    return "companyFirewallSettings";
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.set("settings", settings.deepCopy());
    return n;
  }
}
