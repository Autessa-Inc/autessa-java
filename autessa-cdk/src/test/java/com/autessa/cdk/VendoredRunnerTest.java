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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The vendored local runner matches the provenance in vendored.json (no JavaScript runs here). */
class VendoredRunnerTest {

  private static final String DIR = "/com/autessa/cdk/harness/";

  @Test
  void everyVendoredFileMatchesItsRecordedHash() throws Exception {
    JsonNode provenance;
    try (InputStream in = getClass().getResourceAsStream(DIR + "vendored.json")) {
      assertNotNull(in, "vendored.json is missing");
      provenance = new ObjectMapper().readTree(in);
    }
    assertTrue(provenance.path("commit").asText().matches("[0-9a-f]{40}"), "a full commit id");
    assertEquals("https://github.com/Autessa-Inc/autessa-js", provenance.path("source").asText());
    assertEquals(2, provenance.path("files").size());
    for (Map.Entry<String, JsonNode> f : provenance.path("files").properties()) {
      try (InputStream in = getClass().getResourceAsStream(DIR + f.getKey())) {
        assertNotNull(in, f.getKey() + " is missing");
        // Hashed with LF line ends, as autessa-js's vendor script records it: a Windows checkout (CRLF) matches too.
        byte[] lf = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).replace("\r\n", "\n")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(lf));
        assertEquals(f.getValue().path("sha256").asText(), sha,
            f.getKey() + " changed: re-vendored? Update vendored.json with the autessa-js commit and the new sha256.");
      }
    }
    assertNotNull(getClass().getResource(DIR + "THIRD-PARTY-NOTICES.txt"));
  }
}
