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
 * Timed out: a request got no response within its timeout (code {@code TIMEOUT}), or a {@code
 * waitFor...} call gave up before the job finished (code {@code WAIT_TIMEOUT}; the job keeps running on
 * the server). The cross-language name is {@code TimeoutError}.
 */
public class AutessaTimeoutException extends AutessaException {

  private static final long serialVersionUID = 1L;

  public AutessaTimeoutException(String message, Map<String, Object> details) {
    super(0, "WAIT_TIMEOUT", message, null, "Wait longer, or poll again later with the same id.", details);
  }

  /** A request that got no response in time. */
  public AutessaTimeoutException(String message, Throwable cause) {
    super(0, "TIMEOUT", message, null, "Retry, or raise the timeout for long calls (long operations are jobs you poll).",
        null, cause);
  }
}
