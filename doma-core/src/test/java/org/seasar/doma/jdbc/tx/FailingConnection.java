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

import java.sql.SQLException;
import java.sql.Savepoint;
import org.seasar.doma.internal.jdbc.mock.MockConnection;

/**
 * A {@link MockConnection} that throws a {@link SQLException} from the operations whose field is
 * set. A {@code null} field means that the operation succeeds.
 */
class FailingConnection extends MockConnection {

  SQLException commitFailure;

  SQLException rollbackFailure;

  SQLException setSavepointFailure;

  SQLException releaseSavepointFailure;

  SQLException rollbackToSavepointFailure;

  SQLException getTransactionIsolationFailure;

  /** Thrown from {@code setTransactionIsolation} once the level has been changed one time. */
  SQLException restoreTransactionIsolationFailure;

  SQLException getAutoCommitFailure;

  /** Thrown from {@code setAutoCommit(true)}, that is, when auto-commit is restored. */
  SQLException enableAutoCommitFailure;

  int setTransactionIsolationCount;

  @Override
  public void commit() throws SQLException {
    if (commitFailure != null) {
      throw commitFailure;
    }
    super.commit();
  }

  @Override
  public void rollback() throws SQLException {
    if (rollbackFailure != null) {
      throw rollbackFailure;
    }
    super.rollback();
  }

  @Override
  public Savepoint setSavepoint(String name) throws SQLException {
    if (setSavepointFailure != null) {
      throw setSavepointFailure;
    }
    return super.setSavepoint(name);
  }

  @Override
  public void releaseSavepoint(Savepoint savepoint) throws SQLException {
    if (releaseSavepointFailure != null) {
      throw releaseSavepointFailure;
    }
    super.releaseSavepoint(savepoint);
  }

  @Override
  public void rollback(Savepoint savepoint) throws SQLException {
    if (rollbackToSavepointFailure != null) {
      throw rollbackToSavepointFailure;
    }
    super.rollback(savepoint);
  }

  @Override
  public int getTransactionIsolation() throws SQLException {
    if (getTransactionIsolationFailure != null) {
      throw getTransactionIsolationFailure;
    }
    return super.getTransactionIsolation();
  }

  @Override
  public void setTransactionIsolation(int level) throws SQLException {
    setTransactionIsolationCount++;
    if (restoreTransactionIsolationFailure != null && setTransactionIsolationCount > 1) {
      throw restoreTransactionIsolationFailure;
    }
    super.setTransactionIsolation(level);
  }

  @Override
  public boolean getAutoCommit() throws SQLException {
    if (getAutoCommitFailure != null) {
      throw getAutoCommitFailure;
    }
    return super.getAutoCommit();
  }

  @Override
  public void setAutoCommit(boolean autoCommit) throws SQLException {
    if (autoCommit && enableAutoCommitFailure != null) {
      throw enableAutoCommitFailure;
    }
    super.setAutoCommit(autoCommit);
  }
}
