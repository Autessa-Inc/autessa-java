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

package com.autessa.redact;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.ValidationException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.RedactCreateItemRequest;
import com.autessa.generated.model.RedactCreateItemRequest.FormatEnum;
import com.autessa.generated.model.RedactionEvidence;
import com.autessa.generated.model.RedactItem;
import com.autessa.generated.model.RedactItemStatus;
import com.autessa.generated.model.RedactJob;
import com.autessa.generated.model.RedactRequest;
import com.autessa.generated.model.RedactReviewRequest;
import com.autessa.generated.model.RedactSubmitJobRequest;
import com.autessa.generated.model.RedactUploadsRequest;
import com.autessa.generated.model.RedactionType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RedactTest {

  private static final String DONE =
      "{\"itemId\":\"it_1\",\"status\":\"COMPLETED\",\"redactedAudioUrl\":\"https://example.com/r.wav\","
          + "\"redactions\":[{\"type\":\"CARD_NUMBER\",\"startMs\":1200,\"endMs\":5400,\"channel\":0}]}";

  private MockAutessaServer server;
  private Redact redact;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    redact = new Redact(server.client());
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  @Test
  void redactFileUploadsMultipartAndWaits(@TempDir Path dir) throws Exception {
    Path wav = dir.resolve("call.wav");
    Files.write(wav, new byte[] {82, 73, 70, 70});
    server.onJson("POST", "/clients/call-redaction/redact", "{\"itemId\":\"it_1\",\"status\":\"QUEUED\"}");
    server.on(
        "GET",
        "/clients/call-redaction/items/it_1",
        Response.ok("{\"itemId\":\"it_1\",\"status\":\"TRANSCRIBING\"}"),
        Response.ok(DONE));
    RedactItem item = redact.redactFile(wav, new RedactRequest().addTypesItem(RedactionType.CARD_NUMBER));
    assertEquals(RedactItemStatus.COMPLETED, item.getStatus());
    assertEquals("CARD_NUMBER", item.getRedactions().get(0).getType());
    RecordedRequest upload = server.requests("POST", "/clients/call-redaction/redact").get(0);
    String body = upload.bodyText();
    assertTrue(body.contains("name=\"file\"; filename=\"call.wav\""));
    assertTrue(body.contains("name=\"options\""));
    assertTrue(body.contains("\"types\":[\"CARD_NUMBER\"]"), body);
    assertFalse(body.contains("\"redact\":"), body);
    assertEquals(2, server.requests("GET", "/clients/call-redaction/items/it_1").size());
  }

  @Test
  void redactFileReturnsAtOnceWhenAlreadyDone() {
    server.onJson("POST", "/clients/call-redaction/redact", DONE);
    RedactItem item = redact.redactFile(new byte[] {1}, "a.wav", null);
    assertTrue(Redact.isFinished(item));
    assertFalse(server.last().bodyText().contains("name=\"options\""));
  }

  @Test
  void redactByUrl() {
    server.onJson("POST", "/clients/call-redaction/redact", "{\"itemId\":\"it_2\",\"status\":\"QUEUED\"}");
    redact.redact(new RedactRequest().audioUrl(java.net.URI.create("https://example.com/a.wav")).externalId("call-77"));
    assertEquals("call-77", server.last().json().get("externalId").asText());
  }

  @Test
  void jobsListPagesWithAfter() {
    server.onJson("POST", "/clients/call-redaction/jobs", "{\"jobId\":\"job_1\",\"itemCount\":2}");
    server.on(
        "GET",
        "/clients/call-redaction/jobs",
        req ->
            req.query().get("after") == null
                ? Response.ok("{\"jobs\":[{\"jobId\":\"job_1\"}],\"next\":\"t2\"}")
                : Response.ok("{\"jobs\":[{\"jobId\":\"job_0\"}],\"next\":null}"));
    server.on(
        "GET",
        "/clients/call-redaction/jobs/job_1",
        Response.ok("{\"jobId\":\"job_1\",\"status\":\"RUNNING\"}"),
        Response.ok("{\"jobId\":\"job_1\",\"status\":\"COMPLETED\"}"));
    server.onJson("GET", "/clients/call-redaction/jobs/job_1/items", "{\"items\":[{\"itemId\":\"a\"}],\"next\":null}");
    server.onJson("POST", "/clients/call-redaction/jobs/job_1/retry-failed", "{\"jobId\":\"job_1\",\"retried\":3}");

    assertEquals("job_1", redact.submitJob(new RedactSubmitJobRequest().manifestUrl("https://example.com/m.csv")).getJobId());
    List<String> ids = redact.listJobs().stream().map(RedactJob::getJobId).toList();
    assertEquals(List.of("job_1", "job_0"), ids);
    assertEquals(RedactJob.StatusEnum.COMPLETED, redact.waitForJob("job_1").getStatus());
    assertEquals(1, redact.listJobItems("job_1", RedactItemStatus.FAILED, true).toList().size());
    assertEquals("FAILED", server.last().query().get("status"));
    assertEquals("true", server.last().query().get("needsReview"));
    assertEquals(3, redact.retryFailed("job_1"));
  }

  @Test
  void itemCallsAndReview() {
    server.onJson("GET", "/clients/call-redaction/items", DONE);
    server.onJson("DELETE", "/clients/call-redaction/items/it_1", "{\"itemId\":\"it_1\",\"status\":\"PURGED\"}");
    server.onJson("GET", "/clients/call-redaction/review", "{\"items\":[{\"itemId\":\"it_1\"}]}");
    server.onJson("GET", "/clients/call-redaction/items/it_1/review-media", "{\"itemId\":\"it_1\",\"expiresInSeconds\":300}");
    server.onJson("POST", "/clients/call-redaction/items/it_1/review", DONE);
    server.onJson("POST", "/clients/call-redaction/uploads", "{\"uploads\":[],\"maxBytes\":100}");
    server.onJson("GET", "/clients/call-redaction/bucket-access", "{\"externalId\":\"ext-1\"}");
    assertEquals("it_1", redact.getItemByExternalId("call-77").getItemId());
    assertEquals("call-77", server.last().query().get("externalId"));
    assertEquals("PURGED", redact.deleteItem("it_1").getStatus().getValue());
    assertEquals(1, redact.reviewQueue().toList().size());
    assertEquals(300, redact.getReviewMedia("it_1").getExpiresInSeconds());
    redact.submitReview("it_1", new RedactReviewRequest().decision(RedactReviewRequest.DecisionEnum.APPROVED));
    assertEquals("APPROVED", server.last().json().get("decision").asText());
    assertEquals(100, redact.createUploads(new RedactUploadsRequest()).getMaxBytes());
    assertEquals("ext-1", redact.bucketAccess().getExternalId());
  }

  @Test
  void chunkedUploadSplitsPerChannelAndFinalizes() {
    server.onJson("POST", "/clients/call-redaction/items", "{\"itemId\":\"it_9\",\"status\":\"RECEIVING\"}");
    server.on("PUT", "/clients/call-redaction/items/it_9/chunks/*", req -> Response.ok("{\"itemId\":\"it_9\"}"));
    server.onJson("POST", "/clients/call-redaction/items/it_9/finalize", "{\"itemId\":\"it_9\",\"status\":\"QUEUED\"}");
    server.onJson("GET", "/clients/call-redaction/items/it_9", DONE.replace("it_1", "it_9"));

    ChunkedUpload up =
        redact.startChunkedUpload(
            new RedactCreateItemRequest().format(FormatEnum.MULAW).sampleRateHz(8000).channels(2),
            4);
    up.write(0, new byte[] {1, 2, 3, 4, 5, 6});
    up.write(1, new byte[] {9, 9});
    up.write(0, new byte[] {7, 8});
    RedactItem result = up.finish();

    assertEquals("it_9", result.getItemId());
    assertEquals("mulaw", server.requests("POST", "/clients/call-redaction/items").get(0).json().get("format").asText());
    List<RecordedRequest> puts = server.requests().stream().filter(r -> r.method().equals("PUT")).toList();
    assertEquals(3, puts.size());
    assertEquals("/clients/call-redaction/items/it_9/chunks/0", puts.get(0).path());
    assertEquals("0", puts.get(0).query().get("channel"));
    assertArrayEquals(new byte[] {1, 2, 3, 4}, puts.get(0).body());
    assertEquals("/clients/call-redaction/items/it_9/chunks/1", puts.get(1).path());
    assertArrayEquals(new byte[] {5, 6, 7, 8}, puts.get(1).body());
    assertEquals("/clients/call-redaction/items/it_9/chunks/0", puts.get(2).path());
    assertEquals("1", puts.get(2).query().get("channel"));
    assertEquals("application/octet-stream", puts.get(0).header("Content-Type"));
    assertTrue(puts.get(0).header("Idempotency-Key") == null, "PUT is idempotent without a key");
    var total = server.requests("POST", "/clients/call-redaction/items/it_9/finalize").get(0).json().get("totalChunks");
    assertEquals(2, total.get("0").asInt(), "stereo sends the count per channel");
    assertEquals(1, total.get("1").asInt());
  }

  @Test
  void monoFinalizeSendsTotalChunks() {
    server.onJson("POST", "/clients/call-redaction/items", "{\"itemId\":\"m1\",\"status\":\"RECEIVING\"}");
    server.on("PUT", "/clients/call-redaction/items/m1/chunks/*", req -> Response.ok("{}"));
    server.onJson("POST", "/clients/call-redaction/items/m1/finalize", "{\"status\":\"QUEUED\"}");
    ChunkedUpload up =
        redact.startChunkedUpload(new RedactCreateItemRequest().format(FormatEnum.PCM16).sampleRateHz(16000).channels(1), 2);
    up.write(0, new byte[] {1, 2, 3});
    up.finishNoWait();
    assertEquals(2, server.last().json().get("totalChunks").asInt());
    assertThrows(IllegalStateException.class, () -> up.write(0, new byte[] {1}));
    assertThrows(IllegalArgumentException.class, () -> redact.appendChunk("m1", 0, 0, new byte[Redact.MAX_CHUNK_BYTES + 1]));
  }

  @Test
  void finalizeWithGapsIsAValidationError() {
    server.on(
        "POST",
        "/clients/call-redaction/items/g1/finalize",
        Response.json(422, "{\"error\":{\"code\":\"MISSING_CHUNKS\",\"message\":\"Missing chunks\",\"details\":{\"missing\":[2]}}}"));
    ValidationException e = assertThrows(ValidationException.class, () -> redact.finalizeItem("g1"));
    assertEquals("MISSING_CHUNKS", e.getCode());
    assertEquals(List.of(Map.of("channel", 0, "seq", 2)), e.getDetails().get("missing"));
    assertTrue(e.getErrorMessage().contains("channel 0 seq 2"), e.getErrorMessage());
  }

  private static final String MISSING_STEREO =
      "{\"errorCode\":\"MISSING_CHUNKS\",\"errorMessage\":\"Chunks are missing\","
          + "\"missing\":[{\"channel\":0,\"seq\":1},{\"channel\":1,\"seq\":0}],"
          + "\"missingByChannel\":{\"0\":[1],\"1\":[0]},\"missingSeqs\":[1,0]}";

  @Test
  void stereoFinishResendsMissingChunksFromTheSpoolOnce() {
    server.onJson("POST", "/clients/call-redaction/items", "{\"itemId\":\"st1\",\"status\":\"RECEIVING\"}");
    server.on("PUT", "/clients/call-redaction/items/st1/chunks/*", req -> Response.ok("{}"));
    server.on(
        "POST",
        "/clients/call-redaction/items/st1/finalize",
        Response.json(422, MISSING_STEREO),
        Response.ok("{\"itemId\":\"st1\",\"status\":\"QUEUED\"}"));
    ChunkedUpload up =
        redact.startChunkedUpload(
            new RedactCreateItemRequest().format(FormatEnum.MULAW).sampleRateHz(8000).channels(2), 2);
    up.write(0, new byte[] {1, 2, 3, 4});
    up.write(1, new byte[] {9, 8});
    Path spool = up.spoolPath();
    assertTrue(spool != null && Files.exists(spool), "sent chunks are spooled for a resend");
    assertFalse(new String(readAll(spool)).contains(new String(new byte[] {1, 2})), "the spool is encrypted");
    up.finishNoWait();

    List<RecordedRequest> finals = server.requests("POST", "/clients/call-redaction/items/st1/finalize");
    assertEquals(2, finals.size());
    assertEquals(2, finals.get(0).json().get("totalChunks").get("0").asInt());
    assertEquals(1, finals.get(0).json().get("totalChunks").get("1").asInt());
    assertEquals(finals.get(0).json().get("totalChunks"), finals.get(1).json().get("totalChunks"));
    List<RecordedRequest> puts = server.requests().stream().filter(r -> r.method().equals("PUT")).toList();
    assertEquals(5, puts.size(), "3 chunks, then the 2 missing ones again");
    assertEquals("/clients/call-redaction/items/st1/chunks/1", puts.get(3).path());
    assertEquals("0", puts.get(3).query().get("channel"));
    assertArrayEquals(new byte[] {3, 4}, puts.get(3).body());
    assertEquals("/clients/call-redaction/items/st1/chunks/0", puts.get(4).path());
    assertEquals("1", puts.get(4).query().get("channel"));
    assertArrayEquals(new byte[] {9, 8}, puts.get(4).body());
    assertFalse(Files.exists(spool), "the spool is deleted after finalize");
    assertNull(up.spoolPath());
  }

  @Test
  void stillMissingAfterOneResendNamesEveryChunk() {
    server.on("PUT", "/clients/call-redaction/items/st2/chunks/*", req -> Response.ok("{}"));
    server.on("POST", "/clients/call-redaction/items/st2/finalize", Response.json(422, MISSING_STEREO));
    List<String> asked = new java.util.ArrayList<>();
    ValidationException e =
        assertThrows(
            ValidationException.class,
            () -> redact.finalizeNoWait("st2", Map.of(0, 2, 1, 1), (ch, seq) -> {
              asked.add(ch + "/" + seq);
              return new byte[] {7};
            }));
    assertEquals(List.of("0/1", "1/0"), asked, "each missing chunk is re-sent once");
    assertEquals(2, server.requests("POST", "/clients/call-redaction/items/st2/finalize").size());
    assertEquals("MISSING_CHUNKS", e.getCode());
    assertEquals(422, e.getStatus());
    assertTrue(e.getErrorMessage().contains("channel 0 seq 1, channel 1 seq 0"), e.getErrorMessage());
    assertEquals(
        List.of(Map.of("channel", 0, "seq", 1), Map.of("channel", 1, "seq", 0)), e.getDetails().get("missing"));
  }

  @Test
  void missingSeqsAloneMeanChannelZeroAndMonoSendsANumber() {
    server.on("PUT", "/clients/call-redaction/items/m2/chunks/*", req -> Response.ok("{}"));
    server.on(
        "POST",
        "/clients/call-redaction/items/m2/finalize",
        Response.json(422, "{\"errorCode\":\"MISSING_CHUNKS\",\"errorMessage\":\"Missing\",\"missingSeqs\":[0]}"),
        Response.ok("{\"status\":\"QUEUED\"}"));
    redact.finalizeNoWait("m2", Map.of(0, 3), (ch, seq) -> new byte[] {5});
    RecordedRequest put = server.requests().stream().filter(r -> r.method().equals("PUT")).findFirst().orElseThrow();
    assertEquals("/clients/call-redaction/items/m2/chunks/0", put.path());
    assertEquals("0", put.query().get("channel"));
    assertEquals(3, server.requests("POST", "/clients/call-redaction/items/m2/finalize").get(0).json().get("totalChunks").asInt());
  }

  @Test
  void otherFinalizeErrorsAreNotRetried() {
    server.on(
        "POST",
        "/clients/call-redaction/items/x1/finalize",
        Response.json(400, "{\"errorCode\":\"INVALID_REQUEST\",\"errorMessage\":\"Item is not receiving\"}"));
    ValidationException e =
        assertThrows(ValidationException.class, () -> redact.finalizeNoWait("x1", Map.of(0, 1), (ch, seq) -> new byte[] {1}));
    assertEquals("INVALID_REQUEST", e.getCode());
    assertEquals(1, server.requests().size());
  }

  @Test
  void closeDeletesTheSpoolOfAnAbandonedUpload() {
    server.onJson("POST", "/clients/call-redaction/items", "{\"itemId\":\"ab1\",\"status\":\"RECEIVING\"}");
    server.on("PUT", "/clients/call-redaction/items/ab1/chunks/*", req -> Response.ok("{}"));
    Path spool;
    try (ChunkedUpload up = redact.startChunkedUpload(
        new RedactCreateItemRequest().format(FormatEnum.PCM16).sampleRateHz(16000).channels(1), 1)) {
      up.write(0, new byte[] {1});
      spool = up.spoolPath();
      assertTrue(Files.exists(spool));
    }
    assertFalse(Files.exists(spool));
  }

  @Test
  void aFailedLastChunkDeletesTheSpool() {
    server.onJson("POST", "/clients/call-redaction/items", "{\"itemId\":\"f1\",\"status\":\"RECEIVING\"}");
    server.on("PUT", "/clients/call-redaction/items/f1/chunks/0", req -> Response.ok("{}"));
    server.on("PUT", "/clients/call-redaction/items/f1/chunks/1", req -> Response.json(400, "{\"errors\":[\"Bad chunk\"]}"));
    ChunkedUpload up = redact.startChunkedUpload(
        new RedactCreateItemRequest().format(FormatEnum.PCM16).sampleRateHz(16000).channels(1), 2);
    up.write(0, new byte[] {1, 2, 3});
    Path spool = up.spoolPath();
    assertTrue(Files.exists(spool));
    assertThrows(ValidationException.class, up::finish);
    assertFalse(Files.exists(spool));
    assertTrue(server.requests().stream().noneMatch(r -> r.path().endsWith("/finalize")));
  }

  private static byte[] readAll(Path p) {
    try {
      return Files.readAllBytes(p);
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
  }

  @Test
  void evidenceReport() {
    server.onJson(
        "GET",
        "/clients/call-redaction/items/it_1/evidence",
        "{\"itemId\":\"it_1\",\"status\":\"READY\",\"redactions\":[{\"type\":\"CARD_NUMBER\",\"startMs\":1,\"endMs\":2}],"
            + "\"verification\":{\"passed\":true},\"redactionVersions\":{\"model\":\"m-3\"},"
            + "\"signature\":{\"algorithm\":\"HMAC-SHA256\",\"keyVersion\":2,\"value\":\"ab12\"}}");
    RedactionEvidence ev = redact.getEvidence("it_1", 30);
    assertEquals("30", server.last().query().get("waitSeconds"));
    assertFalse(Redact.isVerifying(ev));
    assertEquals(Boolean.TRUE, ev.getVerification().get("passed"));
    assertEquals("HMAC-SHA256", ev.getSignature().getAlgorithm());
    assertEquals(2, ev.getSignature().getKeyVersion());
    assertEquals("m-3", ev.getRedactionVersions().get("model"));

    server.on("POST", "/clients/call-redaction/evidence/verify", req -> Response.ok("{\"valid\":true,\"itemId\":\"it_1\"}"));
    assertTrue(redact.verifyEvidence(ev));
    assertEquals("ab12", server.last().json().at("/signature/value").asText());
  }

  @Test
  void evidenceWhileVerifyingAndAsPdf() {
    server.on(
        "GET",
        "/clients/call-redaction/items/v1/evidence",
        req -> Response.json(202, "{\"itemId\":\"v1\",\"status\":\"VERIFYING\"}"));
    assertTrue(Redact.isVerifying(redact.getEvidence("v1")));
    assertNull(redact.getEvidencePdf("v1", null));
    assertEquals("pdf", server.last().query().get("format"));
  }

  @Test
  void typesGoOnTheWire() {
    server.onJson("POST", "/clients/call-redaction/items", "{\"itemId\":\"r1\",\"status\":\"RECEIVING\"}");
    redact.createItem(new RedactCreateItemRequest().sampleRateHz(8000).types(List.of(RedactionType.CARD_NUMBER)));
    var body = server.last().json();
    assertEquals("CARD_NUMBER", body.get("types").get(0).asText());
    assertFalse(body.has("redact"));
  }

  @Test
  void appendChunkTakesTheChannelFirst() {
    server.on("PUT", "/clients/call-redaction/items/c1/chunks/*", req -> Response.ok("{}"));
    redact.appendChunk("c1", 1, 7, new byte[] {1});
    assertTrue(server.last().path().endsWith("/chunks/7"), server.last().path());
    assertEquals("1", server.last().query().get("channel"));
  }

  @Test
  void finalizeWaitsThroughQueuedAndAssembling() {
    server.onJson("POST", "/clients/call-redaction/items/q1/finalize", "{\"itemId\":\"q1\",\"status\":\"QUEUED\"}");
    String[] replies = {
      "{\"itemId\":\"q1\",\"status\":\"QUEUED\",\"format\":\"pcm16\",\"channels\":2}",
      "{\"itemId\":\"q1\",\"status\":\"ASSEMBLING\",\"format\":\"pcm16\",\"channels\":2}",
      "{\"itemId\":\"q1\",\"status\":\"COMPLETED\"}",
    };
    java.util.concurrent.atomic.AtomicInteger polls = new java.util.concurrent.atomic.AtomicInteger();
    server.on("GET", "/clients/call-redaction/items/q1", req -> Response.ok(replies[polls.getAndIncrement()]));
    assertEquals("QUEUED", redact.finalizeNoWait("q1", (Integer) null).getStatus().getValue());
    assertEquals(0, polls.get());
    redact.finalizeNoWait("q1", (Integer) null);
    assertEquals(RedactItemStatus.COMPLETED,
        redact.waitForItem("q1", java.time.Duration.ofMillis(1), java.time.Duration.ofSeconds(30)).getStatus());
    assertEquals(3, polls.get());
  }

  @Test
  void waitStopsOnAChunkedItemThatEnded() {
    server.onJson("GET", "/clients/call-redaction/items/x1",
        "{\"itemId\":\"x1\",\"status\":\"EXPIRED\",\"errorCode\":\"ABANDONED\",\"error\":\"Never finalized.\"}");
    RedactItem item = redact.waitForItem("x1", java.time.Duration.ofMillis(1), java.time.Duration.ofSeconds(30));
    assertEquals(RedactItemStatus.EXPIRED, item.getStatus());
    assertEquals("Never finalized.", item.getError());
  }

  @Test
  void waitsForTheEvidence() {
    server.on("GET", "/clients/call-redaction/items/x2/evidence",
        com.autessa.core.testing.Response.json(202, "{\"status\":\"VERIFYING\"}"),
        com.autessa.core.testing.Response.ok("{\"status\":\"READY\"}"));
    assertEquals("READY", redact.waitForEvidence("x2").getStatus().getValue());
    assertEquals(2, server.requests("GET", "/clients/call-redaction/items/x2/evidence").size());
  }

  @Test
  void readsMissingChunksFromAnError() {
    var missing = new com.autessa.core.errors.AutessaException(422, "MISSING_CHUNKS", "Missing.", null, null,
        java.util.Map.of("missing", java.util.List.of(java.util.Map.of("channel", 1, "seq", 4))));
    assertEquals(java.util.List.of(new MissingChunk(1, 4)), Redact.missingChunks(missing).orElseThrow());
    var other = new com.autessa.core.errors.AutessaException(404, "NOT_FOUND", "No.", null, null, null);
    assertEquals(java.util.Optional.empty(), Redact.missingChunks(other));
  }
}
