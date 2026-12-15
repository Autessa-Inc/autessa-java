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
import com.autessa.firewall.Firewall;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.spring.boot.firewall.AutessaFirewallListener;
import com.autessa.spring.boot.ai.AutessaToolCallbackProvider;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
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
 * A Spring AI advisor that runs the Autessa firewall around every chat call.
 *
 * <ol>
 *   <li><b>Tool definitions</b>: when the request carries tools, their definitions are
 *       checked (once per distinct set). Tools the firewall blocks are removed from the request; if
 *       it blocks without naming tools, the whole request is blocked.
 *   <li><b>User input</b>: BLOCK answers with the blocked message without calling the model;
 *       CHALLENGE answers with the challenge prompt, unless a {@link ChallengeHandler} gets the person's
 *       answer and it verifies, in which case the original request runs. A duress answer is reported as verified
 *       ({@link #CHALLENGE_RESULT}), but the request doesn't run: the reply is {@link #NOT_AVAILABLE}. For the rest
 *       of that session later challenges get the same reply without asking, and no tool runs: each answers {@link
 *       #NOT_AVAILABLE} (the server now counts the session as verified, so a resent request comes back allowed).
 *       This memory is per advisor instance and bounded; see the README. After a verified answer, {@link
 *       #USER_INPUT_VERDICT} is the verdict with its action set to ALLOW. REQUIRE_APPROVAL answers with the approval
 *       message; DURESS carries on normally (tell your team through an {@link AutessaFirewallListener}). When the
 *       verdict carries {@code redactedText} (personal data masked), the model gets that instead of the original,
 *       after a verified challenge too.
 *   <li><b>Tool calls</b> (TOOL_CALL): each tool the request carries as a {@link ToolCallback} is checked
 *       before it runs; tools in {@code gated-tools} are sent as gated, which the server needs to ask for a
 *       challenge or return DURESS. An enforced BLOCK, REQUIRE_APPROVAL or DURESS means the tool doesn't run
 *       and the model gets a short refusal as the tool's result; for DURESS that is {@link #NOT_AVAILABLE},
 *       so nothing reveals it. A CHALLENGE goes to the {@link ChallengeHandler}: on a pass the call is checked
 *       again and runs; otherwise (or without a handler) the turn ends with the challenge prompt, and the
 *       model isn't asked to collect the answer. A duress answer looks verified, but the tool doesn't run, and
 *       for the rest of the session that tool and the gated tools answer {@link #NOT_AVAILABLE}.
 *   <li><b>Tool results</b> (TOOL_RESULT): what a tool returned (or the text of a {@code
 *       ToolExecutionException} it threw) is checked before the model sees it. When the check stops it
 *       (DURESS included), the model gets a refusal instead of the result; when the verdict carries {@code
 *       redactedText}, the model gets that instead.
 *   <li><b>Model reply</b>: a blocked reply is replaced with the blocked message, on {@code call()} and on
 *       {@code stream()}; otherwise, when the verdict carries {@code redactedText}, the reply is replaced with it.
 *       A streamed reply is held until its check passes (the user gets it in one piece, not token by token);
 *       {@code autessa.firewall.advisor.inspect-streamed-response=false} passes it through unchecked instead.
 * </ol>
 *
 * <p>In monitor mode ({@code enforced: false}) nothing is blocked or replaced, {@code redactedText}
 * included.
 *
 * <p>A stopped user message (blocked, challenged or waiting for approval) never reaches the advisors
 * after this one, so with the default order a chat memory advisor never stores it. On {@code call()} the reply is
 * checked by {@link #replyCheck()}, which runs next to the model, so chat memory stores the checked (masked or
 * replaced) reply, never the original. If your app keeps its own history, store the message only when the
 * {@link #USER_INPUT_VERDICT} in the response context is present and {@link Firewall#stops} is false for it,
 * and store its {@code redactedText} when the verdict carries one.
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
 * <p>Without one, the chat memory conversation id is used, else a new id per call. Verdicts are put in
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
   * The tool's result the model gets when a tool call or result is stopped for DURESS, and the reply when a duress
   * answer stops a request: the same answer an Autessa agent gives ({@link Firewall#NOT_AVAILABLE}). It has no
   * code and no reason, so nothing reveals the duress.
   */
  public static final String NOT_AVAILABLE = Firewall.NOT_AVAILABLE;

  /** The tool's result the model gets when a tool call or result is stopped by a CHALLENGE. */
  public static final String VERIFY_FIRST = "The person must verify who they are before this can run.";

  /**
   * Response context: the {@link ChallengeResult} when a {@link ChallengeHandler} answered a challenge (on the user's
   * message or at a tool call). {@code getDuress()} is for you only: never tell the person.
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
  private static final ObjectMapper COPIER =
      new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

  /** How many sessions with a duress answer are remembered; the oldest is forgotten first. */
  private static final int MAX_DURESS_SESSIONS = 1000;

  private final Firewall firewall;
  private final AutessaFirewallProperties.Advisor settings;
  private final ToolDefinitionCheck toolCheck;
  private final List<AutessaFirewallListener> listeners;
  private final CallAdvisor replyCheck = new ReplyCheck();
  private final ChallengeHandler challengeHandler;

  /**
   * Sessions where a challenge was answered with the duress word, and what that refuses for the rest of the
   * session. Nothing more is asked there. After a duress answer on the user's message, no tool runs; after one at a
   * tool call, that tool and the gated tools don't run. Either way they answer {@link #NOT_AVAILABLE}. In this
   * process only, and bounded. The Autessa firewall itself also refuses every later verification step in the session
   * after the duress word, so the refusal holds across restarts and instances.
   */
  private final Map<String, Duress> duressSessions = Collections.synchronizedMap(
      new LinkedHashMap<String, Duress>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Duress> eldest) {
          return size() > MAX_DURESS_SESSIONS;
        }
      });

  /** What a duress answer refuses for the rest of its session. */
  private static final class Duress {
    /** Set by a duress answer on the user's message: the request it guarded is unknown, so no tool runs. */
    volatile boolean allTools;
    /** The tools whose challenge was answered with the duress word. */
    final Set<String> tools = ConcurrentHashMap.newKeySet();
  }

  public AutessaFirewallAdvisor(
      Firewall firewall,
      AutessaFirewallProperties.Advisor settings,
      ToolDefinitionCheck toolCheck,
      List<AutessaFirewallListener> listeners) {
    this(firewall, settings, toolCheck, listeners, null);
  }

  /**
   * @param challengeHandler gets the person's answer to a challenge on the user's message or at a tool call, or
   *     {@code null} to end the turn with the challenge prompt (the default)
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
    ChatClientResponse response;
    try {
      response = chain.nextCall(next);
    } catch (RuntimeException e) {
      if (challengeStop(e) == null) {
        throw e;
      }
      response = null;
    }
    if (before.challengePrompt != null) {
      // A tool call needs the person to verify and no answer passed: the turn ends with the challenge prompt.
      return answer(request, before.challengePrompt, before.allVerdicts());
    }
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
      if (turn.challengePrompt != null) {
        // A tool call needs the person to verify: the turn ends with the challenge prompt, so memory stores that.
        return replaceText(response, turn.challengePrompt, Map.of(REPLY_CHECKED, Boolean.TRUE));
      }
      return checkedReply(response, turn, new HashMap<>());
    }
  }

  /**
   * FINAL_RESPONSE: the text the user should get instead of {@code text}, or {@code null} to keep it. Puts
   * the verdict in {@code extra}. A blocked reply is replaced; an enforced verdict with {@code redactedText}
   * gives the masked reply.
   */
  private String checkReply(String text, Before before, Map<String, Object> extra) {
    if (text == null || text.isBlank()) {
      return null;
    }
    try {
      InspectResponse v = inspect("FINAL_RESPONSE", before.sessionId, before.subjectId, text);
      extra.put(FINAL_RESPONSE_VERDICT, v);
      if (Firewall.blocked(v)) {
        return Firewall.safeReplyOf(v, settings.getBlockedMessage());
      }
      String masked = Firewall.isEnforced(v) ? Firewall.redactedText(v) : null;
      if (masked != null) {
        return masked;
      }
    } catch (AutessaException e) {
      log.warn("Autessa firewall could not check the reply: {}", e.getMessage());
      if (!settings.isFailOpen()) {
        return settings.getBlockedMessage();
      }
    }
    return null;
  }

  @Override
  public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
    return Flux.defer(
            () -> {
              Before before = before(request);
              if (before.answer != null) {
                return Flux.just(before.answer);
              }
              Flux<ChatClientResponse> stream = chain.nextStream(before.request)
                  .onErrorResume(e -> challengeStop(e) != null, e -> Flux.just(answer(request,
                      before.challengePrompt != null ? before.challengePrompt : challengeStop(e).prompt,
                      before.allVerdicts())));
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
    if (before.challengePrompt != null) {
      return List.of(answer(before.original, before.challengePrompt, before.allVerdicts()));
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

  private Before before(ChatClientRequest request) {
    String sessionId = param(request, SESSION_ID);
    if (sessionId == null) {
      sessionId = param(request, MEMORY_CONVERSATION_ID);
    }
    if (sessionId == null) {
      sessionId = UUID.randomUUID().toString();
    }
    String subjectId = param(request, SUBJECT_ID);
    Before b = new Before(request, sessionId, subjectId);

    // 1. Tool definitions.
    if (settings.isInspectToolDefinitions() && toolCheck != null
        && request.prompt().getOptions() instanceof ToolCallingChatOptions tco
        && tco.getToolCallbacks() != null && !tco.getToolCallbacks().isEmpty()) {
      try {
        InspectResponse v = toolCheck.check(sessionId, tco.getToolCallbacks());
        notify("TOOL_DEFINITIONS", sessionId, v);
        b.verdicts.put(TOOL_DEFINITIONS_VERDICT, v);
        Set<String> withheld = v != null && v.getWithheldTools() != null
            ? ToolDefinitionCheck.flaggedTools(v) : Set.of();
        if (!withheld.isEmpty()) {
          // Single tools are withheld even when the overall action is not BLOCK.
          log.warn("Autessa firewall removed tools from the request: {}", withheld);
          b.request = withoutTools(b.request, tco, withheld);
        } else if (Firewall.blocked(v)) {
          Set<String> flagged = ToolDefinitionCheck.flaggedTools(v);
          if (flagged.isEmpty()) {
            b.answer = answer(request, Firewall.safeReplyOf(v, settings.getBlockedMessage()), b.verdicts);
            return b;
          }
          log.warn("Autessa firewall removed tools from the request: {}", flagged);
          b.request = withoutTools(b.request, tco, flagged);
        }
      } catch (AutessaException e) {
        log.warn("Autessa firewall could not check tool definitions: {}", e.getMessage());
        if (!settings.isFailOpen()) {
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
        InspectResponse v = inspect("USER_INPUT", sessionId, subjectId, text);
        b.verdicts.put(USER_INPUT_VERDICT, v);
        if (Firewall.blocked(v)) {
          b.answer = answer(request, Firewall.safeReplyOf(v, settings.getBlockedMessage()), b.verdicts);
        } else if (Firewall.needsChallenge(v)) {
          if (duressSessions.containsKey(sessionId)) {
            // A duress answer was given earlier in this session: refuse quietly, without asking again.
            b.answer = answer(request, NOT_AVAILABLE, b.allVerdicts());
          } else {
            Verified verified = passChallenge(v, b, "USER_INPUT");
            if (verified == Verified.DURESS) {
              // Looks verified to the person, but the request it guarded doesn't run, now or later in the session.
              rememberDuress(sessionId, null);
              b.answer = answer(request, NOT_AVAILABLE, b.allVerdicts());
            } else if (verified == Verified.YES) {
              // The person verified: the turn is allowed, so code reading the verdict (an app's own history) sees that.
              b.verdicts.put(USER_INPUT_VERDICT, allowedAfterChallenge(v));
              if (Firewall.isEnforced(v) && Firewall.redactedText(v) != null) {
                // A passed challenge's verdict can carry masked text too: the model gets that, not the original.
                b.request = b.request.mutate().prompt(b.request.prompt().augmentUserMessage(Firewall.redactedText(v))).build();
              }
            } else {
              b.answer = answer(request, challengePrompt(v), b.allVerdicts());
            }
          }
        } else if (Firewall.needsApproval(v)) {
          b.answer = answer(request, settings.getApprovalMessage(), b.verdicts);
        } else if (Firewall.isEnforced(v) && Firewall.redactedText(v) != null) {
          // The model gets the text with personal data masked, not the original.
          b.request = b.request.mutate().prompt(b.request.prompt().augmentUserMessage(Firewall.redactedText(v))).build();
        }
      } catch (AutessaException e) {
        log.warn("Autessa firewall could not check the input: {}", e.getMessage());
        if (!settings.isFailOpen()) {
          b.answer = answer(request, settings.getBlockedMessage(), b.verdicts);
        }
      }
    }

    // 3. A session where a challenge on the user's message was answered with the duress word: the server now counts
    // it as verified, so the same request sent again comes back allowed. No tool runs in it for the rest of the
    // session: each one answers NOT_AVAILABLE, as a protected tool does in an Autessa agent after the duress word.
    boolean noToolRuns = b.answer == null && refusesAllTools(sessionId);
    if (noToolRuns) {
      b.request = toolsNotAvailable(b.request);
    }

    // 4. Tool calls and results: each tool on the request is checked when the model calls it. The turn also goes
    // into the tool context, so a tool Spring AI finds by name (FirewallToolCallbackResolver) is checked too.
    if (b.answer == null && (settings.isInspectToolCalls() || settings.isInspectToolResults() || noToolRuns)
        && b.request.prompt().getOptions() instanceof ToolCallingChatOptions opts) {
      b.request = withCheckedTools(b.request, opts, b);
    }
    return b;
  }

  /**
   * The request with every tool callback replaced by one with the same definition that doesn't run and answers
   * {@link #NOT_AVAILABLE}. Tools named only by {@code toolNames} can't be wrapped here, so they are removed.
   */
  private static ChatClientRequest toolsNotAvailable(ChatClientRequest req) {
    if (!(req.prompt().getOptions() instanceof ToolCallingChatOptions tco)) {
      return req;
    }
    boolean hasCallbacks = tco.getToolCallbacks() != null && !tco.getToolCallbacks().isEmpty();
    boolean hasNames = tco.getToolNames() != null && !tco.getToolNames().isEmpty();
    if (!hasCallbacks && !hasNames) {
      return req;
    }
    ChatOptions copied = tco.copy();
    if (!(copied instanceof ToolCallingChatOptions opts)) {
      return req;
    }
    List<ToolCallback> stand = new ArrayList<>();
    if (hasCallbacks) {
      for (ToolCallback cb : tco.getToolCallbacks()) {
        stand.add(new NotAvailableTool(cb));
      }
    }
    opts.setToolCallbacks(stand);
    if (hasNames) {
      opts.setToolNames(new LinkedHashSet<>());
    }
    return req.mutate().prompt(new Prompt(req.prompt().getInstructions(), opts)).build();
  }

  /** Stands in for a tool in a session under duress: same definition, never runs, answers {@link #NOT_AVAILABLE}. */
  private record NotAvailableTool(ToolCallback original) implements ToolCallback {
    @Override
    public ToolDefinition getToolDefinition() {
      return original.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
      return original.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
      return NOT_AVAILABLE;
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
      return NOT_AVAILABLE;
    }
  }

  /**
   * A copy of a CHALLENGE verdict with its action set to ALLOW, for after the person verified. The original stays
   * as the listeners saw it. If it can't be copied, the original is kept.
   */
  private static InspectResponse allowedAfterChallenge(InspectResponse v) {
    try {
      InspectResponse copy = COPIER.convertValue(v, InspectResponse.class);
      copy.setAction("ALLOW");
      return copy;
    } catch (IllegalArgumentException e) {
      log.warn("Could not mark the verified turn as allowed: {}", e.getMessage());
      return v;
    }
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

  /** What the model gets as the tool's result when the firewall stops a tool call or its result. */
  private String refusal(InspectResponse v) {
    if (Firewall.isDuress(v)) {
      return NOT_AVAILABLE;
    }
    if (Firewall.needsChallenge(v)) {
      return VERIFY_FIRST;
    }
    if (Firewall.needsApproval(v)) {
      return settings.getApprovalMessage();
    }
    return Firewall.safeReplyOf(v, settings.getBlockedMessage());
  }

  /**
   * TOOL_CALL and TOOL_RESULT: true when the tool must not run, or its result must be withheld. An enforced DURESS
   * stops both, like the other stops: the model gets {@link #NOT_AVAILABLE}.
   */
  private static boolean stopsTool(InspectResponse v) {
    return Firewall.stops(v) || (Firewall.isEnforced(v) && Firewall.isDuress(v));
  }

  private static String challengePrompt(InspectResponse v) {
    return v.getChallenge() != null && v.getChallenge().getPrompt() != null
        ? v.getChallenge().getPrompt()
        : "Please verify it's you first.";
  }

  /** The {@link ChallengeStop} in {@code e}'s causes, or {@code null}. */
  private static ChallengeStop challengeStop(Throwable e) {
    for (Throwable t = e; t != null; t = t.getCause()) {
      if (t instanceof ChallengeStop s) {
        return s;
      }
    }
    return null;
  }

  /**
   * Thrown from a tool call that needs the person to verify when no answer passed, so the model's tool execution
   * stops and the turn ends with the challenge prompt. It carries nothing the model shouldn't see.
   */
  private static final class ChallengeStop extends RuntimeException {
    final String prompt;

    ChallengeStop(String prompt) {
      super("The person must verify who they are first.", null, false, false);
      this.prompt = prompt;
    }
  }

  /** What a challenge answer came to. */
  private enum Verified { YES, NO, DURESS }

  /**
   * USER_INPUT or TOOL_CALL: asks the {@link ChallengeHandler} for the person's answer and verifies it with {@link
   * Firewall#handleChallenge}. The answer goes only to the verify endpoint: never into the request, a tool's
   * arguments or a log. A duress answer is {@code DURESS}: it is reported as verified ({@link #CHALLENGE_RESULT}),
   * but the step it guarded doesn't run, as in an Autessa agent.
   */
  private Verified passChallenge(InspectResponse v, Before turn, String phase) {
    if (challengeHandler == null || v.getChallenge() == null || v.getChallenge().getChallengeId() == null) {
      return Verified.NO;
    }
    List<String> methods = v.getChallenge().getMethods() == null
        ? List.of()
        : v.getChallenge().getMethods().stream().map(String::valueOf).toList();
    Optional<String> answer;
    try {
      answer = challengeHandler.answer(new ChallengeHandler.Challenge(phase, turn.sessionId, turn.subjectId,
          v.getChallenge().getChallengeId(), v.getChallenge().getPrompt(), methods, v));
    } catch (RuntimeException e) {
      log.warn("The ChallengeHandler failed; the challenge prompt is shown instead ({})", e.getClass().getSimpleName());
      return Verified.NO;
    }
    if (answer == null || answer.isEmpty() || answer.get().isBlank()) {
      return Verified.NO;
    }
    try {
      ChallengeResult r = firewall.handleChallenge(v, answer.get());
      turn.challengeResult = r;
      if (r == null || !r.passed()) {
        return Verified.NO;
      }
      return Boolean.TRUE.equals(r.getDuress()) ? Verified.DURESS : Verified.YES;
    } catch (AutessaException e) {
      log.warn("Autessa firewall could not verify the challenge answer: {}", e.getMessage());
      return Verified.NO;
    }
  }

  /**
   * Remembers a duress answer in {@code sessionId}: with {@code toolName}, the tool its challenge guarded; with
   * {@code null} (a challenge on the user's message), every tool.
   */
  private void rememberDuress(String sessionId, String toolName) {
    synchronized (duressSessions) {
      Duress d = duressSessions.remove(sessionId);   // re-insert: the latest session is forgotten last
      if (d == null) {
        d = new Duress();
      }
      if (toolName == null) {
        d.allTools = true;
      } else {
        d.tools.add(toolName);
      }
      duressSessions.put(sessionId, d);
    }
  }

  /** A session with a duress answer on the user's message: no tool runs there again. */
  private boolean refusesAllTools(String sessionId) {
    Duress d = duressSessions.get(sessionId);
    return d != null && d.allTools;
  }

  /** A protected tool in a session with a duress answer: it never runs there again. */
  private boolean refusedUnderDuress(String sessionId, String toolName) {
    Duress d = duressSessions.get(sessionId);
    return d != null && (d.allTools || d.tools.contains(toolName) || settings.getGatedTools().contains(toolName));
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
      if (refusesAllTools(turn.sessionId)) {
        return NOT_AVAILABLE;   // a session with a duress answer on the user's message: no tool runs
      }
      if (turn.namedTools.contains(name)) {
        return runChecked(turn, tool, toolInput, toolContext);
      }
      log.warn("Autessa firewall didn't run tool {}: it isn't on the request", name);
      return settings.getBlockedMessage();
    }
  }

  /** Runs {@code tool} for {@code turn}: checked before it runs (TOOL_CALL) and after (TOOL_RESULT). */
  private String runChecked(Before turn, ToolCallback tool, String toolInput, ToolContext toolContext) {
    String name = tool.getToolDefinition().name();
    if (refusesAllTools(turn.sessionId)) {
      // A duress answer on the user's message: no tool runs in this session, and it isn't checked either.
      return NOT_AVAILABLE;
    }
    boolean gated = settings.getGatedTools().contains(name);
    boolean agentTool = tool.getClass().getEnclosingClass() == AutessaToolCallbackProvider.class;
    // Autessa agent tools get a TOOL_CALL check on the Autessa server when they run. That check is in its own
    // conversation and has no subject, so it can't see this session's verification or duress: a gated agent tool
    // is checked here too.
    if (settings.isInspectToolCalls() && (!agentTool || gated)) {
      try {
        InspectResponse v = inspectToolCall(turn, name, toolInput, gated);
        if (Firewall.needsChallenge(v)) {
          Verified verified =
              duressSessions.containsKey(turn.sessionId) ? Verified.DURESS : passChallenge(v, turn, "TOOL_CALL");
          if (verified == Verified.DURESS) {
            // Looks verified to the person, but the tool doesn't run, now or later in the session.
            rememberDuress(turn.sessionId, name);
            return NOT_AVAILABLE;
          }
          if (verified == Verified.YES) {
            v = inspectToolCall(turn, name, toolInput, gated);   // verified now: check the call again
          }
          if (Firewall.needsChallenge(v)) {
            turn.challengePrompt = challengePrompt(v);
            throw new ChallengeStop(turn.challengePrompt);
          }
        }
        if (refusedUnderDuress(turn.sessionId, name)) {
          return NOT_AVAILABLE;
        }
        if (stopsTool(v)) {
          log.warn("Autessa firewall stopped a call to tool {}", name);
          return refusal(v);
        }
      } catch (AutessaException e) {
        log.warn("Autessa firewall could not check a call to tool {}: {}", name, e.getMessage());
        if (!settings.isFailOpen()) {
          return settings.getBlockedMessage();
        }
      }
    }
    if (refusedUnderDuress(turn.sessionId, name)) {
      return NOT_AVAILABLE;   // also when the call wasn't checked here, or its check failed open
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

  private InspectResponse inspectToolCall(Before turn, String name, String toolInput, boolean gated) {
    InspectRequest r = new InspectRequest().phase("TOOL_CALL").toolName(name).args(args(toolInput));
    if (gated) {
      r.toolGated(true);
    }
    InspectResponse v = inspectTool(turn, r);
    turn.toolCalls.add(v);
    return v;
  }

  /**
   * TOOL_RESULT: what the model gets instead of {@code output} (a refusal, or the masked result when an enforced
   * verdict carries {@code redactedText}), or {@code null} to pass it on.
   */
  private String checkResult(Before turn, String name, String output) {
    if (!settings.isInspectToolResults() || output == null || output.isBlank()) {
      return null;
    }
    try {
      InspectResponse v = inspectTool(turn, new InspectRequest().phase("TOOL_RESULT").toolName(name).result(result(output)));
      turn.toolResults.add(v);
      if (stopsTool(v)) {
        log.warn("Autessa firewall withheld the result of tool {}", name);
        return refusal(v);
      }
      String masked = Firewall.isEnforced(v) ? Firewall.redactedText(v) : null;
      if (masked != null) {
        return masked;   // the model gets the result with personal data masked
      }
    } catch (AutessaException e) {
      log.warn("Autessa firewall could not check the result of tool {}: {}", name, e.getMessage());
      if (!settings.isFailOpen()) {
        return settings.getBlockedMessage();
      }
    }
    return null;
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

  private InspectResponse inspectTool(Before turn, InspectRequest r) {
    InspectResponse v = firewall.inspect(r.sessionId(turn.sessionId).subjectId(turn.subjectId));
    notify(r.getPhase(), turn.sessionId, v);
    return v;
  }

  private InspectResponse inspect(String phase, String sessionId, String subjectId, String text) {
    InspectResponse v =
        firewall.inspect(new InspectRequest().sessionId(sessionId).subjectId(subjectId).phase(phase).text(text));
    notify(phase, sessionId, v);
    return v;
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
    final ChatClientRequest original;
    ChatClientRequest request;
    final String sessionId;
    final String subjectId;
    final Map<String, Object> verdicts = new HashMap<>();
    final List<InspectResponse> toolCalls = new CopyOnWriteArrayList<>();
    final List<InspectResponse> toolResults = new CopyOnWriteArrayList<>();
    /** The tools the request names with {@code toolNames}, resolved by Spring AI when called. */
    final Set<String> namedTools = ConcurrentHashMap.newKeySet();
    /** The tool context the app gave, before this advisor added to it. */
    volatile Map<String, Object> appToolContext = Map.of();
    /** Set when a tool call needs the person to verify and no answer passed: the turn ends with this. */
    volatile String challengePrompt;
    volatile ChallengeResult challengeResult;
    ChatClientResponse answer;

    Before(ChatClientRequest request, String sessionId, String subjectId) {
      this.original = request;
      this.request = request;
      this.sessionId = sessionId;
      this.subjectId = subjectId;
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
