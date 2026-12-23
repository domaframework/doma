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

import java.util.Map;
import org.seasar.doma.DomaIllegalArgumentException;
import org.seasar.doma.DomaNullPointerException;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.Sql;
import org.seasar.doma.jdbc.SqlLogType;

/**
 * A builder that builds an SQL INSERT statement from a map.
 *
 * <p>This is not thread safe.
 *
 * <h2>Java</h2>
 *
 * <pre>
 * MapInsertBuilder builder = MapInsertBuilder.newInstance(config, "Emp");
 * builder.execute(new LinkedHashMap&lt;String, Object&gt;(){{
 *   put("name", "SMITH");
 *   put("salary", 1000)
 * }});
 * </pre>
 *
 * <h2>built SQL</h2>
 *
 * <pre>
 * insert into Emp
 * (name, salary)
 * values('SMITH', 1000)
 * </pre>
 *
 * <h2>Security</h2>
 *
 * <p>The table name and the map keys are embedded in the SQL as they are, without quotation or
 * escaping, and the SQL is then parsed as an SQL template. Do not pass untrusted values, such as
 * map keys taken from an HTTP request, as the table name or the map keys. Validate them against a
 * list of the names that the application allows.
 *
 * <p>This builder rejects a table name or a map key that contains a single quotation {@code '}, a
 * semicolon {@code ;}, two hyphens {@code --} or a slash followed by an asterisk {@code /*}. This
 * check keeps the names from adding SQL template directives, but it does not reject every database
 * specific syntax, such as the MySQL comment character {@code #}.
 *
 * @author bakenezumi
 */
public class MapInsertBuilder {

  private final InsertBuilder builder;

  private final String tableName;

  private MapInsertBuilder(Config config, String tableName) {
    this.builder = InsertBuilder.newInstance(config);
    builder.callerClassName(getClass().getName());
    this.tableName = tableName;
  }

  /**
   * Creates a new instance.
   *
   * @param config the configuration
   * @param tableName the table name. It is embedded in the SQL as it is, so it must not be an
   *     untrusted value.
   * @return a builder
   * @throws DomaNullPointerException if {@code config} or {@code tableName} is {@code null}
   * @throws DomaIllegalArgumentException if {@code tableName} contains {@code '}, {@code ;}, {@code
   *     --} or {@code /*}
   */
  public static MapInsertBuilder newInstance(Config config, String tableName) {
    if (config == null) {
      throw new DomaNullPointerException("config");
    }
    if (tableName == null) {
      throw new DomaNullPointerException("tableName");
    }
    IdentifierValidator.validateTableName(tableName);
    return new MapInsertBuilder(config, tableName);
  }

  /**
   * Executes an SQL INSERT statement.
   *
   * @param parameter the map whose keys are the column names and whose values are the column
   *     values. The keys are embedded in the SQL as they are, so they must not be untrusted values.
   * @return the affected rows count
   * @throws DomaNullPointerException if {@code parameter} is {@code null}
   * @throws DomaIllegalArgumentException if {@code parameter} is empty, or if a key is {@code null}
   *     or contains {@code '}, {@code ;}, {@code --} or {@code /*}
   */
  public int execute(Map<String, Object> parameter) {
    if (parameter == null) {
      throw new DomaNullPointerException("parameter");
    }
    if (parameter.size() < 1) {
      throw new DomaIllegalArgumentException("parameter", "parameter.size() < 1");
    }
    IdentifierValidator.validateColumnNames("parameter", parameter.keySet());
    builder
        .sql("insert into ")
        .sql(tableName)
        .sql(" (")
        .sql(String.join(", ", parameter.keySet()))
        .sql(")");
    builder.sql("values (");
    parameter.forEach(
        (key, value) -> {
          if (value == null) {
            builder.sql("NULL").sql(", ");
          } else {
            @SuppressWarnings("unchecked")
            final Class<Object> clazz = (Class<Object>) value.getClass();
            builder.param(clazz, value).sql(", ");
          }
        });
    builder.removeLast().sql(")");
    return builder.execute();
  }

  public void queryTimeout(int queryTimeout) {
    builder.queryTimeout(queryTimeout);
  }

  public void sqlLogType(SqlLogType sqlLogType) {
    builder.sqlLogType(sqlLogType);
  }

  public void callerClassName(String className) {
    builder.callerClassName(className);
  }

  public void callerMethodName(String methodName) {
    if (methodName == null) {
      throw new DomaNullPointerException("methodName");
    }
    builder.callerMethodName(methodName);
  }

  public Sql<?> getSql() {
    return builder.getSql();
  }
}
