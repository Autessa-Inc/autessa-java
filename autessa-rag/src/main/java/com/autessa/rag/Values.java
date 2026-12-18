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

import com.autessa.generated.model.ColumnValue;
import com.autessa.generated.model.ColumnValue.ColumnTypeEnum;
import com.autessa.generated.model.WhereCondition;
import com.autessa.generated.model.WhereCondition.OperatorEnum;
import com.autessa.generated.model.WhereGroup;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Short helpers for table values and filters. */
public final class Values {

  private Values() {}

  public static ColumnValue text(String value) {
    return new ColumnValue().columnType(ColumnTypeEnum.SHORT_TEXT).textValue(value);
  }

  public static ColumnValue longText(String value) {
    return new ColumnValue().columnType(ColumnTypeEnum.LONG_TEXT).textValue(value);
  }

  public static ColumnValue integer(int value) {
    return new ColumnValue().columnType(ColumnTypeEnum.INTEGER).integerValue(value);
  }

  public static ColumnValue decimal(double value) {
    return new ColumnValue().columnType(ColumnTypeEnum.FLOAT).floatValue(BigDecimal.valueOf(value));
  }

  public static ColumnValue bool(boolean value) {
    return new ColumnValue().columnType(ColumnTypeEnum.BOOLEAN).booleanValue(value);
  }

  public static ColumnValue select(String value) {
    return new ColumnValue().columnType(ColumnTypeEnum.SINGLE_SELECT).textValue(value);
  }

  public static ColumnValue multiSelect(String... values) {
    return new ColumnValue()
        .columnType(ColumnTypeEnum.MULTI_SELECT)
        .multiSelectValue(new LinkedHashSet<>(Arrays.asList(values)));
  }

  /** An ISO-8601 date-time. */
  public static ColumnValue dateTime(String iso) {
    return new ColumnValue().columnType(ColumnTypeEnum.DATETIME).textValue(iso);
  }

  /** {@code column = value}. */
  public static WhereCondition eq(String column, Object value) {
    return where(column, OperatorEnum.EQUALS, value);
  }

  /** Case-insensitive "contains". */
  public static WhereCondition contains(String column, String value) {
    return where(column, OperatorEnum.ICONTAINS, value);
  }

  public static WhereCondition where(String column, OperatorEnum op, Object value) {
    return new WhereCondition().columnName(column).operator(op).value(value);
  }

  /** All conditions must match. */
  public static WhereGroup all(WhereCondition... conditions) {
    return group(WhereGroup.LogicalOperatorEnum.AND, conditions);
  }

  /** Any condition may match. */
  public static WhereGroup any(WhereCondition... conditions) {
    return group(WhereGroup.LogicalOperatorEnum.OR, conditions);
  }

  private static WhereGroup group(WhereGroup.LogicalOperatorEnum op, WhereCondition... conditions) {
    return new WhereGroup().logicalOperator(op).conditions(new java.util.ArrayList<>(List.of(conditions)));
  }

  /** The text of a row's text columns, one per line. */
  public static String rowText(Map<String, ColumnValue> row) {
    return row == null
        ? ""
        : row.values().stream()
            .filter(v -> v != null && v.getTextValue() != null && !v.getTextValue().isEmpty())
            .map(ColumnValue::getTextValue)
            .collect(Collectors.joining("\n"));
  }

  /** One column's text, or an empty string when the row has none. */
  public static String rowText(Map<String, ColumnValue> row, String column) {
    ColumnValue v = row == null ? null : row.get(column);
    return v == null || v.getTextValue() == null ? "" : v.getTextValue();
  }

  /** The plain Java value of a column value (text, number, boolean or set). */
  public static Object plain(ColumnValue v) {
    if (v == null) {
      return null;
    }
    if (v.getTextValue() != null) {
      return v.getTextValue();
    }
    if (v.getIntegerValue() != null) {
      return v.getIntegerValue();
    }
    if (v.getFloatValue() != null) {
      return v.getFloatValue().doubleValue();
    }
    if (v.getBooleanValue() != null) {
      return v.getBooleanValue();
    }
    if (v.getMultiSelectValue() != null) {
      return List.copyOf(v.getMultiSelectValue());
    }
    if (v.getFilePath() != null) {
      return v.getFilePath();
    }
    return v.getVariableValue();
  }
}
