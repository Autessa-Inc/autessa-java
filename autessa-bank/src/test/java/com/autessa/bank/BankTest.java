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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.NotFoundException;
import com.autessa.core.errors.PermissionException;
import com.autessa.core.errors.ValidationException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BankTest {

  private static final String BANK = "/autessa_poweruser/connectors/bank/";
  private static final String TRANSFERS = "/autessa_poweruser/payments/transfers/";
  private static final String ACCOUNT =
      "{\"accountId\":\"ba_1\",\"mask\":\"0000\",\"name\":\"Operating\",\"officialName\":null,\"type\":\"depository\",\"subtype\":\"checking\"}";
  private static final String TRANSFER =
      "{\"transferId\":\"pt_1\",\"provider\":\"NACHA\",\"direction\":\"CREDIT\",\"amountCents\":12500,\"currency\":\"USD\",\"status\":\"PENDING_FILE\",\"failureCode\":null}";

  private MockAutessaServer server;
  private Bank bank;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
    bank = new Bank(server.client());
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  private static String data(String json) {
    return "{\"data\":" + json + "}";
  }

  private static Response refusal(int status, String code) {
    return Response.json(status, "{\"errors\":[\"No.\"],\"code\":\"" + code + "\",\"errorCode\":\"" + code + "\",\"retryable\":false}");
  }

  @Test
  void listsConnectionsAndAccounts() {
    server.onJson("POST", BANK + "list", data(
        "[{\"connectorId\":\"cn_1\",\"institutionName\":\"First Example Bank\",\"status\":\"HEALTHY\",\"lastSyncAt\":null,\"sharingLevel\":\"COMPANY\",\"accounts\":[" + ACCOUNT + "]}]"));
    BankConnection c = bank.list().get(0);
    assertEquals("cn_1", c.connectorId());
    assertEquals("0000", c.accounts().get(0).mask());
    assertNull(c.lastSyncAt());
    assertEquals("{}", server.last().bodyText());
    assertTrue(server.last().header("User-Agent").endsWith("(bank)"));

    server.onJson("POST", BANK + "accounts", data("[" + ACCOUNT + "]"));
    assertEquals("checking", bank.accounts(" cn_1 ").get(0).subtype());
    assertEquals("{\"connectorId\":\"cn_1\"}", server.last().bodyText());
    bank.accounts("cn_1", true);
    assertEquals("{\"connectorId\":\"cn_1\",\"refresh\":true}", server.last().bodyText());
  }

  @Test
  void liveIsSentOnlyWhenAsked() {
    server.onJson("POST", BANK + "balances", data(
        "[{\"accountId\":\"ba_1\",\"mask\":\"0000\",\"currentCents\":5,\"availableCents\":null,\"currency\":\"USD\"}]"));
    BankBalance b = bank.balances("cn_1").get(0);
    assertEquals(5L, b.currentCents());
    assertNull(b.availableCents());
    assertEquals("{\"connectorId\":\"cn_1\"}", server.last().bodyText());
    bank.balances("cn_1", List.of("ba_1"), true);
    assertEquals("{\"connectorId\":\"cn_1\",\"accountIds\":[\"ba_1\"],\"live\":true}", server.last().bodyText());
  }

  @Test
  void readsTransactionsAndIdentityScores() {
    server.onJson("POST", BANK + "transactions/sync", data(
        "{\"added\":[{\"transactionId\":\"t1\",\"accountId\":\"ba_1\",\"amountCents\":4250,\"merchantName\":\"Staples\",\"pending\":true,\"originalDescription\":\"STAPLES #123\",\"accountOwner\":\"Acme LLC\",\"counterparty\":\"Staples\"},{\"transactionId\":\"t2\",\"accountId\":\"ba_1\",\"amountCents\":-100,\"pending\":false,\"originalDescription\":null,\"accountOwner\":null,\"counterparty\":null}],\"modified\":[],\"removed\":[\"t0\"],\"nextCursor\":\"c2\",\"hasMore\":true}"));
    BankTransactionsPage page = bank.transactionsSync("cn_1", "c1", 50);
    assertEquals(4250, page.added().get(0).amountCents());
    assertTrue(page.added().get(0).pending());
    assertEquals("STAPLES #123", page.added().get(0).originalDescription());
    assertEquals("Acme LLC", page.added().get(0).accountOwner());
    assertEquals("Staples", page.added().get(0).counterparty());
    assertNull(page.added().get(1).originalDescription());
    assertNull(page.added().get(1).accountOwner());
    assertNull(page.added().get(1).counterparty());
    assertEquals(List.of("t0"), page.removed());
    assertEquals("c2", page.nextCursor());
    assertTrue(page.hasMore());
    assertEquals("{\"connectorId\":\"cn_1\",\"cursor\":\"c1\",\"count\":50}", server.last().bodyText());
    bank.transactionsSync("cn_1");
    assertEquals("{\"connectorId\":\"cn_1\"}", server.last().bodyText());

    server.onJson("POST", BANK + "identity/match", data("{\"accountId\":\"ba_1\",\"scores\":{\"legalName\":97}}"));
    IdentityMatchResult m =
        bank.identityMatch("cn_1", IdentityMatchQuery.forAccount("ba_1").legalName("Acme LLC").address(Map.of("city", "Seattle")));
    assertEquals(97, m.scores().get("legalName"));
    assertEquals("Seattle", server.last().json().at("/address/city").asText());
    assertFalse(server.last().json().has("email"));
  }

  @Test
  void aRefusalCarriesThePlatformsCode() {
    server.on("POST", BANK + "balances",
        refusal(404, BankErrorCodes.CONNECTOR_NOT_FOUND), refusal(400, BankErrorCodes.BAD_INPUT), refusal(403, BankErrorCodes.NOT_ENABLED));
    AutessaException e = assertThrows(NotFoundException.class, () -> bank.balances("cn_1"));
    assertEquals(BankErrorCodes.CONNECTOR_NOT_FOUND, e.getCode());
    assertEquals(BankErrorCodes.BAD_INPUT, assertThrows(ValidationException.class, () -> bank.balances("cn_1")).getCode());
    assertEquals(BankErrorCodes.NOT_ENABLED, assertThrows(PermissionException.class, () -> bank.balances("cn_1")).getCode());
  }

  @Test
  void needsIds() {
    assertThrows(IllegalArgumentException.class, () -> bank.accounts("  "));
    assertThrows(IllegalArgumentException.class, () -> new Payments(server.client()).transfers().get(null));
    assertThrows(IllegalArgumentException.class, () -> IdentityMatchQuery.forAccount(""));
    assertTrue(server.requests().isEmpty());
  }

  @Test
  void readsTransfersAndEvents() {
    server.onJson("POST", TRANSFERS + "list", data("[" + TRANSFER + "]"));
    server.onJson("POST", TRANSFERS + "get", data(TRANSFER));
    server.onJson("POST", TRANSFERS + "events", data("{\"events\":[{\"eventId\":3,\"transferId\":\"pt_1\",\"type\":\"CREATED\"}],\"nextAfterId\":3}"));
    Payments.Transfers transfers = new Payments(server.client()).transfers();
    assertEquals(12500, transfers.list(20).get(0).amountCents());
    assertEquals("{\"limit\":20}", server.last().bodyText());
    assertTrue(server.last().header("User-Agent").endsWith("(payments)"));
    assertEquals("PENDING_FILE", transfers.get("pt_1").status());
    assertEquals("{\"transferId\":\"pt_1\"}", server.last().bodyText());
    PaymentTransferEventsPage page = transfers.events(2L, null);
    assertEquals(3, page.nextAfterId());
    assertEquals(3, page.events().get(0).eventId());
    assertEquals("{\"afterId\":2}", server.last().bodyText());
  }

  @Test
  void hasNoWayToLinkABankReadNumbersOrMoveMoney() {
    assertEquals(
        Set.of("list", "accounts", "balances", "transactionsSync", "identityMatch", "fromEnv"), publicMethods(Bank.class));
    assertEquals(Set.of("list", "get", "events"), publicMethods(Payments.Transfers.class));
  }

  private static Set<String> publicMethods(Class<?> type) {
    return Arrays.stream(type.getDeclaredMethods())
        .filter(m -> Modifier.isPublic(m.getModifiers()))
        .map(java.lang.reflect.Method::getName)
        .collect(Collectors.toSet());
  }
}
