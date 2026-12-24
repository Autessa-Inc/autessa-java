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
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A resource in your project. Every construct has a {@link #logicalId()}: a stable name, unique in
 * the project, that deploys match on. Renaming a logical id means "delete the old one, create a new
 * one", so pick ids you can keep.
 */
public abstract class Construct {

  private static final Pattern LOGICAL_ID = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{0,127}$");

  private final String logicalId;

  protected Construct(String logicalId) {
    Objects.requireNonNull(logicalId, "logicalId");
    if (!LOGICAL_ID.matcher(logicalId).matches()) {
      throw new IllegalArgumentException(
          "Logical id '" + logicalId + "' is not valid: start with a letter, then use letters, digits, '_' or '-'"
              + " (at most 128 characters).");
    }
    this.logicalId = logicalId;
  }

  public final String logicalId() {
    return logicalId;
  }

  /**
   * The token for this resource's tenant id in a script or an app file: {@code {{ref:<logicalId>}}}. The
   * deploy fills it in once everything exists, so tools can call each other in a circle.
   */
  public final String idRef() {
    return "{{ref:" + logicalId + "}}";
  }

  /** The kind shown in diffs, such as {@code table} or {@code agent}. */
  public abstract String kind();

  /**
   * The logical ids this construct needs deployed first. The build writes them to the manifest's {@code
   * resourceDependencies}, for the kinds the deploy orders that way.
   */
  List<String> dependencies() {
    return List.of();
  }

  /** This construct as a Manifest v2 entry. */
  protected abstract ObjectNode toManifest(ObjectMapper mapper);

  @Override
  public String toString() {
    return kind() + " " + logicalId;
  }

  static void putIfSet(ObjectNode node, String field, Object value, ObjectMapper mapper) {
    if (value != null) {
      node.set(field, mapper.valueToTree(value));
    }
  }
}
