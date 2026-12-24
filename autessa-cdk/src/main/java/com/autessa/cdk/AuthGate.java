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
 * Verify before use: before an agent runs a tool, the person proves who they are, whatever the firewall's mode.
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
 *         .freshnessMinutes(15));
 * }</pre>
 */
public final class AuthGate {

  private static final List<String> METHODS = List.of("WORD_OF_DAY", "PASSPHRASE", "TOTP", "PUSH_APPROVE", "APP_RECORD");
  private static final Pattern FIELD_NAME = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{0,63}$");
  private static final int MAX_FIELDS = 4;
  private static final int MAX_FRESHNESS_MINUTES = 1440;

  private record Field(String name, String prompt, Integer minDigits, Integer maxDigits) {}

  private final List<String> methods;
  private final List<Field> fields = new ArrayList<>();
  private String passphraseId;
  private Integer freshnessMinutes;
  private Tool verifier;

  /** The {@code APP_RECORD} verifier tool, or {@code null}. */
  Tool verifier() {
    return verifier;
  }
  private String subjectArg;

  private AuthGate(List<String> methods) {
    this.methods = methods;
  }

  /** Asks the company's own verification methods. */
  public static AuthGate companyMethods() {
    return new AuthGate(null);
  }

  /** Asks each of these in turn: {@code WORD_OF_DAY}, {@code PASSPHRASE}, {@code TOTP}, {@code PUSH_APPROVE}. */
  public static AuthGate methods(String... methods) {
    return new AuthGate(List.of(methods));
  }

  /** A caller who isn't a member keys in {@link #field}s, and this tool checks them against the app's own records. */
  public static AuthGate appRecord(Tool verifier) {
    AuthGate g = new AuthGate(List.of("APP_RECORD"));
    g.verifier = Objects.requireNonNull(verifier, "verifier");
    return g;
  }

  /** Which company passphrase {@code PASSPHRASE} asks for. */
  public AuthGate passphraseId(String id) {
    this.passphraseId = id;
    return this;
  }

  /** A verification older than this is asked again. 1 to 1440. */
  public AuthGate freshnessMinutes(int minutes) {
    this.freshnessMinutes = minutes;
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

  /** Refuses what the server would, before anything is sent. */
  void check(String tool) {
    String start = "Tool " + tool + ": ";
    List<String> asked = methods == null ? List.of() : methods;
    for (String m : asked) {
      if (!METHODS.contains(m)) {
        throw new IllegalArgumentException(start + "auth gate method '" + m + "' is not one of " + String.join(", ", METHODS));
      }
    }
    if (methods != null && methods.isEmpty()) {
      throw new IllegalArgumentException(start + "the auth gate lists no methods. Use companyMethods() for the company's own.");
    }
    if (asked.contains("PASSPHRASE") && passphraseId == null) {
      throw new IllegalArgumentException(start + "the auth gate needs passphraseId with PASSPHRASE");
    }
    if (freshnessMinutes != null && (freshnessMinutes < 1 || freshnessMinutes > MAX_FRESHNESS_MINUTES)) {
      throw new IllegalArgumentException(start + "freshnessMinutes must be 1 to " + MAX_FRESHNESS_MINUTES);
    }
    if (!asked.contains("APP_RECORD")) {
      if (subjectArg != null) {
        throw new IllegalArgumentException(start + "subjectArg works with APP_RECORD");
      }
      return;
    }
    if (fields.isEmpty()) {
      throw new IllegalArgumentException(start + "the auth gate needs field(...) with APP_RECORD: what the caller keys in");
    }
    if (fields.size() > MAX_FIELDS) {
      throw new IllegalArgumentException(start + "the auth gate can ask for at most " + MAX_FIELDS + " things");
    }
    for (Field f : fields) {
      if (f.name() == null || !FIELD_NAME.matcher(f.name()).matches() || f.prompt() == null || f.prompt().isBlank()) {
        throw new IllegalArgumentException(start + "each field needs a name (letters, digits, _) and a prompt");
      }
      int min = f.minDigits() == null ? 1 : f.minDigits();
      int max = f.maxDigits() == null ? 32 : f.maxDigits();
      if (min < 1 || max > 32 || min > max) {
        throw new IllegalArgumentException(start + "field '" + f.name() + "' takes between 1 and 32 digits");
      }
    }
  }

  ObjectNode toManifest(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("enabled", true);
    if (methods != null) {
      ArrayNode list = n.putArray("methods");
      methods.forEach(list::add);
    }
    if (passphraseId != null) {
      n.put("passphraseId", passphraseId);
    }
    if (freshnessMinutes != null) {
      n.put("freshnessMinutes", freshnessMinutes);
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
