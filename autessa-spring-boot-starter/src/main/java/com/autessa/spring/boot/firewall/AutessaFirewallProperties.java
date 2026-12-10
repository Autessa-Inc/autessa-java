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

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code autessa.firewall.*} settings.
 *
 * <pre>
 * autessa.firewall.policy-name=support
 * autessa.firewall.advisor.auto-apply=true       # add the advisor to every auto-configured ChatClient
 * autessa.firewall.advisor.blocked-message=Sorry, I can't help with that.
 * </pre>
 */
@ConfigurationProperties(prefix = "autessa.firewall")
public class AutessaFirewallProperties {

  /** The firewall policy to use. When empty, your company's default policy applies. */
  private String policyName;

  /** The name tool definitions are pinned under. Defaults to spring.application.name. */
  private String toolServer;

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
     * Names of your protected tools (for example {@code refund, export_customers}): their TOOL_CALL checks send
     * {@code toolGated: true}. The server asks for a challenge (and returns DURESS after the duress word) at a tool
     * call only for a gated tool. After a duress answer in a session, these tools answer "That isn't available
     * right now." for the rest of it, even when the firewall allows them.
     */
    private Set<String> gatedTools = new LinkedHashSet<>();

    /** Preview: check tool definitions (TOOL_DEFINITIONS) when a request carries tools, and at startup. */
    private boolean inspectToolDefinitions = true;

    /** When the firewall cannot be reached: true lets the request through, false (the default) blocks it. */
    private boolean failOpen = false;

    /** What the user sees when a request or reply is blocked. */
    private String blockedMessage = "Sorry, I can't help with that request.";

    /** What the user sees when a person must approve first. */
    private String approvalMessage = "This needs approval from a person before I can continue.";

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

    public String getBlockedMessage() {
      return blockedMessage;
    }

    public void setBlockedMessage(String blockedMessage) {
      this.blockedMessage = blockedMessage;
    }

    public String getApprovalMessage() {
      return approvalMessage;
    }

    public void setApprovalMessage(String approvalMessage) {
      this.approvalMessage = approvalMessage;
    }

    public int getOrder() {
      return order;
    }

    public void setOrder(int order) {
      this.order = order;
    }
  }
}
