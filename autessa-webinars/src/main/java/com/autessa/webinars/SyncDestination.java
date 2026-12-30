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
 * Where a webinar's registrations and attendance are sent.
 *
 * @param kind {@code WEBHOOK} or {@code HUBSPOT}
 * @param urlHost webhook: the URL's host only
 * @param tokenHint HubSpot: the last 4 characters of the token
 * @param secret only in {@link Webinars#addWebhook}'s answer: the signing secret. It is never shown again, so
 *     store it then
 * @param delivered deliveries that went through
 * @param pending deliveries still to send or retry
 * @param failed deliveries that gave up
 */
public record SyncDestination(
    String id,
    String kind,
    Boolean enabled,
    String urlHost,
    String tokenHint,
    String listId,
    Boolean marketingEvent,
    String secret,
    String createdAt,
    Long delivered,
    Long pending,
    Long failed) {}
