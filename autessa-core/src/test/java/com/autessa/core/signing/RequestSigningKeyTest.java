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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.core.AutessaClient;
import com.autessa.core.errors.AutessaException;
import com.autessa.core.http.Multipart;
import com.autessa.core.testing.MockAutessaServer;
import com.autessa.core.testing.RecordedRequest;
import com.autessa.core.testing.Response;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.ec.CustomNamedCurves;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.signers.ECDSASigner;
import org.bouncycastle.crypto.signers.MLDSASigner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Signed API requests: the cross-language vectors (autessa-identity vectors/v1.json) and the client. */
class RequestSigningKeyTest {

  private static final String VECTORS_SHA256 = "d472ab54f8414691a61d865f635ccce48895af807fc65771c81d01716d928553";
  private static final Pattern PARAMS = Pattern.compile(";created=(\\d+);nonce=\"([^\"]*)\";keyid=\"([^\"]*)\"");
  private static final HexFormat HEX = HexFormat.of();

  private static byte[] raw() throws Exception {
    try (InputStream in = RequestSigningKeyTest.class.getResourceAsStream("/identity/vectors-v1.json")) {
      return in.readAllBytes();
    }
  }

  private static JsonNode vectors() throws Exception {
    return new ObjectMapper().readTree(raw());
  }

  private record P(long created, String nonce, String keyid) {
    String serialize() {
      return RequestSigningKey.params(created, nonce, keyid);
    }
  }

  private static P paramsOf(String member) {
    Matcher m = PARAMS.matcher(member);
    assertTrue(m.find(), member);
    return new P(Long.parseLong(m.group(1)), m.group(2), m.group(3));
  }

  private static String[] members(String header) {
    int i = header.indexOf(", b=");
    return i < 0 ? new String[] {header.substring(2), null} : new String[] {header.substring(2, i), header.substring(i + 4)};
  }

  /** {ecdsa, mldsa} validity, mldsa null when absent. */
  private static Boolean[] verifyHalves(byte[] pk, String base, String signature) throws Exception {
    String[] sig = members(signature);
    byte[] msg = base.getBytes(StandardCharsets.UTF_8);
    X9ECParameters c = CustomNamedCurves.getByName("secp256r1");
    ECDomainParameters dom = new ECDomainParameters(c.getCurve(), c.getG(), c.getN(), c.getH());
    ECDSASigner v = new ECDSASigner();
    v.init(false, new ECPublicKeyParameters(c.getCurve().decodePoint(Arrays.copyOf(pk, 65)), dom));
    byte[] a = Base64.getDecoder().decode(sig[0].substring(1, sig[0].length() - 1));
    boolean okA =
        v.verifySignature(
            MessageDigest.getInstance("SHA-256").digest(msg),
            new BigInteger(1, Arrays.copyOfRange(a, 0, 32)),
            new BigInteger(1, Arrays.copyOfRange(a, 32, 64)));
    if (sig[1] == null) {
      return new Boolean[] {okA, null};
    }
    MLDSASigner m = new MLDSASigner();
    m.init(false, new MLDSAPublicKeyParameters(MLDSAParameters.ml_dsa_44, Arrays.copyOfRange(pk, 65, pk.length)));
    m.update(msg, 0, msg.length);
    boolean okB = m.verifySignature(Base64.getDecoder().decode(sig[1].substring(1, sig[1].length() - 1)));
    return new Boolean[] {okA, okB};
  }

  private static String baseFor(JsonNode v, P p) {
    return RequestSigningKey.signatureBase(
        v.get("method").asText(), v.get("authority").asText(), v.get("path").asText(), v.get("query").asText(),
        v.get("content_digest").asText(), v.get("session").asText(), p.serialize());
  }

  // -- vectors ------------------------------------------------------------------

  @Test
  void vectorsAreTheExpectedCopy() throws Exception {
    assertEquals(VECTORS_SHA256, HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(raw())));
    assertEquals(15, vectors().get("http_signatures").size());
  }

  @Test
  void everyVectorSignatureBaseByteForByte() throws Exception {
    JsonNode v = vectors();
    List<JsonNode> all = new ArrayList<>();
    v.get("http_signatures").forEach(all::add);
    v.get("http_signature_sequences").forEach(s -> s.get("steps").forEach(all::add));
    int checked = 0;
    for (JsonNode e : all) {
      String a = members(e.get("signature_input").asText())[0];
      P p = paramsOf(a);
      if (e.get("signature_base").isNull()) {
        assertNotEquals(a, p.serialize(), "not the v1 form: we never write it");
        continue;
      }
      assertEquals(a, p.serialize());
      assertEquals(e.get("signature_base").asText(), baseFor(e, p));
      checked++;
    }
    assertTrue(checked >= 14, "checked " + checked);
  }

  @Test
  void vectorSignaturesReadAsWeWriteThem() throws Exception {
    int n = 0;
    for (JsonNode e : vectors().get("http_signatures")) {
      JsonNode ex = e.get("expect");
      if (e.get("signature_base").isNull() || !ex.get("valid").asBoolean() || !"valid".equals(ex.path("mldsa").asText())) {
        continue;
      }
      Boolean[] ok = verifyHalves(HEX.parseHex(e.get("trusted_keys").get(0).asText()), e.get("signature_base").asText(),
          e.get("signature").asText());
      assertTrue(ok[0] && ok[1], e.get("id").asText());
      n++;
    }
    assertTrue(n >= 3);
  }

  @Test
  void sigB1LabelAsTheVectors() throws Exception {
    for (JsonNode l : vectors().get("labels")) {
      if (!"sig-b1".equals(l.get("suite").asText())) continue;
      byte[] h = MessageDigest.getInstance("SHA-384").digest(HEX.parseHex(l.get("public_key").asText()));
      assertEquals(l.get("label").asText(), "sig-b1." + HEX.formatHex(Arrays.copyOf(h, 8)));
    }
  }

  @Test
  void contentDigestAsTheVectors() throws Exception {
    for (JsonNode r : vectors().get("rfp")) {
      assertEquals(r.get("content_digest").asText(), RequestSigningKey.contentDigest(HEX.parseHex(r.get("body").asText())));
    }
  }

  // -- the key --------------------------------------------------------------------

  @Test
  void signsARequestThatVerifiesWithAFreshNonce() throws Exception {
    RequestSigningKey key = RequestSigningKey.generate();
    assertEquals(65 + 1312, key.publicKey().length);
    assertTrue(key.label().matches("sig-b1\\.[0-9a-f]{16}"));
    byte[] body = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
    Map<String, String> h1 = key.signRequest("POST", "API.Autessa.com:8443", "/clients/aaf/inspect", "x=1&y=2", body);
    Map<String, String> h2 = key.signRequest("POST", "API.Autessa.com:8443", "/clients/aaf/inspect", "x=1&y=2", body);
    assertEquals("apikey", h1.get("Autessa-Session"));
    assertEquals("sha-256=:" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(body)) + ":",
        h1.get("Content-Digest"));
    String[] in = members(h1.get("Signature-Input"));
    assertEquals(in[0], in[1]);
    P p = paramsOf(in[0]);
    assertEquals(key.label(), p.keyid());
    assertTrue(p.nonce().matches("[A-Za-z0-9_-]{22}"));
    assertNotEquals(p.nonce(), paramsOf(h2.get("Signature-Input")).nonce());
    String base = RequestSigningKey.signatureBase("POST", "api.autessa.com:8443", "/clients/aaf/inspect", "x=1&y=2",
        h1.get("Content-Digest"), "apikey", p.serialize());
    assertEquals("\"@authority\": api.autessa.com:8443", base.split("\n")[1]);
    Boolean[] ok = verifyHalves(key.publicKey(), base, h1.get("Signature"));
    assertTrue(ok[0] && ok[1]);
    Boolean[] changed = verifyHalves(key.publicKey(), base.replace("/clients/aaf/inspect", "/clients/aaf/other"),
        h1.get("Signature"));
    assertFalse(changed[0]);
    assertFalse(changed[1]);
  }

  @Test
  void questionMarkAloneWithoutAQuery() throws Exception {
    RequestSigningKey key = RequestSigningKey.generate();
    Map<String, String> h = key.signRequest("GET", "api.autessa.com", "/x", null, null);
    assertEquals("sha-256=:47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU=:", h.get("Content-Digest"));
    String base = RequestSigningKey.signatureBase("GET", "api.autessa.com", "/x", "", h.get("Content-Digest"), "apikey",
        paramsOf(h.get("Signature-Input")).serialize());
    assertTrue(base.contains("\n\"@query\": ?\n"));
    assertTrue(verifyHalves(key.publicKey(), base, h.get("Signature"))[0]);
  }

  @Test
  void keyFileRoundTripAsJsonAndPath(@TempDir Path dir) throws Exception {
    RequestSigningKey key = RequestSigningKey.generate();
    String json = key.toJson();
    assertEquals("sig-b1", new ObjectMapper().readTree(json).get("suite").asText());
    assertEquals(key.publicKeyBase64(), RequestSigningKey.load(json).publicKeyBase64());
    Path f = dir.resolve("key.json");
    Files.writeString(f, json);
    assertEquals(key.label(), RequestSigningKey.load(f.toString()).label());
  }

  @Test
  void keyFromSeedsIsDeterministic() {
    byte[] seed = new byte[32];
    Arrays.fill(seed, (byte) 7);
    byte[] scalar = new byte[32];
    Arrays.fill(scalar, (byte) 1);
    RequestSigningKey a = RequestSigningKey.fromSeeds(seed, scalar);
    assertArrayEquals(a.publicKey(), RequestSigningKey.fromSeeds(seed, scalar).publicKey());
    byte[] pq = new MLDSAPrivateKeyParameters(MLDSAParameters.ml_dsa_44, seed).getPublicKeyParameters().getEncoded();
    assertArrayEquals(pq, Arrays.copyOfRange(a.publicKey(), 65, a.publicKey().length));
  }

  @Test
  void malformedKeyFileIsAClearError() {
    assertTrue(assertThrows(IllegalArgumentException.class,
        () -> RequestSigningKey.load("{\"suite\":\"sig-h1\",\"mldsaSeed\":\"\",\"ecdsaP256\":\"\"}")).getMessage().contains("suite"));
    assertTrue(assertThrows(IllegalArgumentException.class,
        () -> RequestSigningKey.load("{\"suite\":\"sig-b1\",\"mldsaSeed\":\"AAAA\",\"ecdsaP256\":\"AAAA\"}")).getMessage().contains("32"));
    assertTrue(assertThrows(IllegalArgumentException.class, () -> RequestSigningKey.load("{not json")).getMessage().contains("JSON"));
    assertTrue(assertThrows(IllegalArgumentException.class,
        () -> RequestSigningKey.load("{\"suite\":\"sig-b1\",\"mldsaSeed\":\"not base64!\",\"ecdsaP256\":\"\"}")).getMessage().contains("base64"));
  }

  // -- the client -------------------------------------------------------------------

  private static String signedBase(RecordedRequest r, String rawQuery) {
    return RequestSigningKey.signatureBase(r.method(), r.header("Host"), r.path(), rawQuery, r.header("Content-Digest"),
        r.header("Autessa-Session"), paramsOf(r.header("Signature-Input")).serialize());
  }

  @Test
  void unsetSendsNoNewHeaders() {
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/aaf/inspect", "{}");
      server.client().post("/clients/aaf/inspect", Map.of("a", 1), JsonNode.class);
      RecordedRequest r = server.last();
      for (String h : new String[] {"Signature", "Signature-Input", "Content-Digest", "Autessa-Session"}) {
        assertNull(r.header(h), h);
      }
    }
  }

  @Test
  void signsTheExactBytesAndEveryRetryAfresh() throws Exception {
    RequestSigningKey key = RequestSigningKey.generate();
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.on("POST", "/clients/aaf/inspect", Response.json(503, "{}"), Response.json(200, "{\"ok\":true}"));
      AutessaClient client = server.clientBuilder().requestSigningKey(key).build();
      client.execute(com.autessa.core.http.ApiRequest.post("/clients/aaf/inspect")
          .json(Map.of("sessionId", "s1")).query("q", "a b").build());
      List<RecordedRequest> rs = server.requests("POST", "/clients/aaf/inspect");
      assertEquals(2, rs.size());
      Set<String> nonces = new HashSet<>();
      for (RecordedRequest r : rs) {
        assertEquals(MockAutessaServer.TEST_KEY, r.header("Authorization"));
        assertEquals(RequestSigningKey.contentDigest(r.body()), r.header("Content-Digest"));
        nonces.add(paramsOf(r.header("Signature-Input")).nonce());
        Boolean[] ok = verifyHalves(key.publicKey(), signedBase(r, "q=a%20b"), r.header("Signature"));
        assertTrue(ok[0] && ok[1]);
      }
      assertEquals(2, nonces.size());
    }
  }

  @Test
  void readsTheKeyFromTheEnvironment() {
    RequestSigningKey key = RequestSigningKey.generate();
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("GET", "/clients/aaf/events", "{}");
      Map<String, String> env = Map.of(RequestSigningKey.ENV, key.toJson());
      server.clientBuilder().environment(env::get).build().get("/clients/aaf/events", JsonNode.class);
      assertEquals(key.label(), paramsOf(server.last().header("Signature-Input")).keyid());
    }
  }

  @Test
  void badKeyFailsWhenTheClientIsBuilt() {
    AutessaException e = assertThrows(AutessaException.class,
        () -> AutessaClient.builder().apiKey("k:s").environment(n -> null).requestSigningKey("{\"suite\":\"sig-b1\"}").build());
    assertEquals("INVALID_SIGNING_KEY", e.getCode());
  }

  @Test
  void multipartBodyIsSignedAsSent() throws Exception {
    RequestSigningKey key = RequestSigningKey.generate();
    try (MockAutessaServer server = MockAutessaServer.start()) {
      server.onJson("POST", "/clients/upload", "{}");
      AutessaClient client = server.clientBuilder().requestSigningKey(key).build();
      client.execute(com.autessa.core.http.ApiRequest.post("/clients/upload")
          .multipart(Multipart.create().file("file", "a.txt", "text/plain", "hello".getBytes(StandardCharsets.UTF_8)))
          .build());
      RecordedRequest r = server.last();
      assertTrue(r.header("Content-Type").startsWith("multipart/form-data; boundary="), r.header("Content-Type"));
      assertTrue(r.bodyText().contains("hello"));
      assertEquals(RequestSigningKey.contentDigest(r.body()), r.header("Content-Digest"));
      Boolean[] ok = verifyHalves(key.publicKey(), signedBase(r, ""), r.header("Signature"));
      assertTrue(ok[0] && ok[1]);
    }
  }
}
