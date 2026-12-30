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

import com.autessa.core.AutessaClient;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.RequestOptions;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Connects any service that has an API, and calls it with the credential handled for you.
 *
 * <pre>{@code
 * Connectors connectors = Connectors.fromEnv();
 * Connection c = connectors.list().get(0);
 * ServiceResponse res = connectors.request(c.connectorId(), ServiceRequest.get("/v2/devices"));
 * }</pre>
 *
 * <p>A {@link Setup} says how to connect to one service, and can carry custom logic for a service with
 * a twist. A {@link Connection} is made with a setup. Both are private to you until you share them.
 * Autessa keeps the credential, renews it, and adds it to each request.
 */
public final class Connectors {

  private static final String ROOT = "/autessa_poweruser/connectors/";
  private static final String TYPE = "CUSTOM_API";

  private final AutessaClient client;
  private final ObjectMapper asIs;
  private final Setups setups = new Setups();

  public Connectors(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("connectors");
    // Keeps nulls, which a service may need to clear a field; the client's own JSON leaves them out.
    this.asIs = this.client.json().copy().setDefaultPropertyInclusion(JsonInclude.Include.ALWAYS);
  }

  public static Connectors fromEnv() {
    return new Connectors(AutessaClient.fromEnv());
  }

  /** How to connect to each service. */
  public Setups setups() {
    return setups;
  }

  /** The connections you can use. */
  public List<Connection> list() {
    return listOf(post("all", Map.of("connectorType", TYPE)), "connectors", Connection.class);
  }

  public Connection get(String connectorId) {
    return field(post("get", typed(connectorId)), "connector", Connection.class);
  }

  /** Connects with a setup, naming the connection after it. See {@link #connect(String, String)}. */
  public ConnectResult connect(String providerId) {
    return connect(providerId, null);
  }

  /**
   * Connects with a setup. A {@code SIGN_IN} setup gives an address to open in a browser; every other
   * method connects now.
   */
  public ConnectResult connect(String providerId, String name) {
    return connect(providerId, name, null);
  }

  /** Connects with your own key or password, for a setup with {@code ownCredentials}. */
  public ConnectResult connect(String providerId, String name, OwnCredentials own) {
    Map<String, Object> body = body("providerId", providerId);
    if (name != null) body.put("connectorName", name);
    if (own != null) own.addTo(body);
    return client.convert(once("custom-api/connect", body, null), ConnectResult.class);
  }

  /** Connects again, keeping the connection's ID and sharing. Only its owner can. */
  public ConnectResult reconnect(String connectorId) {
    return reconnect(connectorId, null);
  }

  /** Connects again with your own new key or password, for a setup with {@code ownCredentials}. */
  public ConnectResult reconnect(String connectorId, OwnCredentials own) {
    Map<String, Object> body = body("connectorId", connectorId);
    if (own != null) own.addTo(body);
    return client.convert(once("custom-api/reconnect", body, null), ConnectResult.class);
  }

  public Connection rename(String connectorId, String name) {
    return update(connectorId, "connectorName", Objects.requireNonNull(name, "name"));
  }

  /** Turns a connection on or off. */
  public Connection setActive(String connectorId, boolean active) {
    return update(connectorId, "isActive", active);
  }

  private Connection update(String connectorId, String key, Object value) {
    Map<String, Object> body = body("connectorId", connectorId);
    body.put(key, value);
    return field(post("custom-api/update", body), "connector", Connection.class);
  }

  public void delete(String connectorId) {
    post("delete", typed(connectorId));
  }

  /**
   * Calls the service through a connection. Autessa adds the credential, renews it when needed, and
   * applies the setup's custom logic. The answer has the service's own status; only a failure to reach
   * it throws.
   */
  public ServiceResponse request(String connectorId, ServiceRequest request) {
    Objects.requireNonNull(request, "request");
    Map<String, Object> body = request.toBody(id(connectorId, "connectorId"));
    return client.convert(
        once("custom-api/request", body, Duration.ofSeconds(request.timeoutSeconds() + 30L)), ServiceResponse.class);
  }

  /** Shares a connection, or takes access away. */
  public void share(String connectorId, List<AccessChange> changes) {
    share(connectorId, changes, false);
  }

  /** @param replace also remove everyone you don't name */
  public void share(String connectorId, List<AccessChange> changes, boolean replace) {
    setAccess(body("connectorId", connectorId), changes, replace);
  }

  /** The setups: how to connect to each service. */
  public final class Setups {

    private Setups() {}

    /** The setups you can use: yours and the ones shared with you. */
    public List<Setup> list() {
      return listOf(post("custom-api/setup-list", Map.of()), "providers", Setup.class);
    }

    /** The redirect (callback) address to register at a service people sign in to. */
    public String redirectUrl() {
      return field(post("custom-api/setup-list", Map.of()), "redirectUrl", String.class);
    }

    public Setup get(String providerId) {
      return field(post("custom-api/setup-get", body("providerId", providerId)), "provider", Setup.class);
    }

    /** Creates a setup, private to you until you share it. */
    public Setup create(SetupInput setup) {
      return field(once("custom-api/setup-create", setup.toBody(), null), "provider", Setup.class);
    }

    /**
     * Saves a setup. Give every setting: one you leave out is cleared, except the secret, key
     * and certificate. Changing the token address, API address or script needs the secret or key
     * again, and people who signed in sign in again.
     */
    public Setup update(String providerId, SetupInput setup) {
      Map<String, Object> body = setup.toBody();
      body.put("providerId", id(providerId, "providerId"));
      return field(once("custom-api/setup-update", body, null), "provider", Setup.class);
    }

    /** Deletes a setup you own. Connections made with it stop working. */
    public void delete(String providerId) {
      post("custom-api/setup-delete", body("providerId", providerId));
    }

    /**
     * Shares a setup, or takes access away. {@code READ} lets people connect with it; nobody sees the
     * saved secret or key.
     */
    public void share(String providerId, List<AccessChange> changes) {
      share(providerId, changes, false);
    }

    /** @param replace also remove everyone you don't name */
    public void share(String providerId, List<AccessChange> changes, boolean replace) {
      setAccess(body("providerId", providerId), changes, replace);
    }
  }

  private void setAccess(Map<String, Object> body, List<AccessChange> changes, boolean replace) {
    body.put("changes", changes.stream().map(AccessChange::toBody).toList());
    body.put("mode", replace ? "REPLACE" : "MERGE");
    once("custom-api/set-access", body, null);
  }

  private static String id(String value, String what) {
    if (value == null || value.isBlank()) throw new IllegalArgumentException(what + " is required");
    return value.trim();
  }

  private static Map<String, Object> body(String key, String value) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put(key, id(value, key));
    return body;
  }

  private static Map<String, Object> typed(String connectorId) {
    Map<String, Object> body = body("connectorId", connectorId);
    body.put("connectorType", TYPE);
    return body;
  }

  private JsonNode post(String route, Map<String, Object> body) {
    return client.post(ROOT + route, body, JsonNode.class);
  }

  /** Never retried: a request that timed out may still have reached the service, or made the connection. */
  private JsonNode once(String route, Map<String, Object> body, Duration timeout) {
    RequestOptions.Builder options = RequestOptions.builder().maxAttempts(1);
    if (timeout != null) options.timeout(timeout);
    byte[] json;
    try {
      json = asIs.writeValueAsBytes(body);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("The body can't be written as JSON: " + e.getOriginalMessage(), e);
    }
    return client.execute(
        ApiRequest.post(ROOT + route).body(json, "application/json").options(options.build()).build(), JsonNode.class);
  }

  private <T> T field(JsonNode answer, String name, Class<T> type) {
    return answer == null || !answer.hasNonNull(name) ? null : client.convert(answer.get(name), type);
  }

  private <T> List<T> listOf(JsonNode answer, String name, Class<T> type) {
    List<T> out = new ArrayList<>();
    if (answer != null && answer.hasNonNull(name)) answer.get(name).forEach(n -> out.add(client.convert(n, type)));
    return List.copyOf(out);
  }
}
