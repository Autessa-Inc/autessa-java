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
 * A webinar as its host sees it.
 *
 * @param status {@code SCHEDULED}, {@code LIVE} or {@code ENDED}
 * @param startsAt ISO-8601 instant
 * @param timeZone IANA time zone the page shows times in
 * @param questions the registration form's questions
 * @param quality {@code AUTO}, {@code HD} or {@code FULL_HD}
 * @param layout {@code AUTO}, {@code SPOTLIGHT} or {@code GRID}
 * @param vocabulary words the transcript should spell right (names of the company, speakers and
 *     registrants are added for you)
 * @param primaryLink the link handed out: {@code FORM} (the registration form) or {@code PUBLIC}
 *     (watch with a name)
 * @param embedSnippet HTML to paste into a page: the webinar in an iframe that sizes itself
 * @param embed which sites may embed it: {@code ANY}, {@code NONE} or {@code SITES} (the {@code embedSites})
 * @param theme {@code LIGHT} or {@code DARK}
 * @param replays public ids of the shared recordings: the replay on the webinar's page once it ended
 */
public record Webinar(
    String id,
    String slug,
    String title,
    String description,
    String hostName,
    String brandColor,
    String status,
    String startsAt,
    String timeZone,
    Integer durationMinutes,
    List<WebinarQuestion> questions,
    String quality,
    String layout,
    List<String> vocabulary,
    Boolean formLinkOn,
    Boolean publicLinkOn,
    String primaryLink,
    String formUrl,
    String publicUrl,
    String primaryUrl,
    String embedId,
    String embedUrl,
    String embedSnippet,
    String embed,
    List<String> embedSites,
    String logoUrl,
    String theme,
    String registerLabel,
    Boolean whiteLabel,
    Integer registrantCount,
    List<WebinarPerson> people,
    List<WebinarRecording> recordings,
    List<String> replays,
    Boolean reminderDayOn,
    Boolean reminderHourOn,
    Integer maxStageGuests) {

  public Webinar {
    questions = questions == null ? List.of() : List.copyOf(questions);
    vocabulary = vocabulary == null ? List.of() : List.copyOf(vocabulary);
    embedSites = embedSites == null ? List.of() : List.copyOf(embedSites);
    people = people == null ? List.of() : List.copyOf(people);
    recordings = recordings == null ? List.of() : List.copyOf(recordings);
    replays = replays == null ? List.of() : List.copyOf(replays);
  }
}
