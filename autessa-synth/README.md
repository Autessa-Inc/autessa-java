# autessa-synth

> Early release (0.x): APIs may change before 1.0.
>
> Until release, [install from source](../README.md#install-before-release).

Realistic, invented data for tests, demos and evaluations: describe what you need, get rows back. For many rows, run a job, review a batch, and download the file.

## Quickstart

```java
import com.autessa.synth.Synth;

Synth synth = Synth.fromEnv();                                    // AUTESSA_API_KEY
List<Map<String, Object>> rows = synth.generate("Support tickets for a phone carrier", 5);
rows.forEach(System.out::println);
```

Expected output:

```
{subject=Bill higher than usual, priority=HIGH, customerName=Dana Whitfield}
...
```

**Add it:**

```xml
<dependency>
  <groupId>com.autessa</groupId>
  <artifactId>autessa-synth</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## Jobs

```java
String jobId = synth.createJob(new CreateSyntheticDataJobRequest()
    .description("Member intake calls for a health plan").rowCount(2000).fileFormat("CSV"));
SyntheticDataJobSummaryDto job = synth.waitForJob(jobId);   // stops at COMPLETED, FAILED, ... or AWAITING_REVIEW
if ("AWAITING_REVIEW".equals(job.getStatus())) {
  synth.preview(jobId);                                      // one batch
  synth.approve(jobId);
}
System.out.println(synth.export(jobId).downloadUrl());
```

Autessa generates from columns. With only a description, `generate` and a file job propose the columns first (`proposeSchema`); pass `columnDefinitions` to choose them yourself.

A job's `targetType` is `DATASET_FILE` (the default: a file to download, `fileFormat` `JSONL` or `CSV`), `EXISTING_TABLE` (with `tableId`) or `NEW_TABLE` (with `createTable`). A table job fills its table's columns and needs a signed-in user.

| Call | |
|---|---|
| `proposeSchema(description, examples?)` | Columns for the data you describe |
| `generate(description, rowCount)` / `generate(GenerateRowsRequest)` | A few rows now |
| `createJob`, `getJob`, `listJobs`, `waitForJob` | Many rows in the background |
| `preview(jobId, batchIndex?)`, `approve`, `discard`, `cancel` | Review |
| `append(jobId, n)`, `excludeRows(jobId, batchId, indexes)`, `regenerateBatch(jobId, batchId)` | Adjust |
| `export(jobId, format?)` | A download link for the file |

## Plain data out

Nothing here imports another Autessa package; these return plain data.

- `Synth.toSeed(rows)`: rows for a CDK test file's `seed:` block or `table(x).seed(...)` (table cells become plain values).
- `Synth.toEvalCases(rows, mapping)`: one `evals.grade` request per row.

```java
List<EvalGradeRequest> cases = Synth.toEvalCases(rows, EvalCaseMapping.builder()
    .agentInstructions("You help members with claims.")
    .userMessage("memberMessage")
    .expectedOutcome("expectedOutcome")
    .build());
```

Spring Boot: add [autessa-spring-boot-starter](../autessa-spring-boot-starter/README.md) next to this library, and a `Synth` bean is ready to inject.
