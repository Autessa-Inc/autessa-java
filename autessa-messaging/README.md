# autessa-messaging

Send SMS and email through your company's Autessa message tools: from your numbers and domains, with the same history and controls as everything else in Autessa.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-messaging</artifactId>
  <version>0.5.0</version>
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

**3. Send a text:**

```java
import com.autessa.messaging.Messaging;

Messaging messaging = Messaging.fromEnv();
var sent = messaging.sendSms("+15555550100", "Your appointment is confirmed for 3 pm.");
System.out.println("Sent " + sent.messageId());
```

Expected output:

```
Sent msg_8f2c...
```

## Reference

| Call | |
|---|---|
| `sendSms(to, body)` | From your company's default number |
| `sendSms(to, body, from)` | From one of your numbers |
| `sendEmail(to, subject, body)` | Plain text |
| `sendEmail(to, subject, body, html)` | HTML when `html` is true |
| `sendSms(SendSmsInput)`, `sendEmail(SendEmailInput)` | The full inputs |

Each returns a `MessageResult` with the tool's `output()` and `messageId()` (when the tool returns one).

To have an external agent's firewall config apply to a message, send it with `firewall.runAutessaTool(conversationId, "send_sms", Map.of("to", to, "body", body), options)` from [autessa-firewall](../autessa-firewall/README.md#autessas-own-tools) instead.

If the message tool reports a problem (for example no SMS number is set up), the call throws `ToolInvocationException` with the tool's message. A key that may not send gets a `PermissionException`.
