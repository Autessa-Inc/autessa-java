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
package com.autessa.firewall;

import com.autessa.core.errors.ValidationException;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/** Which conversation ids the firewall accepts. */
final class ConversationIds {

  /** Conversation ids that are a placeholder or a bug, never one conversation. Compared ignoring the case of A to Z. */
  static final Set<String> PLACEHOLDERS = Set.of(
      "00000000-0000-0000-0000-000000000000", "[object object]", "anonymous", "chat", "conversation",
      "conversation-id", "conversation_id", "conversationid", "default", "default-session", "demo", "demo-session",
      "example", "my-conversation", "my-session", "nan", "none", "null", "placeholder", "session", "session-id",
      "session_id", "sessionid", "test", "test-session", "testing", "undefined", "unknown", "web-chat", "webchat");

  private static final int MIN_BYTES = 8;
  private static final int MAX_BYTES = 1024;

  private ConversationIds() {}

  /** Returns {@code id}, or throws when it can't stand for one conversation. */
  static String check(String id) {
    if (id == null || id.isEmpty()) {
      throw refuse("CONVERSATION_ID_TOO_SHORT",
          "The firewall needs your conversation id, so one conversation never mixes with another.");
    }
    if (PLACEHOLDERS.contains(lower(id))) {
      throw refuse("CONVERSATION_ID_PLACEHOLDER",
          "\"" + id + "\" is a placeholder, not a conversation id. Every conversation needs its own.");
    }
    int size = utf8(id).length;
    if (size < MIN_BYTES) {
      throw refuse("CONVERSATION_ID_TOO_SHORT", "The conversation id is too short (at least " + MIN_BYTES
          + " bytes). Add a prefix to it, for example \"support-chat-42\".");
    }
    if (size > MAX_BYTES) {
      throw refuse("CONVERSATION_ID_TOO_LONG", "The conversation id is too long (at most " + MAX_BYTES + " bytes).");
    }
    return id;
  }

  /** UTF-8 bytes. Half of a split emoji becomes the replacement character, as it does in every other SDK. */
  static byte[] utf8(String text) {
    StringBuilder out = null;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (Character.isHighSurrogate(c) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
        i++;
      } else if (Character.isSurrogate(c)) {
        out = out == null ? new StringBuilder(text) : out;
        out.setCharAt(i, '�');
      }
    }
    return (out == null ? text : out.toString()).getBytes(StandardCharsets.UTF_8);
  }

  private static String lower(String s) {
    StringBuilder out = new StringBuilder(s);
    for (int i = 0; i < out.length(); i++) {
      char c = out.charAt(i);
      if (c >= 'A' && c <= 'Z') {
        out.setCharAt(i, (char) (c + 32));
      }
    }
    return out.toString();
  }

  private static ValidationException refuse(String code, String message) {
    return new ValidationException(400, code, message, null, null, null);
  }
}
