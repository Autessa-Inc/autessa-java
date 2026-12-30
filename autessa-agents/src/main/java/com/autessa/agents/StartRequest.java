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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What {@link Agents#start(StartRequest)} sends: the agent, the first message, and optionally who uses the agent, your own
 * id for the conversation and metadata about it.
 */
public final class StartRequest {

  private final String agentId;
  private final String message;
  private final String subjectId;
  private final String externalId;
  private final Map<String, Object> metadata;
  private final SendOptions options;

  private StartRequest(Builder b) {
    this.agentId = Objects.requireNonNull(b.agentId, "agentId");
    this.message = b.message;
    this.subjectId = b.subjectId;
    this.externalId = b.externalId;
    this.metadata = b.metadata.isEmpty() ? null : Map.copyOf(b.metadata);
    this.options = b.options;
  }

  public static Builder builder() {
    return new Builder();
  }

  public String agentId() {
    return agentId;
  }

  /** The first message, or {@code null} to only open the conversation. */
  public String message() {
    return message;
  }

  /** Your own ID for the person who uses the agent, or {@code null}. */
  public String subjectId() {
    return subjectId;
  }

  public String externalId() {
    return externalId;
  }

  public Map<String, Object> metadata() {
    return metadata;
  }

  /** Options for the first turn, or {@code null}. */
  public SendOptions options() {
    return options;
  }

  public static final class Builder {
    private String agentId;
    private String message;
    private String subjectId;
    private String externalId;
    private final Map<String, Object> metadata = new LinkedHashMap<>();
    private SendOptions options;

    public Builder agentId(String agentId) {
      this.agentId = agentId;
      return this;
    }

    public Builder message(String message) {
      this.message = message;
      return this;
    }

    /**
     * Your own ID for the person who uses the agent, at most 200 characters. They then stay the same person in all their
     * conversations: they can verify with the authenticator app they set up under this ID, and wrong answers, lockouts and limits
     * for each person count for them. Without it, each conversation counts by itself. It can't change later in the conversation.
     * Send it only from your own server, with an API key that isn't allowed on any website: anything else is refused (400).
     */
    public Builder subjectId(String subjectId) {
      this.subjectId = subjectId;
      return this;
    }

    /**
     * Your own id for this conversation (a ticket or session id). The agent's tools read it as the {@code
     * externalId} environment variable.
     */
    public Builder externalId(String externalId) {
      this.externalId = externalId;
      return this;
    }

    /** More environment variables for the agent's tools, one per key. */
    public Builder metadata(Map<String, ?> metadata) {
      this.metadata.putAll(metadata);
      return this;
    }

    /** Options for the first turn. */
    public Builder options(SendOptions options) {
      this.options = options;
      return this;
    }

    public StartRequest build() {
      return new StartRequest(this);
    }
  }
}
