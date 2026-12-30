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
 * Everything an editor needs: the words, a link to the video, suggested cuts and the current edit.
 *
 * @param videoUrl a one-hour link to the original video
 * @param edit the current edit, or {@code null}
 * @param editCurrent the edit shown is the one the public listing plays
 * @param enhanceAudio your choice to enhance the recording's sound
 */
public record RecordingWords(
    List<TimedWord> words,
    String videoUrl,
    Double durationSeconds,
    Suggestions suggestions,
    RecordingEdit edit,
    Boolean editCurrent,
    Boolean enhanceAudio) {

  public RecordingWords {
    words = words == null ? List.of() : List.copyOf(words);
    suggestions = suggestions == null ? new Suggestions(null, null, null, null) : suggestions;
  }

  /** Suggested cuts: filler words, long pauses, and silence to trim at the start and end. */
  public record Suggestions(List<SuggestedCut> fillers, List<SuggestedCut> pauses, Double trimStart, Double trimEnd) {

    public Suggestions {
      fillers = fillers == null ? List.of() : List.copyOf(fillers);
      pauses = pauses == null ? List.of() : List.copyOf(pauses);
    }
  }
}
