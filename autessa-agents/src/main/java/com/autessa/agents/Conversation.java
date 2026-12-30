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

package com.autessa.agents;

import com.autessa.generated.model.ClientGetConversationResponse;
import com.autessa.generated.model.ClientGetConversationStatusResponse;
import com.autessa.generated.model.ClientReviveConversationResponse;
import java.util.List;

/**
 * One conversation with one agent. It opens on the first {@link #send(String)}.
 *
 * <pre>{@code
 * Conversation c = agents.conversation("agt_123");
 * c.send("Hi, I need help with order A1");
 * c.send("It hasn't arrived");
 * c.close();
 * }</pre>
 */
public final class Conversation {

  private final Agents agents;
  private final String agentId;
  private String id;
  private String subjectId;

  Conversation(Agents agents, String agentId, String id) {
    this.agents = agents;
    this.agentId = agentId;
    this.id = id;
  }

  public String agentId() {
    return agentId;
  }

  /** The conversation id, or {@code null} before the first message. */
  public String id() {
    return id;
  }

  /**
   * Says who uses the agent, before the first message: your own ID for the person. See {@link StartRequest.Builder#subjectId(String)}.
   *
   * @return this conversation
   * @throws IllegalStateException when the conversation has started: who it is with can't change
   */
  public synchronized Conversation subjectId(String subjectId) {
    if (id != null) {
      throw new IllegalStateException("The conversation has started, so who it is with can't change. Start a new one.");
    }
    this.subjectId = subjectId;
    return this;
  }

  public AgentReply send(String message) {
    return send(message, List.of());
  }

  public AgentReply send(String message, List<UploadedFile> attachments) {
    return send(message, attachments, null);
  }

  public synchronized AgentReply send(String message, List<UploadedFile> attachments, SendOptions options) {
    if (id == null) {
      AgentReply opened = agents.start(StartRequest.builder().agentId(agentId).subjectId(subjectId).build());
      id = opened.conversationId();
    }
    return agents.send(agentId, id, message, attachments, options);
  }

  public ClientGetConversationResponse get() {
    return agents.get(requireStarted());
  }

  public ClientGetConversationStatusResponse status() {
    return agents.status(requireStarted());
  }

  /** Ends the conversation. Nothing happens when it never started. */
  public void close() {
    if (id != null) {
      agents.close(id);
    }
  }

  /** Reopens the conversation after it was closed. */
  public ClientReviveConversationResponse revive() {
    return agents.revive(requireStarted());
  }

  private String requireStarted() {
    if (id == null) {
      throw new IllegalStateException("The conversation starts with its first message.");
    }
    return id;
  }
}
