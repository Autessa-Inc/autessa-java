# autessa-agents

Talk to the agents you deployed on Autessa from Java: start a conversation, keep it going, send files, images and audio. The agent's own firewall runs on the server.

## Quickstart

```java
import com.autessa.agents.Agents;
import com.autessa.agents.Conversation;

Agents agents = Agents.fromEnv();                       // AUTESSA_API_KEY
Conversation c = agents.conversation("agt_123");        // your agent's id
System.out.println(c.send("Where is order A1?").text());
System.out.println(c.send("Can you text me when it ships?").text());
c.close();
```

Expected output:

```
Order A1 shipped on Tuesday and arrives Friday.
Done: you'll get a text when it's out for delivery.
```

**Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-agents</artifactId>
  <version>0.5.0</version>
</dependency>
```

**Set your key.** A developer key from [Get a free API key](https://builder.autessa.com/get-api-key) works. It acts as you, so it reaches only the agents you can open; see [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

## Say who is using the agent

```java
AgentReply r = agents.start(StartRequest.builder()
    .agentId("agt_123").message("Where is my order?").subjectId("customer-42").build());

Conversation chat = agents.conversation("agt_123").subjectId("customer-42");   // before the first message
```

`subjectId` is your own ID for the person, at most 200 characters. With it, they stay the same person in all their conversations with your agents: they can verify with the authenticator app they set up under this ID (`totp().enroll` in `autessa-firewall`), and wrong answers, lockouts and limits for each person count for them. Without it, each conversation counts by itself.

- **Only from your own server,** with an API key that isn't allowed on any website. Otherwise the call is refused (400). Take the ID from your own sign-in, never from the browser.
- **It can't change later in the conversation.** When the person changes, start a new one.
- **It isn't `externalId`.** That one only reaches the agent's tools, and doesn't tell Autessa who the person is.
- **Two of your apps that use the same ID** mean the same person.

## Reference

| Call | |
|---|---|
| `start(agentId, message)` / `start(StartRequest)` | Opens a conversation and sends the first message. `StartRequest` also takes `subjectId` (who uses the agent, see above), and `externalId` (your own id for the conversation) and `metadata`, which the agent's tools read as environment variables |
| `create(agentId)`, `create(agentId, externalId, metadata, subjectId)` | Opens a conversation with no message yet |
| `send(conversationId, message)` | The next message; returns an `AgentReply` (`text()`, `output()`, `conversationId()`) |
| `send(conversationId, message, attachments)` | With files from the upload calls below |
| `send(conversationId, message, attachments, SendOptions)` | With environment variables, prompt variables or an output mode for this turn |
| `get(conversationId)`, `status(conversationId)` | The conversation, and `IN_PROGRESS`, `CLOSED` or `NOT_FOUND` |
| `close(conversationId)`, `revive(conversationId)` | End it, or reopen it |
| `uploadFile(agentId, path)`, `uploadImage(agentId, path)`, `uploadAudio(agentId, path)` | Uploads to a short-lived link (with the exact Content-Type it expects) and returns an `UploadedFile` to attach |
| `conversation(agentId)` | A `Conversation` that opens on its first `send` |
| `conversation(agentId, conversationId)` | Picks up a conversation started elsewhere |

Calls on a conversation this client didn't start need its agent once: `agents.conversation(agentId, conversationId)`.

Errors are the typed `AutessaException` subclasses from `autessa-core`: a key that can't run the agent is an `AuthException` (401), an account out of credit a `BudgetExceededException` (402).

Spring Boot: add [autessa-spring-boot-starter](../autessa-spring-boot-starter/README.md) next to this library, and an `Agents` bean is ready to inject.
