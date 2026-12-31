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
package org.seasar.doma.it.auto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.seasar.doma.it.Dbms;
import org.seasar.doma.it.IntegrationTestEnvironment;
import org.seasar.doma.it.Run;
import org.seasar.doma.it.dao.SalesmanDao;
import org.seasar.doma.it.dao.SalesmanDaoImpl;
import org.seasar.doma.it.entity.Salesman;
import org.seasar.doma.jdbc.Config;

/**
 * The update branch of an upsert must not change a row that belongs to another tenant.
 *
 * <p>{@link Salesman} maps to the EMPLOYEE table and uses DEPARTMENT_ID as the tenant ID. In the
 * test data, employee 1 belongs to department 2, and employee 2 belongs to department 3.
 */
@ExtendWith(IntegrationTestEnvironment.class)
public class AutoUpsertTenantIdTest {

  private static Salesman salesman(int employeeId, int departmentId, String employeeName) {
    Salesman salesman = new Salesman();
    salesman.employeeId = employeeId;
    salesman.employeeNo = 9000 + employeeId;
    salesman.employeeName = employeeName;
    salesman.departmentId = departmentId;
    return salesman;
  }

  private static boolean isMysql(Config config) {
    String name = config.getDialect().getName();
    return name.equals("mysql") || name.equals("mariadb");
  }

  private static void assertUnchanged(SalesmanDao dao, int employeeId, Salesman before) {
    Salesman after = dao.selectById(employeeId);
    assertEquals(before.employeeNo, after.employeeNo);
    assertEquals(before.employeeName, after.employeeName);
    assertEquals(before.departmentId, after.departmentId);
    assertEquals(before.version, after.version);
  }

  @Test
  public void insert_otherTenant(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);
    Salesman before = dao.selectById(1);

    int count = dao.insertOnDuplicateKeyUpdate(salesman(1, 3, "MALLORY"));

    // MySQL reports a found row that keeps its values as 1, because Connector/J sets
    // CLIENT_FOUND_ROWS by default.
    assertEquals(isMysql(config) ? 1 : 0, count);
    assertUnchanged(dao, 1, before);
  }

  @Test
  public void insert_sameTenant(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);

    int count = dao.insertOnDuplicateKeyUpdate(salesman(1, 2, "ALICE"));

    assertEquals(isMysql(config) ? 2 : 1, count);
    Salesman after = dao.selectById(1);
    assertEquals("ALICE", after.employeeName);
    assertEquals(9001, after.employeeNo);
    assertEquals(2, after.departmentId);
  }

  @Test
  public void insert_nonDuplicated(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);

    int count = dao.insertOnDuplicateKeyUpdate(salesman(100, 3, "ALICE"));

    assertEquals(1, count);
    Salesman after = dao.selectById(100);
    assertEquals("ALICE", after.employeeName);
    assertEquals(3, after.departmentId);
  }

  @Test
  public void batchInsert(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);
    Salesman before = dao.selectById(1);

    int[] counts =
        dao.insertOnDuplicateKeyUpdate(
            List.of(salesman(1, 3, "MALLORY"), salesman(2, 3, "ALICE"), salesman(100, 3, "BOB")));

    if (isMysql(config)) {
      assertArrayEquals(new int[] {1, 2, 1}, counts);
    } else {
      assertArrayEquals(new int[] {0, 1, 1}, counts);
    }
    assertUnchanged(dao, 1, before);
    assertEquals("ALICE", dao.selectById(2).employeeName);
    assertEquals("BOB", dao.selectById(100).employeeName);
  }

  @Test
  public void multiInsert(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);
    Salesman before = dao.selectById(1);

    int count =
        dao.insertMultiRowsOnDuplicateKeyUpdate(
            List.of(salesman(1, 3, "MALLORY"), salesman(2, 3, "ALICE"), salesman(100, 3, "BOB")));

    assertEquals(isMysql(config) ? 4 : 2, count);
    assertUnchanged(dao, 1, before);
    assertEquals("ALICE", dao.selectById(2).employeeName);
    assertEquals("BOB", dao.selectById(100).employeeName);
  }

  @Test
  @Run(unless = {Dbms.MYSQL, Dbms.MYSQL8, Dbms.ORACLE})
  public void insertReturning_otherTenant(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);
    Salesman before = dao.selectById(1);

    Optional<Salesman> result = dao.insertOnDuplicateKeyUpdateReturning(salesman(1, 3, "MALLORY"));

    assertFalse(result.isPresent());
    assertUnchanged(dao, 1, before);
  }

  @Test
  @Run(unless = {Dbms.MYSQL, Dbms.MYSQL8, Dbms.ORACLE})
  public void insertReturning_sameTenant(Config config) {
    SalesmanDao dao = new SalesmanDaoImpl(config);

    Optional<Salesman> result = dao.insertOnDuplicateKeyUpdateReturning(salesman(1, 2, "ALICE"));

    assertTrue(result.isPresent());
    assertEquals("ALICE", result.get().employeeName);
    assertEquals(2, result.get().departmentId);
  }
}
