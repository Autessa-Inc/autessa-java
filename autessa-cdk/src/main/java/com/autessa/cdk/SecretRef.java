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
 * A secret your resources need, by name only. Values never go in code or the manifest: set them in
 * Autessa (Secrets) for each tenant. Deploy checks the secret exists in the target tenant and fails
 * clearly when it does not; it never creates a secret or reads its value.
 *
 * <pre>{@code
 * SecretRef token = project.secret("crmToken", "CRM_API_TOKEN");
 * project.phoneNumber("line").routeToExternalAgent(
 *     PhoneNumber.externalAgent("wss://agent.example.com/calls", "TEXT").authSecret(token));
 * }</pre>
 *
 * <p>Other fields reference it as {@link #ref()} ({@code {{secret:<logicalId>}}}).
 */
public final class SecretRef extends Construct {

  private final String name;
  private String description;

  SecretRef(String logicalId, String name) {
    super(logicalId);
    if (Objects.requireNonNull(name, "secret name").isBlank()) {
      throw new IllegalArgumentException("Secret " + logicalId + " needs the name it has in Autessa Secrets");
    }
    this.name = name;
  }

  @Override
  public String kind() {
    return "secretRef";
  }

  /** The secret's name in Autessa Secrets. */
  public String name() {
    return name;
  }

  public SecretRef description(String description) {
    this.description = description;
    return this;
  }

  /** The placeholder other fields use for this secret: {@code {{secret:<logicalId>}}}. */
  public String ref() {
    return "{{secret:" + logicalId() + "}}";
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    n.put("name", name);
    putIfSet(n, "description", description, m);
    return n;
  }
}
