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

package com.autessa.spring.boot.firewall;

import com.autessa.firewall.VerificationOutcome;
import com.autessa.generated.model.FirewallCantVerify;

/**
 * How asking a person to verify ended, or why they can't. It never has their answer.
 *
 * <p>{@code PASSED} doesn't say that the step went ahead: the check after it decides. Don't tell anybody that somebody
 * passed and was stopped all the same, and don't log it: it could give away a person who verified under threat.
 *
 * @param sessionId the conversation
 * @param subjectId the person, or {@code null}
 * @param toolName the tool it was about, or {@code null} for a message or a reply
 * @param outcome how asking ended, or {@code null} when nobody was asked
 * @param cantVerify why they can't verify, or {@code null}
 * @param until when a locked out person can try again (an ISO time), when the server said so
 */
public record FirewallVerification(
    String sessionId,
    String subjectId,
    String toolName,
    VerificationOutcome outcome,
    FirewallCantVerify cantVerify,
    String until) {}
