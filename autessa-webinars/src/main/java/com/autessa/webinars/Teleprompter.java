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

/**
 * The speakers' teleprompter: the shared script, and your own notes ({@code null} for an API key's caller).
 */
public record Teleprompter(Script script, Script notes) {

  /**
   * The shared script, or someone's notes.
   *
   * @param kind {@code SCRIPT} or {@code NOTES}
   * @param version 0 while nothing was saved yet. Send it back as {@code baseVersion} when you save
   * @param updatedBy who saved it last (the shared script)
   */
  public record Script(String kind, String text, Long version, String updatedAt, String updatedBy) {}
}
