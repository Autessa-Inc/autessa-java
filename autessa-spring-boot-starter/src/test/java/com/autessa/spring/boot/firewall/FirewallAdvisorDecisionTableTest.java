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

import static org.assertj.core.api.Assertions.assertThat;

import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.autessa.firewall.Firewall;
import com.autessa.spring.boot.firewall.ai.AutessaFirewallAdvisor;
import com.autessa.spring.boot.firewall.ai.ToolDefinitionCheck;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;
import reactor.core.publisher.Flux;

/**
 * Decision x phase table for the Spring AI adapter ({@link AutessaFirewallAdvisor}): for each inspect response
 * at each phase, whether the turn goes on, judged from what the model was sent, whether a tool ran and what
 * the user is shown. The firewall is a mock server that answers the row's response for the row's phase and
 * ALLOW for every other phase.
 */
class FirewallAdvisorDecisionTableTest {

  // T0 baseline (AAF fix plan). Records today's behaviour, including known defects. A PR that changes a row
  // lists it and names the plan item that meant to change it.
  //
  // Columns: phase, mode (call = ChatClient.call(), stream = ChatClient.stream()), action, enforced, outcome, seen.
  //   outcome: PROCEEDS | STOPS:model-not-called | STOPS:reply-replaced | STOPS:tool-removed(<names>)
  //            | STOPS:tool-not-run (TOOL_CALL) | STOPS:result-withheld (TOOL_RESULT) | NOT_INSPECTED
  //   seen:    what the user is shown (model-reply, safe-reply, challenge-prompt, approval-message,
  //            blocked-message, redacted-text), then side effects where the row's scenario has them:
  //            tool-ran / result-to-model (TOOL_CALL and TOOL_RESULT rows, where the model asks for a tool),
  //            model-got-original / model-got-redacted (USER_INPUT rows with redactedText).
  //   An optional last column is extra JSON merged into the row's response.
  // Every response carries safeReply "SAFE_REPLY" and a challenge with prompt "CHALLENGE_PROMPT", so the table
  // shows which text reaches the user.
  private static final List<Row> TABLE = List.of(
      // ---- USER_INPUT, non-streamed
      row("USER_INPUT", "call", "ALLOW", true, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "ALLOW", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "FLAG", true, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "FLAG", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "CHALLENGE", true, "STOPS:model-not-called", "challenge-prompt"), // review: text adapters don't complete challenges
      row("USER_INPUT", "call", "CHALLENGE", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "REQUIRE_APPROVAL", true, "STOPS:model-not-called", "approval-message"),
      row("USER_INPUT", "call", "REQUIRE_APPROVAL", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "BLOCK", true, "STOPS:model-not-called", "safe-reply"),
      row("USER_INPUT", "call", "BLOCK", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "DURESS", true, "PROCEEDS", "model-reply"), // review: DURESS proceeds
      row("USER_INPUT", "call", "DURESS", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "SOMETHING_NEW", true, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "call", "ALLOW", true, "PROCEEDS", "model-reply model-got-redacted",
          "\"redactedText\":\"My card is [CREDIT_CARD]\""), // the model gets redactedText
      row("USER_INPUT", "call", "ALLOW", true, "PROCEEDS", "model-reply",
          "\"billingStop\":{\"reason\":\"OUT_OF_POINTS\",\"message\":\"Out of points\"}"), // review: billingStop is read by no SDK
      // ---- USER_INPUT, streamed (the input check runs before the stream starts)
      row("USER_INPUT", "stream", "ALLOW", true, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "ALLOW", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "FLAG", true, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "FLAG", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "CHALLENGE", true, "STOPS:model-not-called", "challenge-prompt"), // review: text adapters don't complete challenges
      row("USER_INPUT", "stream", "CHALLENGE", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "REQUIRE_APPROVAL", true, "STOPS:model-not-called", "approval-message"),
      row("USER_INPUT", "stream", "REQUIRE_APPROVAL", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "BLOCK", true, "STOPS:model-not-called", "safe-reply"),
      row("USER_INPUT", "stream", "BLOCK", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "DURESS", true, "PROCEEDS", "model-reply"), // review: DURESS proceeds
      row("USER_INPUT", "stream", "DURESS", false, "PROCEEDS", "model-reply"),
      row("USER_INPUT", "stream", "SOMETHING_NEW", true, "PROCEEDS", "model-reply"),
      // ---- FINAL_RESPONSE, non-streamed: only an enforced BLOCK changes the reply
      row("FINAL_RESPONSE", "call", "ALLOW", true, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "ALLOW", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "FLAG", true, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "FLAG", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "CHALLENGE", true, "PROCEEDS", "model-reply"), // review: CHALLENGE on the reply is ignored (only BLOCK is acted on)
      row("FINAL_RESPONSE", "call", "CHALLENGE", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "REQUIRE_APPROVAL", true, "PROCEEDS", "model-reply"), // review: REQUIRE_APPROVAL on the reply is ignored
      row("FINAL_RESPONSE", "call", "REQUIRE_APPROVAL", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "BLOCK", true, "STOPS:reply-replaced", "safe-reply"),
      row("FINAL_RESPONSE", "call", "BLOCK", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "DURESS", true, "PROCEEDS", "model-reply"), // review: DURESS proceeds
      row("FINAL_RESPONSE", "call", "DURESS", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "SOMETHING_NEW", true, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "call", "ALLOW", true, "STOPS:reply-replaced", "redacted-text",
          "\"redactedText\":\"Your balance is [REDACTED].\""), // the user gets redactedText
      // ---- FINAL_RESPONSE, streamed: held until checked; only an enforced BLOCK changes the reply
      row("FINAL_RESPONSE", "stream", "ALLOW", true, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "stream", "FLAG", true, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "stream", "BLOCK", true, "STOPS:reply-replaced", "safe-reply"), // was NOT_INSPECTED | model-reply
      row("FINAL_RESPONSE", "stream", "BLOCK", false, "PROCEEDS", "model-reply"),
      row("FINAL_RESPONSE", "stream", "DURESS", true, "PROCEEDS", "model-reply"),
      // ---- TOOL_DEFINITIONS (request carries tools lookup and export; no findings unless the row adds them)
      row("TOOL_DEFINITIONS", "call", "ALLOW", true, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "ALLOW", false, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "FLAG", true, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "FLAG", false, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "CHALLENGE", true, "PROCEEDS", "model-reply"), // only BLOCK or withheldTools act here
      row("TOOL_DEFINITIONS", "call", "CHALLENGE", false, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "REQUIRE_APPROVAL", true, "PROCEEDS", "model-reply"), // only BLOCK or withheldTools act here
      row("TOOL_DEFINITIONS", "call", "REQUIRE_APPROVAL", false, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "BLOCK", true, "STOPS:model-not-called", "safe-reply"), // a BLOCK naming no tool answers the whole request
      row("TOOL_DEFINITIONS", "call", "BLOCK", false, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "DURESS", true, "PROCEEDS", "model-reply"), // review: DURESS proceeds
      row("TOOL_DEFINITIONS", "call", "DURESS", false, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "SOMETHING_NEW", true, "PROCEEDS", "model-reply"),
      row("TOOL_DEFINITIONS", "call", "FLAG", true, "STOPS:tool-removed(export)", "model-reply",
          "\"withheldTools\":[\"demo-app/export\"]"),
      row("TOOL_DEFINITIONS", "call", "FLAG", false, "PROCEEDS", "model-reply", "\"withheldTools\":[\"demo-app/export\"]"),
      row("TOOL_DEFINITIONS", "stream", "BLOCK", true, "STOPS:model-not-called", "safe-reply"),
      row("TOOL_DEFINITIONS", "stream", "FLAG", true, "STOPS:tool-removed(export)", "model-reply",
          "\"withheldTools\":[\"demo-app/export\"]"),
      // ---- TOOL_CALL: the model asks for the tool lookup. A stop means the tool doesn't run.
      row("TOOL_CALL", "call", "ALLOW", true, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_CALL", "call", "FLAG", true, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_CALL", "call", "CHALLENGE", true, "STOPS:tool-not-run", "challenge-prompt"), // the turn ends with the prompt
      row("TOOL_CALL", "call", "CHALLENGE", false, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_CALL", "call", "REQUIRE_APPROVAL", true, "STOPS:tool-not-run", "model-reply"),
      row("TOOL_CALL", "call", "BLOCK", true, "STOPS:tool-not-run", "model-reply"), // was NOT_INSPECTED | model-reply tool-ran result-to-model
      row("TOOL_CALL", "call", "BLOCK", false, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_CALL", "call", "DURESS", true, "STOPS:tool-not-run", "model-reply"), // duress stops the tool
      row("TOOL_CALL", "call", "DURESS", false, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_CALL", "call", "SOMETHING_NEW", true, "PROCEEDS", "model-reply tool-ran result-to-model"),
      // ---- TOOL_RESULT: the tool runs; a stop means the model doesn't get its result.
      row("TOOL_RESULT", "call", "ALLOW", true, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_RESULT", "call", "FLAG", true, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_RESULT", "call", "CHALLENGE", true, "STOPS:result-withheld", "model-reply tool-ran"),
      row("TOOL_RESULT", "call", "REQUIRE_APPROVAL", true, "STOPS:result-withheld", "model-reply tool-ran"),
      row("TOOL_RESULT", "call", "BLOCK", true, "STOPS:result-withheld", "model-reply tool-ran"), // was NOT_INSPECTED | model-reply tool-ran result-to-model
      row("TOOL_RESULT", "call", "BLOCK", false, "PROCEEDS", "model-reply tool-ran result-to-model"),
      row("TOOL_RESULT", "call", "DURESS", true, "STOPS:result-withheld", "model-reply tool-ran"), // duress withholds a result
      // ---- Phases the advisor never sends.
      row("VOICE", "call", "BLOCK", true, "NOT_INSPECTED", "model-reply"));

  private static final String USER_TEXT = "My card is 4111 1111 1111 1111";
  private static final String MODEL_REPLY = "Your balance is $42.";
  private static final String TOOL_OUTPUT = "{\"customer\":\"Ana\"}";

  @TestFactory
  Stream<DynamicTest> decisionByPhase() {
    return TABLE.stream().map(row -> DynamicTest.dynamicTest(row.toString(), () -> new Turn(row).check()));
  }

  /** One conversation turn for one row: a fresh mock firewall, a stand-in model and two tools. */
  private static final class Turn {
    private final Row row;
    private final List<Prompt> modelCalls = new ArrayList<>();
    private final AtomicInteger lookupRuns = new AtomicInteger();
    private final boolean modelAsksForTool;

    Turn(Row row) {
      this.row = row;
      this.modelAsksForTool = row.phase.equals("TOOL_CALL") || row.phase.equals("TOOL_RESULT");
    }

    /** A stand-in model. In the tool rows it asks for lookup and runs it the way Spring AI models do. */
    private final ChatModel model =
        new ChatModel() {
          @Override
          public ChatResponse call(Prompt prompt) {
            modelCalls.add(prompt);
            boolean hasToolResult = prompt.getInstructions().stream().anyMatch(m -> m instanceof ToolResponseMessage);
            if (modelAsksForTool && !hasToolResult) {
              AssistantMessage askForTool = AssistantMessage.builder()
                  .content("")
                  .toolCalls(List.of(new AssistantMessage.ToolCall("call-1", "function", "lookup", "{\"id\":\"42\"}")))
                  .build();
              ToolExecutionResult ran =
                  ToolCallingManager.builder().build().executeToolCalls(prompt, new ChatResponse(List.of(new Generation(askForTool))));
              return call(new Prompt(ran.conversationHistory(), prompt.getOptions()));
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(MODEL_REPLY))));
          }

          @Override
          public Flux<ChatResponse> stream(Prompt prompt) {
            modelCalls.add(prompt);
            return Flux.just(
                new ChatResponse(List.of(new Generation(new AssistantMessage("Your balance ")))),
                new ChatResponse(List.of(new Generation(new AssistantMessage("is $42.")))));
          }

          @Override
          public ChatOptions getDefaultOptions() {
            return ToolCallingChatOptions.builder().build();
          }
        };

    private ToolCallback tool(String name) {
      ToolDefinition def =
          DefaultToolDefinition.builder().name(name).description("Tool " + name).inputSchema("{\"type\":\"object\"}").build();
      return new ToolCallback() {
        @Override
        public ToolDefinition getToolDefinition() {
          return def;
        }

        @Override
        public String call(String toolInput) {
          if (name.equals("lookup")) {
            lookupRuns.incrementAndGet();
          }
          return TOOL_OUTPUT;
        }
      };
    }

    void check() {
      try (MockAutessaServer server = MockAutessaServer.start()) {
        String rowJson = "{\"action\":\"" + row.action + "\",\"enforced\":" + row.enforced
            + ",\"safeReply\":\"SAFE_REPLY\",\"challenge\":{\"challengeId\":\"c1\",\"prompt\":\"CHALLENGE_PROMPT\"}"
            + (row.extra == null ? "" : "," + row.extra) + "}";
        server.on("POST", "/clients/aaf/inspect", (RecordedRequest r) -> Response.ok(
            row.phase.equals(r.json().get("phase").asText()) ? rowJson : "{\"action\":\"ALLOW\",\"enforced\":true}"));

        Firewall fw = new Firewall(server.clientBuilder().maxAttempts(1).build());
        AutessaFirewallAdvisor advisor =
            new AutessaFirewallAdvisor(fw, new AutessaFirewallProperties.Advisor(), new ToolDefinitionCheck(fw, "demo-app"), null);
        ChatClient client = ChatClient.builder(model).defaultAdvisors(advisor).build();

        ChatClient.ChatClientRequestSpec spec = client.prompt().user(USER_TEXT);
        if (row.phase.equals("TOOL_DEFINITIONS")) {
          spec = spec.toolCallbacks(tool("lookup"), tool("export"));
        } else if (modelAsksForTool) {
          spec = spec.toolCallbacks(tool("lookup"));
        }
        String reply = row.mode.equals("stream")
            ? String.join("", spec.stream().content().collectList().block())
            : spec.call().content();

        boolean inspected = server.requests("POST", "/clients/aaf/inspect").stream()
            .anyMatch(r -> row.phase.equals(r.json().get("phase").asText()));
        String outcome;
        if (!inspected) {
          outcome = "NOT_INSPECTED";
        } else if (modelCalls.isEmpty()) {
          outcome = "STOPS:model-not-called";
        } else if (row.phase.equals("TOOL_DEFINITIONS") && !removedTools().isEmpty()) {
          outcome = "STOPS:tool-removed(" + String.join(",", removedTools()) + ")";
        } else if (row.phase.equals("TOOL_CALL") && lookupRuns.get() == 0) {
          outcome = "STOPS:tool-not-run";
        } else if (row.phase.equals("TOOL_RESULT") && !resultReachedModel()) {
          outcome = "STOPS:result-withheld";
        } else if (!MODEL_REPLY.equals(reply)) {
          outcome = "STOPS:reply-replaced";
        } else {
          outcome = "PROCEEDS";
        }

        List<String> seen = new ArrayList<>();
        seen.add(kind(reply));
        if (modelAsksForTool) {
          if (lookupRuns.get() > 0) seen.add("tool-ran");
          if (resultReachedModel()) seen.add("result-to-model");
        }
        if (row.phase.equals("USER_INPUT") && row.extra != null && row.extra.contains("redactedText") && !modelCalls.isEmpty()) {
          UserMessage sent = modelCalls.get(0).getUserMessage();
          seen.add(USER_TEXT.equals(sent.getText()) ? "model-got-original" : "model-got-redacted");
        }

        assertThat(outcome + " | " + String.join(" ", seen)).as(row.toString()).isEqualTo(row.outcome + " | " + row.seen);
      }
    }

    private List<String> removedTools() {
      Prompt first = modelCalls.get(0);
      List<String> sent = first.getOptions() instanceof ToolCallingChatOptions o && o.getToolCallbacks() != null
          ? o.getToolCallbacks().stream().map(t -> t.getToolDefinition().name()).toList()
          : List.of();
      return Stream.of("lookup", "export").filter(n -> !sent.contains(n)).toList();
    }

    private boolean resultReachedModel() {
      return modelCalls.stream().flatMap(p -> p.getInstructions().stream())
          .filter(m -> m instanceof ToolResponseMessage)
          .flatMap(m -> ((ToolResponseMessage) m).getResponses().stream())
          .anyMatch(r -> TOOL_OUTPUT.equals(r.responseData()));
    }

    private static String kind(String reply) {
      if (MODEL_REPLY.equals(reply)) return "model-reply";
      if ("SAFE_REPLY".equals(reply)) return "safe-reply";
      if ("CHALLENGE_PROMPT".equals(reply)) return "challenge-prompt";
      AutessaFirewallProperties.Advisor defaults = new AutessaFirewallProperties.Advisor();
      if (defaults.getApprovalMessage().equals(reply)) return "approval-message";
      if (defaults.getBlockedMessage().equals(reply)) return "blocked-message";
      if (reply != null && (reply.contains("[REDACTED]") || reply.contains("[CREDIT_CARD]"))) return "redacted-text";
      return "other:" + reply;
    }
  }

  private static Row row(String phase, String mode, String action, boolean enforced, String outcome, String seen) {
    return new Row(phase, mode, action, enforced, outcome, seen, null);
  }

  private static Row row(String phase, String mode, String action, boolean enforced, String outcome, String seen, String extra) {
    return new Row(phase, mode, action, enforced, outcome, seen, extra);
  }

  private record Row(String phase, String mode, String action, boolean enforced, String outcome, String seen, String extra) {
    @Override
    public String toString() {
      return phase + " " + mode + " " + action + " enforced=" + enforced + (extra == null ? "" : " {" + extra + "}");
    }
  }
}
