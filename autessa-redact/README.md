# autessa-redact

> Early release (0.x): APIs may change before 1.0.
>
> Until release, [install from source](../README.md#install-before-release).

SecurePass call redaction for Java. It removes card numbers, bank details, SSNs, health details and other sensitive data from call recordings, and gives you back the redacted audio, a transcript, and where each redaction is. It always works on the full recording.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-redact</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**2. Set your key.** A developer key from [Get a free API key](https://builder.autessa.com/get-api-key) works; see [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

**3. Redact a recording:**

```java
import com.autessa.redact.Redact;
import com.autessa.generated.model.RedactItem;
import java.nio.file.Path;

Redact redact = Redact.fromEnv();
RedactItem item = redact.redactFile(Path.of("call.wav"), null);   // waits for the result
System.out.println(item.getStatus() + " " + item.getRedactedAudioUrl());
item.getRedactions().forEach(s ->
    System.out.println(s.getType() + " " + s.getStartMs() + "-" + s.getEndMs() + " ms"));
```

Expected output:

```
COMPLETED https://...redacted.wav
CARD_NUMBER 12400-18950 ms
CARD_EXPIRY 19200-20800 ms
```

## Reference

### One recording

| Call | What it does |
|---|---|
| `redactFile(Path, RedactRequest)` | Uploads, redacts and waits. Pass `null` for your company's defaults |
| `redactFile(byte[], filename, RedactRequest)` | The same, from memory |
| `submitFile(byte[], filename, RedactRequest)` | Uploads and returns at once; then `waitForItem(itemId)` |
| `redact(RedactRequest)` | Redacts a recording the server fetches (`audioUrl`, `uploadId` or your bucket) |

Options (`RedactRequest`): `types` (which types to redact), `audioRedaction` (`SILENCE` or `TONE`), `redactAllChannels`, `paymentSegment`, `externalId` (your id, for `getItemByExternalId`), `webhookUrl`, `retainOriginalDays`, and more.

```java
redact.redactFile(Path.of("call.wav"), new RedactRequest()
    .addTypesItem(RedactionType.CARD_NUMBER)
    .addTypesItem(RedactionType.SSN)
    .audioRedaction(RedactRequest.AudioRedactionEnum.TONE)
    .externalId("call-2026-0042"));
```

Health and Spanish/Latin American ID types (`MRN`, `HEALTH_PLAN_ID`, `MEDICARE_MBI`, `MEDICATION`, `NATIONAL_ID_MX`, ...) are off by default for each company.

### Many recordings

```java
var job = redact.submitJob(new RedactSubmitJobRequest().manifestUrl("https://example.com/calls.csv"));
redact.waitForJob(job.getJobId());
for (RedactItem i : redact.listJobItems(job.getJobId(), RedactItemStatus.FAILED, null)) { ... }
redact.retryFailed(job.getJobId());
```

Also: `getJob`, `listJobs()` (paged), `createUploads` (upload links for large files), `bucketAccess()` (policies to let SecurePass read your bucket).

### Upload a live call in chunks

Stream audio up while the call happens, so a long call is never held in memory. Redaction still runs on the whole call, after it ends.

```java
ChunkedUpload up = redact.startChunkedUpload(new RedactCreateItemRequest()
    .format(FormatEnum.MULAW).sampleRateHz(8000).channels(2)
    .externalId("call-2026-0043"));
up.write(0, callerAudio);    // channel 0: caller
up.write(1, agentAudio);     // channel 1: agent
// ... keep writing as audio arrives ...
RedactItem result = up.finish();   // uploads the rest, finalizes, waits
```

Chunks are 1 MiB unless you pass a size (at most 5 MB). Lower level: `createItem`, `appendChunk(itemId, channel, seq, bytes)` (safe to resend), `finalizeNoWait(itemId, totalChunks)` and `finalizeItem(itemId)`. `finalizeItem` is `finalize` in the Python and TypeScript SDKs; Java can't use that name because `Object.finalize` has it.

**Missing chunks.** Finalize sends how many chunks went up on each channel. If the server says some never arrived (422 `MISSING_CHUNKS`), they are re-sent once and finalize runs again. `ChunkedUpload` does this on its own: it keeps every sent chunk in a temporary spool file (encrypted with a key that lives only in memory, and deleted when finalize ends, or on `close()`), so a long call is still never held in memory. With the lower-level calls, pass a `ChunkSource` that reads a sent chunk back:

```java
redact.finalizeItem(itemId, Map.of(0, 42, 1, 40), (channel, seq) -> recording.chunk(channel, seq));
```

If chunks are still missing after that one resend, or no `ChunkSource` was given, finalize throws a `ValidationException` with code `MISSING_CHUNKS`; its message names each missing channel and seq, and `getDetails().get("missing")` lists them as `{channel, seq}`.

### Items and review

`getItem`, `getItemByExternalId`, `deleteItem` (deletes the audio and transcript for good), `waitForItem`, `reviewQueue()`, `getReviewMedia`, `submitReview(itemId, new RedactReviewRequest().decision(APPROVED))`.

### Evidence for audits *(preview)*

```java
RedactionEvidence ev = redact.getEvidence(item.getItemId(), 60);  // wait up to 60 s for the second pass
if (Redact.isVerifying(ev)) { /* status VERIFYING: call again later */ }
ev.getStatus();                        // READY, or UNAVAILABLE / FAILED with getReason()
ev.getVerification();                  // the second pass: the redacted audio transcribed again
ev.getSignature().getValue();          // HMAC-SHA256 over the report
boolean genuine = redact.verifyEvidence(ev);              // checked by the server with your key
byte[] pdf = redact.getEvidencePdf(item.getItemId(), 60); // the same report as a PDF; null while verifying
```

The report lists what was redacted by type and time (never the values), the verification result, model and rule versions, and timestamps: evidence for PCI DSS and HIPAA audits. The first request starts the second pass, so the report comes back with status `VERIFYING` (HTTP 202) until it finishes.

### Choosing what to redact

Every request takes `types` (the name used in every Autessa library): `new RedactRequest().types(List.of(RedactionType.CARD_NUMBER, RedactionType.SSN))`.

### After finalize

Finalize only queues the item; a worker then joins the chunks. `finalizeItem` and `finish()` wait for the finished item. `finalizeNoWait` and `finishNoWait` return at once with status `QUEUED`, and `waitForItem(itemId)` waits for the result:

| Status | Meaning |
|---|---|
| `RECEIVING` | Taking chunks (`getReceivedChunks()` is set) |
| `QUEUED` | Finalized, waiting for a worker |
| `ASSEMBLING` | A worker is joining the chunks |
| `FAILED` | Assembly failed for good: `getErrorCode()` and `getError()` say why |
| `EXPIRED` | Never finalized, so its chunks were deleted (error code `ABANDONED`) |

After assembly the item moves through the normal statuses. Autessa sweeps uploads left untouched for 72 hours. `language` (`en`, `es` or `auto`) on `RedactCreateItemRequest` reaches transcription.

### Chunk counts for stereo

`finalizeNoWait(itemId, Map.of(0, 12, 1, 12))` sends the count per channel as `{"0": 12, "1": 12}`; a mono count (`Map.of(0, 12)`) is sent as the number `12`. `ChunkedUpload.finish()` does this for you (`up.totalChunks()` shows the counts).

### Webhooks

Set `webhookUrl` to be called when an item finishes. The body is a `RedactItem`.
