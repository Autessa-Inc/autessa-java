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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.autessa.cdk.build.ManifestBuilder;
import com.autessa.cdk.build.ManifestValidator;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the platform reads when it deploys: an agent's tools and a script tool's arguments. */
class DeployedShapeTest {

  @TempDir Path dir;

  @BeforeEach
  void source() throws Exception {
    Files.createDirectories(dir.resolve("tools"));
    Files.writeString(dir.resolve("tools/t.as"), "return 1;");
  }

  private JsonNode manifest(Project p) {
    JsonNode m = new ManifestBuilder(dir).build(p).manifest();
    assertTrue(ManifestValidator.problems(m).isEmpty(), ManifestValidator.problems(m).toString());
    return m;
  }

  @Test
  void agentAttachesItsToolsInTheAgentPayload() {
    Project p = Project.create("shape");
    Tool lookup = p.tool("lookup").description("Looks up an order").source("tools/t.as");
    Tool notify = p.tool("notify").description("Sends a note").source("tools/t.as");
    p.agent("helper").instructions("Help.").model("small").tools(lookup, notify);
    JsonNode a = manifest(p).at("/resources/agents/0");
    // toolRefs orders the deploy; agent.tools is what the platform attaches.
    assertEquals("lookup", a.at("/toolRefs/0").asText());
    assertEquals("notify", a.at("/toolRefs/1").asText());
    assertEquals(2, a.at("/agent/tools").size());
    assertEquals("lookup", a.at("/agent/tools/0/toolId").asText());
    assertEquals("notify", a.at("/agent/tools/1/toolId").asText());
  }

  @Test
  void agentWithNoToolsHasNoToolsList() {
    Project p = Project.create("shape");
    p.agent("helper").instructions("Help.").model("small");
    JsonNode a = manifest(p).at("/resources/agents/0");
    assertFalse(a.path("agent").has("tools"));
    assertFalse(a.has("toolRefs"));
  }

  @Test
  void scriptToolGetsArgumentsFromItsInputSchema() {
    Project p = Project.create("shape");
    p.tool("lookup").description("Looks up an order").source("tools/t.as").inputSchema(Map.of(
        "type", "object",
        "required", List.of("orderId"),
        "properties", Map.of(
            "orderId", Map.of("type", "integer", "description", "The order number"),
            "note", Map.of())));
    JsonNode t = manifest(p).at("/resources/tools/0/tool");
    assertEquals("object", t.at("/inputSchema/type").asText(), "inputSchema is kept");
    JsonNode id = t.at("/arguments/orderId");
    assertEquals("The order number", id.get("description").asText());
    assertTrue(id.get("isRequired").asBoolean());
    assertEquals("integer", id.at("/argumentSchema/type").asText());
    assertFalse(id.get("argumentSchema").has("description"), "the description is not repeated in the schema");
    JsonNode note = t.at("/arguments/note");
    assertEquals("note", note.get("description").asText(), "no description: the property name");
    assertFalse(note.get("isRequired").asBoolean());
    assertEquals("string", note.at("/argumentSchema/type").asText(), "no schema: a string");
  }

  @Test
  void toolsOwnArgumentsAreNotReplaced() {
    Project p = Project.create("shape");
    p.tool("lookup").source("tools/t.as")
        .inputSchema("{\"type\":\"object\",\"properties\":{\"q\":{\"type\":\"string\"}}}")
        .property("arguments", Map.of("query", Map.of("description", "Mine", "isRequired", true,
            "argumentSchema", Map.of("type", "string"))));
    JsonNode args = manifest(p).at("/resources/tools/0/tool/arguments");
    assertEquals("Mine", args.at("/query/description").asText());
    assertFalse(args.has("q"));
  }

  @Test
  void toolWithNoInputSchemaHasNoArguments() {
    Project p = Project.create("shape");
    p.tool("clock").source("tools/t.as");
    assertFalse(manifest(p).at("/resources/tools/0/tool").has("arguments"));
  }
}
