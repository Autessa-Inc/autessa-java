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

import com.autessa.generated.model.MultimodalOutput;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;

/**
 * An agent's reply.
 *
 * @param conversationId the conversation it belongs to
 * @param text the reply's text (every text part, joined), or {@code null} when it has none
 * @param output every part of the reply (text, audio)
 * @param raw the response as the server sent it
 */
public record AgentReply(String conversationId, String text, List<MultimodalOutput> output, JsonNode raw) {

  static AgentReply of(String conversationId, JsonNode r, ObjectMapper m) {
    List<MultimodalOutput> parts = new ArrayList<>();
    StringBuilder text = new StringBuilder();
    for (JsonNode o : r.path("output")) {
      MultimodalOutput part = m.convertValue(o, MultimodalOutput.class);
      parts.add(part);
      if (o.hasNonNull("content") && !"AUDIO".equals(o.path("outputType").asText())) {
        text.append(o.get("content").asText());
      }
    }
    if (text.length() == 0) {
      for (String k : new String[] {"content", "text"}) {
        if (r.hasNonNull(k)) {
          text.append(r.get(k).asText());
          break;
        }
      }
    }
    String id = r.hasNonNull("conversationId") ? r.get("conversationId").asText() : conversationId;
    return new AgentReply(id, text.length() == 0 ? null : text.toString(), List.copyOf(parts), r);
  }
}
