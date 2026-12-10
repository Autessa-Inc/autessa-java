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

import com.autessa.generated.model.AgentCardCreateIntentRequest;
import com.autessa.generated.model.AgentCardIntentType;
import com.autessa.generated.model.AgentCardItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A one-time buy for {@link AutessaCards#requestPurchase}. Once approved, a single-use card locked to
 * the merchant and amount is ready.
 *
 * <pre>{@code
 * PurchaseRequest.of(cardId, "Staples", 19_500)
 *     .item("Printer paper, 10 reams", 1, 19_500L)
 *     .reason("Office restock for March")
 * }</pre>
 */
public final class PurchaseRequest {

  private final String cardId;
  private final String merchant;
  private final long amountCents;
  private final List<AgentCardItem> items = new ArrayList<>();
  private String reason;
  private String merchantUrl;
  private String category;
  private String currency;

  private PurchaseRequest(String cardId, String merchant, long amountCents) {
    this.cardId = Objects.requireNonNull(cardId, "cardId");
    this.merchant = Objects.requireNonNull(merchant, "merchant");
    this.amountCents = amountCents;
  }

  /**
   * @param cardId one of your key's cards ({@link AutessaCards#listCards})
   * @param merchant the store, as it will appear on the charge
   * @param amountCents the total, in cents
   */
  public static PurchaseRequest of(String cardId, String merchant, long amountCents) {
    return new PurchaseRequest(cardId, merchant, amountCents);
  }

  /** Adds the items being bought. */
  public PurchaseRequest items(List<AgentCardItem> items) {
    this.items.addAll(Objects.requireNonNull(items, "items"));
    return this;
  }

  /** Adds one item. {@code quantity} and {@code unitPriceCents} may be {@code null}. */
  public PurchaseRequest item(String name, Integer quantity, Long unitPriceCents) {
    this.items.add(new AgentCardItem().name(name).quantity(quantity).unitPriceCents(unitPriceCents));
    return this;
  }

  /** Why the agent is paying. Approvers and the AI review see it. */
  public PurchaseRequest reason(String reason) {
    this.reason = reason;
    return this;
  }

  public PurchaseRequest merchantUrl(String merchantUrl) {
    this.merchantUrl = merchantUrl;
    return this;
  }

  /** A spending category suggestion; the AI review may file it differently. */
  public PurchaseRequest category(String category) {
    this.category = category;
    return this;
  }

  /** Three-letter currency code. Default usd. */
  public PurchaseRequest currency(String currency) {
    this.currency = currency;
    return this;
  }

  AgentCardCreateIntentRequest toRequest() {
    return new AgentCardCreateIntentRequest()
        .cardId(AutessaCards.uuid(cardId, "cardId"))
        .type(AgentCardIntentType.PURCHASE)
        .merchantName(merchant)
        .merchantUrl(merchantUrl)
        .amountCents(amountCents)
        .currency(currency)
        .items(items.isEmpty() ? null : List.copyOf(items))
        .reason(reason)
        .category(category);
  }
}
