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

import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Fills a checkout page with an approved Agent Card, from code, so the card number never reaches a
 * model.
 *
 * <pre>{@code
 * CardDetails card = cards.cardDetails(request.getId().toString());
 * CheckoutFiller.Result r = CheckoutFiller.fill(page, card);
 * if (r.missing().isEmpty()) page.getByText("Pay").click();
 * }</pre>
 *
 * <p>Needs {@code com.microsoft.playwright:playwright} in your project; autessa-cards does not bring
 * it in. It looks in the page and in every frame, so the card fields of common payment forms that sit
 * in their own iframe are found too. Values are never logged, returned or put in an error.
 */
public final class CheckoutFiller {

  /** The fields {@link #fill} knows. */
  public enum CheckoutField {
    NUMBER,
    EXPIRY,
    EXP_MONTH,
    EXP_YEAR,
    CVC,
    NAME,
    POSTAL_CODE
  }

  /**
   * What was filled.
   *
   * @param filled the fields that were filled (names only, never values)
   * @param missing fields that have a value on the card but weren't found. Expiry counts once, as
   *     {@code EXPIRY}
   */
  public record Result(List<CheckoutField> filled, List<CheckoutField> missing) {}

  /** The built-in selectors, most specific first: autocomplete hints, then the names common payment forms use. */
  public static final Map<CheckoutField, List<String>> DEFAULT_SELECTORS = defaults();

  private static final double EDITABLE_TIMEOUT_MS = 1000;
  private static final double FILL_TIMEOUT_MS = 2000;

  private CheckoutFiller() {}

  /** Fills the page with the built-in selectors. See {@link #fill(Page, CardDetails, Map)}. */
  public static Result fill(Page page, CardDetails card) {
    return fill(page, card, Map.of());
  }

  /**
   * Fills the card number, expiry, security code, cardholder name and billing postal code. Fields
   * without a value on the card are skipped. A field the page doesn't have is listed in {@link
   * Result#missing()}; nothing is thrown for it, so check {@code missing} before you submit.
   *
   * @param selectors CSS selectors to use for a field instead of the built-in ones, tried in every frame
   */
  public static Result fill(Page page, CardDetails card, Map<CheckoutField, List<String>> selectors) {
    Objects.requireNonNull(page, "page");
    Objects.requireNonNull(card, "card");
    Objects.requireNonNull(selectors, "selectors");
    Filler f = new Filler(page, selectors);
    f.fillOrMiss(CheckoutField.NUMBER, card.number());
    if (card.expMonth() != null && card.expYear() != null) {
      String mm = String.format("%02d", card.expMonth());
      String yyyy = String.valueOf(card.expYear());
      String yy = yyyy.substring(Math.max(0, yyyy.length() - 2));
      // One "MM / YY" box, or separate month and year fields.
      if (!f.fill(CheckoutField.EXPIRY, mm + "/" + yy)) {
        boolean month = f.fill(CheckoutField.EXP_MONTH, mm, String.valueOf(card.expMonth()));
        boolean year = f.fill(CheckoutField.EXP_YEAR, yyyy, yy);
        if (!month || !year) f.missing.add(CheckoutField.EXPIRY);
      }
    }
    f.fillOrMiss(CheckoutField.CVC, card.cvc());
    f.fillOrMiss(CheckoutField.NAME, card.cardholderName());
    f.fillOrMiss(CheckoutField.POSTAL_CODE, card.billingPostalCode());
    return new Result(List.copyOf(f.filled), List.copyOf(f.missing));
  }

  private static final class Filler {
    private final Page page;
    private final Map<CheckoutField, List<String>> selectors;
    private final List<CheckoutField> filled = new ArrayList<>();
    private final List<CheckoutField> missing = new ArrayList<>();

    Filler(Page page, Map<CheckoutField, List<String>> selectors) {
      this.page = page;
      this.selectors = selectors;
    }

    void fillOrMiss(CheckoutField field, String value) {
      if (value != null && !value.isEmpty() && !fill(field, value)) missing.add(field);
    }

    /** {@code values} are spellings of the same value, for a select (07, then 7). */
    boolean fill(CheckoutField field, String... values) {
      Locator target = find(selectors.getOrDefault(field, DEFAULT_SELECTORS.get(field)));
      if (target == null || !setValue(target, values)) return false;
      filled.add(field);
      return true;
    }

    /** The first visible, editable match across the page and every frame. */
    private Locator find(List<String> candidates) {
      List<Frame> frames = page.frames();
      for (String selector : candidates) {
        for (Frame frame : frames) {
          try {
            Locator l = frame.locator(selector).first();
            if (l.count() > 0
                && l.isVisible()
                && l.isEditable(new Locator.IsEditableOptions().setTimeout(EDITABLE_TIMEOUT_MS))) {
              return l;
            }
          } catch (PlaywrightException e) {
            // A frame that went away, or a selector this engine can't read: try the next one.
          }
        }
      }
      return null;
    }

    private static boolean setValue(Locator l, String[] values) {
      try {
        l.fill(values[0], new Locator.FillOptions().setTimeout(FILL_TIMEOUT_MS));
        return true;
      } catch (PlaywrightException e) {
        // Not a text box: most likely a select (expiry month or year).
      }
      for (String value : values) {
        try {
          l.selectOption(value, new Locator.SelectOptionOptions().setTimeout(FILL_TIMEOUT_MS));
          return true;
        } catch (PlaywrightException e) {
          // Try the next spelling.
        }
      }
      return false;
    }
  }

  private static Map<CheckoutField, List<String>> defaults() {
    Map<CheckoutField, List<String>> m = new EnumMap<>(CheckoutField.class);
    m.put(
        CheckoutField.NUMBER,
        List.of(
            "input[autocomplete=\"cc-number\"]",
            "input[name=\"cardnumber\"]",
            "input[data-elements-stable-field-name=\"cardNumber\"]",
            "input#credit-card-number",
            "input[data-fieldtype=\"encryptedCardNumber\"]",
            "input[name=\"cardNumber\"]",
            "input[name=\"card_number\"]",
            "input[name=\"card-number\"]",
            "input[id*=\"cardnumber\" i]",
            "input[id*=\"card-number\" i]",
            "input[id*=\"card_number\" i]",
            "input[placeholder*=\"card number\" i]",
            "input[aria-label*=\"card number\" i]"));
    m.put(
        CheckoutField.EXPIRY,
        List.of(
            "input[autocomplete=\"cc-exp\"]",
            "input[name=\"exp-date\"]",
            "input[data-elements-stable-field-name=\"cardExpiry\"]",
            "input#expiration",
            "input[data-fieldtype=\"encryptedExpiryDate\"]",
            "input[name=\"expiry\"]",
            "input[name=\"cardExpiry\"]",
            "input[id*=\"expiry\" i]",
            "input[id*=\"exp-date\" i]",
            "input[placeholder*=\"MM / YY\" i]",
            "input[placeholder*=\"MM/YY\" i]",
            "input[aria-label*=\"expiration\" i]"));
    m.put(
        CheckoutField.EXP_MONTH,
        List.of(
            "[autocomplete=\"cc-exp-month\"]",
            "input[data-fieldtype=\"encryptedExpiryMonth\"]",
            "select[name*=\"exp_month\" i]",
            "select[name*=\"expmonth\" i]",
            "select[name*=\"expiry_month\" i]",
            "input[name*=\"exp_month\" i]",
            "input[name*=\"expmonth\" i]"));
    m.put(
        CheckoutField.EXP_YEAR,
        List.of(
            "[autocomplete=\"cc-exp-year\"]",
            "input[data-fieldtype=\"encryptedExpiryYear\"]",
            "select[name*=\"exp_year\" i]",
            "select[name*=\"expyear\" i]",
            "select[name*=\"expiry_year\" i]",
            "input[name*=\"exp_year\" i]",
            "input[name*=\"expyear\" i]"));
    m.put(
        CheckoutField.CVC,
        List.of(
            "input[autocomplete=\"cc-csc\"]",
            "input[name=\"cvc\"]",
            "input[data-elements-stable-field-name=\"cardCvc\"]",
            "input#cvv",
            "input[data-fieldtype=\"encryptedSecurityCode\"]",
            "input[name=\"cvv\"]",
            "input[name=\"cvv2\"]",
            "input[name=\"securityCode\"]",
            "input[name=\"security_code\"]",
            "input[id*=\"cvc\" i]",
            "input[id*=\"cvv\" i]",
            "input[placeholder*=\"CVC\" i]",
            "input[placeholder*=\"CVV\" i]",
            "input[aria-label*=\"security code\" i]"));
    m.put(
        CheckoutField.NAME,
        List.of(
            "input[autocomplete=\"cc-name\"]",
            "input[name=\"ccname\"]",
            "input#cardholder-name",
            "input[name=\"cardholderName\"]",
            "input[name=\"cardholder_name\"]",
            "input[name=\"nameOnCard\"]",
            "input[name=\"name_on_card\"]",
            "input[id*=\"cardholder\" i]",
            "input[placeholder*=\"name on card\" i]",
            "input[aria-label*=\"name on card\" i]"));
    m.put(
        CheckoutField.POSTAL_CODE,
        List.of(
            "input[name=\"postal\"]",
            "input[data-elements-stable-field-name=\"postalCode\"]",
            "input#postal-code",
            "input[autocomplete=\"billing postal-code\"]",
            "input[autocomplete=\"postal-code\"]",
            "input[name=\"postalCode\"]",
            "input[name=\"postal_code\"]",
            "input[name=\"zip\"]",
            "input[name=\"zipCode\"]",
            "input[name=\"billingPostalCode\"]"));
    return Collections.unmodifiableMap(m);
  }
}
