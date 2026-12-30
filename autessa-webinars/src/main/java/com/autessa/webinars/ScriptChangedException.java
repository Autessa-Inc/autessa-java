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
package com.autessa.webinars;

import com.autessa.core.errors.AutessaException;

/**
 * 409 {@code SCRIPT_CHANGED}: someone saved the teleprompter since the version you started from. Read it again and
 * merge your change.
 */
public class ScriptChangedException extends AutessaException {

  private static final long serialVersionUID = 1L;

  ScriptChangedException(AutessaException e) {
    super(e.getStatus(), e.getCode(), e.getErrorMessage(), e.getRequestId(), e.getHint(), e.getDetails(), e);
  }
}
