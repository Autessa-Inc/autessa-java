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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What to compare with an account's owner. Set at least one field.
 *
 * <pre>{@code
 * IdentityMatchQuery q = IdentityMatchQuery.forAccount("ba_1").legalName("Acme LLC");
 * }</pre>
 */
public final class IdentityMatchQuery {

  private final Map<String, Object> fields = new LinkedHashMap<>();

  private IdentityMatchQuery(String accountId) {
    fields.put("accountId", accountId);
  }

  public static IdentityMatchQuery forAccount(String accountId) {
    if (accountId == null || accountId.isBlank()) throw new IllegalArgumentException("accountId is required");
    return new IdentityMatchQuery(accountId);
  }

  public IdentityMatchQuery legalName(String legalName) {
    return set("legalName", legalName);
  }

  public IdentityMatchQuery email(String email) {
    return set("email", email);
  }

  public IdentityMatchQuery phone(String phone) {
    return set("phone", phone);
  }

  public IdentityMatchQuery address(Map<String, String> address) {
    return set("address", address == null ? null : Map.copyOf(address));
  }

  private IdentityMatchQuery set(String field, Object value) {
    if (value == null) {
      fields.remove(field);
    } else {
      fields.put(field, value);
    }
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(fields);
  }
}
