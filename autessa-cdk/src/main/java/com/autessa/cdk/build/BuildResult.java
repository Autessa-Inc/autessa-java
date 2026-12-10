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

package com.autessa.cdk.build;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * What {@link ManifestBuilder#build} wrote.
 *
 * @param manifest the Manifest v2 document (variables not yet resolved)
 * @param files each file's {@code sha256:<hex>} hash and where its bytes are on disk
 * @param manifestPath {@code .autessa/manifest.json}
 * @param warnings what the project declares that the deploy API does not apply yet (left out of the manifest)
 */
public record BuildResult(ObjectNode manifest, Map<String, Path> files, Path manifestPath, List<String> warnings) {

  public BuildResult {
    files = Map.copyOf(files);
    warnings = warnings == null ? List.of() : List.copyOf(warnings);
  }

  public BuildResult(ObjectNode manifest, Map<String, Path> files, Path manifestPath) {
    this(manifest, files, manifestPath, List.of());
  }
}
