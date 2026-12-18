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

import com.autessa.core.AutessaClient;
import com.autessa.core.Waiter;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.Multipart;
import com.autessa.core.pagination.Pagination;
import com.autessa.core.pagination.Paginator;
import com.autessa.core.errors.ValidationException;
import com.autessa.generated.model.RedactAppendChunkResponse;
import com.autessa.generated.model.RedactBucketAccess;
import com.autessa.generated.model.RedactCreateItemRequest;
import com.autessa.generated.model.RedactCreateItemResponse;
import com.autessa.generated.model.RedactDeleteItemResponse;
import com.autessa.core.http.ApiResponse;
import com.autessa.generated.model.RedactionEvidence;
import com.autessa.generated.model.EvidenceVerifyResponse;
import com.autessa.generated.model.RedactFinalizeRequest;
import com.autessa.generated.model.RedactFinalizeResponse;
import com.autessa.generated.model.RedactItem;
import com.autessa.generated.model.RedactItemStatus;
import com.autessa.generated.model.RedactJob;
import com.autessa.generated.model.RedactRequest;
import com.autessa.generated.model.RedactReviewMedia;
import com.autessa.generated.model.RedactReviewRequest;
import com.autessa.generated.model.RedactSubmitJobRequest;
import com.autessa.generated.model.RedactSubmitJobResponse;
import com.autessa.generated.model.RedactUploadsRequest;
import com.autessa.generated.model.RedactUploadsResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * SecurePass call redaction. Removes card numbers, SSNs, health and other sensitive details from
 * call recordings, always working on the full audio.
 *
 * <pre>{@code
 * Redact redact = Redact.fromEnv();
 * RedactItem item = redact.redactFile(Path.of("call.wav"), null);
 * System.out.println(item.getRedactedAudioUrl());
 * }</pre>
 *
 * <p>Three ways in:
 *
 * <ul>
 *   <li>{@link #redactFile}: one recording you have on disk or in memory
 *   <li>{@link #submitJob}: many recordings (a storage prefix, a zip or a manifest)
 *   <li>{@link #startChunkedUpload}: stream a live call up in chunks, then redact the whole
 *       call when it ends
 * </ul>
 */
public final class Redact {

  /** Item states that will not change any more. EXPIRED is a chunked item that was never finalized. */
  public static final Set<RedactItemStatus> FINISHED =
      EnumSet.of(RedactItemStatus.COMPLETED, RedactItemStatus.FAILED, RedactItemStatus.PURGED, RedactItemStatus.EXPIRED);

  /** Waits default to 30 minutes for one item and 6 hours for a job. */
  public static final Duration DEFAULT_ITEM_TIMEOUT = Duration.ofMinutes(30);

  public static final Duration DEFAULT_JOB_TIMEOUT = Duration.ofHours(6);

  /** The largest chunk the server accepts. */
  public static final int MAX_CHUNK_BYTES = 5 * 1024 * 1024;

  private final AutessaClient client;

  public Redact(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("redact");
  }

  public static Redact fromEnv() {
    return new Redact(AutessaClient.fromEnv());
  }

  // ---------------------------------------------------------------- one recording

  /**
   * Uploads a recording, redacts it and waits for the result.
   *
   * @param options which types to redact, tone or silence, webhook, and so on; {@code null} for your
   *     company's defaults
   * @return the finished item; check {@link RedactItem#getStatus()} for FAILED
   */
  public RedactItem redactFile(Path path, RedactRequest options) {
    try {
      return redactFile(Files.readAllBytes(path), path.getFileName().toString(), options);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + path, e);
    }
  }

  /** Same as {@link #redactFile(Path, RedactRequest)}, from bytes. */
  public RedactItem redactFile(byte[] audio, String filename, RedactRequest options) {
    RedactItem item = submitFile(audio, filename, options);
    return isFinished(item) ? item : waitForItem(item.getItemId());
  }

  /** Uploads a recording and returns right away. Use {@link #waitForItem} for the result. */
  public RedactItem submitFile(byte[] audio, String filename, RedactRequest options) {
    Multipart mp = Multipart.create().file("file", filename, "application/octet-stream", audio);
    if (options != null) {
      mp.field("options", toJson(options), "application/json");
    }
    // The server holds this call while it redacts, so the client's default timeout is too short.
    return client.execute(ApiRequest.post("/clients/call-redaction/redact").multipart(mp)
        .options(com.autessa.core.http.RequestOptions.builder().timeout(java.time.Duration.ofMinutes(15)).build()).build(),
        RedactItem.class);
  }

  /**
   * Redacts a recording the server fetches itself ({@code audioUrl}, {@code uploadId} or a storage
   * URI in the request). Returns as soon as the server answers; use {@link #waitForItem} if needed.
   */
  public RedactItem redact(RedactRequest request) {
    return client.post("/clients/call-redaction/redact", request, RedactItem.class);
  }

  // ---------------------------------------------------------------- jobs

  public RedactSubmitJobResponse submitJob(RedactSubmitJobRequest request) {
    return client.post("/clients/call-redaction/jobs", request, RedactSubmitJobResponse.class);
  }

  public RedactJob getJob(String jobId) {
    return client.get("/clients/call-redaction/jobs/" + enc(jobId), RedactJob.class);
  }

  /** Your jobs, newest first. Pages are fetched as you iterate. */
  public Paginator<RedactJob> listJobs() {
    return Pagination.afterNext(
        after ->
            client.execute(
                ApiRequest.get("/clients/call-redaction/jobs").query("after", after).build(), JsonNode.class),
        "jobs",
        n -> client.convert(n, RedactJob.class));
  }

  /**
   * A job's items.
   *
   * @param status only items in this state, or {@code null}
   * @param needsReview only items waiting for a person, or {@code null}
   */
  public Paginator<RedactItem> listJobItems(String jobId, RedactItemStatus status, Boolean needsReview) {
    return Pagination.afterNext(
        after ->
            client.execute(
                ApiRequest.get("/clients/call-redaction/jobs/" + enc(jobId) + "/items")
                    .query("status", status == null ? null : status.getValue())
                    .query("needsReview", needsReview)
                    .query("after", after)
                    .build(),
                JsonNode.class),
        "items",
        n -> client.convert(n, RedactItem.class));
  }

  /** Re-queues a job's failed items. Returns how many were retried. */
  public int retryFailed(String jobId) {
    com.fasterxml.jackson.databind.JsonNode r =
        client.post(
            "/clients/call-redaction/jobs/" + enc(jobId) + "/retry-failed", null, com.fasterxml.jackson.databind.JsonNode.class);
    return r == null ? 0 : r.path("retried").asInt(0);
  }

  public RedactJob waitForJob(String jobId) {
    return waitForJob(jobId, Waiter.DEFAULT_INTERVAL.multipliedBy(5), DEFAULT_JOB_TIMEOUT);
  }

  public RedactJob waitForJob(String jobId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getJob(jobId),
        j -> j.getStatus() == RedactJob.StatusEnum.COMPLETED,
        interval,
        timeout,
        client.sleeper(),
        "Redaction job " + jobId);
  }

  // ---------------------------------------------------------------- items

  public RedactItem getItem(String itemId) {
    return client.get("/clients/call-redaction/items/" + enc(itemId), RedactItem.class);
  }

  /** The item you created with this {@code externalId}. */
  public RedactItem getItemByExternalId(String externalId) {
    return client.execute(
        ApiRequest.get("/clients/call-redaction/items").query("externalId", externalId).build(), RedactItem.class);
  }

  /** Deletes an item's audio and transcript for good. */
  public RedactDeleteItemResponse deleteItem(String itemId) {
    return client.execute(
        ApiRequest.delete("/clients/call-redaction/items/" + enc(itemId)).build(), RedactDeleteItemResponse.class);
  }

  public RedactItem waitForItem(String itemId) {
    return waitForItem(itemId, Waiter.DEFAULT_INTERVAL, DEFAULT_ITEM_TIMEOUT);
  }

  public RedactItem waitForItem(String itemId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getItem(itemId), Redact::isFinished, interval, timeout, client.sleeper(), "Redaction item " + itemId);
  }

  public static boolean isFinished(RedactItem item) {
    return item != null && item.getStatus() != null && FINISHED.contains(item.getStatus());
  }

  /**
   * The signed evidence report for an item, for PCI DSS and HIPAA audits. It lists what
   * was redacted (type and time span, never the values), the second-pass verification result,
   * model and rule versions, and an HMAC signature.
   */
  public RedactionEvidence getEvidence(String itemId) {
    return getEvidence(itemId, null);
  }

  /**
   * The evidence report, waiting up to {@code waitSeconds} (0 to 120) for the second pass. While it
   * runs, the report comes back with {@code status} {@code VERIFYING} (HTTP 202): call again later.
   * Then it is {@code READY}, or {@code UNAVAILABLE} or {@code FAILED} with a {@code reason}.
   */
  public RedactionEvidence getEvidence(String itemId, Integer waitSeconds) {
    return client.execute(
        ApiRequest.get(evidencePath(itemId)).query("waitSeconds", waitSeconds).build(), RedactionEvidence.class);
  }

  /** True while the second pass is still running: call {@link #getEvidence} again later. */
  public static boolean isVerifying(RedactionEvidence evidence) {
    return evidence != null && evidence.getStatus() == RedactionEvidence.StatusEnum.VERIFYING;
  }

  /** Waits until the second pass is done; see {@link #waitForEvidence(String, Duration, Duration)}. */
  public RedactionEvidence waitForEvidence(String itemId) {
    return waitForEvidence(itemId, Waiter.DEFAULT_INTERVAL, Duration.ofMinutes(10));
  }

  /**
   * Waits until the second pass is done and returns the evidence report. Its status is then {@code
   * READY}, or {@code UNAVAILABLE} or {@code FAILED} with a {@code reason}.
   */
  public RedactionEvidence waitForEvidence(String itemId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getEvidence(itemId), e -> !isVerifying(e), interval, timeout, client.sleeper(), "Evidence for " + itemId);
  }

  /**
   * The same report as a PDF (the signed JSON is attached inside it). Returns {@code null} while the
   * second pass is still running (HTTP 202, status VERIFYING): call again later.
   */
  public byte[] getEvidencePdf(String itemId, Integer waitSeconds) {
    ApiResponse r =
        client.execute(
            ApiRequest.get(evidencePath(itemId)).query("format", "pdf").query("waitSeconds", waitSeconds).build());
    return r.status() == 202 ? null : r.body();
  }

  /**
   * Checks an evidence report's signature with the server: true when it was signed with your
   * company's key over exactly this content.
   */
  public boolean verifyEvidence(RedactionEvidence evidence) {
    return verified(client.post(VERIFY_PATH, evidence, EvidenceVerifyResponse.class));
  }

  /** Same as {@link #verifyEvidence(RedactionEvidence)}, for the report as raw JSON (exactly as received). */
  public boolean verifyEvidence(JsonNode evidence) {
    return verified(client.post(VERIFY_PATH, evidence, EvidenceVerifyResponse.class));
  }

  private static final String VERIFY_PATH = "/clients/call-redaction/evidence/verify";

  private static boolean verified(EvidenceVerifyResponse r) {
    return r != null && Boolean.TRUE.equals(r.getValid());
  }

  private static String evidencePath(String itemId) {
    return "/clients/call-redaction/items/" + enc(itemId) + "/evidence";
  }

  /**
   * The chunks a refused finalize says are missing, so you can send them again. Empty when the error
   * is not about missing chunks; an empty list inside when the server did not say which.
   */
  public static Optional<List<MissingChunk>> missingChunks(AutessaException error) {
    List<int[]> found = MissingChunks.from(Objects.requireNonNull(error, "error"));
    return found == null
        ? Optional.empty()
        : Optional.of(found.stream().map(c -> new MissingChunk(c[0], c[1])).toList());
  }

  // ---------------------------------------------------------------- review

  /** Items waiting for a person to review. */
  public Paginator<RedactItem> reviewQueue() {
    return Pagination.afterNext(
        after ->
            client.execute(
                ApiRequest.get("/clients/call-redaction/review").query("after", after).build(), JsonNode.class),
        "items",
        n -> client.convert(n, RedactItem.class));
  }

  /** A short-lived link to the redacted audio, plus the transcript, for a reviewer. */
  public RedactReviewMedia getReviewMedia(String itemId) {
    return client.get("/clients/call-redaction/items/" + enc(itemId) + "/review-media", RedactReviewMedia.class);
  }

  /** Approves an item, or redacts more ranges. */
  public RedactItem submitReview(String itemId, RedactReviewRequest review) {
    return client.post("/clients/call-redaction/items/" + enc(itemId) + "/review", review, RedactItem.class);
  }

  // ---------------------------------------------------------------- uploads

  /** Upload links for large files, used with {@code uploadId} in {@link #redact} or {@link #submitJob}. */
  public RedactUploadsResponse createUploads(RedactUploadsRequest request) {
    return client.post("/clients/call-redaction/uploads", request, RedactUploadsResponse.class);
  }

  /** The trust and permission policies to let SecurePass read your own storage bucket. */
  public RedactBucketAccess bucketAccess() {
    return client.get("/clients/call-redaction/bucket-access", RedactBucketAccess.class);
  }

  // ---------------------------------------------------------------- chunked

  /** Creates an item that receives audio in chunks. Prefer {@link #startChunkedUpload}. */
  public RedactCreateItemResponse createItem(RedactCreateItemRequest request) {
    return client.post("/clients/call-redaction/items", request, RedactCreateItemResponse.class);
  }

  /**
   * Uploads one chunk (at most 5 MB). Sending the same {@code (seq, channel)} again is safe.
   *
   * @param channel 0, or 1 for the second channel of a stereo item
   * @param seq the chunk's position on its channel, starting at 0
   */
  public RedactAppendChunkResponse appendChunk(String itemId, int channel, int seq, byte[] bytes) {
    if (bytes.length > MAX_CHUNK_BYTES) {
      throw new IllegalArgumentException("A chunk can be at most 5 MB; this one is " + bytes.length + " bytes");
    }
    return client.execute(
        ApiRequest.put("/clients/call-redaction/items/" + enc(itemId) + "/chunks/" + seq)
            .query("channel", channel)
            .body(bytes, "application/octet-stream")
            .build(),
        RedactAppendChunkResponse.class);
  }

  /**
   * Says all chunks are uploaded and returns at once (status QUEUED): a worker joins the
   * chunks afterwards, so follow it with {@link #waitForItem}. Missing chunks fail
   * with a {@link ValidationException} (code {@code MISSING_CHUNKS}) that names each missing channel
   * and seq; pass a {@link ChunkSource} to re-send them instead.
   */
  public RedactFinalizeResponse finalizeNoWait(String itemId, Integer totalChunks) {
    return finalizeWithResend(itemId, totalChunks, null);
  }

  /**
   * Like {@link #finalizeNoWait(String, Integer)}, with the chunk count per channel (for
   * example channel 0 and 1 with 12 chunks each). A one-channel count is sent as a plain number.
   */
  public RedactFinalizeResponse finalizeNoWait(String itemId, Map<Integer, Integer> totalChunksPerChannel) {
    return finalizeNoWait(itemId, totalChunksPerChannel, null);
  }

  /**
   * Finalizes and, when the server reports missing chunks (422 {@code MISSING_CHUNKS}),
   * re-sends each one once from {@code resend}, then finalizes again. If chunks are still missing it
   * throws a {@link ValidationException} (code {@code MISSING_CHUNKS}) naming each channel and seq.
   *
   * @param totalChunksPerChannel the chunks sent per channel ({@code {0: n}} is sent as the number n), or null
   * @param resend where to read a sent chunk again, or null to fail on the first report
   */
  public RedactFinalizeResponse finalizeNoWait(
      String itemId, Map<Integer, Integer> totalChunksPerChannel, ChunkSource resend) {
    return finalizeWithResend(itemId, totalChunksWire(totalChunksPerChannel), resend);
  }

  /**
   * Finalizes a chunked item and waits for the redacted result. This is {@code finalize} in the
   * Python and TypeScript SDKs; Java spells it {@code finalizeItem} because {@code Object.finalize} is taken.
   */
  public RedactItem finalizeItem(String itemId) {
    finalizeNoWait(itemId, (Integer) null);
    return waitForItem(itemId);
  }

  /**
   * Finalizes (re-sending missing chunks once from {@code resend}, see {@link
   * #finalizeNoWait(String, Map, ChunkSource)}) and waits for the redacted result.
   */
  public RedactItem finalizeItem(String itemId, Map<Integer, Integer> totalChunksPerChannel, ChunkSource resend) {
    finalizeNoWait(itemId, totalChunksPerChannel, resend);
    return waitForItem(itemId);
  }

  /** {@code totalChunks} on the wire: a number for channel 0 alone, else {"channel": count}. */
  static Object totalChunksWire(Map<Integer, Integer> perChannel) {
    if (perChannel == null || perChannel.isEmpty()) {
      return null;
    }
    if (perChannel.size() == 1 && perChannel.containsKey(0)) {
      return perChannel.get(0);
    }
    Map<String, Integer> byChannel = new LinkedHashMap<>();
    new java.util.TreeMap<>(perChannel).forEach((ch, n) -> byChannel.put(String.valueOf(ch), n));
    return byChannel;
  }

  private RedactFinalizeResponse postFinalize(String itemId, Object totalChunks) {
    return client.post(
        "/clients/call-redaction/items/" + enc(itemId) + "/finalize",
        new RedactFinalizeRequest().totalChunks(totalChunks),
        RedactFinalizeResponse.class);
  }

  private RedactFinalizeResponse finalizeWithResend(String itemId, Object totalChunks, ChunkSource resend) {
    try {
      return postFinalize(itemId, totalChunks);
    } catch (ValidationException first) {
      List<int[]> missing = MissingChunks.from(first);
      if (missing == null) {
        throw first;
      }
      if (resend == null || missing.isEmpty()) {
        throw MissingChunks.error(first, missing, false);
      }
      for (int[] m : missing) {
        byte[] bytes = resend.chunk(m[0], m[1]);
        if (bytes != null) {
          appendChunk(itemId, m[0], m[1], bytes);
        }
      }
      try {
        return postFinalize(itemId, totalChunks);
      } catch (ValidationException again) {
        List<int[]> still = MissingChunks.from(again);
        if (still == null) {
          throw again;
        }
        throw MissingChunks.error(again, still.isEmpty() ? missing : still, true);
      }
    }
  }

  /**
   * Starts a chunked upload. Write audio as it arrives; chunks are cut and uploaded for you,
   * so a long call is never held in memory.
   *
   * <pre>{@code
   * ChunkedUpload up = redact.startChunkedUpload(new RedactCreateItemRequest()
   *     .format(FormatEnum.MULAW).sampleRateHz(8000).channels(2));
   * up.write(0, callerAudio);
   * up.write(1, agentAudio);
   * RedactItem result = up.finish();   // redacts the full call
   * }</pre>
   */
  public ChunkedUpload startChunkedUpload(RedactCreateItemRequest request) {
    return startChunkedUpload(request, ChunkedUpload.DEFAULT_CHUNK_BYTES);
  }

  public ChunkedUpload startChunkedUpload(RedactCreateItemRequest request, int chunkBytes) {
    RedactCreateItemResponse created = createItem(request);
    int channels = Integer.valueOf(2).equals(request.getChannels()) ? 2 : 1;
    return new ChunkedUpload(this, created.getItemId(), channels, chunkBytes);
  }

  private String toJson(Object o) {
    try {
      return client.json().writeValueAsString(o);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("Could not serialize options", e);
    }
  }

  static String enc(String s) {
    return URLEncoder.encode(Objects.requireNonNull(s, "id"), StandardCharsets.UTF_8).replace("+", "%20");
  }
}
