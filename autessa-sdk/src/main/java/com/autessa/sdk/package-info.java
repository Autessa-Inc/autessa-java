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

/**
 * Autessa SDK: every Autessa feature in one dependency. It has no classes of its own; it brings in
 * {@code autessa-core} and each feature library, whose classes you use directly:
 *
 * <ul>
 *   <li>{@code com.autessa.firewall.Firewall} (AI Application Firewall)
 *   <li>{@code com.autessa.redact.Redact} (SecurePass redaction)
 *   <li>{@code com.autessa.rag.Rag}, {@code com.autessa.messaging.Messaging}, {@code com.autessa.phone.Phone}
 *   <li>{@code com.autessa.webinars.Webinars}, {@code com.autessa.webinars.Embed} (webinars and the embed)
 *   <li>{@code com.autessa.evals.Evals}, {@code com.autessa.approvals.Approvals}, {@code com.autessa.agents.Agents}
 *   <li>{@code com.autessa.bank.Bank}, {@code com.autessa.bank.Payments} (bank accounts and transfers)
 *   <li>{@code com.autessa.connectors.Connectors} (any service with an API)
 *   <li>{@code com.autessa.cards.AutessaCards} (Agent Cards)
 *   <li>{@code com.autessa.synth.Synth} (synthetic data)
 * </ul>
 *
 * <p>Each feature library can also be added on its own.
 */
package com.autessa.sdk;
