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
package com.autessa.bank;

import java.util.List;

/**
 * One page of transfer events.
 *
 * @param nextAfterId pass it back as {@code afterId} to read on from here
 */
public record PaymentTransferEventsPage(List<PaymentTransferEvent> events, long nextAfterId) {

  public PaymentTransferEventsPage {
    events = events == null ? List.of() : List.copyOf(events);
  }
}
