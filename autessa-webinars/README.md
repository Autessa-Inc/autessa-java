# autessa-webinars

Run Autessa Webinars from your own code:
- create webinars and add speakers;
- read who registered and what they answered;
- read poll results and the audience's questions;
- share and edit recordings, enhance their sound, translate their captions, and get the short clips and content made from them;
- send registrations and attendance to your webhook or HubSpot;
- write the speakers' teleprompter script;
- put the live webinar on your own site.

Autessa runs the live video, chat, recording and transcript.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-webinars</artifactId>
  <version>0.5.0</version>
</dependency>
```

**2. Set your key.** A developer key from [Get a free API key](https://builder.autessa.com/get-api-key), or an API key from Settings → API keys with Webinars turned on ("all resources" doesn't include it). The key acts as you, so you need the Webinars permission in your company, and your company needs the Webinars plan turned on. Free keys made before Webinars was added don't reach it, so create a new one. See [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

**3. Make a webinar and add a speaker:**

```java
import com.autessa.webinars.PersonInput;
import com.autessa.webinars.Webinar;
import com.autessa.webinars.WebinarInput;
import com.autessa.webinars.Webinars;
import java.util.List;

Webinars webinars = Webinars.fromEnv();
Webinar w = webinars.create(
    WebinarInput.of("Launch day", "2027-02-03T17:00:00Z", "America/New_York")
        .vocabulary(List.of("SecurePass")));   // words the transcript should spell right
webinars.addSpeaker(w.id(), PersonInput.of("Ana Diaz", "ana@example.com"));
System.out.println(w.primaryUrl());           // the link to hand out
```

## What you can do

| Task | Method |
|---|---|
| List webinars (all of the company's for an admin, else the ones you run) | `list()` |
| Read one, with its people, recordings and links | `get(id)` |
| Create or change one (`update` keeps what you don't send) | `create(WebinarInput.of(...))`, `update(id, WebinarInput.changes()...)` |
| Branding: logo, light or dark page, Register button text, hide Autessa | `update(id, WebinarInput.changes().logoUrl(...).theme("DARK").registerLabel(...).whiteLabel(true))` |
| Form link and Public link on or off, the one handed out, which sites may embed it | `setLinks(id, LinksInput)` |
| Add a speaker or a host (emails them their own join link) | `addSpeaker(id, person)`, `addHost(id, person)` |
| Join links for hosts and speakers without emailing them | `joinLinks(id)`, `joinLinks(id, personId)` |
| Everyone registered, with their answers | `registrants(id)` |
| Remove someone | `removePerson(id, personId)` |
| Poll results and audience questions | `engagement(id)` |
| Download a recording's video, transcript or captions | `recordingUrl(id, recordingId, RecordingFile.VIDEO \| TRANSCRIPT \| CAPTIONS)` |
| Share a recording publicly (open, passcode or form), stop sharing, see who filled in the form | `shareRecording(id, recordingId, ShareSettings)`, `unshareRecording`, `recordingViewers` |
| Edit a recording: timed words with speaker names, suggested cuts (filler words, long pauses, silence), save cuts, revert, which version the public listing plays | `recordingWords`, `saveEdit`, `getEdit`, `revertEdit`, `setPublicVersion`, `prepareForEditing` |
| Short clips (30–60 s, vertical with burned-in captions, and wide), each generated clip scored 0–100, summary, chapters, takeaways, and per speaker: takeaways, quotes, a LinkedIn post and an X thread | `content`, `regenerateContent`, `createClip`, `updateClip`, `deleteClip`, `clipUrl` |
| Enhance a recording's sound (noise reduced, loudness levelled to -16 LUFS) | `enhanceAudio(id, recordingId, on)` |
| Mute filler words instead of cutting them | `saveEdit(id, recordingId, EditInput.of(cuts).withSilences(...).withFillerMode(FillerMode.SILENCE))` |
| Translate captions and transcript (15 languages), remove one, download one | `translations`, `requestTranslations`, `removeTranslation`, `translationUrl` |
| Reminder emails 24 hours and 1 hour before the start | `update(id, WebinarInput.changes().reminderDayOn(...).reminderHourOn(...))` |
| Send registrations and attendance to a signed webhook or HubSpot | `syncDestinations`, `addWebhook`, `connectHubSpot`, `updateDestination`, `removeDestination`, `testDestination`, `deliveries`, `Webinars.verifyWebhookSignature` |
| The speakers' teleprompter script | `teleprompter(id)`, `saveTeleprompter(id, kind, text, baseVersion)` |
| How many attendees may come on stage, and who raised a hand | `update(id, WebinarInput.changes().maxStageGuests(...))`, `engagement(id).stage()` |

Every answer is a record (`Webinar`, `PersonLink`, `Engagement`, `RecordingShare`, `RecordingWords`, `RecordingEdit`, `RecordingContent`, `Clip` and so on). Status fields are strings such as `SCHEDULED`, `LIVE` or `ENDED`, so a new value never breaks you. Lists are never `null`.

### Two links

Every webinar has two links, and you can turn each one on or off:
- the **Form link**: registration with your questions;
- the **Public link**: watch with just a name.

`primaryLink` picks the one shown first and handed out. With the Public link off, only people who registered get in.

```java
webinars.setLinks(w.id(), LinksInput.create().formLinkOn(true).publicLinkOn(false).primaryLink("FORM"));
```

### Cut the filler words, then post the clips

```java
import com.autessa.webinars.Clip;
import com.autessa.webinars.ClipFile;
import com.autessa.webinars.Cut;
import com.autessa.webinars.EditInput;
import com.autessa.webinars.RecordingWords;
import com.autessa.webinars.SuggestedCut;
import com.autessa.webinars.WebinarRecording;
import java.util.ArrayList;
import java.util.List;

WebinarRecording rec = webinars.get(w.id()).recordings().get(0);
RecordingWords words = webinars.recordingWords(w.id(), rec.id());
List<Cut> cuts = new ArrayList<>();
words.suggestions().fillers().forEach(c -> cuts.add(c.toCut()));
words.suggestions().pauses().forEach(c -> cuts.add(c.toCut()));
webinars.saveEdit(w.id(), rec.id(), EditInput.of(cuts));

for (Clip clip : webinars.content(w.id(), rec.id()).clips()) {
  if ("READY".equals(clip.status())) {
    System.out.println(clip.title() + " " + clip.caption() + " " + webinars.clipUrl(w.id(), clip.id(), ClipFile.VERTICAL));
  }
}
```

Clips and content are made when you ask: call `regenerateContent` (or press **Make clips and content** in Autessa) once a recording has its transcript. It is one AI task, billed to your company. Times are always seconds of the original recording.

Each generated clip has a `score()` (0–100, how likely it is to perform) and a one-line `scoreReason()`; clips you make yourself have none.

### Mute fillers and enhance the sound

A silence mutes a range but keeps the picture and the timing; its words leave the captions and transcript. The filler mode records how fillers were handled, so the editor in Autessa opens the same way.

```java
import com.autessa.webinars.FillerMode;

List<Cut> pauses = words.suggestions().pauses().stream().map(SuggestedCut::toCut).toList();
List<Cut> fillers = words.suggestions().fillers().stream().map(SuggestedCut::toCut).toList();
webinars.saveEdit(w.id(), rec.id(), EditInput.of(pauses).withSilences(fillers).withFillerMode(FillerMode.SILENCE));
webinars.enhanceAudio(w.id(), rec.id(), true); // noise reduced, loudness levelled to -16 LUFS
```

The enhanced sound applies to the edited video, or to an "enhanced original" when there is no edit, and the public listing plays it. Clips follow. The original recording is never changed. The recording shows your choice in `enhanceAudio()` and the finished render in `enhanced()`.

### Translate captions and transcripts

```java
import com.autessa.webinars.TranslationFile;

webinars.translations(w.id(), rec.id()).languages(); // [Language[code=es, name=Spanish], ...]
webinars.requestTranslations(w.id(), rec.id(), List.of("es", "fr"));
// later, once its status is READY:
String vtt = webinars.translationUrl(w.id(), rec.id(), "es", TranslationFile.CAPTIONS, null);
```

Each language is one AI task, billed to your company. A published edit is translated too, and the public listing offers the translated captions and transcript.

### Reminder emails

Registrants get an email 24 hours and 1 hour before the start. Both are on for a new webinar; turn either off:

```java
webinars.update(w.id(), WebinarInput.changes().reminderDayOn(true).reminderHourOn(false));
```

## Send registrations to your systems

Each registration (`webinar.registration`) and, after the webinar, each attendance (`webinar.attendance`) is sent to every destination that is on. Failed calls are retried with backoff, up to 8 attempts; `deliveries` shows the log.

### A signed webhook

```java
import com.autessa.webinars.SyncDestination;

SyncDestination hook = webinars.addWebhook(w.id(), "https://hooks.example.com/autessa");
saveSecret(hook.secret());                 // shown only in this answer: store it now
webinars.testDestination(w.id(), hook.id()); // sends a webinar.test call
```

Every call is a JSON POST with these headers:
- `X-Autessa-Event`: `webinar.registration`, `webinar.attendance` or `webinar.test`;
- `X-Autessa-Delivery`: the same on every retry, so use it to ignore repeats;
- `X-Autessa-Timestamp`: epoch seconds;
- `X-Autessa-Signature`: `sha256=<hex>`, the HMAC-SHA256 of `<timestamp>.<body>` under the secret.

Check it on your server with the raw body, before parsing it (Spring here):

```java
import com.autessa.webinars.WebinarWebhookPayload;
import com.autessa.webinars.Webinars;

@PostMapping("/autessa")
ResponseEntity<Void> webhook(@RequestBody byte[] body,
    @RequestHeader("X-Autessa-Timestamp") String timestamp,
    @RequestHeader("X-Autessa-Signature") String signature) throws IOException {
  // also refuses a timestamp older than 5 minutes (pass a Duration to change it)
  if (!Webinars.verifyWebhookSignature(secret, timestamp, body, signature)) {
    return ResponseEntity.status(401).build();
  }
  WebinarWebhookPayload event = objectMapper.readValue(body, WebinarWebhookPayload.class);
  System.out.println(event.event() + " " + event.registrant().email());
  return ResponseEntity.ok().build();
}
```

The body:

```json
{
  "event": "webinar.attendance",
  "deliveryId": "6f1c…",
  "webinar": { "id": "…", "title": "Launch day", "startsAt": "2027-02-03T17:00:00Z", "timeZone": "America/New_York" },
  "registrant": {
    "id": "…", "name": "Ana Diaz", "email": "ana@example.com",
    "answers": [{ "question": "Company", "answer": "Example Inc" }],
    "marketingOptIn": true, "registeredAt": "2027-01-20T15:04:05Z"
  },
  "attendance": { "joined": true, "joinedAt": "2027-02-03T17:01:10Z", "minutesWatched": 42 }
}
```

`attendance` is only on `webinar.attendance`. A `webinar.test` call carries a sample registrant. A registrant removed before their call goes out is not sent (the delivery is `SKIPPED`).

### HubSpot

Use a HubSpot private app's access token. Autessa upserts the contact, can add it to a list, and records registration and attendance on a marketing event for the webinar (on unless you turn it off).

```java
webinars.connectHubSpot(w.id(), System.getenv("HUBSPOT_TOKEN"), "123", true);
```

Turn a destination off or change it with `updateDestination(id, destinationId, DestinationChanges.create().enabled(false))`, and remove it with `removeDestination`.

## Teleprompter

A shared script for the speakers. It shows only in each speaker's own browser, never to attendees or in the recording. Saves start from the version you read, so nobody overwrites someone else's change:

```java
import com.autessa.webinars.ScriptChangedException;
import com.autessa.webinars.Teleprompter;
import com.autessa.webinars.TeleprompterKind;

Teleprompter.Script script = webinars.teleprompter(w.id()).script();
try {
  webinars.saveTeleprompter(w.id(), TeleprompterKind.SCRIPT, script.text() + "\nThanks for joining!", script.version());
} catch (ScriptChangedException e) {
  // someone saved since: read it again and merge
}
```

## Guests on stage

Attendees can raise a hand and a host can bring them on stage, in the live room. Set how many may be on stage at once (0 to 10; 0 turns raising hands off) and read the queue from `engagement`:

```java
webinars.update(w.id(), WebinarInput.changes().maxStageGuests(2));
Engagement.Stage stage = webinars.engagement(w.id()).stage();
System.out.println(stage.queue() + " " + stage.guests());
```

Raising, inviting and removing happen in the live room, not through the API.

## Put the webinar on your site

The embed covers registration, the waiting room, the live room with chat, and the replay. Your own domain is simply the page you put it on: your site, or an Autessa custom app with its custom domain. First allow your site:

```java
webinars.setLinks(w.id(), LinksInput.create().embedOnly("https://www.example.com"));
```

Then put the HTML in your page, a CMS or a site builder:

```java
import com.autessa.webinars.Embed;

String html = Embed.snippet(w.embedUrl(), Embed.View.REGISTER);
```

Or use the webinar's own `embedSnippet()` field.
- `Embed.snippet(embedUrl, view, height, title)`: `view` picks the first screen (`REGISTER`, `WATCH` or `REPLAY`; `null` for the host's choice), `height` the starting height in pixels (default 720), `title` the frame's title for screen readers (default "Webinar").
- It accepts only the webinar's https `/embed/webinar/<id>` link, and throws `IllegalArgumentException` for anything else.
- The frame follows the height the webinar reports. It accepts that message only from Autessa's origin and from its own frame.

## Errors

Calls throw `AutessaException` subclasses from `autessa-core`.
- `PermissionException` (403): the key doesn't act as a person with the Webinars permission (code `WEBINARS_KEY_REQUIRED` or `WEBINARS_PERMISSION_REQUIRED`). `getHint()` says which key works.
- `NotFoundException`: the webinar isn't one you can open.
- `ValidationException`: a field is invalid; the message says which.
- `ScriptChangedException` (409 `SCRIPT_CHANGED`): someone saved the teleprompter since the version you started from.
- A missing id, an `embed("SITES")` without sites, a cut or silence whose end isn't after its start, an empty language list, or a `deliveries` limit outside 1 to 200 throws `IllegalArgumentException` before anything is sent.

## Spring Boot

With [`autessa-spring-boot-starter`](../autessa-spring-boot-starter/README.md) on the classpath, a `Webinars` bean is ready to inject.

## License

Apache-2.0
