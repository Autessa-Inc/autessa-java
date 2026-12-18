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

import com.autessa.core.AutessaClient;
import com.autessa.core.Waiter;
import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.RequestOptions;
import com.autessa.generated.model.AgentCard;
import com.autessa.generated.model.AgentCardBalance;
import com.autessa.generated.model.AgentCardCadence;
import com.autessa.generated.model.AgentCardCardIdRequest;
import com.autessa.generated.model.AgentCardCreateIntentRequest;
import com.autessa.generated.model.AgentCardDetails;
import com.autessa.generated.model.AgentCardGetIntentRequest;
import com.autessa.generated.model.AgentCardIdRequest;
import com.autessa.generated.model.AgentCardIntent;
import com.autessa.generated.model.AgentCardIntentResponse;
import com.autessa.generated.model.AgentCardIntentStatus;
import com.autessa.generated.model.AgentCardIntentType;
import com.autessa.generated.model.AgentCardProposeVendorRequest;
import com.autessa.generated.model.AgentCardVendor;
import com.autessa.generated.model.AgentCardVendorResponse;
import com.autessa.generated.model.AgentCardVendorsResponse;
import com.autessa.generated.model.AgentCardsResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Currency;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Agent Cards: your agent asks to pay, Autessa checks the request (the card's limits, your
 * company's payment rules and an optional AI review), and a person approves it when your rules say
 * so. An approved purchase gets a single-use card locked to the merchant and amount.
 *
 * <pre>{@code
 * AutessaCards cards = AutessaCards.fromEnv();
 * AgentCardIntent r = cards.requestPurchase(PurchaseRequest.of(cardId, "Staples", 19_500).reason("Office restock"));
 * r = cards.waitForDecision(r.getId().toString());
 * if (r.getStatus() == AgentCardIntentStatus.APPROVED) {
 *   CardDetails card = cards.cardDetails(r.getId().toString());   // for your checkout code only
 * }
 * String forTheModel = AutessaCards.modelSummary(r);               // masked, safe to show a model
 * }</pre>
 *
 * <p>The card number never belongs in a prompt: only your code reads {@link #cardDetails}, once per
 * request. Give the model {@link #modelSummary} instead.
 */
public final class AutessaCards {

  /** How long {@link #waitForDecision(String)} waits unless you say otherwise. */
  public static final Duration DEFAULT_DECISION_TIMEOUT = Duration.ofMinutes(30);

  /** The longest the server holds one {@code intents/get} call open. */
  static final int MAX_WAIT_SECONDS = 60;

  private final AutessaClient client;

  public AutessaCards(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("cards");
  }

  public static AutessaCards fromEnv() {
    return new AutessaCards(AutessaClient.fromEnv());
  }

  /** The cards your key may use. */
  public List<AgentCard> listCards() {
    AgentCardsResponse r = client.post("/clients/cards/cards", Map.of(), AgentCardsResponse.class);
    return r == null || r.getCards() == null ? List.of() : r.getCards();
  }

  /** What one payment on the card could be right now, and what its caps leave. */
  public AgentCardBalance balance(String cardId) {
    return client.post(
        "/clients/cards/balance", new AgentCardCardIdRequest().cardId(uuid(cardId, "cardId")), AgentCardBalance.class);
  }

  /** The bill-pay vendors your key's cards may pay. */
  public List<AgentCardVendor> vendors() {
    AgentCardVendorsResponse r =
        client.post("/clients/cards/vendors", Map.of(), AgentCardVendorsResponse.class);
    return r == null || r.getVendors() == null ? List.of() : r.getVendors();
  }

  /**
   * Suggests a new bill-pay vendor. It is added without bank details; a person enters them in
   * Autessa, and its first payment always needs a person's approval.
   */
  public AgentCardVendor proposeVendor(String name) {
    AgentCardVendorResponse r =
        client.post(
            "/clients/cards/vendors/propose",
            new AgentCardProposeVendorRequest().name(Objects.requireNonNull(name, "name")),
            AgentCardVendorResponse.class);
    return r == null ? null : r.getVendor();
  }

  /**
   * Asks to make a one-time purchase. The answer's status is APPROVED (a card is ready),
   * PENDING_APPROVAL (a person was notified; see {@link #waitForDecision}), DECLINED or FAILED.
   */
  public AgentCardIntent requestPurchase(PurchaseRequest request) {
    return createIntent(Objects.requireNonNull(request, "request").toRequest());
  }

  /** Asks to start a subscription. Once approved, a reusable card locked to the merchant is ready. */
  public AgentCardIntent requestSubscription(SubscriptionRequest request) {
    return createIntent(Objects.requireNonNull(request, "request").toRequest());
  }

  /** Asks to pay a vendor's bill by bank transfer. Once approved, the payment is sent. */
  public AgentCardIntent payBill(BillPayRequest request) {
    return createIntent(Objects.requireNonNull(request, "request").toRequest());
  }

  private AgentCardIntent createIntent(AgentCardCreateIntentRequest body) {
    return intent(client.post("/clients/cards/intents", body, AgentCardIntentResponse.class));
  }

  /** The request as it is now. */
  public AgentCardIntent getRequest(String id) {
    return getRequest(id, 0);
  }

  /**
   * The request, waiting up to {@code waitSeconds} (0 to 60) for a person to decide. Answers as
   * soon as they do, or with the request still pending when the time is up.
   */
  public AgentCardIntent getRequest(String id, int waitSeconds) {
    int wait = Math.max(0, Math.min(MAX_WAIT_SECONDS, waitSeconds));
    AgentCardGetIntentRequest body = new AgentCardGetIntentRequest().id(uuid(id, "id")).waitSeconds(wait > 0 ? wait : null);
    // The server holds the call open for up to waitSeconds, so allow that on top of the usual timeout.
    RequestOptions options =
        RequestOptions.builder().timeout(client.timeout().plusSeconds(wait)).build();
    return intent(
        client.execute(
            ApiRequest.post("/clients/cards/intents/get").json(body).options(options).build(),
            AgentCardIntentResponse.class));
  }

  /** Waits up to 30 minutes for a decision; see {@link #waitForDecision(String, Duration)}. */
  public AgentCardIntent waitForDecision(String id) {
    return waitForDecision(id, DEFAULT_DECISION_TIMEOUT);
  }

  /**
   * Waits until the request is no longer PENDING_REVIEW or PENDING_APPROVAL, holding each call open
   * for up to a minute so a person's answer comes back at once.
   *
   * @throws AutessaTimeoutException when {@code timeout} passes first; the request stays open, so
   *     you can wait again or {@link #cancel} it
   */
  public AgentCardIntent waitForDecision(String id, Duration timeout) {
    Objects.requireNonNull(timeout, "timeout");
    long started = System.nanoTime();
    AgentCardIntent r = latest(id, timeout);
    if (!isDecided(r)) {
      throw new AutessaTimeoutException(
          "Payment request " + id + " had no decision after " + timeout.toSeconds() + " s",
          Map.of(
              "waitedMs", (System.nanoTime() - started) / 1_000_000L,
              "status", String.valueOf(r == null ? null : r.getStatus())));
    }
    return r;
  }

  /** The request once decided, or as it is when {@code timeout} has passed. */
  AgentCardIntent latest(String id, Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (true) {
      long now = System.nanoTime();
      int wait = (int) Math.min(MAX_WAIT_SECONDS, Math.max(0, (deadline - now) / 1_000_000_000L));
      AgentCardIntent r = getRequest(id, wait);
      if (isDecided(r)) {
        return r;
      }
      long after = System.nanoTime();
      if (after - deadline >= 0) {
        return r;
      }
      if (after - now < 1_000_000_000L) {
        // The server answered at once without a decision: don't call it again in a tight loop.
        client.sleeper().sleep(Waiter.DEFAULT_INTERVAL);
      }
    }
  }

  /** True once the request has left PENDING_REVIEW and PENDING_APPROVAL. */
  public static boolean isDecided(AgentCardIntent request) {
    if (request == null || request.getStatus() == null) {
      return false;
    }
    AgentCardIntentStatus s = request.getStatus();
    return s != AgentCardIntentStatus.PENDING_REVIEW && s != AgentCardIntentStatus.PENDING_APPROVAL;
  }

  /**
   * The approved card's number, security code and expiry, for code that fills a checkout. Handed out
   * once per request: a second call fails with status 410. Never send it to a model or log it;
   * {@link CardDetails#toString()} is masked.
   */
  public CardDetails cardDetails(String id) {
    return CardDetails.of(
        client.post("/clients/cards/intents/card", new AgentCardIdRequest().id(uuid(id, "id")), AgentCardDetails.class));
  }

  /** Withdraws a request, or ends a subscription. */
  public AgentCardIntent cancel(String id) {
    return intent(
        client.post(
            "/clients/cards/intents/cancel", new AgentCardIdRequest().id(uuid(id, "id")), AgentCardIntentResponse.class));
  }

  private static final Map<AgentCardIntentStatus, String> STATUS_WORDS = Map.of(
      AgentCardIntentStatus.PENDING_REVIEW, "Being checked",
      AgentCardIntentStatus.PENDING_APPROVAL, "Waiting for a person to approve",
      AgentCardIntentStatus.APPROVED, "Approved",
      AgentCardIntentStatus.DECLINED, "Declined",
      AgentCardIntentStatus.USED, "Paid",
      AgentCardIntentStatus.EXPIRED, "Expired",
      AgentCardIntentStatus.CANCELED, "Canceled",
      AgentCardIntentStatus.FAILED, "Failed");

  private static final Map<AgentCardCadence, String> CADENCE_WORDS = Map.of(
      AgentCardCadence.WEEKLY, "week",
      AgentCardCadence.MONTHLY, "month",
      AgentCardCadence.QUARTERLY, "quarter",
      AgentCardCadence.YEARLY, "year");

  private static final Pattern CARD_NUMBER = Pattern.compile("(?<![\\w-])\\d(?:[ -]?\\d){12,18}(?![\\w-])");
  private static final Pattern TRAILING_DOTS = Pattern.compile("[.\\s]+$");
  private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Z]{3}");

  /**
   * A short description of a request that is safe to give a model: the status in plain words, the
   * amount, the merchant or vendor, the masked card summary and any decline reason. It never contains
   * a card number (anything that looks like one is removed). The same text as the Python and
   * TypeScript libraries:
   *
   * <pre>
   * Approved: purchase of $195.00 at Staples. card ready ••••4242, $195 limit, Staples. Request 6ec0bd7f-...
   * </pre>
   */
  public static String modelSummary(AgentCardIntent request) {
    if (request == null) {
      return "No payment request.";
    }
    // Free text comes from merchants, people and the server: scrub each piece (never the request id).
    String merchant = text(request.getMerchantName());
    String invoice = text(request.getInvoiceRef());
    AgentCardIntentStatus st = request.getStatus();
    String status = st == null ? "Unknown" : STATUS_WORDS.getOrDefault(st, st.getValue());
    String amount = request.getAmountCents() != null
        ? formatMoney(request.getAmountCents(), request.getCurrency())
        : "an amount";
    String what;
    if (request.getType() == AgentCardIntentType.BILL_PAY) {
      what = "bill payment of " + amount + (invoice != null ? " for invoice " + invoice : "");
    } else if (request.getType() == AgentCardIntentType.SUBSCRIPTION) {
      AgentCardCadence c = request.getCadence();
      String per = c != null
          ? "/" + CADENCE_WORDS.getOrDefault(c, String.valueOf(c.getValue()).toLowerCase(Locale.ROOT))
          : " per cycle";
      what = "subscription of " + amount + per + (merchant != null ? " at " + merchant : "");
    } else {
      what = "purchase of " + amount + (merchant != null ? " at " + merchant : "");
    }
    List<String> parts = new ArrayList<>();
    parts.add(status + ": " + what + ".");
    if (st == AgentCardIntentStatus.APPROVED && request.getType() == AgentCardIntentType.BILL_PAY) {
      parts.add("The payment was sent.");
    }
    String card = text(request.getCardSummary());
    if (card != null) {
      parts.add(card + ".");
    }
    String reason = text(request.getDeclineReason());
    if (reason != null) {
      parts.add("Reason: " + reason + ".");
    }
    if (st == AgentCardIntentStatus.PENDING_APPROVAL) {
      parts.add("A person was asked to approve it.");
    }
    if (request.getId() != null) {
      parts.add("Request " + request.getId() + ".");
    }
    return String.join(" ", parts);
  }

  /**
   * Replaces anything that looks like a card number (13 to 19 digits, single spaces or dashes allowed)
   * with a placeholder. Digits inside a longer token, such as an id, are left alone.
   */
  public static String scrubCardNumbers(String text) {
    return text == null ? null : CARD_NUMBER.matcher(text).replaceAll("[card number removed]");
  }

  /**
   * {@code $195.00} for {@code (19500, "usd")}; {@code null} currency means usd. Formats like an en-US
   * browser: the currency's symbol and decimals, else its code ({@code XYZ 195.00}).
   */
  public static String formatMoney(long cents, String currency) {
    String code = (currency == null || currency.isEmpty() ? "usd" : currency).toUpperCase(Locale.ROOT);
    BigDecimal value = BigDecimal.valueOf(cents, 2);
    if (!CURRENCY_CODE.matcher(code).matches()) {
      return value.toPlainString() + " " + code;
    }
    try {
      Currency c = Currency.getInstance(code);
      NumberFormat f = NumberFormat.getCurrencyInstance(Locale.US);
      f.setCurrency(c);
      f.setRoundingMode(RoundingMode.HALF_UP);
      return f.format(value);
    } catch (IllegalArgumentException unknown) {
      // A well-formed code with no symbol: the code, a no-break space, then the amount.
      NumberFormat f = NumberFormat.getNumberInstance(Locale.US);
      f.setMinimumFractionDigits(2);
      f.setMaximumFractionDigits(2);
      f.setRoundingMode(RoundingMode.HALF_UP);
      return code + "\u00a0" + f.format(value);
    }
  }

  private static String text(String v) {
    return v == null || v.isEmpty() ? null : scrubCardNumbers(TRAILING_DOTS.matcher(v.trim()).replaceAll(""));
  }

  private static AgentCardIntent intent(AgentCardIntentResponse response) {
    return response == null ? null : response.getRequest();
  }

  static UUID uuid(String value, String name) {
    Objects.requireNonNull(value, name);
    try {
      return UUID.fromString(value.trim());
    } catch (IllegalArgumentException e) {
      throw new IllegalArgumentException(name + " must be an Autessa id (a UUID), got: " + value, e);
    }
  }
}
