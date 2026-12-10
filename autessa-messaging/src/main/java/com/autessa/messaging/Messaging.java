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

package com.autessa.messaging;

import com.autessa.core.AutessaClient;
import com.autessa.core.tools.AgentTools;
import com.autessa.generated.model.SendEmailInput;
import com.autessa.generated.model.SendSmsInput;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Objects;

/**
 * Sends SMS and email through your company's message tools, so messages go out from your numbers
 * and domains and show up in Autessa's history.
 *
 * <pre>{@code
 * Messaging messaging = Messaging.fromEnv();
 * messaging.sendSms("+15555550100", "Your appointment is confirmed for 3 pm.");
 * }</pre>
 */
public final class Messaging {

  private final AgentTools tools;

  public Messaging(AutessaClient client) {
    this.tools = new AgentTools(Objects.requireNonNull(client, "client").forFeature("messaging"));
  }

  public static Messaging fromEnv() {
    return new Messaging(AutessaClient.fromEnv());
  }

  /** Sends a text message from your company's default number. */
  public MessageResult sendSms(String to, String body) {
    return sendSms(new SendSmsInput().to(to).body(body));
  }

  /** Sends a text message from a specific number of yours. */
  public MessageResult sendSms(String to, String body, String from) {
    return sendSms(new SendSmsInput().to(to).body(body).from(from));
  }

  public MessageResult sendSms(SendSmsInput input) {
    return new MessageResult(tools.invoke("send_sms", input));
  }

  /** Sends a plain-text email. */
  public MessageResult sendEmail(String to, String subject, String body) {
    return sendEmail(new SendEmailInput().to(to).subject(subject).body(body));
  }

  /** Sends an email; set {@code html} when the body is HTML. */
  public MessageResult sendEmail(String to, String subject, String body, boolean html) {
    return sendEmail(new SendEmailInput().to(to).subject(subject).body(body).html(html));
  }

  public MessageResult sendEmail(SendEmailInput input) {
    return new MessageResult(tools.invoke("send_email", input));
  }

  /** What the message tool returned (for example a message id). */
  public record MessageResult(JsonNode output) {

    /** The message id when the tool returned one, else {@code null}. */
    public String messageId() {
      for (String f : new String[] {"messageId", "id", "sid"}) {
        if (output != null && output.path(f).isTextual()) {
          return output.get(f).asText();
        }
      }
      return null;
    }
  }
}
