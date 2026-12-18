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

import java.util.List;

/**
 * What to do with one step of a turn. Made by {@link InspectResult#decide} and {@link Firewall#decide}.
 *
 * @param proceed use the original: send the message, run the tool, pass on its result, show the reply. For tool
 *     definitions: offer the model the tools, except {@code withheldTools}; false means offer none of them
 * @param hold wait for this before going on, or {@code null}. Set only when you said you can wait for its kind
 * @param reply show the person this instead (a stopped message or reply), or {@code null}
 * @param tombstone keep this in the history in place of the person's message, or {@code null}
 * @param toolResult give the model this as the tool's result, so the call and its result stay paired, or {@code null}
 * @param stopTurn end the turn without calling the model
 * @param withheldTools don't give the model these tools, as {@code server/name} (the name alone when it has no server)
 */
public record Decision(
    boolean proceed,
    Hold hold,
    String reply,
    String tombstone,
    String toolResult,
    boolean stopTurn,
    List<String> withheldTools) {

  /** The {@code reply} when neither the server nor the policy has one. */
  public static final String DEFAULT_SAFE_REPLY = "Sorry, I can't help with that.";

  public Decision {
    withheldTools = List.copyOf(withheldTools);
  }

  /** What a step can wait for. */
  public enum Wait {
    /** The person proves who they are; then check the step again. */
    VERIFY,
    /** An admin approves; then make the same call again in the same conversation. */
    APPROVE
  }

  /**
   * A step that waits.
   *
   * @param kind what it waits for
   * @param id the challenge id ({@code VERIFY}) or the approval id ({@code APPROVE})
   */
  public record Hold(Wait kind, String id) {}
}
