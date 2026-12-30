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
 * A webinar's recording.
 *
 * @param status {@code PENDING}, {@code READY} or {@code FAILED}
 * @param transcriptStatus {@code PENDING}, {@code READY}, {@code NO_SPEECH} or {@code FAILED}
 * @param share how it is shared publicly, or {@code null} when it isn't
 * @param editable it has timed words, so it can be edited and clipped. Older recordings need
 *     {@link Webinars#prepareForEditing} first
 * @param editStatus {@code NONE}, {@code PENDING}, {@code READY} or {@code FAILED}
 * @param publicVersion what the public listing plays: {@code EDITED} or {@code ORIGINAL}
 * @param enhanceAudio your choice to enhance the sound (noise reduced, loudness levelled to -16 LUFS)
 * @param enhanced the newest finished edit (or enhanced original) has the enhanced sound
 * @param soundOnly that edit only enhances the sound: it cuts and silences nothing (an "enhanced original")
 */
public record WebinarRecording(
    String id,
    String status,
    Double durationSeconds,
    Long sizeBytes,
    String transcriptStatus,
    RecordingShare share,
    Boolean editable,
    String editStatus,
    Boolean edited,
    Double editedDurationSeconds,
    String publicVersion,
    Boolean enhanceAudio,
    Boolean enhanced,
    Boolean soundOnly) {}
