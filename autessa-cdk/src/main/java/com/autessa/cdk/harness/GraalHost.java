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

package com.autessa.cdk.harness;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.graalvm.polyglot.Context;
import org.graalvm.polyglot.Engine;
import org.graalvm.polyglot.EnvironmentAccess;
import org.graalvm.polyglot.HostAccess;
import org.graalvm.polyglot.PolyglotException;
import org.graalvm.polyglot.Source;
import org.graalvm.polyglot.Value;
import org.graalvm.polyglot.io.IOAccess;
import org.graalvm.polyglot.proxy.ProxyExecutable;

/** What the fake needs from Java: a sandbox per tool run, and crypto. */
public final class GraalHost {

  private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(r -> {
    Thread t = new Thread(r, "autessa-harness-timeout");
    t.setDaemon(true);
    return t;
  });
  private static final Engine ENGINE = Engine.newBuilder().option("engine.WarnInterpreterOnly", "false").build();
  private static final HostAccess SANDBOX_ACCESS =
      HostAccess.newBuilder(HostAccess.EXPLICIT).allowAccessAnnotatedBy(HostAccess.Export.class).allowListAccess(true).allowArrayAccess(true).build();

  final Map<String, Function<JsonNode, Object>> callbacks = new HashMap<>();

  /**
   * Sends one model turn to Autessa and answers {@code {status, body}} ({@link ModelTurnClient}), or null when
   * there is no key. Without it the core never sees a {@code modelTurn}, so a run on Autessa's models stops with
   * the core's own "needs a key" message.
   */
  volatile Function<JsonNode, JsonNode> modelTurns;

  /** A locked-down local sandbox for one tool run. */
  static Context sandbox(ByteArrayOutputStream sink) {
    return Context.newBuilder("js")
        .engine(ENGINE)
        .allowHostAccess(SANDBOX_ACCESS)
        .allowHostClassLookup(c -> false)
        .allowIO(IOAccess.NONE)
        .allowCreateThread(false)
        .allowNativeAccess(false)
        .allowCreateProcess(false)
        .allowEnvironmentAccess(EnvironmentAccess.NONE)
        .out(sink)
        .err(sink)
        .option("log.level", "OFF")
        .build();
  }

  @HostAccess.Export
  public String runScript(String prelude, String source, String filename, String configJson, double timeoutMs, Value bridge) {
    ObjectNode out = Harness.object();
    AtomicBoolean timedOut = new AtomicBoolean();
    AtomicBoolean finished = new AtomicBoolean();
    ScheduledFuture<?> timer = null;
    try (Context context = sandbox(new ByteArrayOutputStream())) {
      ProxyExecutable hostBridge = args -> bridge.execute(args[0].asString(), args[1].asString()).asString();
      context.eval(Source.newBuilder("js", prelude, "prelude.js").buildLiteral()).execute(hostBridge, configJson);
      timer = TIMER.schedule(() -> {
        timedOut.set(true);
        // One interrupt can miss a loop that has only just started, so it is retried until the run ends.
        for (int i = 0; i < 50 && !finished.get(); i++) {
          try {
            context.interrupt(Duration.ofMillis(200));
          } catch (Exception e) {
            // Not landed yet; try again.
          }
        }
      }, Math.max(1, (long) timeoutMs), TimeUnit.MILLISECONDS);
      context.eval(Source.newBuilder("js", source, filename).buildLiteral());
      out.put("ok", true);
    } catch (PolyglotException e) {
      out.put("ok", false);
      if (timedOut.get() && (e.isInterrupted() || e.isCancelled())) {
        out.put("timedOut", true);
      } else {
        describe(e, out);
      }
    } finally {
      finished.set(true);
      if (timer != null) {
        timer.cancel(false);
      }
    }
    return out.toString();
  }

  private static void describe(PolyglotException e, ObjectNode out) {
    String text = e.getMessage() == null ? "Error" : e.getMessage();
    int at = text.indexOf(": ");
    boolean named = at > 0 && text.substring(0, at).matches("[A-Za-z]*Error");
    out.put("name", e.isSyntaxError() ? "SyntaxError" : named ? text.substring(0, at) : "Error");
    out.put("message", named ? text.substring(at + 2) : text);
    if (e.isSyntaxError()) {
      out.put("syntax", true);
    }
  }

  @HostAccess.Export
  public String parseScript(String source) {
    try (Context context = sandbox(new ByteArrayOutputStream())) {
      context.parse(Source.newBuilder("js", source, "check.js").buildLiteral());
      return "";
    } catch (PolyglotException e) {
      return String.valueOf(e.getMessage());
    }
  }

  @HostAccess.Export
  public String hmac(String algorithm, String key, String message, String encoding) {
    String name = "Hmac" + algorithm.toUpperCase(Locale.ROOT).replace("-", "");
    try {
      Mac mac = Mac.getInstance(name);
      mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), name));
      return encode(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)), encoding);
    } catch (GeneralSecurityException e) {
      throw new IllegalArgumentException(e);
    }
  }

  @HostAccess.Export
  public String sha256(String message, String encoding) {
    try {
      return encode(MessageDigest.getInstance("SHA-256").digest(message.getBytes(StandardCharsets.UTF_8)), encoding);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  @HostAccess.Export
  public String encode(String text, String encoding) {
    return encode(text.getBytes(StandardCharsets.UTF_8), encoding);
  }

  private static String encode(byte[] bytes, String encoding) {
    return switch (encoding.toUpperCase(Locale.ROOT)) {
      case "BASE64" -> Base64.getEncoder().encodeToString(bytes);
      case "BASE64URL" -> Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
      default -> HexFormat.of().formatHex(bytes);
    };
  }

  /** Whether {@link #modelTurn} can send turns; the core is only offered {@code modelTurn} when it can. */
  @HostAccess.Export
  public boolean hasModelTurns() {
    return modelTurns != null;
  }

  /**
   * The core's {@code HostApi.modelTurn}: one model-turn request (JSON) in, {@code {status, body}} (JSON) out, with
   * status 0 when there was no response. The core turns every status into its own outcome (404: the model
   * endpoint isn't available yet).
   */
  @HostAccess.Export
  public String modelTurn(String requestJson) {
    Function<JsonNode, JsonNode> send = modelTurns;
    try {
      if (send == null) {
        return answer(0, "No key for Autessa's models.");
      }
      return Harness.JSON.writeValueAsString(send.apply(Harness.JSON.readTree(requestJson)));
    } catch (RuntimeException e) {
      return answer(0, String.valueOf(e.getMessage()));
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException(e);
    }
  }

  private static String answer(int status, String message) {
    ObjectNode out = Harness.object();
    out.put("status", status);
    out.putObject("body").putObject("error").put("message", message);
    return out.toString();
  }

  @HostAccess.Export
  public String callback(String id, String requestJson) {
    try {
      return Harness.JSON.writeValueAsString(callbacks.get(id).apply(Harness.JSON.readTree(requestJson)));
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException(e);
    }
  }
}
