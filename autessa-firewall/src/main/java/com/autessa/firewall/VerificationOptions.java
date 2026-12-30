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
package com.autessa.firewall;

/** Options for a step that may wait for the person to verify: see {@link Firewall#checkWithVerification}. */
public final class VerificationOptions {

  AskToVerify ask;
  boolean canChangeArgs;
  String conversationId;
  String subjectId;
  String toolName;
  boolean voice;

  /**
   * Asks the person. Without it a step that waits for them is stopped, and the model reads that they have to verify
   * first.
   */
  public VerificationOptions ask(AskToVerify ask) {
    this.ask = ask;
    return this;
  }

  /** You run the tool with the decision's {@code args} when it has them. */
  public VerificationOptions canChangeArgs(boolean canChangeArgs) {
    this.canChangeArgs = canChangeArgs;
    return this;
  }

  /** Your conversation id. Two steps of one conversation then never ask at the same time. */
  public VerificationOptions conversationId(String conversationId) {
    this.conversationId = conversationId;
    return this;
  }

  /** The person in it. */
  public VerificationOptions subjectId(String subjectId) {
    this.subjectId = subjectId;
    return this;
  }

  /** For the question: the tool that waits. */
  public VerificationOptions toolName(String toolName) {
    this.toolName = toolName;
    return this;
  }

  /** The person speaks their answers. */
  public VerificationOptions voice(boolean voice) {
    this.voice = voice;
    return this;
  }
}
