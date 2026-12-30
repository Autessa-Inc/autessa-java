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
 * An edit to save: the ranges to cut, the ranges to mute, and trims, in seconds of the original recording.
 *
 * @param trimStart seconds to drop from the start, or {@code null}
 * @param trimEnd the second to end at, or {@code null}
 * @param silences ranges to mute instead of cut: the picture and timing stay, and their words leave the captions
 *     and transcript
 * @param fillerMode how filler words were taken out, {@code CUT} (the default) or {@code SILENCE}; the editor in
 *     Autessa opens with it again. {@code null} to leave it out
 * @param enhanceAudio render with the enhanced sound; {@code null} keeps the recording's current choice
 */
public record EditInput(
    List<Cut> cuts,
    Double trimStart,
    Double trimEnd,
    List<Cut> silences,
    FillerMode fillerMode,
    Boolean enhanceAudio) {

  public EditInput {
    cuts = cuts == null ? List.of() : List.copyOf(cuts);
    silences = silences == null ? List.of() : List.copyOf(silences);
  }

  /** Cuts and trims only. */
  public EditInput(List<Cut> cuts, Double trimStart, Double trimEnd) {
    this(cuts, trimStart, trimEnd, null, null, null);
  }

  public static EditInput of(List<Cut> cuts) {
    return new EditInput(cuts, null, null);
  }

  public EditInput withTrimStart(Double trimStart) {
    return new EditInput(cuts, trimStart, trimEnd, silences, fillerMode, enhanceAudio);
  }

  public EditInput withTrimEnd(Double trimEnd) {
    return new EditInput(cuts, trimStart, trimEnd, silences, fillerMode, enhanceAudio);
  }

  /** Ranges to mute instead of cut. */
  public EditInput withSilences(List<Cut> silences) {
    return new EditInput(cuts, trimStart, trimEnd, silences, fillerMode, enhanceAudio);
  }

  public EditInput withFillerMode(FillerMode fillerMode) {
    return new EditInput(cuts, trimStart, trimEnd, silences, fillerMode, enhanceAudio);
  }

  public EditInput withEnhanceAudio(Boolean enhanceAudio) {
    return new EditInput(cuts, trimStart, trimEnd, silences, fillerMode, enhanceAudio);
  }
}
