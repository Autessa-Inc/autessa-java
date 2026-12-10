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

package com.autessa.rag;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What to search: a table (by its semantic column) or a Drive.
 *
 * <pre>{@code
 * SearchRequest.table("tbl_123", "late fee policy").column("body").topK(5)
 * SearchRequest.drive("drv_456", "late fee policy").filter("path", "/Policies")
 * }</pre>
 */
public final class SearchRequest {

  /** Where the search runs. */
  public enum Source {
    TABLE,
    DRIVE
  }

  private final Source source;
  private final String id;
  private final String query;
  private String column;
  private int topK = 10;
  private Double scoreThreshold;
  private final Map<String, Object> filters = new LinkedHashMap<>();

  private SearchRequest(Source source, String id, String query) {
    this.source = source;
    this.id = Objects.requireNonNull(id, "id");
    this.query = Objects.requireNonNull(query, "query");
  }

  /** Searches a table. Name the column to search with {@link #column(String)}. */
  public static SearchRequest table(String tableId, String query) {
    return new SearchRequest(Source.TABLE, tableId, query);
  }

  /** Searches every file in a Drive. */
  public static SearchRequest drive(String driveId, String query) {
    return new SearchRequest(Source.DRIVE, driveId, query);
  }

  /** Table searches: the vectorized column to search. Required for tables. */
  public SearchRequest column(String column) {
    this.column = column;
    return this;
  }

  /** How many hits to return. Default 10. */
  public SearchRequest topK(int topK) {
    this.topK = topK;
    return this;
  }

  /** Table searches: drop hits scoring below this. */
  public SearchRequest scoreThreshold(double threshold) {
    this.scoreThreshold = threshold;
    return this;
  }

  /**
   * Narrows the hits. On a Drive, {@code path}, {@code glob} and {@code mode} (hybrid, lexical,
   * semantic, keyword) are applied by the server. Any other key keeps only hits whose metadata has
   * that exact value.
   */
  public SearchRequest filter(String key, Object value) {
    filters.put(key, value);
    return this;
  }

  public Source source() {
    return source;
  }

  public String id() {
    return id;
  }

  public String query() {
    return query;
  }

  public String column() {
    return column;
  }

  public int topK() {
    return topK;
  }

  public Double scoreThreshold() {
    return scoreThreshold;
  }

  public Map<String, Object> filters() {
    return Collections.unmodifiableMap(filters);
  }
}
