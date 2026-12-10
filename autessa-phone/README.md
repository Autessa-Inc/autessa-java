# autessa-phone

> Early release (0.x): APIs may change before 1.0.
>
> Until release, [install from source](../README.md#install-before-release).

Get a phone number answered by your agent. Autessa handles the phone line, speech and voice; the "brain" can be an Autessa agent or your own service on a websocket.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-phone</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**2. Set your key.** A developer key from [Get a free API key](https://builder.autessa.com/get-api-key) works when a company admin made it (you are one in the company you get when you sign up). Otherwise an API key from Settings → API keys with the Phone numbers permission; see [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

**3. Get a number for your agent:**

```java
import com.autessa.phone.AssistantSetup;
import com.autessa.phone.Phone;
import com.autessa.generated.model.PhoneNumber;

Phone phone = Phone.fromEnv();
PhoneNumber n = phone.setupAssistant(
    AssistantSetup.externalAgent("wss://agent.example.com/calls")
        .areaCode("206")
        .greeting("Thanks for calling! How can I help?"));
System.out.println("Call " + n.getPhoneNumber());
```

Expected output:

```
Call +12065550123
```

## Reference

### Numbers

| Call | |
|---|---|
| `setupAssistant(AssistantSetup)` | Finds a number, buys it and routes it, in one call |
| `listNumbers()` | Your numbers (paged) |
| `searchNumbers(PhoneSearchRequest)` | Numbers you can buy |
| `purchaseNumber(phoneNumber, routing)` | Buys a number |
| `routeToAgent(numberId, agentId)` | Calls go to an Autessa agent |
| `connectExternalAgent(numberId, wssUrl, mode)` | Calls go to your websocket |
| `connectExternalAgent(numberId, ExternalAgentRouting)` | With an auth secret, firewall voice checks (`firewall`) and SecurePass after the call (`redactAfterCall`) |

`AssistantSetup.agent("ag_123")` uses an Autessa agent instead.

### Your agent on a call

Two modes:

- **TEXT:** Autessa does speech-to-text, text-to-speech and turn-taking. You get what the caller said and reply with text.
- **AUDIO:** you get the raw call audio (8 kHz mu-law) and send audio back.

`CallProtocol` reads and writes the websocket messages; use it with any websocket server:

```java
CallProtocol.Message m = CallProtocol.parse(textFrame);
if (m instanceof CallProtocol.Start s) {
  checkAuth(s.auth());                 // set when the routing names an auth secret
} else if (m instanceof CallProtocol.Prompt p && p.isFinal()) {
  socket.send(CallProtocol.text(answer(p.text()), true));
} else if (m instanceof CallProtocol.Dtmf d) {
  handleKey(d.digit());
} else if (m instanceof CallProtocol.Media a) {
  handleAudio(a.audio());              // AUDIO mode
} else if (m instanceof CallProtocol.Stop) {
  cleanUp();
} else if (m instanceof CallProtocol.ErrorEvent e && e.isTransferNotAllowed()) {
  socket.send(CallProtocol.text("Sorry, I can't transfer you to that number.", true));
}                                      // CallProtocol.Unknown: a newer message type; ignore it
```

To send: `text(text, final)`, `media(audio)`, `clear()`, `mark(name)`, `transfer(toNumber)`, `hangup()`.

**Refused transfers.** When a `transfer(to)` target is not on the company's or the number's transfer allow-list, Autessa sends `{"event":"error","code":"TRANSFER_NOT_ALLOWED","message":"..."}` instead of transferring. It arrives as `CallProtocol.ErrorEvent` (not an exception): the call continues and the socket stays open, so tell the caller and carry on.

Or let `CallProtocol.dispatch(frame, listener)` call a `CallProtocol.Listener` (every method is optional):

```java
CallProtocol.dispatch(textFrame, new CallProtocol.Listener() {
  @Override public void onPrompt(CallProtocol.Prompt p) { ... }
  @Override public void onTransferNotAllowed(CallProtocol.ErrorEvent e) {
    socket.send(CallProtocol.text("I can't transfer you there, but I can help.", true));
  }
});
```

`onTransferNotAllowed` falls back to `onError`, which receives any other error frame.
