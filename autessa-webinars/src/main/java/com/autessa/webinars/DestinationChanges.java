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
import java.util.Map;

/** What {@link Webinars#updateDestination} changes; anything you don't set stays. */
public final class DestinationChanges {

  private final Map<String, Object> body = new LinkedHashMap<>();

  private DestinationChanges() {}

  public static DestinationChanges create() {
    return new DestinationChanges();
  }

  public DestinationChanges enabled(boolean enabled) {
    return set("enabled", enabled);
  }

  /** Webhook: a new https URL. */
  public DestinationChanges url(String url) {
    return set("url", url);
  }

  /** HubSpot: the list to add contacts to; an empty string for none. */
  public DestinationChanges listId(String listId) {
    return set("listId", listId);
  }

  /** HubSpot: record registrations and attendance on a marketing event for the webinar. */
  public DestinationChanges marketingEvent(boolean marketingEvent) {
    return set("marketingEvent", marketingEvent);
  }

  private DestinationChanges set(String key, Object value) {
    if (value == null) body.remove(key);
    else body.put(key, value);
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(body);
  }
}
