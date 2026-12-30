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
 * What a result that waits belongs to: one call, in one conversation, by one person.
 *
 * @param conversationId your conversation id
 * @param subjectId the person in it, or {@code null}
 * @param firewallId the external agent, or {@code null}
 * @param toolServer the server the tool is on, as you name it in every check, or {@code null}
 * @param toolName the tool
 * @param args the arguments the tool ran with
 */
public record WaitingCall(
    String conversationId, String subjectId, String firewallId, String toolServer, String toolName, Object args) {}
