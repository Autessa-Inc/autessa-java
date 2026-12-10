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

import java.util.Collections;
import java.util.List;

/**
 * One page of results.
 *
 * @param items the page's items
 * @param next the token for the next page, or {@code null} on the last page
 */
public record Page<T>(List<T> items, String next) {

  public Page {
    items = items == null ? Collections.emptyList() : Collections.unmodifiableList(items);
  }

  public boolean hasNext() {
    return next != null && !next.isEmpty();
  }
}
