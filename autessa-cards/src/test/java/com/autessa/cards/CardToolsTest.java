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

package com.autessa.cards;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.PermissionException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CardToolsTest {

  private static final String CARD = "1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed";
  private static final String REQ = "6ec0bd7f-11c0-43da-975e-2a8ad9ebae0b";
  private static final String VENDOR = "9f1c2b3a-4d5e-4f60-8a7b-1c2d3e4f5a6b";

  private MockAutessaServer server;

  @BeforeEach
  void setUp() {
    server = MockAutessaServer.start();
  }

  @AfterEach
  void tearDown() {
    server.close();
  }

  private String run(String name, Map<String, ?> args) {
    return run(name, args, new CardTools.Options());
  }

  private String run(String name, Map<String, ?> args, CardTools.Options options) {
    return CardTools.of(new AutessaCards(server.client()), options).stream()
        .filter(t -> t.name().equals(name))
        .findFirst()
        .orElseThrow()
        .run(args);
  }

  private static String request(String fields) {
    return "{\"request\":{\"id\":\"" + REQ + "\",\"cardId\":\"" + CARD + "\",\"currency\":\"usd\"," + fields + "}}";
  }

  private static String purchase(String status, String more) {
    return request("\"type\":\"PURCHASE\",\"merchantName\":\"Staples\",\"amountCents\":19500,\"status\":\"" + status + "\"" + more);
  }

  private void oneCard() {
    server.onJson("POST", "/clients/cards/cards", "{\"cards\":[{\"id\":\"" + CARD + "\",\"name\":\"Supplies\",\"status\":\"ACTIVE\"}]}");
  }

  @Test
  void hasTheNineTools() {
    AutessaCards cards = new AutessaCards(server.client());
    List<CardTool> tools = CardTools.of(cards);
    assertEquals(CardTools.NAMES, tools.stream().map(CardTool::name).toList());
    assertEquals(List.of("merchant", "amountCents", "reason"), tools.get(0).inputSchema().get("required"));
    assertFalse(tools.get(2).readOnly());
    assertTrue(tools.get(5).readOnly());
    assertEquals(
        List.of("request_purchase"),
        CardTools.of(cards, new CardTools.Options().only("request_purchase", "pay_bill").exclude("pay_bill")).stream()
            .map(CardTool::name)
            .toList());
  }

  @Test
  void purchaseUsesTheOnlyCard() {
    oneCard();
    server.onJson("POST", "/clients/cards/intents",
        purchase("APPROVED", ",\"cardSummary\":\"card ready \u2022\u2022\u2022\u20224242, $195 limit, Staples\""));
    String out = run("request_purchase", Map.of("merchant", "Staples", "amountCents", 19_500, "reason", "Paper",
        "items", List.of(Map.of("name", "Paper", "quantity", 2, "unitPriceCents", 9_750))));
    assertEquals("Approved: purchase of $195.00 at Staples. card ready \u2022\u2022\u2022\u20224242, $195 limit, Staples. Request " + REQ
        + ". The card is ready for checkout. You never see the card number: approved card details go straight to the checkout code.", out);
    JsonNode sent = server.last().json();
    assertEquals(CARD, sent.get("cardId").asText());
    assertEquals(19_500, sent.get("amountCents").asInt());
    assertEquals(9_750, sent.at("/items/0/unitPriceCents").asInt());
  }

  @Test
  void refusedInputComesBackAsText() {
    server.onJson("POST", "/clients/cards/cards",
        "{\"cards\":[{\"id\":\"" + CARD + "\",\"status\":\"ACTIVE\"},{\"id\":\"" + VENDOR + "\",\"status\":\"ACTIVE\"}]}");
    server.on("POST", "/clients/cards/intents", Response.json(422, "{\"errors\":[\"The card provider refused it.\"]}"));
    assertTrue(run("request_purchase", Map.of("merchant", "S", "amountCents", 100, "reason", "r")).contains("more than one card: pass \"cardId\""));
    assertTrue(run("request_purchase", Map.of("merchant", "S", "amountCents", 19.5, "reason", "r", "cardId", CARD)).contains("whole number of cents"));
    assertEquals("Couldn't ask to make a purchase: The card provider refused it.",
        run("request_purchase", Map.of("merchant", "S", "amountCents", 100, "reason", "r", "cardId", CARD)));
    assertEquals(1, server.requests("POST", "/clients/cards/intents").size());
    assertTrue(run("check_payment_request", Map.of("requestId", "nope")).startsWith("Couldn't check a payment request: id must be"));
  }

  @Test
  void aPendingRequestTellsTheModelToCheckAgain() {
    server.onJson("POST", "/clients/cards/intents",
        request("\"type\":\"SUBSCRIPTION\",\"cadence\":\"MONTHLY\",\"amountCents\":1500,\"merchantName\":\"Figma\",\"status\":\"PENDING_APPROVAL\""));
    server.on("POST", "/clients/cards/intents/get",
        Response.ok(purchase("PENDING_APPROVAL", "")), Response.ok(purchase("DECLINED", ",\"declineReason\":\"Not in the budget\"")));
    CardTools.Options o = new CardTools.Options().cardId(CARD).checkWait(Duration.ZERO);
    String asked = run("request_subscription", Map.of("merchant", "Figma", "amountPerCycleCents", 1_500, "cadence", "monthly", "reason", "Seat"), o);
    assertTrue(asked.startsWith("Waiting for a person to approve: subscription of $15.00/month at Figma."), asked);
    assertTrue(asked.contains("Call check_payment_request with this request id"), asked);
    assertTrue(run("check_payment_request", Map.of("requestId", REQ), o).endsWith("call check_payment_request again with the same request id."));
    String declined = run("check_payment_request", Map.of("requestId", REQ), o);
    assertTrue(declined.startsWith("Declined: purchase of $195.00 at Staples. Reason: Not in the budget."), declined);
    assertTrue(declined.contains("Do not ask for the same payment again"), declined);
  }

  @Test
  void theOtherToolsAnswerInPlainText() {
    server.onJson("POST", "/clients/cards/intents",
        request("\"type\":\"BILL_PAY\",\"vendorId\":\"" + VENDOR + "\",\"invoiceRef\":\"INV-7\",\"amountCents\":42000,\"status\":\"APPROVED\""));
    server.onJson("POST", "/clients/cards/intents/cancel", purchase("CANCELED", ""));
    server.onJson("POST", "/clients/cards/balance",
        "{\"cardId\":\"" + CARD + "\",\"spendableCents\":50000,\"balanceCents\":120000,\"leftTodayCents\":50000,\"perPaymentCapCents\":75000}");
    server.onJson("POST", "/clients/cards/cards", "{\"cards\":[{\"id\":\"" + CARD
        + "\",\"name\":\"Supplies\",\"status\":\"ACTIVE\",\"mode\":\"SINGLE_USE\",\"billPayEnabled\":true,\"perPaymentCapCents\":75000,\"spentThisMonthCents\":1000}]}");
    server.onJson("POST", "/clients/cards/vendors", "{\"vendors\":[{\"id\":\"" + VENDOR
        + "\",\"name\":\"Acme Cleaning\",\"status\":\"ACTIVE\",\"accountLast4\":\"6789\",\"firstPaidAt\":\"2026-10-01T00:00:00Z\"}]}");
    server.onJson("POST", "/clients/cards/vendors/propose", "{\"vendor\":{\"id\":\"" + VENDOR + "\",\"name\":\"Bright Windows\",\"status\":\"PENDING_DETAILS\"}}");
    assertEquals("Approved: bill payment of $420.00 for invoice INV-7. The payment was sent. Request " + REQ + ".",
        run("pay_bill", Map.of("vendorId", VENDOR, "amountCents", 42_000, "invoiceRef", "INV-7")));
    assertEquals("Canceled: purchase of $195.00 at Staples. Request " + REQ + ".", run("cancel_payment_request", Map.of("requestId", REQ)));
    assertEquals("Can pay up to $500.00 in one payment right now. Left on the card: $500.00 today. Per-payment cap: $750.00. Company balance: $1,200.00.",
        run("card_balance", Map.of()));
    assertEquals("Cards you may pay with:\n- Supplies (id " + CARD
        + "): ACTIVE, a single-use card per purchase, bill pay on, up to $750.00 per payment, $10.00 spent this month.", run("list_payment_cards", null));
    assertEquals("Vendors:\n- Acme Cleaning (id " + VENDOR + "): ready to pay, account \u2022\u2022\u2022\u20226789.", run("list_vendors", Map.of()));
    assertTrue(run("propose_vendor", Map.of("name", "Bright Windows")).startsWith("Suggested Bright Windows (id " + VENDOR + "). A person must add its bank details"));
  }

  @Test
  void keyProblemsAreThrown() {
    server.on("POST", "/clients/cards/cards", Response.json(403, "{\"errors\":[\"This key lacks the Agent Cards permission.\"]}"));
    assertThrows(PermissionException.class, () -> run("list_payment_cards", Map.of()));
  }
}
