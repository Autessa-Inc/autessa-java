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
import com.autessa.firewall.Decision;
import com.autessa.firewall.Firewall;
import com.autessa.generated.model.FirewallOrigin;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.spring.boot.firewall.AutessaFirewallListener;
import com.autessa.spring.boot.firewall.AutessaFirewallProperties;
import com.autessa.spring.boot.firewall.FirewallVerification;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.resolution.ToolCallbackResolver;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * A Spring AI advisor that runs the Autessa firewall around every chat call, and does what the firewall's answer
 * says ({@link Firewall#decide}).
 *
 * <ol>
 *   <li><b>User input</b>: a stopped message is answered with the text Autessa sends, without calling the model.
 *   <li><b>Tool list</b> ({@link Firewall#toolsToOffer}): tools the agent's settings withhold are left out of the
 *       request, and the turn goes on without them. When the list can't be checked, all of them are left out.
 *   <li><b>Tools</b> ({@link Firewall#runTool}): each call is checked before the tool runs, and what it returned (or the
 *       text of a {@code ToolExecutionException}) before the model sees it. When something has to be taken out of a call,
 *       the tool gets the rest. A result that waits for the person to verify is kept, and the same call made again gets it
 *       without running the tool twice. For anything stopped, the model gets a short text as the tool's result.
 *   <li><b>Model reply</b>: the whole reply is checked before the user sees any of it. A stopped reply is replaced, and one
 *       that had something in it that had to go is delivered without that, on {@code call()} and on {@code stream()}. A
 *       streamed reply is held until its check passes (the user gets it in one piece, not token by token); {@code
 *       autessa.firewall.advisor.inspect-streamed-response=false} passes it through unchecked instead.
 * </ol>
 *
 * <p>When the firewall wants the person to verify first, an {@link AskPerson} bean, or an {@link AskToVerify} passed as
 * {@link #ASK}, asks them; the same step is then checked again and the new answer decides. Without either, the model reads
 * that they have to verify. The challenge is in the verdicts in the response context: have it answered with {@link
 * Firewall#handleChallenge}, and let the agent make the same call again.
 *
 * <p>When a check can't be made, the step is stopped. {@code autessa.firewall.advisor.fail-open=true} lets it
 * through instead, but only when Autessa can't be reached or fails ({@link Firewall#failModeApplies}).
 *
 * <p><b>History.</b> When a call was changed, {@link FirewallToolCallingManager} puts what the tool ran with in the
 * conversation's history. The starter wraps the application's {@code ToolCallingManager} bean with it. A stopped user
 * message never reaches the advisors after this one, so with the default order a chat memory advisor never stores it. The
 * reply is checked by {@link #replyCheck()}, which runs next to the model, so chat memory stores the reply the user gets.
 * If your app keeps its own history, store the message only when the {@link #USER_INPUT_VERDICT} in the response context is
 * present and {@link Firewall#stops(InspectResponse)} is false for it.
 *
 * <p>Tool checks cover the tools Spring AI runs: the model's own tool execution, or a {@link
 * org.springframework.ai.chat.client.advisor.ToolCallAdvisor} ordered after this advisor. A tool found by name goes through
 * {@link FirewallToolCallbackResolver}: one the request names is checked the same way, and one that isn't on the request
 * doesn't run. Tools your code runs itself ({@code internalToolExecutionEnabled=false}) aren't seen: use {@link
 * Firewall#runTool} for those. Autessa's own tools ({@link com.autessa.spring.boot.ai.AutessaToolCallbackProvider}) run
 * with {@link Firewall#runAutessaTool}: the agent's settings apply on Autessa's side.
 *
 * <p>Pass a session id per conversation, and your own id for the person:
 *
 * <pre>{@code
 * chatClient.prompt().user(text)
 *     .advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, conversationId)
 *         .param(AutessaFirewallAdvisor.SUBJECT_ID, principal.getName()))
 *     .call().content();
 * }</pre>
 *
 * <p>Without a session id, the chat memory conversation id is used. With neither, the call is refused with an {@link
 * IllegalStateException} before any firewall call (it is not an {@link AutessaException}, so {@code fail-open}
 * never turns it into an allow). Set {@code autessa.firewall.advisor.missing-session=per-call} to check such a call as a
 * new conversation instead; what was found then doesn't carry across turns. An id that can't stand for one
 * conversation (a placeholder, or too short) throws too, and so does a missing {@code firewallId}.
 */
public class AutessaFirewallAdvisor implements CallAdvisor, StreamAdvisor {

  /** Advisor param: the session (conversation) id. */
  public static final String SESSION_ID = "autessa.sessionId";

  /**
   * Advisor param: your own id for the signed-in person. Take it from your server's sign-in, never from the browser or the
   * model. Without it nobody can verify, and limits for each person can't count.
   */
  public static final String SUBJECT_ID = "autessa.subjectId";

  /** Advisor param: on a phone call to an Autessa number, the call id your agent got when the call started. */
  public static final String CALL_ID = "autessa.callId";

  /** Advisor param: {@code true} when the person speaks their answers. */
  public static final String VOICE = "autessa.voice";

  /** Advisor param: where the person is, to spot unusual behavior ({@link FirewallOrigin}). */
  public static final String ORIGIN = "autessa.origin";

  /** Advisor param: an {@link AskToVerify} for this request, instead of the {@link AskPerson} bean. */
  public static final String ASK = "autessa.ask";

  public static final String USER_INPUT_VERDICT = "autessa.firewall.userInput";
  public static final String FINAL_RESPONSE_VERDICT = "autessa.firewall.finalResponse";

  /** Response context: the tool list's verdict. Only there when the list had to be sent in this call. */
  public static final String TOOL_DEFINITIONS_VERDICT = "autessa.firewall.toolDefinitions";

  /** Response context: the TOOL_CALL verdicts of this call, in order ({@code List<InspectResponse>}). */
  public static final String TOOL_CALL_VERDICTS = "autessa.firewall.toolCalls";

  /** Response context: the TOOL_RESULT verdicts of this call, in order ({@code List<InspectResponse>}). */
  public static final String TOOL_RESULT_VERDICTS = "autessa.firewall.toolResults";

  /**
   * Response context: who was asked to verify and how that ended, or why they can't ({@code
   * List<}{@link FirewallVerification}{@code >}). It never has an answer.
   */
  public static final String VERIFICATIONS = "autessa.firewall.verifications";

  /** The order of {@link #replyCheck()}: after chat memory advisors, just before the model is called. */
  public static final int REPLY_CHECK_ORDER = Ordered.LOWEST_PRECEDENCE - 1000;

  /** Advisor-context key: the turn {@link #replyCheck()} checks the reply for. */
  private static final String REPLY_TURN = "autessa.firewall.replyTurn";
  /** Advisor-context key: the text {@link #replyCheck()} let through. */
  private static final String REPLY_CHECKED = "autessa.firewall.replyChecked";
  private static final String MEMORY_CONVERSATION_ID = "chat_memory_conversation_id";
  private static final Logger log = LoggerFactory.getLogger(AutessaFirewallAdvisor.class);

  private final Firewall firewall;
  private final AutessaFirewallProperties.Advisor settings;
  private final List<AutessaFirewallListener> listeners;
  private final AskPerson askPerson;
  private final Supplier<ToolCallbackResolver> resolver;
  private final ReplyCheck replyCheck = new ReplyCheck();
  private final AtomicBoolean missingSessionWarned = new AtomicBoolean();
  private final AtomicBoolean noToolChecksWarned = new AtomicBoolean();

  public AutessaFirewallAdvisor(
      Firewall firewall, AutessaFirewallProperties.Advisor settings, List<AutessaFirewallListener> listeners) {
    this(firewall, settings, listeners, null, null);
  }

  /**
   * @param askPerson asks a person to verify, or {@code null} when the app can't within a chat call
   * @param resolver Spring AI's own resolver, to know the tools a request names by name, or {@code null}
   */
  public AutessaFirewallAdvisor(
      Firewall firewall,
      AutessaFirewallProperties.Advisor settings,
      List<AutessaFirewallListener> listeners,
      AskPerson askPerson,
      Supplier<ToolCallbackResolver> resolver) {
    this.firewall = Objects.requireNonNull(firewall, "firewall");
    this.settings = settings;
    this.listeners = listeners == null ? List.of() : List.copyOf(listeners);
    this.askPerson = askPerson;
    this.resolver = resolver == null ? () -> null : resolver;
  }

  @Override
  public String getName() {
    return "AutessaFirewallAdvisor";
  }

  @Override
  public int getOrder() {
    return settings.getOrder();
  }

  // ---------------------------------------------------------------- call and stream

  @Override
  public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
    Before before = before(request);
    if (before.answer != null) {
      return before.answer;
    }
    ChatClientResponse response = chain.nextCall(before.request);
    return finish(List.of(response), before.turn, settings.isInspectResponse()).get(0);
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
              if (!holdsStreams()) {
                return stream.map(part -> finish(List.of(part), before.turn, false).get(0));
              }
              return held(stream, parts -> finish(parts, before.turn, true));
            })
        .subscribeOn(Schedulers.boundedElastic());
  }

  private boolean holdsStreams() {
    return settings.isInspectResponse() && settings.isInspectStreamedResponse();
  }

  /** Holds a whole reply until it is checked, so that nothing of a stopped one is ever shown. */
  private static Flux<ChatClientResponse> held(
      Flux<ChatClientResponse> stream, java.util.function.UnaryOperator<List<ChatClientResponse>> check) {
    return stream.collectList().flatMapMany(parts -> Mono.fromCallable(() -> check.apply(parts))
        .subscribeOn(Schedulers.boundedElastic())
        .flatMapMany(Flux::fromIterable));
  }

  /**
   * The response as the app gets it: the reply checked, unless exactly this text already was, the changed calls in it as
   * they ran, and what was found in its context.
   */
  private List<ChatClientResponse> finish(List<ChatClientResponse> parts, FirewallTurn turn, boolean check) {
    if (parts.isEmpty()) {
      return parts;
    }
    ChatClientResponse last = parts.get(parts.size() - 1);
    boolean already = Objects.equals(last.context().get(REPLY_CHECKED), text(parts));
    List<ChatClientResponse> out = new ArrayList<>();
    for (ChatClientResponse part : check && !already ? checkedReply(parts, turn) : parts) {
      Map<String, Object> context = new HashMap<>(part.context());
      context.remove(REPLY_TURN);
      context.remove(REPLY_CHECKED);
      context.putAll(turn.found());
      out.add(ChatClientResponse.builder().chatResponse(cleaned(part.chatResponse(), turn)).context(context).build());
    }
    return out;
  }

  /**
   * The companion advisor that checks the model's reply as soon as the model returns it, before any advisor
   * that runs between this one and the model (a chat memory advisor) sees it. Put it on the same {@code
   * ChatClient} as this advisor; the auto-configuration does. Without it this advisor still checks the reply,
   * but a chat memory advisor stores the unchecked reply first.
   */
  public Advisor replyCheck() {
    return replyCheck;
  }

  /** Runs next to the model, so the reply is checked before chat memory stores it. */
  private final class ReplyCheck implements CallAdvisor, StreamAdvisor {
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
      // Without a turn the firewall advisor didn't run first: it checks the reply itself.
      return request.context().get(REPLY_TURN) instanceof FirewallTurn turn && settings.isInspectResponse()
          ? checkedReply(List.of(response), turn).get(0)
          : response;
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
      Flux<ChatClientResponse> stream = chain.nextStream(request);
      return request.context().get(REPLY_TURN) instanceof FirewallTurn turn && holdsStreams()
          ? held(stream, parts -> checkedReply(parts, turn))
          : stream;
    }
  }

  /** FINAL_RESPONSE: the parts as they came when the reply may go on, else one part with what the user gets instead. */
  private List<ChatClientResponse> checkedReply(List<ChatClientResponse> parts, FirewallTurn turn) {
    if (parts.isEmpty()) {
      return parts;
    }
    String text = text(parts);
    String instead = null;
    if (!text.isBlank()) {
      try {
        Decision d = turn.checkReply(text).decision();
        instead = d.proceed() ? null : reply(d);
      } catch (AutessaException e) {
        instead = turn.passesUnchecked(e, "the reply") ? null : settings.getBlockedMessage();
      }
    }
    List<ChatClientResponse> out = new ArrayList<>(instead == null ? parts : List.of(replaced(parts, instead)));
    ChatClientResponse last = out.remove(out.size() - 1);
    Map<String, Object> context = new HashMap<>(last.context());
    context.put(REPLY_CHECKED, instead == null ? text : instead);
    out.add(ChatClientResponse.builder().chatResponse(last.chatResponse()).context(context).build());
    return out;
  }

  // ---------------------------------------------------------------- before the model

  /** What to send on, or the answer when the model isn't called. */
  private record Before(FirewallTurn turn, ChatClientRequest request, ChatClientResponse answer) {}

  private Before before(ChatClientRequest request) {
    FirewallTurn turn = turn(request);

    for (String text : unanswered(request.prompt().getInstructions())) {
      try {
        Decision d = turn.checkInput(text).decision();
        if (!d.proceed()) {
          return new Before(turn, null, answer(request, reply(d), turn));
        }
      } catch (AutessaException e) {
        if (!turn.passesUnchecked(e, "the input")) {
          return new Before(turn, null, answer(request, settings.getBlockedMessage(), turn));
        }
      }
    }

    ChatClientRequest next = request.mutate().context(REPLY_TURN, turn).build();
    if (next.prompt().getOptions() instanceof ToolCallingChatOptions options) {
      ChatOptions checked = turn.withTools(options, this::definitionsOf);
      if (checked != null) {
        next = next.mutate().prompt(new Prompt(next.prompt().getInstructions(), checked)).build();
      } else if (noToolChecksWarned.compareAndSet(false, true)) {
        log.warn("Autessa firewall can't check tools with this Spring AI version; run them with Firewall.runTool");
      }
    }
    return new Before(turn, next, null);
  }

  /** What the user said that the model hasn't answered: the last message, and those right before it with no answer between. */
  private static List<String> unanswered(List<Message> messages) {
    List<String> out = new ArrayList<>();
    for (int i = messages.size() - 1; i >= 0; i--) {
      Message m = messages.get(i);
      if (m instanceof AssistantMessage && !out.isEmpty()) {
        break;
      }
      if (m instanceof UserMessage user && user.getText() != null && !user.getText().isBlank()) {
        out.add(0, user.getText());
      }
    }
    return out;
  }

  private FirewallTurn turn(ChatClientRequest request) {
    String given = param(request, SESSION_ID);
    if (given == null) {
      given = param(request, MEMORY_CONVERSATION_ID);
    }
    String sessionId = given != null ? given : missingSessionId();
    String subjectId = param(request, SUBJECT_ID);
    InspectRequest who = new InspectRequest().subjectId(subjectId).callId(param(request, CALL_ID));
    if (param(request, VOICE) != null) {
      who.voice(Boolean.parseBoolean(param(request, VOICE)));
    }
    if (request.context().get(ORIGIN) instanceof FirewallOrigin origin) {
      who.origin(origin);
    }
    AskToVerify ask = request.context().get(ASK) instanceof AskToVerify own ? own
        : askPerson == null ? null : question -> askPerson.ask(sessionId, subjectId, question);
    return new FirewallTurn(firewall, settings, listeners, sessionId, who, ask);
  }

  /** No conversation id on the request: refuse, or (per-call) a new id for this call. */
  private String missingSessionId() {
    if (settings.getMissingSession() != AutessaFirewallProperties.MissingSession.PER_CALL) {
      throw new IllegalStateException(
          "Autessa firewall needs a conversation id so what it finds stays with one conversation. "
              + "Pass it on the call: .advisors(a -> a.param(AutessaFirewallAdvisor.SESSION_ID, conversationId)), "
              + "or use a chat memory conversation id. To check each call on its own instead, set "
              + "autessa.firewall.advisor.missing-session=per-call.");
    }
    if (missingSessionWarned.compareAndSet(false, true)) {
      log.warn("Autessa firewall: no conversation id, so each call is checked as a new conversation; "
          + "what it finds won't carry across turns.");
    }
    return UUID.randomUUID().toString();
  }

  /** The definitions of tools that are named by name. One that isn't found fails in Spring AI. */
  private List<ToolDefinition> definitionsOf(Set<String> names) {
    ToolCallbackResolver found = resolver.get();
    List<ToolDefinition> out = new ArrayList<>();
    for (String name : found == null ? Set.<String>of() : names) {
      ToolCallback tool = found.resolve(name);
      if (tool != null) {
        out.add(tool.getToolDefinition());
      }
    }
    return out;
  }

  /** What the person sees instead of a stopped message or reply. */
  private String reply(Decision d) {
    return d.reply() == null ? settings.getBlockedMessage() : d.reply();
  }

  // ---------------------------------------------------------------- responses

  private static ChatClientResponse answer(ChatClientRequest req, String text, FirewallTurn turn) {
    Map<String, Object> ctx = new HashMap<>(req.context());
    ctx.putAll(turn.found());
    return ChatClientResponse.builder()
        .chatResponse(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))))
        .context(ctx)
        .build();
  }

  /** One response with {@code text} in place of what the parts say. Tool calls in them stay: they are checked on their own. */
  private static ChatClientResponse replaced(List<ChatClientResponse> parts, String text) {
    List<AssistantMessage.ToolCall> calls = new ArrayList<>();
    for (ChatClientResponse part : parts) {
      generations(part.chatResponse()).forEach(g -> calls.addAll(g.getOutput().getToolCalls()));
    }
    AssistantMessage message = AssistantMessage.builder().content(text).toolCalls(calls).build();
    ChatClientResponse last = parts.get(parts.size() - 1);
    ChatResponse original = last.chatResponse();
    List<Generation> generations = generations(original);
    Generation g = generations.isEmpty() || generations.get(0).getMetadata() == null
        ? new Generation(message) : new Generation(message, generations.get(0).getMetadata());
    ChatResponse replaced = original == null
        ? new ChatResponse(List.of(g)) : new ChatResponse(List.of(g), original.getMetadata());
    return ChatClientResponse.builder().chatResponse(replaced).context(last.context()).build();
  }

  /** The response with the arguments its tool calls ran with. */
  private static ChatResponse cleaned(ChatResponse response, FirewallTurn turn) {
    if (generations(response).stream().allMatch(g -> turn.cleaned(g.getOutput()) == g.getOutput())) {
      return response;
    }
    return new ChatResponse(response.getResults().stream()
        .map(g -> g.getOutput() == null ? g : new Generation(turn.cleaned(g.getOutput()), g.getMetadata())).toList(),
        response.getMetadata());
  }

  private static List<Generation> generations(ChatResponse response) {
    return response == null || response.getResults() == null ? List.of()
        : response.getResults().stream().filter(g -> g != null && g.getOutput() != null).toList();
  }

  /** The whole reply. In one response, a provider can put the answer in a generation other than the first. */
  private static String text(List<ChatClientResponse> parts) {
    StringBuilder out = new StringBuilder();
    for (ChatClientResponse part : parts) {
      List<String> texts = generations(part.chatResponse()).stream()
          .map(g -> g.getOutput().getText()).filter(Objects::nonNull).toList();
      out.append(String.join("\n", texts));
    }
    return out.toString();
  }

  private static String param(ChatClientRequest req, String key) {
    Object v = req.context().get(key);
    return v == null ? null : v.toString();
  }
}
