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

/**
 * A question on the registration form.
 *
 * @param id set by Autessa; keep it when you send the questions back so answers stay with their question
 * @param label the question as registrants see it
 * @param required whether registrants must answer it
 */
public record WebinarQuestion(String id, String label, Boolean required) {

  /** A new optional question. */
  public static WebinarQuestion of(String label) {
    return new WebinarQuestion(null, label, null);
  }

  /** A new question, required or not. */
  public static WebinarQuestion of(String label, boolean required) {
    return new WebinarQuestion(null, label, required);
  }
}
