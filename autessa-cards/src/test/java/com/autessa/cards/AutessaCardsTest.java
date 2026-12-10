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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.errors.PermissionException;
import com.autessa.core.errors.ValidationException;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.Response;
import com.autessa.generated.model.AgentCard;
import com.autessa.generated.model.AgentCardBalance;
import com.autessa.generated.model.AgentCardCadence;
import com.autessa.generated.model.AgentCardIntent;
import com.autessa.generated.model.AgentCardIntentStatus;
import com.autessa.generated.model.AgentCardIntentType;
import com.autessa.generated.model.AgentCardVendor;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class AutessaCardsTest {

  private static final String CARD = "11111111-1111-1111-1111-111111111111";
  private static final String REQ = "22222222-2222-2222-2222-222222222222";
  private static final String VENDOR = "33333333-3333-3333-3333-333333333333";

  private static String intent(String status, String extra) {
    return "{\"request\":{\"id\":\"" + REQ + "\",\"cardId\":\"" + CARD + "\",\"type\":\"PURCHASE\",\"status\":\""
        + status + "\",\"merchantName\":\"Staples\",\"amountCents\":19500,\"currency\":\"usd\"" + extra + "}}";
  }

  @Test
  void listsCardsBalanceAndVendors() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/cards",
          "{\"cards\":[{\"id\":\"" + CARD + "\",\"name\":\"Office supplies\",\"mode\":\"SINGLE_USE\",\"status\":\"ACTIVE\"}]}");
      server.onJson("POST", "/clients/cards/balance",
          "{\"cardId\":\"" + CARD + "\",\"spendableCents\":50000,\"balanceCents\":250000,\"leftTodayCents\":50000}");
      server.onJson("POST", "/clients/cards/vendors",
          "{\"vendors\":[{\"id\":\"" + VENDOR + "\",\"name\":\"Acme Cleaning\",\"status\":\"ACTIVE\",\"accountLast4\":\"6789\"}]}");
      AutessaCards cards = new AutessaCards(server.client());

      List<AgentCard> list = cards.listCards();
      assertEquals(1, list.size());
      assertEquals("Office supplies", list.get(0).getName());
      assertEquals("{}", server.requests("POST", "/clients/cards/cards").get(0).bodyText());

      AgentCardBalance b = cards.balance(CARD);
      assertEquals(50000L, b.getSpendableCents());
      assertEquals(CARD, server.last().json().get("cardId").asText());

      List<AgentCardVendor> vendors = cards.vendors();
      assertEquals("6789", vendors.get(0).getAccountLast4());
    }
  }

  @Test
  void emptyListsAreEmptyNotNull() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/cards", "{}");
      server.onJson("POST", "/clients/cards/vendors", "{\"vendors\":[]}");
      AutessaCards cards = new AutessaCards(server.client());
      assertTrue(cards.listCards().isEmpty());
      assertTrue(cards.vendors().isEmpty());
    }
  }

  @Test
  void proposesAVendor() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/vendors/propose",
          "{\"vendor\":{\"id\":\"" + VENDOR + "\",\"name\":\"Acme Cleaning\",\"status\":\"PENDING_DETAILS\",\"proposedByAgent\":true}}");
      AgentCardVendor v = new AutessaCards(server.client()).proposeVendor("Acme Cleaning");
      assertEquals(AgentCardVendor.StatusEnum.PENDING_DETAILS, v.getStatus());
      assertEquals("Acme Cleaning", server.last().json().get("name").asText());
    }
  }

  @Test
  void requestsAPurchase() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents",
          intent("APPROVED", ",\"cardSummary\":\"card ready ****4242, $195 limit, Staples\""));
      AgentCardIntent r = new AutessaCards(server.client()).requestPurchase(
          PurchaseRequest.of(CARD, "Staples", 19_500)
              .item("Printer paper, 10 reams", 1, 19_500L)
              .reason("Office restock")
              .merchantUrl("https://www.staples.com")
              .category("office"));
      assertEquals(AgentCardIntentStatus.APPROVED, r.getStatus());

      JsonNode body = server.last().json();
      assertEquals("PURCHASE", body.get("type").asText());
      assertEquals(CARD, body.get("cardId").asText());
      assertEquals("Staples", body.get("merchantName").asText());
      assertEquals(19500, body.get("amountCents").asLong());
      assertEquals("Printer paper, 10 reams", body.at("/items/0/name").asText());
      assertEquals(19500, body.at("/items/0/unitPriceCents").asLong());
      assertEquals("Office restock", body.get("reason").asText());
      assertEquals("office", body.get("category").asText());
      assertFalse(body.has("currency"), "unset fields are left out");
      assertFalse(body.has("cadence"));
      assertFalse(body.has("vendorId"));
      assertTrue(server.last().header("Idempotency-Key") != null, "a retried ask can't pay twice");
    }
  }

  @Test
  void requestsASubscription() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents", intent("PENDING_APPROVAL", ""));
      new AutessaCards(server.client()).requestSubscription(
          SubscriptionRequest.of(CARD, "Figma", 4_500, AgentCardCadence.MONTHLY).reason("Design seat").currency("usd"));
      JsonNode body = server.last().json();
      assertEquals("SUBSCRIPTION", body.get("type").asText());
      assertEquals("MONTHLY", body.get("cadence").asText());
      assertEquals(4500, body.get("amountCents").asLong());
      assertEquals("usd", body.get("currency").asText());
    }
  }

  @Test
  void paysABill() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents", intent("PENDING_APPROVAL", ""));
      new AutessaCards(server.client()).payBill(
          BillPayRequest.of(CARD, VENDOR, 120_000).invoiceRef("INV-2041").reason("March cleaning").invoiceText("Invoice INV-2041 ..."));
      JsonNode body = server.last().json();
      assertEquals("BILL_PAY", body.get("type").asText());
      assertEquals(VENDOR, body.get("vendorId").asText());
      assertEquals("INV-2041", body.get("invoiceRef").asText());
      assertEquals("Invoice INV-2041 ...", body.get("invoiceText").asText());
      assertFalse(body.has("merchantName"));
    }
  }

  @Test
  void waitsForAPersonWithLongPolls() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/cards/intents/get",
          Response.ok(intent("PENDING_APPROVAL", "")),
          Response.ok(intent("PENDING_REVIEW", "")),
          Response.ok(intent("APPROVED", "")));
      AgentCardIntent r = new AutessaCards(server.client()).waitForDecision(REQ);
      assertEquals(AgentCardIntentStatus.APPROVED, r.getStatus());
      List<com.autessa.core.testing.RecordedRequest> calls = server.requests("POST", "/clients/cards/intents/get");
      assertEquals(3, calls.size());
      for (com.autessa.core.testing.RecordedRequest call : calls) {
        assertEquals(REQ, call.json().get("id").asText());
        assertEquals(60, call.json().get("waitSeconds").asInt(), "each call is held open for up to a minute");
      }
      // The mock answers at once, so the client paces itself instead of calling in a tight loop.
      assertEquals(List.of(Duration.ofSeconds(2), Duration.ofSeconds(2)), server.sleeps());
    }
  }

  @Test
  void aDeclineEndsTheWait() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents/get", intent("DECLINED", ",\"declineReason\":\"Not in budget\""));
      AgentCardIntent r = new AutessaCards(server.client()).waitForDecision(REQ, Duration.ofMinutes(5));
      assertEquals(AgentCardIntentStatus.DECLINED, r.getStatus());
      assertTrue(server.sleeps().isEmpty());
    }
  }

  @Test
  void timesOutLocallyAndTheRequestStaysOpen() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents/get", intent("PENDING_APPROVAL", ""));
      AutessaCards cards = new AutessaCards(server.client());
      AutessaTimeoutException e =
          assertThrows(AutessaTimeoutException.class, () -> cards.waitForDecision(REQ, Duration.ZERO));
      assertTrue(e.getMessage().contains(REQ), e.getMessage());
      assertFalse(server.last().json().has("waitSeconds"), "no time left: one plain read");
      assertEquals(AgentCardIntentStatus.PENDING_APPROVAL, cards.getRequest(REQ).getStatus());
    }
  }

  @Test
  void getRequestClampsTheWait() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents/get", intent("PENDING_APPROVAL", ""));
      new AutessaCards(server.client()).getRequest(REQ, 600);
      assertEquals(60, server.last().json().get("waitSeconds").asInt());
    }
  }

  @Test
  void cardDetailsAreMaskedWhenPrinted() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents/card",
          "{\"number\":\"4242424242424242\",\"cvc\":\"314\",\"expMonth\":12,\"expYear\":2027,"
              + "\"cardholderName\":\"Example Co\",\"billingPostalCode\":\"98101\",\"limitCents\":19500,\"merchant\":\"Staples\"}");
      CardDetails card = new AutessaCards(server.client()).cardDetails(REQ);
      assertEquals("4242424242424242", card.number());
      assertEquals("314", card.cvc());
      assertEquals(12, card.expMonth());
      assertEquals(2027, card.expYear());
      assertEquals(19500L, card.limitCents());
      assertEquals("4242", card.last4());
      assertEquals(REQ, server.last().json().get("id").asText());

      String printed = card.toString() + " " + String.valueOf(card);
      assertFalse(printed.contains("4242424242424242"), printed);
      assertFalse(printed.contains("314"), printed);
      assertTrue(printed.contains("****4242"), printed);
      assertTrue(printed.contains("Staples"), printed);
    }
  }

  @Test
  void cardDetailsAreHandedOutOnce() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/cards/intents/card",
          Response.json(410, "{\"errors\":[\"The card's details were already handed out for this request.\"]}"));
      AutessaException e =
          assertThrows(AutessaException.class, () -> new AutessaCards(server.client()).cardDetails(REQ));
      assertEquals(410, e.getStatus());
      assertTrue(e.getErrorMessage().contains("already handed out"), e.getErrorMessage());
    }
  }

  @Test
  void plainLanguageErrorsComeThrough() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/cards/intents",
          Response.json(400, "{\"errors\":[\"amountCents must be more than 0.\"]}"));
      server.on("POST", "/clients/cards/balance",
          Response.json(403, "{\"errors\":[\"This card isn't bound to the key.\"]}"));
      AutessaCards cards = new AutessaCards(server.client());
      ValidationException v = assertThrows(ValidationException.class,
          () -> cards.requestPurchase(PurchaseRequest.of(CARD, "Staples", 0)));
      assertEquals("amountCents must be more than 0.", v.getErrorMessage());
      assertThrows(PermissionException.class, () -> cards.balance(CARD));
    }
  }

  @Test
  void cancels() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/cards/intents/cancel", intent("CANCELED", ""));
      AgentCardIntent r = new AutessaCards(server.client()).cancel(REQ);
      assertEquals(AgentCardIntentStatus.CANCELED, r.getStatus());
      assertEquals(REQ, server.last().json().get("id").asText());
    }
  }

  @Test
  void idsMustBeUuids() {
    AutessaCards cards = new AutessaCards(com.autessa.core.AutessaClient.builder().apiKey("k:s").build());
    IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> cards.balance("card-1"));
    assertTrue(e.getMessage().contains("cardId"), e.getMessage());
    assertThrows(NullPointerException.class, () -> PurchaseRequest.of(null, "Staples", 100));
  }

  // The same requests and expected text as the TypeScript library's modelSummary tests.
  private static final String JS_CARD = "1b9d6bcd-bbfd-4b2d-9b5d-ab8dfbbd4bed";
  private static final String JS_REQ = "6ec0bd7f-11c0-43da-975e-2a8ad9ebae0b";

  private static AgentCardIntent jsIntent() {
    return new AgentCardIntent()
        .id(java.util.UUID.fromString(JS_REQ))
        .cardId(java.util.UUID.fromString(JS_CARD))
        .type(AgentCardIntentType.PURCHASE)
        .status(AgentCardIntentStatus.APPROVED)
        .merchantName("Staples")
        .amountCents(19_500L)
        .currency("usd")
        .createdAt(java.time.OffsetDateTime.parse("2026-12-01T00:00:00Z"));
  }

  @Test
  void modelSummaryDescribesEachKindOfRequestInPlainWords() {
    assertEquals(
        "Approved: purchase of $195.00 at Staples. card ready ••••4242, $195 limit, Staples. Request " + JS_REQ + ".",
        AutessaCards.modelSummary(jsIntent().cardSummary("card ready ••••4242, $195 limit, Staples")));
    assertEquals(
        "Waiting for a person to approve: purchase of $195.00 at Staples. A person was asked to approve it. Request "
            + JS_REQ + ".",
        AutessaCards.modelSummary(jsIntent().status(AgentCardIntentStatus.PENDING_APPROVAL)));
    assertEquals(
        "Approved: subscription of $15.00/month at Figma. Request " + JS_REQ + ".",
        AutessaCards.modelSummary(jsIntent().type(AgentCardIntentType.SUBSCRIPTION).cadence(AgentCardCadence.MONTHLY)
            .amountCents(1_500L).merchantName("Figma")));
    assertEquals(
        "Approved: bill payment of $420.00 for invoice INV-1042. The payment was sent. Request " + JS_REQ + ".",
        AutessaCards.modelSummary(jsIntent().type(AgentCardIntentType.BILL_PAY).merchantName(null)
            .invoiceRef("INV-1042").amountCents(42_000L)));
    assertEquals(
        "Declined: purchase of $195.00 at Staples. Reason: Over the per-payment cap. Request " + JS_REQ + ".",
        AutessaCards.modelSummary(jsIntent().status(AgentCardIntentStatus.DECLINED).declineReason("Over the per-payment cap.")));
    assertEquals("No payment request.", AutessaCards.modelSummary(null));
  }

  @Test
  void modelSummaryNeverCarriesACardNumber() {
    String s = AutessaCards.modelSummary(
        jsIntent().status(AgentCardIntentStatus.DECLINED).declineReason("card 4242-4242-4242-4242 refused")
            .providerPaymentId("pay_1"));
    assertFalse(s.contains("4242-4242"), s);
    assertTrue(s.contains("[card number removed]"), s);
    assertFalse(s.contains("pay_1"), s);
    assertEquals("invoice 1042, amount 19500", AutessaCards.scrubCardNumbers("invoice 1042, amount 19500"));
    assertEquals("id 12345678-1234-1234-abcd-123456789012",
        AutessaCards.scrubCardNumbers("id 12345678-1234-1234-abcd-123456789012"));
    assertEquals("card [card number removed].", AutessaCards.scrubCardNumbers("card 4242 4242 4242 4242."));
  }

  @Test
  void formatMoneyReadsLikeTheOtherLibraries() {
    assertEquals("$195.00", AutessaCards.formatMoney(19_500, null));
    assertEquals("$1,200.00", AutessaCards.formatMoney(120_000, "usd"));
    assertEquals("€1,200.00", AutessaCards.formatMoney(120_000, "eur"));
    assertEquals("XYZ\u00a01,200.00", AutessaCards.formatMoney(120_000, "xyz"));
    assertEquals("195.00 US-DOLLAR", AutessaCards.formatMoney(19_500, "us-dollar"));
  }

  @Test
  void isDecided() {
    assertFalse(AutessaCards.isDecided(jsIntent().status(AgentCardIntentStatus.PENDING_APPROVAL)));
    assertFalse(AutessaCards.isDecided(jsIntent().status(AgentCardIntentStatus.PENDING_REVIEW)));
    assertTrue(AutessaCards.isDecided(jsIntent().status(AgentCardIntentStatus.DECLINED)));
    assertNull(CardDetails.of(null));
  }
}
