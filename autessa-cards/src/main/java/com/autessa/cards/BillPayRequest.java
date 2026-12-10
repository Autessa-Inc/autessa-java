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
import java.util.Objects;

/**
 * A bank transfer to a vendor from the balance, for {@link AutessaCards#payBill}.
 *
 * <pre>{@code
 * BillPayRequest.of(cardId, vendorId, 120_000).invoiceRef("INV-2041").reason("March cleaning")
 * }</pre>
 */
public final class BillPayRequest {

  private final String cardId;
  private final String vendorId;
  private final long amountCents;
  private String invoiceRef;
  private String reason;
  private String invoiceText;
  private String category;
  private String currency;

  private BillPayRequest(String cardId, String vendorId, long amountCents) {
    this.cardId = Objects.requireNonNull(cardId, "cardId");
    this.vendorId = Objects.requireNonNull(vendorId, "vendorId");
    this.amountCents = amountCents;
  }

  /**
   * @param cardId one of your key's cards with bill pay turned on ({@link AutessaCards#listCards})
   * @param vendorId the vendor ({@link AutessaCards#vendors})
   * @param amountCents the amount, in cents
   */
  public static BillPayRequest of(String cardId, String vendorId, long amountCents) {
    return new BillPayRequest(cardId, vendorId, amountCents);
  }

  /** The invoice number. Autessa uses it to catch a bill paid twice. */
  public BillPayRequest invoiceRef(String invoiceRef) {
    this.invoiceRef = invoiceRef;
    return this;
  }

  /** Why the agent is paying. Approvers and the AI review see it. */
  public BillPayRequest reason(String reason) {
    this.reason = reason;
    return this;
  }

  /** The invoice's text, for the AI review. */
  public BillPayRequest invoiceText(String invoiceText) {
    this.invoiceText = invoiceText;
    return this;
  }

  /** A spending category suggestion; the AI review may file it differently. */
  public BillPayRequest category(String category) {
    this.category = category;
    return this;
  }

  /** Three-letter currency code. Default usd. */
  public BillPayRequest currency(String currency) {
    this.currency = currency;
    return this;
  }

  AgentCardCreateIntentRequest toRequest() {
    return new AgentCardCreateIntentRequest()
        .cardId(AutessaCards.uuid(cardId, "cardId"))
        .type(AgentCardIntentType.BILL_PAY)
        .vendorId(AutessaCards.uuid(vendorId, "vendorId"))
        .amountCents(amountCents)
        .currency(currency)
        .invoiceRef(invoiceRef)
        .invoiceText(invoiceText)
        .reason(reason)
        .category(category);
  }
}
