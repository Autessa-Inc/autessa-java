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

import com.autessa.core.AutessaClient;
import com.autessa.core.errors.ApiConnectionException;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.generated.model.ClientGetConversationResponse;
import com.autessa.generated.model.ClientGetConversationStatusResponse;
import com.autessa.generated.model.ClientReviveConversationResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Talks to your deployed Autessa agents with an API key.
 *
 * <pre>{@code
 * Agents agents = Agents.fromEnv();
 * Conversation c = agents.conversation("agt_123");
 * System.out.println(c.send("Where is order A1?").text());
 * }</pre>
 *
 * <p>The agent's own firewall runs on the server, so this package doesn't call the firewall.
 * The key must be allowed to run the agent.
 */
public final class Agents {

  /** The Content-Type an audio upload link expects. */
  static final String AUDIO_CONTENT_TYPE = "audio/wav";

  private final AutessaClient client;
  private final HttpClient uploads;
  /** Which agent each conversation started here belongs to, so later calls need only the conversation id. */
  private final Map<String, String> agentOf = new ConcurrentHashMap<>();
  /** Your own id and metadata for a new conversation, sent with its first turn. */
  private final Map<String, Map<String, String>> firstTurn = new ConcurrentHashMap<>();

  public Agents(AutessaClient client) {
    this.client = Objects.requireNonNull(client, "client").forFeature("agents");
    this.uploads = HttpClient.newBuilder().connectTimeout(this.client.timeout()).build();
  }

  public static Agents fromEnv() {
    return new Agents(AutessaClient.fromEnv());
  }

  /** A conversation that starts on its first {@link Conversation#send(String)}. */
  public Conversation conversation(String agentId) {
    return new Conversation(this, requireText(agentId, "agentId"), null);
  }

  /** An existing conversation, to keep talking in it. */
  public Conversation conversation(String agentId, String conversationId) {
    remember(conversationId, agentId);
    return new Conversation(this, requireText(agentId, "agentId"), requireText(conversationId, "conversationId"));
  }

  /** Opens a conversation and sends the first message. */
  public AgentReply start(String agentId, String message) {
    return start(StartRequest.builder().agentId(agentId).message(message).build());
  }

  /**
   * Opens a conversation ({@code /execute-create}) and sends the first message ({@code /execute}).
   *
   * @return the reply, with its {@link AgentReply#conversationId()}
   */
  public AgentReply start(StartRequest request) {
    JsonNode created = open(request.agentId(), request.externalId(), request.metadata(), request.subjectId());
    String conversationId = created.path("conversationId").asText();
    if (request.message() == null) {
      return new AgentReply(conversationId, null, List.of(), created);
    }
    return send(request.agentId(), conversationId, request.message(), List.of(), request.options());
  }

  /** Opens a conversation with no first message. Returns its id. */
  public String create(String agentId) {
    return create(agentId, null, null);
  }

  /**
   * Opens a conversation with no first message. Returns its id.
   *
   * @param externalId your own id for it, or {@code null}. The agent's tools read it as the {@code
   *     externalId} environment variable, from the first message this client sends
   * @param metadata more environment variables for the agent's tools, or {@code null}
   */
  public String create(String agentId, String externalId, Map<String, ?> metadata) {
    return create(agentId, externalId, metadata, null);
  }

  /**
   * Like {@link #create(String, String, Map)}, and says who uses the agent.
   *
   * @param subjectId your own ID for the person, or {@code null}; see {@link StartRequest.Builder#subjectId(String)}
   */
  public String create(String agentId, String externalId, Map<String, ?> metadata, String subjectId) {
    return open(requireText(agentId, "agentId"), externalId, metadata, subjectId).path("conversationId").asText();
  }

  private JsonNode open(String agentId, String externalId, Map<String, ?> metadata, String subjectId) {
    Map<String, String> body = new LinkedHashMap<>();
    body.put("agentId", agentId);
    if (subjectId != null && !subjectId.isEmpty()) {
      body.put("subjectId", subjectId);
    }
    JsonNode created = client.post("/clients/agents/execute-create", body, JsonNode.class);
    String conversationId = created.path("conversationId").asText(null);
    if (conversationId == null || conversationId.isEmpty()) {
      throw new AutessaException(0, "INVALID_RESPONSE", "The server did not return a conversationId.", null, null, null, null);
    }
    remember(conversationId, agentId);
    Map<String, String> env = new LinkedHashMap<>();
    if (metadata != null) {
      metadata.forEach((k, v) -> env.put(k, String.valueOf(v)));
    }
    if (externalId != null) {
      env.put("externalId", externalId);
    }
    if (!env.isEmpty()) {
      firstTurn.put(conversationId, env);
    }
    return created;
  }

  /** Sends a message in a conversation started by this client and returns the reply. */
  public AgentReply send(String conversationId, String message) {
    return send(agentFor(conversationId), conversationId, message, List.of());
  }

  /** Sends a message, with files from {@link #uploadFile}, {@link #uploadImage} or {@link #uploadAudio}. */
  public AgentReply send(String conversationId, String message, List<UploadedFile> attachments) {
    return send(agentFor(conversationId), conversationId, message, attachments);
  }

  /** Sends a message with per-turn options. */
  public AgentReply send(String conversationId, String message, List<UploadedFile> attachments, SendOptions options) {
    return send(agentFor(conversationId), conversationId, message, attachments, options);
  }

  /** Sends a message in any conversation of {@code agentId}. */
  public AgentReply send(String agentId, String conversationId, String message, List<UploadedFile> attachments) {
    return send(agentId, conversationId, message, attachments, null);
  }

  /** Sends a message in any conversation of {@code agentId}, with per-turn options ({@code null} for none). */
  public AgentReply send(
      String agentId, String conversationId, String message, List<UploadedFile> attachments, SendOptions options) {
    ObjectNode body = client.json().createObjectNode();
    body.put("agentId", requireText(agentId, "agentId"));
    body.put("conversationId", requireText(conversationId, "conversationId"));
    ArrayNode input = body.putArray("input");
    if (message != null) {
      input.addObject().put("inputType", "TEXT").put("content", message);
    }
    for (UploadedFile f : attachments == null ? List.<UploadedFile>of() : attachments) {
      input.add(f.toInput(client.json()));
    }
    if (input.isEmpty()) {
      throw new IllegalArgumentException("Send a message or at least one attachment.");
    }
    Map<String, String> env = new LinkedHashMap<>(firstTurn.getOrDefault(conversationId, Map.of()));
    if (options != null) {
      env.putAll(options.environmentVariables());
      if (!options.promptVariables().isEmpty()) {
        body.set("promptTemplateVariables", client.json().valueToTree(options.promptVariables()));
      }
      if (options.outputMode() != null) {
        body.put("executionOutputMode", options.outputMode().name());
      }
    }
    if (!env.isEmpty()) {
      body.set("environmentVariables", client.json().valueToTree(env));
    }
    remember(conversationId, agentId);
    JsonNode r = client.post("/clients/agents/execute", body, JsonNode.class);
    firstTurn.remove(conversationId);
    return AgentReply.of(conversationId, r, client.json());
  }

  /** The conversation's details. */
  public ClientGetConversationResponse get(String conversationId) {
    return client.post("/clients/agents/conversation", ids(conversationId), ClientGetConversationResponse.class);
  }

  /** {@code IN_PROGRESS}, {@code CLOSED} or {@code NOT_FOUND}. */
  public ClientGetConversationStatusResponse status(String conversationId) {
    return client.post("/clients/agents/conversation-status", ids(conversationId), ClientGetConversationStatusResponse.class);
  }

  /** Ends the conversation. */
  public void close(String conversationId) {
    client.post("/clients/agents/execute-close", ids(conversationId), JsonNode.class);
  }

  /** Reopens a closed conversation. */
  public ClientReviveConversationResponse revive(String conversationId) {
    return client.post("/clients/agents/revive-conversation", ids(conversationId), ClientReviveConversationResponse.class);
  }

  /** Uploads a document (PDF, text, ...) the agent can read. Send it with {@link #send(String, String, List)}. */
  public UploadedFile uploadFile(String agentId, Path file) {
    return uploadFile(agentId, read(file), extensionOf(file));
  }

  public UploadedFile uploadFile(String agentId, byte[] bytes, String fileExtension) {
    return upload("generate-file-upload-link", "FILE", agentId, bytes, fileExtension);
  }

  /** Uploads an image (png, jpg, ...) the agent can see. */
  public UploadedFile uploadImage(String agentId, Path file) {
    return uploadImage(agentId, read(file), extensionOf(file));
  }

  public UploadedFile uploadImage(String agentId, byte[] bytes, String fileExtension) {
    return upload("generate-image-upload-link", "IMAGE", agentId, bytes, fileExtension);
  }

  /** Uploads WAV audio the agent hears as a spoken message. */
  public UploadedFile uploadAudio(String agentId, Path file) {
    return uploadAudio(agentId, read(file));
  }

  public UploadedFile uploadAudio(String agentId, byte[] wav) {
    return upload("generate-audio-upload-link", "AUDIO", agentId, wav, null);
  }

  private UploadedFile upload(String route, String inputType, String agentId, byte[] bytes, String extension) {
    ObjectNode body = client.json().createObjectNode();
    body.put("agentId", requireText(agentId, "agentId"));
    if (extension != null) {
      body.put("fileExtension", extension.startsWith(".") ? extension.substring(1) : extension);
    }
    JsonNode link = client.post("/clients/agents/" + route, body, JsonNode.class);
    String url = link.path("uploadUrl").asText(null);
    String s3Uri = link.path("s3Uri").asText(null);
    if (url == null || s3Uri == null) {
      throw new AutessaException(0, "INVALID_RESPONSE", "The server did not return an upload link.", null, null, null, null);
    }
    String contentType = "AUDIO".equals(inputType) ? AUDIO_CONTENT_TYPE : link.path("mimeType").asText("application/octet-stream");
    put(url, bytes, contentType);
    return new UploadedFile(inputType, s3Uri, contentType);
  }

  /** The upload link is signed for exactly this Content-Type, and takes no Autessa key. */
  private void put(String url, byte[] bytes, String contentType) {
    HttpRequest req =
        HttpRequest.newBuilder(URI.create(url))
            .timeout(client.timeout())
            .header("Content-Type", contentType)
            .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes))
            .build();
    try {
      HttpResponse<String> r = uploads.send(req, HttpResponse.BodyHandlers.ofString());
      if (r.statusCode() / 100 != 2) {
        throw new AutessaException(
            r.statusCode(), "UPLOAD_FAILED", "The upload was refused (HTTP " + r.statusCode() + ").", null,
            "Upload links expire after a few minutes; request a new one and try again.", null, null);
      }
    } catch (java.net.http.HttpTimeoutException e) {
      throw new AutessaTimeoutException("The upload did not finish in time: " + e.getMessage(), e);
    } catch (IOException e) {
      throw new ApiConnectionException("Could not upload the file: " + e.getMessage(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ApiConnectionException("Interrupted while uploading", e);
    }
  }

  private ObjectNode ids(String conversationId) {
    ObjectNode body = client.json().createObjectNode();
    body.put("agentId", agentFor(conversationId));
    body.put("conversationId", conversationId);
    return body;
  }

  void remember(String conversationId, String agentId) {
    if (conversationId != null && agentId != null) {
      agentOf.put(conversationId, agentId);
    }
  }

  private String agentFor(String conversationId) {
    String agentId = agentOf.get(requireText(conversationId, "conversationId"));
    if (agentId == null) {
      throw new IllegalStateException(
          "Conversation " + conversationId + " wasn't started by this client, so its agent isn't known. Use"
              + " agents.conversation(agentId, conversationId) first.");
    }
    return agentId;
  }

  private static String requireText(String value, String name) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(name + " is required");
    }
    return value;
  }

  private static byte[] read(Path file) {
    try {
      return Files.readAllBytes(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String extensionOf(Path file) {
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    if (dot < 0 || dot == name.length() - 1) {
      throw new IllegalArgumentException("Name the file's type: " + name + " has no extension.");
    }
    return name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }
}
