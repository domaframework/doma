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
import java.util.ArrayList;
import java.util.List;
import org.seasar.doma.jdbc.UtilLoggingJdbcLogger;

/** A logger that records the transaction events and the exceptions that it is given. */
class RecordingJdbcLogger extends UtilLoggingJdbcLogger {

  final List<String> events = new ArrayList<>();

  final List<SQLException> exceptions = new ArrayList<>();

  @Override
  public void logTransactionBegun(
      String callerClassName, String callerMethodName, String transactionId) {
    events.add("begun");
  }

  @Override
  public void logTransactionEnded(
      String callerClassName, String callerMethodName, String transactionId) {
    events.add("ended");
  }

  @Override
  public void logTransactionCommitted(
      String callerClassName, String callerMethodName, String transactionId) {
    events.add("committed");
  }

  @Override
  public void logTransactionRolledback(
      String callerClassName, String callerMethodName, String transactionId) {
    events.add("rolledback");
  }

  @Override
  public void logTransactionSavepointCreated(
      String callerClassName, String callerMethodName, String transactionId, String savepointName) {
    events.add("savepointCreated:" + savepointName);
  }

  @Override
  public void logTransactionSavepointReleased(
      String callerClassName, String callerMethodName, String transactionId, String savepointName) {
    events.add("savepointReleased:" + savepointName);
  }

  @Override
  public void logTransactionSavepointRolledback(
      String callerClassName, String callerMethodName, String transactionId, String savepointName) {
    events.add("savepointRolledback:" + savepointName);
  }

  @Override
  public void logTransactionRollbackFailure(
      String callerClassName, String callerMethodName, String transactionId, SQLException e) {
    events.add("rollbackFailure");
    exceptions.add(e);
  }

  @Override
  public void logAutoCommitEnablingFailure(
      String callerClassName, String callerMethodName, SQLException e) {
    events.add("autoCommitEnablingFailure");
    exceptions.add(e);
  }

  @Override
  public void logTransactionIsolationSettingFailure(
      String callerClassName,
      String callerMethodName,
      int transactionIsolationLevel,
      SQLException e) {
    events.add("isolationSettingFailure:" + transactionIsolationLevel);
    exceptions.add(e);
  }
}
