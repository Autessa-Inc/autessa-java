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

import java.util.Map;

/** Someone who filled in a shared recording's form. */
public record RecordingViewer(
    String name,
    String email,
    Map<String, String> answers,
    Boolean marketingOptIn,
    Integer views,
    String firstViewedAt,
    String lastViewedAt) {

  public RecordingViewer {
    answers = answers == null ? Map.of() : Map.copyOf(answers);
  }
}
