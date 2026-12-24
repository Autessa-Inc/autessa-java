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
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A connection the company already has, such as a mailbox or a CRM, for tools to use with {@link
 * Tool#connectors}. A deploy never creates one or touches its sign-in: it links to the tenant's connection of this type
 * (and name, when you give one).
 *
 * <pre>{@code
 * ExternalConnector inbox = project.externalConnector("inbox").connectorType("GMAIL").connectorName("Support inbox");
 * project.tool("readMail").source("tools/read-mail.as").connectors(inbox);
 * }</pre>
 */
public final class ExternalConnector extends Construct {

  private static final Pattern TYPE = Pattern.compile("^[A-Z][A-Z0-9_]*$");

  private String connectorType;
  private String connectorName;

  ExternalConnector(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "externalConnector";
  }

  /** The kind of connection, for example {@code GMAIL}, {@code OUTLOOK}, {@code SLACK} or {@code HUBSPOT}. */
  public ExternalConnector connectorType(String type) {
    String t = Objects.requireNonNull(type, "type").strip().toUpperCase(Locale.ROOT);
    if (!TYPE.matcher(t).matches()) {
      throw new IllegalArgumentException("ExternalConnector " + logicalId() + ": \"" + type + "\" is not a connector type,"
          + " such as GMAIL or SLACK.");
    }
    this.connectorType = t;
    return this;
  }

  /** The connection's name in the tenant, when the company has more than one of this type. */
  public ExternalConnector connectorName(String name) {
    this.connectorName = name;
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    if (connectorType == null) {
      throw new IllegalArgumentException("ExternalConnector " + logicalId() + " needs a connectorType, such as GMAIL.");
    }
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    putIfSet(n, "connectorName", connectorName, m);
    n.put("connectorType", connectorType);
    return n;
  }
}
