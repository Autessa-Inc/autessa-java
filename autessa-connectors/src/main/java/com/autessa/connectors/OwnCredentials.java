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
import java.util.Objects;

/**
 * Your own key, password or client secret, for a setup with {@code ownCredentials}. Stored encrypted
 * and never returned.
 *
 * @param clientId your client ID or username, when the setup's {@code needsClientId} is true
 */
public record OwnCredentials(String clientId, String secret) {

  public OwnCredentials {
    Objects.requireNonNull(secret, "secret");
  }

  /** An API key, or the secret when the setup already has the client ID. */
  public static OwnCredentials of(String secret) {
    return new OwnCredentials(null, secret);
  }

  void addTo(Map<String, Object> body) {
    if (clientId != null) body.put("clientId", clientId);
    body.put("secret", secret);
  }

  /** Never shows the secret. */
  @Override
  public String toString() {
    return "OwnCredentials[clientId=" + clientId + "]";
  }
}
