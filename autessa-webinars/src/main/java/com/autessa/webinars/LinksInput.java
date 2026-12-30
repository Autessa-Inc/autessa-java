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
 * A webinar's links and embedding. Every webinar has a Form link (registration with your questions) and
 * a Public link (watch with just a name). A setting you leave out keeps its value.
 */
public final class LinksInput {

  private final Map<String, Object> body = new LinkedHashMap<>();

  private LinksInput() {}

  public static LinksInput create() {
    return new LinksInput();
  }

  public LinksInput formLinkOn(boolean on) {
    return set("formLinkOn", on);
  }

  public LinksInput publicLinkOn(boolean on) {
    return set("publicLinkOn", on);
  }

  /** The link shown first and handed out: {@code FORM} or {@code PUBLIC}. */
  public LinksInput primaryLink(String primaryLink) {
    return set("primaryLink", primaryLink);
  }

  /** Which sites may embed the webinar: {@code ANY}, {@code NONE} or {@code SITES} (see {@link #embedSites}). */
  public LinksInput embed(String embed) {
    return set("embed", embed);
  }

  /** https origins such as {@code https://example.com}, for {@code embed("SITES")}. */
  public LinksInput embedSites(List<String> embedSites) {
    return set("embedSites", embedSites == null ? null : List.copyOf(embedSites));
  }

  /** Embedding allowed only on these sites: {@code embed("SITES")} with {@code embedSites}. */
  public LinksInput embedOnly(String... sites) {
    return embed("SITES").embedSites(List.of(sites));
  }

  private LinksInput set(String key, Object value) {
    if (value == null) body.remove(key);
    else body.put(key, value);
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(body);
  }
}
