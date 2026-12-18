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

import static com.autessa.cards.CheckoutFiller.CheckoutField.CVC;
import static com.autessa.cards.CheckoutFiller.CheckoutField.EXPIRY;
import static com.autessa.cards.CheckoutFiller.CheckoutField.EXP_MONTH;
import static com.autessa.cards.CheckoutFiller.CheckoutField.EXP_YEAR;
import static com.autessa.cards.CheckoutFiller.CheckoutField.NAME;
import static com.autessa.cards.CheckoutFiller.CheckoutField.NUMBER;
import static com.autessa.cards.CheckoutFiller.CheckoutField.POSTAL_CODE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.autessa.generated.model.AgentCardDetails;
import com.microsoft.playwright.Frame;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CheckoutFillerTest {

  /** A field on the fake page; {@code options} makes it a select. */
  private static final class Field {
    final List<String> options;
    final boolean visible;
    String value;

    Field(boolean visible, String... options) {
      this.visible = visible;
      this.options = List.of(options);
    }
  }

  private static CardDetails card() {
    return CardDetails.of(
        new AgentCardDetails().number("4242424242424242").cvc("123").expMonth(7).expYear(2029).cardholderName("Acme LLC").billingPostalCode("98101"));
  }

  @SafeVarargs
  private static Page page(Map<String, Field>... frames) {
    List<Frame> list = Arrays.stream(frames).map(CheckoutFillerTest::frame).toList();
    return fake(Page.class, (p, m, a) -> {
      if (m.getName().equals("frames")) return list;
      throw new UnsupportedOperationException(m.getName());
    });
  }

  private static Frame frame(Map<String, Field> fields) {
    return fake(Frame.class, (p, m, a) -> {
      if (!m.getName().equals("locator")) throw new UnsupportedOperationException(m.getName());
      if (fields == null) throw new PlaywrightException("Frame was detached");
      return locator(fields.get((String) a[0]));
    });
  }

  private static Locator locator(Field f) {
    return fake(Locator.class, (p, m, a) -> {
      switch (m.getName()) {
        case "first":
          return p;
        case "count":
          return f == null ? 0 : 1;
        case "isVisible":
          return f.visible;
        case "isEditable":
          return true;
        case "fill":
          if (!f.options.isEmpty()) throw new PlaywrightException("Element is not an <input>");
          f.value = (String) a[0];
          return null;
        case "selectOption":
          if (!f.options.contains((String) a[0])) throw new PlaywrightException("No such option");
          f.value = (String) a[0];
          return List.of(f.value);
        default:
          throw new UnsupportedOperationException(m.getName());
      }
    });
  }

  private static <T> T fake(Class<T> type, InvocationHandler h) {
    return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, h));
  }

  @Test
  void fillsThePageAndItsFrames() {
    Field number = new Field(true);
    Field expiry = new Field(true);
    Field cvc = new Field(true);
    Field hidden = new Field(false);
    Field name = new Field(true);
    CheckoutFiller.Result r = CheckoutFiller.fill(
        page(
            Map.of("input[autocomplete=\"cc-name\"]", hidden, "input[name=\"ccname\"]", name),
            null,
            Map.of("input[name=\"cardnumber\"]", number, "input[name=\"exp-date\"]", expiry, "input[name=\"cvc\"]", cvc)),
        card());
    assertEquals(List.of(NUMBER, EXPIRY, CVC, NAME), r.filled());
    assertEquals(List.of(POSTAL_CODE), r.missing());
    assertEquals("4242424242424242", number.value);
    assertEquals("07/29", expiry.value);
    assertEquals("123", cvc.value);
    assertEquals("Acme LLC", name.value);
    assertFalse(r.toString().contains("4242"));
  }

  @Test
  void picksSeparateMonthAndYearFromSelects() {
    Field month = new Field(true, "1", "7");
    Field year = new Field(true, "28", "29");
    Map<String, Field> fields = new HashMap<>();
    fields.put("[autocomplete=\"cc-exp-month\"]", month);
    fields.put("[autocomplete=\"cc-exp-year\"]", year);
    fields.put("#card", new Field(true));
    CheckoutFiller.Result r = CheckoutFiller.fill(page(fields), card(), Map.of(NUMBER, List.of("#card")));
    assertEquals(List.of(NUMBER, EXP_MONTH, EXP_YEAR), r.filled());
    assertEquals("7", month.value);
    assertEquals("29", year.value);
    fields.remove("[autocomplete=\"cc-exp-year\"]");
    assertEquals(List.of(NUMBER, EXPIRY, CVC, NAME, POSTAL_CODE), CheckoutFiller.fill(page(fields), card()).missing());
  }
}
