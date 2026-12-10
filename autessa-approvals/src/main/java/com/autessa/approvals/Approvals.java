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

package com.autessa.approvals;

import com.autessa.core.AutessaClient;
import com.autessa.core.Waiter;
import com.autessa.core.tools.AgentTools;
import com.autessa.generated.model.ApprovalDecision;
import com.autessa.generated.model.ApprovalDecision.DecisionEnum;
import com.autessa.generated.model.GetApprovalInput;
import com.autessa.generated.model.RequestApprovalInput;
import com.autessa.generated.model.RequestApprovalOutput;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Asks a person to approve an action, then waits for the answer.
 *
 * <pre>{@code
 * Approvals approvals = Approvals.fromEnv();
 * String id = approvals.request("Refund $120 to order 1042", "Customer was double charged", null, Duration.ofMinutes(15));
 * ApprovalDecision d = approvals.await(id);
 * if (d.getDecision() == DecisionEnum.APPROVED) { ... }
 * }</pre>
 *
 * <p>The person approves or denies in Autessa. After {@code timeout} with no answer the decision
 * is EXPIRED.
 */
public final class Approvals {

  private final AgentTools tools;
  private final AutessaClient client;

  public Approvals(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("approvals");
    this.tools = new AgentTools(this.client);
  }

  public static Approvals fromEnv() {
    return new Approvals(AutessaClient.fromEnv());
  }

  /**
   * Requests an approval and returns its id at once.
   *
   * @param approvers member emails or group names who may decide, or {@code null} for your
   *     company's default approvers
   * @param timeout how long people have to decide (whole seconds; at least one)
   */
  public String request(String title, String details, List<String> approvers, Duration timeout) {
    return request(new RequestApprovalInput().title(title).details(details).approvers(approvers).timeoutSec(seconds(timeout)));
  }

  private static int seconds(Duration timeout) {
    long s = Objects.requireNonNull(timeout, "timeout").toSeconds();
    if (s < 1) throw new IllegalArgumentException("timeout must be at least one second");
    return (int) Math.min(s, Integer.MAX_VALUE);
  }

  public String request(RequestApprovalInput input) {
    RequestApprovalOutput out = client.convert(tools.invoke("request_approval", input), RequestApprovalOutput.class);
    return out.getApprovalId();
  }

  /** The current state: PENDING, APPROVED, DENIED or EXPIRED. */
  public ApprovalDecision get(String approvalId) {
    return client.convert(
        tools.invoke("get_approval", new GetApprovalInput().approvalId(approvalId)), ApprovalDecision.class);
  }

  /** Waits for a decision, polling every 5 seconds for up to one day. */
  public ApprovalDecision await(String approvalId) {
    return await(approvalId, Duration.ofSeconds(5), Duration.ofDays(1));
  }

  /**
   * Waits until the approval is no longer PENDING.
   *
   * @throws com.autessa.core.errors.AutessaTimeoutException when {@code timeout} passes first
   */
  public ApprovalDecision await(String approvalId, Duration interval, Duration timeout) {
    return Waiter.poll(
        () -> get(approvalId),
        d -> d.getDecision() != null && d.getDecision() != DecisionEnum.PENDING,
        interval,
        timeout,
        client.sleeper(),
        "Approval " + approvalId);
  }

  /**
   * The cross-language name for {@link #await(String)}. ({@code wait} is taken by {@link
   * Object#wait()} in Java, so this overload takes the id.)
   */
  public ApprovalDecision wait(String approvalId) {
    return await(approvalId);
  }

  /** Requests an approval and waits for the decision in one call. */
  public ApprovalDecision requestAndWait(String title, String details, List<String> approvers, Duration timeout) {
    String id = request(title, details, approvers, timeout);
    return await(id, Duration.ofSeconds(5), timeout.plusSeconds(60));
  }
}
