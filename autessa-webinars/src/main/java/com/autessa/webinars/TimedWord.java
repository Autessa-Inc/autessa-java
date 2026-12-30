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
 * A spoken word.
 *
 * @param t the text
 * @param s where it starts, in seconds of the original recording
 * @param e where it ends, in seconds of the original recording
 * @param p who said it, or {@code null} when nobody knows
 */
public record TimedWord(String t, double s, double e, String p) {

  public String text() {
    return t;
  }

  public double start() {
    return s;
  }

  public double end() {
    return e;
  }

  public String speaker() {
    return p;
  }
}
