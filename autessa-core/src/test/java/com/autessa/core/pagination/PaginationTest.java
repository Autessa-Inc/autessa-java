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

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.autessa.core.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PaginationTest {

  private final ObjectMapper mapper = Json.newMapper();

  private JsonNode json(String s) {
    try {
      return mapper.readTree(s);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void afterNextStyle() {
    List<String> tokens = new ArrayList<>();
    Paginator<String> p =
        Pagination.afterNext(
            after -> {
              tokens.add(String.valueOf(after));
              return after == null
                  ? json("{\"jobs\":[{\"jobId\":\"a\"},{\"jobId\":\"b\"}],\"next\":\"t1\"}")
                  : json("{\"jobs\":[{\"jobId\":\"c\"}],\"next\":null}");
            },
            "jobs",
            n -> n.get("jobId").asText());
    assertEquals(List.of("a", "b", "c"), p.toList());
    assertEquals(List.of("null", "t1"), tokens);
  }

  @Test
  void pageNumberStyleStartsAtZero() {
    List<Integer> asked = new ArrayList<>();
    Paginator<Integer> p =
        Pagination.pageNumbers(
            page -> {
              asked.add(page);
              int start = page * 2;
              String items = start == 4 ? "[4]" : "[" + start + "," + (start + 1) + "]";
              return json("{\"items\":" + items + ",\"page\":" + page + ",\"pageSize\":2,\"totalCount\":5}");
            },
            "items",
            JsonNode::asInt);
    assertEquals(List.of(0, 1, 2, 3, 4), p.toList());
    assertEquals(List.of(0, 1, 2), asked);
  }

  @Test
  void nextCursorWithHasMore() {
    Paginator<String> p =
        Pagination.nextCursor(
            cursor ->
                cursor == null
                    ? json("{\"rows\":[{\"id\":1}],\"nextCursor\":\"c2\",\"hasMore\":true}")
                    : json("{\"rows\":[{\"id\":2}],\"nextCursor\":\"c3\",\"hasMore\":false}"),
            "rows",
            n -> n.get("id").asText());
    assertEquals(List.of("1", "2"), p.toList());
  }

  @Test
  void newCursorStyleWithoutHasMore() {
    Paginator<String> p =
        Pagination.nextCursor(
            cursor ->
                cursor == null
                    ? json("{\"items\":[\"x\"],\"nextCursor\":\"n\"}")
                    : json("{\"items\":[\"y\"]}"),
            "items",
            JsonNode::asText);
    assertEquals(List.of("x", "y"), p.toList());
  }

  @Test
  void repeatedTokenStops() {
    Paginator<String> p =
        Pagination.nextCursor(c -> json("{\"items\":[\"same\"],\"nextCursor\":\"loop\"}"), "items", JsonNode::asText);
    assertEquals(List.of("same", "same"), p.toList());
  }

  @Test
  void takeFetchesOnlyWhatItNeeds() {
    int[] calls = {0};
    Paginator<Integer> p =
        new Paginator<>(
            token -> {
              calls[0]++;
              int n = token == null ? 0 : Integer.parseInt(token);
              return new Page<>(List.of(n, n + 1), String.valueOf(n + 2));
            });
    assertEquals(List.of(0, 1, 2), p.take(3));
    assertEquals(2, calls[0]);
    assertEquals(4, p.stream().limit(4).count());
  }
}
