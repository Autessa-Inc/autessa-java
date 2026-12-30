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

package com.autessa.core;

import java.util.List;

/**
 * Which key works for which part of the API. When a call fails with 401 or 403, the error's hint
 * names the feature, the key that works for it, and where to get or set that key. Every Autessa SDK
 * uses the same table, so the advice reads the same in each language.
 */
public final class Keys {

  private Keys() {}

  /** The kinds of key Autessa issues. */
  public enum KeyKind {
    /** From Get a free API key. */
    DEVELOPER,
    /** From Settings > API keys, with per-resource permissions. */
    API,
    /** From Settings > Deploy keys, for the Autessa CDK. */
    DEPLOY
  }

  /** Why a key problem happened: no key was given, or the key was refused for this call. */
  public enum Reason {
    /** No key was given. */
    MISSING,
    /** The key was refused for this call: it is wrong, expired, or can't use this feature. */
    REACH
  }

  /**
   * One row of the table: an API path prefix and what a key needs to reach it.
   *
   * @param prefix the path prefix, for example {@code /clients/aaf/}
   * @param feature the feature, as the docs name it
   * @param action what the failed call was trying to do, completing "This key can't ..."
   * @param key the kind of key that works
   * @param need where to get that key and what it needs
   * @param setIn where to put the key
   */
  public record KeyRequirement(String prefix, String feature, String action, KeyKind key, String need, String setIn) {}

  /** Where the developer key comes from. */
  public static final String DEVELOPER_KEY_URL = "https://builder.autessa.com/get-api-key";

  private static final String DEVELOPER_COVERS =
      "Developer keys (from Get a free API key) cover the firewall, SecurePass, evals, synthetic data, agent tools"
          + " (messaging, approvals, MCP tools), RAG (tables and Drive) and agents. Made by a company admin, they also"
          + " cover phone and running agents on Autessa's models";
  private static final String DEVELOPER_NEED =
      DEVELOPER_COVERS + ". Get one at " + DEVELOPER_KEY_URL
          + ", or create a key in Settings > API keys that is allowed to use this feature";
  private static final String SET_API_KEY = "Set it as AUTESSA_API_KEY, or pass apiKey(...) to the client builder.";
  private static final String SET_DEPLOY_KEY =
      "Set it in the environment variable the stage's deployKeyEnv names (or AUTESSA_DEPLOY_KEY).";

  private static KeyRequirement developer(String prefix, String feature, String action) {
    return new KeyRequirement(prefix, feature, action, KeyKind.DEVELOPER, DEVELOPER_NEED, SET_API_KEY);
  }

  /** A row for items people share (tables, Drives, agents): the developer key reaches the ones its owner can open. */
  private static KeyRequirement shared(String prefix, String feature, String action, String item, String items) {
    String need = "Use a developer key from " + DEVELOPER_KEY_URL + ". It acts as you, so it reaches only the " + items
        + " you can open: ask whoever owns this " + item + " to share it with you, or ask a company admin. Older free"
        + " keys don't reach " + items + ", so create a new one";
    return new KeyRequirement(prefix, feature, action, KeyKind.DEVELOPER, need, SET_API_KEY);
  }

  /** A row for an admin-only permission: the developer key has it when a company admin created the key. */
  private static KeyRequirement admin(
      String prefix, String feature, String action, String permission, String setIn, String extra) {
    String need = "Use a developer key from " + DEVELOPER_KEY_URL + " made by a company admin (you are one in the"
        + " company you get when you sign up). Otherwise ask a company admin to create the key, or to give it the "
        + permission + " permission in Settings > API keys" + extra;
    return new KeyRequirement(prefix, feature, action, KeyKind.DEVELOPER, need, setIn);
  }

  /** The table. The longest matching prefix wins. */
  public static final List<KeyRequirement> KEY_REQUIREMENTS = List.of(
      developer("/clients/aaf/", "Firewall", "use the firewall"),
      developer("/clients/call-redaction/", "SecurePass (redact)", "redact calls"),
      developer("/clients/evaluations/", "Evals", "run evals"),
      developer("/clients/synthetic-data/", "Synthetic data (synth)", "generate synthetic data"),
      developer("/clients/agent-tools/", "Agent tools (messaging, approvals, MCP tools)", "run agent tools"),
      shared("/clients/autessadb/", "RAG (tables)", "search or read this table", "table", "tables"),
      shared("/clients/autessadb-drive/", "RAG (Drive)", "read this Drive", "Drive", "Drives"),
      shared("/clients/agents/", "Agents", "talk to this agent", "agent", "agents"),
      admin(
          "/clients/agents/model-turn",
          "Autessa CDK (chat and dev on Autessa's models)",
          "run agents on Autessa's models",
          "\"Run agents locally\"",
          "Set an API key as AUTESSA_API_KEY, or a deploy key as AUTESSA_DEPLOY_KEY.",
          ". A deploy key with \"Run agents locally\" also works"),
      admin("/clients/phone/", "Phone", "manage phone numbers", "Phone numbers", SET_API_KEY, ""),
      new KeyRequirement(
          "/clients/webinars/",
          "Webinars",
          "manage webinars",
          KeyKind.DEVELOPER,
          "Use a developer key from " + DEVELOPER_KEY_URL + ", or a key from Settings > API keys with Webinars turned"
              + " on. It acts as you, so you need the Webinars permission in the company: a company admin gives it on"
              + " the Team page. Free keys made before Webinars was added don't have it, so create a new one",
          SET_API_KEY),
      new KeyRequirement(
          "/clients/cards/",
          "Agent Cards",
          "pay with Agent Cards",
          KeyKind.API,
          "Agent Cards needs an API key a company admin creates in Settings > API keys with \"Pay with Agent Cards\""
              + " turned on, and a card bound to that key in Agent Cards",
          SET_API_KEY),
      new KeyRequirement(
          "/clients/deploy/",
          "Autessa CDK",
          "do this deploy step",
          KeyKind.DEPLOY,
          "The CDK uses deploy keys, which a company admin creates in Settings > Deploy keys. diff needs \"Preview"
              + " changes\", deploy needs \"Deploy\", chat with a stage needs \"Chat with agents from your machine\","
              + " and publish needs \"Publish to Marketplace\"",
          SET_DEPLOY_KEY));

  /** The row for a path (the longest matching prefix), or {@code null} when no row covers it. */
  public static KeyRequirement keyRequirementFor(String path) {
    if (path == null || path.isEmpty()) {
      return null;
    }
    int q = path.indexOf('?');
    String p = q >= 0 ? path.substring(0, q) : path;
    KeyRequirement best = null;
    for (KeyRequirement r : KEY_REQUIREMENTS) {
      String bare = r.prefix().endsWith("/") ? r.prefix().substring(0, r.prefix().length() - 1) : r.prefix();
      boolean hit = p.startsWith(r.prefix()) || p.equals(bare);
      if (hit && (best == null || r.prefix().length() > best.prefix().length())) {
        best = r;
      }
    }
    return best;
  }

  /** The hint for a key that was refused on {@code path}; see {@link #keyHintFor(String, Reason)}. */
  public static String keyHintFor(String path) {
    return keyHintFor(path, Reason.REACH);
  }

  /**
   * The plain-language hint for a key problem on {@code path}: which feature, which key works, and where
   * to set it. {@code null} when no row covers the path.
   */
  public static String keyHintFor(String path, Reason reason) {
    return keyHintFor(path, reason, null);
  }

  /**
   * The hint for a key problem on {@code path}, given the server's message. A 403 whose message names one item
   * ("this tool", "this Drive") means the key is the right kind but may not use that item, and says so. {@code null} when
   * the message already says what is wrong: then another key is not the answer.
   */
  public static String keyHintFor(String path, Reason reason, String serverMessage) {
    return keyHintFor(path, reason, serverMessage, 403);
  }

  /** The same for a {@code status}. With 401 the key itself was refused, so the hint isn't about one item the message names. */
  public static String keyHintFor(String path, Reason reason, String serverMessage, int status) {
    KeyRequirement r = keyRequirementFor(path);
    if (r == null) {
      return null;
    }
    if (reason == Reason.REACH && serverMessage != null) {
      if (SAYS_WHY.matcher(serverMessage).find()) {
        return null;
      }
      if (WRONG_KEY.matcher(serverMessage).find() && !SHARED.contains(r.prefix())) {
        return "The key is wrong, or it was deleted. Use the whole key" + (r.key() == KeyKind.DEPLOY ? "" : ", <keyId>:<secret>")
            + ". " + r.setIn();
      }
    }
    String item = reason == Reason.REACH && status != 401 ? deniedItem(serverMessage) : null;
    if (item != null) {
      return "This key can reach " + r.feature() + ", but isn't allowed to use this " + item
          + ". Ask whoever owns it to share it with you, or ask a company admin to give the key access in Settings >"
          + " API keys.";
    }
    String lead = reason == Reason.MISSING
        ? r.feature() + " needs a key."
        : "This key can't " + r.action() + " (" + r.feature() + ").";
    return lead + " " + r.need() + ". " + r.setIn();
  }

  /** The rows for items people share: the developer key reaches the ones its owner can open. */
  private static final java.util.Set<String> SHARED =
      java.util.Set.of("/clients/autessadb/", "/clients/autessadb-drive/", "/clients/agents/");
  /** The message names the permission that is missing, or says that the key is turned off. */
  private static final java.util.regex.Pattern SAYS_WHY =
      java.util.regex.Pattern.compile("\\b[A-Z]+(?:_[A-Z]+)+\\b|\\bdisabled\\b");
  /** The answer to a key that doesn't exist, or that isn't the whole key. */
  private static final java.util.regex.Pattern WRONG_KEY = java.util.regex.Pattern.compile(
      "\\binvalid (?:api key|or expired credential)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

  private static final java.util.regex.Pattern DENIED_ITEM = java.util.regex.Pattern.compile(
      "\\b(?:this|that) (tool|table|drive|agent|file|folder|row|app)\\b",java.util.regex.Pattern.CASE_INSENSITIVE);

  /**
   * The item a 403 names when the key may use the feature but not that one resource ({@code tool}, {@code Drive},
   * ...), or {@code null}.
   */
  public static String deniedItem(String serverMessage) {
    if (serverMessage == null) {
      return null;
    }
    java.util.regex.Matcher m = DENIED_ITEM.matcher(serverMessage);
    if (!m.find()) {
      return null;
    }
    String item = m.group(1).toLowerCase(java.util.Locale.ROOT);
    return item.equals("drive") ? "Drive" : item;
  }
}
