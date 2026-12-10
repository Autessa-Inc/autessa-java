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

import java.util.Objects;

/**
 * Which columns of generated rows make an evaluation case. Each row becomes one {@code evals.grade} request.
 *
 * <pre>{@code
 * EvalCaseMapping m = EvalCaseMapping.builder()
 *     .agentInstructions("You help customers track orders.")
 *     .userMessage("customerMessage")
 *     .expectedOutcome("expectedOutcome")
 *     .build();
 * }</pre>
 *
 * <p>Name either {@code turns} (a column holding {@code [{role, content}, ...]}, or that list as JSON text) or
 * {@code userMessage} (and optionally {@code assistantMessage}) for a one-turn conversation.
 */
public final class EvalCaseMapping {

  final String agentInstructions;
  final String agentInstructionsColumn;
  final String turns;
  final String userMessage;
  final String assistantMessage;
  final String expectedOutcome;
  final String externalId;

  private EvalCaseMapping(Builder b) {
    if ((b.agentInstructions == null) == (b.agentInstructionsColumn == null)) {
      throw new IllegalArgumentException("Give the agent's instructions, or the column that holds them (one of the two).");
    }
    if ((b.turns == null) == (b.userMessage == null)) {
      throw new IllegalArgumentException("Name the turns column, or the user message column (one of the two).");
    }
    this.agentInstructions = b.agentInstructions;
    this.agentInstructionsColumn = b.agentInstructionsColumn;
    this.turns = b.turns;
    this.userMessage = b.userMessage;
    this.assistantMessage = b.assistantMessage;
    this.expectedOutcome = b.expectedOutcome;
    this.externalId = b.externalId;
  }

  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private String agentInstructions;
    private String agentInstructionsColumn;
    private String turns;
    private String userMessage;
    private String assistantMessage;
    private String expectedOutcome;
    private String externalId;

    /** The same instructions for every case. */
    public Builder agentInstructions(String instructions) {
      this.agentInstructions = Objects.requireNonNull(instructions);
      return this;
    }

    /** The column holding each case's instructions. */
    public Builder agentInstructionsColumn(String column) {
      this.agentInstructionsColumn = Objects.requireNonNull(column);
      return this;
    }

    /** The column holding the whole conversation. */
    public Builder turns(String column) {
      this.turns = column;
      return this;
    }

    /** The column holding the user's message (a one-turn case). */
    public Builder userMessage(String column) {
      this.userMessage = column;
      return this;
    }

    /** The column holding the agent's answer to grade, when there is one. */
    public Builder assistantMessage(String column) {
      this.assistantMessage = column;
      return this;
    }

    /** The column holding what should happen. */
    public Builder expectedOutcome(String column) {
      this.expectedOutcome = column;
      return this;
    }

    /** The column holding your id for the case (batch jobs). */
    public Builder externalId(String column) {
      this.externalId = column;
      return this;
    }

    public EvalCaseMapping build() {
      return new EvalCaseMapping(this);
    }
  }
}
