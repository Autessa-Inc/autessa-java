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
 * An edit of a recording.
 *
 * @param status {@code PENDING}, {@code READY}, {@code FAILED} or {@code CANCELLED}
 * @param cuts the ranges cut, in seconds of the original
 * @param silences the ranges muted instead of cut, in seconds of the original
 * @param fillerMode {@code CUT} or {@code SILENCE}: how filler words were taken out
 * @param enhanceAudio it is (or is being) rendered with the enhanced sound
 */
public record RecordingEdit(
    String id,
    int version,
    String status,
    List<Cut> cuts,
    List<Cut> silences,
    String fillerMode,
    Boolean enhanceAudio,
    Double trimStart,
    Double trimEnd,
    Double durationSeconds,
    String createdAt,
    String readyAt) {

  public RecordingEdit {
    cuts = cuts == null ? List.of() : List.copyOf(cuts);
    silences = silences == null ? List.of() : List.copyOf(silences);
  }
}
