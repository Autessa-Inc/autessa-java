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

package com.autessa.rag;

import java.util.Map;

/**
 * One search hit, the same shape for tables and Drive.
 *
 * @param id the record id (tables) or {@code nodeId:page:line} (Drive)
 * @param score the relevance score; higher is better
 * @param text the matching text, ready to put in a prompt
 * @param source where it came from: {@code table:<tableId>} or the Drive path
 * @param metadata everything else (other column values, page and line numbers, ...)
 */
public record Hit(String id, double score, String text, String source, Map<String, Object> metadata) {}
