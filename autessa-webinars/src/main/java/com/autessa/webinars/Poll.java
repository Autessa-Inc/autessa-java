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

package com.autessa.webinars;

import java.util.List;

/**
 * A poll and its results.
 *
 * @param status {@code DRAFT}, {@code OPEN} or {@code CLOSED}
 * @param resultsVisibility {@code LIVE} or {@code CLOSED}
 * @param counts votes for each option, or {@code null} when not shown
 */
public record Poll(
    String id,
    String question,
    List<String> options,
    String status,
    String resultsVisibility,
    List<Integer> counts,
    Integer totalVotes,
    String createdAt,
    String openedAt,
    String closedAt) {

  public Poll {
    options = options == null ? List.of() : List.copyOf(options);
  }
}
