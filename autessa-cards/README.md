# autessa-cards

Let your AI agent pay from your company's prepaid balance with Agent Cards. The agent never holds a card up front: it asks to pay, Autessa checks the request (the card's limits, your company's payment rules and an optional AI review), and a person approves it by push notification when your rules say so.

- **Purchase:** once approved, a single-use card locked to the merchant and amount.
- **Subscription:** a reusable card locked to the merchant; renewals at or under the approved price go through.
- **Bill pay:** a bank transfer to a vendor from the balance.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-cards</artifactId>
  <version>0.2.0</version>
</dependency>
```

**2. Set your key.** Use an API key with the Agent Cards permission and a card given to that key. A company admin sets both up in Autessa; see [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

**3. Ask, wait, pay:**

```java
import com.autessa.cards.AutessaCards;
import com.autessa.cards.CardDetails;
import com.autessa.cards.PurchaseRequest;
import com.autessa.generated.model.AgentCardIntent;
import com.autessa.generated.model.AgentCardIntentStatus;

AutessaCards cards = AutessaCards.fromEnv();
String cardId = cards.listCards().get(0).getId().toString();

AgentCardIntent r = cards.requestPurchase(
    PurchaseRequest.of(cardId, "Staples", 19_500)
        .item("Printer paper, 10 reams", 1, 19_500L)
        .reason("Office restock for March"));
r = cards.waitForDecision(r.getId().toString());   // returns at once if no one needs to approve

System.out.println(AutessaCards.modelSummary(r));  // safe to give your model
if (r.getStatus() == AgentCardIntentStatus.APPROVED) {
  CardDetails card = cards.cardDetails(r.getId().toString());
  checkout.pay(card.number(), card.cvc(), card.expMonth(), card.expYear());   // your checkout code
}
```

Expected output (after someone approves):

```
Approved: purchase of $195.00 at Staples. card ready ••••4242, $195 limit, Staples. Request 6f1c2a9e-0b4d-4c51-9a3e-2d7f8b1c4e60.
```

## Keep the card number away from your model

- Give the model `AutessaCards.modelSummary(request)` or the request itself: neither ever carries a card number (`cardSummary` is masked).
- Only your code calls `cardDetails(id)`, and only once per request: a second call fails with status 410.
- `CardDetails.toString()` masks the number and the security code, so logging it by mistake doesn't leak them. Don't log `number()` or `cvc()`.

## Give your agent the card tools

`CardTools.of(cards)` returns the nine Agent Cards tools with a JSON Schema input, for any agent framework. Every answer is plain text with no card number in it.

```java
for (CardTool tool : CardTools.of(cards, new CardTools.Options().exclude("pay_bill"))) {
  agent.addTool(tool.name(), tool.description(), tool.inputSchema(), tool::run);   // your framework
}
```

## Fill a checkout

With `com.microsoft.playwright:playwright` in your project, `CheckoutFiller` types an approved card into the page, including card fields in iframes. The number goes from Autessa to the page and never to a model.

```java
CheckoutFiller.Result r = CheckoutFiller.fill(page, cards.cardDetails(requestId));
if (r.missing().isEmpty()) page.getByText("Pay").click();
```

## Reference

| Call | |
|---|---|
| `listCards()` | The cards your key may use, with their limits and what they've spent |
| `balance(cardId)` | What one payment on the card could be right now (`spendableCents`), the company balance, and what the caps leave today and this month |
| `requestPurchase(PurchaseRequest.of(cardId, merchant, amountCents))` | Ask to buy once. Optional: `.items(...)` / `.item(name, quantity, unitPriceCents)`, `.reason(...)`, `.merchantUrl(...)`, `.category(...)`, `.currency(...)` (default usd) |
| `requestSubscription(SubscriptionRequest.of(cardId, merchant, amountPerCycleCents, cadence))` | Ask to subscribe. `cadence` is `AgentCardCadence.WEEKLY`, `MONTHLY`, `QUARTERLY` or `YEARLY`; same options as a purchase |
| `payBill(BillPayRequest.of(cardId, vendorId, amountCents))` | Ask to pay a vendor's bill. Optional: `.invoiceRef(...)` (catches a bill paid twice), `.reason(...)`, `.invoiceText(...)` (for the AI review) |
| `getRequest(id)` / `getRequest(id, waitSeconds)` | The request now, or after waiting up to `waitSeconds` (at most 60) for a decision |
| `waitForDecision(id)` / `waitForDecision(id, timeout)` | Waits until the request is no longer `PENDING_REVIEW` or `PENDING_APPROVAL` (default 30 minutes). Throws `AutessaTimeoutException` if `timeout` passes first; the request stays open |
| `cardDetails(id)` | The approved card: `number()`, `cvc()`, `expMonth()`, `expYear()`, `cardholderName()`, `billingPostalCode()`, `limitCents()`, `merchant()`. Once per request |
| `cancel(id)` | Withdraws a request, or ends a subscription |
| `vendors()` | The bill-pay vendors your key's cards may pay. Bank details show only their last 4 digits |
| `proposeVendor(name)` | Suggests a new vendor. A person adds its bank details in Autessa; its first payment always needs a person's approval |
| `AutessaCards.modelSummary(request)` | A short, masked summary to give your model, worded the same as the Python and TypeScript libraries. Anything that looks like a card number is removed |
| `AutessaCards.scrubCardNumbers(text)` | Replaces anything that looks like a card number (13 to 19 digits) with `[card number removed]` |
| `AutessaCards.formatMoney(cents, currency)` | `$195.00`; `null` currency means usd |
| `AutessaCards.isDecided(request)` | True once the request has left `PENDING_REVIEW` and `PENDING_APPROVAL` |

A request's status is one of:

| Status | Meaning |
|---|---|
| `PENDING_REVIEW` | Being checked |
| `PENDING_APPROVAL` | A person was sent a push notification. Wait with `waitForDecision`; if no one answers by `expiresAt`, it is declined |
| `APPROVED` | Go ahead: a card is ready, or the bill payment was sent. A live subscription stays `APPROVED` |
| `USED` | The purchase was charged |
| `DECLINED` | See `getDeclineReason()` and `getDecisionReasons()` |
| `EXPIRED`, `CANCELED`, `FAILED` | Nothing will be charged for it |

Treat anything but `APPROVED` as "don't pay". Errors carry a plain-language message in `getErrorMessage()`: a 403 means the key lacks the Agent Cards permission or the card isn't given to it, and a 409 means Agent Cards isn't turned on or the request can't change now.
