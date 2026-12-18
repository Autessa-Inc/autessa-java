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

import java.util.List;

/**
 * A bank connection the caller may use.
 *
 * @param connectorId the id to pass to the other calls
 * @param status HEALTHY, NEEDS_REAUTH, PENDING_EXPIRATION, ERROR or REVOKED
 * @param ownerId the person who connected it
 * @param sharingLevel PRIVATE, SPECIFIC_MEMBER or COMPANY, as for any connector
 */
public record BankConnection(
    String connectorId,
    String name,
    String institutionName,
    String status,
    String lastErrorCode,
    String linkedAt,
    String lastSyncAt,
    List<BankAccount> accounts,
    String ownerId,
    String sharingLevel) {

  public BankConnection {
    accounts = accounts == null ? List.of() : List.copyOf(accounts);
  }
}
