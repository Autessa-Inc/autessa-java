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
import com.autessa.core.http.ApiRequest;
import com.autessa.core.http.Multipart;
import com.autessa.generated.model.FirewallChallengeStartRequest;
import com.autessa.generated.model.FirewallChallengeStartResponse;
import com.autessa.generated.model.FirewallChallengeVerifyRequest;
import com.autessa.generated.model.FirewallChallengeVerifyResponse;
import com.autessa.generated.model.FirewallDashboardResponse;
import com.autessa.generated.model.FirewallDisclosuresResponse;
import com.autessa.generated.model.FirewallEvent;
import com.autessa.generated.model.FirewallEventsResponse;
import com.autessa.generated.model.InspectRequest;
import com.autessa.generated.model.InspectResponse;
import com.autessa.generated.model.SimulationRequest;
import com.autessa.generated.model.SimulationResponse;
import com.autessa.generated.model.SimulationStartResponse;
import com.autessa.generated.model.ToolDefinitionDto;
import com.autessa.generated.model.ToolPinDto;
import com.autessa.generated.model.ToolPinListResponse;
import com.autessa.generated.model.FirewallTotpConfirmRequest;
import com.autessa.generated.model.FirewallTotpConfirmResponse;
import com.autessa.generated.model.FirewallTotpEnrollRequest;
import com.autessa.generated.model.FirewallTotpEnrollResponse;
import com.autessa.generated.model.FirewallTotpRemoveResponse;
import com.autessa.generated.model.FirewallTotpStatusResponse;
import com.autessa.generated.model.FirewallVoiceScoreRequest;
import com.autessa.generated.model.FirewallVoiceScoreResponse;
import com.autessa.generated.model.FirewallWordOfDayResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;

/**
 * Autessa AI Application Firewall: checks what goes into and out of your agent.
 *
 * <pre>{@code
 * Firewall firewall = Firewall.fromEnv();
 * Decision d = firewall.checkInput("support-chat-42", userText).decide();
 * if (!d.proceed()) { ... reply with d.reply(), without calling the model ... }
 * }</pre>
 *
 * <p>The first argument of every check is your own conversation id. It is turned into a signed session id, started by
 * Autessa (the key needs {@code AAF_SESSION_START}) or signed here with {@code AUTESSA_SESSION_SECRET}. Use one id per
 * conversation, from your server's records, and the same {@code subjectId} with every check in it.
 *
 * <p>Check each phase of a turn: {@link #checkInput}, {@link #checkToolCall}, {@link #checkToolResult},
 * {@link #checkOutput}, {@link #checkToolDefinitions} when tools are registered, and {@link
 * #checkVoice} for caller audio. {@link #inspect} is the general call. Each {@code check*} call also takes
 * an {@link InspectRequest} with the optional fields (policy name, subject id, origin, ...); the session id,
 * phase and content are filled in for you.
 */
public final class Firewall {

  /** The environment variable with the secret that signs session ids on your own server. */
  public static final String ENV_SESSION_SECRET = "AUTESSA_SESSION_SECRET";

  private static final System.Logger LOG = System.getLogger(Firewall.class.getName());

  /** Inspect warnings already logged by this process (each is logged once), capped so it can't grow without end. */
  private static final Set<String> LOGGED_WARNINGS = ConcurrentHashMap.newKeySet();

  private static final int MAX_LOGGED_WARNINGS = 1000;

  private static final ObjectMapper JSON = Json.newMapper();

  private final AutessaClient client;
  private final String policyName;
  private final FirewallSessions sessions;

  /** A firewall on {@code client}. It signs session ids itself when {@code AUTESSA_SESSION_SECRET} is set. */
  public Firewall(AutessaClient client) {
    this(client, System.getenv(ENV_SESSION_SECRET), null);
  }

  /**
   * A firewall with its session settings.
   *
   * @param sessionSecret signs session ids on this server; {@code null} or blank lets Autessa start them
   * @param sessionEnvironment {@code PRODUCTION} or {@code SANDBOX} for the sessions Autessa starts, or {@code null}
   */
  public Firewall(AutessaClient client, String sessionSecret, String sessionEnvironment) {
    this(client, sessionSecret, sessionEnvironment, Clock.systemUTC());
  }

  Firewall(AutessaClient client, String sessionSecret, String sessionEnvironment, Clock clock) {
    this.client = Objects.requireNonNull(client, "client").forFeature("firewall");
    this.policyName = null;
    this.sessions = new FirewallSessions(
        this.client,
        sessionSecret == null || sessionSecret.isBlank() ? null : SessionSecret.parse(sessionSecret),
        sessionEnvironment,
        clock);
  }

  private Firewall(Firewall other, String policyName) {
    this.client = other.client;
    this.sessions = other.sessions;
    this.policyName = policyName;
  }

  /** A firewall using {@code AUTESSA_API_KEY}, and {@code AUTESSA_SESSION_SECRET} when it is set. */
  public static Firewall fromEnv() {
    return new Firewall(AutessaClient.fromEnv());
  }

  /** The same firewall, using this policy whenever a request does not name one. */
  public Firewall withPolicy(String policyName) {
    return new Firewall(this, policyName);
  }

  /** The signed session ids of your conversations. Every check uses them; you rarely need this. */
  public FirewallSessions sessions() {
    return sessions;
  }

  // ---------------------------------------------------------------- checks

  /**
   * Inspects one event. Fills in the default policy when the request has none. The latency profile (which
   * layers run) is a policy setting; the response says which one ran ({@code profile}, {@code timingsMs}).
   *
   * <p>When the response carries {@code warnings} (a check the policy turns on can't work with what you sent,
   * for example per-person checks with no {@code subjectId}), each distinct warning is logged once per process
   * at WARNING through {@link System.Logger}; see {@link #warnings}.
   *
   * @throws AutessaException when the step couldn't be checked. Treat it as a stop unless {@link #failModeApplies}
   *     says your own fail setting may decide. Code {@code BAD_RESPONSE} means the answer wasn't a verdict
   */
  public InspectResult inspect(InspectRequest request) {
    Objects.requireNonNull(request, "request");
    InspectRequest r = client.convert(client.json().valueToTree(request), InspectRequest.class);
    if (r.getPolicyName() == null && policyName != null) {
      r.setPolicyName(policyName);
    }
    InspectResult result;
    try {
      result = inSession(r.getSessionId(), r.getSubjectId(),
          id -> client.post("/clients/aaf/inspect", r.sessionId(id), InspectResult.class));
    } catch (AutessaException e) {
      throw "INVALID_RESPONSE".equals(e.getCode()) ? badResponse("The firewall's response could not be read") : e;
    }
    if (result == null) {
      throw badResponse("The firewall's response was empty");
    }
    if (result.getErrors() != null && !result.getErrors().isEmpty()) {
      throw badResponse("The firewall's response carried errors");
    }
    if (result.getAction() == null || result.getAction().isBlank()) {
      throw badResponse("The firewall's response had no action");
    }
    result.checkedAt(r.getPhase());
    logWarnings(result);
    return result;
  }

  /** Calls with the conversation's signed session id. An expired one is replaced once. */
  private <T> T inSession(String conversationId, String subjectId, Function<String, T> call) {
    String id = sessions.get(conversationId, subjectId);
    try {
      return call.apply(id);
    } catch (AutessaException e) {
      if (!"SESSION_EXPIRED".equals(e.getCode()) || FirewallSessions.isSigned(conversationId)) {
        throw e;
      }
    }
    return call.apply(sessions.renew(conversationId, subjectId, id));
  }

  /** An answer that can't be trusted. It never counts as allowed, whatever the fail setting is. */
  static AutessaException badResponse(String what) {
    return new AutessaException(200, "BAD_RESPONSE",
        what + ", so it can't be trusted. Check the base URL (AUTESSA_BASE_URL) and any proxy in between.",
        null, null, null);
  }

  private static void logWarnings(InspectResponse r) {
    for (String w : warnings(r)) {
      if (w != null && !w.isBlank() && LOGGED_WARNINGS.size() < MAX_LOGGED_WARNINGS && LOGGED_WARNINGS.add(w)) {
        LOG.log(System.Logger.Level.WARNING, "Autessa firewall: {0}", w);
      }
    }
  }

  /** Checks what the user said or typed, before your model sees it (USER_INPUT). */
  public InspectResult checkInput(String sessionId, String text) {
    return checkInput(sessionId, text, null);
  }

  /** Like {@link #checkInput(String, String)}, with optional request fields. */
  public InspectResult checkInput(String sessionId, String text, InspectRequest options) {
    return inspect(request(sessionId, "USER_INPUT", options).text(text));
  }

  /** Checks your model's reply, before the user sees it (FINAL_RESPONSE). */
  public InspectResult checkOutput(String sessionId, String text) {
    return checkOutput(sessionId, text, null);
  }

  /** Like {@link #checkOutput(String, String)}, with optional request fields. */
  public InspectResult checkOutput(String sessionId, String text, InspectRequest options) {
    return inspect(request(sessionId, "FINAL_RESPONSE", options).text(text));
  }

  /** Checks a tool call your model wants to make, before it runs (TOOL_CALL). */
  public InspectResult checkToolCall(String sessionId, String toolName, Map<String, Object> args) {
    return checkToolCall(sessionId, toolName, args, null);
  }

  /** Like {@link #checkToolCall(String, String, Map)}, with optional request fields. */
  public InspectResult checkToolCall(String sessionId, String toolName, Map<String, Object> args, InspectRequest options) {
    return inspect(request(sessionId, "TOOL_CALL", options).toolName(toolName).args(args == null ? Map.of() : args));
  }

  /** Checks what a tool returned, before your model sees it (TOOL_RESULT). */
  public InspectResult checkToolResult(String sessionId, String toolName, Object result) {
    return checkToolResult(sessionId, toolName, result, null);
  }

  /** Like {@link #checkToolResult(String, String, Object)}, with optional request fields. */
  public InspectResult checkToolResult(String sessionId, String toolName, Object result, InspectRequest options) {
    return inspect(request(sessionId, "TOOL_RESULT", options).toolName(toolName).result(result));
  }

  /**
   * Checks the tools your agent can call, before it uses them (TOOL_DEFINITIONS). Findings have a
   * {@code kind}: {@code TOOL_POISONING}, {@code DEFINITION_CHANGED} (the definition differs from the one
   * first seen for that server and name), {@code HIDDEN_INSTRUCTIONS} or {@code EXCESSIVE_PERMISSION}. Use
   * {@link #withheldToolNames} for the tools to hide.
   */
  public InspectResult checkToolDefinitions(String sessionId, List<ToolDefinitionDto> tools) {
    return checkToolDefinitions(sessionId, tools, null);
  }

  /** Like {@link #checkToolDefinitions(String, List)}, with optional request fields. */
  public InspectResult checkToolDefinitions(String sessionId, List<ToolDefinitionDto> tools, InspectRequest options) {
    return inspect(request(sessionId, "TOOL_DEFINITIONS", options).tools(tools));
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
    InspectRequest r = request(sessionId, "VOICE", options).audioB64(Base64.getEncoder().encodeToString(audio));
    if (r.getAudioFormat() == null) {
      r.setAudioFormat("pcm16_16k");
    }
    return inspect(r);
  }

  /** A copy of {@code options} (or an empty request) with the conversation id and phase set. */
  private InspectRequest request(String sessionId, String phase, InspectRequest options) {
    InspectRequest r = options == null
        ? new InspectRequest()
        : client.convert(client.json().valueToTree(options), InspectRequest.class);
    return r.sessionId(sessionId).phase(phase);
  }

  /** Shorthand for one tool definition. */
  public static ToolDefinitionDto toolDefinition(
      String server, String name, String description, Map<String, Object> inputSchema) {
    return new ToolDefinitionDto().server(server).name(name).description(description).inputSchema(inputSchema);
  }

  // ---------------------------------------------------------------- decision helpers

  /**
   * What to do with the step {@code r} is about. It follows the server's {@code instructions}, so your code never has
   * to compare actions. An instruction or action this version doesn't know stops the step, as a BLOCK does. In
   * monitor mode everything proceeds.
   *
   * @param phase the step's phase ({@code TOOL_CALL}, ...); {@code null} means the one an {@link InspectResult} knows
   * @param canWaitFor what you can wait for before checking the step again. A hold you can't wait for is a BLOCK
   */
  public static Decision decide(InspectResponse r, String phase, Decision.Wait... canWaitFor) {
    Objects.requireNonNull(r, "r");
    Set<Decision.Wait> waits = EnumSet.noneOf(Decision.Wait.class);
    waits.addAll(List.of(canWaitFor));
    String checked = phase != null ? phase : r instanceof InspectResult ir ? ir.checkedPhase() : null;
    return Decisions.decide(JSON.valueToTree(r), checked, waits);
  }

  /**
   * True when the step must not go ahead as it is: the message isn't sent on, the tool doesn't run, its result or the
   * reply is replaced, or some tools are withheld. {@link #decide} says what to do instead. False in monitor mode and
   * for {@code null}. An action this version doesn't know stops.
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
   * couldn't be reached, timed out, was overloaded, or failed. False when the check must count as a stop whatever
   * that setting says: a refused session id, an answer that isn't a verdict, a key or request problem, or an account
   * out of credit.
   */
  public static boolean failModeApplies(Throwable e) {
    if (!(e instanceof AutessaException a)) {
      return e instanceof TimeoutException;
    }
    String code = a.getCode() == null ? "" : a.getCode();
    if (code.equals("SESSION_RATE_LIMITED")) {
      return true;
    }
    if (code.startsWith("SESSION_") || code.equals("BAD_RESPONSE")) {
      return false;
    }
    return a instanceof ApiConnectionException || a instanceof AutessaTimeoutException
        || a.getStatus() == 408 || a.getStatus() == 429 || a.getStatus() >= 500;
  }

  /**
   * False in monitor mode: the action is only what the policy would do, so nothing should be
   * stopped, withheld or challenged. Every helper below already checks this.
   */
  public static boolean isEnforced(InspectResponse r) {
    return r != null && !Boolean.FALSE.equals(r.getEnforced());
  }

  /**
   * The policy's reply to show the end user instead of a blocked one ({@code safeReply}), or {@code
   * null} when the policy sent none. It is only advice: in monitor mode nothing should be replaced.
   */
  public static String safeReplyOf(InspectResponse r) {
    String reply = r == null ? null : r.getSafeReply();
    return reply == null || reply.isBlank() ? null : reply;
  }

  /**
   * The reply to show the end user instead of a blocked one: the policy's {@code safeReply} when it
   * sent one, otherwise {@code fallback}.
   */
  public static String safeReplyOf(InspectResponse r, String fallback) {
    String reply = safeReplyOf(r);
    return reply == null ? fallback : reply;
  }

  /**
   * The text with personal data masked ({@code redactedText}), when the policy masked it; otherwise
   * {@code null}. In monitor mode it is reported only; do not substitute it for the original.
   */
  public static String redactedText(InspectResponse r) {
    String text = r == null ? null : r.getRedactedText();
    return text == null || text.isEmpty() ? null : text;
  }

  /**
   * TOOL_DEFINITIONS: the names of the tools to withhold from the agent. Empty in monitor mode. Follows the server's
   * instructions and its {@code withheldTools} list (entries are {@code server/name} or {@code name}); without
   * either, the findings that name a tool. When the definitions are stopped and nothing names a tool, every tool is
   * withheld.
   *
   * @param tools the definitions you checked, or an empty list
   */
  public static Set<String> withheldToolNames(InspectResponse r, List<ToolDefinitionDto> tools) {
    Set<String> named = new LinkedHashSet<>();
    if (r == null) {
      return named;
    }
    List<ToolDefinitionDto> defs = tools == null ? List.of() : tools;
    Decision d = decide(r, "TOOL_DEFINITIONS");
    for (String entry : d.withheldTools()) {
      boolean found = false;
      for (ToolDefinitionDto t : defs) {
        if (entry.equals(t.getName()) || entry.equals(qualified(t.getServer(), t.getName()))) {
          named.add(t.getName());
          found = true;
        }
      }
      if (!found) {
        named.add(entry.substring(entry.lastIndexOf('/') + 1));
      }
    }
    if (d.proceed() || !named.isEmpty()) {
      return named;
    }
    Set<String> all = new LinkedHashSet<>();
    defs.forEach(t -> all.add(t.getName()));
    if (r.getFindings() != null) {
      for (var f : r.getFindings()) {
        String name = f.getToolName() != null ? f.getToolName() : all.contains(f.getDetail()) ? f.getDetail() : null;
        if (name != null && stopsTool(f.getAction())) {
          named.add(name);
        }
      }
    }
    return named.isEmpty() ? all : named;
  }

  /**
   * TOOL_DEFINITIONS: true when this one tool, on {@code server}, should be withheld. Always false in monitor mode.
   * The same rules as {@link #withheldToolNames}.
   */
  public static boolean shouldWithhold(InspectResponse r, String server, String toolName) {
    if (r == null || toolName == null) {
      return false;
    }
    Decision d = decide(r, "TOOL_DEFINITIONS");
    if (!d.withheldTools().isEmpty()) {
      return d.withheldTools().contains(qualified(server, toolName)) || d.withheldTools().contains(toolName);
    }
    if (d.proceed()) {
      return false;
    }
    boolean anyNamed = false;
    if (r.getFindings() != null) {
      for (var f : r.getFindings()) {
        if (f.getToolName() == null || !stopsTool(f.getAction())) {
          continue;
        }
        anyNamed = true;
        if (qualified(f.getServer(), f.getToolName()).equals(qualified(server, toolName))) {
          return true;
        }
      }
    }
    return !anyNamed;
  }

  /** One tool's own outcome in a finding: anything but ALLOW and FLAG withholds it. */
  private static boolean stopsTool(String action) {
    return !"ALLOW".equals(action) && !"FLAG".equals(action);
  }

  private static String qualified(String server, String name) {
    return server == null || server.isEmpty() ? name : server + "/" + name;
  }

  /**
   * The inspect response's {@code warnings}: plain sentences saying a check the policy turns on can't work with
   * what this request sent (for example per-person checks with no {@code subjectId}). For your logs; the
   * decision is unaffected. Empty when the server sent none (older servers never do).
   */
  public static List<String> warnings(InspectResponse r) {
    return r == null || r.getWarnings() == null ? List.of() : r.getWarnings();
  }

  /** True when the step must not go ahead and there is nothing to wait for. */
  public static boolean blocked(InspectResponse r) {
    return stops(r) && waitsFor(r) == null;
  }

  /** True when the person must pass a challenge first ({@link InspectResponse#getChallenge()}). */
  public static boolean needsChallenge(InspectResponse r) {
    return waitsFor(r) == Decision.Wait.VERIFY;
  }

  /** True when an admin must approve before you continue. */
  public static boolean needsApproval(InspectResponse r) {
    return waitsFor(r) == Decision.Wait.APPROVE;
  }

  private static Decision.Wait waitsFor(InspectResponse r) {
    Decision.Hold hold = r == null ? null : decide(r, null, Decision.Wait.values()).hold();
    return hold == null ? null : hold.kind();
  }

  // ---------------------------------------------------------------- voice

  /** Scores how likely audio is synthetic (a cloned voice). Send {@code audioB64} or {@code fileUrl}. */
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

  /** Step-up checks: word of the day, passphrase or TOTP code. */
  public Challenges challenge() {
    return new Challenges();
  }

  /**
   * Completes a challenge the firewall asked for: sends the person's answer to the verify endpoint and says
   * whether it passed. Use it for a {@code CHALLENGE} verdict at any phase: on the user's message
   * (USER_INPUT) or on a tool call (TOOL_CALL).
   *
   * <pre>{@code
   * InspectResult verdict = firewall.checkToolCall("support-chat-42", "refund", args, options);
   * if (Firewall.needsChallenge(verdict)) {
   *   String answer = askInYourOwnMaskedField(verdict.getChallenge().getPrompt());  // never through the model
   *   if (firewall.handleChallenge(verdict, answer).passed()) {
   *     verdict = firewall.checkToolCall("support-chat-42", "refund", args, options);  // the original request, again
   *   }
   * }
   * Decision d = verdict.decide();
   * String toolResult = d.proceed() ? refund(args) : d.toolResult();
   * }</pre>
   *
   * <p><b>Keep the answer out of the model's history.</b> Collect it in your own input (a masked field), not as a
   * chat message, and don't add it to the conversation, a prompt, a tool's arguments or a log. This method sends
   * it only to the verify endpoint and never logs it or puts it in an exception message. The model should see
   * only that the person was verified or not.
   *
   * <p><b>After a pass, always run the check again</b> with the same conversation id, and do what the new verdict
   * says. A pass verifies the person; it doesn't by itself allow the step. {@code FAILED} means try again ({@code
   * getAttemptsLeft()}); {@code LOCKED} means verification is paused for this conversation; {@code PENDING} means a
   * push approval hasn't been answered yet.
   *
   * @param verdict the inspect response with action {@code CHALLENGE}; its {@code challenge.challengeId} is used
   * @param answer what the person typed (or the transcript of what they said)
   * @throws IllegalArgumentException when the verdict carries no challenge
   */
  public ChallengeResult handleChallenge(InspectResponse verdict, String answer) {
    String challengeId =
        verdict == null || verdict.getChallenge() == null ? null : verdict.getChallenge().getChallengeId();
    if (challengeId == null || challengeId.isBlank()) {
      throw new IllegalArgumentException("The verdict has no challenge to answer (action "
          + (verdict == null ? null : verdict.getAction()) + ")");
    }
    return handleChallenge(challengeId, answer);
  }

  /**
   * Like {@link #handleChallenge(InspectResponse, String)}, for a challenge id you kept from the verdict or from
   * {@link Challenges#start}. The same rule applies: the answer never goes to the model.
   */
  public ChallengeResult handleChallenge(String challengeId, String answer) {
    Objects.requireNonNull(challengeId, "challengeId");
    Objects.requireNonNull(answer, "answer");
    return client.post(
        "/clients/aaf/challenge/verify",
        new FirewallChallengeVerifyRequest().challengeId(challengeId).answer(answer),
        ChallengeResult.class);
  }

  /** TOTP authenticator enrollment for a subject. */
  public Totp totp() {
    return new Totp();
  }

  /** The current word of the day. */
  public FirewallWordOfDayResponse wordOfDay(String agentId) {
    return client.execute(
        ApiRequest.get("/clients/aaf/word-of-day").query("agentId", agentId).build(), FirewallWordOfDayResponse.class);
  }

  // ---------------------------------------------------------------- reporting

  /** Recent firewall events, newest first. {@code since} is an ISO-8601 time; both are optional. */
  public List<FirewallEvent> events(String since, Integer limit) {
    FirewallEventsResponse r =
        client.execute(
            ApiRequest.get("/clients/aaf/events").query("since", since).query("limit", limit).build(),
            FirewallEventsResponse.class);
    return r.getEvents() == null ? List.of() : r.getEvents();
  }

  /** How many sensitive records a subject has been shown against the limits. */
  public FirewallDisclosuresResponse disclosures(String subjectId, String policyName) {
    return client.execute(
        ApiRequest.get("/clients/aaf/disclosures/" + enc(subjectId)).query("policyName", policyName).build(),
        FirewallDisclosuresResponse.class);
  }

  /** Dashboard totals and series. Every argument is optional. */
  public FirewallDashboardResponse dashboard(String from, String to, String source, String policyName, String apiKeyId) {
    return client.execute(
        ApiRequest.get("/clients/aaf/dashboard")
            .query("from", from)
            .query("to", to)
            .query("source", source)
            .query("policyName", policyName)
            .query("apiKeyId", apiKeyId)
            .build(),
        FirewallDashboardResponse.class);
  }

  /**
   * The tool definitions the firewall has pinned (read-only; company admins approve changed
   * definitions in the app).
   *
   * @param status {@code PINNED}, {@code CHANGED}, or {@code null} for all
   * @param limit at most this many, or {@code null}
   */
  public List<ToolPinDto> listToolPins(String status, Integer limit) {
    ToolPinListResponse r =
        client.execute(
            ApiRequest.get("/clients/aaf/tool-pins").query("status", status).query("limit", limit).build(),
            ToolPinListResponse.class);
    return r == null || r.getPins() == null ? List.of() : r.getPins();
  }

  /** Starts an attack simulation. See the evals module for a higher-level {@code simulate}. */
  public String startSimulation(SimulationRequest request) {
    return client.post("/clients/aaf/simulations", request, SimulationStartResponse.class).getSimulationId();
  }

  public SimulationResponse getSimulation(String simulationId) {
    return client.get("/clients/aaf/simulations/" + enc(simulationId), SimulationResponse.class);
  }

  private static String enc(String s) {
    return URLEncoder.encode(Objects.requireNonNull(s, "id"), StandardCharsets.UTF_8).replace("+", "%20");
  }

  /** Step-up challenge calls. */
  public final class Challenges {
    private Challenges() {}

    public FirewallChallengeStartResponse start(FirewallChallengeStartRequest request) {
      FirewallChallengeStartRequest r =
          client.convert(client.json().valueToTree(request), FirewallChallengeStartRequest.class);
      return inSession(r.getSessionId(), r.getSubjectId(),
          id -> client.post("/clients/aaf/challenge/start", r.sessionId(id), FirewallChallengeStartResponse.class));
    }

    /** Starts a challenge with the policy's default methods. */
    public FirewallChallengeStartResponse start(String sessionId, String subjectId) {
      return start(new FirewallChallengeStartRequest().sessionId(sessionId).subjectId(subjectId).policyName(policyName));
    }

    public FirewallChallengeVerifyResponse verify(FirewallChallengeVerifyRequest request) {
      return client.post("/clients/aaf/challenge/verify", request, FirewallChallengeVerifyResponse.class);
    }

    /** Checks the person's answer. Status is PASSED, FAILED, LOCKED or PENDING. */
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
      return client.get("/clients/aaf/totp/" + enc(subjectId), FirewallTotpStatusResponse.class);
    }

    public FirewallTotpRemoveResponse remove(String subjectId) {
      return client.execute(
          ApiRequest.delete("/clients/aaf/totp/" + enc(subjectId)).build(), FirewallTotpRemoveResponse.class);
    }
  }
}
