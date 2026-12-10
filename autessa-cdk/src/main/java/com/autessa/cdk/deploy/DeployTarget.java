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

package com.autessa.cdk.deploy;

import java.util.Map;

/**
 * One tenant to deploy to.
 *
 * @param stage the stage (or fanout) name
 * @param tenant the tenant's company id, as written in the stages file (the deploy key decides the tenant; {@link StagesConfig#resolve} refuses a placeholder)
 * @param deployKeyEnv the environment variable the key came from
 * @param deployKey the deploy key itself (never printed)
 * @param variables this stage's variable values
 * @param permissionsDrift {@code report} or {@code reset}
 * @param allowPhonePurchase the stage's {@code allowPhonePurchase}: whether the server may buy a phone number
 *     (deploy still needs {@code allowPurchase} as well)
 */
public record DeployTarget(
    String stage,
    String tenant,
    String deployKeyEnv,
    String deployKey,
    Map<String, Object> variables,
    String permissionsDrift,
    boolean allowPhonePurchase) {

  public DeployTarget {
    variables = variables == null ? Map.of() : Map.copyOf(variables);
  }

  /** A target whose stage does not allow buying phone numbers. */
  public DeployTarget(
      String stage,
      String tenant,
      String deployKeyEnv,
      String deployKey,
      Map<String, Object> variables,
      String permissionsDrift) {
    this(stage, tenant, deployKeyEnv, deployKey, variables, permissionsDrift, false);
  }

  /** How this target is named in output: {@code dev} or {@code customers (tenant)}. */
  public String label() {
    return tenant == null ? stage : stage + " (" + tenant + ")";
  }

  @Override
  public String toString() {
    return "DeployTarget[" + label() + ", key from " + deployKeyEnv + "]";
  }
}
