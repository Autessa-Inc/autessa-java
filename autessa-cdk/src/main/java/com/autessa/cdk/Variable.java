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
import java.util.regex.Pattern;

/**
 * A value that changes per stage (model size, greeting, an owner's email). Use {@link #ref()}
 * anywhere a string goes; each stage's value comes from {@code autessa.stages.yaml}.
 *
 * <pre>{@code
 * Variable model = project.variable("model").defaultValue("small");
 * project.agent("support").model(model.ref());
 * }</pre>
 */
public final class Variable {

  private static final Pattern NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");

  private final String name;
  private String description;
  private Boolean required;
  private Object defaultValue;
  private Boolean sensitive;

  Variable(String name) {
    if (!NAME.matcher(name).matches()) {
      throw new IllegalArgumentException(
          "Variable name '" + name + "' is not valid: start with a letter, then letters, digits or '_'.");
    }
    this.name = name;
  }

  public String name() {
    return name;
  }

  /** The placeholder, {@code {{<name>}}, replaced with the stage's value at diff and deploy. */
  public String ref() {
    return "{{" + name + "}}";
  }

  public Variable description(String description) {
    this.description = description;
    return this;
  }

  /** Fail the deploy when a stage does not set it and there is no default. */
  public Variable required() {
    this.required = true;
    return this;
  }

  public Variable defaultValue(Object value) {
    this.defaultValue = value;
    return this;
  }

  /** Hide the value in diff output. */
  public Variable sensitive() {
    this.sensitive = true;
    return this;
  }

  boolean isSensitive() {
    return Boolean.TRUE.equals(sensitive);
  }

  ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    Construct.putIfSet(n, "description", description, m);
    Construct.putIfSet(n, "required", required, m);
    if (defaultValue != null) {
      n.put("defaultValue", String.valueOf(defaultValue));
    }
    return n;
  }
}
