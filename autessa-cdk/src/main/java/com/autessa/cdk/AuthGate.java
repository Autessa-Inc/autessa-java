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

package com.autessa.cdk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Verify before use: before any agent runs the tool, the person proves who they are, also when the agent's firewall is off.
 *
 * <p>With {@link #appRecord(Tool)}, a caller who isn't a member keys in the fields, the verifier tool checks them against
 * the app's own records and answers {@code {verified, subject}}, and {@code subject} fills {@link #subjectArg(String)}, so
 * the tool acts only for that person.
 *
 * <pre>{@code
 * project.tool("get-balance").source("tools/get-balance.as").authGate(
 *     AuthGate.appRecord(verifier)
 *         .field("accountDigits", "Key in your account number, then press pound.", 6, 12)
 *         .field("pin", "Now key in your six digit PIN.", 6, 6)
 *         .subjectArg("accountRef")
 *         .verifiedForMinutes(15));
 * }</pre>
 */
public final class AuthGate {

  private static final Pattern FIELD_NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");

  private record Field(String name, String prompt, Integer minDigits, Integer maxDigits) {}

  private final List<String> methods;
  private final List<Field> fields = new ArrayList<>();
  private String status = "ON";
  private String passphrase;
  private Object verifiedForMinutes;
  private Tool verifier;
  private String subjectArg;

  private AuthGate(List<String> methods) {
    this.methods = methods;
  }

  /** The {@code APP_RECORD} verifier tool, or {@code null}. */
  Tool verifier() {
    return verifier;
  }

  /**
   * Asks for one of the company's ways to verify, from Company Firewall Settings.
   */
  public static AuthGate on() {
    return new AuthGate(null);
  }

  /**
   * The person must pass all of these: {@code AUTHENTICATOR_CODE}, {@code APPROVE_ON_PHONE}, {@code WORD_OF_THE_DAY}, {@code PASSPHRASE}
   * (with {@link #passphrase}), {@code APP_RECORD} (with {@link #verifierTool} and {@link #field}).
   */
  public static AuthGate methods(String... methods) {
    return new AuthGate(List.of(methods));
  }

  /** A caller who isn't a member keys in {@link #field}s, and this tool checks them against the app's own records. */
  public static AuthGate appRecord(Tool verifier) {
    AuthGate g = new AuthGate(List.of("APP_RECORD"));
    g.verifier = Objects.requireNonNull(verifier, "verifier");
    return g;
  }

  /** {@code ON} (the default here, since you wrote a gate), {@code OFF}, or a {@link Variable#ref()}. */
  public AuthGate status(String status) {
    this.status = Objects.requireNonNull(status, "status");
    return this;
  }

  /** With {@code PASSPHRASE}: the passphrase's name in the company. Never the phrase itself. */
  public AuthGate passphrase(String name) {
    this.passphrase = name;
    return this;
  }

  /** How long verifying lasts for this tool, 1 to 1440. Leave it out for as long as Company Firewall Settings say. */
  public AuthGate verifiedForMinutes(int minutes) {
    this.verifiedForMinutes = minutes;
    return this;
  }

  /** The same, with a {@link Variable#ref()}. */
  public AuthGate verifiedForMinutes(String variable) {
    this.verifiedForMinutes = variable;
    return this;
  }

  /** With {@code APP_RECORD}: the tool that checks what the caller keys in. */
  public AuthGate verifierTool(Tool verifier) {
    this.verifier = verifier;
    return this;
  }

  /** One thing the caller keys in: the verifier's private argument and what they are asked. At most four. */
  public AuthGate field(String name, String prompt) {
    fields.add(new Field(name, prompt, null, null));
    return this;
  }

  /** One thing the caller keys in, between {@code minDigits} and {@code maxDigits} long. */
  public AuthGate field(String name, String prompt, int minDigits, int maxDigits) {
    fields.add(new Field(name, prompt, minDigits, maxDigits));
    return this;
  }

  /** The argument of this tool that the verified person's id always fills, whatever the model passes. */
  public AuthGate subjectArg(String argument) {
    this.subjectArg = argument;
    return this;
  }

  /** Refuses settings that don't go together, before anything is sent. The settings themselves are checked with the tool's others. */
  void check(String tool) {
    String start = "Tool " + tool + ": authGate";
    List<String> asked = methods == null ? List.of() : methods;
    if (methods != null && methods.isEmpty()) {
      throw new IllegalArgumentException(start + ".methods is empty. Leave it out for the usual methods.");
    }
    if (asked.contains("PASSPHRASE") && passphrase == null) {
      throw new IllegalArgumentException(start + " needs passphrase with PASSPHRASE: its name, never the phrase itself.");
    }
    if (!asked.contains("APP_RECORD")) {
      if (subjectArg != null) {
        throw new IllegalArgumentException(start + ".subjectArg works with APP_RECORD.");
      }
      return;
    }
    if (verifier == null) {
      throw new IllegalArgumentException(start + " needs verifierTool with APP_RECORD.");
    }
    if (fields.isEmpty()) {
      throw new IllegalArgumentException(start + " needs verifyFields with APP_RECORD: what the caller keys in.");
    }
    for (Field f : fields) {
      if (f.name() == null || !FIELD_NAME.matcher(f.name()).matches() || f.prompt() == null || f.prompt().isBlank()) {
        throw new IllegalArgumentException(
            "Tool " + tool + ": each authGate.verifyFields entry needs a name (letters, digits, _) and a prompt.");
      }
      int min = f.minDigits() == null ? 1 : f.minDigits();
      int max = f.maxDigits() == null ? 32 : f.maxDigits();
      if (min < 1 || max > 32 || min > max) {
        throw new IllegalArgumentException(start + ".verifyFields \"" + f.name() + "\" takes between 1 and 32 digits.");
      }
    }
  }

  ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("status", status);
    if (methods != null) {
      ArrayNode list = n.putArray("methods");
      methods.forEach(list::add);
    }
    if (passphrase != null) {
      n.put("passphrase", passphrase);
    }
    if (verifiedForMinutes != null) {
      n.set("verifiedForMinutes", m.valueToTree(verifiedForMinutes));
    }
    if (verifier != null) {
      n.put("verifierToolId", verifier.logicalId());
    }
    if (!fields.isEmpty()) {
      ArrayNode list = n.putArray("verifyFields");
      for (Field f : fields) {
        ObjectNode o = list.addObject().put("name", f.name()).put("prompt", f.prompt());
        if (f.minDigits() != null) {
          o.put("minDigits", f.minDigits());
        }
        if (f.maxDigits() != null) {
          o.put("maxDigits", f.maxDigits());
        }
      }
    }
    if (subjectArg != null) {
      n.put("subjectArg", subjectArg);
    }
    return n;
  }
}
