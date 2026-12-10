# autessa-core

> Early release (0.x): APIs may change before 1.0.
>
> Until release, [install from source](../README.md#install-before-release).

The Autessa client that every feature library is built on: your key, retries, typed errors, paging, webhook checks, and models generated from the Autessa OpenAPI spec. You only add it yourself to call an endpoint no feature library covers yet, or to verify webhooks.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-core</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**2. Set your key.** Which key depends on the feature you call; see [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

**3. Call any endpoint:**

```java
import com.autessa.core.AutessaClient;
import com.autessa.core.http.ApiRequest;
import com.autessa.generated.model.FirewallEventsResponse;

AutessaClient client = AutessaClient.fromEnv();
FirewallEventsResponse events = client.execute(
    ApiRequest.get("/clients/aaf/events").query("limit", 5).build(),
    FirewallEventsResponse.class);
System.out.println(events.getEvents().size() + " recent firewall events");
```

Expected output:

```
5 recent firewall events
```

## Reference

### The client

```java
AutessaClient client = AutessaClient.builder()
    .apiKey("keyId:secret")                // default: env AUTESSA_API_KEY
    .baseUrl("https://api.autessa.com")    // default: env AUTESSA_BASE_URL, else this
    .timeout(Duration.ofSeconds(30))       // per request
    .maxAttempts(5)                        // 1 turns retries off
    .build();
```

- The client is immutable and thread-safe. Create one and share it.
- The key goes in the `Authorization` header as-is (no `Bearer`). A key or a temporary credential (JWT) both work.
- Requests are JSON; unknown response fields are ignored.
- Redirects are never followed, so your key only goes to the base URL.
- Bring your own `java.net.http.HttpClient` with `.httpClient(...)` for proxies or custom TLS.

### Retries and idempotency

- Retried: 429, 502, 503, 504 and network errors, up to 5 attempts in total, with exponential backoff (0.5 s doubling, capped at 8 s) plus jitter. A `Retry-After` header wins.
- Every POST gets an `Idempotency-Key` (a random UUID), reused on each retry, so the server runs it once. Set your own with `RequestOptions.builder().idempotencyKey("...")` to make a POST safe to repeat across processes.
- Not retried: 400, 401, 402, 403, 404, 409, 422 and 500.

### Errors

Every failure is an `AutessaException`:

| Getter | Meaning |
|---|---|
| `getStatus()` | HTTP status (0 when there was no response) |
| `getCode()` | The server's code, or one from the status: `UNAUTHORIZED`, `BUDGET_EXCEEDED`, `FORBIDDEN`, `NOT_FOUND`, `RATE_LIMITED`, `VALIDATION`, `SERVER_ERROR` |
| `getErrorMessage()` | The plain-language message |
| `getRequestId()` | From `X-Request-Id`. Quote it to support |
| `getHint()` | How to fix it, when known |
| `getDetails()` | Machine-readable facts; several server messages are under `errors`, and other fields of the error body (such as `missing`) are kept here too |

Subtypes: `AuthException` (401), `PermissionException` (403), `NotFoundException` (404), `RateLimitException` (429, with `getRetryAfter()`), `ValidationException` (400/422), `ServerException` (5xx), `BudgetExceededException` (402), `ApiConnectionException` (no response), `AutessaTimeoutException` (a `waitFor...` gave up; the job keeps running) and `ToolInvocationException` (an agent tool reported an error).

```java
try {
  rag.search(SearchRequest.table("tbl_123", "refunds").column("body"));
} catch (AuthException e) {
  System.out.println(e.getErrorMessage()); // the server's message, kept as it is
  System.out.println(e.getHint());         // "This key can't search or read this table (RAG (tables)). ... It acts as you, so it reaches only the tables you can open: ask whoever owns this table to share it with you ..."
}
```

When a key is refused (401 or 403), `getHint()` says which feature the call was for, which key works for it, and where to set it, the same advice in every Autessa SDK. A hint the server sends wins. The table behind it is `Keys.KEY_REQUIREMENTS` (`Keys.keyHintFor(path)`, `Keys.keyRequirementFor(path)`); see [Keys](../README.md#keys).

### Out of credit

A 402 means the account is out of credit. It throws `BudgetExceededException`: `getCode()` is the server's code (call redaction sends `{errorCode, errorMessage}`, for example `OVER_BUDGET`), else `BUDGET_EXCEEDED`, and `getHint()` is "This account is out of credit. Add credit to the account, then try again." A 402 is never retried.

```java
try {
  redact.redactFile(path, options);
} catch (BudgetExceededException e) {
  alertBilling(e.getHint());
}
```

### Lists

Every list call returns a `Paginator<T>`. Loop over it and the next page is fetched only when needed:

```java
for (RedactJob job : redact.listJobs()) { ... }
List<RedactJob> recent = redact.listJobs().take(20);
redact.listJobs().stream().filter(...)
```

It hides the four paging styles the API uses (`after`/`next`, page numbers, `nextCursor`/`hasMore`, and `cursor`/`nextCursor`).

### Table, Drive and agent calls

These endpoints need `?resourceId=` set to the table or agent in the body. The client adds it from the body's `tableId` or `agentId`.

### Webhooks

```java
import com.autessa.core.webhooks.Webhooks;

// In your webhook handler. Use the raw body bytes, before any JSON parsing.
Webhooks.verify(rawBody,
    request.getHeader("X-Autessa-Signature"),
    request.getHeader("X-Autessa-Timestamp"),
    webhookSecret);   // throws WebhookVerificationException if not genuine; answer 400
```

The signature is `sha256=<hex HMAC-SHA256(secret, "<timestamp>.<raw body>")>`. Webhooks older or newer than 5 minutes are rejected. `Webhooks.sign(...)` builds a signature so you can test your handler.

### Agent tools

`AgentTools` lists and runs the tools an external agent may call (built-ins like `drive_search`, `send_sms`, `request_approval`, plus your company's tools):

```java
AgentTools tools = new AgentTools(client);
tools.list().forEach(t -> System.out.println(t.getName()));
JsonNode out = tools.invoke("drive_search", Map.of("query", "refund policy"));
```

### Generated models

`com.autessa.generated.model` holds a class for every request and response in the spec. They are generated during the build from [`openapi/autessa-openapi.json`](../openapi/autessa-openapi.json); never edit them by hand. To update, replace the spec and rebuild.

### User agent

Requests are sent as `autessa-java/<version> (<feature>)`.
