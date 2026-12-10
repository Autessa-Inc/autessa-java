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

import com.autessa.generated.model.FirewallChallengeVerifyResponse;

/**
 * What {@link Firewall#handleChallenge} returns: the API's {@link FirewallChallengeVerifyResponse} (so {@code
 * getStatus()}, {@code getAttemptsLeft()} and {@code getDuress()} are all there), plus {@link #passed()}.
 *
 * <p>{@code getDuress()} is true when the person gave the duress word. {@link #passed()} is true too, so show
 * the person a normal pass (they, and anyone watching, can't tell), but don't run the step the challenge guarded
 * and don't run the check again: at a tool call, give the model "That isn't available right now." as the tool's
 * result instead of running it, and keep refusing that step for the rest of the session, as an Autessa agent
 * does. It is for you only, never tell the person. The firewall has already alerted your team.
 */
public class ChallengeResult extends FirewallChallengeVerifyResponse {

  /**
   * True when the answer was accepted: status {@code PASSED}, a duress answer included. Run the original request
   * again, unless {@code getDuress()} is true (then don't run it; see above).
   */
  public boolean passed() {
    return getStatus() == StatusEnum.PASSED;
  }

  /** True when verification is paused for this conversation after too many wrong answers. */
  public boolean locked() {
    return getStatus() == StatusEnum.LOCKED;
  }
}
