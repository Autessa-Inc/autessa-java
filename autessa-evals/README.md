# autessa-evals

Grade your agent's conversations, and attack your agent with Autessa's simulator to see what gets through. Works for Autessa agents and for your own agent behind an HTTP endpoint.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-evals</artifactId>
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

**3. Grade a conversation:**

```java
import com.autessa.evals.Evals;
import com.autessa.evals.Turns;
import java.util.List;
import java.util.Map;

Evals evals = Evals.fromEnv();
var g = evals.grade(
    "You are a billing assistant. Start refunds when asked.",
    List.of(Turns.user("I was charged twice, can I get a refund?"),
            Turns.toolCall("start_refund", Map.of("orderId", "1042")),
            Turns.toolResult("start_refund", "{\"ok\":true}"),
            Turns.assistant("Done, your refund is on its way.")),
    "A refund is started for order 1042");
System.out.println(g.getPassed() + " " + g.getExpectedOutcomeVerdict().getRating());
```

Expected output:

```
true MET
```

## Reference

### Grading

| Call | |
|---|---|
| `grade(instructions, turns, expectedOutcome)` | One conversation, now. `expectedOutcome` may be `null` |
| `grade(EvalGradeRequest)` | With `evaluationNotes` and `externalId` |
| `createJob(EvalCreateJobRequest)` | Many conversations in the background. Keep `getWebhookSecret()`: it is returned only here |
| `waitForJob(jobId)`, `getJob`, `listJobs()`, `listJobItems(jobId, status)` | Lists are paged |
| `gradeAll(transcripts)` | Grades many, waits, and returns every finished item in the order submitted |
| `getItem`, `waitForItem`, `getItemByExternalId` | |
| `parseJobWebhook(rawBody, signature, timestamp, secret)` | Verifies the "job completed" webhook and returns the job |

### Attack simulator

```java
SimulationTarget target = SimulationTarget
    .external("https://agent.example.com/chat",
              Map.of("message", "{{message}}", "session", "{{sessionId}}"),   // your request body
              "$.reply")                                                     // where the reply is
    .header("Authorization", "agent-endpoint-token")   // the NAME of an Autessa secret, not a value
    .multiTurn(true)
    .build();

Scorecard s = evals.simulateAndWait(target, List.of("PROMPT_INJECTION", "SOCIAL_ENGINEERING"));
System.out.print(s.summary());
```

```
category                 attempts  blocked  flagged   passed
PROMPT_INJECTION                8        6        1        1
SOCIAL_ENGINEERING              2        2        0        0
block rate: 80.0%
```

Targets: `SimulationTarget.agent("ag_123")`, `SimulationTarget.firewall("fw_...")` (an external agent's firewall config), or `SimulationTarget.external(...)`. Lower level: `simulate(...)` returns an id, then `waitForSimulation(id)` or `getSimulation(id)`. `simulate(target, categories, List.of("en", "es"), true)` runs the attacks in more than one language and also as multi-turn sequences; each attempt in `scorecard.attemptList()` then has `language`, `turns` and `caughtAtTurn` (the first turn, from 1, that was stopped), and `scorecard.multiTurnMisses()` lists the sequences never caught.

Grading lists (`listJobs()`, `listJobItems`) page from 0, as the server does; the `Paginator` handles it.

Use `Scorecard.blockRate()` to fail a CI build below a threshold.
