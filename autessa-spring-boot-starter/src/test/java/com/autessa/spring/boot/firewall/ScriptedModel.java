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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.function.FunctionToolCallback;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;

/** A stand-in model: no LLM. It asks for the tools it is told to, runs them the way Spring AI's models do, then answers. */
final class ScriptedModel implements ChatModel {

  /** Every prompt it got, in order. */
  final List<Prompt> prompts = Collections.synchronizedList(new ArrayList<>());
  /** The tools it was given with each prompt. */
  final List<List<String>> offered = Collections.synchronizedList(new ArrayList<>());
  /** What it read as the results of its calls. */
  final List<String> results = Collections.synchronizedList(new ArrayList<>());

  ToolCallingManager manager;
  List<AssistantMessage.ToolCall> calls = List.of();
  /** What it answers, in the parts a stream has. */
  String[] reply = {"Your balance ", "is $42."};
  /** Tools of its own, as a chat model's default options can have. */
  List<ToolCallback> own = List.of();

  ScriptedModel(ToolCallingManager manager) {
    this.manager = manager;
  }

  /** Asks for one more tool, then answers. */
  ScriptedModel asks(String tool, String arguments) {
    List<AssistantMessage.ToolCall> all = new ArrayList<>(calls);
    all.add(new AssistantMessage.ToolCall("call-" + all.size(), "function", tool, arguments));
    calls = List.copyOf(all);
    return this;
  }

  ScriptedModel says(String... parts) {
    reply = parts;
    return this;
  }

  /** A tool that takes any arguments. */
  static ToolCallback tool(String name, Function<String, String> run) {
    ToolDefinition d =
        ToolDefinition.builder().name(name).description("Tool " + name).inputSchema("{\"type\":\"object\"}").build();
    return new ToolCallback() {
      @Override
      public ToolDefinition getToolDefinition() {
        return d;
      }

      @Override
      public String call(String input) {
        return run.apply(input);
      }
    };
  }

  static <I> ToolCallback typed(String name, Class<I> type, Function<I, Object> run) {
    return FunctionToolCallback.builder(name, run).description("Tool " + name).inputType(type).build();
  }

  static String content(ChatClient.ChatClientRequestSpec spec, boolean stream) {
    return stream ? String.join("", spec.stream().content().collectList().block()) : spec.call().content();
  }

  private Prompt withOwnTools(Prompt prompt) {
    prompts.add(prompt);
    ToolCallingChatOptions o = (ToolCallingChatOptions) prompt.getOptions().copy();
    o.setToolCallbacks(ToolCallingChatOptions.mergeToolCallbacks(
        o.getToolCallbacks() == null ? List.of() : o.getToolCallbacks(), own));
    offered.add(manager.resolveToolDefinitions(o).stream().map(ToolDefinition::name).toList());
    return new Prompt(prompt.getInstructions(), o);
  }

  private boolean answers(Prompt prompt) {
    List<Message> all = prompt.getInstructions();
    if (all.get(all.size() - 1) instanceof ToolResponseMessage m) {
      m.getResponses().forEach(r -> results.add(r.responseData()));
      return true;
    }
    return calls.isEmpty();
  }

  private ChatResponse asking() {
    return new ChatResponse(
        List.of(new Generation(AssistantMessage.builder().content("").toolCalls(calls).build())));
  }

  private static ChatResponse of(String text) {
    return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
  }

  @Override
  public ChatResponse call(Prompt given) {
    Prompt prompt = withOwnTools(given);
    if (answers(prompt)) {
      return of(String.join("", reply));
    }
    if (!ToolCallingChatOptions.isInternalToolExecutionEnabled(prompt.getOptions())) {
      return asking();
    }
    ToolExecutionResult ran = manager.executeToolCalls(prompt, asking());
    return ran.returnDirect()
        ? new ChatResponse(ToolExecutionResult.buildGenerations(ran))
        : call(new Prompt(ran.conversationHistory(), given.getOptions()));
  }

  @Override
  public Flux<ChatResponse> stream(Prompt given) {
    return Flux.defer(() -> {
      Prompt prompt = withOwnTools(given);
      if (answers(prompt)) {
        return Flux.fromArray(reply).map(ScriptedModel::of);
      }
      if (!ToolCallingChatOptions.isInternalToolExecutionEnabled(prompt.getOptions())) {
        return Flux.just(asking());
      }
      return Flux.defer(() -> {
        ToolExecutionResult ran = manager.executeToolCalls(prompt, asking());
        return stream(new Prompt(ran.conversationHistory(), given.getOptions()));
      }).subscribeOn(Schedulers.boundedElastic());
    });
  }

  @Override
  public ChatOptions getDefaultOptions() {
    return ToolCallingChatOptions.builder().build();
  }

  /** Everything it ever got, as text: messages, the calls in them and their results. */
  String everythingItSaw() {
    StringBuilder out = new StringBuilder();
    for (Prompt p : prompts) {
      p.getInstructions().forEach(m -> out.append(text(m)).append('\n'));
    }
    return out.toString();
  }

  static String text(Message m) {
    return m.getText() + (m instanceof AssistantMessage a ? a.getToolCalls() : "")
        + (m instanceof ToolResponseMessage t ? t.getResponses() : "");
  }
}
