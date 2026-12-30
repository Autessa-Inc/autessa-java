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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Changes to a clip's text, or a new range (which renders the clip again). Only what you set is changed. */
public final class ClipChanges {

  private final Map<String, Object> body = new LinkedHashMap<>();

  private ClipChanges() {}

  public static ClipChanges create() {
    return new ClipChanges();
  }

  public ClipChanges title(String title) {
    return set("title", title);
  }

  public ClipChanges hook(String hook) {
    return set("hook", hook);
  }

  public ClipChanges caption(String caption) {
    return set("caption", caption);
  }

  public ClipChanges hashtags(List<String> hashtags) {
    return set("hashtags", hashtags == null ? null : List.copyOf(hashtags));
  }

  /** A new start, in seconds of the original recording. */
  public ClipChanges start(double start) {
    return set("start", start);
  }

  /** A new end, in seconds of the original recording. */
  public ClipChanges end(double end) {
    return set("end", end);
  }

  private ClipChanges set(String key, Object value) {
    if (value == null) body.remove(key);
    else body.put(key, value);
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(body);
  }
}
