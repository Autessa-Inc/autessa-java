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
package com.autessa.cards;

import com.autessa.core.errors.AutessaException;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * One Agent Cards tool for a model, in no particular framework: its definition (a JSON Schema input)
 * and how to run it. Get them from {@link CardTools#of(AutessaCards)}.
 */
public final class CardTool {

  /**
   * Statuses where Autessa refused the input or the request's state, in plain language the model can
   * act on. They come back as text; key, permission, budget, rate-limit and server errors are thrown.
   */
  private static final Set<Integer> ANSWERABLE = Set.of(0, 400, 404, 409, 410, 422);

  private final String name;
  private final String title;
  private final String description;
  private final Map<String, Object> inputSchema;
  private final boolean readOnly;
  private final Function<Map<String, ?>, String> runner;

  CardTool(
      String name,
      String title,
      String description,
      Map<String, Object> inputSchema,
      boolean readOnly,
      Function<Map<String, ?>, String> runner) {
    this.name = name;
    this.title = title;
    this.description = description;
    this.inputSchema = inputSchema;
    this.readOnly = readOnly;
    this.runner = Objects.requireNonNull(runner, "runner");
  }

  public String name() {
    return name;
  }

  public String title() {
    return title;
  }

  public String description() {
    return description;
  }

  /** The input's JSON Schema. */
  public Map<String, Object> inputSchema() {
    return inputSchema;
  }

  /** True for tools that only read. */
  public boolean readOnly() {
    return readOnly;
  }

  /**
   * Runs the tool and returns a plain-text answer that is safe to give a model. A refused request (a
   * bad argument, a declined payment) comes back as text too.
   *
   * @param args the model's arguments, as in {@link #inputSchema()}
   * @throws AutessaException for key, permission, budget, rate-limit and server problems
   */
  public String run(Map<String, ?> args) {
    try {
      return AutessaCards.scrubCardNumbers(runner.apply(args == null ? Map.of() : args));
    } catch (AutessaException e) {
      if (!ANSWERABLE.contains(e.getStatus())) throw e;
      return refused(e.getErrorMessage());
    } catch (IllegalArgumentException e) {
      return refused(e.getMessage());
    }
  }

  private String refused(String why) {
    return "Couldn't " + title.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + title.substring(1) + ": "
        + AutessaCards.scrubCardNumbers(why);
  }

  @Override
  public String toString() {
    return "CardTool{" + name + "}";
  }
}
