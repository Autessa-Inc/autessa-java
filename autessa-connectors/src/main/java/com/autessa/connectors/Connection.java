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
package com.autessa.connectors;

/**
 * A connection made with a {@link Setup}.
 *
 * @param providerId the setup it was made with, or {@code null} when that was deleted
 * @param ownCredentials true when it uses its owner's own key or password
 * @param needsReconnect true when its owner has to connect it again; {@code needsReconnectReason}
 *     says why
 * @param sharingLevel {@code PRIVATE}, {@code SPECIFIC_MEMBER} or {@code COMPANY}
 */
public record Connection(
    String connectorId,
    String connectorName,
    String providerId,
    String providerName,
    String method,
    String apiBaseUrl,
    boolean ownCredentials,
    String scopes,
    String ownerId,
    boolean isActive,
    boolean needsReconnect,
    String needsReconnectReason,
    String sharingLevel,
    String currentUserAccessLevel) {}
