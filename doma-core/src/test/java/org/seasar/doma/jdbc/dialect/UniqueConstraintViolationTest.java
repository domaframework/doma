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
package org.seasar.doma.jdbc.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import java.io.IOException;
import java.sql.SQLException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.seasar.doma.DomaNullPointerException;

/**
 * Tests how each dialect classifies a {@link SQLException} as a unique constraint violation, which
 * decides when Doma throws {@code UniqueConstraintException}.
 *
 * <p>The expected codes come from each dialect's implementation, not from vendor documentation.
 */
class UniqueConstraintViolationTest {

  private static SQLException sqlException(String sqlState, int errorCode) {
    return new SQLException("reason", sqlState, errorCode);
  }

  private static Arguments row(
      String name, Dialect dialect, String sqlState, int errorCode, boolean expected) {
    return argumentSet(
        name + " [state=" + sqlState + ", code=" + errorCode + "] -> " + expected,
        dialect,
        sqlState,
        errorCode,
        expected);
  }

  static Stream<Arguments> codes() {
    return Stream.of(
        // StandardDialect: the SQLState class (first two characters) is 23, 27, or 44
        row("Standard", new StandardDialect(), "23000", 0, true),
        row("Standard", new StandardDialect(), "23505", 0, true),
        row("Standard", new StandardDialect(), "27000", 0, true),
        row("Standard", new StandardDialect(), "44000", 0, true),
        row("Standard", new StandardDialect(), "22001", 0, false),
        row("Standard", new StandardDialect(), "24000", 0, false),
        row("Standard", new StandardDialect(), "42000", 0, false),
        row("Standard", new StandardDialect(), "2", 0, false),
        row("Standard", new StandardDialect(), "", 0, false),
        row("Standard", new StandardDialect(), null, 0, false),

        // Db2Dialect: the SQLState is exactly 23505; the error code is ignored
        row("Db2", new Db2Dialect(), "23505", -803, true),
        row("Db2", new Db2Dialect(), "23505", 0, true),
        row("Db2", new Db2Dialect(), "23502", -407, false),
        row("Db2", new Db2Dialect(), "23503", -530, false),
        row("Db2", new Db2Dialect(), "23000", 0, false),
        row("Db2", new Db2Dialect(), null, -803, false),

        // PostgresDialect: the SQLState is exactly 23505; the error code is ignored
        row("Postgres", new PostgresDialect(), "23505", 0, true),
        row("Postgres", new PostgresDialect(), "23502", 0, false),
        row("Postgres", new PostgresDialect(), "23503", 0, false),
        row("Postgres", new PostgresDialect(), "23514", 0, false),
        row("Postgres", new PostgresDialect(), "23000", 0, false),
        row("Postgres", new PostgresDialect(), null, 0, false),

        // H212126Dialect: the error code is 23001; the SQLState is ignored
        row("H212126", new H212126Dialect(), "23001", 23001, true),
        row("H212126", new H212126Dialect(), null, 23001, true),
        row("H212126", new H212126Dialect(), "23505", 23505, false),
        row("H212126", new H212126Dialect(), "23002", 23002, false),
        row("H212126", new H212126Dialect(), "23000", 23000, false),

        // H214199Dialect: the error code is 23505; the SQLState is ignored
        row("H214199", new H214199Dialect(), "23505", 23505, true),
        row("H214199", new H214199Dialect(), null, 23505, true),
        row("H214199", new H214199Dialect(), "23001", 23001, false),
        row("H214199", new H214199Dialect(), "23506", 23506, false),
        row("H214199", new H214199Dialect(), "23505", 0, false),

        // H2Dialect inherits from H214199Dialect
        row("H2", new H2Dialect(), "23505", 23505, true),
        row("H2", new H2Dialect(), "23001", 23001, false),

        // HsqldbDialect: the error code is -104; the SQLState is ignored
        row("Hsqldb", new HsqldbDialect(), "23505", -104, true),
        row("Hsqldb", new HsqldbDialect(), null, -104, true),
        row("Hsqldb", new HsqldbDialect(), "23505", 104, false),
        row("Hsqldb", new HsqldbDialect(), "23503", -177, false),
        row("Hsqldb", new HsqldbDialect(), "23505", -103, false),
        row("Hsqldb", new HsqldbDialect(), "23505", -105, false),

        // Mssql2008Dialect: the error code is 2627; the SQLState is ignored
        row("Mssql2008", new Mssql2008Dialect(), "23000", 2627, true),
        row("Mssql2008", new Mssql2008Dialect(), null, 2627, true),
        row("Mssql2008", new Mssql2008Dialect(), "23000", 2601, false),
        row("Mssql2008", new Mssql2008Dialect(), "23000", 547, false),
        row("Mssql2008", new Mssql2008Dialect(), "23000", 2626, false),
        row("Mssql2008", new Mssql2008Dialect(), "23000", 2628, false),

        // MssqlDialect inherits from Mssql2008Dialect
        row("Mssql", new MssqlDialect(), "23000", 2627, true),
        row("Mssql", new MssqlDialect(), "23000", 2601, false),

        // MysqlDialect: the error code is 1022 or 1062; the SQLState is ignored
        row("Mysql", new MysqlDialect(), "23000", 1022, true),
        row("Mysql", new MysqlDialect(), "23000", 1062, true),
        row("Mysql", new MysqlDialect(), null, 1062, true),
        row("Mysql", new MysqlDialect(), "23000", 1021, false),
        row("Mysql", new MysqlDialect(), "23000", 1023, false),
        row("Mysql", new MysqlDialect(), "23000", 1061, false),
        row("Mysql", new MysqlDialect(), "23000", 1063, false),
        row("Mysql", new MysqlDialect(), "23000", 1452, false),

        // Oracle11Dialect: the error code is 1 (ORA-00001); the SQLState is ignored
        row("Oracle11", new Oracle11Dialect(), "23000", 1, true),
        row("Oracle11", new Oracle11Dialect(), null, 1, true),
        row("Oracle11", new Oracle11Dialect(), "23000", 0, false),
        row("Oracle11", new Oracle11Dialect(), "23000", 2, false),
        row("Oracle11", new Oracle11Dialect(), "23000", 2291, false),
        row("Oracle11", new Oracle11Dialect(), "23000", -1, false),

        // OracleDialect inherits from Oracle11Dialect
        row("Oracle", new OracleDialect(), "23000", 1, true),
        row("Oracle", new OracleDialect(), "23000", 2291, false));
  }

  @ParameterizedTest
  @MethodSource("codes")
  void isUniqueConstraintViolated(
      Dialect dialect, String sqlState, int errorCode, boolean expected) {
    assertEquals(expected, dialect.isUniqueConstraintViolated(sqlException(sqlState, errorCode)));
  }

  static Stream<Arguments> sqliteMessages() {
    return Stream.of(
        argumentSet("primary key", "[SQLITE_CONSTRAINT_PRIMARYKEY] ...", true),
        argumentSet("unique", "[SQLITE_CONSTRAINT_UNIQUE] ...", true),
        argumentSet("foreign key", "[SQLITE_CONSTRAINT_FOREIGNKEY] ...", false),
        argumentSet("not null", "[SQLITE_CONSTRAINT_NOTNULL] ...", false),
        argumentSet("generic constraint", "[SQLITE_CONSTRAINT] ...", false),
        argumentSet("code not at the start", "error [SQLITE_CONSTRAINT_UNIQUE]", false),
        argumentSet("null message", null, false));
  }

  /** SqliteDialect looks at the message, not at the SQLState or the error code. */
  @ParameterizedTest
  @MethodSource("sqliteMessages")
  void isUniqueConstraintViolated_sqlite(String message, boolean expected) {
    SQLException e = new SQLException(message, "23000", 2067);
    assertEquals(expected, new SqliteDialect().isUniqueConstraintViolated(e));
  }

  static Stream<Arguments> dialects() {
    return Stream.of(
        argumentSet("Standard", new StandardDialect()),
        argumentSet("Db2", new Db2Dialect()),
        argumentSet("H212126", new H212126Dialect()),
        argumentSet("H214199", new H214199Dialect()),
        argumentSet("H2", new H2Dialect()),
        argumentSet("Hsqldb", new HsqldbDialect()),
        argumentSet("Mssql2008", new Mssql2008Dialect()),
        argumentSet("Mssql", new MssqlDialect()),
        argumentSet("Mysql", new MysqlDialect()),
        argumentSet("Oracle11", new Oracle11Dialect()),
        argumentSet("Oracle", new OracleDialect()),
        argumentSet("Postgres", new PostgresDialect()),
        argumentSet("Sqlite", new SqliteDialect()));
  }

  @ParameterizedTest
  @MethodSource("dialects")
  void isUniqueConstraintViolated_null(Dialect dialect) {
    assertThrows(DomaNullPointerException.class, () -> dialect.isUniqueConstraintViolated(null));
  }

  /**
   * The dialects read the SQLState and the error code from the last {@link SQLException} that
   * {@link SQLException#iterator()} returns. The iterator walks the cause chain of each exception
   * and then moves on to the exception that {@link SQLException#getNextException()} returns.
   */
  @Nested
  class CauseChain {

    private final MysqlDialect errorCodeDialect = new MysqlDialect();
    private final PostgresDialect sqlStateDialect = new PostgresDialect();

    @Test
    void wrappedSQLException() {
      SQLException e =
          new SQLException("outer", "HY000", 0, new SQLException("inner", "23505", 1062));
      assertTrue(errorCodeDialect.isUniqueConstraintViolated(e));
      assertTrue(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void innermostSQLExceptionWins() {
      SQLException e =
          new SQLException("outer", "23505", 1062, new SQLException("inner", "23503", 1452));
      assertFalse(errorCodeDialect.isUniqueConstraintViolated(e));
      assertFalse(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void sqlExceptionInsideNonSQLException() {
      SQLException inner = new SQLException("inner", "23505", 1062);
      SQLException e = new SQLException("outer", "HY000", 0, new RuntimeException(inner));
      assertTrue(errorCodeDialect.isUniqueConstraintViolated(e));
      assertTrue(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void nonSQLExceptionCauseFallsBackToOuter() {
      SQLException e = new SQLException("outer", "23505", 1062, new RuntimeException("cause"));
      assertTrue(errorCodeDialect.isUniqueConstraintViolated(e));
      assertTrue(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void nullCause() {
      SQLException e = new SQLException("outer", "23505", 1062, null);
      assertTrue(errorCodeDialect.isUniqueConstraintViolated(e));
      assertTrue(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void nextException() {
      SQLException e = new SQLException("first", "HY000", 0);
      e.setNextException(new SQLException("next", "23505", 1062));
      assertTrue(errorCodeDialect.isUniqueConstraintViolated(e));
      assertTrue(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void lastNextExceptionWins() {
      SQLException e = new SQLException("first", "23505", 1062);
      e.setNextException(new SQLException("next", "23503", 1452));
      assertFalse(errorCodeDialect.isUniqueConstraintViolated(e));
      assertFalse(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void nextExceptionIsReadAfterCauseChain() {
      SQLException e =
          new SQLException("first", "HY000", 0, new SQLException("cause", "23503", 1452));
      e.setNextException(new SQLException("next", "23505", 1062));
      assertTrue(errorCodeDialect.isUniqueConstraintViolated(e));
      assertTrue(sqlStateDialect.isUniqueConstraintViolated(e));
    }

    @Test
    void sqliteReadsMessageOfWrappedSQLException() {
      SQLException e =
          new SQLException(
              "outer", new RuntimeException(new SQLException("[SQLITE_CONSTRAINT_UNIQUE] ...")));
      assertTrue(new SqliteDialect().isUniqueConstraintViolated(e));
    }

    @Test
    void standardDialectReadsSQLStateOfWrappedSQLException() {
      SQLException e = new SQLException("outer", "HY000", 0, new SQLException("inner", "23000", 0));
      assertTrue(new StandardDialect().isUniqueConstraintViolated(e));
    }
  }

  @Nested
  class RootCause {

    private final StandardDialect dialect = new StandardDialect();

    @Test
    void noCause() {
      SQLException e = new SQLException("reason");
      assertSame(e, dialect.getRootCause(e));
    }

    @Test
    void nonSQLExceptionAtTheEndOfTheCauseChain() {
      IOException root = new IOException("root");
      SQLException e = new SQLException("outer", new RuntimeException(root));
      assertSame(root, dialect.getRootCause(e));
    }

    @Test
    void nextException() {
      SQLException next = new SQLException("next");
      SQLException e = new SQLException("first", new RuntimeException("cause"));
      e.setNextException(next);
      assertSame(next, dialect.getRootCause(e));
    }

    @Test
    void nullSQLException() {
      assertThrows(DomaNullPointerException.class, () -> dialect.getRootCause(null));
    }
  }
}
