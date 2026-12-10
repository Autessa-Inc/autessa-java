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

import com.autessa.generated.model.AgentCardDetails;

/**
 * An approved card, for code that fills a checkout. Never pass it to a model or log the number.
 * {@link #toString()} masks the number and the security code, so logging this object by mistake
 * does not leak them.
 */
public final class CardDetails {

  private final String number;
  private final String cvc;
  private final Integer expMonth;
  private final Integer expYear;
  private final String cardholderName;
  private final String billingPostalCode;
  private final Long limitCents;
  private final String merchant;

  private CardDetails(AgentCardDetails d) {
    this.number = d.getNumber();
    this.cvc = d.getCvc();
    this.expMonth = d.getExpMonth();
    this.expYear = d.getExpYear();
    this.cardholderName = d.getCardholderName();
    this.billingPostalCode = d.getBillingPostalCode();
    this.limitCents = d.getLimitCents();
    this.merchant = d.getMerchant();
  }

  static CardDetails of(AgentCardDetails details) {
    return details == null ? null : new CardDetails(details);
  }

  /** The full card number. */
  public String number() {
    return number;
  }

  /** The security code. */
  public String cvc() {
    return cvc;
  }

  public Integer expMonth() {
    return expMonth;
  }

  public Integer expYear() {
    return expYear;
  }

  public String cardholderName() {
    return cardholderName;
  }

  public String billingPostalCode() {
    return billingPostalCode;
  }

  /** The most this card will charge, in cents. */
  public Long limitCents() {
    return limitCents;
  }

  /** The merchant the card is locked to. */
  public String merchant() {
    return merchant;
  }

  /** The number's last four digits, safe to show. */
  public String last4() {
    return number == null || number.length() < 4 ? null : number.substring(number.length() - 4);
  }

  /** Masked: shows only the last four digits, never the full number or the security code. */
  @Override
  public String toString() {
    String last4 = last4();
    return "CardDetails{number=" + (last4 == null ? "****" : "****" + last4)
        + ", cvc=***"
        + ", expMonth=" + expMonth
        + ", expYear=" + expYear
        + ", cardholderName=" + cardholderName
        + ", billingPostalCode=" + billingPostalCode
        + ", limitCents=" + limitCents
        + ", merchant=" + merchant
        + "}";
  }
}
