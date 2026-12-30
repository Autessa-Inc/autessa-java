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

import com.autessa.core.AutessaClient;
import com.autessa.core.Json;
import com.autessa.core.errors.ApiConnectionException;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.errors.AutessaTimeoutException;
import com.autessa.core.errors.NotFoundException;
import com.autessa.core.errors.ValidationException;
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.ApiResponse;
import com.autessa.core.http.Multipart;
import com.autessa.core.http.RequestOptions;
import com.autessa.core.tools.AgentTools;
import com.autessa.generated.model.AudioUploadLinkResponse;
import com.autessa.generated.model.FirewallCantVerify;
import com.autessa.generated.model.FirewallChallengeStartRequest;
import com.autessa.generated.model.FirewallChallengeStartResponse;
import com.autessa.generated.model.FirewallChallengeVerifyRequest;
import com.autessa.generated.model.FirewallChallengeVerifyResponse;
import com.autessa.generated.model.FirewallConfigDeleteResponse;
import com.autessa.generated.model.FirewallConfigListResponse;
import com.autessa.generated.model.FirewallConfigResponse;
import com.autessa.generated.model.FirewallConfigWhichRequest;
import com.autessa.generated.model.FirewallDashboardRequest;
import com.autessa.generated.model.FirewallDashboardResponse;
import com.autessa.generated.model.FirewallDisclosuresRequest;
import com.autessa.generated.model.FirewallDisclosuresResponse;
import com.autessa.generated.model.FirewallEvent;
import com.autessa.generated.model.FirewallEventsRequest;
import com.autessa.generated.model.FirewallEventsResponse;
import com.autessa.generated.model.FirewallSimulationGetRequest;
import com.autessa.generated.model.FirewallToolDefinition;
import com.autessa.generated.model.FirewallTotpConfirmRequest;
import com.autessa.generated.model.FirewallTotpConfirmResponse;
import com.autessa.generated.model.FirewallTotpEnrollRequest;
import com.autessa.generated.model.FirewallTotpEnrollResponse;
import com.autessa.generated.model.FirewallTotpRemoveRequest;
import com.autessa.generated.model.FirewallTotpRemoveResponse;
import com.autessa.generated.model.FirewallTotpStatusRequest;
import com.autessa.generated.model.FirewallTotpStatusResponse;
import com.autessa.generated.model.FirewallVoiceScoreRequest;
import com.autessa.generated.model.FirewallVoiceScoreResponse;
import com.autessa.generated.model.FirewallWordOfDayRequest;
import com.autessa.generated.model.FirewallWordOfDayResponse;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.generated.model.SimulationRequest;
import com.autessa.generated.model.SimulationResponse;
import com.autessa.generated.model.SimulationStartResponse;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Autessa AI Application Firewall: checks every point of a turn (user input, tools, tool calls, tool results, the final
 * reply, the caller's voice) and says what to do.
 *
 * <pre>{@code
 * Firewall firewall = Firewall.fromEnv();   // AUTESSA_API_KEY and AUTESSA_FIREWALL_ID
 * InspectRequest who = new InspectRequest().subjectId(user.id());
 * Decision d = firewall.checkInput("support-chat-42", userText, who).decide();
 * if (!d.proceed()) { ... reply with d.reply(), without calling the model ... }
 * }</pre>
 *
 * <p>Every check is for one external agent: its firewall config in Autessa decides. Autessa makes the {@code firewallId}
 * when the agent is created.
 *
 * <p>The first argument of every check is your own conversation id. It is turned into a signed session id, started by
 * Autessa (the key needs {@code AAF_SESSION_START}) or signed here with {@code AUTESSA_SESSION_SECRET}. Use one id per
 * conversation, from your server's records, and the same {@code subjectId} with every check in it.
 *
 * <p>Each {@code check*} call also takes an {@link InspectRequest} with the optional fields. The ones to send whenever you
 * have them:
 *
 * <ul>
 *   <li>{@code subjectId}: your own id for the signed-in person. Take it from your server's sign-in, never from the
 *       browser or the model, because Autessa can't check that it is the right person. Without it nobody can verify, and
 *       limits for each person can't count
 *   <li>{@code callId}: on a phone call to an Autessa number, the one your agent got when the call started
 *   <li>{@code toolServer}: the MCP server the tool is on, by the same name in the tool list, its calls and its results
 *   <li>{@code voice(true)} when the person speaks their answers, and {@code origin} with their IP address and country
 * </ul>
 *
 * <p>Send every step you can: messages, the tool list, tool calls, their results and replies. A setting that needs a step
 * your app never sends can't work.
 *
 * <p>One instance is safe for any number of threads. Share it, so that a result that waits is found again.
 */
public final class Firewall {

  /** The environment variable that says which external agent this is. */
  public static final String ENV_FIREWALL_ID = "AUTESSA_FIREWALL_ID";

  /** The environment variable with the secret that signs session ids on your own server. */
  public static final String ENV_SESSION_SECRET = "AUTESSA_SESSION_SECRET";

  /** The code of the error for a step that was already held, and then couldn't be verified or checked again. */
  public static final String STEP_STILL_HELD = "STEP_STILL_HELD";

  /** What the model reads when a tool doesn't run because the call couldn't be checked. */
  public static final String UNCHECKED_CALL =
      "Not done: this can't be checked right now, so it doesn't run. Don't try another way. Tell the person it isn't "
          + "available at the moment and they can try again later.";

  /** What the model reads instead of a tool's result that couldn't be checked. */
  public static final String UNCHECKED_RESULT =
      "The tool ran, but its result can't be checked right now, so it was held back. Don't run it again or try another "
          + "way. Tell the person the answer isn't available at the moment.";

  /** What the model reads instead of a tool's result that waits for the person, when it can't be kept for them. */
  public static final String RESULT_NOT_KEPT =
      "The tool ran, but its result was held back, and it is too large, or too many results wait already, to keep it "
          + "until the person verifies. Ask for fewer records at a time.";
  private static final String DECLINED =
      "Not done: this needs the person to verify who they are, and they chose not to. Don't make the same call again unless "
          + "they ask for it.";
  private static final String MAY_HAVE_RUN =
      "No answer came back, so it isn't known whether this was done. Don't do it again or try another way. Tell the "
          + "person.";

  /** The reasons a person can't verify that don't pass by themselves. */
  private static final Set<String> NOBODY_CAN = Set.of("NO_SUBJECT", "NO_METHOD");

  /** What the firewall answers when a step waits for somebody, also when there is nobody to wait for. */
  private static final Set<String> HOLDS = Set.of("VERIFY_FIRST", "WAIT_FOR_APPROVAL");

  /** The server takes at most this many tools at a time. */
  private static final int MAX_TOOLS_PER_CHECK = 200;
  /** Conversations whose tool list is remembered. One that is forgotten is only sent again. */
  private static final int MAX_LISTS = 1000;
  /** Autessa's tools can take longer than a check. */
  private static final Duration AUTESSA_TOOL_TIMEOUT = Duration.ofMinutes(2);

  private static final System.Logger LOG = System.getLogger(Firewall.class.getName());

  /** What this process already logged (each message once), capped so it can't grow without end. */
  private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

  private static final int MAX_LOGGED = 1000;

  private final AutessaClient client;
  private final ObjectMapper json;
  private final ObjectReader strict;
  private final FirewallSessions sessions;
  private final String firewallId;
  private final Duration timeout;
  private final State state;

  /** What every firewall made from the same one shares. */
  private static final class State {
    final WaitingResults waiting;
    final Asking asking;
    final HeldSteps held = new HeldSteps();
    /** The version of each agent's config, as the last answer had it. */
    final Map<String, Long> configs = new ConcurrentHashMap<>();
    /** The tool lists that were checked, by conversation, the least recently used first. */
    final Map<List<String>, CheckedList> lists = new LinkedHashMap<>(16, 0.75f, true) {
      @Override
      protected boolean removeEldestEntry(Map.Entry<List<String>, CheckedList> eldest) {
        return size() > MAX_LISTS;
      }
    };

    State(WaitingResults waiting, Asking asking) {
      this.waiting = waiting;
      this.asking = asking;
    }
  }

  /**
   * A firewall on {@code client}, for the agent in {@code AUTESSA_FIREWALL_ID}. It signs session ids itself when {@code
   * AUTESSA_SESSION_SECRET} is set.
   */
  public Firewall(AutessaClient client) {
    this(client, System.getenv(ENV_SESSION_SECRET), null);
  }

  /**
   * A firewall with its session settings, for the agent in {@code AUTESSA_FIREWALL_ID}.
   *
   * @param sessionSecret signs session ids on this server; {@code null} or blank lets Autessa start them
   * @param sessionEnvironment {@code PRODUCTION} or {@code SANDBOX} for the sessions Autessa starts, or {@code null}
   */
  public Firewall(AutessaClient client, String sessionSecret, String sessionEnvironment) {
    this(client, sessionSecret, sessionEnvironment, Clock.systemUTC(), null);
  }

  /** @param asking how to ask people, or {@code null} for the usual way */
  Firewall(AutessaClient client, String sessionSecret, String sessionEnvironment, Clock clock, Asking asking) {
    this.client = Objects.requireNonNull(client, "client").forFeature("firewall");
    this.json = Trees.keepingNulls(client.json());
    this.strict = Json.newMapper().reader()
        .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    this.sessions = new FirewallSessions(
        this.client,
        sessionSecret == null || sessionSecret.isBlank() ? null : SessionSecret.parse(sessionSecret),
        sessionEnvironment,
        clock);
    this.firewallId = System.getenv(ENV_FIREWALL_ID);
    this.timeout = null;
    this.state = new State(new WaitingResults(clock, this::tree), asking != null ? asking : new Asking(clock));
  }

  private Firewall(Firewall other, String firewallId, Duration timeout) {
    this.client = other.client;
    this.json = other.json;
    this.strict = other.strict;
    this.sessions = other.sessions;
    this.state = other.state;
    this.firewallId = firewallId;
    this.timeout = timeout;
  }

  /**
   * A firewall using {@code AUTESSA_API_KEY} and {@code AUTESSA_FIREWALL_ID}, and {@code AUTESSA_SESSION_SECRET} when it
   * is set.
   */
  public static Firewall fromEnv() {
    return new Firewall(AutessaClient.fromEnv());
  }

  /**
   * The same firewall for this external agent, whenever a request does not name one. It shares the sessions and the
   * results that wait.
   *
   * @param firewallId {@code null} for the one in {@code AUTESSA_FIREWALL_ID}
   */
  public Firewall withFirewallId(String firewallId) {
    return new Firewall(this, firewallId != null ? firewallId : System.getenv(ENV_FIREWALL_ID), timeout);
  }

  /**
   * The same firewall, with this as the longest that one check may take, retries included. Default: the client's own timeout
   * (30 seconds). A check can take about 20 seconds when an AI review is part of it, so with less than 25 you can miss an
   * answer.
   */
  public Firewall withTimeout(Duration timeout) {
    return new Firewall(this, firewallId, timeout);
  }

  /** Which external agent the checks are for, or {@code null} when nothing says so yet. */
  public String firewallId() {
    return Trees.blank(firewallId) ? null : firewallId.trim();
  }

  /** The signed session ids of your conversations. Every check uses them; you rarely need this. */
  public FirewallSessions sessions() {
    return sessions;
  }

  /** Results of tools that ran and wait for the person to verify. {@link #runTool} uses it for you. */
  public WaitingResults waiting() {
    return state.waiting;
  }

  // ---------------------------------------------------------------- checks

  /**
   * Inspects one step. Fills in the agent when the request doesn't name one.
   *
   * <p>When the response carries {@code warnings} (a check that is on can't work with what you sent, for example without a
   * {@code subjectId}), each distinct warning is logged once per process at WARNING through {@link System.Logger}.
   *
   * @throws ValidationException with code {@code FIREWALL_ID_MISSING} when nothing says which agent this is. Nothing is
   *     sent then
   * @throws AutessaException when the step couldn't be checked. Treat it as a stop unless {@link #failModeApplies}
   *     says your own fail setting may decide. Code {@code BAD_RESPONSE} means the answer wasn't a verdict, and {@link
   *     #STEP_STILL_HELD} that Autessa can't be reached now, and the same call or result was held before, until the person
   *     verifies
   */
  public InspectResult inspect(InspectRequest request) {
    Objects.requireNonNull(request, "request");
    ObjectNode body = body(request);
    if ("TOOL_RESULT".equals(request.getPhase()) && request.getResult() == null) {
      body.putNull("result"); // a tool can return nothing at all
    }
    return send(body);
  }

  /** Sends one check, for the conversation in its {@code sessionId}. */
  private InspectResult send(ObjectNode body) {
    String agent = named(body.path("firewallId").asText(null));
    body.put("firewallId", agent);
    String conversationId = body.path("sessionId").asText(null);
    HeldSteps.Step step = HeldSteps.Step.of(body, conversationId);
    ObjectNode answer;
    try {
      answer = inSession(conversationId, body.path("subjectId").asText(null), limit(),
          (id, left) -> verdict(client.execute(post("/clients/aaf/inspect", body.put("sessionId", id), left, null))));
    } catch (RuntimeException e) {
      throw step != null && failModeApplies(e) && state.held.has(step) ? Asking.stillHeld(e) : e;
    }
    JsonNode version = answer.get("configVersion");
    if (version != null && version.isNumber()) {
      state.configs.put(agent, version.asLong());
    }
    InspectResult result = typed(answer);
    result.checkedAt(body.path("phase").asText(null), answer);
    if (step != null) {
      Decision d = result.decide(Decision.Can.VERIFY, Decision.Can.CHANGE_ARGS);
      if (d.proceed()) {
        state.held.release(step);
      } else if (d.hold() != null || HOLDS.contains(answer.path("action").asText())) {
        state.held.hold(step);
      }
    }
    for (JsonNode w : answer.path("warnings")) {
      if (w.isTextual() && !w.asText().isBlank()) {
        logOnce(w.asText());
      }
    }
    return result;
  }

  /** The agent a request is for. Without one nothing is sent. */
  private String named(String own) {
    String id = own != null ? own : firewallId;
    if (Trees.blank(id)) {
      throw new ValidationException(400, "FIREWALL_ID_MISSING",
          "The firewall needs to know which external agent this is. Use withFirewallId(...), or set " + ENV_FIREWALL_ID
              + ".",
          null,
          "Autessa makes the ID when you create the external agent. It is on the agent's page and in its firewall "
              + "config.",
          null);
    }
    return id.trim();
  }

  /** The answer, when it can be read as a verdict. One from something in between never counts as allowed. */
  private ObjectNode verdict(ApiResponse response) {
    JsonNode answer;
    try {
      answer = strict.readTree(response.body());
    } catch (IOException e) {
      throw badResponse("The firewall's response could not be read");
    }
    if (!(answer instanceof ObjectNode v)) {
      throw badResponse("The firewall's response was not a JSON object");
    }
    JsonNode errors = v.get("errors");
    if (errors != null && (errors.isContainerNode() ? !errors.isEmpty()
        : errors.isTextual() ? !errors.asText().isEmpty() : errors.asBoolean())) {
      throw badResponse("The firewall's response carried errors");
    }
    if (!v.path("action").isTextual() || v.get("action").asText().isEmpty()) {
      throw badResponse("The firewall's response had no action");
    }
    return v;
  }

  /** The answer with its getters. A field this version can't read is left empty: the decision doesn't need it. */
  private InspectResult typed(ObjectNode answer) {
    try {
      return json.treeToValue(answer, InspectResult.class);
    } catch (JsonProcessingException e) {
      InspectResult out = new InspectResult();
      answer.properties().forEach(f -> {
        try {
          json.readerForUpdating(out).readValue(json.createObjectNode().set(f.getKey(), f.getValue()).toString());
        } catch (JsonProcessingException unreadable) {
          // It is still in json().
        }
      });
      return out;
    }
  }

  /** The longest one check may take. */
  private Duration limit() {
    return timeout != null ? timeout : client.timeout();
  }

  private ApiRequest post(String path, Object body, Duration limit, Integer maxAttempts) {
    RequestOptions.Builder options = RequestOptions.builder().timeout(limit).totalTimeout(limit);
    if (maxAttempts != null) {
      options.maxAttempts(maxAttempts);
    }
    return ApiRequest.post(path).json(body).options(options.build()).build();
  }

  /**
   * Calls with the conversation's signed session id. An expired one is replaced once. All of it takes at most {@code
   * limit}: {@code call} gets what is left of it.
   */
  private <T> T inSession(
      String conversationId, String subjectId, Duration limit, BiFunction<String, Duration, T> call) {
    long began = System.nanoTime();
    Supplier<Duration> left = () -> {
      Duration d = limit.minusNanos(System.nanoTime() - began);
      return d.compareTo(Duration.ofMillis(1)) < 0 ? Duration.ofMillis(1) : d;
    };
    String id = sessions.get(conversationId, subjectId, left.get());
    try {
      return call.apply(id, left.get());
    } catch (AutessaException e) {
      if (!"SESSION_EXPIRED".equals(e.getCode()) || FirewallSessions.isSigned(conversationId)) {
        throw e;
      }
    }
    return call.apply(sessions.renew(conversationId, subjectId, id, left.get()), left.get());
  }

  /** An answer that can't be trusted. It never counts as allowed, whatever the fail setting is. */
  static AutessaException badResponse(String what) {
    return new AutessaException(200, "BAD_RESPONSE",
        what + ", so it can't be trusted. Check the base URL (AUTESSA_BASE_URL) and any proxy in between.",
        null, null, null);
  }

  /** Logs each distinct message once per process. */
  private static void logOnce(String message) {
    if (LOGGED.size() < MAX_LOGGED && LOGGED.add(message)) {
      LOG.log(System.Logger.Level.WARNING, "Autessa firewall: {0}", message);
    }
  }

  private JsonNode tree(Object value) {
    return value instanceof JsonNode node ? node : value == null ? NullNode.getInstance() : json.valueToTree(value);
  }

  private ObjectNode body(InspectRequest options) {
    ObjectNode body = options == null ? json.createObjectNode() : (ObjectNode) tree(options);
    body.properties().removeIf(f -> f.getValue().isNull()); // a field nobody set
    return body;
  }

  /** One step: {@code options}, with the conversation and the phase set. */
  private static ObjectNode step(ObjectNode options, String conversationId, String phase) {
    return options.put("sessionId", conversationId).put("phase", phase);
  }

  /** Checks what the user said or typed, before your model sees it (USER_INPUT). */
  public InspectResult checkInput(String sessionId, String text) {
    return checkInput(sessionId, text, null);
  }

  /** Like {@link #checkInput(String, String)}, with optional request fields. */
  public InspectResult checkInput(String sessionId, String text, InspectRequest options) {
    return send(step(body(options), sessionId, "USER_INPUT").put("text", text));
  }

  /**
   * Checks your model's reply, before the user sees it (FINAL_RESPONSE). Send the whole reply, not pieces of it: a card
   * number split over two pieces isn't found. When something had to be taken out ({@code REDACT}), the decision's {@code
   * reply} is the rest, and what to send and keep instead.
   */
  public InspectResult checkOutput(String sessionId, String text) {
    return checkOutput(sessionId, text, null);
  }

  /** Like {@link #checkOutput(String, String)}, with optional request fields. */
  public InspectResult checkOutput(String sessionId, String text, InspectRequest options) {
    return send(step(body(options), sessionId, "FINAL_RESPONSE").put("text", text));
  }

  /**
   * Checks a tool call your model wants to make, before it runs (TOOL_CALL). {@link #runTool} does this and everything
   * that follows from it.
   */
  public InspectResult checkToolCall(String sessionId, String toolName, Map<String, Object> args) {
    return checkToolCall(sessionId, toolName, args, null);
  }

  /** Like {@link #checkToolCall(String, String, Map)}, with optional request fields. */
  public InspectResult checkToolCall(String sessionId, String toolName, Map<String, Object> args, InspectRequest options) {
    return send(callStep(body(options), sessionId, toolName, tree(args == null ? Map.of() : args)));
  }

  private static ObjectNode callStep(ObjectNode options, String conversationId, String toolName, JsonNode args) {
    ObjectNode b = step(options, conversationId, "TOOL_CALL").put("toolName", toolName);
    b.set("args", args);
    return b;
  }

  /**
   * Checks what a tool returned, before your model sees it (TOOL_RESULT). Send the {@code args} it ran with in the
   * options too.
   */
  public InspectResult checkToolResult(String sessionId, String toolName, Object result) {
    return checkToolResult(sessionId, toolName, result, null);
  }

  /** Like {@link #checkToolResult(String, String, Object)}, with optional request fields. */
  public InspectResult checkToolResult(String sessionId, String toolName, Object result, InspectRequest options) {
    return send(resultStep(body(options), sessionId, toolName, tree(result)));
  }

  private static ObjectNode resultStep(ObjectNode options, String conversationId, String toolName, JsonNode result) {
    ObjectNode b = step(options, conversationId, "TOOL_RESULT").put("toolName", toolName);
    b.set("result", result);
    return b;
  }

  /**
   * Sends your agent's tools to be checked (TOOL_DEFINITIONS, at most 200 at a time). {@link #toolsToOffer} does it for
   * you and gives back the tools the model may have.
   */
  public InspectResult checkToolDefinitions(String sessionId, List<FirewallToolDefinition> tools) {
    return checkToolDefinitions(sessionId, tools, null);
  }

  /** Like {@link #checkToolDefinitions(String, List)}, with optional request fields. */
  public InspectResult checkToolDefinitions(
      String sessionId, List<FirewallToolDefinition> tools, InspectRequest options) {
    ObjectNode b = step(body(options), sessionId, "TOOL_DEFINITIONS");
    b.set("tools", tree(tools));
    return send(b);
  }

  /**
   * Checks caller audio for a cloned or synthetic voice (VOICE). The bytes are base64-encoded for you; the
   * format is {@code pcm16_16k} unless {@code options} sets {@code audioFormat} ({@code wav}).
   */
  public InspectResult checkVoice(String sessionId, byte[] audio) {
    return checkVoice(sessionId, audio, null);
  }

  /** Like {@link #checkVoice(String, byte[])}, with optional request fields. */
  public InspectResult checkVoice(String sessionId, byte[] audio, InspectRequest options) {
    Objects.requireNonNull(audio, "audio");
    ObjectNode b = step(body(options), sessionId, "VOICE").put("audioB64", Base64.getEncoder().encodeToString(audio));
    if (!b.hasNonNull("audioFormat")) {
      b.put("audioFormat", "pcm16_16k");
    }
    return send(b);
  }

  /**
   * Shorthand for one tool definition.
   *
   * @param server the MCP server it is on, by the same name as {@code toolServer} in its calls and results; {@code null}
   *     for a tool of your own app
   */
  public static FirewallToolDefinition toolDefinition(
      String server, String name, String description, Map<String, Object> inputSchema) {
    return new FirewallToolDefinition().server(server).name(name).description(description).inputSchema(inputSchema);
  }

  // ---------------------------------------------------------------- tool lists

  private static final class CheckedList {
    final String of;
    /** The version of the agent's config it was checked with. */
    volatile Long config;
    /** The withheld tools, as {@code server/name}; empty = offer none. */
    final CompletableFuture<Optional<Set<String>>> withheld = new CompletableFuture<>();

    CheckedList(String of, Long config) {
      this.of = of;
      this.config = config;
    }
  }

  /** {@link #toolsToOffer(String, List, InspectRequest)} without optional request fields. */
  public List<FirewallToolDefinition> toolsToOffer(String sessionId, List<FirewallToolDefinition> tools) {
    return toolsToOffer(sessionId, tools, null);
  }

  /**
   * The tools the model may have: {@code tools} without the ones the agent's settings withhold. Call it each time before
   * you give the model its tools. The list is only sent when it is new for the conversation, when it changed, or when the
   * agent's settings did.
   *
   * @throws AutessaException when the list can't be checked. Unless your own fail setting may decide ({@link
   *     #failModeApplies}), offer no tools
   */
  public List<FirewallToolDefinition> toolsToOffer(
      String sessionId, List<FirewallToolDefinition> tools, InspectRequest options) {
    return toolsToOffer(sessionId, tools, options, null);
  }

  /**
   * Like {@link #toolsToOffer(String, List, InspectRequest)}.
   *
   * @param onVerdict sees every verdict, for your logs. It isn't called when the list didn't have to be sent
   */
  public List<FirewallToolDefinition> toolsToOffer(
      String sessionId, List<FirewallToolDefinition> tools, InspectRequest options, Consumer<InspectResult> onVerdict) {
    if (tools.isEmpty()) {
      return List.of();
    }
    ObjectNode fields = body(options);
    String agent = named(fields.path("firewallId").asText(null));
    ArrayNode definitions = json.createArrayNode();
    for (FirewallToolDefinition t : tools) {
      ObjectNode d = (ObjectNode) tree(t);
      if (Trees.blank(t.getServer())) {
        d.remove("server");
      }
      definitions.add(d);
    }
    List<String> key = Arrays.asList(agent, sessionId, fields.path("subjectId").asText(""));
    String of = Trees.canonical(definitions);
    Long config = state.configs.get(agent);
    CheckedList list;
    boolean mine = false;
    synchronized (state.lists) {
      list = state.lists.get(key);
      if (list == null || !list.of.equals(of) || !Objects.equals(list.config, config)) {
        list = new CheckedList(of, config);
        mine = true;
        state.lists.put(key, list);
      }
    }
    if (mine) {
      check(list, key, agent, sessionId, definitions, fields, onVerdict);
    }
    Optional<Set<String>> withheld = resultOf(list);
    if (withheld.isEmpty()) {
      return List.of();
    }
    Set<String> out = withheld.get();
    return tools.stream()
        .filter(t -> !out.contains(qualified(t.getServer(), t.getName())) && !out.contains(t.getName()))
        .toList();
  }

  /** Has a list checked. One that couldn't be isn't remembered. */
  private void check(CheckedList list, List<String> key, String agent, String sessionId, ArrayNode definitions,
      ObjectNode fields, Consumer<InspectResult> onVerdict) {
    try {
      Set<String> withheld = new HashSet<>();
      Long config = null;
      boolean none = false;
      for (int i = 0; i < definitions.size(); i += MAX_TOOLS_PER_CHECK) {
        ObjectNode b = step(fields.deepCopy(), sessionId, "TOOL_DEFINITIONS");
        ArrayNode part = b.putArray("tools");
        for (int n = i; n < Math.min(i + MAX_TOOLS_PER_CHECK, definitions.size()); n++) {
          part.add(definitions.get(n));
        }
        InspectResult v = send(b);
        if (onVerdict != null) {
          onVerdict.accept(v);
        }
        Decision d = v.decide();
        withheld.addAll(d.withheldTools());
        none |= !d.proceed();
        if (i == 0) {
          // The settings its first part was checked with: when they change halfway, the list is sent again the next time.
          JsonNode version = v.json().path("configVersion");
          config = version.isNumber() ? Long.valueOf(version.asLong()) : state.configs.get(agent);
        }
      }
      list.config = config;
      list.withheld.complete(none ? Optional.empty() : Optional.of(withheld));
    } catch (RuntimeException | Error e) {
      synchronized (state.lists) {
        state.lists.remove(key, list);
      }
      list.withheld.completeExceptionally(e);
    }
  }

  private static Optional<Set<String>> resultOf(CheckedList list) {
    try {
      return list.withheld.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ApiConnectionException("Interrupted while the tool list was checked", e);
    } catch (ExecutionException e) {
      if (e.getCause() instanceof Error error) {
        throw error;
      }
      throw (RuntimeException) e.getCause();
    }
  }

  // ---------------------------------------------------------------- decision helpers

  /**
   * What to do with the step {@code r} is about. It follows the server's {@code instructions}, so your code never has
   * to compare actions.
   *
   * <pre>{@code
   * Decision d = firewall.checkToolCall(conversationId, "refund", args).decide(Decision.Can.CHANGE_ARGS);
   * Object result = d.proceed() ? refund(d.args() != null ? d.args() : args) : d.toolResult();
   * }</pre>
   *
   * <ul>
   *   <li>Anything this version doesn't know, or that contradicts itself, stops the step, as a BLOCK does.
   *   <li>Say what your code can do. Without it, such a step is stopped.
   *   <li>A step that is only recorded (MONITOR) proceeds.
   * </ul>
   *
   * @param phase the step's phase ({@code TOOL_CALL}, ...); {@code null} means the one an {@link InspectResult} knows
   * @param can what your code can do
   */
  public static Decision decide(InspectResponse r, String phase, Decision.Can... can) {
    Objects.requireNonNull(r, "r");
    Set<Decision.Can> able = EnumSet.noneOf(Decision.Can.class);
    able.addAll(Arrays.asList(can));
    InspectResult own = r instanceof InspectResult ir ? ir : null;
    return Decisions.decide(
        own != null && own.json() != null ? own.json() : Trees.of(r),
        phase != null ? phase : own != null ? own.checkedPhase() : null,
        able);
  }

  /**
   * True when the step must not go ahead as it is: the message isn't sent on, the tool doesn't run (or not with these
   * arguments), its result or the reply is replaced, or some tools are withheld. {@link #decide} says what to do instead.
   * False when something was only recorded, and for {@code null}. An action this version doesn't know stops.
   *
   * <p>An {@link InspectResult} from this class knows its phase. For a response you got another way, use {@link
   * #stops(InspectResponse, String)}.
   */
  public static boolean stops(InspectResponse r) {
    return stops(r, null);
  }

  /** Like {@link #stops(InspectResponse)}, for a response checked at {@code phase} ({@code TOOL_CALL}, ...). */
  public static boolean stops(InspectResponse r, String phase) {
    if (r == null) {
      return false;
    }
    Decision d = decide(r, phase);
    return !d.proceed() || !d.withheldTools().isEmpty();
  }

  /**
   * True when your own fail setting (fail open or closed) may decide what happens after {@code e}: only when Autessa
   * couldn't be reached, didn't answer in time, or failed (a 5xx). False when the check must count as a stop whatever that
   * setting says. That is every other answer: any 4xx, also for too many requests or too many new conversations (a person
   * could cause those themselves), a refused session id, an answer that isn't a verdict, a key problem, an account out of
   * credit, or a step that was already held.
   */
  public static boolean failModeApplies(Throwable e) {
    if (!(e instanceof AutessaException a)) {
      return e instanceof TimeoutException;
    }
    String code = a.getCode() == null ? "" : a.getCode();
    if (code.startsWith("SESSION_") || code.equals("BAD_RESPONSE") || code.equals("INVALID_RESPONSE")
        || code.equals(STEP_STILL_HELD)) {
      return false;
    }
    return a instanceof ApiConnectionException || a instanceof AutessaTimeoutException || a.getStatus() >= 500;
  }

  /** The text to show instead of a stopped one: the server's {@code safeReply}, else {@code fallback}. */
  public static String safeReplyOf(InspectResponse r, String fallback) {
    String reply = r == null ? null : r.getSafeReply();
    return Trees.blank(reply) ? fallback : reply;
  }

  /**
   * Names of the tools a TOOL_DEFINITIONS verdict says to withhold, from the ones you checked. Every one of them when the
   * verdict names none, or can't be understood. Two servers can use the same name, so prefer {@link #toolsToOffer}.
   *
   * @param tools the definitions you checked
   */
  public static Set<String> withheldToolNames(InspectResponse r, List<FirewallToolDefinition> tools) {
    List<FirewallToolDefinition> defs = tools == null ? List.of() : tools;
    Decision d = decide(r, "TOOL_DEFINITIONS");
    Set<String> named = new LinkedHashSet<>();
    if (!d.proceed()) {
      defs.forEach(t -> named.add(t.getName()));
      return named;
    }
    for (String entry : d.withheldTools()) {
      boolean found = false;
      for (FirewallToolDefinition t : defs) {
        if (entry.equals(t.getName()) || entry.equals(qualified(t.getServer(), t.getName()))) {
          named.add(t.getName());
          found = true;
        }
      }
      if (!found) {
        named.add(entry.substring(entry.lastIndexOf('/') + 1));
      }
    }
    return named;
  }

  private static String qualified(String server, String name) {
    return Trees.blank(server) ? name : server + "/" + name;
  }

  /** True when an answer to a verification only says never mind, in English. Nothing should be sent for it. */
  public static boolean isNeverMind(String answer) {
    return Asking.isNeverMind(answer);
  }

  // ---------------------------------------------------------------- verifying a person

  /**
   * Runs a check, and when it waits for the person to verify, asks them, checks their answer and runs the check again:
   * after a wrong answer until they are locked out, and once more when another method is needed. The server's last answer
   * decides.
   *
   * <pre>{@code
   * VerifiedCheck c = firewall.checkWithVerification(
   *     () -> firewall.checkToolCall(id, "refund", args, who),
   *     new VerificationOptions().ask(q -> VerifyAnswer.of(askMasked(q.prompt())))
   *         .conversationId(id).subjectId(subjectId).toolName("refund"));
   * }</pre>
   *
   * <p>To give up while the person is asked, interrupt the thread.
   *
   * @throws AutessaException once a step was held, a failure has code {@code STEP_STILL_HELD}, and {@link
   *     #failModeApplies} is false for it
   */
  public VerifiedCheck checkWithVerification(Supplier<InspectResult> check, VerificationOptions options) {
    VerificationOptions o = options == null ? new VerificationOptions() : options;
    Decision.Can[] can = o.canChangeArgs ? new Decision.Can[] {Decision.Can.CHANGE_ARGS} : new Decision.Can[0];
    Decision.Can[] canVerify = Arrays.copyOf(can, can.length + 1);
    canVerify[can.length] = Decision.Can.VERIFY;
    Asking.Settled<InspectResult> s = state.asking.settle(check, v -> {
      Decision.Hold hold = decide(v, null, canVerify).hold();
      return hold == null || hold.kind() != Decision.Wait.VERIFY
          ? null : Asking.Challenge.of(tree(v.json() != null ? v.json() : v).get("challenge"), hold.id());
    }, o, this::handleChallenge);
    return new VerifiedCheck(s.answer(), decide(s.answer(), null, can), s.verification(), s.until());
  }

  /**
   * Answers a challenge: sends the person's answer to be verified and says whether it passed.
   *
   * <p>You need it when the answer comes in another request than the question: keep {@code
   * verdict.getChallenge().getChallengeId()} with the chat, call this with what the person typed, then let the agent make
   * the same call again. Within one request, {@link #runTool} and {@link #checkWithVerification} do all of it.
   *
   * <p><b>After a pass, always run the check again</b> with the same conversation id, and do what the new verdict
   * says: it can still be stopped.
   *
   * <p><b>The answer is a secret.</b> It goes only to the verify call: it is not returned, stored or logged here, and it
   * must never be added to the model's messages, your chat history or your logs. For "never mind", don't call this: a
   * wrong answer counts ({@link #isNeverMind} recognizes it).
   *
   * @param challengeId the challenge's id, from the verdict or from {@link Challenges#start}
   * @param answer what the person typed. For a spoken answer, or one method: {@link #handleChallenge(String,
   *     VerifyAnswer)}
   * @throws IllegalArgumentException when there is no challenge id or no answer. Nothing is sent then, so no wrong answer
   *     is counted
   */
  public ChallengeResult handleChallenge(String challengeId, String answer) {
    return handleChallenge(challengeId, VerifyAnswer.of(answer));
  }

  /** Like {@link #handleChallenge(String, String)}, for the challenge of the verdict that asks to verify. */
  public ChallengeResult handleChallenge(InspectResponse verdict, String answer) {
    return handleChallenge(verdict, VerifyAnswer.of(answer));
  }

  /** Like {@link #handleChallenge(String, VerifyAnswer)}, for the challenge of the verdict that asks to verify. */
  public ChallengeResult handleChallenge(InspectResponse verdict, VerifyAnswer answer) {
    return handleChallenge(
        verdict == null || verdict.getChallenge() == null ? null : verdict.getChallenge().getChallengeId(), answer);
  }

  /** Like {@link #handleChallenge(String, String)}, for an answer that was spoken, or that is for one method. */
  public ChallengeResult handleChallenge(String challengeId, VerifyAnswer answer) {
    if (Trees.blank(challengeId)) {
      throw new IllegalArgumentException(
          "handleChallenge needs a challenge ID: pass the verdict that asks to verify, or the challenge ID.");
    }
    if (answer == null) {
      throw new IllegalArgumentException("handleChallenge needs an answer.");
    }
    ObjectNode body = json.createObjectNode().put("challengeId", challengeId).put("answer", answer.answer());
    if (Boolean.TRUE.equals(answer.spoken())) {
      body.put("transcript", answer.answer());
    }
    if (!Trees.blank(answer.method())) {
      body.put("method", answer.method());
    }
    JsonNode res;
    try {
      // Never sent twice: a wrong answer would count twice.
      res = client.execute(post("/clients/aaf/challenge/verify", body, limit(), 1), JsonNode.class);
    } catch (NotFoundException e) {
      return new ChallengeResult(challengeId, "EXPIRED", true, null, null, null);
    }
    if (res == null || !res.isObject()) {
      throw badResponse("The answer to a verification was not a JSON object");
    }
    String status = Asking.text(res.get("status"));
    return new ChallengeResult(challengeId, status == null ? "UNKNOWN" : status, false,
        Asking.number(res.get("attemptsLeft")), Asking.text(res.get("until")), Asking.text(res.get("reason")));
  }

  // ---------------------------------------------------------------- running tools

  /** {@link #runTool(String, ToolToRun, RunToolOptions)} without options. */
  public ToolRun runTool(String conversationId, ToolToRun tool) {
    return runTool(conversationId, tool, null);
  }

  /**
   * One tool call from start to end: checks it, asks the person to verify when the firewall wants that, runs the tool with
   * the arguments it may have, and checks what it returned.
   *
   * <pre>{@code
   * ToolRun r = firewall.runTool(conversationId, new ToolToRun("refund", args, a -> refund(a)),
   *     new RunToolOptions().subjectId(subjectId).ask(q -> VerifyAnswer.of(askMasked(q.prompt()))));
   * giveToModel(callId, r.ok() ? r.result() : r.text());
   * }</pre>
   *
   * <ul>
   *   <li>The tool gets its arguments from the firewall. When something was taken out of them, {@code args()} has what it
   *       ran with.
   *   <li>A result that goes over a limit waits in this process, for an hour at most. The person verifies, and it is handed
   *       out without running the tool again: at once when {@code ask} is set, else when the model makes the same call
   *       again. After a restart the same call runs the tool again.
   *   <li>Nothing is thrown for a check that failed: the model gets a text, and {@code error()} has the reason. What the
   *       tool throws is passed on. If the model reads that error's text, check it as a result first.
   * </ul>
   */
  public ToolRun runTool(String conversationId, ToolToRun tool, RunToolOptions options) {
    RunToolOptions o = options == null ? new RunToolOptions() : options;
    String name = tool.name();
    VerificationOutcome asked = null;
    RuntimeException error = null;
    ObjectNode fields;
    // As they are now, for the checks, for the tool, which may change what it gets, and for the caller.
    JsonNode ranWith;
    Map<String, Object> toRun;
    Map<String, Object> args;
    try {
      fields = body(o.fields).without(List.of("sessionId", "phase", "toolName", "args", "result", "text", "tools"));
      JsonNode sent = tree(tool.args());
      ranWith = sent;
      toRun = Trees.copy(tool.args());
      args = Trees.copy(tool.args());
      try {
        if (o.checked != null && Thread.currentThread().isInterrupted()) {
          throw new ApiConnectionException("Interrupted before " + name + " ran", null);
        }
        VerifiedCheck call = o.checked != null ? o.checked : checkWithVerification(
            () -> seen(o, send(callStep(fields.deepCopy(), conversationId, name, sent)), "TOOL_CALL"),
            settling(o, conversationId, name).canChangeArgs(true));
        Decision d = call.decision();
        if (!d.proceed()) {
          return new ToolRun(false, null, text(call.verification(), d.toolResult(), Decisions.TOOL_BLOCKED), args,
              false, false, call.verification(), call.verdict().getCantVerify(), null, false);
        }
        if (d.args() != null) {
          ranWith = tree(d.args());
          toRun = Trees.copy(d.args());
          args = Trees.copy(d.args());
        }
        asked = call.verification();
      } catch (RuntimeException e) {
        if (!mayFailOpen(o, e)) {
          throw e;
        }
        error = e;
        logOnce("Autessa couldn't be reached, and tools run without a check (failOpen): " + e.getMessage());
      }
    } catch (RuntimeException e) {
      logOnce("the call of " + name + " couldn't be checked, so it didn't run: " + e.getMessage());
      return new ToolRun(false, null, UNCHECKED_CALL, tool.args(), false, false, null, null, e, false);
    }

    WaitingCall call = new WaitingCall(conversationId, o.fields.getSubjectId(),
        o.fields.getFirewallId() != null ? o.fields.getFirewallId() : firewallId, o.fields.getToolServer(), name, ranWith);
    Outcome outcome = new Outcome(o, call, fields, args, asked, error);
    try {
      Optional<WaitingResults.Asked<ToolRun>> before = state.waiting.release(call, result -> {
        ToolRun r = giveOut(outcome, result, false);
        return new WaitingResults.Asked<>(r.ok(), r);
      });
      if (before.isPresent()) {
        return before.get().value();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new ToolRun(false, null, UNCHECKED_RESULT, args, false, true, asked, null,
          new ApiConnectionException("Interrupted while the result of " + name + " was asked for", e), false);
    }
    return giveOut(outcome, tool.run().apply(toRun), true);
  }

  /** What is known about a call before its result is checked. */
  private record Outcome(RunToolOptions options, WaitingCall call, ObjectNode fields, Map<String, Object> args,
      VerificationOutcome asked, RuntimeException error) {}

  /** Checks a result, and says what the model gets. {@code ran} is false for one that waited. */
  private ToolRun giveOut(Outcome o, Object result, boolean ran) {
    String name = o.call.toolName();
    try {
      VerifiedCheck out = checkWithVerification(() -> {
        ObjectNode b = resultStep(o.fields.deepCopy(), o.call.conversationId(), name, tree(result));
        b.set("args", (JsonNode) o.call.args());
        return seen(o.options, send(b), "TOOL_RESULT");
      }, settling(o.options, o.call.conversationId(), name));
      VerificationOutcome asked = out.verification() != null ? out.verification() : o.asked;
      FirewallCantVerify cant = out.verdict().getCantVerify();
      if (out.decision().proceed()) {
        return new ToolRun(true, result, null, o.args, ran, false, asked, cant, o.error, false);
      }
      String text = text(out.verification(), out.decision().toolResult(), Decisions.RESULT_REMOVED);
      // Somebody can still verify for it. Any other result that was stopped isn't kept.
      boolean later = "VERIFY_FIRST".equals(out.verdict().getAction()) && somebodyCan(cant);
      if (!later && ran) {
        return new ToolRun(false, null, text, o.args, true, false, asked, cant, null, false);
      }
      boolean kept = !ran || state.waiting.keep(o.call, result);
      return new ToolRun(false, null, kept ? text : RESULT_NOT_KEPT, o.args, ran, kept, asked, cant, null, false);
    } catch (RuntimeException e) {
      if (ran && mayFailOpen(o.options, e)) {
        logOnce("Autessa couldn't be reached, and results are used without a check (failOpen): " + e.getMessage());
        return new ToolRun(true, result, null, o.args, true, false, o.asked, null, e, false);
      }
      logOnce("the result of " + name + " couldn't be checked, so it was held back: " + e.getMessage());
      boolean kept = !ran || state.waiting.keep(o.call, result);
      return new ToolRun(false, null, UNCHECKED_RESULT, o.args, ran, kept, o.asked, null, e, false);
    }
  }

  /**
   * Whether a step goes on without its check. Never for a caller who gave up: they don't want the tool run, and that says
   * nothing about whether Autessa can be reached.
   */
  private static boolean mayFailOpen(RunToolOptions o, RuntimeException e) {
    if (!o.failOpen || Thread.currentThread().isInterrupted() || !failModeApplies(e)) {
      return false;
    }
    Throwable why = e;
    for (int depth = 0; why != null && depth < 10; depth++, why = why.getCause()) {
      if (why instanceof InterruptedException || why instanceof CancellationException) {
        return false;
      }
    }
    return true;
  }

  private static boolean somebodyCan(FirewallCantVerify cant) {
    return cant == null || cant.getCode() == null || !NOBODY_CAN.contains(cant.getCode());
  }

  private static InspectResult seen(RunToolOptions o, InspectResult verdict, String phase) {
    if (o.onVerdict != null) {
      o.onVerdict.accept(verdict, phase);
    }
    return verdict;
  }

  private static VerificationOptions settling(RunToolOptions o, String conversationId, String name) {
    return new VerificationOptions().ask(o.ask).conversationId(conversationId).subjectId(o.fields.getSubjectId())
        .toolName(name).voice(Boolean.TRUE.equals(o.fields.getVoice()));
  }

  /**
   * Runs one of Autessa's own tools (a company tool, a table or Drive search, a text or an email) for this external agent.
   * Its settings apply on Autessa's side: what they stop doesn't run, and a result that waits is kept there.
   *
   * <pre>{@code
   * ToolRun r = firewall.runAutessaTool(conversationId, "send_email", Map.of("to", to, "subject", subject, "body", body),
   *     new AutessaToolOptions().subjectId(subjectId).ask(ask));
   * }</pre>
   *
   * <p>Don't send the same call to {@link #checkToolCall} as well. The tool isn't tried again after a timeout, because it
   * may have run. {@code result()} is a {@link JsonNode}.
   */
  public ToolRun runAutessaTool(
      String conversationId, String name, Map<String, Object> input, AutessaToolOptions options) {
    AutessaToolOptions o = options == null ? new AutessaToolOptions() : options;
    Map<String, Object> given = input == null ? Map.of() : input;
    String agent = named(o.firewallId);
    JsonNode sent = tree(given);
    Progress progress = new Progress();
    Asking.Settled<JsonNode> settled;
    try {
      settled = state.asking.settle(
          () -> inSession(conversationId, o.subjectId, o.timeout != null ? o.timeout : AUTESSA_TOOL_TIMEOUT,
              (id, left) -> invoke(name, sent, id, agent, o, left, progress)),
          res -> "VERIFY_FIRST".equals(res.path("stopped").path("action").asText())
              ? Asking.Challenge.of(res.get("stopped").get("challenge"), null) : null,
          new VerificationOptions().ask(o.ask).conversationId(conversationId).subjectId(o.subjectId).toolName(name)
              .voice(o.voice),
          this::handleChallenge);
    } catch (RuntimeException e) {
      logOnce(name + " couldn't be run: " + e.getMessage());
      // The person couldn't be asked, or their answer not checked: the last answer says how far the tool got.
      if (!progress.open && progress.last != null
          && "TOOL_RESULT".equals(progress.last.path("stopped").path("phase").asText())) {
        return new ToolRun(
            false, null, UNCHECKED_RESULT, ranWith(progress.last, given), true, true, null, null, e, false);
      }
      String wrong = whatIsWrong(e);
      return new ToolRun(false, null, progress.open ? MAY_HAVE_RUN : wrong != null ? wrong : UNCHECKED_CALL, given,
          progress.open, false, null, null, e, false);
    }
    JsonNode res = settled.answer();
    Map<String, Object> args = ranWith(res, given);
    JsonNode output = res.has("output") ? res.get("output") : NullNode.getInstance();
    if (!res.hasNonNull("stopped")) {
      return new ToolRun(true, output, null, args, true, false, settled.verification(), null, null,
          res.path("isError").asBoolean(false));
    }
    JsonNode stopped = res.get("stopped");
    String said = Asking.text(output.path("error"));
    boolean afterwards = "TOOL_RESULT".equals(stopped.path("phase").asText());
    FirewallCantVerify cant = cantVerify(stopped.get("cantVerify"));
    return new ToolRun(false, null,
        said != null ? said : afterwards ? Decisions.RESULT_REMOVED : Decisions.TOOL_BLOCKED, args, afterwards,
        afterwards && "VERIFY_FIRST".equals(stopped.path("action").asText()) && somebodyCan(cant),
        settled.verification(), cant, null, false);
  }

  /** What the model reads about a step that was stopped. */
  private static String text(VerificationOutcome asked, String said, String otherwise) {
    return asked == VerificationOutcome.DECLINED ? DECLINED : said != null ? said : otherwise;
  }

  /** What the model reads when one of Autessa's tools refused its arguments, so that it can correct them, or {@code null}. */
  private static String whatIsWrong(RuntimeException e) {
    if (!(e instanceof ValidationException v)
        || v.getCode() != null && v.getCode().matches("(?:SESSION|CONVERSATION|FIREWALL)_.*")) {
      return null;
    }
    return "Not done: " + v.getErrorMessage().replaceAll("[.\\s]+$", "")
        + ". Correct the arguments and make the call again.";
  }

  /** How far one of Autessa's tools got. */
  private static final class Progress {
    /** The last request has no answer yet, so nobody knows whether the tool ran. */
    boolean open;
    JsonNode last;
  }

  /** What one of Autessa's tools ran with. */
  private static Map<String, Object> ranWith(JsonNode answer, Map<String, Object> given) {
    JsonNode changed = answer.path("changed").path("input");
    return changed.isObject() ? Trees.map(changed) : given;
  }

  private JsonNode invoke(
      String name, JsonNode input, String sessionId, String agent, AutessaToolOptions o, Duration left, Progress progress) {
    progress.open = true;
    JsonNode res;
    try {
      res = new AgentTools(client).callRaw(name, input, new AgentTools.InvokeOptions()
          .sessionId(sessionId).firewallId(agent).subjectId(o.subjectId).voice(o.voice)
          .timeout(left).totalTimeout(left).maxAttempts(1));
    } catch (AutessaException e) {
      // A refusal comes before the tool runs.
      if (e.getStatus() >= 400 && e.getStatus() < 500 && e.getStatus() != 408) {
        progress.open = false;
      }
      throw e;
    }
    if (res == null || !res.isObject() || (!res.has("output") && !res.has("isError") && !res.hasNonNull("stopped"))) {
      throw badResponse("The tool's answer had no output");
    }
    progress.open = false;
    progress.last = res;
    return res;
  }

  /** Something there that can't be read still says that they can't. */
  private static FirewallCantVerify cantVerify(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    try {
      return Trees.as(node, FirewallCantVerify.class);
    } catch (IllegalArgumentException e) {
      return new FirewallCantVerify();
    }
  }

  // ---------------------------------------------------------------- voice

  /** A link to PUT a recording to (its required headers say how). Then score it by its {@code s3Uri}. */
  public AudioUploadLinkResponse voiceUploadLink() {
    return client.post("/clients/aaf/voice/generate-audio-upload-link", Map.of(), AudioUploadLinkResponse.class);
  }

  /**
   * Scores how likely audio is synthetic (a cloned voice). Send {@code audioB64}, or the {@code s3Uri} of an upload to
   * {@link #voiceUploadLink()}.
   */
  public FirewallVoiceScoreResponse voiceScore(FirewallVoiceScoreRequest request) {
    return client.post("/clients/aaf/voice/score", request, FirewallVoiceScoreResponse.class);
  }

  /** Scores an audio file (at most 40 MB). */
  public FirewallVoiceScoreResponse voiceScore(byte[] audio, String filename) {
    Multipart mp = Multipart.create().file("file", filename, "application/octet-stream", audio);
    return client.execute(
        ApiRequest.post("/clients/aaf/voice/score").multipart(mp).build(), FirewallVoiceScoreResponse.class);
  }

  // ---------------------------------------------------------------- challenges and TOTP

  /** A verification you start yourself: word of the day, passphrase or authenticator code. */
  public Challenges challenge() {
    return new Challenges();
  }

  /** Authenticator-app (TOTP) enrollment for a subject. */
  public Totp totp() {
    return new Totp();
  }

  /** Agents' firewall configs. The key needs {@code AAF_CONFIG_MANAGE}, and an Autessa agent among its own. */
  public Configs configs() {
    return new Configs();
  }

  /** Today's word of the day, for your staff. {@code agentId} is optional. */
  public FirewallWordOfDayResponse wordOfDay(String agentId) {
    return client.post("/clients/aaf/word-of-day", new FirewallWordOfDayRequest().agentId(agentId),
        FirewallWordOfDayResponse.class);
  }

  // ---------------------------------------------------------------- reporting

  /** Recent alerts, newest first. {@code since} is an ISO-8601 time; both are optional. */
  public List<FirewallEvent> events(String since, Integer limit) {
    return events(since, limit, null);
  }

  /** Like {@link #events(String, Integer)}, only for one external agent. */
  public List<FirewallEvent> events(String since, Integer limit, String firewallId) {
    FirewallEventsResponse r = client.post("/clients/aaf/events",
        new FirewallEventsRequest().since(since).limit(limit).firewallId(firewallId), FirewallEventsResponse.class);
    return r == null || r.getEvents() == null ? List.of() : r.getEvents();
  }

  /** The agent's limits on sensitive records, and how many count towards each now for this person. */
  public FirewallDisclosuresResponse disclosures(String subjectId) {
    return disclosures(subjectId, null);
  }

  /** Like {@link #disclosures(String)}, for another external agent. */
  public FirewallDisclosuresResponse disclosures(String subjectId, String firewallId) {
    return client.post("/clients/aaf/disclosures",
        new FirewallDisclosuresRequest().subjectId(subjectId).firewallId(named(firewallId)),
        FirewallDisclosuresResponse.class);
  }

  /** Dashboard totals and series, for every agent unless you name one. Every argument is optional. */
  public FirewallDashboardResponse dashboard(String from, String to, String source, String firewallId, String apiKeyId) {
    return client.post("/clients/aaf/dashboard",
        new FirewallDashboardRequest().from(from).to(to).source(source).firewallId(firewallId).apiKeyId(apiKeyId),
        FirewallDashboardResponse.class);
  }

  /** Starts an attack simulation. See the evals module for a higher-level {@code simulate}. */
  public String startSimulation(SimulationRequest request) {
    return client.post("/clients/aaf/simulations", request, SimulationStartResponse.class).getSimulationId();
  }

  public SimulationResponse getSimulation(String simulationId) {
    return client.post("/clients/aaf/simulations/get", new FirewallSimulationGetRequest().simulationId(simulationId),
        SimulationResponse.class);
  }

  /** Step-up challenge calls. */
  public final class Challenges {
    private Challenges() {}

    public FirewallChallengeStartResponse start(FirewallChallengeStartRequest request) {
      ObjectNode r = (ObjectNode) tree(request);
      r.put("firewallId", named(request.getFirewallId()));
      return inSession(request.getSessionId(), request.getSubjectId(), limit(), (id, left) -> client.execute(
          post("/clients/aaf/challenge/start", r.put("sessionId", id), left, null), FirewallChallengeStartResponse.class));
    }

    /** Starts a challenge with the company's ways to verify, without the ones the agent skips. */
    public FirewallChallengeStartResponse start(String sessionId, String subjectId) {
      return start(new FirewallChallengeStartRequest().sessionId(sessionId).subjectId(subjectId));
    }

    /** Checks the person's answer. Sent once: a wrong answer would count twice. */
    public FirewallChallengeVerifyResponse verify(FirewallChallengeVerifyRequest request) {
      return client.execute(
          post("/clients/aaf/challenge/verify", request, limit(), 1), FirewallChallengeVerifyResponse.class);
    }

    /** Checks the person's answer. {@link Firewall#handleChallenge(String, String)} also knows an expired challenge. */
    public FirewallChallengeVerifyResponse verify(String challengeId, String answer) {
      return verify(new FirewallChallengeVerifyRequest().challengeId(challengeId).answer(answer));
    }
  }

  /** TOTP enrollment calls. */
  public final class Totp {
    private Totp() {}

    /** Starts enrollment. The response's otpauth URI and secret are shown only once. */
    public FirewallTotpEnrollResponse enroll(String subjectId, String label) {
      return client.post(
          "/clients/aaf/totp/enroll",
          new FirewallTotpEnrollRequest().subjectId(subjectId).label(label),
          FirewallTotpEnrollResponse.class);
    }

    public FirewallTotpConfirmResponse confirm(String subjectId, String code) {
      return client.post(
          "/clients/aaf/totp/confirm",
          new FirewallTotpConfirmRequest().subjectId(subjectId).code(code),
          FirewallTotpConfirmResponse.class);
    }

    public FirewallTotpStatusResponse status(String subjectId) {
      return client.post("/clients/aaf/totp/status", new FirewallTotpStatusRequest().subjectId(subjectId),
          FirewallTotpStatusResponse.class);
    }

    /** Removes an authenticator app. Needs a current code from it when it was confirmed. */
    public FirewallTotpRemoveResponse remove(String subjectId, String code) {
      return client.post("/clients/aaf/totp/remove", new FirewallTotpRemoveRequest().subjectId(subjectId).code(code),
          FirewallTotpRemoveResponse.class);
    }
  }

  /**
   * Calls about agents' firewall configs. Name an agent with {@code autessaAgentId}, or an external one with {@code firewallId} or
   * {@code name}. Settings are named as in the firewall config of an agent in a CDK project.
   */
  public final class Configs {
    private Configs() {}

    /** Adds an external agent. The answer has the {@code firewallId} its app sends with every check. */
    public FirewallConfigResponse create(String name, Map<String, ?> settings) {
      ObjectNode config = settings(settings).put("name", name);
      return call("create", json.createObjectNode().set("config", config), 1, FirewallConfigResponse.class);
    }

    /** Changes only the settings you send, whatever changed since you read them. */
    public FirewallConfigResponse save(FirewallConfigWhichRequest agent, Map<String, ?> settings) {
      return save(agent, settings, null);
    }

    /**
     * Changes only the settings you send. A null value, as a {@code HashMap} can have, puts a setting back to its default, and a list is
     * replaced as a whole. With a {@code firewallId}, another {@code name} renames the external agent.
     *
     * @param version the one you read, or {@code null}. With it, this throws an {@link AutessaException} with status 409 when someone
     *     else changed the same settings since
     */
    public FirewallConfigResponse save(FirewallConfigWhichRequest agent, Map<String, ?> settings, Integer version) {
      ObjectNode body = json.createObjectNode();
      body.set("config", settings(settings).setAll((ObjectNode) tree(agent)));
      if (version != null) {
        body.put("version", version);
      }
      return call("save", body, version == null ? null : 1, FirewallConfigResponse.class);
    }

    /** Reads an agent's config. An Autessa agent that never had one has version 0 and no settings. */
    public FirewallConfigResponse get(FirewallConfigWhichRequest agent) {
      return call("get", agent, null, FirewallConfigResponse.class);
    }

    /** Every external agent's config, and those of the Autessa agents the key has. */
    public FirewallConfigListResponse list() {
      return call("list", Map.of(), null, FirewallConfigListResponse.class);
    }

    /** Deletes an agent's config. An external agent's {@code firewallId} stops working. */
    public FirewallConfigDeleteResponse delete(FirewallConfigWhichRequest agent) {
      return call("delete", agent, 1, FirewallConfigDeleteResponse.class);
    }

    private ObjectNode settings(Map<String, ?> settings) {
      return settings == null ? json.createObjectNode() : (ObjectNode) tree(settings);
    }

    /** @param maxAttempts 1 where a second time would fail because the first one worked; null = as the client is set */
    private <T> T call(String what, Object body, Integer maxAttempts, Class<T> type) {
      RequestOptions.Builder options = RequestOptions.builder().timeout(timeout);
      if (maxAttempts != null) {
        options.maxAttempts(maxAttempts);
      }
      return client.execute(ApiRequest.post("/clients/aaf/configs/" + what).json(body).options(options.build()).build(), type);
    }
  }
}
