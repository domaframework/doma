/*
 * Copyright Doma Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.seasar.doma.jdbc.builder;

import org.seasar.doma.DomaIllegalArgumentException;

/**
 * Validates the table names and the column names that the map based builders embed in SQL.
 *
 * <p>The builders concatenate these names into the SQL text, and the SQL text is then parsed as an
 * SQL template. This class rejects the characters and sequences that the embedded variable
 * directive also rejects, so that a name cannot add a directive, end the statement, or comment out
 * the rest of the statement.
 *
 * <p>The validation does not make a name safe for every database. For example, it does not reject
 * the MySQL comment character {@code #}, which is valid in an SQL Server temporary table name.
 * Callers must not pass untrusted names.
 */
final class IdentifierValidator {

  private IdentifierValidator() {}

  /**
   * Validates a table name.
   *
   * @param tableName the table name
   * @throws DomaIllegalArgumentException if the table name contains a character or a sequence that
   *     is not allowed
   */
  static void validateTableName(String tableName) {
    validate("tableName", "table name", tableName);
  }

  /**
   * Validates column names.
   *
   * @param parameterName the parameter name used in the exception message
   * @param columnNames the column names
   * @throws DomaIllegalArgumentException if a column name is {@code null} or contains a character
   *     or a sequence that is not allowed
   */
  static void validateColumnNames(String parameterName, Iterable<String> columnNames) {
    for (String columnName : columnNames) {
      if (columnName == null) {
        throw new DomaIllegalArgumentException(
            parameterName, "The map must not contain a null key.");
      }
      validate(parameterName, "column name", columnName);
    }
  }

  private static void validate(String parameterName, String kind, String identifier) {
    // Do not include the identifier in the messages: it may come from an untrusted source.
    if (identifier.indexOf('\'') > -1) {
      throw new DomaIllegalArgumentException(
          parameterName, "The " + kind + " must not contain the single quotation(').");
    }
    if (identifier.indexOf(';') > -1) {
      throw new DomaIllegalArgumentException(
          parameterName, "The " + kind + " must not contain the semicolon(;).");
    }
    if (identifier.contains("--")) {
      throw new DomaIllegalArgumentException(
          parameterName, "The " + kind + " must not contain the two hyphens(--).");
    }
    if (identifier.contains("/*")) {
      throw new DomaIllegalArgumentException(
          parameterName,
          "The " + kind + " must not contain the slash followed by an asterisk(/*).");
    }
  }
}
