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
 * A short clip of a recording.
 *
 * @param start seconds of the original recording
 * @param end seconds of the original recording
 * @param status {@code PENDING}, {@code READY} or {@code FAILED}
 * @param source {@code GENERATED} or {@code MANUAL}
 * @param captionsBurned false when the vertical clip was made without burned-in captions
 * @param score 0-100, how likely the clip is to perform; {@code null} for clips you made
 * @param scoreReason one line on why, such as "strong hook"; {@code null} with no score
 */
public record Clip(
    String id,
    String recordingId,
    double start,
    double end,
    double durationSeconds,
    String title,
    String hook,
    String description,
    String caption,
    List<String> hashtags,
    String speakerName,
    String status,
    String source,
    Boolean captionsBurned,
    String thumbnailUrl,
    String verticalUrl,
    Integer score,
    String scoreReason) {

  public Clip {
    hashtags = hashtags == null ? List.of() : List.copyOf(hashtags);
  }
}
