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

package com.autessa.spring.boot.firewall.ai;

import com.autessa.core.errors.AutessaException;
import com.autessa.firewall.AskToVerify;
import com.autessa.firewall.AutessaToolOptions;
import com.autessa.firewall.Decision;
import com.autessa.firewall.Firewall;
import com.autessa.firewall.InspectResult;
import com.autessa.firewall.RunToolOptions;
import com.autessa.firewall.ToolRun;
import com.autessa.firewall.ToolToRun;
import com.autessa.firewall.VerificationOptions;
import com.autessa.firewall.VerificationOutcome;
import com.autessa.firewall.VerifiedCheck;
import com.autessa.generated.model.FirewallCantVerify;
import com.autessa.generated.model.FirewallToolDefinition;
import com.autessa.generated.model.FirewallToolDisclosure;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.spring.boot.ai.AutessaToolCallbackProvider;
import com.autessa.spring.boot.firewall.AutessaFirewallListener;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import com.autessa.spring.boot.firewall.FirewallVerification;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.metadata.ToolMetadata;

/** One chat call: who it is for, its checks, its tools, and what was found. Any thread may use it. */
final class FirewallTurn {

  /** Tool-context key: the turn a tool call belongs to. */
  private static final String TOOL_TURN = "autessa.firewall.turn";
  /** What Spring AI calls the messages so far in a tool's context. */
  private static final String TOOL_CALL_HISTORY = "TOOL_CALL_HISTORY";
  private static final Logger log = LoggerFactory.getLogger(AutessaFirewallAdvisor.class);
  private static final AtomicBoolean HISTORY_WARNED = new AtomicBoolean();

  final Firewall firewall;
  final AutessaFirewallProperties.Advisor settings;
  final String sessionId;
  private final List<AutessaFirewallListener> listeners;
  private final InspectRequest who;
  private final AskToVerify ask;

  private final Map<String, Object> verdicts = new ConcurrentHashMap<>();
  private final List<InspectResponse> toolCalls = new CopyOnWriteArrayList<>();
  private final List<InspectResponse> toolResults = new CopyOnWriteArrayList<>();
  private final List<FirewallVerification> verifications = new CopyOnWriteArrayList<>();
  /** The tools on the request, before anything was withheld. */
  private volatile List<FirewallToolDefinition> tools = List.of();
  /** The names of the tools it lost, as they were last logged. */
  private volatile List<String> withheld = List.of();
  /** The tools the request names with {@code toolNames}, resolved by Spring AI when called. */
  private final Set<String> namedTools = ConcurrentHashMap.newKeySet();
  /** The tool context the app gave, before the turn was added to it. */
  private volatile Map<String, Object> appToolContext = Map.of();
  /** What a call ran with, for each call that had to be changed. */
  private final Map<Call, String> changed = new ConcurrentHashMap<>();
  private volatile boolean historyIsCleaned;

  /** A call as the model made it. */
  private record Call(String tool, String arguments) {}

  FirewallTurn(Firewall firewall, AutessaFirewallProperties.Advisor settings, List<AutessaFirewallListener> listeners,
      String sessionId, InspectRequest who, AskToVerify ask) {
    this.firewall = firewall;
    this.settings = settings;
    this.listeners = listeners;
    this.sessionId = sessionId;
    this.who = who;
    this.ask = ask;
  }

  /** The turn a prompt or a tool list belongs to, or {@code null}. */
  static FirewallTurn of(ChatOptions options) {
    return options instanceof ToolCallingChatOptions o ? in(o.getToolContext()) : null;
  }

  /** The turn a tool call belongs to, or {@code null}. */
  static FirewallTurn of(ToolContext context) {
    return context == null ? null : in(context.getContext());
  }

  private static FirewallTurn in(Map<String, Object> context) {
    return context != null && context.get(TOOL_TURN) instanceof FirewallTurn turn ? turn : null;
  }

  // ---------------------------------------------------------------- checks

  VerifiedCheck checkInput(String text) {
    return check("USER_INPUT", null, () -> firewall.checkInput(sessionId, text, who));
  }

  VerifiedCheck checkReply(String text) {
    return check("FINAL_RESPONSE", null, () -> firewall.checkOutput(sessionId, text, who));
  }

  private VerifiedCheck check(String phase, String tool, Supplier<InspectResult> step) {
    VerifiedCheck c = firewall.checkWithVerification(() -> seen(step.get(), phase),
        new VerificationOptions().ask(ask).conversationId(sessionId).subjectId(who.getSubjectId()).toolName(tool)
            .voice(speaks()));
    verified(tool, c.verification(), c.verdict().getCantVerify(), c.until());
    return c;
  }

  private boolean speaks() {
    return Boolean.TRUE.equals(who.getVoice());
  }

  /** Tells the listeners and remembers a verdict for the response context. */
  private InspectResult seen(InspectResult v, String phase) {
    switch (phase) {
      case "TOOL_CALL" -> toolCalls.add(v);
      case "TOOL_RESULT" -> toolResults.add(v);
      case "TOOL_DEFINITIONS" -> verdicts.put(AutessaFirewallAdvisor.TOOL_DEFINITIONS_VERDICT, v);
      case "USER_INPUT" -> verdicts.put(AutessaFirewallAdvisor.USER_INPUT_VERDICT, v);
      default -> verdicts.put(AutessaFirewallAdvisor.FINAL_RESPONSE_VERDICT, v);
    }
    for (AutessaFirewallListener l : listeners) {
      try {
        l.onVerdict(phase, sessionId, v);
      } catch (RuntimeException e) {
        log.warn("An AutessaFirewallListener failed: {}", e.getMessage());
      }
    }
    return v;
  }

  private void verified(String tool, VerificationOutcome outcome, FirewallCantVerify cant, String until) {
    if (outcome == null && cant == null) {
      return;
    }
    FirewallVerification v = new FirewallVerification(sessionId, who.getSubjectId(), tool, outcome, cant,
        until != null || cant == null ? until : cant.getUntil());
    verifications.add(v);
    for (AutessaFirewallListener l : listeners) {
      try {
        l.onVerification(v);
      } catch (RuntimeException e) {
        log.warn("An AutessaFirewallListener failed: {}", e.getMessage());
      }
    }
  }

  /**
   * Whether a step goes ahead although its check failed. A conversation or firewall id that can't be used is a mistake in
   * the app, so it is thrown instead of being hidden behind a blocked message. Nothing goes ahead for a caller who gave
   * up: an interrupted thread says nothing about whether Autessa can be reached.
   */
  boolean passesUnchecked(AutessaException e, String what) {
    String code = e.getCode() == null ? "" : e.getCode();
    if (code.startsWith("CONVERSATION_ID_") || code.equals("FIREWALL_ID_MISSING")) {
      throw e;
    }
    log.warn("Autessa firewall could not check {}: {}", what, e.getMessage());
    return settings.isFailOpen() && !Thread.currentThread().isInterrupted() && Firewall.failModeApplies(e);
  }

  /** What was found so far, for the response context. */
  Map<String, Object> found() {
    Map<String, Object> all = new HashMap<>(verdicts);
    if (!toolCalls.isEmpty()) {
      all.put(AutessaFirewallAdvisor.TOOL_CALL_VERDICTS, List.copyOf(toolCalls));
    }
    if (!toolResults.isEmpty()) {
      all.put(AutessaFirewallAdvisor.TOOL_RESULT_VERDICTS, List.copyOf(toolResults));
    }
    if (!verifications.isEmpty()) {
      all.put(AutessaFirewallAdvisor.VERIFICATIONS, List.copyOf(verifications));
    }
    return all;
  }

  // ---------------------------------------------------------------- the tools on the request

  /**
   * {@code options} with only the tools the model may have, each checked when it runs, and with this turn in the tool
   * context. Null when this version of Spring AI has no way to do that.
   *
   * @param resolver the definitions of tools that are named by name, as far as they are known
   */
  ChatOptions withTools(ToolCallingChatOptions options, Function<Set<String>, List<ToolDefinition>> resolver) {
    List<ToolCallback> callbacks = options.getToolCallbacks() == null ? List.of() : options.getToolCallbacks();
    Set<String> names = SpringAiOptions.toolNames(options);
    if (settings.isInspectToolDefinitions()) {
      List<ToolDefinition> all = new ArrayList<>(callbacks.stream().map(ToolCallback::getToolDefinition).toList());
      if (!names.isEmpty()) {
        all.addAll(resolver.apply(names));
      }
      tools = definitions(all);
      Set<String> may = mayHave(tools);
      callbacks = callbacks.stream().filter(cb -> may.contains(cb.getToolDefinition().name())).toList();
      Set<String> known = new HashSet<>(all.stream().map(ToolDefinition::name).toList());
      names = new HashSet<>(names);
      names.removeIf(n -> known.contains(n) && !may.contains(n));
    }
    Map<String, Object> context = options.getToolContext() == null ? Map.of() : options.getToolContext();
    appToolContext = new HashMap<>(context);
    namedTools.addAll(names);
    context = new HashMap<>(context);
    context.put(TOOL_TURN, this);
    return SpringAiOptions.with(options, settings.isInspectTools() ? checked(callbacks) : callbacks, names, context);
  }

  private List<FirewallToolDefinition> definitions(List<ToolDefinition> all) {
    return all.stream().map(d -> ToolValues.definition(d, settings)).toList();
  }

  /** The names of the tools in {@code list} that the model may have. None when that can't be checked. */
  private Set<String> mayHave(List<FirewallToolDefinition> list) {
    Set<String> names = new HashSet<>();
    try {
      firewall.toolsToOffer(sessionId, list, who, v -> seen(v, "TOOL_DEFINITIONS")).forEach(t -> names.add(t.getName()));
    } catch (AutessaException e) {
      if (passesUnchecked(e, "the tool list")) {
        list.forEach(t -> names.add(t.getName()));
      }
    }
    List<String> out = list.stream().map(FirewallToolDefinition::getName).filter(n -> !names.contains(n)).toList();
    if (!out.equals(withheld)) {
      withheld = out;
      log.warn("Autessa firewall removed tools from the request: {}", out);
    }
    return names;
  }

  /** What the model gets of the tools that are about to be sent to it, which can have more than the request has. */
  List<ToolDefinition> offered(List<ToolDefinition> all) {
    if (!settings.isInspectToolDefinitions() || all.isEmpty()) {
      return all;
    }
    // The same list as before is only sent again when the agent's settings changed meanwhile.
    Set<String> known = new HashSet<>(tools.stream().map(FirewallToolDefinition::getName).toList());
    List<FirewallToolDefinition> list = new ArrayList<>(tools);
    list.addAll(definitions(all.stream().filter(d -> !known.contains(d.name())).toList()));
    Set<String> may = mayHave(list);
    return all.stream().filter(d -> may.contains(d.name())).toList();
  }

  private List<ToolCallback> checked(List<ToolCallback> callbacks) {
    List<ToolCallback> out = new ArrayList<>();
    callbacks.forEach(cb -> out.add(cb instanceof CheckedTool ? cb : new CheckedTool(cb)));
    return out;
  }

  /** {@code prompt} with the tools checked that are only on the chat model's own options. */
  Prompt withEveryToolChecked(Prompt prompt) {
    if (!settings.isInspectTools() || !(prompt.getOptions() instanceof ToolCallingChatOptions o)
        || o.getToolCallbacks() == null || o.getToolCallbacks().stream().allMatch(CheckedTool.class::isInstance)) {
      return prompt;
    }
    ChatOptions options = SpringAiOptions.with(o, checked(o.getToolCallbacks()), null, null);
    if (options == null) {
      throw new IllegalStateException("The Autessa firewall can't check the tools of this chat model");
    }
    return new Prompt(prompt.getInstructions(), options);
  }

  // ---------------------------------------------------------------- running a tool

  /** A tool the model's tool execution runs in this turn. */
  private final class CheckedTool implements ToolCallback {
    private final ToolCallback delegate;

    CheckedTool(ToolCallback delegate) {
      this.delegate = delegate instanceof FirewallToolCallbackResolver.Resolved r ? r.tool : delegate;
    }

    @Override
    public ToolDefinition getToolDefinition() {
      return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
      return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
      return call(toolInput, null);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
      return run(delegate, toolInput, toolContext);
    }
  }

  /**
   * A tool the model's tool execution found by name: checked when the request named it, else it isn't on the request
   * (withheld by the firewall, from the history, or made up) and doesn't run.
   */
  String runResolved(ToolCallback tool, String toolInput, ToolContext toolContext) {
    String name = tool.getToolDefinition().name();
    if (namedTools.contains(name)) {
      return settings.isInspectTools() ? run(tool, toolInput, toolContext) : call(tool, toolInput, toolContext);
    }
    log.warn("Autessa firewall didn't run tool {}: it isn't on the request", name);
    return Firewall.decide(new InspectResponse().action("BLOCK"), "TOOL_CALL").toolResult();
  }

  /** A changed call that no longer fits the tool. It has no text of the call's. */
  private static final class NoLongerFits extends RuntimeException {
    private static final long serialVersionUID = 1L;
  }

  /** One tool call from start to end; what the model gets for it. */
  private String run(ToolCallback tool, String toolInput, ToolContext toolContext) {
    String name = tool.getToolDefinition().name();
    ToolValues.Args sent = ToolValues.Args.of(toolInput);
    if (tool.getClass().getEnclosingClass() == AutessaToolCallbackProvider.class) {
      return runAutessaTool(name, toolInput, sent);
    }
    List<Map<String, Object>> ranWith = new ArrayList<>(1);
    ToolRun r;
    try {
      r = firewall.runTool(sessionId, new ToolToRun(name, sent.map(), args -> {
        // Read again from its text, because the tool may change what it gets.
        String input = remember(name, toolInput, sent, args);
        ranWith.add(ToolValues.Args.of(input).map());
        try {
          return new ToolValues.Output(call(tool, input, toolContext));
        } catch (RuntimeException e) {
          if (sent.differFrom(args) && neverRan(e)) {
            throw new NoLongerFits();
          }
          throw e;
        }
      }), new RunToolOptions(about(name)).ask(ask).failOpen(settings.isFailOpen()).onVerdict(this::seen));
    } catch (NoLongerFits e) {
      return "Invalid arguments: something had to be taken out of this call, and what is left doesn't fit the tool. It "
          + "didn't run.";
    } catch (ToolExecutionException e) {
      // Spring AI turns this into the tool's result for the model: its text is checked like any other result.
      String stop = stopped(name, e.getMessage(), ranWith.get(0));
      if (stop != null) {
        return stop;
      }
      throw e;
    }
    remember(name, toolInput, sent, r.args());
    verified(name, r.verification(), r.cantVerify(), null);
    if (r.ok()) {
      return ((ToolValues.Output) r.result()).text();
    }
    log.warn("Autessa firewall stopped a call to tool {}, or its result", name);
    return r.text();
  }

  /** What the model gets instead of a tool's error, or {@code null} to pass it on. */
  private String stopped(String name, String text, Map<String, Object> ranWith) {
    if (text == null || text.isBlank()) {
      return null;
    }
    try {
      InspectRequest about = about(name).args(ranWith);
      Decision d = check("TOOL_RESULT", name,
          () -> firewall.checkToolResult(sessionId, name, ToolValues.value(text), about)).decision();
      return d.proceed() ? null
          : d.toolResult() != null ? d.toolResult() : Firewall.UNCHECKED_RESULT;
    } catch (AutessaException e) {
      return passesUnchecked(e, "the error of tool " + name) ? null : Firewall.UNCHECKED_RESULT;
    }
  }

  /** One of Autessa's own tools: this agent's settings apply on Autessa's side, so nothing is checked here. */
  private String runAutessaTool(String name, String toolInput, ToolValues.Args sent) {
    if (!sent.readable()) {
      return ToolValues.error("Invalid tool input: it isn't a JSON object");
    }
    ToolRun r = firewall.runAutessaTool(sessionId, name, sent.map(),
        new AutessaToolOptions().subjectId(who.getSubjectId()).voice(speaks()).ask(ask));
    remember(name, toolInput, sent, r.args());
    verified(name, r.verification(), r.cantVerify(), null);
    return r.ok() ? ToolValues.ofAutessa((JsonNode) r.result(), r.isError()) : r.text();
  }

  /** The fields of every check of this tool, with what the settings say about it. */
  private InspectRequest about(String name) {
    InspectRequest r = new InspectRequest().subjectId(who.getSubjectId()).callId(who.getCallId()).voice(who.getVoice())
        .origin(who.getOrigin()).toolServer(settings.getToolServers().get(name))
        .toolType(settings.getToolTypes().get(name));
    if (settings.getGatedTools().contains(name)) {
      r.toolGated(true);
    }
    if (settings.getSensitiveTools().contains(name)) {
      r.toolDisclosure(new FirewallToolDisclosure().sensitive(true));
    }
    return r;
  }

  /** The text of the arguments a call ran with. When they were changed, the history gets them too. */
  private String remember(String name, String toolInput, ToolValues.Args sent, Map<String, Object> args) {
    if (!sent.differFrom(args)) {
      return toolInput;
    }
    String now = ToolValues.json(args);
    changed.put(new Call(name, toolInput), now);
    if (!historyIsCleaned && HISTORY_WARNED.compareAndSet(false, true)) {
      log.warn("Autessa firewall took something out of a call to tool {}, and the tool only got the rest, but the "
          + "conversation's history still has all of it. Give your chat model a FirewallToolCallingManager.", name);
    }
    return now;
  }

  /**
   * Runs the tool with the tool context the app gave, without what was added to it. A tool that takes no context gets none
   * when the app gave none.
   */
  private String call(ToolCallback tool, String toolInput, ToolContext toolContext) {
    if (toolContext == null || appToolContext.isEmpty()) {
      return tool.call(toolInput);
    }
    Map<String, Object> context = new HashMap<>(toolContext.getContext());
    context.remove(TOOL_TURN);
    if (context.get(TOOL_CALL_HISTORY) instanceof List<?> history) {
      context.put(TOOL_CALL_HISTORY, cleaned(history));
    }
    return tool.call(toolInput, new ToolContext(context));
  }

  /**
   * True when reading the arguments failed, before the tool's own code ran: Spring AI's reader is on the stack of the
   * error, and the call of the tool's code isn't.
   */
  private static boolean neverRan(Throwable error) {
    boolean reading = false;
    Throwable e = error;
    for (int depth = 0; e != null && depth < 10; depth++, e = e.getCause()) {
      for (StackTraceElement at : e.getStackTrace()) {
        if (at.getClassName().startsWith("org.springframework.ai.tool.") && at.getMethodName().equals("callMethod")) {
          return false;
        }
        reading |= at.getClassName().equals("org.springframework.ai.util.json.JsonParser")
            && (at.getMethodName().equals("fromJson") || at.getMethodName().equals("toTypedObject"));
      }
    }
    return reading;
  }

  // ---------------------------------------------------------------- the history

  /** The conversation's history gets the changed arguments: {@link FirewallToolCallingManager} is at work. */
  void historyIsCleaned() {
    historyIsCleaned = true;
  }

  /** {@code messages} with what each changed call ran with, in place of what the model sent. */
  <M> List<M> cleaned(List<M> messages) {
    if (changed.isEmpty()) {
      return messages;
    }
    List<M> out = new ArrayList<>(messages.size());
    for (M m : messages) {
      @SuppressWarnings("unchecked")
      M clean = m instanceof AssistantMessage a ? (M) cleaned(a) : m;
      out.add(clean);
    }
    return out;
  }

  AssistantMessage cleaned(AssistantMessage message) {
    if (changed.isEmpty() || message.getToolCalls().stream().noneMatch(c -> changed.containsKey(key(c)))) {
      return message;
    }
    return AssistantMessage.builder().content(message.getText()).properties(message.getMetadata())
        .media(message.getMedia())
        .toolCalls(message.getToolCalls().stream().map(c -> new AssistantMessage.ToolCall(
            c.id(), c.type(), c.name(), changed.getOrDefault(key(c), c.arguments()))).toList())
        .build();
  }

  private static Call key(AssistantMessage.ToolCall c) {
    return new Call(c.name(), c.arguments());
  }
}
