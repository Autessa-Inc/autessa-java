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
import com.autessa.firewall.ChallengeResult;
import com.autessa.firewall.Decision;
import com.autessa.firewall.Firewall;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.generated.model.ToolDisclosureDto;
import com.autessa.spring.boot.firewall.AutessaFirewallListener;
import com.autessa.spring.boot.ai.AutessaToolCallbackProvider;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * A Spring AI advisor that runs the Autessa firewall around every chat call, and does what the firewall's answer
 * says ({@link Firewall#decide}).
 *
 * <ol>
 *   <li><b>Tool definitions</b>: when the request carries tools, their definitions are checked (once per distinct
 *       set). Tools the firewall withholds are left out of the request, and the turn goes on without them. When it
 *       stops the definitions without naming a tool, all of them are left out.
 *   <li><b>User input</b>: a stopped message is answered with the policy's safe reply, without calling the model.
 *   <li><b>Tool calls</b> (TOOL_CALL): each tool the request carries as a {@link ToolCallback} is checked before it
 *       runs. A stopped tool doesn't run, and the model gets a short text as its result. When an admin must approve
 *       the call first, that text says so; the same call runs once it is approved and the model makes it again in
 *       the same conversation.
 *   <li><b>Tool results</b> (TOOL_RESULT): what a tool returned (or the text of a {@code ToolExecutionException} it
 *       threw) is checked before the model sees it. The model gets a short text instead of a stopped result.
 *   <li><b>Model reply</b>: a stopped reply is replaced with the safe reply, on {@code call()} and on {@code
 *       stream()}. A streamed reply is held until its check passes (the user gets it in one piece, not token by
 *       token); {@code autessa.firewall.advisor.inspect-streamed-response=false} passes it through unchecked instead.
 * </ol>
 *
 * <p>When the firewall asks for a check of who the person is (on the user's message or at a tool call), a {@link
 * ChallengeHandler} gets their answer. If it passes, the same step is checked again and the new answer decides.
 * Without a handler, or without a pass, the step is stopped.
 *
 * <p>When a step passes and the verdict carries {@code redactedText} (personal data masked), that is used instead
 * of the original. In monitor mode ({@code enforced: false}) nothing is stopped, withheld or replaced.
 *
 * <p>When a check can't be made, the step is stopped. {@code autessa.firewall.advisor.fail-open=true} lets it
 * through instead, but only when Autessa can't be reached or fails ({@link Firewall#failModeApplies}).
 *
 * <p>A stopped user message never reaches the advisors after this one, so with the default order a chat memory
 * advisor never stores it. On {@code call()} the reply is checked by {@link #replyCheck()}, which runs next to the
 * model, so chat memory stores the checked (masked or replaced) reply, never the original. If your app keeps its own
 * history, store the message only when the {@link #USER_INPUT_VERDICT} in the response context is present and {@link
 * Firewall#stops(InspectResponse)} is false for it, and store its {@code redactedText} when the verdict carries one.
 *
 * <p>Tool checks cover the tools on the request as {@code ToolCallback}s (what {@code .tools(...)}, {@code
 * .toolCallbacks(...)} and {@code defaultTools(...)} give), run by the model's own tool execution or by a {@link
 * org.springframework.ai.chat.client.advisor.ToolCallAdvisor} ordered after this advisor. Tools Spring AI finds by
 * name (named with {@code toolNames}, or called by the model without being on the request) go through {@link
 * FirewallToolCallbackResolver}, which the starter puts around the resolver bean: a named tool is checked the same
 * way, and one that isn't on the request doesn't run. Tools your code runs itself ({@code
 * internalToolExecutionEnabled=false}) and tools set on the model's own default options aren't seen: check those
 * with {@link Firewall#checkToolCall} and {@link Firewall#checkToolResult}. Autessa agent tools ({@link
 * AutessaToolCallbackProvider}) get their TOOL_CALL check on the Autessa server, so here only their results are
 * checked, unless they are gated. On Spring AI 2 the request this advisor sees carries no tools (Spring AI's own
 * {@code ToolCallingAdvisor} holds them), so tool definitions, calls and results aren't checked there.
 *
 * <p>Pass a session id per conversation so the firewall can track it:
 *
 * <pre>{@code
 * chatClient.prompt().user(text)
 *     .advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, conversationId))
 *     .call().content();
 * }</pre>
 *
 * <p>Without one, the chat memory conversation id is used. With neither, the call is refused with an {@link
 * IllegalStateException} before any firewall call (it is not an {@link AutessaException}, so {@code fail-open}
 * never turns it into an allow). Set {@code autessa.firewall.advisor.missing-session=per-call} to check such a call as a
 * new conversation instead; tries and approvals then don't carry across turns. An id that can't stand for one
 * conversation (a placeholder, or too short) throws too. Verdicts are put in
 * the response context under {@link #USER_INPUT_VERDICT}, {@link #FINAL_RESPONSE_VERDICT},
 * {@link #TOOL_DEFINITIONS_VERDICT}, {@link #TOOL_CALL_VERDICTS} and {@link #TOOL_RESULT_VERDICTS}.
 */
public class AutessaFirewallAdvisor implements CallAdvisor, StreamAdvisor {

  /** Advisor param: the session (conversation) id. */
  public static final String SESSION_ID = "autessa.sessionId";

  /** Advisor param: the end user's id, for challenges and per-person limits. */
  public static final String SUBJECT_ID = "autessa.subjectId";

  public static final String USER_INPUT_VERDICT = "autessa.firewall.userInput";
  public static final String FINAL_RESPONSE_VERDICT = "autessa.firewall.finalResponse";
  public static final String TOOL_DEFINITIONS_VERDICT = "autessa.firewall.toolDefinitions";

  /** Response context: the TOOL_CALL verdicts of this call, in order ({@code List<InspectResponse>}). */
  public static final String TOOL_CALL_VERDICTS = "autessa.firewall.toolCalls";

  /** Response context: the TOOL_RESULT verdicts of this call, in order ({@code List<InspectResponse>}). */
  public static final String TOOL_RESULT_VERDICTS = "autessa.firewall.toolResults";

  /**
   * Response context: the {@link ChallengeResult} when a {@link ChallengeHandler} answered a challenge (on the user's
   * message or at a tool call).
   */
  public static final String CHALLENGE_RESULT = "autessa.firewall.challengeResult";

  /** The order of {@link #replyCheck()}: after chat memory advisors, just before the model is called. */
  public static final int REPLY_CHECK_ORDER = Ordered.LOWEST_PRECEDENCE - 1000;

  /** Tool-context key: the turn a tool call belongs to (see {@link FirewallToolCallbackResolver}). */
  static final String TOOL_TURN = "autessa.firewall.turn";

  /** Advisor-context key: the turn {@link #replyCheck()} checks the reply for. */
  private static final String REPLY_TURN = "autessa.firewall.replyTurn";
  private static final String REPLY_CHECKED = "autessa.firewall.replyChecked";
  private static final String MEMORY_CONVERSATION_ID = "chat_memory_conversation_id";
  private static final Logger log = LoggerFactory.getLogger(AutessaFirewallAdvisor.class);
  private static final ObjectMapper JSON = new ObjectMapper();

  /** Stands in for the verdict when a check can't be made. */
  private static final InspectResponse UNCHECKED = new InspectResponse().action("BLOCK");

  private final Firewall firewall;
  private final AutessaFirewallProperties.Advisor settings;
  private final ToolDefinitionCheck toolCheck;
  private final List<AutessaFirewallListener> listeners;
  private final CallAdvisor replyCheck = new ReplyCheck();
  private final ChallengeHandler challengeHandler;
  private final AtomicBoolean missingSessionWarned = new AtomicBoolean();

  public AutessaFirewallAdvisor(
      Firewall firewall,
      AutessaFirewallProperties.Advisor settings,
      ToolDefinitionCheck toolCheck,
      List<AutessaFirewallListener> listeners) {
    this(firewall, settings, toolCheck, listeners, null);
  }

  /**
   * @param challengeHandler gets the person's answer to a challenge on the user's message or at a tool call, or
   *     {@code null} when the app has no way to ask (the default): the step is then stopped
   */
  public AutessaFirewallAdvisor(
      Firewall firewall,
      AutessaFirewallProperties.Advisor settings,
      ToolDefinitionCheck toolCheck,
      List<AutessaFirewallListener> listeners,
      ChallengeHandler challengeHandler) {
    this.firewall = firewall;
    this.settings = settings;
    this.toolCheck = toolCheck;
    this.listeners = listeners == null ? List.of() : List.copyOf(listeners);
    this.challengeHandler = challengeHandler;
  }

  @Override
  public String getName() {
    return "AutessaFirewallAdvisor";
  }

  @Override
  public int getOrder() {
    return settings.getOrder();
  }

  @Override
  public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
    Before before = before(request);
    if (before.answer != null) {
      return before.answer;
    }
    // The reply check runs in replyCheck() when it is on the chain, so chat memory stores the checked reply.
    ChatClientRequest next = before.request.mutate().context(REPLY_TURN, before).build();
    ChatClientResponse response = chain.nextCall(next);
    Map<String, Object> extra = before.allVerdicts();
    ChatClientResponse checked = response.context().containsKey(REPLY_CHECKED)
        ? withContext(response, extra)
        : checkedReply(response, before, extra);
    if (!checked.context().containsKey(REPLY_TURN) && !checked.context().containsKey(REPLY_CHECKED)) {
      return checked;
    }
    Map<String, Object> ctx = new HashMap<>(checked.context());
    ctx.remove(REPLY_TURN);
    ctx.remove(REPLY_CHECKED);
    return ChatClientResponse.builder().chatResponse(checked.chatResponse()).context(ctx).build();
  }

  /**
   * The companion advisor that checks the model's reply as soon as the model returns it, before any advisor
   * that runs between this one and the model (a chat memory advisor) sees it. Put it on the same {@code
   * ChatClient} as this advisor; the auto-configuration does. Without it this advisor still checks the reply,
   * but a chat memory advisor stores the unchecked reply first.
   */
  public CallAdvisor replyCheck() {
    return replyCheck;
  }

  /** Checks the reply; blocked or masked text replaces it. {@code extra} goes into the response context. */
  private ChatClientResponse checkedReply(ChatClientResponse response, Before before, Map<String, Object> extra) {
    extra.put(REPLY_CHECKED, Boolean.TRUE);
    if (settings.isInspectResponse()) {
      String replacement = checkReply(text(response), before, extra);
      if (replacement != null) {
        return replaceText(response, replacement, extra);
      }
    }
    return withContext(response, extra);
  }

  /** Runs next to the model, so the reply is checked before chat memory stores it. */
  private final class ReplyCheck implements CallAdvisor {
    @Override
    public String getName() {
      return "AutessaFirewallReplyCheck";
    }

    @Override
    public int getOrder() {
      return REPLY_CHECK_ORDER;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
      ChatClientResponse response = chain.nextCall(request);
      if (!(request.context().get(REPLY_TURN) instanceof Before turn)) {
        return response; // The firewall advisor didn't run first: it checks the reply itself.
      }
      return checkedReply(response, turn, new HashMap<>());
    }
  }

  /**
   * FINAL_RESPONSE: the text the user should get instead of {@code text}, or {@code null} to keep it. Puts
   * the verdict in {@code extra}. A stopped reply is replaced; an enforced verdict with {@code redactedText}
   * gives the masked reply.
   */
  private String checkReply(String text, Before before, Map<String, Object> extra) {
    if (text == null || text.isBlank()) {
      return null;
    }
    try {
      Checked c = check(before, new InspectRequest().phase("FINAL_RESPONSE").text(text));
      extra.put(FINAL_RESPONSE_VERDICT, c.verdict);
      return c.decision.proceed() ? c.masked() : reply(c.decision);
    } catch (AutessaException e) {
      return passesUnchecked(e, "the reply") ? null : settings.getBlockedMessage();
    }
  }

  @Override
  public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
    return Flux.defer(
            () -> {
              Before before = before(request);
              if (before.answer != null) {
                return Flux.just(before.answer);
              }
              Flux<ChatClientResponse> stream = chain.nextStream(before.request);
              if (!settings.isInspectResponse() || !settings.isInspectStreamedResponse()) {
                return stream;
              }
              // Hold the reply until its check passes, so a blocked reply is never shown, even in part.
              return stream.collectList().flatMapMany(parts -> Mono.fromCallable(() -> checkStreamed(parts, before))
                  .subscribeOn(Schedulers.boundedElastic())
                  .flatMapMany(Flux::fromIterable));
            })
        .subscribeOn(Schedulers.boundedElastic());
  }

  /** A held stream: the parts as they came when the reply passes, else one part with the replacement. */
  private List<ChatClientResponse> checkStreamed(List<ChatClientResponse> parts, Before before) {
    if (parts.isEmpty()) {
      return parts;
    }
    StringBuilder text = new StringBuilder();
    for (ChatClientResponse part : parts) {
      String t = text(part);
      if (t != null) {
        text.append(t);
      }
    }
    Map<String, Object> extra = before.allVerdicts();
    ChatClientResponse last = parts.get(parts.size() - 1);
    String replacement = checkReply(text.toString(), before, extra);
    if (replacement != null) {
      return List.of(replaceText(last, replacement, extra));
    }
    List<ChatClientResponse> out = new ArrayList<>(parts.subList(0, parts.size() - 1));
    out.add(withContext(last, extra));
    return out;
  }

  /** No conversation id on the request: refuse, or (per-call) a new id for this call. */
  private String missingSessionId() {
    if (settings.getMissingSession() != AutessaFirewallProperties.MissingSession.PER_CALL) {
      throw new IllegalStateException(
          "Autessa firewall needs a conversation id so tries and approvals stay with one conversation. "
              + "Pass it on the call: .advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, conversationId)), "
              + "or use a chat memory conversation id. To check each call on its own instead, set "
              + "autessa.firewall.advisor.missing-session=per-call.");
    }
    if (missingSessionWarned.compareAndSet(false, true)) {
      log.warn("Autessa firewall: no conversation id, so each call is checked as a new conversation; "
          + "tries and approvals won't carry across turns.");
    }
    return UUID.randomUUID().toString();
  }

  private Before before(ChatClientRequest request) {
    String sessionId = param(request, SESSION_ID);
    if (sessionId == null) {
      sessionId = param(request, MEMORY_CONVERSATION_ID);
    }
    boolean ownConversation = sessionId != null;
    if (!ownConversation) {
      sessionId = missingSessionId();
    }
    Before b = new Before(request, sessionId, param(request, SUBJECT_ID), ownConversation);

    // 1. Tool definitions.
    if (settings.isInspectToolDefinitions() && toolCheck != null
        && request.prompt().getOptions() instanceof ToolCallingChatOptions tco
        && tco.getToolCallbacks() != null && !tco.getToolCallbacks().isEmpty()) {
      try {
        InspectResponse v = toolCheck.check(sessionId, b.subjectId, tco.getToolCallbacks());
        notify("TOOL_DEFINITIONS", sessionId, v);
        b.verdicts.put(TOOL_DEFINITIONS_VERDICT, v);
        Set<String> withheld = toolCheck.withheld(v, tco.getToolCallbacks());
        if (!withheld.isEmpty()) {
          log.warn("Autessa firewall removed tools from the request: {}", withheld);
          b.request = withoutTools(b.request, tco, withheld);
        }
      } catch (AutessaException e) {
        if (!passesUnchecked(e, "tool definitions")) {
          b.answer = answer(request, settings.getBlockedMessage(), b.verdicts);
          return b;
        }
      }
    }

    // 2. User input.
    UserMessage user = request.prompt().getUserMessage();
    String text = user == null ? null : user.getText();
    if (text != null && !text.isBlank()) {
      try {
        Checked c = check(b, new InspectRequest().phase("USER_INPUT").text(text));
        b.verdicts.put(USER_INPUT_VERDICT, c.verdict);
        if (!c.decision.proceed()) {
          b.answer = answer(request, reply(c.decision), b.allVerdicts());
        } else if (c.masked() != null) {
          // The model gets the text with personal data masked, not the original.
          b.request = b.request.mutate().prompt(b.request.prompt().augmentUserMessage(c.masked())).build();
        }
      } catch (AutessaException e) {
        if (!passesUnchecked(e, "the input")) {
          b.answer = answer(request, settings.getBlockedMessage(), b.allVerdicts());
        }
      }
    }

    // 3. Tool calls and results: each tool on the request is checked when the model calls it. The turn also goes
    // into the tool context, so a tool Spring AI finds by name (FirewallToolCallbackResolver) is checked too.
    if (b.answer == null && (settings.isInspectToolCalls() || settings.isInspectToolResults())
        && b.request.prompt().getOptions() instanceof ToolCallingChatOptions opts) {
      b.request = withCheckedTools(b.request, opts, b);
    }
    return b;
  }

  /** A verdict and what to do about it. */
  private record Checked(InspectResponse verdict, Decision decision) {
    /** The text to use instead of the original when the step goes ahead, or {@code null}. */
    String masked() {
      return Firewall.isEnforced(verdict) ? Firewall.redactedText(verdict) : null;
    }
  }

  /**
   * Checks one step. When the firewall asks for a check of who the person is and the {@link ChallengeHandler} gets an
   * answer that passes, the same step is checked again, and only the new answer counts.
   */
  private Checked check(Before turn, InspectRequest request) {
    String phase = request.getPhase();
    List<Decision.Wait> waits = new ArrayList<>();
    if (turn.ownConversation) {
      waits.add(Decision.Wait.APPROVE); // the model can make the same call again in this conversation
    }
    List<Decision.Wait> withVerify = new ArrayList<>(waits);
    if (challengeHandler != null) {
      withVerify.add(Decision.Wait.VERIFY);
    }
    InspectResponse v = inspect(turn, request);
    Decision d = Firewall.decide(v, phase, withVerify.toArray(Decision.Wait[]::new));
    if (d.hold() != null && d.hold().kind() == Decision.Wait.VERIFY) {
      if (passesChallenge(v, turn, phase)) {
        try {
          v = inspect(turn, request);
        } catch (AutessaException e) {
          // Passing alone never runs the step, so fail-open doesn't apply: the first verdict stands.
          if (!Firewall.failModeApplies(e)) {
            throw e;
          }
          log.warn("Autessa firewall could not check the step again after a verification: {}", e.getMessage());
        }
      }
      d = Firewall.decide(v, phase, waits.toArray(Decision.Wait[]::new));
    }
    return new Checked(v, d);
  }

  private InspectResponse inspect(Before turn, InspectRequest request) {
    InspectResponse v = firewall.inspect(request.sessionId(turn.sessionId).subjectId(turn.subjectId));
    notify(request.getPhase(), turn.sessionId, v);
    switch (request.getPhase()) {
      case "TOOL_CALL" -> turn.toolCalls.add(v);
      case "TOOL_RESULT" -> turn.toolResults.add(v);
      default -> { }
    }
    return v;
  }

  /** What the person sees instead of a stopped message or reply: the policy's own reply, else the app's setting. */
  private String reply(Decision d) {
    String reply = d.reply();
    return reply == null || reply.equals(Decision.DEFAULT_SAFE_REPLY) ? settings.getBlockedMessage() : reply;
  }

  /** What the model gets as the tool's result when the check of {@code phase} couldn't be made. */
  private static String uncheckedResult(String phase) {
    return Firewall.decide(UNCHECKED, phase).toolResult();
  }

  /**
   * Whether a step goes ahead although its check failed. A conversation id that can't be used is a mistake in the
   * app, so it is thrown instead of being hidden behind a blocked message.
   */
  private boolean passesUnchecked(AutessaException e, String what) {
    if (e.getCode() != null && e.getCode().startsWith("CONVERSATION_ID_")) {
      throw e;
    }
    log.warn("Autessa firewall could not check {}: {}", what, e.getMessage());
    return settings.isFailOpen() && Firewall.failModeApplies(e);
  }

  private ChatClientRequest withCheckedTools(ChatClientRequest req, ToolCallingChatOptions tco, Before b) {
    List<ToolCallback> checked = new ArrayList<>();
    if (tco.getToolCallbacks() != null) {
      for (ToolCallback cb : tco.getToolCallbacks()) {
        checked.add(cb instanceof CheckedTool ? cb : new CheckedTool(cb, b));
      }
    }
    if (tco.getToolNames() != null) {
      b.namedTools.addAll(tco.getToolNames());
    }
    Map<String, Object> context = tco.getToolContext() == null ? new HashMap<>() : new HashMap<>(tco.getToolContext());
    b.appToolContext = Map.copyOf(context);
    context.put(TOOL_TURN, new TurnRef(b));
    // Autessa agent tools send this session id, so the server groups their calls by conversation.
    context.putIfAbsent(AutessaToolCallbackProvider.SESSION_ID, b.sessionId);
    ChatOptions opts = withToolCallbacks(tco, checked, context);
    if (opts == null) {
      if (!warnedNoToolChecks) {
        warnedNoToolChecks = true;
        log.warn("Autessa firewall can't check tool calls with this Spring AI version; check them in your tools "
            + "with Firewall.checkToolCall and checkToolResult");
      }
      return req;
    }
    return req.mutate().prompt(new Prompt(req.prompt().getInstructions(), opts)).build();
  }

  private volatile boolean warnedNoToolChecks;

  /**
   * A copy of {@code tco} with these tool callbacks, or {@code null} when it can't be made. Spring AI 1.x copies
   * options with {@code copy()} and {@code setToolCallbacks}; Spring AI 2 removed both for {@code
   * mutate().toolCallbacks(...).build()}. The starter is built against 1.x and also runs on 2, so the 2.x way is
   * reached by reflection.
   */
  static ChatOptions withToolCallbacks(ToolCallingChatOptions tco, List<ToolCallback> callbacks) {
    return withToolCallbacks(tco, callbacks, null);
  }

  /** Like {@link #withToolCallbacks(ToolCallingChatOptions, List)}, also setting the tool context when not null. */
  static ChatOptions withToolCallbacks(
      ToolCallingChatOptions tco, List<ToolCallback> callbacks, Map<String, Object> toolContext) {
    try {
      ChatOptions copied = tco.copy();
      if (copied instanceof ToolCallingChatOptions opts) {
        opts.setToolCallbacks(callbacks);
        if (toolContext != null) {
          opts.setToolContext(toolContext);
        }
        return opts;
      }
      return null;
    } catch (NoSuchMethodError | AbstractMethodError e) {
      // Spring AI 2.
    }
    try {
      Object builder = ToolCallingChatOptions.class.getMethod("mutate").invoke(tco);
      Class<?> builderType = Class.forName(ToolCallingChatOptions.class.getName() + "$Builder");
      builderType.getMethod("toolCallbacks", List.class).invoke(builder, callbacks);
      if (toolContext != null) {
        builderType.getMethod("toolContext", Map.class).invoke(builder, toolContext);
      }
      return builderType.getMethod("build").invoke(builder) instanceof ToolCallingChatOptions opts ? opts : null;
    } catch (ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }

  /**
   * USER_INPUT or TOOL_CALL: asks the {@link ChallengeHandler} for the person's answer and verifies it with {@link
   * Firewall#handleChallenge}. The answer goes only to the verify endpoint: never into the request, a tool's
   * arguments or a log.
   */
  private boolean passesChallenge(InspectResponse v, Before turn, String phase) {
    if (v.getChallenge() == null || v.getChallenge().getChallengeId() == null) {
      return false;
    }
    List<String> methods = v.getChallenge().getMethods() == null
        ? List.of()
        : v.getChallenge().getMethods().stream().map(String::valueOf).toList();
    Optional<String> answer;
    try {
      answer = challengeHandler.answer(new ChallengeHandler.Challenge(phase, turn.sessionId, turn.subjectId,
          v.getChallenge().getChallengeId(), v.getChallenge().getPrompt(), methods, v));
    } catch (RuntimeException e) {
      log.warn("The ChallengeHandler failed, so the step is stopped ({})", e.getClass().getSimpleName());
      return false;
    }
    if (answer == null || answer.isEmpty() || answer.get().isBlank()) {
      return false;
    }
    try {
      turn.challengeResult = firewall.handleChallenge(v, answer.get());
      return turn.challengeResult != null && turn.challengeResult.passed();
    } catch (AutessaException e) {
      log.warn("Autessa firewall could not verify the challenge answer: {}", e.getMessage());
      return false;
    }
  }

  private static Map<String, Object> args(String toolInput) {
    if (toolInput == null || toolInput.isBlank()) {
      return Map.of();
    }
    try {
      Object parsed = JSON.readValue(toolInput, Object.class);
      if (parsed instanceof Map<?, ?> m) {
        Map<String, Object> out = new HashMap<>();
        m.forEach((k, val) -> out.put(String.valueOf(k), val));
        return out;
      }
      return Map.of("input", parsed);
    } catch (Exception e) {
      return Map.of("input", toolInput);
    }
  }

  private static Object result(String toolOutput) {
    try {
      return JSON.readValue(toolOutput, Object.class);
    } catch (Exception e) {
      return toolOutput;
    }
  }

  /** A tool on the request, checked by the firewall before it runs (TOOL_CALL) and after (TOOL_RESULT). */
  private final class CheckedTool implements ToolCallback {
    private final ToolCallback delegate;
    private final Before turn;

    CheckedTool(ToolCallback delegate, Before turn) {
      this.delegate = delegate;
      this.turn = turn;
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
      ToolCallback tool = delegate instanceof FirewallToolCallbackResolver.Resolved r ? r.tool : delegate;
      return runChecked(turn, tool, toolInput, toolContext);
    }
  }

  /**
   * The turn a tool call belongs to, put in the request's tool context, so a tool Spring AI resolves by name
   * ({@link FirewallToolCallbackResolver}) is checked for this turn too.
   */
  final class TurnRef {
    private final Before turn;

    private TurnRef(Before turn) {
      this.turn = turn;
    }

    /**
     * A tool the model's tool execution found by name: checked when the request named it ({@code toolNames}), else
     * it isn't on the request (withheld by the firewall, from the history, or made up) and doesn't run.
     */
    String callResolved(ToolCallback tool, String toolInput, ToolContext toolContext) {
      String name = tool.getToolDefinition().name();
      if (turn.namedTools.contains(name)) {
        return runChecked(turn, tool, toolInput, toolContext);
      }
      log.warn("Autessa firewall didn't run tool {}: it isn't on the request", name);
      return uncheckedResult("TOOL_CALL");
    }
  }

  /** Runs {@code tool} for {@code turn}: checked before it runs (TOOL_CALL) and after (TOOL_RESULT). */
  private String runChecked(Before turn, ToolCallback tool, String toolInput, ToolContext toolContext) {
    String name = tool.getToolDefinition().name();
    boolean gated = settings.getGatedTools().contains(name);
    boolean agentTool = tool.getClass().getEnclosingClass() == AutessaToolCallbackProvider.class;
    // Autessa agent tools get a TOOL_CALL check on the Autessa server when they run. That check is in its own
    // conversation and has no subject, so it can't see that the person verified here: a gated agent tool is checked
    // here too.
    if (settings.isInspectToolCalls() && (!agentTool || gated)) {
      try {
        Decision d = check(turn, toolStep("TOOL_CALL", name).args(args(toolInput))).decision;
        if (!d.proceed()) {
          log.warn("Autessa firewall stopped a call to tool {}", name);
          return d.toolResult() != null ? d.toolResult() : uncheckedResult("TOOL_CALL");
        }
      } catch (AutessaException e) {
        if (!passesUnchecked(e, "a call to tool " + name)) {
          return uncheckedResult("TOOL_CALL");
        }
      }
    }
    String output;
    try {
      output = callTool(turn, tool, agentTool, toolInput, toolContext);
    } catch (ToolExecutionException e) {
      // Spring AI turns this into the tool's result for the model: check its text like any other result.
      String stop = checkResult(turn, name, e.getMessage());
      if (stop != null) {
        return stop;
      }
      throw e;
    }
    String stop = checkResult(turn, name, output);
    return stop != null ? stop : output;
  }

  /** A tool step with what the settings say about the tool. */
  private InspectRequest toolStep(String phase, String name) {
    InspectRequest r = new InspectRequest().phase(phase).toolName(name).toolType(settings.getToolTypes().get(name));
    if (toolCheck != null) {
      r.toolServer(toolCheck.server());
    }
    if (settings.getGatedTools().contains(name)) {
      r.toolGated(true);
    }
    if (settings.getSensitiveTools().contains(name)) {
      r.toolDisclosure(new ToolDisclosureDto().sensitive(true));
    }
    return r;
  }

  /**
   * TOOL_RESULT: what the model gets instead of {@code output} (a short text, or the masked result when an enforced
   * verdict carries {@code redactedText}), or {@code null} to pass it on.
   */
  private String checkResult(Before turn, String name, String output) {
    if (!settings.isInspectToolResults() || output == null || output.isBlank()) {
      return null;
    }
    try {
      Checked c = check(turn, toolStep("TOOL_RESULT", name).result(result(output)));
      if (c.decision.proceed()) {
        return c.masked();
      }
      log.warn("Autessa firewall withheld the result of tool {}", name);
      return c.decision.toolResult() != null ? c.decision.toolResult() : uncheckedResult("TOOL_RESULT");
    } catch (AutessaException e) {
      return passesUnchecked(e, "the result of tool " + name) ? null : uncheckedResult("TOOL_RESULT");
    }
  }

  /**
   * Runs the tool with the tool context the app gave, without what this advisor added. A tool that takes no
   * context gets none when the app gave none, as before.
   */
  private static String callTool(
      Before turn, ToolCallback tool, boolean agentTool, String toolInput, ToolContext toolContext) {
    if (toolContext == null) {
      return tool.call(toolInput);
    }
    Map<String, Object> ctx = new HashMap<>(toolContext.getContext());
    ctx.remove(TOOL_TURN);
    if (agentTool) {
      return tool.call(toolInput, new ToolContext(ctx));
    }
    if (turn.appToolContext.isEmpty()) {
      return tool.call(toolInput);
    }
    if (!turn.appToolContext.containsKey(AutessaToolCallbackProvider.SESSION_ID)) {
      ctx.remove(AutessaToolCallbackProvider.SESSION_ID);
    }
    return tool.call(toolInput, new ToolContext(ctx));
  }

  private void notify(String phase, String sessionId, InspectResponse v) {
    for (AutessaFirewallListener l : listeners) {
      try {
        l.onVerdict(phase, sessionId, v);
      } catch (RuntimeException e) {
        log.warn("An AutessaFirewallListener failed: {}", e.getMessage());
      }
    }
  }

  private static ChatClientRequest withoutTools(ChatClientRequest req, ToolCallingChatOptions tco, Set<String> drop) {
    ChatOptions copied = tco.copy();
    if (!(copied instanceof ToolCallingChatOptions opts)) {
      return req;
    }
    List<ToolCallback> kept = new ArrayList<>();
    for (ToolCallback cb : tco.getToolCallbacks()) {
      if (!drop.contains(cb.getToolDefinition().name())) {
        kept.add(cb);
      }
    }
    opts.setToolCallbacks(kept);
    if (opts.getToolNames() != null) {
      Set<String> names = new LinkedHashSet<>(opts.getToolNames());
      names.removeAll(drop);
      opts.setToolNames(names);
    }
    return req.mutate().prompt(new Prompt(req.prompt().getInstructions(), opts)).build();
  }

  private static ChatClientResponse answer(ChatClientRequest req, String text, Map<String, Object> verdicts) {
    Map<String, Object> ctx = new HashMap<>(req.context());
    ctx.putAll(verdicts);
    return ChatClientResponse.builder()
        .chatResponse(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))))
        .context(ctx)
        .build();
  }

  private static ChatClientResponse replaceText(ChatClientResponse resp, String text, Map<String, Object> extra) {
    ChatResponse original = resp.chatResponse();
    ChatResponse replaced;
    if (original == null || original.getResults() == null || original.getResults().isEmpty()) {
      replaced = new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    } else {
      List<Generation> gens = new ArrayList<>();
      for (Generation g : original.getResults()) {
        gens.add(new Generation(new AssistantMessage(text), g.getMetadata()));
      }
      replaced = new ChatResponse(gens, original.getMetadata());
    }
    Map<String, Object> ctx = new HashMap<>(resp.context());
    ctx.putAll(extra);
    return ChatClientResponse.builder().chatResponse(replaced).context(ctx).build();
  }

  private static ChatClientResponse withContext(ChatClientResponse resp, Map<String, Object> extra) {
    if (extra.isEmpty()) {
      return resp;
    }
    Map<String, Object> ctx = new HashMap<>(resp.context());
    ctx.putAll(extra);
    return resp.mutate().context(ctx).build();
  }

  /** The text of every generation, joined: a provider can put the answer in a generation other than the first. */
  private static String text(ChatClientResponse resp) {
    ChatResponse cr = resp.chatResponse();
    if (cr == null || cr.getResults() == null) {
      return null;
    }
    StringBuilder out = null;
    for (Generation g : cr.getResults()) {
      String t = g == null || g.getOutput() == null ? null : g.getOutput().getText();
      if (t != null) {
        out = out == null ? new StringBuilder(t) : out.append('\n').append(t);
      }
    }
    return out == null ? null : out.toString();
  }

  private static String param(ChatClientRequest req, String key) {
    Object v = req.context().get(key);
    return v == null ? null : v.toString();
  }

  private static final class Before {
    ChatClientRequest request;
    final String sessionId;
    final String subjectId;
    /** False when the app gave no conversation id, so this call is a conversation of its own. */
    final boolean ownConversation;
    final Map<String, Object> verdicts = new HashMap<>();
    final List<InspectResponse> toolCalls = new CopyOnWriteArrayList<>();
    final List<InspectResponse> toolResults = new CopyOnWriteArrayList<>();
    /** The tools the request names with {@code toolNames}, resolved by Spring AI when called. */
    final Set<String> namedTools = ConcurrentHashMap.newKeySet();
    /** The tool context the app gave, before this advisor added to it. */
    volatile Map<String, Object> appToolContext = Map.of();
    volatile ChallengeResult challengeResult;
    ChatClientResponse answer;

    Before(ChatClientRequest request, String sessionId, String subjectId, boolean ownConversation) {
      this.request = request;
      this.sessionId = sessionId;
      this.subjectId = subjectId;
      this.ownConversation = ownConversation;
    }

    /** The verdicts so far, the tool calls' and results' included, for the response context. */
    Map<String, Object> allVerdicts() {
      Map<String, Object> all = new HashMap<>(verdicts);
      if (!toolCalls.isEmpty()) {
        all.put(TOOL_CALL_VERDICTS, List.copyOf(toolCalls));
      }
      if (!toolResults.isEmpty()) {
        all.put(TOOL_RESULT_VERDICTS, List.copyOf(toolResults));
      }
      if (challengeResult != null) {
        all.put(CHALLENGE_RESULT, challengeResult);
      }
      return all;
    }
  }
}
