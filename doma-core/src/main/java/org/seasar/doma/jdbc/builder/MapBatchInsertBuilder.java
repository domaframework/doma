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

import java.sql.Statement;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.seasar.doma.DomaIllegalArgumentException;
import org.seasar.doma.DomaNullPointerException;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.JdbcException;
import org.seasar.doma.jdbc.Sql;
import org.seasar.doma.jdbc.SqlLogType;
import org.seasar.doma.jdbc.UniqueConstraintException;
import org.seasar.doma.message.Message;

/**
 * A builder that builds SQL INSERT statements from maps for a batch execution.
 *
 * <p>This is not thread safe.
 *
 * <h2>Java</h2>
 *
 * <pre>
 * MapBatchInsertBuilder builder = MapBatchInsertBuilder.newInstance(config, "Emp");
 * builder.batchSize(10);
 * builder.execute(new ArrayList&lt;Map&lt;String, Object&gt;&gt;() {
 *     {
 *         add(new LinkedHashMap&lt;String, Object&gt;() {
 *             {
 *                 put(&quot;name&quot;, &quot;SMITH&quot;);
 *                 put(&quot;salary&quot;, 1000);
 *             }
 *         });
 *         add(new LinkedHashMap&lt;String, Object&gt;() {
 *             {
 *                 put(&quot;name", &quot;ALLEN&quot;);
 *                 put(&quot;salary&quot;, 2000);
 *             }
 *         });
 *     }
 * });
 * </pre>
 *
 * <h2>built SQLs</h2>
 *
 * <pre>
 * insert into Emp
 * (name, salary)
 * values('SMITH', 1000)
 *
 * insert into Emp
 * (name, salary)
 * values('ALLEN', 2000)
 * </pre>
 *
 * <h2>Security</h2>
 *
 * <p>The table name and the map keys of the first map are embedded in the SQL as they are, without
 * quotation or escaping, and the SQL is then parsed as an SQL template. Do not pass untrusted
 * values, such as map keys taken from an HTTP request, as the table name or the map keys. Validate
 * them against a list of the names that the application allows.
 *
 * <p>This builder rejects a table name or a map key that contains a single quotation {@code '}, a
 * semicolon {@code ;}, two hyphens {@code --} or a slash followed by an asterisk {@code /*}. This
 * check keeps the names from adding SQL template directives, but it does not reject every database
 * specific syntax, such as the MySQL comment character {@code #}.
 *
 * @author bakenezumi
 */
public class MapBatchInsertBuilder {

  private final BatchInsertExecutor executor;

  private final String tableName;

  private MapBatchInsertBuilder(Config config, String tableName) {
    this.executor = BatchInsertExecutor.newInstance(config);
    executor.callerClassName(getClass().getName());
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
  public static MapBatchInsertBuilder newInstance(Config config, String tableName) {
    if (config == null) {
      throw new DomaNullPointerException("config");
    }
    if (tableName == null) {
      throw new DomaNullPointerException("tableName");
    }
    IdentifierValidator.validateTableName(tableName);
    return new MapBatchInsertBuilder(config, tableName);
  }

  /**
   * Executes SQL INSERT statements.
   *
   * @param parameter the maps whose keys are the column names and whose values are the column
   *     values. All maps must have the same keys. The keys are embedded in the SQL as they are, so
   *     they must not be untrusted values.
   * @return the array whose each element contains affected rows count. The array length is equal to
   *     the {@code parameter} size.
   * @throws DomaNullPointerException if {@code parameter} is {@code null}
   * @throws DomaIllegalArgumentException if a key of the first map is {@code null} or contains
   *     {@code '}, {@code ;}, {@code --} or {@code /*}
   * @throws UniqueConstraintException if an unique constraint violation occurs
   * @throws JdbcException if a JDBC related error occurs
   */
  @SuppressWarnings("unchecked")
  public int[] execute(Iterable<? extends Map<String, Object>> parameter) {
    if (parameter == null) {
      throw new DomaNullPointerException("parameter");
    }
    if (!parameter.iterator().hasNext() || parameter.iterator().next() == null) {
      throw new JdbcException(Message.DOMA2232);
    }
    if (executor.getMethodName() == null) {
      executor.callerMethodName("execute");
    }
    final Set<String> keySet = new LinkedHashSet<>(parameter.iterator().next().keySet());
    // The other maps must have the same keys, so validating the keys of the first map is enough.
    IdentifierValidator.validateColumnNames("parameter", keySet);
    final int keySetSize = keySet.size();
    return executor.execute(
        parameter,
        (map, builder) -> {
          if (keySetSize != map.size()) {
            throw new JdbcException(Message.DOMA2231);
          }
          builder
              .sql("insert into ")
              .sql(tableName)
              .sql(" (")
              .sql(String.join(", ", keySet))
              .sql(")");
          builder.sql("values (");
          keySet.forEach(
              key -> {
                if (!map.containsKey(key)) {
                  throw new JdbcException(Message.DOMA2233, key);
                }
                Object value = map.get(key);
                if (value == null) {
                  builder.param(Object.class, null).sql(", ");
                } else {
                  Class<Object> clazz = (Class<Object>) value.getClass();
                  builder.param(clazz, value).sql(", ");
                }
              });
          builder.removeLast().sql(")");
        });
  }

  /**
   * Sets the query timeout limit in seconds.
   *
   * <p>If not specified, the value of {@link Config#getQueryTimeout()} is used.
   *
   * @param queryTimeout the query timeout limit in seconds
   * @see Statement#setQueryTimeout(int)
   */
  public void queryTimeout(int queryTimeout) {
    executor.queryTimeout(queryTimeout);
  }

  /**
   * Sets the SQL log format.
   *
   * @param sqlLogType the SQL log format type
   */
  public void sqlLogType(SqlLogType sqlLogType) {
    executor.sqlLogType(sqlLogType);
  }

  /**
   * Sets the batch size.
   *
   * <p>If not specified, the value of {@link Config#getBatchSize()} is used.
   *
   * @param batchSize the batch size
   */
  public void batchSize(int batchSize) {
    executor.batchSize(batchSize);
  }

  /**
   * Sets the caller class name.
   *
   * <p>If not specified, the class name of this instance is used.
   *
   * @param className the caller class name
   * @throws DomaNullPointerException if {@code className} is {@code null}
   */
  public void callerClassName(String className) {
    executor.callerClassName(className);
  }

  /**
   * Sets the caller method name.
   *
   * <p>if not specified, {@code execute} is used.
   *
   * @param methodName the caller method name
   * @throws DomaNullPointerException if {@code methodName} is {@code null}
   */
  public void callerMethodName(String methodName) {
    if (methodName == null) {
      throw new DomaNullPointerException("methodName");
    }
    executor.callerMethodName(methodName);
  }

  /**
   * Returns the built SQL.
   *
   * @return the built SQL
   */
  public List<? extends Sql<?>> getSqls() {
    return executor.getSqls();
  }
}
