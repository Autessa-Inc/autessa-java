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
package com.autessa.bank;

/** The codes a bank or payments refusal carries, as {@code AutessaException.getCode()}. */
public final class BankErrorCodes {

  public static final String NOT_ENABLED = "NOT_ENABLED";
  public static final String NOT_ALLOWED = "NOT_ALLOWED";
  /** Missing, or not shared with this caller. Ask its owner to share it. */
  public static final String CONNECTOR_NOT_FOUND = "CONNECTOR_NOT_FOUND";
  /** The owner reconnects it on the Connectors tab. */
  public static final String NEEDS_RECONNECT = "NEEDS_RECONNECT";
  public static final String PENDING_EXPIRATION = "PENDING_EXPIRATION";
  public static final String NOT_READY = "NOT_READY";
  /** Start the transaction sync again without a cursor. */
  public static final String CURSOR_RESET = "CURSOR_RESET";
  public static final String RATE_LIMITED = "RATE_LIMITED";
  public static final String UNAVAILABLE = "UNAVAILABLE";
  public static final String TRANSFER_NOT_ENABLED = "TRANSFER_NOT_ENABLED";
  public static final String DECLINED = "DECLINED";
  public static final String BAD_INPUT = "BAD_INPUT";
  public static final String BANK_ERROR = "BANK_ERROR";
  public static final String NOT_FOUND = "NOT_FOUND";

  private BankErrorCodes() {}
}
