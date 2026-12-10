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

package com.autessa.agents;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A file uploaded for an agent, ready to send with a message.
 *
 * @param inputType {@code FILE}, {@code IMAGE} or {@code AUDIO}
 * @param s3Uri where Autessa stored it
 * @param mimeType its type
 */
public record UploadedFile(String inputType, String s3Uri, String mimeType) {

  ObjectNode toInput(ObjectMapper m) {
    ObjectNode n = m.createObjectNode();
    n.put("inputType", inputType);
    n.put("s3Uri", s3Uri);
    if (!"AUDIO".equals(inputType)) {
      n.put("mimeType", mimeType);
    }
    return n;
  }
}
