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
 * autessa.firewall.policy-name=support
 * autessa.firewall.advisor.missing-session=refuse # or per-call: with no conversation id, check each call on its own
 * autessa.firewall.advisor.auto-apply=true       # add the advisor to every auto-configured ChatClient
 * autessa.firewall.advisor.blocked-message=Sorry, I can't help with that.
 * </pre>
 */
@ConfigurationProperties(prefix = "autessa.firewall")
public class AutessaFirewallProperties {

  /** The firewall policy to use. When empty, your company's default policy applies. */
  private String policyName;

  /** The name your tools are sent under, so a policy's settings for one tool find it. Defaults to spring.application.name. */
  private String toolServer;

  /**
   * Your session secret from the Autessa dashboard. With it, conversation ids are signed in this app; without it,
   * Autessa signs each one with an extra call. Defaults to the AUTESSA_SESSION_SECRET environment variable.
   */
  private String sessionSecret;

  /** The environment sessions are started in, when your API key can use more than one (for example SANDBOX). */
  private String sessionEnvironment;

  private final Advisor advisor = new Advisor();

  public String getPolicyName() {
    return policyName;
  }

  public void setPolicyName(String policyName) {
    this.policyName = policyName;
  }

  public String getToolServer() {
    return toolServer;
  }

  public void setToolServer(String toolServer) {
    this.toolServer = toolServer;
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

    /** Check each tool call (TOOL_CALL) before the tool runs; a stopped call doesn't run. */
    private boolean inspectToolCalls = true;

    /** Check what each tool returns (TOOL_RESULT) before the model sees it; a stopped result is withheld. */
    private boolean inspectToolResults = true;

    /**
     * Names of tools that need a verified person (for example {@code refund, export_customers}). Like the two settings
     * below, this can only add protection: when the policy has a setting for the tool, the policy's is used.
     */
    private Set<String> gatedTools = new LinkedHashSet<>();

    /** Names of tools that return sensitive records, for the policy's disclosure limits. */
    private Set<String> sensitiveTools = new LinkedHashSet<>();

    /** The kind of a tool by its name (for example {@code send_invoice=SEND_EMAIL}), for the checks on data leaving. */
    private Map<String, String> toolTypes = new LinkedHashMap<>();

    /** Check tool definitions (TOOL_DEFINITIONS) when a request carries tools, and at startup. */
    private boolean inspectToolDefinitions = true;

    /** When Autessa can't be reached or fails: true lets the request through, false (the default) blocks it. */
    private boolean failOpen = false;

    /** What to do when a request has no conversation id: refuse (the default) or per-call. */
    private MissingSession missingSession = MissingSession.REFUSE;

    /** What the user sees when a message or reply is stopped and the policy has no reply of its own. */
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

    public boolean isInspectToolCalls() {
      return inspectToolCalls;
    }

    public void setInspectToolCalls(boolean inspectToolCalls) {
      this.inspectToolCalls = inspectToolCalls;
    }

    public boolean isInspectToolResults() {
      return inspectToolResults;
    }

    public void setInspectToolResults(boolean inspectToolResults) {
      this.inspectToolResults = inspectToolResults;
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
