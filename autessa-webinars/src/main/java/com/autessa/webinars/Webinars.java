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

import com.autessa.core.AutessaClient;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.webhooks.WebhookVerificationException;
import com.autessa.core.webhooks.Webhooks;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Autessa Webinars from your own code: make webinars, add speakers, read who registered, read polls and
 * questions, share, edit and translate recordings, get the short clips and content made from them, send
 * registrations to a webhook or HubSpot, and write the speakers' teleprompter script. The key acts as you, so
 * it reaches the webinars you could open in Autessa and needs your Webinars permission.
 *
 * <pre>{@code
 * Webinars webinars = Webinars.fromEnv();
 * Webinar w = webinars.create(WebinarInput.of("Launch day", "2027-02-03T17:00:00Z", "America/New_York"));
 * webinars.addSpeaker(w.id(), PersonInput.of("Ana Diaz", "ana@example.com"));
 * System.out.println(w.primaryUrl());
 * }</pre>
 *
 * <p>A 403 is a {@link com.autessa.core.errors.PermissionException} with code {@code WEBINARS_KEY_REQUIRED}
 * or {@code WEBINARS_PERMISSION_REQUIRED}.
 */
public final class Webinars {

  private static final String ROOT = "/clients/webinars/";

  private final AutessaClient client;

  public Webinars(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("webinars");
  }

  public static Webinars fromEnv() {
    return new Webinars(AutessaClient.fromEnv());
  }

  /** The company's webinars for an admin, otherwise the ones you run. Newest start first, up to 200. */
  public List<Webinar> list() {
    return listOf(post("list", new LinkedHashMap<>()), "webinars", Webinar.class);
  }

  /** One webinar, with its people, recordings and links. */
  public Webinar get(String id) {
    return client.post(ROOT + "get", body(id), Webinar.class);
  }

  /** Makes a webinar. Needs the company's Webinars plan to be on. */
  public Webinar create(WebinarInput input) {
    Objects.requireNonNull(input, "input");
    return client.post(ROOT + "save", input.toBody(), Webinar.class);
  }

  /**
   * Changes a webinar that hasn't ended. The server replaces the title, times, description and questions
   * with what you send, so this reads the webinar first and sends it back with your changes.
   */
  public Webinar update(String id, WebinarInput changes) {
    Objects.requireNonNull(changes, "changes");
    Webinar now = get(id);
    Map<String, Object> body = body(id);
    putIfSet(body, "title", now.title());
    putIfSet(body, "startsAt", now.startsAt());
    putIfSet(body, "timeZone", now.timeZone());
    putIfSet(body, "durationMinutes", now.durationMinutes());
    putIfSet(body, "description", now.description());
    putIfSet(body, "hostName", now.hostName());
    putIfSet(body, "brandColor", now.brandColor());
    putIfSet(body, "questions", now.questions());
    body.putAll(changes.toBody());
    return client.post(ROOT + "save", body, Webinar.class);
  }

  /** Turns the Form and Public links on or off, picks the one handed out, and sets which sites may embed it. */
  public Webinar setLinks(String id, LinksInput links) {
    Objects.requireNonNull(links, "links");
    Map<String, Object> l = links.toBody();
    if ("SITES".equals(l.get("embed")) && (!(l.get("embedSites") instanceof List<?> sites) || sites.isEmpty())) {
      throw new IllegalArgumentException("embed SITES needs at least one site in embedSites.");
    }
    Map<String, Object> body = body(id);
    body.putAll(l);
    return client.post(ROOT + "links/save", body, Webinar.class);
  }

  /** Adds a speaker. Autessa emails them their own join link (it leads on stage) and returns it. */
  public PersonLink addSpeaker(String id, PersonInput person) {
    return client.post(ROOT + "speakers/add", person(id, person), PersonLink.class);
  }

  /** Adds a host. Hosts must be people in your company. */
  public PersonLink addHost(String id, PersonInput person) {
    return client.post(ROOT + "hosts/add", person(id, person), PersonLink.class);
  }

  /** New join links for every host and speaker, emailing nobody. Older links keep working. */
  public List<PersonLink> joinLinks(String id) {
    return joinLinks(id, null);
  }

  /** A new join link for one person (or everyone, when {@code personId} is {@code null}), emailing nobody. */
  public List<PersonLink> joinLinks(String id, String personId) {
    Map<String, Object> body = body(id);
    if (personId != null && !personId.isBlank()) body.put("personId", personId);
    return listOf(post("people/copy-links", body), "links", PersonLink.class);
  }

  /** Everyone registered, with their answers and the link they join by. */
  public List<PersonLink> registrants(String id) {
    return listOf(post("registrants", body(id)), "registrants", PersonLink.class);
  }

  /** Removes a host, speaker or registrant; whoever is watching is disconnected. */
  public void removePerson(String id, String personId) {
    Map<String, Object> body = body(id);
    body.put("personId", required(personId, "personId"));
    post("people/remove", body);
  }

  /** Polls with their results and the audience's questions with who asked them. */
  public Engagement engagement(String id) {
    return client.post(ROOT + "engagement", body(id), Engagement.class);
  }

  /** A link (good for an hour) to download a recording's video. */
  public String recordingUrl(String id, String recordingId) {
    return recordingUrl(id, recordingId, RecordingFile.VIDEO);
  }

  /** A link (good for an hour) to download a recording's video, transcript or captions. */
  public String recordingUrl(String id, String recordingId, RecordingFile file) {
    Map<String, Object> body = ids(id, recordingId);
    body.put("file", (file == null ? RecordingFile.VIDEO : file).name());
    return text(post("recordings/url", body), "url");
  }

  /** Shares a recording publicly: open, behind a passcode, or behind the webinar's form. */
  public RecordingShare shareRecording(String id, String recordingId, ShareSettings share) {
    Objects.requireNonNull(share, "share");
    Map<String, Object> body = ids(id, recordingId);
    body.put("share", share.toBody());
    return client.post(ROOT + "recordings/share", body, RecordingShare.class);
  }

  /** Stops sharing a recording. Its public links stop working. */
  public void unshareRecording(String id, String recordingId) {
    post("recordings/unshare", ids(id, recordingId));
  }

  /** Who filled in a shared recording's form. */
  public List<RecordingViewer> recordingViewers(String id, String recordingId) {
    return listOf(post("recordings/viewers", ids(id, recordingId)), "viewers", RecordingViewer.class);
  }

  // ---- editing a recording ------------------------------------------------------------------------

  /** The recording's timed words with speaker names, a link to the video, suggested cuts and the current edit. */
  public RecordingWords recordingWords(String id, String recordingId) {
    return client.post(ROOT + "recordings/words", ids(id, recordingId), RecordingWords.class);
  }

  /** A recording from before editing has no timed words: this transcribes it again to keep them. */
  public WebinarRecording prepareForEditing(String id, String recordingId) {
    return client.post(ROOT + "recordings/prepare", ids(id, recordingId), WebinarRecording.class);
  }

  /**
   * Saves an edit: the ranges to cut (seconds of the original) and trims. The edited video renders in the
   * background; the public listing plays it once ready (unless {@link #setPublicVersion} says ORIGINAL).
   * The original is never changed.
   */
  public RecordingEdit saveEdit(String id, String recordingId, EditInput edit) {
    Objects.requireNonNull(edit, "edit");
    checkRanges(edit.cuts(), "cut");
    checkRanges(edit.silences(), "silence");
    Map<String, Object> body = ids(id, recordingId);
    body.put("cuts", edit.cuts());
    if (!edit.silences().isEmpty()) body.put("silences", edit.silences());
    if (edit.fillerMode() != null) body.put("fillerMode", edit.fillerMode().name());
    putIfSet(body, "enhanceAudio", edit.enhanceAudio());
    putIfSet(body, "trimStart", edit.trimStart());
    putIfSet(body, "trimEnd", edit.trimEnd());
    return client.post(ROOT + "recordings/edit/save", body, RecordingEdit.class);
  }

  /**
   * Turns the enhanced sound on or off: noise reduced and loudness levelled to -16 LUFS. The edit (or, with no
   * edit, an "enhanced original") renders again and the public listing plays it; clips follow. The original is
   * never changed.
   */
  public WebinarRecording enhanceAudio(String id, String recordingId, boolean on) {
    Map<String, Object> body = ids(id, recordingId);
    body.put("enhanceAudio", on);
    return client.post(ROOT + "recordings/enhance", body, WebinarRecording.class);
  }

  /** The current edit, or {@code null} when there is none. */
  public RecordingEdit getEdit(String id, String recordingId) {
    JsonNode res = post("recordings/edit/get", ids(id, recordingId));
    return res == null || !res.hasNonNull("edit") ? null : client.convert(res.get("edit"), RecordingEdit.class);
  }

  /** Back to the original recording. */
  public void revertEdit(String id, String recordingId) {
    post("recordings/edit/revert", ids(id, recordingId));
  }

  /** What the public listing plays: the edited recording (once rendered) or the original. */
  public WebinarRecording setPublicVersion(String id, String recordingId, PublicVersion version) {
    Map<String, Object> body = ids(id, recordingId);
    body.put("version", Objects.requireNonNull(version, "version").name());
    return client.post(ROOT + "recordings/public-version", body, WebinarRecording.class);
  }

  // ---- clips and content --------------------------------------------------------------------------

  /** The summary, chapters, takeaways, content per speaker and clips made from a recording. */
  public RecordingContent content(String id, String recordingId) {
    return client.post(ROOT + "content/get", ids(id, recordingId), RecordingContent.class);
  }

  /** Makes the content and the suggested clips again (one AI task, billed to your company). Clips you made stay. */
  public RecordingContent regenerateContent(String id, String recordingId) {
    return client.post(ROOT + "content/generate", ids(id, recordingId), RecordingContent.class);
  }

  /**
   * A clip of {@code start}-{@code end} (seconds of the original, 3 to 180 s), snapped to whole words. It
   * renders in the background.
   */
  public Clip createClip(String id, String recordingId, double start, double end) {
    return createClip(id, recordingId, start, end, null);
  }

  /** A clip with its title, caption or hashtags set; see {@link #createClip(String, String, double, double)}. */
  public Clip createClip(String id, String recordingId, double start, double end, ClipChanges details) {
    Map<String, Object> body = ids(id, recordingId);
    body.put("start", start);
    body.put("end", end);
    if (details != null) {
      Map<String, Object> d = details.toBody();
      d.remove("start");
      d.remove("end");
      body.putAll(d);
    }
    return client.post(ROOT + "clips/create", body, Clip.class);
  }

  /** Changes a clip's text; a new start or end renders it again. */
  public Clip updateClip(String id, String clipId, ClipChanges changes) {
    Objects.requireNonNull(changes, "changes");
    Map<String, Object> body = clip(id, clipId);
    body.putAll(changes.toBody());
    return client.post(ROOT + "clips/update", body, Clip.class);
  }

  public void deleteClip(String id, String clipId) {
    post("clips/delete", clip(id, clipId));
  }

  /** A one-hour link to a clip's vertical video (9:16, captions burned in). */
  public String clipUrl(String id, String clipId) {
    return clipUrl(id, clipId, ClipFile.VERTICAL);
  }

  /** A one-hour link to a clip's vertical (9:16, captions burned in) or wide video, thumbnail or captions. */
  public String clipUrl(String id, String clipId, ClipFile variant) {
    Map<String, Object> body = clip(id, clipId);
    body.put("variant", (variant == null ? ClipFile.VERTICAL : variant).name());
    return text(post("clips/url", body), "url");
  }

  // ---- translations -------------------------------------------------------------------------------

  /** A recording's translations, and the languages you can pick. */
  public TranslationsResponse translations(String id, String recordingId) {
    return client.post(ROOT + "recordings/translations/get", ids(id, recordingId), TranslationsResponse.class);
  }

  /**
   * Translates the recording's captions and transcript into languages (codes from {@link #translations}, such as
   * {@code es}). Each language is one AI task, billed to your company; a published edit is translated too.
   */
  public TranslationsResponse requestTranslations(String id, String recordingId, List<String> languages) {
    if (languages == null || languages.isEmpty() || languages.stream().anyMatch(l -> l == null || l.isBlank())) {
      throw new IllegalArgumentException("languages needs at least one language code.");
    }
    Map<String, Object> body = ids(id, recordingId);
    body.put("languages", List.copyOf(languages));
    return client.post(ROOT + "recordings/translations/request", body, TranslationsResponse.class);
  }

  /** Removes one language's translation. */
  public TranslationsResponse removeTranslation(String id, String recordingId, String language) {
    Map<String, Object> body = ids(id, recordingId);
    body.put("language", required(language, "language"));
    return client.post(ROOT + "recordings/translations/remove", body, TranslationsResponse.class);
  }

  /** A one-hour link to one language's captions, of the version the public listing shows. */
  public String translationUrl(String id, String recordingId, String language) {
    return translationUrl(id, recordingId, language, TranslationFile.CAPTIONS, null);
  }

  /**
   * A one-hour link to one language's captions or transcript; {@code version} {@code null} is what the public
   * listing shows.
   */
  public String translationUrl(
      String id, String recordingId, String language, TranslationFile file, PublicVersion version) {
    Map<String, Object> body = ids(id, recordingId);
    body.put("language", required(language, "language"));
    body.put("file", (file == null ? TranslationFile.CAPTIONS : file).name());
    if (version != null) body.put("version", version.name());
    return text(post("recordings/translations/url", body), "url");
  }

  // ---- registration sync --------------------------------------------------------------------------

  /** Where the webinar's registrations and attendance are sent. */
  public List<SyncDestination> syncDestinations(String id) {
    return listOf(post("sync/list", body(id)), "destinations", SyncDestination.class);
  }

  /**
   * Sends registrations and attendance to an https webhook. The answer's {@code secret()} signs every call and is
   * shown only this once: store it, then check each call with {@link #verifyWebhookSignature}.
   */
  public SyncDestination addWebhook(String id, String url) {
    Map<String, Object> body = body(id);
    body.put("url", required(url, "url"));
    return client.post(ROOT + "sync/webhook/add", body, SyncDestination.class);
  }

  /** Sends registrations and attendance to HubSpot with a private app's access token (checked first, never shown again). */
  public SyncDestination connectHubSpot(String id, String token) {
    return connectHubSpot(id, token, null, null);
  }

  /**
   * HubSpot with options: {@code listId} adds each contact to a list ({@code null} for none), {@code marketingEvent}
   * records registration and attendance on a HubSpot marketing event ({@code null} for the default, on).
   */
  public SyncDestination connectHubSpot(String id, String token, String listId, Boolean marketingEvent) {
    Map<String, Object> body = body(id);
    body.put("token", required(token, "token"));
    putIfSet(body, "listId", listId);
    putIfSet(body, "marketingEvent", marketingEvent);
    return client.post(ROOT + "sync/hubspot/connect", body, SyncDestination.class);
  }

  /** Turns a destination on or off, or changes its URL, HubSpot list or marketing event. */
  public SyncDestination updateDestination(String id, String destinationId, DestinationChanges changes) {
    Objects.requireNonNull(changes, "changes");
    Map<String, Object> body = destination(id, destinationId);
    body.putAll(changes.toBody());
    return client.post(ROOT + "sync/update", body, SyncDestination.class);
  }

  /** Removes a destination and its delivery log. */
  public void removeDestination(String id, String destinationId) {
    post("sync/remove", destination(id, destinationId));
  }

  /** Sends a test registration ({@code webinar.test}) to a webhook, or checks a HubSpot token. */
  public SyncDelivery testDestination(String id, String destinationId) {
    return client.post(ROOT + "sync/test", destination(id, destinationId), SyncDelivery.class);
  }

  /** A destination's delivery log, newest first. */
  public List<SyncDelivery> deliveries(String id, String destinationId) {
    return deliveries(id, destinationId, null);
  }

  /** A destination's delivery log, newest first, up to {@code limit} (1 to 200; {@code null} for the default). */
  public List<SyncDelivery> deliveries(String id, String destinationId, Integer limit) {
    if (limit != null && (limit < 1 || limit > 200)) throw new IllegalArgumentException("limit is 1 to 200.");
    Map<String, Object> body = destination(id, destinationId);
    putIfSet(body, "limit", limit);
    return listOf(post("sync/deliveries", body), "deliveries", SyncDelivery.class);
  }

  /**
   * Checks a registration-sync webhook with the default 5-minute tolerance: HMAC-SHA256 of {@code <timestamp>.<body>}
   * under the destination's secret, compared in constant time with the {@code X-Autessa-Signature} header
   * ({@code sha256=<hex>}). Pass the raw body exactly as received, before parsing it.
   *
   * <pre>{@code
   * boolean ok = Webinars.verifyWebhookSignature(secret, request.getHeader("X-Autessa-Timestamp"),
   *     rawBody, request.getHeader("X-Autessa-Signature"));
   * }</pre>
   */
  public static boolean verifyWebhookSignature(String secret, String timestamp, byte[] body, String signatureHeader) {
    return verifyWebhookSignature(secret, timestamp, body, signatureHeader, Webhooks.DEFAULT_TOLERANCE, Instant.now());
  }

  /** {@link #verifyWebhookSignature(String, String, byte[], String)} with a body read as UTF-8 text. */
  public static boolean verifyWebhookSignature(String secret, String timestamp, String body, String signatureHeader) {
    return verifyWebhookSignature(secret, timestamp, utf8(body), signatureHeader);
  }

  /** The same check with your own timestamp tolerance. */
  public static boolean verifyWebhookSignature(
      String secret, String timestamp, byte[] body, String signatureHeader, Duration tolerance) {
    return verifyWebhookSignature(secret, timestamp, body, signatureHeader, tolerance, Instant.now());
  }

  /** The full form, with an explicit "now" (handy in tests). Uses {@link Webhooks#verify}, Autessa's webhook check. */
  public static boolean verifyWebhookSignature(
      String secret, String timestamp, byte[] body, String signatureHeader, Duration tolerance, Instant now) {
    try {
      Webhooks.verify(body, signatureHeader, timestamp, secret, tolerance, now);
      return true;
    } catch (WebhookVerificationException e) {
      return false;
    }
  }

  // ---- teleprompter -------------------------------------------------------------------------------

  /**
   * The speakers' teleprompter script. It shows only in each speaker's own browser, never to attendees or in the
   * recording.
   */
  public Teleprompter teleprompter(String id) {
    return client.post(ROOT + "teleprompter", body(id), Teleprompter.class);
  }

  /**
   * Saves the teleprompter {@code text} (up to 50,000 characters; empty clears it) from the {@code baseVersion} you
   * read ({@code null} or 0 when there was none).
   *
   * @throws ScriptChangedException someone saved since (409 {@code SCRIPT_CHANGED}); read it again and merge
   */
  public Teleprompter saveTeleprompter(String id, TeleprompterKind kind, String text, Long baseVersion) {
    Map<String, Object> body = body(id);
    body.put("kind", Objects.requireNonNull(kind, "kind").name());
    body.put("text", Objects.requireNonNull(text, "text"));
    putIfSet(body, "baseVersion", baseVersion);
    try {
      return client.post(ROOT + "teleprompter/save", body, Teleprompter.class);
    } catch (AutessaException e) {
      if (e.getStatus() == 409 && "SCRIPT_CHANGED".equals(e.getCode())) throw new ScriptChangedException(e);
      throw e;
    }
  }

  // ---- helpers ------------------------------------------------------------------------------------

  private JsonNode post(String route, Map<String, Object> body) {
    return client.post(ROOT + route, body, JsonNode.class);
  }

  private static Map<String, Object> body(String id) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", required(id, "id"));
    return body;
  }

  private static Map<String, Object> ids(String id, String recordingId) {
    Map<String, Object> body = body(id);
    body.put("recordingId", required(recordingId, "recordingId"));
    return body;
  }

  private static Map<String, Object> clip(String id, String clipId) {
    Map<String, Object> body = body(id);
    body.put("clipId", required(clipId, "clipId"));
    return body;
  }

  private static Map<String, Object> destination(String id, String destinationId) {
    Map<String, Object> body = body(id);
    body.put("destinationId", required(destinationId, "destinationId"));
    return body;
  }

  private static void checkRanges(List<Cut> ranges, String what) {
    for (Cut c : ranges) {
      double a = c.start();
      double b = c.end();
      if (!(Double.isFinite(a) && Double.isFinite(b) && a >= 0 && b > a)) {
        throw new IllegalArgumentException("Each " + what + " is [start, end] in seconds, with end after start.");
      }
    }
  }

  private static byte[] utf8(String s) {
    return s == null ? new byte[0] : s.getBytes(StandardCharsets.UTF_8);
  }

  private static Map<String, Object> person(String id, PersonInput person) {
    Objects.requireNonNull(person, "person");
    Map<String, Object> body = body(id);
    putIfSet(body, "name", person.name());
    putIfSet(body, "email", person.email());
    putIfSet(body, "headline", person.headline());
    return body;
  }

  private static void putIfSet(Map<String, Object> body, String key, Object value) {
    if (value != null) body.put(key, value);
  }

  private static String required(String value, String name) {
    if (value == null || value.isBlank()) throw new IllegalArgumentException(name + " is required.");
    return value;
  }

  private static String text(JsonNode res, String field) {
    return res == null || !res.hasNonNull(field) ? null : res.get(field).asText();
  }

  private <T> List<T> listOf(JsonNode res, String field, Class<T> type) {
    List<T> out = new ArrayList<>();
    if (res != null && res.hasNonNull(field)) res.get(field).forEach(n -> out.add(client.convert(n, type)));
    return List.copyOf(out);
  }
}
