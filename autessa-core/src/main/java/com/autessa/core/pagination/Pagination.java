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

package com.autessa.core.pagination;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntFunction;

/**
 * Builds a {@link Paginator} for each paging style the Autessa API uses. Feature libraries use these;
 * you only need them when calling an endpoint directly.
 */
public final class Pagination {

  private Pagination() {}

  /**
   * Call redaction style: the response has {@code {<itemsField>: [...], next: "token"}} and the next
   * page is requested with {@code ?after=token}.
   *
   * @param fetch fetches a page given the {@code after} token ({@code null} first)
   */
  public static <T> Paginator<T> afterNext(
      Function<String, JsonNode> fetch, String itemsField, Function<JsonNode, T> convert) {
    return new Paginator<>(
        after -> {
          JsonNode page = fetch.apply(after);
          return new Page<>(items(page, itemsField, convert), text(page, "next"));
        });
  }

  /**
   * Page-number style (evaluations): {@code ?page=&pageSize=} with {@code page}, {@code pageSize}
   * and {@code totalCount} in the response. Pages start at 0.
   *
   * @param fetch fetches the given page number
   */
  public static <T> Paginator<T> pageNumbers(
      IntFunction<JsonNode> fetch, String itemsField, Function<JsonNode, T> convert) {
    return new Paginator<>(
        token -> {
          int pageNo = token == null ? 0 : Integer.parseInt(token);
          JsonNode page = fetch.apply(pageNo);
          List<T> items = items(page, itemsField, convert);
          int current = page.path("page").isNumber() ? page.get("page").asInt() : pageNo;
          int size = page.path("pageSize").isNumber() ? page.get("pageSize").asInt() : items.size();
          long total = page.path("totalCount").isNumber() ? page.get("totalCount").asLong() : -1;
          boolean more =
              !items.isEmpty() && size > 0 && (total < 0 ? items.size() >= size : (long) (current + 1) * size < total);
          return new Page<>(items, more ? String.valueOf(current + 1) : null);
        });
  }

  /**
   * Cursor style (AutessaDB, Drive and every new endpoint): the response has {@code nextCursor} and,
   * on older endpoints, {@code hasMore}. The cursor goes back in the next request.
   *
   * @param fetch fetches a page given the cursor ({@code null} first)
   */
  public static <T> Paginator<T> nextCursor(
      Function<String, JsonNode> fetch, String itemsField, Function<JsonNode, T> convert) {
    return new Paginator<>(
        cursor -> {
          JsonNode page = fetch.apply(cursor);
          String next = text(page, "nextCursor");
          JsonNode hasMore = page.get("hasMore");
          if (hasMore != null && hasMore.isBoolean() && !hasMore.asBoolean()) {
            next = null;
          }
          return new Page<>(items(page, itemsField, convert), next);
        });
  }

  private static <T> List<T> items(JsonNode page, String field, Function<JsonNode, T> convert) {
    List<T> out = new ArrayList<>();
    JsonNode arr = page == null ? null : page.get(field);
    if (arr != null && arr.isArray()) {
      for (JsonNode n : arr) {
        out.add(convert.apply(n));
      }
    }
    return out;
  }

  private static String text(JsonNode node, String field) {
    if (node == null) {
      return null;
    }
    JsonNode v = node.get(field);
    return v == null || v.isNull() || v.asText().isEmpty() ? null : v.asText();
  }
}
