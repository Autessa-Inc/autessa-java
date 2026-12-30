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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.PermissionException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.core.webhooks.Webhooks;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class WebinarsTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String EMBED = "https://builder.autessa.com/embed/webinar/0123456789abcdef0123456789abcdef";

  private static JsonNode json(String s) {
    try {
      return JSON.readTree(s);
    } catch (Exception e) {
      throw new AssertionError(e);
    }
  }

  private static void assertBody(MockAutessaServer server, String path, String expected) {
    List<com.autessa.core.testing.RecordedRequest> reqs = server.requests("POST", path);
    assertFalse(reqs.isEmpty(), "no request to " + path);
    assertEquals(json(expected), reqs.get(reqs.size() - 1).json(), path);
  }

  @Test
  void createPostsTheInputAndListUnwrapsWebinars() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/webinars/save", "{\"id\":\"w1\",\"title\":\"Launch day\",\"status\":\"SCHEDULED\"}");
      server.onJson("POST", "/clients/webinars/list", "{\"webinars\":[{\"id\":\"w1\"},{\"id\":\"w2\"}]}");
      Webinars w = new Webinars(server.client());
      Webinar made =
          w.create(
              WebinarInput.of("Launch day", "2027-02-03T17:00:00Z", "America/New_York")
                  .vocabulary(List.of("SecurePass"))
                  .questions(List.of(WebinarQuestion.of("Company", true))));
      assertEquals("w1", made.id());
      assertTrue(made.people().isEmpty(), "missing lists read as empty");
      assertBody(
          server,
          "/clients/webinars/save",
          "{\"title\":\"Launch day\",\"startsAt\":\"2027-02-03T17:00:00Z\",\"timeZone\":\"America/New_York\","
              + "\"vocabulary\":[\"SecurePass\"],\"questions\":[{\"label\":\"Company\",\"required\":true}]}");
      assertEquals(List.of("w1", "w2"), w.list().stream().map(Webinar::id).toList());
      assertBody(server, "/clients/webinars/list", "{}");
    }
  }

  @Test
  void updateReadsTheWebinarAndSendsItBackWithTheChanges() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST",
          "/clients/webinars/get",
          "{\"id\":\"w1\",\"title\":\"Old\",\"startsAt\":\"2027-02-03T17:00:00Z\",\"timeZone\":\"UTC\",\"durationMinutes\":45,"
              + "\"description\":\"Kept\",\"hostName\":null,\"questions\":[{\"id\":\"q1\",\"label\":\"Company\"}]}");
      server.onJson("POST", "/clients/webinars/save", "{\"id\":\"w1\",\"title\":\"New\"}");
      new Webinars(server.client()).update("w1", WebinarInput.changes().title("New").whiteLabel(true));
      assertBody(server, "/clients/webinars/get", "{\"id\":\"w1\"}");
      assertBody(
          server,
          "/clients/webinars/save",
          "{\"id\":\"w1\",\"title\":\"New\",\"startsAt\":\"2027-02-03T17:00:00Z\",\"timeZone\":\"UTC\",\"durationMinutes\":45,"
              + "\"description\":\"Kept\",\"questions\":[{\"id\":\"q1\",\"label\":\"Company\"}],\"whiteLabel\":true}");
      assertEquals("/clients/webinars/save", server.last().path());
    }
  }

  @Test
  void peopleRegistrantsLinksAndEngagement() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/webinars/speakers/add", "{\"joinUrl\":\"https://example.com/join/abc\",\"emailSent\":true}");
      server.onJson("POST", "/clients/webinars/hosts/add", "{\"joinUrl\":\"https://example.com/join/h\",\"emailSent\":true}");
      server.onJson("POST", "/clients/webinars/people/copy-links", "{\"links\":[{\"joinUrl\":\"https://example.com/join/def\",\"emailSent\":false}]}");
      server.onJson(
          "POST",
          "/clients/webinars/registrants",
          "{\"registrants\":[{\"joinUrl\":\"https://example.com/webinar/s?join=1\",\"emailSent\":true,"
              + "\"person\":{\"id\":\"p1\",\"role\":\"ATTENDEE\",\"name\":\"Ana\",\"answers\":{\"q1\":\"Example Co\"}}}]}");
      server.onJson("POST", "/clients/webinars/people/remove", "{\"removed\":true}");
      server.onJson("POST", "/clients/webinars/links/save", "{\"id\":\"w1\",\"publicLinkOn\":false}");
      server.onJson(
          "POST",
          "/clients/webinars/engagement",
          "{\"version\":3,\"polls\":[{\"id\":\"po1\",\"question\":\"Q?\",\"options\":[\"A\",\"B\"],\"status\":\"CLOSED\","
              + "\"resultsVisibility\":\"LIVE\",\"counts\":[2,1],\"totalVotes\":3,\"createdAt\":\"x\"}],"
              + "\"questions\":[{\"id\":\"aq1\",\"text\":\"When?\",\"name\":\"Ana\",\"status\":\"OPEN\",\"votes\":4,\"createdAt\":\"x\"}],"
              + "\"pin\":{\"text\":\"Slides\",\"url\":\"https://example.com/slides\",\"pinnedAt\":\"x\"}}");
      Webinars w = new Webinars(server.client());

      assertTrue(w.addSpeaker("w1", PersonInput.of("Ana Diaz", "ana@example.com")).emailSent());
      assertBody(server, "/clients/webinars/speakers/add", "{\"id\":\"w1\",\"name\":\"Ana Diaz\",\"email\":\"ana@example.com\"}");
      w.addHost("w1", new PersonInput("Bo Lee", "bo@example.com", "Host"));
      assertBody(server, "/clients/webinars/hosts/add", "{\"id\":\"w1\",\"name\":\"Bo Lee\",\"email\":\"bo@example.com\",\"headline\":\"Host\"}");
      assertEquals(1, w.joinLinks("w1").size());
      assertBody(server, "/clients/webinars/people/copy-links", "{\"id\":\"w1\"}");
      w.joinLinks("w1", "p9");
      assertBody(server, "/clients/webinars/people/copy-links", "{\"id\":\"w1\",\"personId\":\"p9\"}");
      PersonLink reg = w.registrants("w1").get(0);
      assertEquals("Ana", reg.person().name());
      assertEquals("Example Co", reg.person().answers().get("q1"));
      assertBody(server, "/clients/webinars/registrants", "{\"id\":\"w1\"}");
      w.removePerson("w1", "p1");
      assertBody(server, "/clients/webinars/people/remove", "{\"id\":\"w1\",\"personId\":\"p1\"}");
      w.setLinks("w1", LinksInput.create().publicLinkOn(false).primaryLink("FORM").embedOnly("https://example.com"));
      assertBody(
          server,
          "/clients/webinars/links/save",
          "{\"id\":\"w1\",\"publicLinkOn\":false,\"primaryLink\":\"FORM\",\"embed\":\"SITES\",\"embedSites\":[\"https://example.com\"]}");
      Engagement e = w.engagement("w1");
      assertBody(server, "/clients/webinars/engagement", "{\"id\":\"w1\"}");
      assertEquals(3, e.version());
      assertEquals(List.of(2, 1), e.polls().get(0).counts());
      assertEquals(4, e.questions().get(0).votes());
      assertEquals("Slides", e.pin().text());
    }
  }

  @Test
  void recordingsUrlShareUnshareViewers() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/webinars/recordings/url", "{\"url\":\"https://example.com/x.vtt\"}");
      server.onJson("POST", "/clients/webinars/recordings/share", "{\"publicId\":\"pub_1\",\"status\":\"COPYING\",\"access\":\"FORM\"}");
      server.onJson("POST", "/clients/webinars/recordings/unshare", "{\"unshared\":true}");
      server.onJson("POST", "/clients/webinars/recordings/viewers", "{\"viewers\":[{\"name\":\"Ana\",\"views\":2}]}");
      Webinars w = new Webinars(server.client());

      assertEquals("https://example.com/x.vtt", w.recordingUrl("w1", "r1", RecordingFile.CAPTIONS));
      assertBody(server, "/clients/webinars/recordings/url", "{\"id\":\"w1\",\"recordingId\":\"r1\",\"file\":\"CAPTIONS\"}");
      w.recordingUrl("w1", "r1");
      assertBody(server, "/clients/webinars/recordings/url", "{\"id\":\"w1\",\"recordingId\":\"r1\",\"file\":\"VIDEO\"}");
      assertEquals("pub_1", w.shareRecording("w1", "r1", ShareSettings.form().embed("NONE")).publicId());
      assertBody(
          server,
          "/clients/webinars/recordings/share",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"share\":{\"access\":\"FORM\",\"embed\":\"NONE\"}}");
      w.shareRecording("w1", "r1", ShareSettings.passcode("1234").allowDownload(true));
      assertBody(
          server,
          "/clients/webinars/recordings/share",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"share\":{\"access\":\"PASSCODE\",\"passcode\":\"1234\",\"allowDownload\":true}}");
      w.unshareRecording("w1", "r1");
      assertBody(server, "/clients/webinars/recordings/unshare", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      List<RecordingViewer> viewers = w.recordingViewers("w1", "r1");
      assertBody(server, "/clients/webinars/recordings/viewers", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      assertEquals("Ana", viewers.get(0).name());
      assertEquals(2, viewers.get(0).views());
    }
  }

  @Test
  void editingWordsSaveGetRevertPublicVersionPrepare() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST",
          "/clients/webinars/recordings/words",
          "{\"words\":[{\"t\":\"Um\",\"s\":1,\"e\":1.3,\"p\":\"Ana\"}],\"videoUrl\":\"https://example.com/v.mp4\","
              + "\"suggestions\":{\"fillers\":[{\"word\":0,\"start\":1,\"end\":1.3}],\"pauses\":[]},"
              + "\"edit\":{\"id\":\"e0\",\"version\":1,\"status\":\"READY\",\"cuts\":[[2,3.5]],\"createdAt\":\"x\"}}");
      server.onJson("POST", "/clients/webinars/recordings/edit/save", "{\"id\":\"e1\",\"version\":2,\"status\":\"PENDING\",\"cuts\":[[1,1.3]],\"createdAt\":\"x\"}");
      server.onJson("POST", "/clients/webinars/recordings/edit/get", "{}");
      server.onJson("POST", "/clients/webinars/recordings/edit/revert", "{\"reverted\":true}");
      server.onJson("POST", "/clients/webinars/recordings/public-version", "{\"id\":\"r1\",\"publicVersion\":\"ORIGINAL\"}");
      server.onJson("POST", "/clients/webinars/recordings/prepare", "{\"id\":\"r1\",\"status\":\"READY\",\"editStatus\":\"PENDING\"}");
      Webinars w = new Webinars(server.client());

      RecordingWords words = w.recordingWords("w1", "r1");
      assertBody(server, "/clients/webinars/recordings/words", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      assertEquals("Um", words.words().get(0).text());
      assertEquals("Ana", words.words().get(0).speaker());
      assertEquals(1.0, words.suggestions().fillers().get(0).start());
      assertEquals(new Cut(2, 3.5), words.edit().cuts().get(0), "cuts read from [start, end]");

      RecordingEdit saved =
          w.saveEdit("w1", "r1", EditInput.of(List.of(words.suggestions().fillers().get(0).toCut())).withTrimStart(0.5));
      assertEquals(2, saved.version());
      assertBody(
          server,
          "/clients/webinars/recordings/edit/save",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"cuts\":[[1.0,1.3]],\"trimStart\":0.5}");
      assertNull(w.getEdit("w1", "r1"));
      assertBody(server, "/clients/webinars/recordings/edit/get", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      w.revertEdit("w1", "r1");
      assertBody(server, "/clients/webinars/recordings/edit/revert", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      assertEquals("ORIGINAL", w.setPublicVersion("w1", "r1", PublicVersion.ORIGINAL).publicVersion());
      assertBody(server, "/clients/webinars/recordings/public-version", "{\"id\":\"w1\",\"recordingId\":\"r1\",\"version\":\"ORIGINAL\"}");
      assertEquals("PENDING", w.prepareForEditing("w1", "r1").editStatus());
      assertBody(server, "/clients/webinars/recordings/prepare", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");

      int before = server.requests().size();
      IllegalArgumentException bad =
          assertThrows(IllegalArgumentException.class, () -> w.saveEdit("w1", "r1", EditInput.of(List.of(Cut.of(5, 2)))));
      assertTrue(bad.getMessage().contains("end after start"));
      assertThrows(IllegalArgumentException.class, () -> w.saveEdit("w1", "r1", EditInput.of(List.of(Cut.of(-1, 2)))));
      assertThrows(IllegalArgumentException.class, () -> w.saveEdit("w1", "r1", EditInput.of(List.of(Cut.of(1, Double.NaN)))));
      assertEquals(before, server.requests().size(), "nothing sent for a bad cut");
    }
  }

  @Test
  void clipsAndContent() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      String content =
          "{\"status\":\"READY\",\"summary\":\"S\",\"chapters\":[{\"title\":\"Intro\",\"start\":0}],"
              + "\"speakers\":[{\"name\":\"Ana\",\"summary\":\"s\",\"quotes\":[{\"text\":\"q\",\"start\":12.5}],\"linkedin\":\"post\",\"xThread\":[\"1\",\"2\"]}],"
              + "\"clips\":[{\"id\":\"c1\",\"start\":10,\"end\":45,\"status\":\"READY\",\"source\":\"GENERATED\"}]}";
      server.onJson("POST", "/clients/webinars/content/get", content);
      server.onJson("POST", "/clients/webinars/content/generate", "{\"status\":\"PENDING\"}");
      server.onJson("POST", "/clients/webinars/clips/create", "{\"id\":\"c2\",\"start\":60,\"end\":95,\"status\":\"PENDING\",\"source\":\"MANUAL\"}");
      server.onJson("POST", "/clients/webinars/clips/update", "{\"id\":\"c2\",\"title\":\"Better\"}");
      server.onJson("POST", "/clients/webinars/clips/url", "{\"url\":\"https://example.com/c2-wide.mp4\"}");
      server.onJson("POST", "/clients/webinars/clips/delete", "{\"deleted\":true}");
      Webinars w = new Webinars(server.client());

      RecordingContent c = w.content("w1", "r1");
      assertBody(server, "/clients/webinars/content/get", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      assertEquals("c1", c.clips().get(0).id());
      assertEquals(12.5, c.speakers().get(0).quotes().get(0).start());
      assertEquals(List.of("1", "2"), c.speakers().get(0).xThread());
      assertEquals("Intro", c.chapters().get(0).title());
      assertTrue(w.regenerateContent("w1", "r1").clips().isEmpty());
      assertBody(server, "/clients/webinars/content/generate", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");

      w.createClip("w1", "r1", 60, 95, ClipChanges.create().title("Pricing").start(1));
      assertBody(server, "/clients/webinars/clips/create", "{\"id\":\"w1\",\"recordingId\":\"r1\",\"start\":60.0,\"end\":95.0,\"title\":\"Pricing\"}");
      w.createClip("w1", "r1", 3, 33);
      assertBody(server, "/clients/webinars/clips/create", "{\"id\":\"w1\",\"recordingId\":\"r1\",\"start\":3.0,\"end\":33.0}");
      w.updateClip("w1", "c2", ClipChanges.create().title("Better").hashtags(List.of("launch")));
      assertBody(server, "/clients/webinars/clips/update", "{\"id\":\"w1\",\"clipId\":\"c2\",\"title\":\"Better\",\"hashtags\":[\"launch\"]}");
      assertEquals("https://example.com/c2-wide.mp4", w.clipUrl("w1", "c2", ClipFile.WIDE));
      assertBody(server, "/clients/webinars/clips/url", "{\"id\":\"w1\",\"clipId\":\"c2\",\"variant\":\"WIDE\"}");
      w.clipUrl("w1", "c2");
      assertBody(server, "/clients/webinars/clips/url", "{\"id\":\"w1\",\"clipId\":\"c2\",\"variant\":\"VERTICAL\"}");
      w.deleteClip("w1", "c2");
      assertBody(server, "/clients/webinars/clips/delete", "{\"id\":\"w1\",\"clipId\":\"c2\"}");
    }
  }

  @Test
  void remindersStageLimitAndStageInEngagement() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST", "/clients/webinars/save",
          "{\"id\":\"w1\",\"title\":\"T\",\"reminderDayOn\":false,\"reminderHourOn\":true,\"maxStageGuests\":3}");
      server.onJson(
          "POST", "/clients/webinars/engagement",
          "{\"version\":4,\"polls\":[],\"questions\":[],\"pin\":null,\"stage\":{\"maxGuests\":3,\"seatsLeft\":2,"
              + "\"queue\":[{\"id\":\"s1\",\"personId\":\"p1\",\"name\":\"Ana\",\"status\":\"REQUESTED\"}],\"guests\":[]}}");
      Webinars w = new Webinars(server.client());
      Webinar made =
          w.create(
              WebinarInput.of("T", "2027-02-03T17:00:00Z", "UTC").reminderDayOn(false).reminderHourOn(true).maxStageGuests(3));
      assertEquals(Boolean.FALSE, made.reminderDayOn());
      assertEquals(Boolean.TRUE, made.reminderHourOn());
      assertEquals(3, made.maxStageGuests());
      assertBody(
          server,
          "/clients/webinars/save",
          "{\"title\":\"T\",\"startsAt\":\"2027-02-03T17:00:00Z\",\"timeZone\":\"UTC\",\"reminderDayOn\":false,"
              + "\"reminderHourOn\":true,\"maxStageGuests\":3}");
      Engagement.Stage stage = w.engagement("w1").stage();
      assertEquals(2, stage.seatsLeft());
      assertEquals("p1", stage.queue().get(0).personId());
      assertTrue(stage.guests().isEmpty());
    }
  }

  @Test
  void enhanceAudioAndSaveEditWithSilencesFillerModeAndEnhancedSound() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST", "/clients/webinars/recordings/enhance",
          "{\"id\":\"r1\",\"status\":\"READY\",\"enhanceAudio\":true,\"enhanced\":false,\"soundOnly\":false}");
      server.onJson(
          "POST", "/clients/webinars/recordings/edit/save",
          "{\"id\":\"e2\",\"version\":2,\"status\":\"PENDING\",\"cuts\":[],\"silences\":[[4,4.4]],"
              + "\"fillerMode\":\"SILENCE\",\"enhanceAudio\":true}");
      Webinars w = new Webinars(server.client());
      WebinarRecording rec = w.enhanceAudio("w1", "r1", true);
      assertEquals(Boolean.TRUE, rec.enhanceAudio());
      assertEquals(Boolean.FALSE, rec.enhanced());
      assertEquals(Boolean.FALSE, rec.soundOnly());
      assertBody(server, "/clients/webinars/recordings/enhance", "{\"id\":\"w1\",\"recordingId\":\"r1\",\"enhanceAudio\":true}");
      RecordingEdit e =
          w.saveEdit(
              "w1", "r1",
              EditInput.of(List.of())
                  .withSilences(List.of(Cut.of(4, 4.4)))
                  .withFillerMode(FillerMode.SILENCE)
                  .withEnhanceAudio(true));
      assertEquals(List.of(Cut.of(4, 4.4)), e.silences());
      assertEquals("SILENCE", e.fillerMode());
      assertBody(
          server,
          "/clients/webinars/recordings/edit/save",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"cuts\":[],\"silences\":[[4.0,4.4]],\"fillerMode\":\"SILENCE\","
              + "\"enhanceAudio\":true}");
      assertThrows(
          IllegalArgumentException.class,
          () -> w.saveEdit("w1", "r1", EditInput.of(List.of()).withSilences(List.of(Cut.of(3, 1)))));
      assertThrows(IllegalArgumentException.class, () -> w.enhanceAudio("w1", "", true));
    }
  }

  @Test
  void clipsCarryTheirScore() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST", "/clients/webinars/content/get",
          "{\"status\":\"READY\",\"clips\":[{\"id\":\"c1\",\"start\":1,\"end\":40,\"status\":\"READY\",\"score\":82,"
              + "\"scoreReason\":\"strong hook\"},{\"id\":\"c2\",\"start\":50,\"end\":80,\"status\":\"READY\"}]}");
      List<Clip> clips = new Webinars(server.client()).content("w1", "r1").clips();
      assertEquals(82, clips.get(0).score());
      assertEquals("strong hook", clips.get(0).scoreReason());
      assertNull(clips.get(1).score());
    }
  }

  @Test
  void translationsGetRequestRemoveUrl() {
    String answer =
        "{\"languages\":[{\"code\":\"es\",\"name\":\"Spanish\"}],\"translations\":[{\"language\":\"es\","
            + "\"name\":\"Spanish\",\"version\":\"ORIGINAL\",\"status\":\"PENDING\"}],\"hasCaptions\":true,"
            + "\"hasTranscript\":true,\"shownVersion\":\"ORIGINAL\"}";
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/webinars/recordings/translations/get", answer);
      server.onJson("POST", "/clients/webinars/recordings/translations/request", answer);
      server.onJson("POST", "/clients/webinars/recordings/translations/remove", "{\"languages\":[],\"translations\":[]}");
      server.onJson("POST", "/clients/webinars/recordings/translations/url", "{\"url\":\"https://example.com/es.vtt\"}");
      Webinars w = new Webinars(server.client());
      TranslationsResponse t = w.translations("w1", "r1");
      assertEquals("es", t.languages().get(0).code());
      assertEquals("PENDING", t.translations().get(0).status());
      assertEquals("ORIGINAL", t.shownVersion());
      assertBody(server, "/clients/webinars/recordings/translations/get", "{\"id\":\"w1\",\"recordingId\":\"r1\"}");
      w.requestTranslations("w1", "r1", List.of("es", "fr"));
      assertBody(
          server, "/clients/webinars/recordings/translations/request",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"languages\":[\"es\",\"fr\"]}");
      assertTrue(w.removeTranslation("w1", "r1", "es").translations().isEmpty());
      assertBody(
          server, "/clients/webinars/recordings/translations/remove",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"language\":\"es\"}");
      assertEquals("https://example.com/es.vtt", w.translationUrl("w1", "r1", "es"));
      assertBody(
          server, "/clients/webinars/recordings/translations/url",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"language\":\"es\",\"file\":\"CAPTIONS\"}");
      w.translationUrl("w1", "r1", "es", TranslationFile.TRANSCRIPT, PublicVersion.EDITED);
      assertBody(
          server, "/clients/webinars/recordings/translations/url",
          "{\"id\":\"w1\",\"recordingId\":\"r1\",\"language\":\"es\",\"file\":\"TRANSCRIPT\",\"version\":\"EDITED\"}");
      assertThrows(IllegalArgumentException.class, () -> w.requestTranslations("w1", "r1", List.of()));
      assertThrows(IllegalArgumentException.class, () -> w.removeTranslation("w1", "r1", " "));
    }
  }

  @Test
  void registrationSyncRoutes() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST", "/clients/webinars/sync/list",
          "{\"destinations\":[{\"id\":\"d1\",\"kind\":\"WEBHOOK\",\"enabled\":true,\"urlHost\":\"hooks.example.com\"}]}");
      server.onJson(
          "POST", "/clients/webinars/sync/webhook/add",
          "{\"id\":\"d1\",\"kind\":\"WEBHOOK\",\"enabled\":true,\"secret\":\"whsec_once\"}");
      server.onJson(
          "POST", "/clients/webinars/sync/hubspot/connect",
          "{\"id\":\"d2\",\"kind\":\"HUBSPOT\",\"enabled\":true,\"tokenHint\":\"abcd\",\"listId\":\"12\",\"marketingEvent\":false}");
      server.onJson("POST", "/clients/webinars/sync/update", "{\"id\":\"d1\",\"kind\":\"WEBHOOK\",\"enabled\":false}");
      server.onJson("POST", "/clients/webinars/sync/remove", "{\"removed\":true}");
      server.onJson(
          "POST", "/clients/webinars/sync/test",
          "{\"id\":\"x1\",\"destinationId\":\"d1\",\"event\":\"TEST\",\"status\":\"DELIVERED\",\"attempts\":1,\"httpStatus\":200}");
      server.onJson(
          "POST", "/clients/webinars/sync/deliveries",
          "{\"deliveries\":[{\"id\":\"x1\",\"destinationId\":\"d1\",\"event\":\"REGISTERED\",\"status\":\"SKIPPED\",\"attempts\":0}]}");
      Webinars w = new Webinars(server.client());
      assertEquals("hooks.example.com", w.syncDestinations("w1").get(0).urlHost());
      assertBody(server, "/clients/webinars/sync/list", "{\"id\":\"w1\"}");
      assertEquals("whsec_once", w.addWebhook("w1", "https://hooks.example.com/autessa").secret());
      assertBody(server, "/clients/webinars/sync/webhook/add", "{\"id\":\"w1\",\"url\":\"https://hooks.example.com/autessa\"}");
      assertEquals("abcd", w.connectHubSpot("w1", "pat-na1-token", "12", false).tokenHint());
      assertBody(
          server, "/clients/webinars/sync/hubspot/connect",
          "{\"id\":\"w1\",\"token\":\"pat-na1-token\",\"listId\":\"12\",\"marketingEvent\":false}");
      w.connectHubSpot("w1", "pat-na1-token");
      assertBody(server, "/clients/webinars/sync/hubspot/connect", "{\"id\":\"w1\",\"token\":\"pat-na1-token\"}");
      assertEquals(Boolean.FALSE, w.updateDestination("w1", "d1", DestinationChanges.create().enabled(false)).enabled());
      assertBody(server, "/clients/webinars/sync/update", "{\"id\":\"w1\",\"destinationId\":\"d1\",\"enabled\":false}");
      w.updateDestination("w1", "d2", DestinationChanges.create().listId("").marketingEvent(true));
      assertBody(
          server, "/clients/webinars/sync/update",
          "{\"id\":\"w1\",\"destinationId\":\"d2\",\"listId\":\"\",\"marketingEvent\":true}");
      w.removeDestination("w1", "d1");
      assertBody(server, "/clients/webinars/sync/remove", "{\"id\":\"w1\",\"destinationId\":\"d1\"}");
      assertEquals(200, w.testDestination("w1", "d1").httpStatus());
      assertBody(server, "/clients/webinars/sync/test", "{\"id\":\"w1\",\"destinationId\":\"d1\"}");
      assertEquals("SKIPPED", w.deliveries("w1", "d1", 50).get(0).status());
      assertBody(server, "/clients/webinars/sync/deliveries", "{\"id\":\"w1\",\"destinationId\":\"d1\",\"limit\":50}");
      w.deliveries("w1", "d1");
      assertBody(server, "/clients/webinars/sync/deliveries", "{\"id\":\"w1\",\"destinationId\":\"d1\"}");
      int sent = server.requests().size();
      assertThrows(IllegalArgumentException.class, () -> w.addWebhook("w1", ""));
      assertThrows(IllegalArgumentException.class, () -> w.connectHubSpot("w1", " "));
      assertThrows(IllegalArgumentException.class, () -> w.removeDestination("w1", null));
      assertThrows(IllegalArgumentException.class, () -> w.deliveries("w1", "d1", 500));
      assertThrows(NullPointerException.class, () -> w.updateDestination("w1", "d1", null));
      assertEquals(sent, server.requests().size(), "nothing more was sent");
    }
  }

  @Test
  void teleprompterReadSaveAndScriptChanged() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson(
          "POST", "/clients/webinars/teleprompter",
          "{\"script\":{\"kind\":\"SCRIPT\",\"text\":\"Hello\",\"version\":3},\"notes\":null}");
      server.on(
          "POST", "/clients/webinars/teleprompter/save",
          Response.ok("{\"script\":{\"kind\":\"SCRIPT\",\"text\":\"Hello all\",\"version\":4}}"),
          Response.json(
              409,
              "{\"errors\":[\"Someone else changed the script.\"],\"errorCode\":\"SCRIPT_CHANGED\","
                  + "\"error\":{\"code\":\"SCRIPT_CHANGED\",\"message\":\"Someone else changed the script.\"}}"));
      Webinars w = new Webinars(server.client());
      Teleprompter t = w.teleprompter("w1");
      assertEquals(3L, t.script().version());
      assertNull(t.notes());
      assertBody(server, "/clients/webinars/teleprompter", "{\"id\":\"w1\"}");
      assertEquals(4L, w.saveTeleprompter("w1", TeleprompterKind.SCRIPT, "Hello all", 3L).script().version());
      assertBody(
          server, "/clients/webinars/teleprompter/save",
          "{\"id\":\"w1\",\"kind\":\"SCRIPT\",\"text\":\"Hello all\",\"baseVersion\":3}");
      ScriptChangedException e =
          assertThrows(ScriptChangedException.class, () -> w.saveTeleprompter("w1", TeleprompterKind.SCRIPT, "x", 3L));
      assertEquals(409, e.getStatus());
      assertEquals("SCRIPT_CHANGED", e.getCode());
      assertTrue(e instanceof AutessaException);
      assertThrows(NullPointerException.class, () -> w.saveTeleprompter("w1", null, "x", null));
      assertThrows(IllegalArgumentException.class, () -> w.teleprompter(""));
    }
  }

  @Test
  void otherConflictsStayPlainAutessaExceptions() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on(
          "POST", "/clients/webinars/teleprompter/save",
          Response.json(409, "{\"errors\":[\"Something else.\"],\"errorCode\":\"OTHER\",\"error\":{\"code\":\"OTHER\"}}"));
      AutessaException e =
          assertThrows(
              AutessaException.class,
              () -> new Webinars(server.client()).saveTeleprompter("w1", TeleprompterKind.NOTES, "", null));
      assertFalse(e instanceof ScriptChangedException);
    }
  }

  private static final String SECRET = "whsec_test";
  private static final Instant NOW = Instant.ofEpochSecond(1_800_000_000L);
  private static final String PAYLOAD =
      "{\"event\":\"webinar.attendance\",\"deliveryId\":\"x1\",\"webinar\":{\"id\":\"w1\",\"title\":\"Launch day\","
          + "\"startsAt\":\"2027-02-03T17:00:00Z\",\"timeZone\":\"UTC\"},\"registrant\":{\"id\":\"p1\",\"name\":\"Ana Diaz\","
          + "\"email\":\"ana@example.com\",\"answers\":[{\"question\":\"Company\",\"answer\":\"Example Inc\"}],"
          + "\"marketingOptIn\":true,\"registeredAt\":\"2027-01-20T15:04:05Z\"},"
          + "\"attendance\":{\"joined\":true,\"joinedAt\":\"2027-02-03T17:01:10Z\",\"minutesWatched\":42}}";

  private static byte[] payload() {
    return PAYLOAD.getBytes(StandardCharsets.UTF_8);
  }

  @Test
  void verifyWebhookSignatureAcceptsWhatAutessaSends() throws Exception {
    String ts = Long.toString(NOW.getEpochSecond());
    String header = Webhooks.sign(payload(), SECRET, ts);
    assertTrue(header.matches("sha256=[0-9a-f]{64}"));
    assertTrue(Webinars.verifyWebhookSignature(SECRET, ts, payload(), header, Webhooks.DEFAULT_TOLERANCE, NOW));
    WebinarWebhookPayload event = JSON.readValue(PAYLOAD, WebinarWebhookPayload.class);
    assertEquals("webinar.attendance", event.event());
    assertEquals("Company", event.registrant().answers().get(0).question());
    assertEquals(42, event.attendance().minutesWatched());
  }

  @Test
  void verifyWebhookSignatureRefusesABadSignature() {
    String ts = Long.toString(NOW.getEpochSecond());
    String header = Webhooks.sign(payload(), SECRET, ts);
    Duration tol = Webhooks.DEFAULT_TOLERANCE;
    assertFalse(Webinars.verifyWebhookSignature(SECRET, ts, payload(), "sha256=" + "0".repeat(64), tol, NOW));
    assertFalse(Webinars.verifyWebhookSignature(SECRET, ts, (PAYLOAD + " ").getBytes(StandardCharsets.UTF_8), header, tol, NOW));
    assertFalse(Webinars.verifyWebhookSignature("whsec_other", ts, payload(), header, tol, NOW));
    assertFalse(Webinars.verifyWebhookSignature(SECRET, Long.toString(NOW.getEpochSecond() + 1), payload(), header, tol, NOW));
    assertFalse(Webinars.verifyWebhookSignature(SECRET, ts, payload(), null, tol, NOW));
    assertFalse(Webinars.verifyWebhookSignature(SECRET, null, payload(), header, tol, NOW));
    assertFalse(Webinars.verifyWebhookSignature(SECRET, ts, PAYLOAD, header), "real clock: far from the 2027 timestamp");
  }

  @Test
  void verifyWebhookSignatureRefusesAStaleTimestamp() {
    String ts = Long.toString(NOW.getEpochSecond());
    String header = Webhooks.sign(payload(), SECRET, ts);
    Instant later = NOW.plusSeconds(600);
    assertFalse(Webinars.verifyWebhookSignature(SECRET, ts, payload(), header, Webhooks.DEFAULT_TOLERANCE, later));
    assertTrue(Webinars.verifyWebhookSignature(SECRET, ts, payload(), header, Duration.ofSeconds(900), later));
    String fresh = Long.toString(Instant.now().getEpochSecond());
    assertTrue(Webinars.verifyWebhookSignature(SECRET, fresh, PAYLOAD, Webhooks.sign(payload(), SECRET, fresh)));
  }

  @Test
  void checksArgumentsBeforeCalling() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      Webinars w = new Webinars(server.client());
      assertTrue(assertThrows(IllegalArgumentException.class, () -> w.get("")).getMessage().contains("id is required"));
      assertThrows(IllegalArgumentException.class, () -> w.get(null));
      assertThrows(IllegalArgumentException.class, () -> w.removePerson("w1", " "));
      assertThrows(IllegalArgumentException.class, () -> w.recordingWords("w1", null));
      assertThrows(IllegalArgumentException.class, () -> w.deleteClip("w1", ""));
      assertTrue(
          assertThrows(IllegalArgumentException.class, () -> w.setLinks("w1", LinksInput.create().embed("SITES")))
              .getMessage()
              .contains("at least one site"));
      assertThrows(
          IllegalArgumentException.class, () -> w.setLinks("w1", LinksInput.create().embed("SITES").embedSites(List.of())));
      assertThrows(NullPointerException.class, () -> w.create(null));
      assertTrue(server.requests().isEmpty(), "nothing was sent");
    }
  }

  @Test
  void aKeyWithoutWebinarsIsAPermissionException() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on(
          "POST",
          "/clients/webinars/list",
          Response.json(
              403,
              "{\"errors\":[\"No Webinars permission\"],\"errorCode\":\"WEBINARS_PERMISSION_REQUIRED\","
                  + "\"error\":{\"code\":\"WEBINARS_PERMISSION_REQUIRED\",\"message\":\"No Webinars permission\"}}"));
      PermissionException e = assertThrows(PermissionException.class, () -> new Webinars(server.client()).list());
      assertEquals(403, e.getStatus());
      assertEquals("WEBINARS_PERMISSION_REQUIRED", e.getCode());
      assertTrue(e.getHint() != null && e.getHint().contains("Webinars"), "the hint names the feature: " + e.getHint());
    }
  }

  // ---- embed --------------------------------------------------------------------------------------

  @Test
  void embedSnippetHasTheViewEscapesTheTitleAndListensOnlyToItsFrameAndOrigin() {
    String html = Embed.snippet(EMBED, Embed.View.REGISTER, null, "Launch \"day\" <live> & more");
    assertTrue(html.contains("src=\"" + EMBED + "?view=register\""), html);
    assertTrue(html.contains("title=\"Launch &quot;day&quot; &lt;live&gt; &amp; more\""), html);
    assertTrue(html.contains("allow=\"autoplay; fullscreen; picture-in-picture; screen-wake-lock\""));
    assertTrue(html.contains("e.origin!=='https://builder.autessa.com'"));
    assertTrue(html.contains("e.source!==f.contentWindow"));
    assertTrue(html.contains("height:720px"));
    String id = "autessa-webinar-0123456789abcdef0123456789abcdef";
    assertEquals(
        "<iframe id=\"" + id + "\" src=\"" + EMBED + "\" title=\"Webinar\" style=\"width:100%;height:320px;border:0\""
            + " allow=\"autoplay; fullscreen; picture-in-picture; screen-wake-lock\" allowfullscreen></iframe>\n"
            + "<script>(function(){var f=document.getElementById('" + id + "');window.addEventListener('message',function(e){"
            + "if(e.origin!=='https://builder.autessa.com'||!f||e.source!==f.contentWindow)return;var d=e.data;"
            + "if(d&&d.type==='autessa-webinar:resize'&&typeof d.height==='number')"
            + "f.style.height=Math.max(320,Math.min(4000,Math.round(d.height)))+'px';});})();</script>",
        Embed.snippet(EMBED, null, 10, null),
        "the same output as the JavaScript package's embedSnippet");
    assertTrue(Embed.snippet(EMBED, null, 99999, null).contains("height:4000px"));
  }

  @Test
  void embedSnippetEscapesTheQueryAndReplacesAnEarlierView() {
    String html = Embed.snippet(EMBED + "?view=watch&a=1&b=2", Embed.View.REPLAY);
    assertTrue(html.contains("src=\"" + EMBED + "?a=1&amp;b=2&amp;view=replay\""), html);
    assertTrue(Embed.snippet("https://Example.COM:8443/embed/webinar/abcdefghij_KLMNO-").contains("e.origin!=='https://example.com:8443'"));
  }

  @Test
  void embedRefusesAnythingButAnHttpsWebinarEmbedLink() {
    assertTrue(
        assertThrows(IllegalArgumentException.class, () -> Embed.snippet("http://builder.autessa.com/embed/webinar/0123456789abcdef"))
            .getMessage()
            .contains("https"));
    assertTrue(
        assertThrows(IllegalArgumentException.class, () -> Embed.snippet("https://evil.example/somewhere"))
            .getMessage()
            .contains("embed link"));
    assertTrue(assertThrows(IllegalArgumentException.class, () -> Embed.snippet("not a url")).getMessage().contains("embed link"));
    assertThrows(IllegalArgumentException.class, () -> Embed.snippet("https://builder.autessa.com/embed/webinar/short"));
    assertThrows(IllegalArgumentException.class, () -> Embed.snippet("https://builder.autessa.com/embed/webinar/0123456789abcdef/x"));
    assertThrows(IllegalArgumentException.class, () -> Embed.snippet("https://builder.autessa.com/embed/webinar/0123456789abcdef\"><script>"));
    assertThrows(IllegalArgumentException.class, () -> Embed.snippet("/embed/webinar/0123456789abcdef"));
    assertThrows(IllegalArgumentException.class, () -> Embed.snippet(null));
  }
}
