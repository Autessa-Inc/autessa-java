# autessa-connectors

Connect Autessa to any service that has an API, and call it with the sign-in handled for you. Autessa keeps the credential, renews it, and adds it to each request.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-connectors</artifactId>
  <version>0.5.0</version>
</dependency>
```

**2. Set your key.** Make a poweruser key under **Developer → Poweruser keys**. It acts as you. An Autessa app's credential works too if the app may use connectors; developer keys and API keys from Settings don't.

```bash
export AUTESSA_API_KEY="pwrusr:your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "pwrusr:your-key-id:your-secret"
```

**3. Connect a service and call it:**

```java
import com.autessa.connectors.Connection;
import com.autessa.connectors.Connectors;
import com.autessa.connectors.ServiceRequest;
import com.autessa.connectors.ServiceResponse;
import com.autessa.connectors.Setup;
import com.autessa.connectors.SetupInput;

Connectors connectors = Connectors.fromEnv();
Setup setup = connectors.setups().create(SetupInput.of("NinjaOne", "CLIENT_CREDENTIALS")
    .apiBaseUrl("https://app.ninjarmm.com")
    .tokenUrl("https://app.ninjarmm.com/ws/oauth/token")
    .scopes("monitoring")
    .clientId(System.getenv("NINJA_CLIENT_ID"))
    .secret(System.getenv("NINJA_CLIENT_SECRET")));
Connection connection = connectors.connect(setup.providerId()).connection();

ServiceResponse res = connectors.request(connection.connectorId(), ServiceRequest.get("/v2/devices").query("pageSize", 50));
System.out.println(res.ok() ? res.body() : "NinjaOne answered " + res.status());
```

Create the setup and connect once. After that, find the connection with `connectors.list()`.

## Setups and connections

- **A setup** says how to connect to one service. **A connection** is made with a setup, and is what you call the service through.
- **Both are private to you** until you share them with people, teams, company roles or the whole company. `READ` uses it, `WRITE` also changes it, `ADMIN` also shares it.
- **Sharing a setup** lets people connect with it. Nobody sees the saved secret or key, not even you.
- **Sharing a connection** lets people call the service as that connection, with everything its credential can do. Share it only with people who should have that access.
- **They are the same everywhere.** What you make here also shows under **Connectors → Custom API** in Autessa, in the CLI, and to scripts as `connector.request`.

## Five ways to connect

| `method` | Use it when |
|---|---|
| `SIGN_IN` | Each person signs in to the service (OAuth) |
| `CLIENT_CREDENTIALS` | The service gives you a client ID and secret, and nobody signs in |
| `SIGNED_KEY` | The service trusts a private key, such as a Google service account |
| `API_KEY` | The service gives you a fixed key or token |
| `BASIC` | The service takes a username and password |

With `SIGN_IN`, connecting gives you an address to open in a browser. Register the redirect address with the service first: `connectors.setups().redirectUrl()`.

## Each person's own key

Set `ownCredentials(true)` on an `API_KEY`, `BASIC` or `CLIENT_CREDENTIALS` setup and it holds no key of its own. Share it, and each person gives theirs when they connect:

```java
connectors.connect(setup.providerId(), null, OwnCredentials.of(myKey));
```

## Files

```java
connectors.request(id, ServiceRequest.post("/files").formFile("file", "report.pdf", "application/pdf", pdfBytes));
byte[] data = connectors.request(id, ServiceRequest.get("/files/42").binary()).bytes();
```

Files can be up to 25 MB.

## Custom logic

For a service that signs in or takes requests in its own way, give the setup a `script`: JavaScript with any of these functions.

| Function | What it does |
|---|---|
| `signInUrl(ctx)` | Returns the address people sign in at, or `{ url, values }` to carry values through the sign-in |
| `getToken(ctx)` | Gets or renews the token from anything the service sent back (`ctx.callback`), and returns `{ accessToken, refreshToken, expiresIn, baseUrl, values }` |
| `prepareRequest(ctx)` | Changes each request before it is sent, and returns it |

```java
connectors.setups().create(SetupInput.of("Acme", "API_KEY")
    .apiBaseUrl("https://api.acme.example")
    .secret(System.getenv("ACME_KEY"))
    .script("""
        function prepareRequest(ctx) {
          ctx.request.headers['X-Tenant'] = 'main';
          return ctx.request;
        }
        """));
```

The script can use the `api`, `cryptoUtils`, `mathUtils` and `waitUtils` helpers. It runs once when you save, so a mistake shows up right away.

## Reference

| Call | What it does |
|---|---|
| `connectors.list()`, `get(connectorId)` | The connections you can use |
| `connectors.connect(providerId)`, `connect(providerId, name, OwnCredentials)` | Connects with a setup. Gives `authorizationUrl()` for `SIGN_IN`, `connection()` for the rest |
| `connectors.reconnect(connectorId)`, `reconnect(connectorId, OwnCredentials)` | Connects again, keeping the ID and sharing |
| `connectors.request(connectorId, ServiceRequest)` | Calls the service. The request takes `query`, `header`, `json`, `file`, `formField`, `formFile`, `binary` and `timeoutSeconds` |
| `connectors.rename(connectorId, name)`, `setActive(connectorId, active)`, `delete(connectorId)` | Changes or deletes a connection |
| `connectors.share(connectorId, changes)`, `share(connectorId, changes, replace)` | Shares a connection |
| `connectors.setups().list()`, `get`, `create`, `update`, `delete`, `redirectUrl()` | The setups |
| `connectors.setups().share(providerId, changes)`, `share(providerId, changes, replace)` | Shares a setup |

```java
connectors.setups().share(setup.providerId(), List.of(AccessChange.team(teamId, "READ")));
connectors.share(connection.connectorId(), List.of(AccessChange.company("READ")));
```

## Good to know

- `request` returns the service's own answer, so check `res.ok()`. It throws an `AutessaException` only when the service couldn't be reached or you can't use the connection.
- `request`, `connect` and saving a setup are never retried for you, so nothing reaches the service twice because of the library. The one exception is a 401, when Autessa renews the credential and tries again.
- `setups().update` needs every setting. One you leave out is cleared, except `secret`, `privateKey` and `clientCertificate`.
- For a service that asks for a certificate (mutual TLS), set `clientCertificate` to PEM text with the certificate and its private key.
- When `connection.needsReconnect()` is true, its owner connects it again with `reconnect`.

## License

Apache-2.0.
