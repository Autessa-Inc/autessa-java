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
 * A recording's translations and the languages you can pick.
 *
 * @param hasCaptions the recording has captions to translate
 * @param hasTranscript the recording has a transcript to translate
 * @param shownVersion the version the public listing shows: {@code ORIGINAL} or {@code EDITED}
 */
public record TranslationsResponse(
    List<Language> languages,
    List<Translation> translations,
    Boolean hasCaptions,
    Boolean hasTranscript,
    String shownVersion) {

  public TranslationsResponse {
    languages = languages == null ? List.of() : List.copyOf(languages);
    translations = translations == null ? List.of() : List.copyOf(translations);
  }

  /** A language a recording can be translated into: a code such as {@code es} and its name. */
  public record Language(String code, String name) {}

  /**
   * One language's translation.
   *
   * @param version {@code ORIGINAL} (the recording) or {@code EDITED} (the published edit)
   * @param status {@code PENDING}, {@code READY} or {@code FAILED}
   * @param current for EDITED: it is of the edit published now (otherwise the newer one is being translated)
   */
  public record Translation(
      String language,
      String name,
      String version,
      String status,
      String error,
      Boolean captions,
      Boolean transcript,
      Boolean current,
      String updatedAt) {}
}
