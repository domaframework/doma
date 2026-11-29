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
package org.seasar.doma.it.criteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.seasar.doma.it.IntegrationTestEnvironment;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.criteria.QueryDsl;
import org.seasar.doma.jdbc.criteria.statement.EmptyWhereClauseException;

/**
 * Characterization tests for the row-count effect of a null right-hand value in a WHERE condition.
 *
 * <p>A condition whose value is null is dropped. If every condition is dropped, DELETE and UPDATE
 * are stopped by {@link EmptyWhereClauseException}. If only some are dropped, nothing stops them,
 * and they affect every row that matches the remaining conditions.
 */
@ExtendWith(IntegrationTestEnvironment.class)
public class QueryDslNullWhereValueTest {

  private static final int DEPARTMENT_1_EMPLOYEES = 3;

  private final QueryDsl dsl;

  // Stands for a variable that happens to be null at run time.
  private final Integer employeeId = null;

  public QueryDslNullWhereValueTest(Config config) {
    this.dsl = new QueryDsl(config);
  }

  @Test
  void delete_someConditionsDropped_deletesEveryRowMatchingTheRest() {
    Employee_ e = new Employee_();

    // Intended: delete one employee of department 1. Actual: the null ID is dropped.
    int count =
        dsl.delete(e)
            .where(
                c -> {
                  c.eq(e.departmentId, 1);
                  c.eq(e.employeeId, employeeId);
                })
            .execute();

    assertEquals(DEPARTMENT_1_EMPLOYEES, count);
    assertEquals(0, dsl.from(e).where(c -> c.eq(e.departmentId, 1)).fetch().size());
  }

  @Test
  void update_someConditionsDropped_updatesEveryRowMatchingTheRest() {
    Employee_ e = new Employee_();

    int count =
        dsl.update(e)
            .set(c -> c.value(e.employeeName, "updated"))
            .where(
                c -> {
                  c.eq(e.departmentId, 1);
                  c.eq(e.employeeId, employeeId);
                })
            .execute();

    assertEquals(DEPARTMENT_1_EMPLOYEES, count);
  }

  @Test
  void delete_everyConditionDropped_throwsAndDeletesNothing() {
    Employee_ e = new Employee_();

    assertThrows(
        EmptyWhereClauseException.class,
        () -> dsl.delete(e).where(c -> c.eq(e.employeeId, employeeId)).execute());
    assertEquals(14, dsl.from(e).fetch().size());
  }

  @Test
  void delete_eqOrIsNull_matchesNoRowInsteadOfDroppingTheCondition() {
    Employee_ e = new Employee_();

    int count =
        dsl.delete(e)
            .where(
                c -> {
                  c.eq(e.departmentId, 1);
                  c.eqOrIsNull(e.employeeId, employeeId);
                })
            .execute();

    assertEquals(0, count);
  }
}
