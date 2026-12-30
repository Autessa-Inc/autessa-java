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

import java.util.Map;

/**
 * A host, speaker or registrant.
 *
 * @param role {@code HOST}, {@code SPEAKER} or {@code ATTENDEE}
 * @param email {@code null} for a viewer who joined the Public link with just a name
 * @param answers the registration form's answers, by question id
 */
public record WebinarPerson(
    String id,
    String role,
    String name,
    String email,
    String headline,
    Map<String, String> answers,
    String registeredAt,
    Boolean marketingOptIn,
    Boolean emailSent,
    String firstJoinedAt,
    Integer watchedSeconds,
    Boolean removed) {

  public WebinarPerson {
    answers = answers == null ? Map.of() : Map.copyOf(answers);
  }
}
