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

/** 401: the key is missing or invalid, or (on table, drive and agent calls) is not allowed this resource. */
public class AuthException extends AutessaException {

  private static final long serialVersionUID = 1L;

  public AuthException(int status, String code, String message, String requestId, String hint, Map<String, Object> details) {
    super(status, code, message, requestId, hint, details);
  }
}
