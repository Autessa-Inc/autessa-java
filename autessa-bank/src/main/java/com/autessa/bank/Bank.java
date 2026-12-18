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

import com.autessa.core.AutessaClient;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads the bank connections the caller may use: their accounts, balances and transactions.
 *
 * <pre>{@code
 * Bank bank = Bank.fromEnv();
 * BankConnection first = bank.list().get(0);
 * List<BankBalance> balances = bank.balances(first.connectorId());
 * }</pre>
 *
 * <p>A bank connection is a normal Autessa connector. People connect their banks on the Autessa
 * Connectors tab, so nothing here links a bank or reads a token. The caller may use a connection it
 * owns, one shared with it or with its app, or one shared with the whole company. Any other
 * connection answers {@code CONNECTOR_NOT_FOUND}, the same as one that does not exist.
 *
 * <p>Full account numbers ({@code bank.authNumbers}) and moving money ({@code payments.*}) are calls
 * in a tool's script, never on this API.
 *
 * <p>A refusal throws an {@link com.autessa.core.errors.AutessaException} whose code is one of
 * {@link BankErrorCodes}.
 */
public final class Bank {

  private final AutessaClient client;

  public Bank(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("bank");
  }

  public static Bank fromEnv() {
    return new Bank(AutessaClient.fromEnv());
  }

  /** The connections this caller may use, with their accounts. */
  public List<BankConnection> list() {
    return listOf(call("list", Map.of()), BankConnection.class);
  }

  /** The connection's accounts, from the saved list. */
  public List<BankAccount> accounts(String connectorId) {
    return accounts(connectorId, false);
  }

  /** The connection's accounts. {@code refresh} asks the bank again instead of using the saved list. */
  public List<BankAccount> accounts(String connectorId, boolean refresh) {
    Map<String, Object> body = body(connectorId);
    if (refresh) body.put("refresh", true);
    return listOf(call("accounts", body), BankAccount.class);
  }

  /** The balance of every account, as of the bank's last refresh. */
  public List<BankBalance> balances(String connectorId) {
    return balances(connectorId, null, false);
  }

  /**
   * Balances of some accounts, or of every account.
   *
   * @param accountIds the accounts to read, or {@code null} for every account
   * @param live {@code false} answers as of the bank's last refresh. {@code true} asks the bank now: it
   *     is slower and billed per call, so use it only when the latest number matters
   */
  public List<BankBalance> balances(String connectorId, List<String> accountIds, boolean live) {
    Map<String, Object> body = body(connectorId);
    if (accountIds != null) body.put("accountIds", accountIds);
    if (live) body.put("live", true);
    return listOf(call("balances", body), BankBalance.class);
  }

  /** The first page of transactions (up to 100). See {@link #transactionsSync(String, String, Integer)}. */
  public BankTransactionsPage transactionsSync(String connectorId) {
    return transactionsSync(connectorId, null, null);
  }

  /**
   * One page of transactions. Start without a cursor, keep {@link BankTransactionsPage#nextCursor()},
   * and call again while {@link BankTransactionsPage#hasMore()}. A {@code CURSOR_RESET} error means
   * start again without one.
   *
   * @param cursor the last page's {@code nextCursor}, or {@code null} to start
   * @param count 1 to 500, or {@code null} for 100
   */
  public BankTransactionsPage transactionsSync(String connectorId, String cursor, Integer count) {
    Map<String, Object> body = body(connectorId);
    if (cursor != null) body.put("cursor", cursor);
    if (count != null) body.put("count", count);
    return client.convert(call("transactions/sync", body), BankTransactionsPage.class);
  }

  /** How well a name, email, phone or address matches the account's owner. Scores only. */
  public IdentityMatchResult identityMatch(String connectorId, IdentityMatchQuery query) {
    Map<String, Object> body = body(connectorId);
    body.putAll(Objects.requireNonNull(query, "query").toBody());
    return client.convert(call("identity/match", body), IdentityMatchResult.class);
  }

  private static Map<String, Object> body(String connectorId) {
    if (connectorId == null || connectorId.isBlank()) throw new IllegalArgumentException("connectorId is required");
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("connectorId", connectorId.trim());
    return body;
  }

  private JsonNode call(String route, Map<String, Object> body) {
    return data(client, "/autessa_poweruser/connectors/bank/" + route, body);
  }

  private <T> List<T> listOf(JsonNode data, Class<T> type) {
    return listOf(client, data, type);
  }

  /** Every answer comes as {@code {"data": ...}}. */
  static JsonNode data(AutessaClient client, String path, Map<String, Object> body) {
    JsonNode answer = client.post(path, body, JsonNode.class);
    return answer == null ? null : answer.get("data");
  }

  static <T> List<T> listOf(AutessaClient client, JsonNode data, Class<T> type) {
    List<T> out = new ArrayList<>();
    if (data != null) data.forEach(n -> out.add(client.convert(n, type)));
    return List.copyOf(out);
  }
}
