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

/** Analytics table column types. */
public enum AnalyticsType {
  STRING("LONG_TEXT"),
  LONG("INTEGER"),
  INT("INTEGER"),
  DOUBLE("FLOAT"),
  DECIMAL("FLOAT"),
  BOOLEAN("BOOLEAN"),
  DATE("DATETIME"),
  TIMESTAMP("DATETIME"),
  TIMESTAMPTZ("DATETIME"),
  STRING_LIST("LONG_TEXT"),
  JSON("LONG_TEXT"),
  /** Named fields: {@link AnalyticsTable.Shape#field}. */
  STRUCT("LONG_TEXT"),
  /** A list: {@link AnalyticsTable.Shape#elementType}. */
  ARRAY("LONG_TEXT"),
  /** Text keys to values: {@link AnalyticsTable.Shape#valueType}. */
  MAP("LONG_TEXT"),
  IP("SHORT_TEXT");

  final String columnType;

  AnalyticsType(String columnType) {
    this.columnType = columnType;
  }
}
