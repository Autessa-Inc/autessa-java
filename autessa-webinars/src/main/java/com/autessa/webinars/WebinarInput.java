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

/**
 * What a webinar is made or changed with. Start with {@link #of} to create one, or {@link #changes()}
 * for {@link Webinars#update}, where a field you leave out keeps its value.
 */
public final class WebinarInput {

  private final Map<String, Object> body = new LinkedHashMap<>();

  private WebinarInput() {}

  /**
   * A new webinar.
   *
   * @param startsAt ISO-8601 instant, for example {@code 2027-02-03T17:00:00Z}
   * @param timeZone IANA time zone the page shows times in, for example {@code America/Los_Angeles}
   */
  public static WebinarInput of(String title, String startsAt, String timeZone) {
    return new WebinarInput().title(title).startsAt(startsAt).timeZone(timeZone);
  }

  /** Changes for {@link Webinars#update}: only what you set is changed. */
  public static WebinarInput changes() {
    return new WebinarInput();
  }

  public WebinarInput title(String title) {
    return set("title", title);
  }

  /** ISO-8601 instant, for example {@code 2027-02-03T17:00:00Z}. */
  public WebinarInput startsAt(String startsAt) {
    return set("startsAt", startsAt);
  }

  /** IANA time zone the page shows times in, for example {@code America/Los_Angeles}. */
  public WebinarInput timeZone(String timeZone) {
    return set("timeZone", timeZone);
  }

  public WebinarInput durationMinutes(int durationMinutes) {
    return set("durationMinutes", durationMinutes);
  }

  public WebinarInput description(String description) {
    return set("description", description);
  }

  public WebinarInput hostName(String hostName) {
    return set("hostName", hostName);
  }

  /** {@code #rrggbb}. */
  public WebinarInput brandColor(String brandColor) {
    return set("brandColor", brandColor);
  }

  /** The registration form's questions. */
  public WebinarInput questions(List<WebinarQuestion> questions) {
    return set("questions", questions == null ? null : List.copyOf(questions));
  }

  /** {@code AUTO}, {@code HD} or {@code FULL_HD}. */
  public WebinarInput quality(String quality) {
    return set("quality", quality);
  }

  /** Show whoever is talking large (or the speaker the host picks). */
  public WebinarInput speakerView(boolean speakerView) {
    return set("speakerView", speakerView);
  }

  /** Words the transcript should spell right. An empty list clears them. */
  public WebinarInput vocabulary(List<String> vocabulary) {
    return set("vocabulary", vocabulary == null ? null : List.copyOf(vocabulary));
  }

  /** An https address. An empty string removes it. */
  public WebinarInput logoUrl(String logoUrl) {
    return set("logoUrl", logoUrl);
  }

  /** {@code LIGHT} or {@code DARK}. */
  public WebinarInput theme(String theme) {
    return set("theme", theme);
  }

  /** The Register button's text (40 characters at most). An empty string goes back to "Register". */
  public WebinarInput registerLabel(String registerLabel) {
    return set("registerLabel", registerLabel);
  }

  /** Hide "Autessa" on the public pages and in emails. */
  public WebinarInput whiteLabel(boolean whiteLabel) {
    return set("whiteLabel", whiteLabel);
  }

  /** Email registrants 24 hours before the start. Not set: on for a new webinar, unchanged on a change. */
  public WebinarInput reminderDayOn(boolean on) {
    return set("reminderDayOn", on);
  }

  /** Email registrants 1 hour before the start. Not set: on for a new webinar, unchanged on a change. */
  public WebinarInput reminderHourOn(boolean on) {
    return set("reminderHourOn", on);
  }

  /** How many attendees may be on stage at once, 0 to 10 (0: nobody can raise a hand). */
  public WebinarInput maxStageGuests(int maxStageGuests) {
    return set("maxStageGuests", maxStageGuests);
  }

  private WebinarInput set(String key, Object value) {
    if (value == null) body.remove(key);
    else body.put(key, value);
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(body);
  }
}
