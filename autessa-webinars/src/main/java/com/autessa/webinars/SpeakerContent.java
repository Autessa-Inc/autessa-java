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
 * Content made for one speaker.
 *
 * @param linkedin a ready-to-post LinkedIn post
 * @param xThread an X (Twitter) thread, one post per entry
 */
public record SpeakerContent(
    String name, String summary, List<String> takeaways, List<Quote> quotes, String linkedin, List<String> xThread) {

  public SpeakerContent {
    takeaways = takeaways == null ? List.of() : List.copyOf(takeaways);
    quotes = quotes == null ? List.of() : List.copyOf(quotes);
    xThread = xThread == null ? List.of() : List.copyOf(xThread);
  }

  /** A quote and where it starts, in seconds of the original recording. */
  public record Quote(String text, double start) {}
}
