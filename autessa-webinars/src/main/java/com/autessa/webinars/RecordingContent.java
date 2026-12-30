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
 * What Autessa made from a recording: summary, chapters, takeaways, content per speaker, and short clips.
 *
 * @param status {@code NONE}, {@code PENDING}, {@code READY} or {@code FAILED}
 * @param truncated the transcript was too long to read whole; the end was left out
 */
public record RecordingContent(
    String status,
    String error,
    String summary,
    List<String> takeaways,
    List<Chapter> chapters,
    List<SpeakerContent> speakers,
    Boolean truncated,
    List<Clip> clips,
    String videoUrl,
    Boolean editable) {

  public RecordingContent {
    takeaways = takeaways == null ? List.of() : List.copyOf(takeaways);
    chapters = chapters == null ? List.of() : List.copyOf(chapters);
    speakers = speakers == null ? List.of() : List.copyOf(speakers);
    clips = clips == null ? List.of() : List.copyOf(clips);
  }

  /** A chapter and where it starts, in seconds of the original recording. */
  public record Chapter(String title, double start) {}
}
