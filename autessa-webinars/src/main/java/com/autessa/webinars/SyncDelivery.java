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
package com.autessa.webinars;

/**
 * One call to a destination, from its delivery log.
 *
 * @param event {@code REGISTERED}, {@code ATTENDED} or {@code TEST}
 * @param status {@code PENDING}, {@code DELIVERED}, {@code FAILED} or {@code SKIPPED} (the registrant was removed
 *     before it was sent)
 * @param personName the registrant's name ({@code null} for a test)
 * @param body webhook: the last body sent (JSON)
 */
public record SyncDelivery(
    String id,
    String destinationId,
    String event,
    String status,
    Integer attempts,
    Integer httpStatus,
    String error,
    String personName,
    String createdAt,
    String deliveredAt,
    String nextAttemptAt,
    String body) {}
