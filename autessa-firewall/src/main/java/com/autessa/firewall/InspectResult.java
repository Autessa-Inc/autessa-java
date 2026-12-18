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

import com.autessa.generated.model.InspectResponse;
import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * The firewall's verdict on one check: what every {@code check*} call and {@link Firewall#inspect} return.
 * It is the API's {@link InspectResponse} (so every field is there: {@code getAction()}, {@code
 * getEnforced()}, {@code getFindings()}, {@code getSafeReply()}, ...), plus {@link #decide} and {@link #stops()}.
 *
 * <pre>{@code
 * Decision d = firewall.checkInput("support-chat-42", text).decide();
 * if (!d.proceed()) { ... reply with d.reply(), without calling the model ... }
 * }</pre>
 */
public class InspectResult extends InspectResponse {

  /** The phase this was checked at, set by {@link Firewall#inspect}; not part of the response. */
  @JsonIgnore private transient String checkedPhase;

  /**
   * What to do with this step: see {@link Firewall#decide}.
   *
   * @param canWaitFor what you can wait for before checking the step again. A hold you can't wait for is a BLOCK
   */
  public Decision decide(Decision.Wait... canWaitFor) {
    return Firewall.decide(this, null, canWaitFor);
  }

  /** True when the step must not go ahead as it is: see {@link Firewall#stops(InspectResponse)}. */
  public boolean stops() {
    return Firewall.stops(this);
  }

  /** The phase this was checked at ({@code TOOL_CALL}, ...), or {@code null} when it didn't come from {@link Firewall}. */
  @JsonIgnore
  public String checkedPhase() {
    return checkedPhase;
  }

  void checkedAt(String phase) {
    this.checkedPhase = phase;
  }
}
