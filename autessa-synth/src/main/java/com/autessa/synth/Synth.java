/*
 * Copyright 2026 Autessa, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.autessa.synth;

import com.autessa.core.AutessaClient;
import com.autessa.core.Waiter;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.http.ApiRequest;
import com.autessa.generated.model.AppendRowsRequest;
import com.autessa.generated.model.AutessaDbColumnDefinition;
import com.autessa.generated.model.CreateSyntheticDataJobRequest;
import com.autessa.generated.model.CreateSyntheticDataJobResponse;
import com.autessa.generated.model.ExcludeRowsRequest;
import com.autessa.generated.model.GenerateRowsRequest;
import com.autessa.generated.model.GenerateRowsResponse;
import com.autessa.generated.model.GetSyntheticDataJobResponse;
import com.autessa.generated.model.ListSyntheticDataJobsResponse;
import com.autessa.generated.model.PreviewRowsResponse;
import com.autessa.generated.model.ProposeSchemaRequest;
import com.autessa.generated.model.ProposeSchemaResponse;
import com.autessa.generated.model.RegenerateBatchRequest;
import com.autessa.generated.model.SyntheticDataJobStatusResponse;
import com.autessa.generated.model.SyntheticDataJobSummaryDto;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Realistic synthetic data: propose a schema from a description, generate a few rows at once, or run a job
 * for many rows, review it, and export the file.
 *
 * <pre>{@code
 * Synth synth = Synth.fromEnv();
 * List<Map<String, Object>> rows = synth.generate("Support tickets for a phone carrier", 20);
 * }</pre>
 *
 * <p>The data is invented. Use {@link #toSeed(List)} for Autessa CDK tests and {@link
 * #toEvalCases(List, EvalCaseMapping)} for evaluations.
 */
public final class Synth {

  /** Job states that stop {@link #waitForJob}: finished, or parked for your review. */
  public static final Set<String> SETTLED =
      Set.of("COMPLETED", "PARTIALLY_COMPLETED", "FAILED", "CANCELLED", "DISCARDED", "AWAITING_REVIEW");

  private final AutessaClient client;

  public Synth(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("synth");
  }

  public static Synth fromEnv() {
    return new Synth(AutessaClient.fromEnv());
  }

  // ---------------------------------------------------------------- quick calls

  /** Proposes columns for the data you describe. */
  public ProposeSchemaResponse proposeSchema(String description) {
    return proposeSchema(description, null);
  }

  /**
   * Proposes columns for the data you describe.
   *
   * @param examples a few example rows, or {@code null}
   */
  public ProposeSchemaResponse proposeSchema(String description, List<? extends Map<String, ?>> examples) {
    return client.post(
        "/clients/synthetic-data/schema/propose",
        new ProposeSchemaRequest().description(description).sampleRowsJson(json(examples)),
        ProposeSchemaResponse.class);
  }

  /**
   * Generates a few rows now and returns them: the columns are proposed from the description first. Use a job
   * for many rows.
   */
  public List<Map<String, Object>> generate(String description, int rowCount) {
    return rowsOf(generate(new GenerateRowsRequest().description(description).rowCount(rowCount)));
  }

  /**
   * Generates rows now, with columns and example rows if you have them. With a description and no columns, the
   * columns are proposed first ({@link #proposeSchema}), as the Autessa app does.
   */
  public GenerateRowsResponse generate(GenerateRowsRequest request) {
    GenerateRowsRequest r = request;
    if (needsColumns(request.getColumnDefinitions(), request.getDescription())) {
      r = client.json().convertValue(request, GenerateRowsRequest.class)
          .columnDefinitions(proposedColumns(request.getDescription(), request.getSampleRowsJson()));
    }
    return client.post("/clients/synthetic-data/generate", r, GenerateRowsResponse.class);
  }

  // ---------------------------------------------------------------- jobs

  /**
   * Starts a job in the background and returns its id. Its output is a file by default ({@code targetType}
   * {@code DATASET_FILE}); {@code EXISTING_TABLE} (with {@code tableId}) and {@code NEW_TABLE} (with {@code
   * createTable}) write into an AutessaDB table. A file job with a description and no columns gets its columns
   * proposed first; a table job fills its table's columns.
   */
  public String createJob(CreateSyntheticDataJobRequest request) {
    CreateSyntheticDataJobRequest req = request;
    boolean toTable = request.getTableId() != null || request.getCreateTable() != null
        || (request.getTargetType() != null && request.getTargetType().endsWith("TABLE"));
    if (!toTable && needsColumns(request.getColumnDefinitions(), request.getDescription())) {
      req = client.json().convertValue(request, CreateSyntheticDataJobRequest.class)
          .columnDefinitions(proposedColumns(request.getDescription(), request.getSampleRowsJson()));
    }
    CreateSyntheticDataJobResponse r = client.post("/clients/synthetic-data/jobs", req, CreateSyntheticDataJobResponse.class);
    if (r == null || r.getJobId() == null) {
      throw new AutessaException(0, "INVALID_RESPONSE", "The server did not return a jobId.", null, null, null);
    }
    return r.getJobId();
  }

  public SyntheticDataJobSummaryDto getJob(String jobId) {
    GetSyntheticDataJobResponse r = client.get(jobPath(jobId), GetSyntheticDataJobResponse.class);
    return r == null ? null : r.getJob();
  }

  /** Your jobs, newest first. */
  public List<SyntheticDataJobSummaryDto> listJobs() {
    ListSyntheticDataJobsResponse r = client.get("/clients/synthetic-data/jobs", ListSyntheticDataJobsResponse.class);
    return r == null || r.getJobs() == null ? List.of() : r.getJobs();
  }

  /** Waits until the job finishes or waits for your review, polling every 5 seconds for up to an hour. */
  public SyntheticDataJobSummaryDto waitForJob(String jobId) {
    return waitForJob(jobId, Duration.ofSeconds(5), Duration.ofHours(1));
  }

  /**
   * Waits until the job's status is one of {@link #SETTLED}.
   *
   * @throws com.autessa.core.errors.AutessaTimeoutException when {@code timeout} passes first
   */
  public SyntheticDataJobSummaryDto waitForJob(String jobId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getJob(jobId), j -> j != null && SETTLED.contains(j.getStatus()), interval, timeout, client.sleeper(),
        "Synthetic data job " + jobId);
  }

  /** One batch of the job's rows, for review. */
  public PreviewRowsResponse preview(String jobId) {
    return preview(jobId, null);
  }

  /** @param batchIndex the batch to show (0-based), or {@code null} for the first */
  public PreviewRowsResponse preview(String jobId, Integer batchIndex) {
    return client.execute(
        ApiRequest.get(jobPath(jobId) + "/preview").query("batchIndex", batchIndex).build(), PreviewRowsResponse.class);
  }

  /** Accepts a job waiting for review: its rows are written out. */
  public SyntheticDataJobSummaryDto approve(String jobId) {
    return status(client.post(jobPath(jobId) + "/approve", null, SyntheticDataJobStatusResponse.class));
  }

  /** Drops a job waiting for review, and its rows. */
  public SyntheticDataJobSummaryDto discard(String jobId) {
    return status(client.post(jobPath(jobId) + "/discard", null, SyntheticDataJobStatusResponse.class));
  }

  public SyntheticDataJobSummaryDto cancel(String jobId) {
    return status(client.post(jobPath(jobId) + "/cancel", null, SyntheticDataJobStatusResponse.class));
  }

  /** Generates more rows for the job. */
  public SyntheticDataJobSummaryDto append(String jobId, int additionalRowCount) {
    return status(
        client.post(
            jobPath(jobId) + "/append",
            new AppendRowsRequest().jobId(jobId).additionalRowCount(additionalRowCount),
            SyntheticDataJobStatusResponse.class));
  }

  /** Leaves rows of one batch out of the output (by their 0-based index in {@link #preview}). */
  public SyntheticDataJobSummaryDto excludeRows(String jobId, String batchId, List<Integer> rowIndexes) {
    return status(
        client.post(
            jobPath(jobId) + "/exclude-rows",
            new ExcludeRowsRequest().jobId(jobId).batchId(batchId).rowIndexes(new ArrayList<>(rowIndexes)),
            SyntheticDataJobStatusResponse.class));
  }

  /** Generates one batch again. */
  public SyntheticDataJobSummaryDto regenerateBatch(String jobId, String batchId) {
    return status(
        client.post(
            jobPath(jobId) + "/regenerate-batch",
            new RegenerateBatchRequest().jobId(jobId).batchId(batchId),
            SyntheticDataJobStatusResponse.class));
  }

  /** A download link for the job's file, in the format the job was created with. */
  public SynthExport export(String jobId) {
    return export(jobId, null);
  }

  /**
   * A download link for the job's file.
   *
   * @param format the file format ({@code CSV}, {@code JSON}, {@code JSONL}), or {@code null} for the job's own
   */
  public SynthExport export(String jobId, String format) {
    JsonNode r = client.execute(ApiRequest.get(jobPath(jobId) + "/export").query("format", format).build(), JsonNode.class);
    String url = r.path("downloadUrl").asText(null);
    if (url == null) {
      throw new AutessaException(0, "INVALID_RESPONSE", "The server did not return a download link.", null,
          "A job's file is ready once the job is COMPLETED or PARTIALLY_COMPLETED.", null);
    }
    return new SynthExport(jobId, url, format, r);
  }

  // ---------------------------------------------------------------- plain data out

  /**
   * Rows for a CDK test file's {@code seed:} block or {@code table(x).seed(...)}: each cell as a plain value
   * ({@code {textValue: "a"}} becomes {@code "a"}).
   */
  public static List<Map<String, Object>> toSeed(List<? extends Map<String, ?>> rows) {
    return Rows.plain(rows);
  }

  /** Rows as the requests {@code evals.grade} takes, one per row. */
  public static List<com.autessa.generated.model.EvalGradeRequest> toEvalCases(
      List<? extends Map<String, ?>> rows, EvalCaseMapping mapping) {
    return Rows.evalCases(Rows.plain(rows), mapping);
  }

  // ----------------------------------------------------------------

  private static boolean needsColumns(List<?> columns, String description) {
    return (columns == null || columns.isEmpty()) && description != null && !description.isBlank();
  }

  /** Autessa generates from columns: proposes them for a description, or says plainly that none came back. */
  private List<AutessaDbColumnDefinition> proposedColumns(String description, String sampleRowsJson) {
    ProposeSchemaResponse proposed = client.post(
        "/clients/synthetic-data/schema/propose",
        new ProposeSchemaRequest().description(description).sampleRowsJson(sampleRowsJson),
        ProposeSchemaResponse.class);
    List<AutessaDbColumnDefinition> columns =
        proposed == null || proposed.getSchema() == null ? null : proposed.getSchema().getColumnDefinitions();
    if (columns == null || columns.isEmpty()) {
      throw new AutessaException(0, "INVALID_RESPONSE", "No columns could be proposed for that description.", null,
          "Describe the data in more detail, or pass columnDefinitions.", null);
    }
    return new ArrayList<>(columns);
  }

  private static SyntheticDataJobSummaryDto status(SyntheticDataJobStatusResponse r) {
    return r == null ? null : r.getJob();
  }

  private List<Map<String, Object>> rowsOf(GenerateRowsResponse r) {
    List<Map<String, Object>> out = new ArrayList<>();
    if (r != null && r.getRows() != null) {
      for (Object row : r.getRows()) {
        out.add(client.json().convertValue(row, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {}));
      }
    }
    return out;
  }

  private String json(Object value) {
    if (value == null) {
      return null;
    }
    try {
      return client.json().writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("Could not serialize the examples", e);
    }
  }

  private static String jobPath(String jobId) {
    if (jobId == null || jobId.isBlank()) {
      throw new IllegalArgumentException("jobId is required");
    }
    return "/clients/synthetic-data/jobs/" + URLEncoder.encode(jobId, StandardCharsets.UTF_8).replace("+", "%20");
  }
}
