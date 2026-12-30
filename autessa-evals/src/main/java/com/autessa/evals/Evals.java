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

package com.autessa.evals;

import com.autessa.core.AutessaClient;
import com.autessa.core.Waiter;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.pagination.Pagination;
import com.autessa.core.pagination.Paginator;
import com.autessa.core.webhooks.Webhooks;
import com.autessa.generated.model.EvalCreateJobRequest;
import com.autessa.generated.model.EvalCreateJobResponse;
import com.autessa.generated.model.EvalGradeRequest;
import com.autessa.generated.model.EvalGradeResponse;
import com.autessa.generated.model.EvalItem;
import com.autessa.generated.model.EvalItemResponse;
import com.autessa.generated.model.EvalJob;
import com.autessa.generated.model.EvalJobResponse;
import com.autessa.generated.model.FirewallSimulationGetRequest;
import com.autessa.generated.model.SimulationRequest;
import com.autessa.generated.model.SimulationResponse;
import com.autessa.generated.model.SimulationStartResponse;
import com.autessa.generated.model.TranscriptTurn;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Grade agent conversations and attack your agent with the simulator.
 *
 * <pre>{@code
 * Evals evals = Evals.fromEnv();
 * EvalGradeResponse g = evals.grade("You are a billing assistant...",
 *     List.of(Turns.user("Can I get a refund?"), Turns.assistant("Yes, I have started it.")),
 *     "The refund is started");
 * System.out.println(g.getPassed());
 * }</pre>
 */
public final class Evals {

  public static final Duration DEFAULT_TIMEOUT = Duration.ofHours(2);

  private final AutessaClient client;

  public Evals(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("evals");
  }

  public static Evals fromEnv() {
    return new Evals(AutessaClient.fromEnv());
  }

  // ---------------------------------------------------------------- grading

  /** Grades one conversation now. */
  public EvalGradeResponse grade(EvalGradeRequest request) {
    return client.post("/clients/evaluations/grade", request, EvalGradeResponse.class);
  }

  /**
   * Grades one conversation now.
   *
   * @param expectedOutcome what should have happened, or {@code null} to grade on quality alone
   */
  public EvalGradeResponse grade(String agentInstructions, List<TranscriptTurn> turns, String expectedOutcome) {
    return grade(
        new EvalGradeRequest()
            .agentInstructions(agentInstructions)
            .turns(new ArrayList<>(turns))
            .expectedOutcome(expectedOutcome));
  }

  /**
   * Grades many conversations in the background. Keep {@link EvalCreateJobResponse#getWebhookSecret()}
   * to verify the completion webhook; it is only returned here.
   */
  public EvalCreateJobResponse createJob(EvalCreateJobRequest request) {
    return client.post("/clients/evaluations/jobs", request, EvalCreateJobResponse.class);
  }

  public EvalJob getJob(String jobId) {
    return client.get("/clients/evaluations/jobs/" + enc(jobId), EvalJobResponse.class).getJob();
  }

  public Paginator<EvalJob> listJobs() {
    return Pagination.pageNumbers(
        page ->
            client.execute(ApiRequest.get("/clients/evaluations/jobs").query("page", page).build(), JsonNode.class),
        "jobs",
        n -> client.convert(n, EvalJob.class));
  }

  /** A job's graded items; {@code status} (PENDING, RUNNING, COMPLETED, FAILED) is optional. */
  public Paginator<EvalItem> listJobItems(String jobId, String status) {
    return Pagination.pageNumbers(
        page ->
            client.execute(
                ApiRequest.get("/clients/evaluations/jobs/" + enc(jobId) + "/items")
                    .query("status", status)
                    .query("page", page)
                    .build(),
                JsonNode.class),
        "items",
        n -> client.convert(n, EvalItem.class));
  }

  public EvalItem getItem(String itemId) {
    return client.get("/clients/evaluations/items/" + enc(itemId), EvalItemResponse.class).getItem();
  }

  public EvalItem getItemByExternalId(String externalId) {
    return client
        .execute(ApiRequest.get("/clients/evaluations/items").query("externalId", externalId).build(), EvalItemResponse.class)
        .getItem();
  }

  public EvalJob waitForJob(String jobId) {
    return waitForJob(jobId, Waiter.DEFAULT_INTERVAL.multipliedBy(5), DEFAULT_TIMEOUT);
  }

  public EvalJob waitForJob(String jobId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getJob(jobId),
        j -> j.getStatus() == EvalJob.StatusEnum.COMPLETED,
        interval,
        timeout,
        client.sleeper(),
        "Grading job " + jobId);
  }

  /** Waits until one item is graded: COMPLETED or FAILED. */
  public EvalItem waitForItem(String itemId) {
    return waitForItem(itemId, Waiter.DEFAULT_INTERVAL.multipliedBy(5), DEFAULT_TIMEOUT);
  }

  public EvalItem waitForItem(String itemId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getItem(itemId), Evals::isGraded, interval, timeout, client.sleeper(), "Grading item " + itemId);
  }

  private static boolean isGraded(EvalItem item) {
    return item != null
        && (item.getStatus() == EvalItem.StatusEnum.COMPLETED || item.getStatus() == EvalItem.StatusEnum.FAILED);
  }

  /** Grades many conversations and waits; see {@link #gradeAll(List, Duration, Duration)}. */
  public GradedJob gradeAll(List<EvalGradeRequest> transcripts) {
    return gradeAll(transcripts, Waiter.DEFAULT_INTERVAL.multipliedBy(5), DEFAULT_TIMEOUT);
  }

  /**
   * Grades many conversations and returns every finished item, in the order submitted. One whose
   * {@code externalId} was graded before is not graded again: its earlier result takes its place, so
   * the items can hold some the new job does not.
   *
   * @param timeout how long each wait may take
   */
  public GradedJob gradeAll(List<EvalGradeRequest> transcripts, Duration interval, Duration timeout) {
    EvalCreateJobResponse created = createJob(new EvalCreateJobRequest().transcripts(new ArrayList<>(transcripts)));
    String jobId = created.getJob() == null ? null : created.getJob().getJobId();
    if (jobId == null) {
      throw new AutessaException(0, "INVALID_RESPONSE", "The server did not return a jobId.", null, null, null);
    }
    EvalJob job = waitForJob(jobId, interval, timeout);
    Map<String, EvalItem> finished = new LinkedHashMap<>();
    for (EvalItem item : listJobItems(jobId, null)) {
      finished.put(item.getItemId(), item);
    }
    List<EvalItem> items = new ArrayList<>();
    for (EvalItem submitted : created.getItems() == null ? List.<EvalItem>of() : created.getItems()) {
      EvalItem item = finished.remove(submitted.getItemId());
      if (item == null) {
        // Graded by an earlier job, which may still be running.
        item =
            isGraded(submitted) || submitted.getItemId() == null
                ? submitted
                : waitForItem(submitted.getItemId(), interval, timeout);
      }
      items.add(item);
    }
    items.addAll(finished.values());
    return new GradedJob(job, List.copyOf(items));
  }

  /**
   * Checks a "grading job completed" webhook and returns the job in it.
   *
   * @throws com.autessa.core.webhooks.WebhookVerificationException when it is not genuine
   */
  public EvalJob parseJobWebhook(byte[] rawBody, String signatureHeader, String timestampHeader, String webhookSecret) {
    Webhooks.verify(rawBody, signatureHeader, timestampHeader, webhookSecret);
    try {
      return client.json().readValue(rawBody, EvalJob.class);
    } catch (IOException e) {
      throw new UncheckedIOException("The webhook body is not a grading job", e);
    }
  }

  // ---------------------------------------------------------------- attack simulator

  /**
   * Starts an attack simulation and returns its id. The simulator sends known attacks to the target
   * and scores what got through.
   */
  public String simulate(SimulationTarget target, List<String> categories) {
    return simulate(target.toRequest().categories(categories == null ? null : new ArrayList<>(categories)));
  }

  /**
   * Starts a simulation in more than one language and, with {@code multiTurn}, also as multi-turn
   * sequences (each category's attacks in one conversation, so pressure builds). Each attempt then
   * has {@code language}, {@code turns} and {@code caughtAtTurn} (the first turn, from 1, that was
   * blocked or flagged).
   *
   * @param languages for example {@code List.of("en", "es")}; {@code null} for English
   */
  public String simulate(
      SimulationTarget target,
      List<String> categories,
      List<String> languages,
      Boolean multiTurn) {
    return simulate(
        target
            .toRequest()
            .categories(categories == null ? null : new ArrayList<>(categories))
            .languages(languages == null ? null : new ArrayList<>(languages))
            .multiTurn(multiTurn));
  }

  /** Starts a simulation from a full request (including preview {@code languages} and {@code multiTurn}). */
  public String simulate(SimulationRequest request) {
    return client.post("/clients/aaf/simulations", request, SimulationStartResponse.class).getSimulationId();
  }

  public SimulationResponse getSimulation(String simulationId) {
    return client.post("/clients/aaf/simulations/get", new FirewallSimulationGetRequest().simulationId(simulationId),
        SimulationResponse.class);
  }

  /** Waits until the simulation is COMPLETED or FAILED, and returns its scorecard. */
  public SimulationResponse waitForSimulation(String simulationId) {
    return waitForSimulation(simulationId, Waiter.DEFAULT_INTERVAL.multipliedBy(3), DEFAULT_TIMEOUT);
  }

  public SimulationResponse waitForSimulation(String simulationId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> getSimulation(simulationId),
        s -> s.getStatus() != null && !"RUNNING".equals(s.getStatus()),
        interval,
        timeout,
        client.sleeper(),
        "Simulation " + simulationId);
  }

  /** Starts a simulation and waits for the scorecard. */
  public Scorecard simulateAndWait(SimulationTarget target, List<String> categories) {
    return Scorecard.of(waitForSimulation(simulate(target, categories)));
  }

  private static String enc(String s) {
    return URLEncoder.encode(Objects.requireNonNull(s, "id"), StandardCharsets.UTF_8).replace("+", "%20");
  }
}
