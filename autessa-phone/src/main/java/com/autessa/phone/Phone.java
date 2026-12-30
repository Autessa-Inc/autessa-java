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

package com.autessa.phone;

import com.autessa.core.AutessaClient;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.pagination.Pagination;
import com.autessa.core.pagination.Paginator;
import com.autessa.generated.model.ExternalAgentRouting;
import com.autessa.generated.model.PhoneNumber;
import com.autessa.generated.model.PhonePurchaseRequest;
import com.autessa.generated.model.PhoneRouting;
import com.autessa.generated.model.PhoneRouting.RoutingTypeEnum;
import com.autessa.generated.model.PhoneSearchRequest;
import com.autessa.generated.model.PhoneSearchResponse;
import com.autessa.generated.model.PhoneAvailableNumber;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

/**
 * Phone numbers for your agents. Autessa runs the telephony and voice; your agent can be an Autessa
 * agent or your own service on a websocket.
 *
 * <pre>{@code
 * Phone phone = Phone.fromEnv();
 * PhoneNumber n = phone.setupAssistant(AssistantSetup.externalAgent("wss://agent.example.com/calls")
 *     .areaCode("206").greeting("Thanks for calling!"));
 * System.out.println("Call " + n.getPhoneNumber());
 * }</pre>
 *
 * <p>Buying a number needs a key with the PHONE_MANAGE permission.
 */
public final class Phone {

  private final AutessaClient client;

  public Phone(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("phone");
  }

  public static Phone fromEnv() {
    return new Phone(AutessaClient.fromEnv());
  }

  /** Your company's numbers. */
  public Paginator<PhoneNumber> listNumbers() {
    return Pagination.nextCursor(
        cursor -> client.execute(ApiRequest.get("/clients/phone/numbers").query("cursor", cursor).build(), JsonNode.class),
        "items",
        n -> client.convert(n, PhoneNumber.class));
  }

  /** Numbers available to buy. */
  public List<PhoneAvailableNumber> searchNumbers(PhoneSearchRequest request) {
    PhoneSearchResponse r = client.post("/clients/phone/numbers/search", request, PhoneSearchResponse.class);
    return r.getAvailable() == null ? List.of() : r.getAvailable();
  }

  /** Buys a number, optionally routing it right away. */
  public PhoneNumber purchaseNumber(String phoneNumber, PhoneRouting routing) {
    return client.post(
        "/clients/phone/numbers/purchase",
        new PhonePurchaseRequest().phoneNumber(phoneNumber).routing(routing),
        PhoneNumber.class);
  }

  /** Changes where a number's calls go. */
  public PhoneNumber setRouting(String numberId, PhoneRouting routing) {
    return client.post(
        "/clients/phone/numbers/" + URLEncoder.encode(numberId, StandardCharsets.UTF_8) + "/routing",
        routing,
        PhoneNumber.class);
  }

  /**
   * Finds a number in the area code you ask for, buys it, and routes it to your agent, in one call.
   *
   * @throws IllegalStateException when no number is available for that search
   */
  public PhoneNumber setupAssistant(AssistantSetup setup) {
    PhoneSearchRequest search =
        new PhoneSearchRequest()
            .country(setup.country())
            .areaCode(setup.areaCode())
            .addCapabilitiesItem(PhoneSearchRequest.CapabilitiesEnum.VOICE)
            .limit(1);
    List<PhoneAvailableNumber> available = searchNumbers(search);
    if (available.isEmpty()) {
      throw new IllegalStateException(
          "No phone number is available"
              + (setup.areaCode() == null ? "" : " in area code " + setup.areaCode())
              + ". Try another area code.");
    }
    return purchaseNumber(available.get(0).getPhoneNumber(), setup.toRouting());
  }

  /**
   * Routes a number you already have to your own agent's websocket.
   *
   * @param url your {@code wss://} endpoint
   * @param mode {@code AUDIO} (you get raw call audio) or {@code TEXT} (Autessa does speech-to-text,
   *     text-to-speech and turn-taking; you exchange text)
   */
  public PhoneNumber connectExternalAgent(String numberId, String url, ExternalAgentRouting.ModeEnum mode) {
    return connectExternalAgent(numberId, new ExternalAgentRouting().url(URI.create(url)).mode(mode));
  }

  /**
   * Routes a number to your agent with every option: an auth secret, redaction after the call, and {@code firewallId},
   * the external agent whose firewall config checks the caller. Pass the {@code callId} your agent gets when a call starts
   * with every firewall check of that conversation.
   */
  public PhoneNumber connectExternalAgent(String numberId, ExternalAgentRouting externalAgent) {
    return setRouting(numberId, new PhoneRouting().routingType(RoutingTypeEnum.EXTERNAL_AGENT).externalAgent(externalAgent));
  }

  /** Routes a number to an Autessa agent. */
  public PhoneNumber routeToAgent(String numberId, String agentId) {
    return setRouting(numberId, new PhoneRouting().routingType(RoutingTypeEnum.AGENT).agentId(agentId));
  }
}
