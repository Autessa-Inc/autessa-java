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

package com.autessa.core.errors;

import java.util.Map;

/**
 * 402: the account is out of credit. The code is the server's (for example {@code OVER_BUDGET}), else
 * {@code BUDGET_EXCEEDED}. A 402 is never retried; add credit to the account, then try again.
 */
public class BudgetExceededException extends AutessaException {

  private static final long serialVersionUID = 1L;

  /** The code used when the server sent none. */
  public static final String DEFAULT_CODE = "BUDGET_EXCEEDED";

  /** The plain-language next step every 402 carries (unless the server sent its own hint). */
  public static final String HINT = "This account is out of credit. Add credit to the account, then try again.";

  public BudgetExceededException(
      int status, String code, String message, String requestId, String hint, Map<String, Object> details) {
    super(status, code, message, requestId, hint, details);
  }
}
