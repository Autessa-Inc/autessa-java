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

import com.autessa.generated.model.AgentCardCadence;
import com.autessa.generated.model.AgentCardCreateIntentRequest;
import com.autessa.generated.model.AgentCardIntentType;
import com.autessa.generated.model.AgentCardItem;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A recurring payment for {@link AutessaCards#requestSubscription}. Once approved, a reusable card
 * locked to the merchant is ready; renewals at or under the approved price go through.
 *
 * <pre>{@code
 * SubscriptionRequest.of(cardId, "Figma", 4_500, AgentCardCadence.MONTHLY).reason("Design seat for the new hire")
 * }</pre>
 */
public final class SubscriptionRequest {

  private final String cardId;
  private final String merchant;
  private final long amountPerCycleCents;
  private final AgentCardCadence cadence;
  private final List<AgentCardItem> items = new ArrayList<>();
  private String reason;
  private String merchantUrl;
  private String category;
  private String currency;

  private SubscriptionRequest(String cardId, String merchant, long amountPerCycleCents, AgentCardCadence cadence) {
    this.cardId = Objects.requireNonNull(cardId, "cardId");
    this.merchant = Objects.requireNonNull(merchant, "merchant");
    this.amountPerCycleCents = amountPerCycleCents;
    this.cadence = Objects.requireNonNull(cadence, "cadence");
  }

  /**
   * @param cardId one of your key's cards ({@link AutessaCards#listCards})
   * @param merchant the service, as it will appear on the charge
   * @param amountPerCycleCents the price of one cycle, in cents
   * @param cadence WEEKLY, MONTHLY, QUARTERLY or YEARLY
   */
  public static SubscriptionRequest of(
      String cardId, String merchant, long amountPerCycleCents, AgentCardCadence cadence) {
    return new SubscriptionRequest(cardId, merchant, amountPerCycleCents, cadence);
  }

  public SubscriptionRequest items(List<AgentCardItem> items) {
    this.items.addAll(Objects.requireNonNull(items, "items"));
    return this;
  }

  /** Adds one item. {@code quantity} and {@code unitPriceCents} may be {@code null}. */
  public SubscriptionRequest item(String name, Integer quantity, Long unitPriceCents) {
    this.items.add(new AgentCardItem().name(name).quantity(quantity).unitPriceCents(unitPriceCents));
    return this;
  }

  /** Why the agent is subscribing. Approvers and the AI review see it. */
  public SubscriptionRequest reason(String reason) {
    this.reason = reason;
    return this;
  }

  public SubscriptionRequest merchantUrl(String merchantUrl) {
    this.merchantUrl = merchantUrl;
    return this;
  }

  /** A spending category suggestion; the AI review may file it differently. */
  public SubscriptionRequest category(String category) {
    this.category = category;
    return this;
  }

  /** Three-letter currency code. Default usd. */
  public SubscriptionRequest currency(String currency) {
    this.currency = currency;
    return this;
  }

  AgentCardCreateIntentRequest toRequest() {
    return new AgentCardCreateIntentRequest()
        .cardId(AutessaCards.uuid(cardId, "cardId"))
        .type(AgentCardIntentType.SUBSCRIPTION)
        .merchantName(merchant)
        .merchantUrl(merchantUrl)
        .amountCents(amountPerCycleCents)
        .cadence(cadence)
        .currency(currency)
        .items(items.isEmpty() ? null : List.copyOf(items))
        .reason(reason)
        .category(category);
  }
}
