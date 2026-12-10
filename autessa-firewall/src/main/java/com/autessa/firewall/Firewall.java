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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Autessa AI Application Firewall: checks what goes into and out of your agent.
 *
 * <pre>{@code
 * Firewall firewall = Firewall.fromEnv();
 * InspectResult verdict = firewall.checkInput("conv-1", userText);
 * if (verdict.stops()) { ... reply with Firewall.safeReplyOf(verdict, "Sorry, I can't help with that.") ... }
 * }</pre>
 *
 * <p>Check each phase of a turn: {@link #checkInput}, {@link #checkToolCall}, {@link #checkToolResult},
 * {@link #checkOutput}, {@link #checkToolDefinitions} (preview) when tools are registered, and {@link
 * #checkVoice} for caller audio. {@link #inspect} is the general call. Each {@code check*} call also takes
 * an {@link InspectRequest} with the optional fields (policy name, subject id, origin, ...); the session id,
 * phase and content are filled in for you.
 */
public final class Firewall {

  /**
   * The actions that should stop your code when the policy enforces them, at any phase. DURESS stops only at a
   * tool call or a tool result.
   */
  private static final Set<String> STOPPING = Set.of("BLOCK", "CHALLENGE", "REQUIRE_APPROVAL");

  /** The phases where an enforced DURESS stops: the tool doesn't run, or its result is withheld. */
  private static final Set<String> DURESS_STOPS_AT = Set.of("TOOL_CALL", "TOOL_RESULT");

  /**
   * What to give the model as the tool's result when a tool call or a tool result is stopped for DURESS: the
   * same answer an Autessa agent gives. It has no code and no reason, so nothing reveals the duress.
   */
  public static final String NOT_AVAILABLE = "That isn't available right now.";

  private static final System.Logger LOG = System.getLogger(Firewall.class.getName());

  /** Inspect warnings already logged by this process (each is logged once), capped so it can't grow without end. */
  private static final Set<String> LOGGED_WARNINGS = ConcurrentHashMap.newKeySet();

  private static final int MAX_LOGGED_WARNINGS = 1000;

  private final AutessaClient client;
  private final String policyName;

  public Firewall(AutessaClient client) {
    this(client, null);
  }

  private Firewall(AutessaClient client, String policyName) {
    this.client = Objects.requireNonNull(client, "client").forFeature("firewall");
    this.policyName = policyName;
  }

  /** A firewall using {@code AUTESSA_API_KEY}. */
  public static Firewall fromEnv() {
    return new Firewall(AutessaClient.fromEnv());
  }

  /** The same firewall, using this policy whenever a request does not name one. */
  public Firewall withPolicy(String policyName) {
    return new Firewall(client, policyName);
  }

  // ---------------------------------------------------------------- checks

  /**
   * Inspects one event. Fills in the default policy when the request has none. The latency profile (which
   * layers run) is a policy setting; the response says which one ran ({@code profile}, {@code timingsMs}).
   *
   * <p>When the response carries {@code warnings} (a check the policy turns on can't work with what you sent,
   * for example per-person checks with no {@code subjectId}), each distinct warning is logged once per process
   * at WARNING through {@link System.Logger}; see {@link #warnings}.
   */
  public InspectResult inspect(InspectRequest request) {
    Objects.requireNonNull(request, "request");
    if (request.getPolicyName() == null && policyName != null) {
      request.setPolicyName(policyName);
    }
    InspectResult result = client.post("/clients/aaf/inspect", request, InspectResult.class);
    if (result != null) {
      result.checkedAt(request.getPhase());
    }
    logWarnings(result);
    return result;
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
   * Preview: checks the tools your agent can call, before it uses them (TOOL_DEFINITIONS). Findings have a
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

  /** A copy of {@code options} (or an empty request) with the session id and phase set. */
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
   * True when your code should not go on, and the policy enforces it: the action is BLOCK, CHALLENGE or
   * REQUIRE_APPROVAL, or DURESS at a tool call or a tool result (don't run the tool, or withhold its result;
   * give the model {@link #NOT_AVAILABLE}). DURESS at any other phase doesn't stop: carry on normally. False
   * in monitor mode ({@code enforced: false}) and for {@code null}. The same rule as {@code stops} in the
   * Python and TypeScript SDKs.
   *
   * <p>Inside {@code if (stops())}, check {@link #isDuress} first: a DURESS stop has none of {@link #blocked},
   * {@link #needsChallenge} or {@link #needsApproval} true, and must never be shown as a block, a challenge or
   * an approval.
   *
   * <p>An {@link InspectResult} from this class's {@code check*} or {@link #inspect} calls knows its phase.
   * For a response you got another way, use {@link #stops(InspectResponse, String)}.
   */
  public static boolean stops(InspectResponse r) {
    return stops(r, null);
  }

  /**
   * Like {@link #stops(InspectResponse)}, for a response checked at {@code phase} ({@code TOOL_CALL},
   * {@code USER_INPUT}, ...; any case): an enforced DURESS stops only when the phase is {@code TOOL_CALL} or
   * {@code TOOL_RESULT}. A {@code null} phase means the one an {@link InspectResult} remembers.
   */
  public static boolean stops(InspectResponse r, String phase) {
    if (!isEnforced(r)) {
      return false;
    }
    String action = r.getAction() == null ? "ALLOW" : r.getAction();
    String checked = phase != null ? phase : r instanceof InspectResult ir ? ir.checkedPhase() : null;
    return STOPPING.contains(action)
        || ("DURESS".equals(action) && checked != null && DURESS_STOPS_AT.contains(checked.toUpperCase(Locale.ROOT)));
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
   * TOOL_DEFINITIONS: the names of the tools to withhold from the agent. Empty in monitor mode. Uses {@code
   * withheldTools} when the server sends it (entries are {@code server/name} or {@code name}; the server's
   * list is authoritative), else the findings that name a tool with a stopping outcome. When the whole verdict
   * stops and nothing names a tool, every tool is withheld.
   *
   * @param tools the definitions you checked, or an empty list
   */
  public static Set<String> withheldToolNames(InspectResponse r, List<ToolDefinitionDto> tools) {
    Set<String> named = new LinkedHashSet<>();
    if (!isEnforced(r)) {
      return named;
    }
    List<ToolDefinitionDto> defs = tools == null ? List.of() : tools;
    if (r.getWithheldTools() != null) {
      for (String entry : r.getWithheldTools()) {
        String match = null;
        for (ToolDefinitionDto t : defs) {
          String srv = t.getServer() == null ? "" : t.getServer();
          if (entry.equals(t.getName()) || entry.equals(srv + "/" + t.getName())) {
            match = t.getName();
            break;
          }
        }
        named.add(match != null ? match : entry.substring(entry.lastIndexOf('/') + 1));
      }
      return named;
    }
    if (r.getFindings() != null) {
      for (var f : r.getFindings()) {
        String name = f.getToolName();
        if (name == null && f.getDetail() != null) {
          for (ToolDefinitionDto t : defs) {
            if (f.getDetail().equals(t.getName())) {
              name = t.getName();
              break;
            }
          }
        }
        if (name != null && (f.getAction() == null || STOPPING.contains(f.getAction()))) {
          named.add(name);
        }
      }
    }
    if (named.isEmpty() && STOPPING.contains(r.getAction() == null ? "ALLOW" : r.getAction())) {
      for (ToolDefinitionDto t : defs) {
        named.add(t.getName());
      }
    }
    return named;
  }

  /**
   * TOOL_DEFINITIONS: true when this one tool, on {@code server}, should be withheld. Always false in
   * monitor mode. Reads {@code withheldTools}, else the findings for this server and tool with a stopping
   * outcome.
   */
  public static boolean shouldWithhold(InspectResponse r, String server, String toolName) {
    if (!isEnforced(r) || toolName == null) {
      return false;
    }
    String srv = server == null ? "" : server;
    if (r.getWithheldTools() != null) {
      for (String w : r.getWithheldTools()) {
        if (w.equals(srv + "/" + toolName) || (srv.isEmpty() && w.equals(toolName))) {
          return true;
        }
      }
      return false;
    }
    if (r.getFindings() != null) {
      for (var f : r.getFindings()) {
        if (toolName.equals(f.getToolName())
            && srv.equals(f.getServer() == null ? "" : f.getServer())
            && (f.getAction() == null || STOPPING.contains(f.getAction()))) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * The inspect response's {@code warnings}: plain sentences saying a check the policy turns on can't work with
   * what this request sent (for example per-person checks with no {@code subjectId}). For your logs; the
   * decision is unaffected. Empty when the server sent none (older servers never do).
   */
  public static List<String> warnings(InspectResponse r) {
    return r == null || r.getWarnings() == null ? List.of() : r.getWarnings();
  }

  /** True when the action is BLOCK and the policy enforces it (not monitor mode). */
  public static boolean blocked(InspectResponse r) {
    return isEnforced(r) && "BLOCK".equals(r.getAction());
  }

  /** True when the person must pass a challenge first ({@link InspectResponse#getChallenge()}). */
  public static boolean needsChallenge(InspectResponse r) {
    return isEnforced(r) && "CHALLENGE".equals(r.getAction());
  }

  /** True when a person must approve before you continue. */
  public static boolean needsApproval(InspectResponse r) {
    return isEnforced(r) && "REQUIRE_APPROVAL".equals(r.getAction());
  }

  /**
   * True when the duress word was used. Never reveal this to the person. At a tool call or a tool result
   * {@link #stops} is also true: don't run the tool (or withhold its result), and give the model {@link
   * #NOT_AVAILABLE}. Anywhere else, carry on normally. Your team is alerted.
   */
  public static boolean isDuress(InspectResponse r) {
    return r != null && "DURESS".equals(r.getAction());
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
   * InspectResult verdict = firewall.checkToolCall(sessionId, "refund", args);
   * if (Firewall.needsChallenge(verdict)) {
   *   String answer = askInYourOwnMaskedField(verdict.getChallenge().getPrompt());  // never through the model
   *   ChallengeResult r = firewall.handleChallenge(verdict, answer);
   *   if (Boolean.TRUE.equals(r.getDuress())) {
   *     toolResult = "That isn't available right now.";              // looks verified; the tool doesn't run
   *   } else if (r.passed()) {
   *     verdict = firewall.checkToolCall(sessionId, "refund", args);  // now run the original request again
   *   }
   * }
   * }</pre>
   *
   * <p><b>Keep the answer out of the model's history.</b> Collect it in your own input (a masked field), not as a
   * chat message, and don't add it to the conversation, a prompt, a tool's arguments or a log. This method sends
   * it only to the verify endpoint and never logs it or puts it in an exception message. The model should see
   * only that the person was verified or not.
   *
   * <p>After {@link ChallengeResult#passed()}, run the original request again with the same session id (re-check
   * the message, or retry the tool call): the firewall remembers the person is verified for the time the policy
   * sets. {@code FAILED} means try again ({@code getAttemptsLeft()}); {@code LOCKED} means verification is paused
   * for this conversation; {@code PENDING} means a push approval hasn't been answered yet.
   *
   * <p><b>Duress.</b> A duress answer comes back {@code PASSED} with {@code getDuress()} true, so the person sees a
   * normal pass. Don't run the step the challenge guarded, and don't check it again (the session now counts as
   * verified, so a rerun may come back allowed): at a tool call, give the model exactly "That isn't available
   * right now." as the tool's result, and keep refusing that step for the rest of the session. This is what an
   * Autessa agent does. Never tell the person.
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

  /** The current word of the day (and duress word, when it is on). */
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
   * Preview: the tool definitions the firewall has pinned (read-only; company admins approve changed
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
      return client.post("/clients/aaf/challenge/start", request, FirewallChallengeStartResponse.class);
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
