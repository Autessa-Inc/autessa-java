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
 * One account of a bank connection.
 *
 * @param accountId Autessa's account id ({@code ba_...}), used by every other call
 * @param mask the last 4 digits; the full number is never here
 */
public record BankAccount(
    String accountId, String mask, String name, String officialName, String type, String subtype) {}
