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

import java.util.LinkedHashMap;
import java.util.Map;

/** What a setup is made of. Which settings matter depends on the method. */
public final class SetupInput {

  private final Map<String, Object> body = new LinkedHashMap<>();

  private SetupInput() {}

  /**
   * @param name what to call it, usually the service
   * @param method {@code SIGN_IN}, {@code CLIENT_CREDENTIALS}, {@code SIGNED_KEY}, {@code API_KEY} or
   *     {@code BASIC}. Fixed once created
   */
  public static SetupInput of(String name, String method) {
    if (name == null || name.isBlank()) throw new IllegalArgumentException("name is required");
    if (method == null || method.isBlank()) throw new IllegalArgumentException("method is required");
    return new SetupInput().set("name", name).set("method", method);
  }

  /** Where the API is, starting with {@code https://}. Request paths are relative to it. */
  public SetupInput apiBaseUrl(String apiBaseUrl) {
    return set("apiBaseUrl", apiBaseUrl);
  }

  /** {@code SIGN_IN}: the address people sign in at. */
  public SetupInput authorizeUrl(String authorizeUrl) {
    return set("authorizeUrl", authorizeUrl);
  }

  /** Where tokens come from. Optional when the script defines {@code getToken}. */
  public SetupInput tokenUrl(String tokenUrl) {
    return set("tokenUrl", tokenUrl);
  }

  /** Separated by spaces. */
  public SetupInput scopes(String scopes) {
    return set("scopes", scopes);
  }

  /** Extra parameters for the sign-in address. */
  public SetupInput authorizeParams(Map<String, String> authorizeParams) {
    return set("authorizeParams", authorizeParams);
  }

  /** Extra fields for the token request. */
  public SetupInput tokenParams(Map<String, String> tokenParams) {
    return set("tokenParams", tokenParams);
  }

  /** The client ID, the signed key's issuer, or the username. */
  public SetupInput clientId(String clientId) {
    return set("clientId", clientId);
  }

  /** How the client ID and secret are sent: {@code BASIC} (in a header, the default), {@code BODY} or {@code SIGNED_KEY}. */
  public SetupInput clientAuth(String clientAuth) {
    return set("clientAuth", clientAuth);
  }

  /** {@code SIGN_IN}: on by default. */
  public SetupInput usePkce(boolean usePkce) {
    return set("usePkce", usePkce);
  }

  /** {@code SIGNED_KEY}: the subject, when it is not the client ID. */
  public SetupInput subject(String subject) {
    return set("subject", subject);
  }

  /** {@code SIGNED_KEY}: the audience, when it is not the token address. */
  public SetupInput audience(String audience) {
    return set("audience", audience);
  }

  /** {@code SIGNED_KEY}: the key's ID at the service. */
  public SetupInput keyId(String keyId) {
    return set("keyId", keyId);
  }

  /** The header the credential goes in (default {@code Authorization}). */
  public SetupInput headerName(String headerName) {
    return set("headerName", headerName);
  }

  /** What comes before the credential in the header (default {@code "Bearer "} for {@code Authorization}). */
  public SetupInput headerPrefix(String headerPrefix) {
    return set("headerPrefix", headerPrefix);
  }

  /** The client secret, API key or password. Stored encrypted and never returned. */
  public SetupInput secret(String secret) {
    return set("secret", secret);
  }

  /** PEM, or a Google service account key file. Stored encrypted and never returned. */
  public SetupInput privateKey(String privateKey) {
    return set("privateKey", privateKey);
  }

  /**
   * {@code API_KEY}, {@code BASIC} and {@code CLIENT_CREDENTIALS}: each person gives their own when they
   * connect, so the setup holds none.
   */
  public SetupInput ownCredentials(boolean ownCredentials) {
    return set("ownCredentials", ownCredentials);
  }

  /**
   * For a service that asks for a certificate (mutual TLS): PEM with the certificate and its private
   * key. Stored encrypted and never returned.
   */
  public SetupInput clientCertificate(String clientCertificate) {
    return set("clientCertificate", clientCertificate);
  }

  /** On update: removes the saved certificate. */
  public SetupInput removeClientCertificate(boolean remove) {
    return set("removeClientCertificate", remove);
  }

  /** Custom logic: JavaScript that defines any of {@code signInUrl}, {@code getToken} and {@code prepareRequest}. */
  public SetupInput script(String script) {
    return set("script", script);
  }

  private SetupInput set(String key, Object value) {
    if (value == null) body.remove(key);
    else body.put(key, value);
    return this;
  }

  Map<String, Object> toBody() {
    return new LinkedHashMap<>(body);
  }
}
