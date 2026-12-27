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

package com.autessa.core.signing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Signed API requests (opt-in): Autessa Identity wire spec v1, "Request signatures". RFC 9421 HTTP Message
 * Signatures with the {@code sig-b1} suite: ECDSA P-256/SHA-256 and ML-DSA-44 (FIPS 204, pure, empty context) over the
 * same signature base.
 *
 * <pre>
 * Signature-Input: a=&lt;params&gt;, b=&lt;params&gt;
 * Signature: a=:&lt;P-256 r||s, base64&gt;:, b=:&lt;ML-DSA-44, base64&gt;:
 * &lt;params&gt; = ("@method" "@authority" "@path" "@query" "content-digest" "autessa-session");created=&lt;s&gt;;nonce="&lt;b64url 16 bytes&gt;";keyid="&lt;label&gt;";tag="autessa-v1"
 * </pre>
 *
 * <p>The signing side of Autessa's internal identity crypto library (the same code in TypeScript, Python and Java),
 * kept byte for byte the same and checked against the same cross-language vectors (autessa-identity
 * {@code vectors/v1.json}). Keep the three Autessa libraries (JS, Python, Java) in step.
 *
 * <p>A key is the 32-byte ML-DSA-44 seed and the 32-byte P-256 private scalar. Its public key (P-256 SEC1 uncompressed,
 * then ML-DSA-44) is what the API key's owner registers. Signing needs {@code org.bouncycastle:bcprov-jdk18on} (1.87
 * or later) on the class path; it is an optional dependency of autessa-core.
 */
public final class RequestSigningKey {

  /** Read when no key is given to the client builder. */
  public static final String ENV = "AUTESSA_REQUEST_SIGNING_KEY";
  public static final String SUITE = "sig-b1";
  public static final String COMPONENTS =
      "(\"@method\" \"@authority\" \"@path\" \"@query\" \"content-digest\" \"autessa-session\")";
  public static final String TAG = "autessa-v1";
  /** The {@code Autessa-Session} value an API-key client signs. */
  public static final String API_KEY_SESSION = "apikey";

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final Pattern STD_BASE64 = Pattern.compile("[A-Za-z0-9+/]*={0,2}");
  private static final ObjectMapper JSON = new ObjectMapper();

  private final byte[] mldsaSeed;
  private final byte[] ecScalar;
  private final BcSigB1 bc;
  private final String label;

  private RequestSigningKey(byte[] mldsaSeed, byte[] ecScalar) {
    if (mldsaSeed == null || mldsaSeed.length != 32) {
      throw new IllegalArgumentException("mldsaSeed must be 32 bytes.");
    }
    if (ecScalar == null || ecScalar.length != 32) {
      throw new IllegalArgumentException("ecdsaP256 must be a 32-byte private scalar.");
    }
    this.mldsaSeed = mldsaSeed.clone();
    this.ecScalar = ecScalar.clone();
    try {
      BigInteger d = new BigInteger(1, ecScalar);
      if (d.signum() == 0 || d.compareTo(BcSigB1.order()) >= 0) {
        throw new IllegalArgumentException("ecdsaP256 is not a valid P-256 private scalar.");
      }
      this.bc = BcSigB1.fromSeeds(this.mldsaSeed, this.ecScalar);
    } catch (NoClassDefFoundError e) {
      throw new IllegalStateException(
          "Signed requests need BouncyCastle: add org.bouncycastle:bcprov-jdk18on (1.87 or later) to your"
              + " dependencies.",
          e);
    }
    this.label = SUITE + "." + hex(sha384(bc.publicKey), 8);
  }

  /** A new random key. */
  public static RequestSigningKey generate() {
    byte[] seed = new byte[32];
    RANDOM.nextBytes(seed);
    while (true) {
      byte[] scalar = new byte[32];
      RANDOM.nextBytes(scalar);
      try {
        return new RequestSigningKey(seed, scalar);
      } catch (IllegalArgumentException outOfRange) {
        // A scalar of zero or at least the curve order: draw again (about 1 in 2^32).
      }
    }
  }

  /** From the key's parts: the ML-DSA-44 seed and the P-256 private scalar (big-endian), 32 bytes each. */
  public static RequestSigningKey fromSeeds(byte[] mldsaSeed, byte[] ecdsaP256) {
    return new RequestSigningKey(mldsaSeed, ecdsaP256);
  }

  /** From the key file's JSON: {@code {"suite":"sig-b1","mldsaSeed":"<base64>","ecdsaP256":"<base64>"}}. */
  public static RequestSigningKey fromJson(String text) {
    JsonNode o;
    try {
      o = JSON.readTree(text);
    } catch (IOException e) {
      throw new IllegalArgumentException("The request signing key is not valid JSON.");
    }
    if (o == null || !o.isObject()) {
      throw new IllegalArgumentException("The request signing key must be a JSON object.");
    }
    if (!SUITE.equals(o.path("suite").asText(null))) {
      throw new IllegalArgumentException("The request signing key's suite must be \"" + SUITE + "\".");
    }
    return new RequestSigningKey(base64(o.get("mldsaSeed"), "mldsaSeed"), base64(o.get("ecdsaP256"), "ecdsaP256"));
  }

  /** The key's JSON text, or the path of a file holding it. */
  public static RequestSigningKey load(String valueOrPath) {
    String v = valueOrPath.trim();
    if (v.startsWith("{")) {
      return fromJson(v);
    }
    try {
      return fromJson(Files.readString(Path.of(v), StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new IllegalArgumentException("Could not read the request signing key file " + v + ": " + e.getMessage());
    }
  }

  private static byte[] base64(JsonNode n, String name) {
    String s = n == null || !n.isTextual() ? null : n.asText();
    if (s == null || s.length() % 4 != 0 || !STD_BASE64.matcher(s).matches()) {
      throw new IllegalArgumentException("The request signing key's \"" + name + "\" must be standard base64.");
    }
    return Base64.getDecoder().decode(s);
  }

  /** The two-part public key: P-256 SEC1 uncompressed (65 bytes), then ML-DSA-44 (1312 bytes). */
  public byte[] publicKey() {
    return bc.publicKey.clone();
  }

  /** The public key in standard base64: what you register for the API key. */
  public String publicKeyBase64() {
    return Base64.getEncoder().encodeToString(bc.publicKey);
  }

  /** {@code sig-b1.<first 8 bytes of SHA-384 over the public key, hex>}: the {@code keyid} every signature names. */
  public String label() {
    return label;
  }

  /** The key file's JSON. It holds the private key: keep it like a password. */
  public String toJson() {
    Base64.Encoder e = Base64.getEncoder();
    return "{\"suite\":\"" + SUITE + "\",\"mldsaSeed\":\"" + e.encodeToString(mldsaSeed) + "\",\"ecdsaP256\":\""
        + e.encodeToString(ecScalar) + "\"}";
  }

  /** Both halves over {@code msg}: P-256 {@code r || s} (64 bytes, never DER) and ML-DSA-44 (hedged). */
  public byte[][] signHalves(byte[] msg) {
    return new byte[][] {bc.signEcdsa(sha256(msg), RANDOM), bc.signMlDsa(msg, RANDOM)};
  }

  /**
   * The headers for one request: {@code Content-Digest}, {@code Autessa-Session}, {@code Signature-Input} and
   * {@code Signature}. {@code body} is the exact bytes sent ({@code null} = none); {@code query} has no leading
   * {@code ?} ({@code null} or empty = none). Each call uses a fresh nonce and {@code created}, so sign every attempt.
   */
  public Map<String, String> signRequest(String method, String authority, String path, String query, byte[] body) {
    byte[] nonce = new byte[16];
    RANDOM.nextBytes(nonce);
    return signRequest(method, authority, path, query, body, API_KEY_SESSION, System.currentTimeMillis() / 1000, nonce);
  }

  /** {@link #signRequest(String, String, String, String, byte[])} with a given session, time and nonce (tests). */
  public Map<String, String> signRequest(
      String method, String authority, String path, String query, byte[] body, String session, long created,
      byte[] nonce) {
    if (nonce.length != 16) {
      throw new IllegalArgumentException("nonce must be 16 bytes.");
    }
    String params =
        params(created, Base64.getUrlEncoder().withoutPadding().encodeToString(nonce), label);
    String digest = contentDigest(body == null ? new byte[0] : body);
    String base = signatureBase(method, authority, path, query == null ? "" : query, digest, session, params);
    byte[][] sig = signHalves(base.getBytes(StandardCharsets.UTF_8));
    Base64.Encoder e = Base64.getEncoder();
    Map<String, String> h = new LinkedHashMap<>();
    h.put("Content-Digest", digest);
    h.put("Autessa-Session", session);
    h.put("Signature-Input", "a=" + params + ", b=" + params);
    h.put("Signature", "a=:" + e.encodeToString(sig[0]) + ":, b=:" + e.encodeToString(sig[1]) + ":");
    return h;
  }

  /** One {@code Signature-Input} member's parameters, in the one v1 form. */
  public static String params(long created, String nonce, String keyid) {
    return COMPONENTS + ";created=" + created + ";nonce=\"" + nonce + "\";keyid=\"" + keyid + "\";tag=\"" + TAG + "\"";
  }

  /**
   * The RFC 9421 signature base: one line per component, {@code @signature-params} last, joined by LF, no trailing
   * LF. {@code @authority} is lowercased (ASCII), {@code @query} is {@code ?} plus the query ({@code ?} alone when
   * there is none), field values are trimmed of surrounding spaces and tabs.
   */
  public static String signatureBase(
      String method, String authority, String path, String query, String contentDigest, String session,
      String params) {
    for (String f : new String[] {method, authority, path, query, contentDigest, session}) {
      if (f.indexOf('\n') >= 0 || f.indexOf('\r') >= 0 || f.indexOf('\0') >= 0) {
        throw new IllegalArgumentException("A signed request part contains a line break or NUL.");
      }
    }
    return "\"@method\": " + method + "\n"
        + "\"@authority\": " + asciiLower(authority) + "\n"
        + "\"@path\": " + path + "\n"
        + "\"@query\": ?" + query + "\n"
        + "\"content-digest\": " + trimSpTab(contentDigest) + "\n"
        + "\"autessa-session\": " + trimSpTab(session) + "\n"
        + "\"@signature-params\": " + params;
  }

  /** {@code sha-256=:<base64 of SHA-256(body)>:} (RFC 9530; an empty body is the digest of zero bytes). */
  public static String contentDigest(byte[] body) {
    return "sha-256=:" + Base64.getEncoder().encodeToString(sha256(body)) + ":";
  }

  private static String asciiLower(String s) {
    StringBuilder b = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      b.append(c >= 'A' && c <= 'Z' ? (char) (c + 32) : c);
    }
    return b.toString();
  }

  private static String trimSpTab(String s) {
    int a = 0;
    int z = s.length();
    while (a < z && (s.charAt(a) == ' ' || s.charAt(a) == '\t')) a++;
    while (z > a && (s.charAt(z - 1) == ' ' || s.charAt(z - 1) == '\t')) z--;
    return s.substring(a, z);
  }

  private static byte[] sha256(byte[] b) {
    return digest("SHA-256", b);
  }

  private static byte[] sha384(byte[] b) {
    return digest("SHA-384", b);
  }

  private static byte[] digest(String alg, byte[] b) {
    try {
      return MessageDigest.getInstance(alg).digest(b);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(alg + " is not available", e);
    }
  }

  private static String hex(byte[] b, int n) {
    StringBuilder s = new StringBuilder(n * 2);
    for (int i = 0; i < n; i++) s.append(String.format("%02x", b[i]));
    return s.toString();
  }
}
