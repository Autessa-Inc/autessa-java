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
package com.autessa.cdk.deploy;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;

/**
 * What removing a whole project from a stage would do: the server's answer to {@code POST /clients/deploy/remove/preview}.
 * The removal sends {@link #fingerprint()} back, and the server refuses one that would do anything else.
 *
 * @param project the project
 * @param stage the stage
 * @param fingerprint what the removal must send; it covers exactly these steps
 * @param steps each step, in the order it runs
 * @param nothingToRemove the project has nothing left in the stage, so a removal changes nothing
 * @param deletesData some step deletes data people may have written
 * @param needsOperatorApproval the deploy key is kept by Autessa operators: an operator approves this fingerprint before
 *     the removal runs
 * @param warnings what the server noted
 */
public record RemovalPreview(
    String project,
    String stage,
    String fingerprint,
    List<Step> steps,
    boolean nothingToRemove,
    boolean deletesData,
    boolean needsOperatorApproval,
    List<String> warnings) {

  /**
   * One step of a removal.
   *
   * @param kind the resource kind, such as {@code tables}
   * @param logicalId the resource
   * @param action {@code REMOVE} deletes it (a deploy key: revokes it); {@code RELEASE} leaves it in the tenant and stops
   *     tracking it; {@code FORGET} stops tracking what is already gone or is the company's; {@code KEEP} changes nothing
   * @param rows rows in a table, items on a queue, or project rows; null when not counted
   * @param note what the server says about it, or null
   * @param destructive it deletes data people may have written
   */
  public record Step(String kind, String logicalId, String action, Long rows, String note, boolean destructive) {}

  public RemovalPreview {
    steps = steps == null ? List.of() : List.copyOf(steps);
    warnings = warnings == null ? List.of() : List.copyOf(warnings);
  }

  /** Reads the server's response. */
  public static RemovalPreview from(JsonNode r) {
    List<Step> steps = new ArrayList<>();
    for (JsonNode s : r.path("steps")) {
      steps.add(new Step(text(s, "kind"), text(s, "logicalId"), text(s, "action"),
          s.path("rows").isNumber() ? s.path("rows").asLong() : null, text(s, "note"), s.path("destructive").asBoolean(false)));
    }
    List<String> warnings = new ArrayList<>();
    r.path("warnings").forEach(w -> warnings.add(w.isTextual() ? w.asText() : w.toString()));
    return new RemovalPreview(text(r, "project"), text(r, "stage"), text(r, "fingerprint"), steps,
        r.path("nothingToRemove").asBoolean(false), r.path("deletesData").asBoolean(false),
        r.path("needsOperatorApproval").asBoolean(false), warnings);
  }

  /** The steps as lines, each destructive one marked {@code DELETES DATA}. */
  public String print(String label) {
    StringBuilder sb = new StringBuilder();
    long destructive = steps.stream().filter(Step::destructive).count();
    sb.append("Removing project ").append(project).append(" from ").append(label).append(": ").append(steps.size())
        .append(steps.size() == 1 ? " step" : " steps");
    if (destructive > 0) {
      sb.append(", ").append(destructive).append(" of them DELETES DATA");
    }
    sb.append('\n');
    for (Step s : steps) {
      sb.append(String.format("  %-8s %-18s %-24s", s.action() == null ? "" : s.action(), s.kind() == null ? "" : s.kind(),
          s.logicalId() == null ? "" : s.logicalId()));
      if (s.rows() != null) {
        sb.append(' ').append(s.rows()).append(s.rows() == 1 ? " row" : " rows");
      }
      if (s.note() != null && !s.note().isBlank()) {
        sb.append("  ").append(s.note());
      }
      if (s.destructive()) {
        sb.append("   DELETES DATA");
      }
      sb.append('\n');
    }
    for (String w : warnings) {
      sb.append("  note: ").append(w).append('\n');
    }
    if (needsOperatorApproval) {
      sb.append("  An Autessa operator must approve this removal before it runs.\n");
    }
    return sb.toString().stripTrailing();
  }

  private static String text(JsonNode r, String key) {
    JsonNode v = r.get(key);
    return v == null || v.isNull() ? null : v.asText();
  }
}
