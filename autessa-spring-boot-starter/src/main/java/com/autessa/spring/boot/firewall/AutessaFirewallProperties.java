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

package com.autessa.spring.boot.firewall;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code autessa.firewall.*} settings.
 *
 * <pre>
 * autessa.firewall.firewall-id=fw_...            # or the AUTESSA_FIREWALL_ID environment variable
 * autessa.firewall.advisor.missing-session=refuse # or per-call: with no conversation id, check each call on its own
 * autessa.firewall.advisor.auto-apply=true       # add the advisor to every auto-configured ChatClient
 * autessa.firewall.advisor.blocked-message=Sorry, I can't help with that.
 * </pre>
 */
@ConfigurationProperties(prefix = "autessa.firewall")
public class AutessaFirewallProperties {

  /**
   * Which external agent this app is: its firewall config in Autessa decides. Autessa makes the ID when you create the
   * agent. Defaults to the AUTESSA_FIREWALL_ID environment variable. Every check needs one.
   */
  private String firewallId;

  /**
   * Your session secret from the Autessa dashboard. With it, conversation ids are signed in this app; without it,
   * Autessa signs each one with an extra call. Defaults to the AUTESSA_SESSION_SECRET environment variable.
   */
  private String sessionSecret;

  /** The environment sessions are started in, when your API key can use more than one (for example SANDBOX). */
  private String sessionEnvironment;

  private final Advisor advisor = new Advisor();

  public String getFirewallId() {
    return firewallId;
  }

  public void setFirewallId(String firewallId) {
    this.firewallId = firewallId;
  }

  public String getSessionSecret() {
    return sessionSecret;
  }

  public void setSessionSecret(String sessionSecret) {
    this.sessionSecret = sessionSecret;
  }

  public String getSessionEnvironment() {
    return sessionEnvironment;
  }

  public void setSessionEnvironment(String sessionEnvironment) {
    this.sessionEnvironment = sessionEnvironment;
  }

  /** What the advisor does when a request has no conversation id. */
  public enum MissingSession {
    /** Throw an {@link IllegalStateException} before any firewall call. */
    REFUSE,
    /** Use a new random id for the call, and log a warning once. */
    PER_CALL
  }

  public Advisor getAdvisor() {
    return advisor;
  }

  /** {@code autessa.firewall.advisor.*}: the Spring AI advisor. */
  public static class Advisor {

    /** Create the advisor bean. */
    private boolean enabled = true;

    /** Add it to every ChatClient built from the auto-configured ChatClient.Builder. */
    private boolean autoApply = true;

    /** Check the model's reply (FINAL_RESPONSE) as well as the user's input. */
    private boolean inspectResponse = true;

    /**
     * Check a streamed reply too (with {@code inspect-response}). The reply is held until its check passes, so
     * the user gets it in one piece instead of token by token. False passes streamed replies through unchecked.
     */
    private boolean inspectStreamedResponse = true;

    /**
     * Check each tool call before the tool runs (TOOL_CALL), and what it returns before the model sees it (TOOL_RESULT).
     */
    private boolean inspectTools = true;

    /** Leave the tools out of a request that the agent's settings withhold (TOOL_DEFINITIONS), and check them at startup. */
    private boolean inspectToolDefinitions = true;

    /**
     * The MCP server of a tool, by the tool's name (for example {@code search_docs=files}), as the agent's firewall config
     * names it. Leave out your app's own tools.
     */
    private Map<String, String> toolServers = new LinkedHashMap<>();

    /**
     * Names of tools that need a verified person (for example {@code refund, export_customers}). Like the two settings
     * below, this can only add protection: what the agent's config says about the tool comes first.
     */
    private Set<String> gatedTools = new LinkedHashSet<>();

    /** Names of tools that return sensitive records, for the agent's limits on them. */
    private Set<String> sensitiveTools = new LinkedHashSet<>();

    /** The kind of a tool by its name (for example {@code send_invoice=SEND_EMAIL}), for the checks on data leaving. */
    private Map<String, String> toolTypes = new LinkedHashMap<>();

    /**
     * When Autessa can't be reached or fails: true goes on without a check, false (the default) stops
     * the step. It never applies to a refusal, or to a step or a result that was already held.
     */
    private boolean failOpen = false;

    /** What to do when a request has no conversation id: refuse (the default) or per-call. */
    private MissingSession missingSession = MissingSession.REFUSE;

    /** What the user sees when a message or reply couldn't be checked. For a stopped one, Autessa sends the text. */
    private String blockedMessage = "Sorry, I can't help with that request.";

    /** Advisor order. The default runs it before memory and other advisors. */
    private int order = org.springframework.core.Ordered.HIGHEST_PRECEDENCE + 100;

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public boolean isAutoApply() {
      return autoApply;
    }

    public void setAutoApply(boolean autoApply) {
      this.autoApply = autoApply;
    }

    public boolean isInspectResponse() {
      return inspectResponse;
    }

    public void setInspectResponse(boolean inspectResponse) {
      this.inspectResponse = inspectResponse;
    }

    public boolean isInspectStreamedResponse() {
      return inspectStreamedResponse;
    }

    public void setInspectStreamedResponse(boolean inspectStreamedResponse) {
      this.inspectStreamedResponse = inspectStreamedResponse;
    }

    public boolean isInspectTools() {
      return inspectTools;
    }

    public void setInspectTools(boolean inspectTools) {
      this.inspectTools = inspectTools;
    }

    public Map<String, String> getToolServers() {
      return toolServers;
    }

    public void setToolServers(Map<String, String> toolServers) {
      this.toolServers = toolServers == null ? new LinkedHashMap<>() : new LinkedHashMap<>(toolServers);
    }

    public Set<String> getGatedTools() {
      return gatedTools;
    }

    public void setGatedTools(Set<String> gatedTools) {
      this.gatedTools = gatedTools == null ? new LinkedHashSet<>() : new LinkedHashSet<>(gatedTools);
    }

    public Set<String> getSensitiveTools() {
      return sensitiveTools;
    }

    public void setSensitiveTools(Set<String> sensitiveTools) {
      this.sensitiveTools = sensitiveTools == null ? new LinkedHashSet<>() : new LinkedHashSet<>(sensitiveTools);
    }

    public Map<String, String> getToolTypes() {
      return toolTypes;
    }

    public void setToolTypes(Map<String, String> toolTypes) {
      this.toolTypes = toolTypes == null ? new LinkedHashMap<>() : new LinkedHashMap<>(toolTypes);
    }

    public boolean isInspectToolDefinitions() {
      return inspectToolDefinitions;
    }

    public void setInspectToolDefinitions(boolean inspectToolDefinitions) {
      this.inspectToolDefinitions = inspectToolDefinitions;
    }

    public boolean isFailOpen() {
      return failOpen;
    }

    public void setFailOpen(boolean failOpen) {
      this.failOpen = failOpen;
    }

    public MissingSession getMissingSession() {
      return missingSession;
    }

    public void setMissingSession(MissingSession missingSession) {
      if (missingSession == null) {
        throw new IllegalArgumentException("missing-session must be refuse or per-call");
      }
      this.missingSession = missingSession;
    }

    public String getBlockedMessage() {
      return blockedMessage;
    }

    public void setBlockedMessage(String blockedMessage) {
      this.blockedMessage = blockedMessage;
    }

    public int getOrder() {
      return order;
    }

    public void setOrder(int order) {
      this.order = order;
    }
  }
}
