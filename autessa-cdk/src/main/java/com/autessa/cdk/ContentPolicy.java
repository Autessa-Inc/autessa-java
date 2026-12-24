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

/** What a deploy does to a column of a {@link Content} row that is already in the tenant. */
public enum ContentPolicy {
  /** The tenant is offered each new version and accepts, declines or merges it. The default. */
  OFFER,
  /** Follows the project until the tenant edits it. */
  UPDATE_UNLESS_EDITED,
  /** Always the project's value. */
  REPLACE,
  /** Set when the row is added, then never touched. */
  ADD
}
