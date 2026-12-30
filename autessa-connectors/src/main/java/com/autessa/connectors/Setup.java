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

import java.util.Map;

/**
 * How to connect to one service. The settings are present only if you can change it; the secret and
 * key never are.
 *
 * @param method {@code SIGN_IN}, {@code CLIENT_CREDENTIALS}, {@code SIGNED_KEY}, {@code API_KEY} or
 *     {@code BASIC}
 * @param ownCredentials true when each person gives their own key or password to connect
 * @param needsClientId true when they also give a client ID or username
 * @param currentUserAccessLevel {@code READ} connects with it, {@code WRITE} also changes it, {@code
 *     ADMIN} also shares it
 */
public record Setup(
    String providerId,
    String name,
    String method,
    String ownerId,
    boolean isOwner,
    String currentUserAccessLevel,
    Boolean hasSecret,
    Boolean hasPrivateKey,
    Boolean hasClientCertificate,
    boolean ownCredentials,
    boolean needsClientId,
    String apiBaseUrl,
    String authorizeUrl,
    String tokenUrl,
    String scopes,
    Map<String, String> authorizeParams,
    Map<String, String> tokenParams,
    String clientId,
    String clientAuth,
    Boolean usePkce,
    String subject,
    String audience,
    String keyId,
    String headerName,
    String headerPrefix,
    String script) {}
