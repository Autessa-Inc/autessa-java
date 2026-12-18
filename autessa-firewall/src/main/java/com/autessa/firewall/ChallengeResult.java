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
 * What {@link Firewall#handleChallenge} returns: the API's {@link FirewallChallengeVerifyResponse} ({@code
 * getStatus()}, {@code getAttemptsLeft()}), plus {@link #passed()} and {@link #locked()}.
 */
public class ChallengeResult extends FirewallChallengeVerifyResponse {

  /**
   * True when the answer was accepted. Then run the original check again and do what its new verdict says; don't run
   * the step on this alone.
   */
  public boolean passed() {
    return getStatus() == StatusEnum.PASSED;
  }

  /** True when verification is paused for this conversation after too many wrong answers. */
  public boolean locked() {
    return getStatus() == StatusEnum.LOCKED;
  }
}
