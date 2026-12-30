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
 * Polls with their results and the audience's questions, during and after the webinar.
 *
 * @param pin the pinned message, or {@code null}
 * @param stage raised hands and guests on stage, or {@code null}
 */
public record Engagement(int version, List<Poll> polls, List<AudienceQuestion> questions, Pin pin, Stage stage) {

  public Engagement {
    polls = polls == null ? List.of() : List.copyOf(polls);
    questions = questions == null ? List.of() : List.copyOf(questions);
  }

  /** The message pinned for everyone watching. */
  public record Pin(String text, String name, String url, String pinnedAt) {}

  /**
   * Attendees brought on stage. Raising a hand and inviting happen in the live room, not through the API.
   *
   * @param maxGuests 0: attendees can't raise their hand in this webinar
   * @param seatsLeft how many more can be invited now (hosts and speakers)
   * @param queue raised hands, REQUESTED and INVITED, oldest first
   * @param guests who is on stage now
   */
  public record Stage(
      Integer maxGuests, Integer seatsLeft, List<StageRequest> queue, List<StageRequest> guests, StageRequest mine) {

    public Stage {
      queue = queue == null ? List.of() : List.copyOf(queue);
      guests = guests == null ? List.of() : List.copyOf(guests);
    }
  }

  /**
   * A raised hand, or a guest on stage.
   *
   * @param personId the attendee (their webinar person id)
   * @param note what they want to say; shown to the host, speakers and themselves only
   * @param status {@code REQUESTED}, {@code INVITED}, {@code ON_STAGE}, {@code REMOVED}, {@code LEFT},
   *     {@code LOWERED}, {@code DECLINED}, {@code DISMISSED} or {@code EXPIRED}
   * @param inviteExpiresAt INVITED: when the invite lapses
   */
  public record StageRequest(
      String id,
      String personId,
      String name,
      String note,
      String status,
      String createdAt,
      String invitedAt,
      String inviteExpiresAt,
      String joinedAt,
      String endedAt) {}
}
