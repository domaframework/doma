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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.seasar.doma.DomaNullPointerException;
import org.seasar.doma.internal.jdbc.mock.MockConnection;
import org.seasar.doma.internal.jdbc.mock.MockDataSource;
import org.seasar.doma.jdbc.JdbcException;
import org.seasar.doma.jdbc.UtilLoggingJdbcLogger;
import org.seasar.doma.message.Message;

public class LocalTransactionManagerTest {

  static int counter;

  private final MockConnection connection = new MockConnection();

  private final LocalTransactionDataSource dataSource =
      new LocalTransactionDataSource(new MockDataSource(connection));

  private final UtilLoggingJdbcLogger jdbcLogger =
      new UtilLoggingJdbcLogger() {

        @Override
        public void logTransactionBegun(
            String callerClassName, String callerMethodName, String transactionId) {
          LocalTransactionManagerTest.counter++;
        }

        @Override
        public void logTransactionEnded(
            String callerClassName, String callerMethodName, String transactionId) {
          LocalTransactionManagerTest.counter--;
        }
      };

  private final LocalTransaction transaction = dataSource.getLocalTransaction(jdbcLogger);

  @BeforeEach
  protected void setUp() {
    LocalTransactionManagerTest.counter = 0;
  }

  @Test
  public void testRequired_block() {
    TransactionManager manager = new LocalTransactionManager(transaction);
    StringBuilder log = new StringBuilder();
    log.append(LocalTransactionManagerTest.counter);
    manager.required(
        () -> {
          log.append(LocalTransactionManagerTest.counter);
          manager.required(
              () -> {
                log.append(LocalTransactionManagerTest.counter);
              });
          log.append(LocalTransactionManagerTest.counter);
        });
    log.append(LocalTransactionManagerTest.counter);
    assertEquals("01110", log.toString());
  }

  @Test
  public void testRequired_supplier() {
    LocalTransactionManager manager = new LocalTransactionManager(transaction);
    String result = manager.required(() -> "aaa");
    assertEquals("aaa", result);
  }

  @Test
  public void testRequiresNew_block() {
    TransactionManager manager = new LocalTransactionManager(transaction);
    StringBuilder log = new StringBuilder();
    log.append(LocalTransactionManagerTest.counter);
    manager.requiresNew(
        () -> {
          log.append(LocalTransactionManagerTest.counter);
          manager.requiresNew(
              () -> {
                log.append(LocalTransactionManagerTest.counter);
              });
          log.append(LocalTransactionManagerTest.counter);
        });
    log.append(LocalTransactionManagerTest.counter);
    assertEquals("01210", log.toString());
  }

  @Test
  public void testRequiresNew_supplier() {
    LocalTransactionManager manager = new LocalTransactionManager(transaction);
    String result = manager.requiresNew(() -> "aaa");
    assertEquals("aaa", result);
  }

  @Test
  public void testNotSupported_block() {
    TransactionManager manager = new LocalTransactionManager(transaction);
    StringBuilder log = new StringBuilder();
    log.append(LocalTransactionManagerTest.counter);
    manager.notSupported(
        () -> {
          log.append(LocalTransactionManagerTest.counter);
          manager.notSupported(
              () -> {
                log.append(LocalTransactionManagerTest.counter);
              });
          log.append(LocalTransactionManagerTest.counter);
        });
    log.append(LocalTransactionManagerTest.counter);
    assertEquals("00000", log.toString());
  }

  @Test
  public void testNotSupported_supplier() {
    LocalTransactionManager manager = new LocalTransactionManager(transaction);
    String result = manager.notSupported(() -> "aaa");
    assertEquals("aaa", result);
  }

  @Test
  public void testNotSupported_in_tx() {
    LocalTransactionManager manager = new LocalTransactionManager(transaction);
    StringBuilder log = new StringBuilder();
    log.append(LocalTransactionManagerTest.counter);
    manager.required(
        () -> {
          log.append(LocalTransactionManagerTest.counter);
          manager.notSupported(
              () -> {
                log.append(LocalTransactionManagerTest.counter);
              });
          log.append(LocalTransactionManagerTest.counter);
        });
    log.append(LocalTransactionManagerTest.counter);
    assertEquals("01110", log.toString());
  }

  @Test
  public void testConstructor1() {
    LocalTransactionManager manager = new LocalTransactionManager(transaction);
    assertNotNull(manager);
  }

  @Test
  public void testConstructor2() {
    LocalTransactionManager manager = new LocalTransactionManager(dataSource, jdbcLogger);
    assertNotNull(manager);
  }

  @Test
  public void testConstructor3() {
    LocalTransactionManager manager =
        new LocalTransactionManager(dataSource, jdbcLogger, TransactionIsolationLevel.SERIALIZABLE);
    assertNotNull(manager);
  }

  // The tests below use a data source that creates a new connection on each request, so that the
  // connection of a suspended transaction can be told apart from the one of a new transaction.

  private static class MultiConnectionDataSource extends MockDataSource {
    final List<FailingConnection> connections = new ArrayList<>();

    @Override
    public Connection getConnection() {
      FailingConnection c = new FailingConnection();
      connections.add(c);
      return c;
    }
  }

  private final MultiConnectionDataSource multiDataSource = new MultiConnectionDataSource();

  private final LocalTransactionDataSource localDataSource =
      new LocalTransactionDataSource(multiDataSource);

  private final RecordingJdbcLogger recordingLogger = new RecordingJdbcLogger();

  private final LocalTransactionManager txManager =
      new LocalTransactionManager(localDataSource, recordingLogger);

  /**
   * Gets a connection from the data source, which opens the connection of the current transaction
   * if any, and returns the underlying mock.
   */
  private FailingConnection useConnection() {
    Connection connection = localDataSource.getConnection();
    if (connection instanceof LocalTransactionConnection) {
      return (FailingConnection) ((LocalTransactionConnection) connection).getWrappedConnection();
    }
    return (FailingConnection) connection;
  }

  private int isolationLevelInUse() {
    try {
      return localDataSource.getConnection().getTransactionIsolation();
    } catch (SQLException e) {
      throw new AssertionError(e);
    }
  }

  private void assertCommittedAndRestored(FailingConnection c) {
    assertTrue(c.committed);
    assertFalse(c.rolledback);
    assertRestored(c);
  }

  private void assertRolledBackAndRestored(FailingConnection c) {
    assertFalse(c.committed);
    assertTrue(c.rolledback);
    assertRestored(c);
  }

  private void assertRestored(FailingConnection c) {
    assertEquals(Connection.TRANSACTION_READ_COMMITTED, c.isolationLevel);
    assertTrue(c.autoCommit);
    assertTrue(c.closed);
  }

  // required with an isolation level

  @Test
  public void testRequired_isolationLevel_block() {
    List<FailingConnection> used = new ArrayList<>();
    txManager.required(
        TransactionIsolationLevel.SERIALIZABLE,
        () -> {
          used.add(useConnection());
          assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
        });
    assertFalse(txManager.getTransaction().isActive());
    assertCommittedAndRestored(used.get(0));
  }

  @Test
  public void testRequired_isolationLevel_supplier() {
    List<FailingConnection> used = new ArrayList<>();
    String result =
        txManager.required(
            TransactionIsolationLevel.REPEATABLE_READ,
            () -> {
              used.add(useConnection());
              assertEquals(Connection.TRANSACTION_REPEATABLE_READ, isolationLevelInUse());
              return "aaa";
            });
    assertEquals("aaa", result);
    assertCommittedAndRestored(used.get(0));
  }

  @Test
  public void testRequired_isolationLevel_joinsTheActiveTransaction() {
    txManager.required(
        TransactionIsolationLevel.SERIALIZABLE,
        () -> {
          FailingConnection outer = useConnection();
          String id = txManager.getTransaction().toString();
          txManager.required(
              TransactionIsolationLevel.READ_UNCOMMITTED,
              () -> {
                // the isolation level of the joined transaction is kept
                assertEquals(id, txManager.getTransaction().toString());
                assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
              });
          assertTrue(txManager.getTransaction().isActive());
          assertFalse(outer.committed);
        });
    assertEquals(1, multiDataSource.connections.size());
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertEquals(List.of("begun", "committed", "ended"), recordingLogger.events);
  }

  @Test
  public void testRequired_isolationLevel_exceptionRollsBack() {
    RuntimeException exception = new RuntimeException();
    RuntimeException thrown =
        assertThrows(
            RuntimeException.class,
            () ->
                txManager.required(
                    TransactionIsolationLevel.SERIALIZABLE,
                    () -> {
                      useConnection();
                      throw exception;
                    }));
    assertSame(exception, thrown);
    assertFalse(txManager.getTransaction().isActive());
    assertRolledBackAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testRequired_isolationLevel_nullPointer() {
    Runnable block = () -> {};
    Supplier<String> supplier = () -> "";
    assertThrows(DomaNullPointerException.class, () -> txManager.required(null, block));
    assertThrows(
        DomaNullPointerException.class,
        () -> txManager.required(TransactionIsolationLevel.DEFAULT, (Runnable) null));
    assertThrows(DomaNullPointerException.class, () -> txManager.required(null, supplier));
    assertThrows(
        DomaNullPointerException.class,
        () -> txManager.required(TransactionIsolationLevel.DEFAULT, (Supplier<String>) null));
  }

  // requiresNew with an isolation level

  @Test
  public void testRequiresNew_isolationLevel_block() {
    txManager.required(
        () -> {
          FailingConnection outer = useConnection();
          txManager.requiresNew(
              TransactionIsolationLevel.SERIALIZABLE,
              () -> {
                FailingConnection inner = useConnection();
                assertTrue(outer != inner);
                assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
              });
          // the outer transaction is resumed and is not affected by the inner one
          assertTrue(txManager.getTransaction().isActive());
          assertEquals(Connection.TRANSACTION_READ_COMMITTED, isolationLevelInUse());
          assertFalse(outer.committed);
          assertFalse(outer.closed);
          assertCommittedAndRestored(multiDataSource.connections.get(1));
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertEquals(
        List.of("begun", "begun", "committed", "ended", "committed", "ended"),
        recordingLogger.events);
  }

  @Test
  public void testRequiresNew_isolationLevel_supplier() {
    String result =
        txManager.requiresNew(
            TransactionIsolationLevel.READ_UNCOMMITTED,
            () -> {
              useConnection();
              assertEquals(Connection.TRANSACTION_READ_UNCOMMITTED, isolationLevelInUse());
              return "aaa";
            });
    assertEquals("aaa", result);
    assertFalse(txManager.getTransaction().isActive());
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testRequiresNew_isolationLevel_supplier_inTransaction() {
    String result =
        txManager.required(
            () -> {
              useConnection();
              return txManager.requiresNew(
                  TransactionIsolationLevel.SERIALIZABLE,
                  () -> {
                    useConnection();
                    assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
                    return "aaa";
                  });
            });
    assertEquals("aaa", result);
    assertEquals(2, multiDataSource.connections.size());
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertCommittedAndRestored(multiDataSource.connections.get(1));
  }

  @Test
  public void testRequiresNew_isolationLevel_exceptionRollsBackOnlyTheNewTransaction() {
    RuntimeException exception = new RuntimeException();
    txManager.required(
        () -> {
          FailingConnection outer = useConnection();
          RuntimeException thrown =
              assertThrows(
                  RuntimeException.class,
                  () ->
                      txManager.requiresNew(
                          TransactionIsolationLevel.SERIALIZABLE,
                          () -> {
                            useConnection();
                            throw exception;
                          }));
          assertSame(exception, thrown);
          assertTrue(txManager.getTransaction().isActive());
          assertFalse(outer.rolledback);
          assertSame(outer, useConnection());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertRolledBackAndRestored(multiDataSource.connections.get(1));
  }

  @Test
  public void testRequiresNew_isolationLevel_nullPointer() {
    Runnable block = () -> {};
    Supplier<String> supplier = () -> "";
    assertThrows(DomaNullPointerException.class, () -> txManager.requiresNew(null, block));
    assertThrows(
        DomaNullPointerException.class,
        () -> txManager.requiresNew(TransactionIsolationLevel.DEFAULT, (Runnable) null));
    assertThrows(DomaNullPointerException.class, () -> txManager.requiresNew(null, supplier));
    assertThrows(
        DomaNullPointerException.class,
        () -> txManager.requiresNew(TransactionIsolationLevel.DEFAULT, (Supplier<String>) null));
  }

  // notSupported with an isolation level

  @Test
  public void testNotSupported_isolationLevel_block() {
    txManager.required(
        () -> {
          FailingConnection outer = useConnection();
          txManager.notSupported(
              TransactionIsolationLevel.SERIALIZABLE,
              () -> {
                assertFalse(txManager.getTransaction().isActive());
                // outside a transaction, the data source hands out a plain connection
                FailingConnection plain = useConnection();
                assertTrue(outer != plain);
                assertTrue(plain.autoCommit);
                assertEquals(Connection.TRANSACTION_READ_COMMITTED, plain.isolationLevel);
              });
          assertTrue(txManager.getTransaction().isActive());
          assertFalse(outer.committed);
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertEquals(List.of("begun", "committed", "ended"), recordingLogger.events);
  }

  @Test
  public void testNotSupported_isolationLevel_supplier() {
    String result =
        txManager.notSupported(
            TransactionIsolationLevel.SERIALIZABLE,
            () -> {
              assertFalse(txManager.getTransaction().isActive());
              return "aaa";
            });
    assertEquals("aaa", result);
    assertEquals(List.of(), recordingLogger.events);
  }

  @Test
  public void testNotSupported_isolationLevel_supplier_inTransaction() {
    String result =
        txManager.required(
            () ->
                txManager.notSupported(
                    TransactionIsolationLevel.SERIALIZABLE,
                    () -> {
                      assertFalse(txManager.getTransaction().isActive());
                      return "aaa";
                    }));
    assertEquals("aaa", result);
    assertEquals(List.of("begun", "ended"), recordingLogger.events);
  }

  @Test
  public void testNotSupported_isolationLevel_exceptionResumesTheTransaction() {
    RuntimeException exception = new RuntimeException();
    txManager.required(
        () -> {
          RuntimeException thrown =
              assertThrows(
                  RuntimeException.class,
                  () ->
                      txManager.notSupported(
                          TransactionIsolationLevel.SERIALIZABLE,
                          () -> {
                            throw exception;
                          }));
          assertSame(exception, thrown);
          assertTrue(txManager.getTransaction().isActive());
        });
  }

  @Test
  public void testNotSupported_isolationLevel_nullPointer() {
    Runnable block = () -> {};
    Supplier<String> supplier = () -> "";
    assertThrows(DomaNullPointerException.class, () -> txManager.notSupported(null, block));
    assertThrows(
        DomaNullPointerException.class,
        () -> txManager.notSupported(TransactionIsolationLevel.DEFAULT, (Runnable) null));
    assertThrows(DomaNullPointerException.class, () -> txManager.notSupported(null, supplier));
    assertThrows(
        DomaNullPointerException.class,
        () -> txManager.notSupported(TransactionIsolationLevel.DEFAULT, (Supplier<String>) null));
  }

  // null blocks for the overloads without an isolation level

  @Test
  public void testDefaultIsolationLevel_nullPointer() {
    assertThrows(DomaNullPointerException.class, () -> txManager.required((Runnable) null));
    assertThrows(DomaNullPointerException.class, () -> txManager.required((Supplier<String>) null));
    assertThrows(DomaNullPointerException.class, () -> txManager.requiresNew((Runnable) null));
    assertThrows(
        DomaNullPointerException.class, () -> txManager.requiresNew((Supplier<String>) null));
    assertThrows(DomaNullPointerException.class, () -> txManager.notSupported((Runnable) null));
    assertThrows(
        DomaNullPointerException.class, () -> txManager.notSupported((Supplier<String>) null));
  }

  // default isolation level given to the constructor

  private LocalTransactionManager managerWithDefaultIsolationLevel() {
    return new LocalTransactionManager(
        localDataSource, recordingLogger, TransactionIsolationLevel.SERIALIZABLE);
  }

  @Test
  public void testConstructor3_appliesTheDefaultIsolationLevel() {
    LocalTransactionManager manager = managerWithDefaultIsolationLevel();
    manager.required(
        () -> {
          useConnection();
          assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor3_appliesTheDefaultIsolationLevel_required_supplier() {
    LocalTransactionManager manager = managerWithDefaultIsolationLevel();
    int level =
        manager.required(
            () -> {
              useConnection();
              return isolationLevelInUse();
            });
    assertEquals(Connection.TRANSACTION_SERIALIZABLE, level);
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor3_appliesTheDefaultIsolationLevel_requiresNew_block() {
    LocalTransactionManager manager = managerWithDefaultIsolationLevel();
    manager.required(
        TransactionIsolationLevel.READ_UNCOMMITTED,
        () -> {
          useConnection();
          manager.requiresNew(
              () -> {
                useConnection();
                assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
              });
          assertEquals(Connection.TRANSACTION_READ_UNCOMMITTED, isolationLevelInUse());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertCommittedAndRestored(multiDataSource.connections.get(1));
  }

  @Test
  public void testConstructor3_appliesTheDefaultIsolationLevel_requiresNew_supplier() {
    LocalTransactionManager manager = managerWithDefaultIsolationLevel();
    int level =
        manager.requiresNew(
            () -> {
              useConnection();
              return isolationLevelInUse();
            });
    assertEquals(Connection.TRANSACTION_SERIALIZABLE, level);
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor1_appliesTheDefaultIsolationLevelOfTheTransaction() {
    LocalTransactionManager manager =
        new LocalTransactionManager(
            localDataSource.getLocalTransaction(
                recordingLogger, TransactionIsolationLevel.SERIALIZABLE));
    manager.required(
        () -> {
          useConnection();
          assertEquals(Connection.TRANSACTION_SERIALIZABLE, isolationLevelInUse());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor3_explicitIsolationLevelOverridesTheDefault() {
    LocalTransactionManager manager = managerWithDefaultIsolationLevel();
    manager.required(
        TransactionIsolationLevel.REPEATABLE_READ,
        () -> {
          useConnection();
          assertEquals(Connection.TRANSACTION_REPEATABLE_READ, isolationLevelInUse());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor3_explicitDefaultKeepsTheConnectionIsolationLevel() {
    LocalTransactionManager manager = managerWithDefaultIsolationLevel();
    manager.required(
        TransactionIsolationLevel.DEFAULT,
        () -> {
          useConnection();
          assertEquals(Connection.TRANSACTION_READ_COMMITTED, isolationLevelInUse());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor2_keepsTheConnectionIsolationLevel() {
    txManager.required(
        () -> {
          useConnection();
          assertEquals(Connection.TRANSACTION_READ_COMMITTED, isolationLevelInUse());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testConstructor_nullPointer() {
    assertThrows(
        DomaNullPointerException.class, () -> new LocalTransactionManager((LocalTransaction) null));
    assertThrows(
        DomaNullPointerException.class, () -> new LocalTransactionManager(null, recordingLogger));
    assertThrows(
        DomaNullPointerException.class, () -> new LocalTransactionManager(localDataSource, null));
    assertThrows(
        DomaNullPointerException.class,
        () ->
            new LocalTransactionManager(
                null, recordingLogger, TransactionIsolationLevel.SERIALIZABLE));
    assertThrows(
        DomaNullPointerException.class,
        () ->
            new LocalTransactionManager(
                localDataSource, null, TransactionIsolationLevel.SERIALIZABLE));
    assertThrows(
        DomaNullPointerException.class,
        () -> new LocalTransactionManager(localDataSource, recordingLogger, null));
  }

  // rollback-only

  @Test
  public void testSetRollbackOnly() {
    txManager.required(
        () -> {
          useConnection();
          assertFalse(txManager.isRollbackOnly());
          txManager.setRollbackOnly();
          assertTrue(txManager.isRollbackOnly());
        });
    assertRolledBackAndRestored(multiDataSource.connections.get(0));
    assertFalse(txManager.isRollbackOnly());
    assertEquals(List.of("begun", "rolledback", "ended"), recordingLogger.events);
  }

  @Test
  public void testSetRollbackOnly_supplierResultIsStillReturned() {
    String result =
        txManager.required(
            () -> {
              useConnection();
              txManager.setRollbackOnly();
              return "aaa";
            });
    assertEquals("aaa", result);
    assertRolledBackAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testSetRollbackOnly_inJoinedTransactionRollsBackTheWholeTransaction() {
    txManager.required(
        () -> {
          useConnection();
          txManager.required(txManager::setRollbackOnly);
          assertTrue(txManager.isRollbackOnly());
        });
    assertRolledBackAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testSetRollbackOnly_inNewTransactionDoesNotAffectTheOuterOne() {
    txManager.required(
        () -> {
          useConnection();
          txManager.requiresNew(
              () -> {
                useConnection();
                txManager.setRollbackOnly();
              });
          assertFalse(txManager.isRollbackOnly());
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertRolledBackAndRestored(multiDataSource.connections.get(1));
  }

  @Test
  public void testSetRollbackOnly_outsideTransaction() {
    txManager.setRollbackOnly();
    assertFalse(txManager.isRollbackOnly());
  }

  // savepoints

  @Test
  public void testSavepoint() {
    txManager.required(
        () -> {
          FailingConnection c = useConnection();
          assertFalse(txManager.hasSavepoint("sp1"));
          txManager.setSavepoint("sp1");
          txManager.setSavepoint("sp2");
          assertTrue(txManager.hasSavepoint("sp1"));
          assertTrue(txManager.hasSavepoint("sp2"));
          assertEquals(List.of("sp1", "sp2"), c.savepointNames);

          txManager.rollback("sp2");
          assertEquals(List.of("sp1"), c.savepointNames);
          assertTrue(txManager.getTransaction().isActive());

          txManager.releaseSavepoint("sp1");
          assertFalse(txManager.hasSavepoint("sp1"));
        });
    assertCommittedAndRestored(multiDataSource.connections.get(0));
    assertEquals(
        List.of(
            "begun",
            "savepointCreated:sp1",
            "savepointCreated:sp2",
            "savepointRolledback:sp2",
            "savepointReleased:sp1",
            "committed",
            "ended"),
        recordingLogger.events);
  }

  @Test
  public void testSavepoint_notYetBegun() {
    assertThrows(TransactionNotYetBegunException.class, () -> txManager.setSavepoint("sp"));
    assertThrows(TransactionNotYetBegunException.class, () -> txManager.hasSavepoint("sp"));
    assertThrows(TransactionNotYetBegunException.class, () -> txManager.releaseSavepoint("sp"));
    assertThrows(TransactionNotYetBegunException.class, () -> txManager.rollback("sp"));
  }

  @Test
  public void testRollbackToSavepoint_notFoundRollsBackTheTransaction() {
    assertThrows(
        SavepointNotFoundException.class,
        () ->
            txManager.required(
                () -> {
                  useConnection();
                  txManager.rollback("missing");
                }));
    assertFalse(txManager.getTransaction().isActive());
    assertRolledBackAndRestored(multiDataSource.connections.get(0));
  }

  // failures from the driver

  @Test
  public void testCommitFailure() {
    SQLException exception = new SQLException();
    JdbcException thrown =
        assertThrows(
            JdbcException.class,
            () ->
                txManager.required(
                    TransactionIsolationLevel.SERIALIZABLE,
                    () -> {
                      useConnection().commitFailure = exception;
                    }));
    assertEquals(Message.DOMA2043, thrown.getMessageResource());
    assertSame(exception, thrown.getCause());
    assertFalse(txManager.getTransaction().isActive());
    assertRolledBackAndRestored(multiDataSource.connections.get(0));
  }

  @Test
  public void testBeginFailure() {
    SQLException exception = new SQLException();
    MockDataSource failing =
        new MockDataSource() {
          @Override
          public Connection getConnection() throws SQLException {
            throw exception;
          }
        };
    LocalTransactionDataSource dataSource = new LocalTransactionDataSource(failing);
    LocalTransactionManager manager = new LocalTransactionManager(dataSource, recordingLogger);
    JdbcException thrown =
        assertThrows(
            JdbcException.class, () -> manager.required((Runnable) dataSource::getConnection));
    assertSame(exception, thrown.getCause());
    assertFalse(manager.getTransaction().isActive());
    assertEquals(List.of("begun", "ended"), recordingLogger.events);
  }
}
