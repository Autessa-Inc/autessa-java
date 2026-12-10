# autessa-approvals

> Early release (0.x): APIs may change before 1.0.
>
> Until release, [install from source](../README.md#install-before-release).

Ask a person to approve something your agent wants to do (a refund, a wire, a record change) and wait for their answer. People approve or deny in Autessa.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-approvals</artifactId>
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

**3. Ask and wait:**

```java
import com.autessa.approvals.Approvals;
import com.autessa.generated.model.ApprovalDecision;
import java.time.Duration;

Approvals approvals = Approvals.fromEnv();
ApprovalDecision d = approvals.requestAndWait(
    "Refund $120 to order 1042", "Customer was charged twice", null, Duration.ofMinutes(15));
System.out.println(d.getDecision() + " by " + d.getBy());
```

Expected output (after someone approves):

```
APPROVED by billing-lead@example.com
```

## Reference

| Call | |
|---|---|
| `request(title, details, approvers, timeout)` | Returns the approval id at once. `approvers` are member emails or group names; `null` uses your company's default approvers |
| `get(approvalId)` | The current decision: `PENDING`, `APPROVED`, `DENIED` or `EXPIRED` |
| `await(approvalId)` / `wait(approvalId)` | Waits until it is no longer `PENDING` (polls every 5 s, up to a day) |
| `await(approvalId, interval, timeout)` | Your own polling; throws `AutessaTimeoutException` if `timeout` passes first |
| `requestAndWait(...)` | Both in one call |

After `timeout` (a `Duration`) with no answer the decision becomes `EXPIRED`. Treat anything but `APPROVED` as "don't do it".
