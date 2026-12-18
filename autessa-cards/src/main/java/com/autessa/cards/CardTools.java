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

import com.autessa.generated.model.AgentCard;
import com.autessa.generated.model.AgentCardBalance;
import com.autessa.generated.model.AgentCardCadence;
import com.autessa.generated.model.AgentCardIntent;
import com.autessa.generated.model.AgentCardIntentStatus;
import com.autessa.generated.model.AgentCardIntentType;
import com.autessa.generated.model.AgentCardVendor;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Agent Cards as model tools, in no particular framework: the same nine tools, with the same answers,
 * as the Python and TypeScript libraries. Every answer is short plain text built from masked
 * summaries, so no tool ever returns a card number or security code.
 *
 * <pre>{@code
 * for (CardTool tool : CardTools.of(AutessaCards.fromEnv())) {
 *   register(tool.name(), tool.description(), tool.inputSchema(), tool::run);
 * }
 * }</pre>
 */
public final class CardTools {

  /** The tool names, in the order {@link #of(AutessaCards)} returns them. */
  public static final List<String> NAMES =
      List.of(
          "request_purchase",
          "request_subscription",
          "pay_bill",
          "check_payment_request",
          "cancel_payment_request",
          "list_payment_cards",
          "card_balance",
          "list_vendors",
          "propose_vendor");

  private static final String NEVER_SHOWN =
      "You never see the card number: approved card details go straight to the checkout code.";
  private static final List<String> CADENCES = List.of("WEEKLY", "MONTHLY", "QUARTERLY", "YEARLY");

  private final AutessaCards cards;
  private final Options options;

  private CardTools(AutessaCards cards, Options options) {
    this.cards = cards;
    this.options = options;
  }

  /** Every tool, with the default options. */
  public static List<CardTool> of(AutessaCards cards) {
    return of(cards, new Options());
  }

  public static List<CardTool> of(AutessaCards cards, Options options) {
    Objects.requireNonNull(cards, "cards");
    Objects.requireNonNull(options, "options");
    return new CardTools(cards, options)
        .all().stream()
            .filter(t -> options.only == null || options.only.contains(t.name()))
            .filter(t -> !options.exclude.contains(t.name()))
            .toList();
  }

  /** Which tools to give the model, and how they behave. */
  public static final class Options {

    private String cardId;
    private Duration checkWait = Duration.ofSeconds(60);
    private List<String> only;
    private List<String> exclude = List.of();

    /** The card to use when the model doesn't name one. Default: the key's only card, if it has exactly one. */
    public Options cardId(String cardId) {
      this.cardId = cardId;
      return this;
    }

    /**
     * How long {@code check_payment_request} waits for a person's decision before it tells the model
     * to check again. Default 60 seconds.
     */
    public Options checkWait(Duration checkWait) {
      Objects.requireNonNull(checkWait, "checkWait");
      this.checkWait = checkWait.isNegative() ? Duration.ZERO : checkWait;
      return this;
    }

    /** Only these tools. */
    public Options only(String... names) {
      this.only = List.of(names);
      return this;
    }

    /** Leave these tools out. */
    public Options exclude(String... names) {
      this.exclude = List.of(names);
      return this;
    }
  }

  private List<CardTool> all() {
    return List.of(
        tool(
            "request_purchase",
            "Ask to make a purchase",
            "Ask to buy something once. Autessa checks it against the card's limits and your company's rules, and may ask a person to approve it. "
                + "If approved, a single-use card locked to this merchant and amount is ready for checkout. "
                + NEVER_SHOWN + " Amounts are in cents.",
            schema(
                List.of("merchant", "amountCents", "reason"),
                "merchant", text("The store, as it will appear on the charge."),
                "amountCents", cents("The total in cents, including tax and shipping (1950 is $19.50)."),
                "reason", text("Why you are buying it. People approving it read this."),
                "items", itemsSchema(),
                "merchantUrl", text("The store's website."),
                "category", text("A spending category, for example \"office supplies\"."),
                "cardId", cardIdSchema()),
            false,
            this::requestPurchase),
        tool(
            "request_subscription",
            "Ask to start a subscription",
            "Ask to start a recurring payment with a merchant. If approved, a reusable card locked to this merchant is ready for checkout, and renewals at or under the approved price go through. "
                + NEVER_SHOWN + " Amounts are in cents.",
            schema(
                List.of("merchant", "amountPerCycleCents", "cadence", "reason"),
                "merchant", text("The merchant, as it will appear on the charge."),
                "amountPerCycleCents", cents("The price per cycle in cents (1500 is $15.00)."),
                "cadence", map("type", "string", "enum", CADENCES, "description", "How often it renews."),
                "reason", text("Why it is needed. People approving it read this."),
                "merchantUrl", text("The merchant's website."),
                "category", text("A spending category, for example \"software\"."),
                "cardId", cardIdSchema()),
            false,
            this::requestSubscription),
        tool(
            "pay_bill",
            "Ask to pay a bill",
            "Ask to pay a vendor's invoice by bank transfer from the company balance. The vendor must be one from list_vendors. "
                + "Autessa checks it (limits, duplicate invoices, new vendors) and may ask a person to approve it. Amounts are in cents.",
            schema(
                List.of("vendorId", "amountCents", "invoiceRef"),
                "vendorId", text("The vendor, from list_vendors."),
                "amountCents", cents("The amount in cents (42000 is $420.00)."),
                "invoiceRef", text("The invoice number. Used to catch paying the same bill twice."),
                "reason", text("What the bill is for. People approving it read this."),
                "invoiceText", text("The invoice's text, if you have it, for the review."),
                "cardId", cardIdSchema()),
            false,
            this::payBill),
        tool(
            "check_payment_request",
            "Check a payment request",
            "Check a payment request, waiting a while for a person to decide if it is still pending. If it is still waiting when this returns, call it again to keep waiting.",
            schema(List.of("requestId"), "requestId", requestIdSchema()),
            true,
            this::checkRequest),
        tool(
            "cancel_payment_request",
            "Cancel a payment request",
            "Withdraw a payment request you no longer need, or end a subscription.",
            schema(List.of("requestId"), "requestId", requestIdSchema()),
            false,
            args -> AutessaCards.modelSummary(cards.cancel(required(args, "requestId")))),
        tool(
            "list_payment_cards",
            "List payment cards",
            "List the Agent Cards you may pay with, with their limits. Card numbers are never shown.",
            schema(List.of()),
            true,
            args -> listCards()),
        tool(
            "card_balance",
            "Check a card\u2019s balance",
            "How much a card can pay right now: the company balance, limited by the card's caps.",
            schema(List.of(), "cardId", cardIdSchema()),
            true,
            args -> balanceText(cards.balance(cardIdFor(args)))),
        tool(
            "list_vendors",
            "List bill-pay vendors",
            "List the vendors pay_bill can pay. Bank details show only their last 4 digits.",
            schema(List.of()),
            true,
            args -> listVendors()),
        tool(
            "propose_vendor",
            "Suggest a new vendor",
            "Suggest a new bill-pay vendor by name when the one you need is not in list_vendors. A person adds its bank details before it can be paid, and its first payment always needs a person's approval.",
            schema(List.of("name"), "name", text("The vendor's business name.")),
            false,
            this::proposeVendor));
  }

  private String requestPurchase(Map<String, ?> args) {
    PurchaseRequest request =
        PurchaseRequest.of(cardIdFor(args), required(args, "merchant"), amount(args, "amountCents"))
            .reason(required(args, "reason"));
    if (args.get("items") instanceof Collection<?> items) {
      for (Object item : items) addItem(request, item);
    }
    String url = optional(args, "merchantUrl");
    if (url != null) request.merchantUrl(url);
    String category = optional(args, "category");
    if (category != null) request.category(category);
    return answer(cards.requestPurchase(request));
  }

  private static void addItem(PurchaseRequest request, Object item) {
    if (!(item instanceof Map<?, ?> m)) {
      request.item(String.valueOf(item), null, null);
      return;
    }
    if (!(m.get("name") instanceof String name)) throw new IllegalArgumentException("Every item needs a \"name\".");
    Integer quantity = m.get("quantity") instanceof Number n ? (Integer) n.intValue() : null;
    Long unitPrice = m.get("unitPriceCents") instanceof Number n ? (Long) n.longValue() : null;
    request.item(name, quantity, unitPrice);
  }

  private String requestSubscription(Map<String, ?> args) {
    String cadence = required(args, "cadence").toUpperCase(Locale.ROOT);
    if (!CADENCES.contains(cadence)) {
      throw new IllegalArgumentException("\"cadence\" must be WEEKLY, MONTHLY, QUARTERLY or YEARLY.");
    }
    SubscriptionRequest request =
        SubscriptionRequest.of(
                cardIdFor(args),
                required(args, "merchant"),
                amount(args, "amountPerCycleCents"),
                AgentCardCadence.fromValue(cadence))
            .reason(required(args, "reason"));
    String url = optional(args, "merchantUrl");
    if (url != null) request.merchantUrl(url);
    String category = optional(args, "category");
    if (category != null) request.category(category);
    return answer(cards.requestSubscription(request));
  }

  private String payBill(Map<String, ?> args) {
    BillPayRequest request =
        BillPayRequest.of(cardIdFor(args), required(args, "vendorId"), amount(args, "amountCents"))
            .invoiceRef(required(args, "invoiceRef"));
    String reason = optional(args, "reason");
    if (reason != null) request.reason(reason);
    String invoiceText = optional(args, "invoiceText");
    if (invoiceText != null) request.invoiceText(invoiceText);
    return answer(cards.payBill(request));
  }

  private String checkRequest(Map<String, ?> args) {
    AgentCardIntent r = cards.latest(required(args, "requestId"), options.checkWait);
    if (!AutessaCards.isDecided(r)) {
      return AutessaCards.modelSummary(r)
          + " It is still waiting: call check_payment_request again with the same request id.";
    }
    return answer(r);
  }

  private String listCards() {
    List<AgentCard> list = cards.listCards();
    if (list.isEmpty()) return "No cards. Ask a company admin to bind an Agent Card to this key.";
    return "Cards you may pay with:\n" + String.join("\n", list.stream().map(CardTools::cardLine).toList());
  }

  private String listVendors() {
    List<AgentCardVendor> list = cards.vendors();
    if (list.isEmpty()) return "No vendors yet. Suggest one with propose_vendor.";
    return "Vendors:\n" + String.join("\n", list.stream().map(CardTools::vendorLine).toList());
  }

  private String proposeVendor(Map<String, ?> args) {
    AgentCardVendor v = cards.proposeVendor(required(args, "name"));
    return "Suggested " + or(v.getName(), "the vendor") + " (id " + v.getId()
        + "). A person must add its bank details before pay_bill can pay it; its first payment needs a person's approval.";
  }

  private String cardIdFor(Map<String, ?> args) {
    String given = optional(args, "cardId");
    if (given != null) return given;
    if (options.cardId != null) return options.cardId;
    List<AgentCard> open = cards.listCards().stream().filter(c -> !"CLOSED".equals(String.valueOf(c.getStatus()))).toList();
    if (open.size() == 1 && open.get(0).getId() != null) return open.get(0).getId().toString();
    throw new IllegalArgumentException(
        open.isEmpty()
            ? "This key has no cards. Ask a company admin to bind an Agent Card to it."
            : "This key has more than one card: pass \"cardId\" (see list_payment_cards).");
  }

  /** The request's summary, and what the model should do next. */
  private static String answer(AgentCardIntent r) {
    String next = "";
    if (!AutessaCards.isDecided(r)) {
      next = " Call check_payment_request with this request id to wait for the decision.";
    } else if (r.getStatus() == AgentCardIntentStatus.APPROVED && r.getType() != AgentCardIntentType.BILL_PAY) {
      next = " The card is ready for checkout. " + NEVER_SHOWN;
    } else if (r.getStatus() == AgentCardIntentStatus.DECLINED) {
      next = " Do not ask for the same payment again unless something changes; tell the user why it was declined.";
    }
    return AutessaCards.modelSummary(r) + next;
  }

  private static String cardLine(AgentCard c) {
    List<String> facts = new ArrayList<>();
    facts.add(c.getStatus() == null ? "ACTIVE" : c.getStatus().toString());
    facts.add("REUSABLE".equals(String.valueOf(c.getMode())) ? "reusable card" : "a single-use card per purchase");
    facts.add(Boolean.TRUE.equals(c.getBillPayEnabled()) ? "bill pay on" : "bill pay off");
    addIf(facts, c.getPerPaymentCapCents(), m -> "up to " + m + " per payment");
    addIf(facts, c.getDailyCapCents(), m -> "up to " + m + " a day");
    addIf(facts, c.getMonthlyCapCents(), m -> "up to " + m + " a month");
    addIf(facts, c.getLifetimeCapCents(), m -> "up to " + m + " in total");
    addIf(facts, c.getSpentThisMonthCents(), m -> m + " spent this month");
    addIf(facts, c.getApprovalThresholdCents(), m -> "a person approves payments over " + m);
    if (c.getAllowedMerchants() != null && !c.getAllowedMerchants().isEmpty()) {
      facts.add("only at " + String.join(", ", c.getAllowedMerchants()));
    }
    return "- " + or(c.getName(), "Card") + " (id " + c.getId() + "): " + String.join(", ", facts) + ".";
  }

  private static String balanceText(AgentCardBalance b) {
    List<String> parts = new ArrayList<>();
    long spendable = b.getSpendableCents() == null ? 0 : b.getSpendableCents();
    parts.add("Can pay up to " + money(spendable) + " in one payment right now.");
    List<String> left = new ArrayList<>();
    addIf(left, b.getLeftTodayCents(), m -> m + " today");
    addIf(left, b.getLeftThisMonthCents(), m -> m + " this month");
    addIf(left, b.getLeftLoadedCents(), m -> m + " in total");
    if (!left.isEmpty()) parts.add("Left on the card: " + String.join(", ", left) + ".");
    addIf(parts, b.getPerPaymentCapCents(), m -> "Per-payment cap: " + m + ".");
    addIf(parts, b.getBalanceCents(), m -> "Company balance: " + m + ".");
    return String.join(" ", parts);
  }

  private static String vendorLine(AgentCardVendor v) {
    String status =
        switch (String.valueOf(v.getStatus())) {
          case "PENDING_DETAILS" -> "waiting for a person to add bank details (it can't be paid yet)";
          case "ARCHIVED" -> "archived (it can't be paid)";
          default -> "ready to pay";
        };
    String last4 = v.getAccountLast4();
    return "- " + or(v.getName(), "Vendor") + " (id " + v.getId() + "): " + status
        + (last4 == null || last4.isEmpty() ? "" : ", account \u2022\u2022\u2022\u2022" + last4)
        + (v.getFirstPaidAt() == null ? ", never paid before (the first payment needs a person's approval)" : "")
        + ".";
  }

  private static void addIf(List<String> out, Number cents, Function<String, String> words) {
    if (cents != null) out.add(words.apply(money(cents.longValue())));
  }

  private static String money(long cents) {
    return AutessaCards.formatMoney(cents, null);
  }

  private static String or(String value, String fallback) {
    return value == null ? fallback : value;
  }

  // ---------------------------------------------------------------- arguments

  private static String required(Map<String, ?> args, String name) {
    if (args.get(name) instanceof String s && !s.isBlank()) return s.trim();
    throw new IllegalArgumentException("\"" + name + "\" is required.");
  }

  private static String optional(Map<String, ?> args, String name) {
    Object v = args.get(name);
    if (v == null || "".equals(v)) return null;
    if (v instanceof String s) return s;
    throw new IllegalArgumentException("\"" + name + "\" must be text.");
  }

  private static long amount(Map<String, ?> args, String name) {
    if (args.get(name) instanceof Number n && n.doubleValue() == n.longValue() && n.longValue() > 0) return n.longValue();
    throw new IllegalArgumentException(
        "\"" + name + "\" must be a whole number of cents above 0 (for example 1950 for $19.50).");
  }

  // ---------------------------------------------------------------- schemas

  private static CardTool tool(
      String name, String title, String description, Map<String, Object> schema, boolean readOnly,
      Function<Map<String, ?>, String> run) {
    return new CardTool(name, title, description, schema, readOnly, run);
  }

  private static Map<String, Object> schema(List<String> required, Object... properties) {
    return map("type", "object", "properties", map(properties), "required", required, "additionalProperties", false);
  }

  private static Map<String, Object> text(String description) {
    return map("type", "string", "description", description);
  }

  private static Map<String, Object> cents(String description) {
    return map("type", "integer", "minimum", 1, "description", description);
  }

  private static Map<String, Object> cardIdSchema() {
    return text("The card to pay with, from list_payment_cards. Leave out when there is only one card.");
  }

  private static Map<String, Object> requestIdSchema() {
    return text("The request id that request_purchase, request_subscription or pay_bill returned.");
  }

  private static Map<String, Object> itemsSchema() {
    return map(
        "type", "array",
        "description", "What is being bought.",
        "items", map(
            "type", "object",
            "properties", map(
                "name", map("type", "string"),
                "quantity", map("type", "integer", "minimum", 1),
                "unitPriceCents", map("type", "integer", "minimum", 0)),
            "required", List.of("name")));
  }

  /** An ordered map from key, value, key, value. */
  private static Map<String, Object> map(Object... pairs) {
    Map<String, Object> out = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) out.put((String) pairs[i], pairs[i + 1]);
    return java.util.Collections.unmodifiableMap(out);
  }
}
