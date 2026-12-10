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

package com.autessa.redact;

/**
 * Gives back a chunk that was already uploaded, so finalize can re-send the chunks the
 * server reports missing. Keep the audio somewhere other than memory for a long call (a file, a
 * recording store); {@link ChunkedUpload} keeps its own.
 *
 * <pre>{@code
 * redact.finalizeItem(itemId, Map.of(0, 42, 1, 40), (channel, seq) -> recording.read(channel, seq));
 * }</pre>
 */
@FunctionalInterface
public interface ChunkSource {

  /**
   * The bytes of chunk {@code seq} on {@code channel}, exactly as first uploaded, or {@code null}
   * when it is not available (it then stays missing).
   */
  byte[] chunk(int channel, int seq);
}
