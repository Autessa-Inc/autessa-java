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
package com.autessa.firewall;

import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * One tool call for {@link Firewall#runTool}.
 *
 * @param name the tool
 * @param args the arguments the model sent; {@code null} for none
 * @param run runs the tool. It gets the arguments to use, which can differ from {@code args}. Never use your own copy
 */
public record ToolToRun(String name, Map<String, Object> args, Function<Map<String, Object>, Object> run) {

  public ToolToRun {
    Objects.requireNonNull(name, "name");
    Objects.requireNonNull(run, "run");
    args = args == null ? Map.of() : args;
  }
}
