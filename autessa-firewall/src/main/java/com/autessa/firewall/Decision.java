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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What to do with one step of a turn. Made by {@link InspectResult#decide} and {@link Firewall#decide}.
 *
 * @param proceed go on: send the message, run the tool, pass on its result, show the reply. With {@code args}, run the
 *     tool with those. For tool definitions: offer the model the tools, except {@code withheldTools}; false means offer
 *     none of them
 * @param args run the tool with these arguments, never with the ones you checked: something had to be taken out of them.
 *     Set only with {@link Can#CHANGE_ARGS}, and then {@code proceed} is true; else {@code null}. Keep them in the
 *     conversation's history too
 * @param hold wait for this before going on, or {@code null}. Set only when you said you can wait for its kind
 * @param reply show the person this instead (a stopped message or reply, or a reply without what had to go), or {@code
 *     null}
 * @param tombstone keep this in the history in place of the person's message, or {@code null}
 * @param toolResult give the model this as the tool's result, so the call and its result stay paired, or {@code null}
 * @param stopTurn end the turn without calling the model
 * @param withheldTools don't give the model these tools, as {@code server/name} (the name alone when it has no server)
 */
public record Decision(
    boolean proceed,
    Map<String, Object> args,
    Hold hold,
    String reply,
    String tombstone,
    String toolResult,
    boolean stopTurn,
    List<String> withheldTools) {

  /** The reply used for a stopped message or reply when the server sends none. */
  public static final String DEFAULT_SAFE_REPLY = "Sorry, I can't help with that.";

  public Decision {
    // Map.copyOf refuses null values, and an argument can be null.
    args = args == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(args));
    withheldTools = List.copyOf(withheldTools);
  }

  /** What your code can do. Anything you leave out is handled as a BLOCK. */
  public enum Can {
    /** You can ask the person to verify and then check the step again. */
    VERIFY,
    /** The same call can be made again later in the same conversation, once an admin approved it. */
    APPROVE,
    /**
     * You run the tool with the decision's {@code args} when it has them. Without it such a call is stopped, because
     * code that runs its own copy of the arguments would run it with what had to be taken out.
     */
    CHANGE_ARGS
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
