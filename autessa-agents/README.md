# autessa-agents

Talk to the agents you deployed on Autessa from Java: start a conversation, keep it going, send files, images and audio. The agent's own firewall policy runs on the server.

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
  <version>0.2.1</version>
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

## Reference

| Call | |
|---|---|
| `start(agentId, message)` / `start(StartRequest)` | Opens a conversation and sends the first message. `StartRequest` also takes `externalId` (your own id) and `metadata`, which the agent's tools read as environment variables |
| `create(agentId)` | Opens a conversation with no message yet |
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
