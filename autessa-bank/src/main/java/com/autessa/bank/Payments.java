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

import com.autessa.core.AutessaClient;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads the transfers on the bank connections the caller may use.
 *
 * <pre>{@code
 * Payments payments = Payments.fromEnv();
 * List<PaymentTransfer> recent = payments.transfers().list(20);
 * }</pre>
 *
 * <p>Moving money is never an API call: it is {@code payments.*} in a tool's script, so there is no
 * create here.
 */
public final class Payments {

  private final Transfers transfers;

  public Payments(AutessaClient client) {
    this.transfers = new Transfers(Objects.requireNonNull(client, "client").forFeature("payments"));
  }

  public static Payments fromEnv() {
    return new Payments(AutessaClient.fromEnv());
  }

  public Transfers transfers() {
    return transfers;
  }

  /** The transfers on the connections the caller may use. */
  public static final class Transfers {

    private final AutessaClient client;

    private Transfers(AutessaClient client) {
      this.client = client;
    }

    /** The newest 50 transfers. */
    public List<PaymentTransfer> list() {
      return list(null);
    }

    /** Transfers, newest first. {@code limit} is 1 to 200, or {@code null} for 50. */
    public List<PaymentTransfer> list(Integer limit) {
      Map<String, Object> body = new LinkedHashMap<>();
      if (limit != null) body.put("limit", limit);
      return Bank.listOf(client, Bank.data(client, PATH + "list", body), PaymentTransfer.class);
    }

    /** One transfer, refreshed from its rail while it is still moving. */
    public PaymentTransfer get(String transferId) {
      if (transferId == null || transferId.isBlank()) throw new IllegalArgumentException("transferId is required");
      return client.convert(
          Bank.data(client, PATH + "get", Map.of("transferId", transferId)), PaymentTransfer.class);
    }

    /** The first 100 status changes. See {@link #events(Long, Integer)}. */
    public PaymentTransferEventsPage events() {
      return events(null, null);
    }

    /**
     * Status changes of those transfers after {@code afterId}.
     *
     * @param afterId the last page's {@code nextAfterId}, or {@code null} to start
     * @param limit 1 to 500, or {@code null} for 100
     */
    public PaymentTransferEventsPage events(Long afterId, Integer limit) {
      Map<String, Object> body = new LinkedHashMap<>();
      if (afterId != null) body.put("afterId", afterId);
      if (limit != null) body.put("limit", limit);
      return client.convert(Bank.data(client, PATH + "events", body), PaymentTransferEventsPage.class);
    }

    private static final String PATH = "/autessa_poweruser/payments/transfers/";
  }
}
