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

package com.autessa.cdk.deploy;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Where a deploy or rollback comes from, shown on the tenant's Deployments page. Sent as {@code
 * X-Autessa-Deploy-Source}, and for a GitHub run with {@code X-Autessa-Deploy-Context} ({@code {repo, ref,
 * sha, actor, runUrl}}).
 */
public enum DeploySource {
  /** A person on the command line, or a build tool (Maven, Gradle). */
  CLI,
  /** A GitHub Actions run. */
  GITHUB_ACTION,
  /** A program calling the libraries directly. */
  API;

  public static final String SOURCE_HEADER = "X-Autessa-Deploy-Source";
  public static final String CONTEXT_HEADER = "X-Autessa-Deploy-Context";

  /** The context header is left out when longer than this. */
  static final int MAX_CONTEXT_LENGTH = 2048;

  private static final ObjectMapper JSON = new ObjectMapper();

  /**
   * The headers for a deploy or rollback.
   *
   * @param source the caller's own source, or {@code null} for {@code GITHUB_ACTION} when {@code
   *     GITHUB_ACTIONS=true} in the environment, else {@code CLI}
   * @param env where environment variables come from
   */
  public static Map<String, String> headers(DeploySource source, Function<String, String> env) {
    boolean inAction = "true".equals(env.apply("GITHUB_ACTIONS"));
    DeploySource s = source != null ? source : inAction ? GITHUB_ACTION : CLI;
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put(SOURCE_HEADER, s.name());
    if (s == GITHUB_ACTION && inAction) {
      String repo = blankToNull(env.apply("GITHUB_REPOSITORY"));
      String server = env.apply("GITHUB_SERVER_URL");
      server = (server == null ? "https://github.com" : server).replaceAll("/+$", "");
      Map<String, String> context = new LinkedHashMap<>();
      putIfSet(context, "repo", repo);
      putIfSet(context, "ref", env.apply("GITHUB_REF"));
      putIfSet(context, "sha", env.apply("GITHUB_SHA"));
      putIfSet(context, "actor", env.apply("GITHUB_ACTOR"));
      String runId = blankToNull(env.apply("GITHUB_RUN_ID"));
      if (repo != null && runId != null && server.startsWith("https://")) {
        context.put("runUrl", server + "/" + repo + "/actions/runs/" + runId);
      }
      if (!context.isEmpty()) {
        try {
          String json = JSON.writeValueAsString(context);
          if (json.length() <= MAX_CONTEXT_LENGTH) {
            headers.put(CONTEXT_HEADER, json);
          }
        } catch (JsonProcessingException e) {
          // Plain strings always serialize.
        }
      }
    }
    return headers;
  }

  private static void putIfSet(Map<String, String> m, String key, String value) {
    String v = blankToNull(value);
    if (v != null) {
      m.put(key, v);
    }
  }

  private static String blankToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }
}
