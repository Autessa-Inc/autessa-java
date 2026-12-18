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
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * {@code autessa.listing.yaml}: the Marketplace listing a stage is published as ({@code publish}). The listing is
 * created the first time, then gets a new version each publish.
 *
 * <pre>
 * slug: support-desk
 * name: Support desk
 * description: Answers support tickets
 * tags: [support]
 * thumbnail: https://img.example.com/cover.png   # or a key from autessa marketplace upload-listing-image
 * screenshots: [https://img.example.com/1.png]
 * audience: PUBLIC                               # PUBLIC (default), ORGANIZATION or PARTNER_CLIENTS
 * </pre>
 *
 * @param slug the listing's slug: 3 to 100 lowercase letters, digits and dashes
 * @param name the listing's name, or null
 * @param description a one-line description, or null
 * @param longDescription the full description, or null
 * @param tags tags, or null
 * @param thumbnail the cover image: a full https URL or an uploaded image key, or null
 * @param screenshots screenshots, the same way, or null
 * @param audience who the listing is for once reviewed: {@code PUBLIC}, {@code ORGANIZATION} or {@code
 *     PARTNER_CLIENTS}, or null for the server default ({@code PUBLIC})
 */
public record Listing(
    String slug,
    String name,
    String description,
    String longDescription,
    List<String> tags,
    String thumbnail,
    List<String> screenshots,
    String audience) {

  /** The file names {@link #load} looks for, in order. */
  public static final List<String> FILES = List.of("autessa.listing.yaml", "autessa.listing.yml");

  private static final Pattern SLUG = Pattern.compile("^[a-z0-9][a-z0-9-]{1,98}[a-z0-9]$");
  private static final List<String> KEYS =
      List.of("slug", "name", "description", "longDescription", "tags", "thumbnail", "screenshots", "audience");
  private static final Set<String> AUDIENCES = Set.of("PUBLIC", "ORGANIZATION", "PARTNER_CLIENTS");

  public Listing {
    tags = tags == null ? null : List.copyOf(tags);
    screenshots = screenshots == null ? null : List.copyOf(screenshots);
  }

  /** How a published version is released. */
  public enum Release {
    /** Private to the company's listing editors (the default). */
    DRAFT,
    /** Shown to the company. */
    COMPANY,
    /** Submitted; public listings wait for Autessa's review. */
    REVIEW;

    /**
     * {@code draft}, {@code company} or {@code review}, any case; null or blank is {@link #DRAFT}.
     *
     * @throws IllegalStateException for anything else
     */
    public static Release parse(String value) {
      if (value == null || value.isBlank()) {
        return DRAFT;
      }
      for (Release r : values()) {
        if (r.name().equalsIgnoreCase(value.strip())) {
          return r;
        }
      }
      throw new IllegalStateException("release must be draft, company or review, not \"" + value + "\".");
    }
  }

  /**
   * Reads {@code autessa.listing.yaml} (or {@code .yml}) from the project folder.
   *
   * @throws IllegalStateException when it is missing or invalid
   */
  public static Listing load(Path projectDir) {
    Path dir = projectDir.toAbsolutePath().normalize();
    Path file = null;
    for (String f : FILES) {
      if (Files.isRegularFile(dir.resolve(f))) {
        file = dir.resolve(f);
        break;
      }
    }
    if (file == null) {
      throw new IllegalStateException(
          "No autessa.listing.yaml in " + dir + ". Add one with at least a slug and a name to publish to the Marketplace.");
    }
    JsonNode doc;
    try {
      doc = new ObjectMapper(new YAMLFactory()).readTree(file.toFile());
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + file + ": " + e.getMessage(), e);
    }
    if (doc == null || doc.isNull() || doc.isMissingNode()) {
      doc = new ObjectMapper().createObjectNode();
    }
    if (!doc.isObject()) {
      throw new IllegalStateException(file + ": expected fields (" + String.join(", ", KEYS) + ").");
    }
    for (var it = doc.fieldNames(); it.hasNext(); ) {
      String k = it.next();
      if (!KEYS.contains(k)) {
        throw new IllegalStateException(file + ": unknown field \"" + k + "\" (fields: " + String.join(", ", KEYS) + ").");
      }
    }
    JsonNode slug = doc.get("slug");
    if (slug == null || !slug.isTextual() || !SLUG.matcher(slug.asText()).matches()) {
      throw new IllegalStateException(
          file + ": slug must be 3 to 100 lowercase letters, digits and dashes, starting and ending with a letter or digit.");
    }
    String audience = text(doc, "audience");
    if (audience != null && !AUDIENCES.contains(audience)) {
      throw new IllegalStateException(file + ": audience must be PUBLIC, ORGANIZATION or PARTNER_CLIENTS.");
    }
    return new Listing(
        slug.asText(),
        text(doc, "name"),
        text(doc, "description"),
        text(doc, "longDescription"),
        strings(doc, "tags", file),
        text(doc, "thumbnail"),
        strings(doc, "screenshots", file),
        audience);
  }

  private static String text(JsonNode doc, String key) {
    JsonNode v = doc.get(key);
    return v == null || v.isNull() ? null : v.isValueNode() ? v.asText() : v.toString();
  }

  private static List<String> strings(JsonNode doc, String key, Path file) {
    JsonNode v = doc.get(key);
    if (v == null || v.isNull()) {
      return null;
    }
    if (!v.isArray()) {
      throw new IllegalStateException(file + ": " + key + " must be a list of strings.");
    }
    List<String> out = new ArrayList<>();
    for (JsonNode x : v) {
      if (!x.isTextual()) {
        throw new IllegalStateException(file + ": " + key + " must be a list of strings.");
      }
      out.add(x.asText());
    }
    return out;
  }
}
