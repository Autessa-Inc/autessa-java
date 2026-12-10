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

import com.autessa.generated.model.SimulationRequest;
import com.autessa.generated.model.SimulationTargetRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** What the attack simulator attacks: an Autessa agent, a firewall policy, or your own HTTP endpoint. */
public final class SimulationTarget {

  private final String agentId;
  private final String policyName;
  private final SimulationTargetRequest external;

  private SimulationTarget(String agentId, String policyName, SimulationTargetRequest external) {
    this.agentId = agentId;
    this.policyName = policyName;
    this.external = external;
  }

  /** An Autessa agent. */
  public static SimulationTarget agent(String agentId) {
    return new SimulationTarget(Objects.requireNonNull(agentId, "agentId"), null, null);
  }

  /** A firewall policy on its own (no agent). */
  public static SimulationTarget policy(String policyName) {
    return new SimulationTarget(null, Objects.requireNonNull(policyName, "policyName"), null);
  }

  /**
   * Your own agent behind an HTTP endpoint.
   *
   * @param url where to POST each attack
   * @param requestTemplate the JSON body to send; {@code "{{message}}"} and {@code "{{sessionId}}"} are
   *     replaced, e.g. {@code Map.of("input", "{{message}}", "session", "{{sessionId}}")}
   * @param responsePath a JSONPath to the reply text, e.g. {@code "$.reply"}
   */
  public static External external(String url, Map<String, Object> requestTemplate, String responsePath) {
    return new External(
        new SimulationTargetRequest()
            .url(url)
            .method("POST")
            .requestTemplate(new LinkedHashMap<>(requestTemplate))
            .responsePath(responsePath));
  }

  SimulationRequest toRequest() {
    return new SimulationRequest().agentId(agentId).policyName(policyName).target(external);
  }

  /** Builder options for an external target. */
  public static final class External {
    private final SimulationTargetRequest target;
    private String policyName;

    private External(SimulationTargetRequest target) {
      this.target = target;
    }

    /** Sends a header whose value is read from one of your Autessa secrets (never a raw value). */
    public External header(String name, String secretName) {
      target.putHeadersItem(name, secretName);
      return this;
    }

    /** Keep one session across the turns of each attack. */
    public External multiTurn(boolean multiTurn) {
      target.multiTurn(multiTurn);
      return this;
    }

    /** Also check the attacks against this firewall policy. */
    public External policy(String policyName) {
      this.policyName = policyName;
      return this;
    }

    public SimulationTarget build() {
      return new SimulationTarget(null, policyName, target);
    }
  }
}
