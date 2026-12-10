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

import com.autessa.core.Json;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Base64;

/**
 * The messages on your agent's websocket when Autessa routes a call to it. Use it with any
 * websocket server library.
 *
 * <pre>{@code
 * CallProtocol.Message m = CallProtocol.parse(textFrame);
 * if (m instanceof CallProtocol.Prompt p && p.isFinal()) {
 *   socket.send(CallProtocol.text("You said: " + p.text(), true));
 * }
 * }</pre>
 *
 * <p>AUDIO mode: you receive {@link Start}, {@link Media} (8 kHz mu-law), {@link Dtmf}, {@link Mark}
 * and {@link Stop}, and send {@link #media(byte[])}, {@link #clear()}, {@link #mark(String)}, {@link
 * #transfer(String)} and {@link #hangup()}. TEXT mode: you receive {@link Start}, {@link Prompt} and
 * {@link Dtmf}, and send {@link #text(String, boolean)}, {@link #transfer(String)} and {@link
 * #hangup()}.
 *
 * <p>Both modes can also receive {@link ErrorEvent}: for example {@code TRANSFER_NOT_ALLOWED} when a
 * {@link #transfer(String)} target is not on the transfer allow-list. The call continues and the
 * socket stays open; tell the caller and carry on. {@link #dispatch(String, Listener)} parses a frame
 * and calls the matching {@link Listener} method.
 */
public final class CallProtocol {

  private static final ObjectMapper MAPPER = Json.newMapper();

  private CallProtocol() {}

  /** A message from Autessa. */
  public sealed interface Message permits Start, Media, Dtmf, Stop, Prompt, Mark, ErrorEvent, Unknown {}

  /** The code of the error sent when a transfer target is not on the company's or number's allow-list. */
  public static final String TRANSFER_NOT_ALLOWED = "TRANSFER_NOT_ALLOWED";

  /**
   * The call started. {@code auth} is set when the number's routing names an auth secret: compare it
   * with your copy and close the socket when it does not match.
   */
  public record Start(
      String callId, String numberId, String from, String to, int sampleRateHz, String encoding, String auth)
      implements Message {}

  /** Caller audio. */
  public record Media(int seq, byte[] audio) implements Message {}

  /** The caller pressed a key. */
  public record Dtmf(String digit) implements Message {}

  /** The call ended. */
  public record Stop(String reason) implements Message {}

  /** TEXT mode: what the caller said; {@code isFinal} is false for partial results. */
  public record Prompt(String text, boolean isFinal) implements Message {}

  /** Playback reached a {@link #mark(String)} you sent; {@code name} is the one you gave it. */
  public record Mark(String name) implements Message {}

  /**
   * Autessa could not do something you asked, for example {@link #TRANSFER_NOT_ALLOWED}. It is not
   * fatal: the call continues and the socket stays open.
   */
  public record ErrorEvent(String code, String message) implements Message {

    /** True when a {@code transfer} was refused because its target is not on the transfer allow-list. */
    public boolean isTransferNotAllowed() {
      return TRANSFER_NOT_ALLOWED.equals(code);
    }
  }

  /**
   * Callbacks for {@link #dispatch(String, Listener)}. Every method does nothing by default; implement
   * the ones you need.
   */
  public interface Listener {
    default void onStart(Start start) {}

    default void onMedia(Media media) {}

    default void onDtmf(Dtmf dtmf) {}

    default void onStop(Stop stop) {}

    default void onPrompt(Prompt prompt) {}

    /** Playback reached a mark you sent. */
    default void onMark(Mark mark) {}

    /**
     * A transfer was refused ({@code TRANSFER_NOT_ALLOWED}): the target is not on the allow-list. The
     * call continues; tell the caller, or offer another option. By default it calls {@link #onError}.
     */
    default void onTransferNotAllowed(ErrorEvent error) {
      onError(error);
    }

    /** Any other error frame. The call continues. */
    default void onError(ErrorEvent error) {}

    /** A message type this version does not know. */
    default void onUnknown(Unknown unknown) {}
  }

  /**
   * Parses a text frame and calls the matching listener method. Returns the parsed message. An error
   * frame is delivered to the listener, never thrown.
   */
  public static Message dispatch(String json, Listener listener) {
    Message m = parse(json);
    if (m instanceof Start s) {
      listener.onStart(s);
    } else if (m instanceof Media a) {
      listener.onMedia(a);
    } else if (m instanceof Dtmf d) {
      listener.onDtmf(d);
    } else if (m instanceof Stop s) {
      listener.onStop(s);
    } else if (m instanceof Prompt p) {
      listener.onPrompt(p);
    } else if (m instanceof Mark k) {
      listener.onMark(k);
    } else if (m instanceof ErrorEvent e) {
      if (e.isTransferNotAllowed()) {
        listener.onTransferNotAllowed(e);
      } else {
        listener.onError(e);
      }
    } else if (m instanceof Unknown u) {
      listener.onUnknown(u);
    }
    return m;
  }

  /** A message type this version does not know. Ignore it. */
  public record Unknown(String event, JsonNode raw) implements Message {}

  /** Parses a text frame from Autessa. */
  public static Message parse(String json) {
    JsonNode n;
    try {
      n = MAPPER.readTree(json);
    } catch (Exception e) {
      throw new IllegalArgumentException("Not a call message: " + e.getMessage(), e);
    }
    String event = n.path("event").asText("");
    switch (event) {
      case "start":
        return new Start(
            text(n, "callId"),
            text(n, "numberId"),
            text(n, "from"),
            text(n, "to"),
            n.path("sampleRateHz").asInt(8000),
            n.path("encoding").asText("mulaw"),
            text(n, "auth"));
      case "media":
        return new Media(n.path("seq").asInt(), Base64.getDecoder().decode(n.path("payloadB64").asText("")));
      case "dtmf":
        return new Dtmf(text(n, "digit"));
      case "stop":
        return new Stop(text(n, "reason"));
      case "prompt":
        return new Prompt(n.path("text").asText(""), n.path("final").asBoolean(true));
      case "mark":
        return new Mark(text(n, "name"));
      case "error":
        return new ErrorEvent(text(n, "code"), text(n, "message"));
      default:
        return new Unknown(event, n);
    }
  }

  /** AUDIO mode: audio to play to the caller (8 kHz mu-law). */
  public static String media(byte[] audio) {
    return obj("media").put("payloadB64", Base64.getEncoder().encodeToString(audio)).toString();
  }

  /** AUDIO mode: stop playing queued audio (the caller interrupted). */
  public static String clear() {
    return obj("clear").toString();
  }

  /** AUDIO mode: a named marker, echoed back when playback reaches it. */
  public static String mark(String name) {
    return obj("mark").put("name", name).toString();
  }

  /** TEXT mode: what to say to the caller. Send {@code isFinal=false} for streamed pieces. */
  public static String text(String text, boolean isFinal) {
    return obj("text").put("text", text).put("final", isFinal).toString();
  }

  /** Transfers the call to a phone number. */
  public static String transfer(String to) {
    return obj("transfer").put("to", to).toString();
  }

  public static String hangup() {
    return obj("hangup").toString();
  }

  private static ObjectNode obj(String event) {
    return MAPPER.createObjectNode().put("event", event);
  }

  private static String text(JsonNode n, String f) {
    JsonNode v = n.get(f);
    return v == null || v.isNull() ? null : v.asText();
  }
}
