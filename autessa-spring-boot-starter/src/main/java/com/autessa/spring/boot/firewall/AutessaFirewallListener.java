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

package com.autessa.spring.boot.firewall;

import com.autessa.generated.model.InspectResponse;

/**
 * Optional: get every firewall verdict the advisor sees. Declare a bean to log or count them.
 */
@FunctionalInterface
public interface AutessaFirewallListener {

  /**
   * @param phase USER_INPUT, TOOL_DEFINITIONS, TOOL_CALL, TOOL_RESULT or FINAL_RESPONSE
   * @param sessionId the conversation the advisor used
   */
  void onVerdict(String phase, String sessionId, InspectResponse verdict);

  /** Somebody was asked to verify, or has to and can't. It never has their answer. */
  default void onVerification(FirewallVerification verification) {}
}
