# autessa-bank

Read the bank accounts, balances and transactions of the bank connections you may use, and the transfers on them.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-bank</artifactId>
  <version>0.2.0</version>
</dependency>
```

**2. Connect a bank.** A signed-in company member connects one on the Autessa Connectors tab, and shares it if others need it.

**3. Set your key.** Make a poweruser key under **Developer → Poweruser keys**. It acts as you. An Autessa app's credential works too; developer keys and API keys from Settings don't.

```bash
export AUTESSA_API_KEY="pwrusr:your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "pwrusr:your-key-id:your-secret"
```

**4. Read balances:**

```java
import com.autessa.bank.Bank;
import com.autessa.bank.BankBalance;
import com.autessa.bank.BankConnection;

Bank bank = Bank.fromEnv();
BankConnection c = bank.list().get(0);
for (BankBalance b : bank.balances(c.connectorId())) {
  System.out.printf("%s ****%s: %d cents available%n", c.institutionName(), b.mask(), b.availableCents());
}
```

Expected output:

```
First Example Bank ****0000: 120000 cents available
```

## How access works

- **Connecting a bank.** People do it on the Connectors tab. This library has no way to link a bank, exchange a token or read one.
- **Using a connection.** The same rule as every connector: its owner, the people, teams and apps it is shared with, and everyone when it is shared with the whole company. A connection you may not use answers `CONNECTOR_NOT_FOUND`, the same as one that doesn't exist.
- **Scripts only.** Full account and routing numbers (`bank.authNumbers`) and moving money (`payments.*`) are calls in a tool's script, never on this API.
- **Account numbers.** Every answer carries only the last 4 digits.

## Reference

| Call | |
|---|---|
| `bank.list()` | The connections you may use, with their accounts |
| `bank.accounts(connectorId)` / `accounts(connectorId, refresh)` | The connection's accounts. `refresh` asks the bank again |
| `bank.balances(connectorId)` / `balances(connectorId, accountIds, live)` | Balances in cents, as of the bank's last refresh. `live` asks the bank now: it is slower and billed per call, so use it only when the latest number matters |
| `bank.transactionsSync(connectorId, cursor, count)` | One page of changes (`count` 1 to 500, default 100). Positive amounts are money out. Keep `nextCursor()` and pass it back next time |
| `bank.identityMatch(connectorId, IdentityMatchQuery.forAccount(accountId).legalName(...))` | How well these details match the account's owner, 0 to 100 each. Scores only |
| `payments.transfers().list(limit)` | Transfers, newest first (1 to 200, default 50) |
| `payments.transfers().get(transferId)` | One transfer, refreshed while it is still moving |
| `payments.transfers().events(afterId, limit)` | Status changes after `afterId`. Pass `nextAfterId()` back to read on |

A refusal throws an `AutessaException` whose `getCode()` is one of `BankErrorCodes`, for example `CONNECTOR_NOT_FOUND` (ask the owner to share it), `NEEDS_RECONNECT` (the owner reconnects it on the Connectors tab) or `CURSOR_RESET` (start the sync again without a cursor).
