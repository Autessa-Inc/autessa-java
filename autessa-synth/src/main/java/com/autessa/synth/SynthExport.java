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

package com.autessa.synth;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * A job's file, ready to download.
 *
 * @param jobId the job
 * @param downloadUrl a short-lived link to the file
 * @param format the format asked for, or {@code null} for the job's own
 * @param raw the response as the server sent it
 */
public record SynthExport(String jobId, String downloadUrl, String format, JsonNode raw) {}
