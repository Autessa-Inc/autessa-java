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
package com.autessa.spring.boot;

import com.autessa.core.Keys;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Turns a missing key into a short startup report that names {@code autessa.api-key}. */
public class MissingApiKeyFailureAnalyzer extends AbstractFailureAnalyzer<MissingApiKeyException> {

  static final String DESCRIPTION = "The Autessa starter needs an API key, and autessa.api-key is not set.";

  static final String ACTION =
      "Set autessa.api-key in your application properties (for example autessa.api-key=${AUTESSA_API_KEY}),"
          + " or set the AUTESSA_API_KEY environment variable. Developer keys (from Get a free API key) cover the"
          + " firewall, SecurePass, evals, synthetic data, agent tools, RAG and agents, and phone when a company admin"
          + " made the key: get one at " + Keys.DEVELOPER_KEY_URL + ".";

  @Override
  protected FailureAnalysis analyze(Throwable rootFailure, MissingApiKeyException cause) {
    return new FailureAnalysis(DESCRIPTION, ACTION, cause);
  }
}
