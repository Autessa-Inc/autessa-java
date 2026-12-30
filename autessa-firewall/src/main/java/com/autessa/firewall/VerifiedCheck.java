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

/**
 * A step after asking the person, if it had to. The decision is made from the server's last answer.
 *
 * @param verdict the server's last answer
 * @param decision what to do
 * @param verification how asking ended, or {@code null} when nobody was asked
 * @param until {@code LOCKED_OUT}: when the person can try again (an ISO time), when the server said so
 */
public record VerifiedCheck(InspectResult verdict, Decision decision, VerificationOutcome verification, String until) {}
