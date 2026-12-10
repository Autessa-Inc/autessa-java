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

package com.autessa.cdk;

/**
 * Your project's entry point. Implement it once, and point the Maven or Gradle plugin at the class
 * (or list it in {@code META-INF/services/com.autessa.cdk.AutessaProject}).
 *
 * <pre>{@code
 * public class SupportDesk implements AutessaProject {
 *   public Project define() {
 *     Project p = Project.create("support-desk");
 *     p.table("tickets").column("subject", ColumnType.SHORT_TEXT);
 *     return p;
 *   }
 * }
 * }</pre>
 */
@FunctionalInterface
public interface AutessaProject {

  Project define();
}
