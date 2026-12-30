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
 * A cut Autessa suggests: a filler word or a long pause.
 *
 * @param word index of the word in {@link RecordingWords#words()}, for a filler word
 * @param count how many words it covers
 */
public record SuggestedCut(Integer word, Integer count, double start, double end) {

  /** As a {@link Cut} to pass to {@link Webinars#saveEdit}. */
  public Cut toCut() {
    return new Cut(start, end);
  }
}
