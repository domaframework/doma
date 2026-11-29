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
package org.seasar.doma.jdbc.tx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.seasar.doma.DomaNullPointerException;
import org.seasar.doma.internal.jdbc.mock.MockDataSource;
import org.seasar.doma.jdbc.JdbcException;
import org.seasar.doma.message.Message;

/** Tests how {@link LocalTransaction} behaves when the JDBC driver throws a SQLException. */
class LocalTransactionFailureTest {

  private final SQLException exception = new SQLException("injected");

  private final FailingConnection connection = new FailingConnection();

  private final LocalTransactionDataSource dataSource =
      new LocalTransactionDataSource(new MockDataSource(connection));

  private final RecordingJdbcLogger jdbcLogger = new RecordingJdbcLogger();

  private final LocalTransaction transaction = dataSource.getLocalTransaction(jdbcLogger);

  private void beginAndUseConnection(TransactionIsolationLevel isolationLevel) {
    transaction.begin(isolationLevel);
    dataSource.getConnection();
  }

  private void assertEnded() {
    assertFalse(transaction.isActive());
    assertTrue(connection.closed);
  }

  // begin

  @Test
  void begin_getTransactionIsolationFails() {
    connection.getTransactionIsolationFailure = exception;
    transaction.begin(TransactionIsolationLevel.SERIALIZABLE);

    JdbcException e = assertThrows(JdbcException.class, dataSource::getConnection);

    assertEquals(Message.DOMA2056, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.closed);
    assertTrue(connection.autoCommit);
  }

  @Test
  void begin_setTransactionIsolationFails() {
    connection.restoreTransactionIsolationFailure = exception;
    // count the first call as done, so that the call made by begin fails
    connection.setTransactionIsolationCount = 1;
    transaction.begin(TransactionIsolationLevel.SERIALIZABLE);

    JdbcException e = assertThrows(JdbcException.class, dataSource::getConnection);

    assertEquals(Message.DOMA2055, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.closed);
    assertEquals(Connection.TRANSACTION_READ_COMMITTED, connection.isolationLevel);
  }

  @Test
  void begin_getAutoCommitFails() {
    connection.getAutoCommitFailure = exception;
    transaction.begin();

    JdbcException e = assertThrows(JdbcException.class, dataSource::getConnection);

    assertEquals(Message.DOMA2084, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.closed);
  }

  @Test
  void begin_setAutoCommitFails() {
    FailingConnection connection =
        new FailingConnection() {
          @Override
          public void setAutoCommit(boolean autoCommit) throws SQLException {
            throw exception;
          }
        };
    LocalTransactionDataSource dataSource =
        new LocalTransactionDataSource(new MockDataSource(connection));
    LocalTransaction transaction = dataSource.getLocalTransaction(jdbcLogger);
    transaction.begin();

    JdbcException e = assertThrows(JdbcException.class, dataSource::getConnection);

    assertEquals(Message.DOMA2041, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.closed);
  }

  @Test
  void begin_connectionFailureLeavesTransactionThatCanBeRolledBack() {
    connection.getAutoCommitFailure = exception;
    transaction.begin();
    assertThrows(JdbcException.class, dataSource::getConnection);
    assertTrue(transaction.isActive());

    transaction.rollback();

    assertFalse(transaction.isActive());
    assertEquals(List.of("begun", "ended"), jdbcLogger.events);
  }

  @Test
  void begin_sameIsolationLevelIsNotChangedNorRestored() {
    beginAndUseConnection(TransactionIsolationLevel.READ_COMMITTED);
    transaction.commit();

    assertEquals(0, connection.setTransactionIsolationCount);
    assertEquals(Connection.TRANSACTION_READ_COMMITTED, connection.isolationLevel);
  }

  @Test
  void begin_autoCommitDisabledInAdvanceIsNotEnabled() {
    connection.autoCommit = false;
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    transaction.commit();

    assertFalse(connection.autoCommit);
    assertTrue(connection.committed);
    assertTrue(connection.closed);
  }

  @Test
  void begin_alreadyBegunRollsBackTheCurrentTransaction() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);

    assertThrows(TransactionAlreadyBegunException.class, transaction::begin);

    assertTrue(connection.rolledback);
    assertEnded();
  }

  // commit

  @Test
  void commit_fails() {
    connection.commitFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.SERIALIZABLE);

    JdbcException e = assertThrows(JdbcException.class, transaction::commit);

    assertEquals(Message.DOMA2043, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertFalse(connection.committed);
    assertTrue(connection.rolledback);
    assertEnded();
    assertTrue(connection.autoCommit);
    assertEquals(Connection.TRANSACTION_READ_COMMITTED, connection.isolationLevel);
    assertEquals(List.of("begun", "rolledback", "ended"), jdbcLogger.events);
  }

  @Test
  void commit_failsAndRollbackFails() {
    SQLException rollbackException = new SQLException("rollback");
    connection.commitFailure = exception;
    connection.rollbackFailure = rollbackException;
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);

    JdbcException e = assertThrows(JdbcException.class, transaction::commit);

    assertSame(exception, e.getCause());
    assertEnded();
    assertEquals(List.of("begun", "rollbackFailure", "ended"), jdbcLogger.events);
    assertEquals(List.of(rollbackException), jdbcLogger.exceptions);
  }

  // rollback

  @Test
  void rollback_failsWithoutThrowing() {
    connection.rollbackFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.SERIALIZABLE);

    transaction.rollback();

    assertFalse(connection.rolledback);
    assertEnded();
    assertTrue(connection.autoCommit);
    assertEquals(Connection.TRANSACTION_READ_COMMITTED, connection.isolationLevel);
    assertEquals(List.of("begun", "rollbackFailure", "ended"), jdbcLogger.events);
    assertEquals(List.of(exception), jdbcLogger.exceptions);
  }

  // savepoints

  @Test
  void setSavepoint_fails() {
    connection.setSavepointFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);

    JdbcException e = assertThrows(JdbcException.class, () -> transaction.setSavepoint("sp"));

    assertEquals(Message.DOMA2051, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.rolledback);
    assertEnded();
  }

  @Test
  void setSavepoint_alreadyExistsRollsBack() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    transaction.setSavepoint("sp");

    assertThrows(SavepointAlreadyExistsException.class, () -> transaction.setSavepoint("sp"));

    assertTrue(connection.rolledback);
    assertEnded();
  }

  @Test
  void setSavepoint_nullRollsBack() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);

    assertThrows(DomaNullPointerException.class, () -> transaction.setSavepoint(null));

    assertTrue(connection.rolledback);
    assertEnded();
  }

  @Test
  void releaseSavepoint_fails() {
    connection.releaseSavepointFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    transaction.setSavepoint("sp");

    JdbcException e = assertThrows(JdbcException.class, () -> transaction.releaseSavepoint("sp"));

    assertEquals(Message.DOMA2060, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.rolledback);
    assertEnded();
  }

  @Test
  void releaseSavepoint_logsTheRelease() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    transaction.setSavepoint("sp");
    transaction.releaseSavepoint("sp");

    assertTrue(transaction.isActive());
    assertFalse(transaction.hasSavepoint("sp"));
    assertEquals(
        List.of("begun", "savepointCreated:sp", "savepointReleased:sp"), jdbcLogger.events);
  }

  @Test
  void rollbackToSavepoint_fails() {
    connection.rollbackToSavepointFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    transaction.setSavepoint("sp");

    JdbcException e = assertThrows(JdbcException.class, () -> transaction.rollback("sp"));

    assertEquals(Message.DOMA2052, e.getMessageResource());
    assertSame(exception, e.getCause());
    assertTrue(connection.rolledback);
    assertEnded();
  }

  @Test
  void rollbackToSavepoint_nullRollsBack() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);

    assertThrows(DomaNullPointerException.class, () -> transaction.rollback((String) null));

    assertTrue(connection.rolledback);
    assertEnded();
  }

  @Test
  void rollbackToSavepoint_logsTheRollback() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    transaction.setSavepoint("sp");
    transaction.rollback("sp");

    assertTrue(transaction.isActive());
    assertEquals(
        List.of("begun", "savepointCreated:sp", "savepointRolledback:sp"), jdbcLogger.events);
  }

  // release

  @Test
  void release_restoringTransactionIsolationFails() {
    connection.restoreTransactionIsolationFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.SERIALIZABLE);
    assertEquals(Connection.TRANSACTION_SERIALIZABLE, connection.isolationLevel);

    transaction.commit();

    assertTrue(connection.committed);
    assertEnded();
    // auto-commit is still restored after the isolation level fails to be restored
    assertTrue(connection.autoCommit);
    assertEquals(
        List.of(
            "begun",
            "committed",
            "isolationSettingFailure:" + Connection.TRANSACTION_READ_COMMITTED,
            "ended"),
        jdbcLogger.events);
    assertEquals(List.of(exception), jdbcLogger.exceptions);
  }

  @Test
  void release_restoringAutoCommitFails() {
    connection.enableAutoCommitFailure = exception;
    beginAndUseConnection(TransactionIsolationLevel.SERIALIZABLE);

    transaction.rollback();

    assertTrue(connection.rolledback);
    assertEnded();
    assertFalse(connection.autoCommit);
    assertEquals(Connection.TRANSACTION_READ_COMMITTED, connection.isolationLevel);
    assertEquals(
        List.of("begun", "rolledback", "autoCommitEnablingFailure", "ended"), jdbcLogger.events);
    assertEquals(List.of(exception), jdbcLogger.exceptions);
  }

  @Test
  void release_restoresTransactionIsolationAfterCommit() {
    beginAndUseConnection(TransactionIsolationLevel.SERIALIZABLE);
    transaction.commit();

    assertEquals(Connection.TRANSACTION_READ_COMMITTED, connection.isolationLevel);
    assertEquals(2, connection.setTransactionIsolationCount);
    assertTrue(connection.autoCommit);
    assertTrue(connection.closed);
  }

  // resume

  @Test
  void resume_endsTheTransactionThatIsActive() {
    beginAndUseConnection(TransactionIsolationLevel.DEFAULT);
    LocalTransactionContext suspended = transaction.suspend();
    transaction.begin();

    transaction.resume(suspended);

    // the second transaction never used a connection, so it ends without a rollback
    assertTrue(transaction.isActive());
    assertFalse(connection.rolledback);
    assertEquals(List.of("begun", "begun", "ended"), jdbcLogger.events);
    transaction.rollback();
    assertTrue(connection.rolledback);
    assertEnded();
  }
}
