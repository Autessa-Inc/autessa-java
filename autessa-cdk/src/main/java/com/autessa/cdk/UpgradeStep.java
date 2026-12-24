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
import java.util.Objects;

/**
 * A change to a tenant's existing data that a release needs once, such as filling a new column. Steps run after the
 * deploy, in the order you declare them, once per tenant.
 *
 * <p>The tool gets {@code stepId} and {@code cursor} (empty at first) and does one page. It returns
 * {@code {done: true}} when nothing is left, otherwise the {@code cursor} to continue from; {@code processed} and
 * {@code total} show progress. A page can run twice, so make it safe to repeat. A step that ran never runs again: give
 * the next change a new logical id.
 *
 * <pre>{@code
 * project.upgradeStep("fill-status").tool(fillStatus);
 * }</pre>
 */
public final class UpgradeStep extends Construct {

  private Tool tool;
  private String description;
  private boolean background;
  private boolean newTenants;
  private boolean required;

  UpgradeStep(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "upgradeStep";
  }

  /** The tool that does the work. */
  public UpgradeStep tool(Tool tool) {
    this.tool = Objects.requireNonNull(tool, "tool");
    return this;
  }

  public UpgradeStep description(String description) {
    this.description = description;
    return this;
  }

  /** Let queues marked {@link WorkQueue#pauseForUpgrades()} run while this step does. */
  public UpgradeStep background() {
    this.background = true;
    return this;
  }

  /** Also run where the project is deployed for the first time. */
  public UpgradeStep newTenants() {
    this.newTenants = true;
    return this;
  }

  /**
   * The project's queues take no new work until this step is done. A failed one shows in the app's update status, and a
   * company admin's Update click tries it again.
   */
  public UpgradeStep required() {
    this.required = true;
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (tool == null) {
      throw new IllegalArgumentException("Upgrade step " + logicalId() + " needs a tool");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    putIfSet(n, "description", description, m);
    n.put("tool", tool.logicalId());
    putIfSet(n, "background", background ? true : null, m);
    putIfSet(n, "newTenants", newTenants ? true : null, m);
    putIfSet(n, "required", required ? true : null, m);
    return n;
  }
}
