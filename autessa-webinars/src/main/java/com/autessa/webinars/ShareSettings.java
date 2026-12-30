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

/** How to share a recording publicly: open, behind a passcode, or behind the webinar's form. */
public final class ShareSettings {

  private final Map<String, Object> body = new LinkedHashMap<>();

  private ShareSettings(String access) {
    body.put("access", access);
  }

  /** Anyone with the link can watch. */
  public static ShareSettings open() {
    return new ShareSettings("OPEN");
  }

  /**
   * Viewers need a passcode.
   *
   * @param passcode a new passcode, or {@code null} to keep the current one
   */
  public static ShareSettings passcode(String passcode) {
    ShareSettings s = new ShareSettings("PASSCODE");
    return passcode == null ? s : s.set("passcode", passcode);
  }

  /** Viewers fill in the webinar's form first. */
  public static ShareSettings form() {
    return new ShareSettings("FORM");
  }

  public ShareSettings allowDownload(boolean allowDownload) {
    return set("allowDownload", allowDownload);
  }

  /** Which sites may embed it: {@code ANY}, {@code NONE} or {@code SITES} (see {@link #embedSites}). */
  public ShareSettings embed(String embed) {
    return set("embed", embed);
  }

  /** https origins such as {@code https://example.com}, for {@code embed("SITES")}. */
  public ShareSettings embedSites(List<String> embedSites) {
    return set("embedSites", embedSites == null ? null : List.copyOf(embedSites));
  }

  private ShareSettings set(String key, Object value) {
    if (value == null) body.remove(key);
    else body.put(key, value);
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(body);
  }
}
