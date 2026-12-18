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
 * What {@code publish} did: the listing version a stage was published as.
 *
 * @param stage the stage published, as output names it
 * @param templateId the listing's id, or null
 * @param slug the listing's slug
 * @param version the version published (or the one it already had)
 * @param created whether this publish created the listing
 * @param unchanged whether the listing already had this version, so nothing changed
 * @param release {@code DRAFT}, {@code COMPANY} or {@code REVIEW}, or null
 * @param reviewStatus the review status after a {@code review} release, such as {@code PENDING_REVIEW}, or null
 * @param deploymentId the stage's deployment the version was made from, or null
 * @param resourceCount how many resources the version has, or null
 * @param warnings what the server noted, such as resources a listing can't carry
 */
public record PublishResult(
    String stage,
    String templateId,
    String slug,
    String version,
    boolean created,
    boolean unchanged,
    String release,
    String reviewStatus,
    String deploymentId,
    Integer resourceCount,
    List<String> warnings) {

  public PublishResult {
    warnings = warnings == null ? List.of() : List.copyOf(warnings);
  }

  /** Reads the server's response to {@code POST /clients/deploy/marketplace/publish}. */
  public static PublishResult from(String stage, JsonNode r) {
    List<String> warnings = new ArrayList<>();
    r.path("warnings").forEach(w -> warnings.add(w.isTextual() ? w.asText() : w.toString()));
    return new PublishResult(
        stage,
        text(r, "templateId"),
        text(r, "slug"),
        text(r, "version"),
        r.path("created").asBoolean(false),
        r.path("unchanged").asBoolean(false),
        text(r, "release"),
        text(r, "reviewStatus"),
        text(r, "deploymentId"),
        r.path("resourceCount").isNumber() ? r.path("resourceCount").asInt() : null,
        warnings);
  }

  private static String text(JsonNode r, String key) {
    JsonNode v = r.get(key);
    return v == null || v.isNull() ? null : v.asText();
  }
}
