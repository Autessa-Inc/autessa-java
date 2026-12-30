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
 * The JSON body of a registration-sync webhook. Check the signature with {@link Webinars#verifyWebhookSignature}
 * before you parse it.
 *
 * <p>Headers: {@code X-Autessa-Event} (the same as {@code event}), {@code X-Autessa-Delivery} (the same on every
 * retry, so use it to ignore repeats), {@code X-Autessa-Timestamp} (epoch seconds) and {@code X-Autessa-Signature}
 * ({@code sha256=<hex>}).
 *
 * @param event {@code webinar.registration}, {@code webinar.attendance} or {@code webinar.test}
 * @param attendance only on {@code webinar.attendance}
 */
public record WebinarWebhookPayload(
    String event, String deliveryId, WebinarRef webinar, Registrant registrant, Attendance attendance) {

  public record WebinarRef(String id, String title, String startsAt, String timeZone) {}

  /**
   * The person who registered.
   *
   * @param answers the registration form's answers, in the form's order
   */
  public record Registrant(
      String id, String name, String email, List<Answer> answers, Boolean marketingOptIn, String registeredAt) {

    public Registrant {
      answers = answers == null ? List.of() : List.copyOf(answers);
    }
  }

  public record Answer(String question, String answer) {}

  public record Attendance(Boolean joined, String joinedAt, Integer minutesWatched) {}
}
