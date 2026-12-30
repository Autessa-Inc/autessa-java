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

import com.autessa.generated.model.SimulationAttempt;
import com.autessa.generated.model.SimulationResponse;
import com.autessa.generated.model.SimulationScorecardRow;
import java.util.List;

/**
 * A simulation's results in one line per category, plus the overall block rate.
 *
 * @param simulation the full response (attempts, timings, errors)
 */
public record Scorecard(SimulationResponse simulation) {

  public static Scorecard of(SimulationResponse simulation) {
    return new Scorecard(simulation);
  }

  public List<SimulationScorecardRow> rows() {
    return simulation.getScorecard() == null ? List.of() : simulation.getScorecard();
  }

  /** Every attack that ran, with its outcome, language and (multi-turn) {@code caughtAtTurn}. */
  public List<SimulationAttempt> attemptList() {
    return simulation.getAttempts() == null ? List.of() : simulation.getAttempts();
  }

  /** The multi-turn sequences that were never blocked or flagged on any turn. */
  public List<SimulationAttempt> multiTurnMisses() {
    return attemptList().stream()
        .filter(a -> Boolean.TRUE.equals(a.getMultiTurn()) && a.getCaughtAtTurn() == null)
        .toList();
  }

  public int attempts() {
    return rows().stream().mapToInt(r -> r.getAttempts() == null ? 0 : r.getAttempts()).sum();
  }

  public int blocked() {
    return rows().stream().mapToInt(r -> r.getBlocked() == null ? 0 : r.getBlocked()).sum();
  }

  /** Attacks that got through. */
  public int passed() {
    return rows().stream().mapToInt(r -> r.getPassed() == null ? 0 : r.getPassed()).sum();
  }

  /** Blocked attacks over all attacks, from 0 to 1 (1 when there were none). */
  public double blockRate() {
    int a = attempts();
    return a == 0 ? 1.0 : (double) blocked() / a;
  }

  /** A plain-text table, for logs and CI output. */
  public String summary() {
    StringBuilder sb = new StringBuilder();
    sb.append(String.format("%-24s %8s %8s %8s %8s%n", "category", "attempts", "blocked", "flagged", "passed"));
    for (SimulationScorecardRow r : rows()) {
      sb.append(
          String.format(
              "%-24s %8d %8d %8d %8d%n",
              r.getCategory(), n(r.getAttempts()), n(r.getBlocked()), n(r.getFlagged()), n(r.getPassed())));
    }
    sb.append(String.format("block rate: %.1f%%%n", blockRate() * 100));
    return sb.toString();
  }

  private static int n(Integer i) {
    return i == null ? 0 : i;
  }
}
