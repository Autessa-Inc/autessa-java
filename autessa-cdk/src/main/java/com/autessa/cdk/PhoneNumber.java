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

package com.autessa.cdk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A company phone number to bind and route.
 *
 * <p>Name an existing number with {@link #number(String)} (E.164), or describe one with a requirement
 * ({@link #country}, {@link #areaCode}, {@link #sms()}). Deploy binds the explicit number, else an
 * unrouted company number that meets the requirement. It buys a number only when none fits, the
 * stage sets {@code allowPhonePurchase: true}, and deploy is run with {@code allowPurchase}; the
 * preview marks that change {@code WILL PURCHASE}. Deploy never releases a number.
 *
 * <pre>{@code
 * project.phoneNumber("main-line").areaCode("206").routeTo(support).greeting("Thanks for calling.");
 * project.phoneNumber("existing").number("+12065550100").routeTo(support);
 * project.phoneNumber("byo").areaCode("415")
 *     .routeToExternalAgent(PhoneNumber.externalAgent("wss://agent.example.com/calls", "TEXT").authSecret(token));
 * }</pre>
 */
public final class PhoneNumber extends Construct {

  private static final Pattern E164 = Pattern.compile("^\\+[1-9][0-9]{1,14}$");
  private static final Pattern AREA_CODE = Pattern.compile("^[2-9][0-9]{2}$");

  private String number;
  private String country = "US";
  private String areaCode;
  private final List<String> capabilities = new ArrayList<>(List.of("VOICE"));
  private boolean requirementSet;
  private Agent agent;
  private ExternalAgent externalAgent;
  private String voice;
  private String greeting;

  PhoneNumber(String logicalId) {
    super(logicalId);
  }

  @Override
  public String kind() {
    return "phoneNumber";
  }

  @Override
  List<String> dependencies() {
    if (agent != null) {
      return List.of(agent.logicalId());
    }
    List<String> out = new ArrayList<>();
    if (externalAgent != null && externalAgent.authSecret != null) {
      out.add(externalAgent.authSecret.logicalId());
    }
    if (externalAgent != null && externalAgent.checkedBy != null) {
      out.add(externalAgent.checkedBy.logicalId());
    }
    return out;
  }

  /** An existing company number, in E.164 ({@code +12065550100}). */
  public PhoneNumber number(String e164) {
    if (e164 == null || !E164.matcher(e164).matches()) {
      throw new IllegalArgumentException(
          "Phone number " + logicalId() + ": '" + e164 + "' is not in E.164 form, like +12065550100");
    }
    this.number = e164;
    return this;
  }

  /** The country to find a number in (ISO code; US by default). */
  public PhoneNumber country(String country) {
    this.country = Objects.requireNonNull(country, "country").toUpperCase(Locale.ROOT);
    this.requirementSet = true;
    return this;
  }

  /** The area code to find a number in (three digits, like {@code 206}). */
  public PhoneNumber areaCode(String areaCode) {
    if (areaCode == null || !AREA_CODE.matcher(areaCode).matches()) {
      throw new IllegalArgumentException("Phone number " + logicalId() + ": area code must be three digits, like 206");
    }
    this.areaCode = areaCode;
    this.requirementSet = true;
    return this;
  }

  /** Also send and receive text messages on this number. */
  public PhoneNumber sms() {
    if (!capabilities.contains("SMS")) {
      capabilities.add("SMS");
    }
    this.requirementSet = true;
    return this;
  }

  /** An Autessa agent answers. */
  public PhoneNumber routeTo(Agent agent) {
    this.agent = Objects.requireNonNull(agent, "agent");
    this.externalAgent = null;
    return this;
  }

  /**
   * Your own agent answers over a websocket.
   *
   * @param mode {@code AUDIO} (raw call audio) or {@code TEXT} (Autessa handles speech)
   */
  public PhoneNumber routeToExternalAgent(String wssUrl, String mode) {
    return routeToExternalAgent(externalAgent(wssUrl, mode));
  }

  /** Same, with the secret Autessa sends in the first message so you can check the caller is Autessa. */
  public PhoneNumber routeToExternalAgent(String wssUrl, String mode, SecretRef authSecret) {
    ExternalAgent ext = externalAgent(wssUrl, mode);
    if (authSecret != null) {
      ext.authSecret(authSecret);
    }
    return routeToExternalAgent(ext);
  }

  /** Your own agent answers, with every external-agent setting. See {@link #externalAgent(String, String)}. */
  public PhoneNumber routeToExternalAgent(ExternalAgent externalAgent) {
    this.externalAgent = Objects.requireNonNull(externalAgent, "externalAgent");
    this.agent = null;
    return this;
  }

  /** The routing to your own websocket agent; pass it to {@link #routeToExternalAgent(ExternalAgent)}. */
  public static ExternalAgent externalAgent(String wssUrl, String mode) {
    return new ExternalAgent(wssUrl, mode);
  }

  /** The voice the caller hears. */
  public PhoneNumber voice(String voice) {
    this.voice = voice;
    return this;
  }

  /** What the caller hears first. A variable placeholder ({@code {{greeting}}}) works too. */
  public PhoneNumber greeting(String greeting) {
    this.greeting = greeting;
    return this;
  }

  @Override
  protected ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("logicalId", logicalId());
    putIfSet(n, "number", number, m);
    if (number == null || requirementSet) {
      ObjectNode req = n.putObject("requirement");
      req.put("country", country);
      putIfSet(req, "areaCode", areaCode, m);
      ArrayNode caps = req.putArray("capabilities");
      capabilities.forEach(caps::add);
    }
    if (agent != null || externalAgent != null) {
      ObjectNode routing = n.putObject("routing");
      if (agent != null) {
        routing.put("agentRef", agent.logicalId());
      } else {
        routing.set("externalAgent", externalAgent.toManifest(m));
      }
    }
    putIfSet(n, "voice", voice, m);
    putIfSet(n, "greeting", greeting, m);
    return n;
  }

  /** Routing to your own agent on a websocket: {@code {url, mode, authSecretRef | authSecretName, ...}}. */
  public static final class ExternalAgent {

    private final String url;
    private final String mode;
    private SecretRef authSecret;
    private String authSecretName;
    private String voice;
    private String greeting;
    private com.autessa.cdk.ExternalAgent checkedBy;
    private String firewallId;
    private Boolean redactAfterCall;

    private ExternalAgent(String url, String mode) {
      if (url == null || !url.startsWith("wss://")) {
        throw new IllegalArgumentException("The external agent URL must start with wss://: " + url);
      }
      String md = Objects.requireNonNull(mode, "mode").toUpperCase(Locale.ROOT);
      if (!md.equals("AUDIO") && !md.equals("TEXT")) {
        throw new IllegalArgumentException("mode must be AUDIO or TEXT, not " + mode);
      }
      this.url = url;
      this.mode = md;
    }

    /** A secret in the project: Autessa sends its value in the first message ({@code auth}). */
    public ExternalAgent authSecret(SecretRef secret) {
      this.authSecret = secret;
      this.authSecretName = null;
      return this;
    }

    /** The same, naming a tenant secret that is not declared in the project. */
    public ExternalAgent authSecretName(String secretName) {
      this.authSecretName = secretName;
      this.authSecret = null;
      return this;
    }

    public ExternalAgent voice(String voice) {
      this.voice = voice;
      return this;
    }

    public ExternalAgent greeting(String greeting) {
      this.greeting = greeting;
      return this;
    }

    /** Whose firewall config checks the calls: an external agent of this project. */
    public ExternalAgent firewallId(com.autessa.cdk.ExternalAgent agent) {
      this.checkedBy = Objects.requireNonNull(agent, "agent");
      this.firewallId = agent.firewallId();
      return this;
    }

    /** The same, with the {@code firewallId} of another external agent in the company. */
    public ExternalAgent firewallId(String firewallId) {
      this.checkedBy = null;
      this.firewallId = firewallId;
      return this;
    }

    /** Redact the recording (SecurePass) after the call. */
    public ExternalAgent redactAfterCall(boolean on) {
      this.redactAfterCall = on;
      return this;
    }

    ObjectNode toManifest(ObjectMapper m) {
      ObjectNode ext = m.createObjectNode();
      ext.put("url", url);
      ext.put("mode", mode);
      if (authSecret != null) {
        ext.put("authSecretRef", authSecret.logicalId());
      }
      putIfSet(ext, "authSecretName", authSecretName, m);
      putIfSet(ext, "voice", voice, m);
      putIfSet(ext, "greeting", greeting, m);
      putIfSet(ext, "firewallId", firewallId, m);
      putIfSet(ext, "redactAfterCall", redactAfterCall, m);
      return ext;
    }
  }
}
