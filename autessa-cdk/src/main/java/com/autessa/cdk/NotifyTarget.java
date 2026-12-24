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
 * A named place the project's scripts send notices to: an outbound webhook, signed and retried with backoff. The project
 * names it; the company sets its https address in the tenant, through a script of one of the admin tools
 * ({@code notify.setUrl}). A deploy never sets or reads the address.
 *
 * <pre>{@code
 * project.notifyTarget("order-events").description("Where order updates go").senderTools(ship).adminTools(settings);
 * }</pre>
 *
 * <p>The receiver checks {@code X-Autessa-Signature} against {@code X-Autessa-Timestamp} and the raw body with
 * {@code com.autessa.core.webhooks.Webhooks.verify}, and drops repeats by {@code X-Autessa-Delivery}.
 */
public final class NotifyTarget extends Construct {

  static final int MAX_TOOLS = 50;
  static final int MAX_DESCRIPTION = 500;

  private String description;
  private final List<Tool> senderTools = new ArrayList<>();
  private final List<Tool> adminTools = new ArrayList<>();

  NotifyTarget(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "notifyTarget";
  }

  /** What it is for, shown to whoever sets the address. At most 500 characters. */
  public NotifyTarget description(String description) {
    if (description != null && description.trim().length() > MAX_DESCRIPTION) {
      throw new IllegalArgumentException(
          "Notify target " + logicalId() + ": description is at most " + MAX_DESCRIPTION + " characters.");
    }
    this.description = description;
    return this;
  }

  /** Tools whose scripts may send to it ({@code notify.send}). */
  public NotifyTarget senderTools(Tool... tools) {
    add(senderTools, "senderTools", tools);
    return this;
  }

  /** Tools whose scripts may set, clear and re-key its address ({@code notify.setUrl}). They may send too. */
  public NotifyTarget adminTools(Tool... tools) {
    add(adminTools, "adminTools", tools);
    return this;
  }

  private void add(List<Tool> list, String field, Tool... tools) {
    for (Tool t : tools) {
      Objects.requireNonNull(t, field);
      if (list.stream().anyMatch(x -> x.logicalId().equals(t.logicalId()))) {
        throw new IllegalArgumentException(
            "Notify target " + logicalId() + ": " + field + " names tool " + t.logicalId() + " twice.");
      }
      list.add(t);
    }
    if (list.size() > MAX_TOOLS) {
      throw new IllegalArgumentException(
          "Notify target " + logicalId() + ": " + field + " is a list of up to " + MAX_TOOLS + " project tools.");
    }
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (senderTools.isEmpty() && adminTools.isEmpty()) {
      throw new IllegalArgumentException("Notify target " + logicalId() + " needs senderTools, the project tools that send"
          + " to it, or adminTools, the ones that set its address.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    if (description != null && !description.isBlank()) {
      n.put("description", description.trim());
    }
    if (!senderTools.isEmpty()) {
      ArrayNode a = n.putArray("senderTools");
      senderTools.forEach(t -> a.add(t.logicalId()));
    }
    if (!adminTools.isEmpty()) {
      ArrayNode a = n.putArray("adminTools");
      adminTools.forEach(t -> a.add(t.logicalId()));
    }
    return n;
  }
}
