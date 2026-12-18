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

/**
 * One bank transaction.
 *
 * @param amountCents positive is money out of the account
 * @param date {@code YYYY-MM-DD}
 * @param category the provider's primary category, e.g. {@code FOOD_AND_DRINK}
 * @param originalDescription the bank's raw description, or null
 * @param accountOwner owner of the account the transaction is on, or null
 * @param counterparty name of the first counterparty (merchant, payer or payee), or null
 */
public record BankTransaction(
    String transactionId,
    String accountId,
    long amountCents,
    String currency,
    String date,
    String authorizedDate,
    String name,
    String merchantName,
    boolean pending,
    String category,
    String originalDescription,
    String accountOwner,
    String counterparty) {}
