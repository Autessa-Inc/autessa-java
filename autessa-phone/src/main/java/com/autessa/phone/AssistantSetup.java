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

import com.autessa.generated.model.ExternalAgentRouting;
import com.autessa.generated.model.PhoneRouting;
import com.autessa.generated.model.PhoneRouting.RoutingTypeEnum;
import java.net.URI;
import java.util.Objects;

/** What {@link Phone#setupAssistant} should set up: who answers, and where the number should be. */
public final class AssistantSetup {

  private final String agentId;
  private final ExternalAgentRouting externalAgent;
  private String country = "US";
  private String areaCode;
  private String voice;
  private String greeting;

  private AssistantSetup(String agentId, ExternalAgentRouting externalAgent) {
    this.agentId = agentId;
    this.externalAgent = externalAgent;
  }

  /** An Autessa agent answers. */
  public static AssistantSetup agent(String agentId) {
    return new AssistantSetup(Objects.requireNonNull(agentId, "agentId"), null);
  }

  /** Your own agent answers, over a websocket in TEXT mode (Autessa handles speech). */
  public static AssistantSetup externalAgent(String wssUrl) {
    return externalAgent(new ExternalAgentRouting().url(URI.create(wssUrl)).mode(ExternalAgentRouting.ModeEnum.TEXT));
  }

  /** Your own agent answers, with full options (AUDIO mode, auth secret, {@code firewallId}, redaction). */
  public static AssistantSetup externalAgent(ExternalAgentRouting routing) {
    return new AssistantSetup(null, Objects.requireNonNull(routing, "routing"));
  }

  /** Two-letter country code. Default US. */
  public AssistantSetup country(String country) {
    this.country = country;
    return this;
  }

  public AssistantSetup areaCode(String areaCode) {
    this.areaCode = areaCode;
    return this;
  }

  public AssistantSetup voice(String voice) {
    this.voice = voice;
    return this;
  }

  /** What callers hear first. */
  public AssistantSetup greeting(String greeting) {
    this.greeting = greeting;
    return this;
  }

  public String country() {
    return country;
  }

  public String areaCode() {
    return areaCode;
  }

  PhoneRouting toRouting() {
    PhoneRouting r = new PhoneRouting().voice(voice).greeting(greeting);
    if (agentId != null) {
      return r.routingType(RoutingTypeEnum.AGENT).agentId(agentId);
    }
    return r.routingType(RoutingTypeEnum.EXTERNAL_AGENT).externalAgent(externalAgent);
  }
}
