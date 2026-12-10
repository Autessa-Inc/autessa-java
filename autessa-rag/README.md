# autessa-rag

> Early release (0.x): APIs may change before 1.0.
>
> Until release, [install from source](../README.md#install-before-release).

Search your Autessa tables and Drive, and get back hits in one simple shape you can put straight into a prompt. Also reads and writes table rows and works with Drive files like a shell.

## Quickstart

**1. Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-rag</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

**2. Set your key.** A developer key from [Get a free API key](https://builder.autessa.com/get-api-key) works. It acts as you, so it reaches only the tables and Drives you can open; see [Keys](../README.md#keys).

```bash
export AUTESSA_API_KEY="your-key-id:your-secret"
```

On Windows (PowerShell):

```powershell
$env:AUTESSA_API_KEY = "your-key-id:your-secret"
```

**3. Search:**

```java
import com.autessa.rag.Rag;
import com.autessa.rag.SearchRequest;
import com.autessa.rag.SearchResult;

Rag rag = Rag.fromEnv();
SearchResult r = rag.search(SearchRequest.drive("drv_456", "late fee policy").topK(3));
r.hits().forEach(h -> System.out.printf("%.2f  %s%n", h.score(), h.source()));
String context = r.context();   // the hits as text, ready for your prompt
```

Expected output:

```
0.91  /Policies/late-fees.md
0.74  /Policies/payment-plans.pdf
0.52  /FAQ/billing.md
```

## Reference

### Search

```java
SearchRequest.table("tbl_123", "card declined").column("body").topK(5).scoreThreshold(0.3)
SearchRequest.drive("drv_456", "refunds").filter("path", "/Policies").filter("mode", "hybrid")
```

Every hit is `Hit(id, score, text, source, metadata)`:

| Field | Table | Drive |
|---|---|---|
| `id` | the row id | `nodeId:page:line` |
| `text` | the searched column's text | the matching snippet |
| `source` | `table:<tableId>` | the file path |
| `metadata` | the row's other columns, `rank` | `nodeId`, `page`, `lineStart`, `lineEnd` |

Filters: on a Drive, `path`, `glob` and `mode` (`hybrid`, `lexical`, `semantic`, `keyword`) go to the server. Any other filter keeps only hits whose metadata has that exact value (for tables, a column value).

### Rows

```java
for (TableRow row : rag.query("tbl_123", Values.all(Values.eq("status", "OPEN")))) { ... }  // paged
rag.getRow("tbl_123", 42);
rag.insertRow("tbl_123", Map.of("subject", Values.text("Card declined"), "priority", Values.integer(2)));
rag.updateRow("tbl_123", 42, Map.of("status", Values.select("CLOSED")));
rag.indexRecord("tbl_123", 42);    // re-index now so search sees the change
```

`Values` builds column values (`text`, `longText`, `integer`, `decimal`, `bool`, `select`, `multiSelect`, `dateTime`) and filters (`eq`, `contains`, `where`, `all`, `any`). `queryPage(TableQueryRequest)` returns one page with totals.

### Drive

```java
Drive drive = rag.drive("drv_456");
drive.ls("/Policies");                     // paged
drive.find("/", "*.pdf");                  // paged
drive.grep("late fee", "/Policies");
drive.read("/Policies/late-fees.md").getText();
drive.stat("/Policies/late-fees.md");
drive.downloadUrl("/Policies/late-fees.md").getUrl();
```

### Keys and access

The key must be allowed on the table or drive. If it was made for a different one, the call fails with `AuthException` and a hint saying so. A key without READ or WRITE on a table gets a `ValidationException` with a hint.
