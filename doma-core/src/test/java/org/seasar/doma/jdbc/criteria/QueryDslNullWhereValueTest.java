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
package org.seasar.doma.jdbc.criteria;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.seasar.doma.internal.jdbc.mock.MockConfig;
import org.seasar.doma.jdbc.criteria.declaration.WhereDeclaration;
import org.seasar.doma.jdbc.criteria.entity.Emp_;
import org.seasar.doma.jdbc.criteria.option.LikeOption;
import org.seasar.doma.jdbc.criteria.statement.EmptyWhereClauseException;
import org.seasar.doma.jdbc.criteria.statement.Statement;
import org.seasar.doma.jdbc.criteria.tuple.Tuple2;
import org.seasar.doma.jdbc.criteria.tuple.Tuple3;

/**
 * Characterization tests for how the Unified Criteria API ({@link QueryDsl}) treats a null
 * right-hand value in a WHERE condition.
 *
 * <p>These tests describe the current contract, not a recommendation:
 *
 * <ul>
 *   <li>Every comparison operator that takes a value silently drops its condition when the value is
 *       null.
 *   <li>A logical group ({@code and}, {@code or}, {@code not}) that ends up with no conditions is
 *       dropped too.
 *   <li>DELETE and UPDATE throw {@link EmptyWhereClauseException} only when <em>every</em>
 *       condition was dropped. When only some were dropped, the statement runs with the rest.
 *   <li>{@code eqOrIsNull} and {@code neOrIsNotNull} turn null into {@code IS NULL} and {@code IS
 *       NOT NULL} instead of dropping the condition.
 * </ul>
 */
class QueryDslNullWhereValueTest {

  private final QueryDsl dsl = new QueryDsl(new MockConfig());

  private final Emp_ e = new Emp_();

  // Typed nulls stand for variables that happen to be null at run time.
  private final Integer nullId = null;
  private final String nullName = null;
  private final BigDecimal nullSalary = null;

  private String selectWhere(WhereDeclarationConsumer block) {
    return dsl.from(e).where(block::accept).asSql().getFormattedSql();
  }

  private static final String SELECT =
      "select t0_.ID, t0_.NAME, t0_.SALARY, t0_.VERSION from EMP t0_";

  @FunctionalInterface
  private interface WhereDeclarationConsumer {
    void accept(WhereDeclaration c);
  }

  /** Each operator that takes a value drops its condition when the value is null. */
  @Nested
  class OperatorsDropNullValue {

    private void assertDropped(WhereDeclarationConsumer nullCondition) {
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                nullCondition.accept(c);
              });
      assertEquals(SELECT + " where t0_.ID = 1", sql);
    }

    @Test
    void eq_dropsCondition() {
      assertDropped(c -> c.eq(e.name, nullName));
    }

    @Test
    void ne_dropsCondition() {
      assertDropped(c -> c.ne(e.name, nullName));
    }

    @Test
    void gt_dropsCondition() {
      assertDropped(c -> c.gt(e.salary, nullSalary));
    }

    @Test
    void ge_dropsCondition() {
      assertDropped(c -> c.ge(e.salary, nullSalary));
    }

    @Test
    void lt_dropsCondition() {
      assertDropped(c -> c.lt(e.salary, nullSalary));
    }

    @Test
    void le_dropsCondition() {
      assertDropped(c -> c.le(e.salary, nullSalary));
    }

    @Test
    void like_dropsCondition() {
      assertDropped(c -> c.like(e.name, nullName));
    }

    @Test
    void like_withOption_dropsCondition() {
      assertDropped(c -> c.like(e.name, nullName, LikeOption.prefix()));
    }

    @Test
    void notLike_dropsCondition() {
      assertDropped(c -> c.notLike(e.name, nullName));
    }

    @Test
    void notLike_withOption_dropsCondition() {
      assertDropped(c -> c.notLike(e.name, nullName, LikeOption.prefix()));
    }

    @Test
    void between_nullStart_dropsCondition() {
      assertDropped(c -> c.between(e.salary, null, new BigDecimal("1000")));
    }

    @Test
    void between_nullEnd_dropsCondition() {
      assertDropped(c -> c.between(e.salary, new BigDecimal("1000"), nullSalary));
    }

    @Test
    void in_nullList_dropsCondition() {
      assertDropped(c -> c.in(e.name, (List<String>) null));
    }

    @Test
    void in_nullIterable_dropsCondition() {
      assertDropped(c -> c.in(e.name, (Iterable<String>) null));
    }

    @Test
    void notIn_nullList_dropsCondition() {
      assertDropped(c -> c.notIn(e.name, (List<String>) null));
    }

    @Test
    void notIn_nullIterable_dropsCondition() {
      assertDropped(c -> c.notIn(e.name, (Iterable<String>) null));
    }

    @Test
    void in_tuple2_nullList_dropsCondition() {
      assertDropped(
          c -> c.in(new Tuple2<>(e.name, e.salary), (List<Tuple2<String, BigDecimal>>) null));
    }

    @Test
    void in_tuple2_nullIterable_dropsCondition() {
      assertDropped(
          c -> c.in(new Tuple2<>(e.name, e.salary), (Iterable<Tuple2<String, BigDecimal>>) null));
    }

    @Test
    void notIn_tuple2_nullList_dropsCondition() {
      assertDropped(
          c -> c.notIn(new Tuple2<>(e.name, e.salary), (List<Tuple2<String, BigDecimal>>) null));
    }

    @Test
    void notIn_tuple2_nullIterable_dropsCondition() {
      assertDropped(
          c ->
              c.notIn(new Tuple2<>(e.name, e.salary), (Iterable<Tuple2<String, BigDecimal>>) null));
    }

    @Test
    void in_tuple3_nullList_dropsCondition() {
      assertDropped(
          c ->
              c.in(
                  new Tuple3<>(e.name, e.salary, e.version),
                  (List<Tuple3<String, BigDecimal, Integer>>) null));
    }

    @Test
    void in_tuple3_nullIterable_dropsCondition() {
      assertDropped(
          c ->
              c.in(
                  new Tuple3<>(e.name, e.salary, e.version),
                  (Iterable<Tuple3<String, BigDecimal, Integer>>) null));
    }

    @Test
    void notIn_tuple3_nullList_dropsCondition() {
      assertDropped(
          c ->
              c.notIn(
                  new Tuple3<>(e.name, e.salary, e.version),
                  (List<Tuple3<String, BigDecimal, Integer>>) null));
    }

    @Test
    void notIn_tuple3_nullIterable_dropsCondition() {
      assertDropped(
          c ->
              c.notIn(
                  new Tuple3<>(e.name, e.salary, e.version),
                  (Iterable<Tuple3<String, BigDecimal, Integer>>) null));
    }
  }

  /** Only a null collection is dropped. Null elements and empty collections are kept. */
  @Nested
  class InKeepsNullElementsAndEmptyLists {

    @Test
    void in_listWithNullElement_keepsConditionAndBindsNull() {
      String sql = selectWhere(c -> c.in(e.name, Arrays.asList("a", null)));
      assertEquals(SELECT + " where t0_.NAME in ('a', null)", sql);
    }

    @Test
    void in_emptyList_keepsConditionAsInNull() {
      String sql = selectWhere(c -> c.in(e.name, List.of()));
      assertEquals(SELECT + " where t0_.NAME in (null)", sql);
    }
  }

  /** Case 1: every condition is dropped. */
  @Nested
  class EveryConditionDropped {

    private void allNull(WhereDeclaration c) {
      c.eq(e.id, nullId);
      c.eq(e.name, nullName);
    }

    @Test
    void delete_throwsEmptyWhereClauseException() {
      Statement<Integer> stmt = dsl.delete(e).where(this::allNull);
      assertEquals("delete from EMP t0_", stmt.asSql().getFormattedSql());
      assertThrows(EmptyWhereClauseException.class, stmt::execute);
    }

    @Test
    void update_throwsEmptyWhereClauseException() {
      Statement<Integer> stmt = dsl.update(e).set(c -> c.value(e.name, "bbb")).where(this::allNull);
      assertEquals("update EMP t0_ set NAME = 'bbb'", stmt.asSql().getFormattedSql());
      assertThrows(EmptyWhereClauseException.class, stmt::execute);
    }

    @Test
    void select_runsWithoutWhereClause() {
      assertEquals(SELECT, selectWhere(this::allNull));
    }

    @Test
    void select_withAllowEmptyWhereDisabled_throwsEmptyWhereClauseException() {
      Statement<?> stmt =
          dsl.from(e, settings -> settings.setAllowEmptyWhere(false)).where(this::allNull);
      assertEquals(SELECT, stmt.asSql().getFormattedSql());
      assertThrows(EmptyWhereClauseException.class, stmt::execute);
    }

    @Test
    void delete_everyGroupBecomesEmpty_throwsEmptyWhereClauseException() {
      Statement<Integer> stmt =
          dsl.delete(e)
              .where(
                  c -> {
                    c.and(() -> c.eq(e.id, nullId));
                    c.or(() -> c.eq(e.name, nullName));
                    c.not(() -> c.eq(e.salary, nullSalary));
                  });
      assertEquals("delete from EMP t0_", stmt.asSql().getFormattedSql());
      assertThrows(EmptyWhereClauseException.class, stmt::execute);
    }
  }

  /**
   * Case 2: only some conditions are dropped. The statement keeps the remaining conditions and is
   * not guarded, so it can affect more rows than intended.
   */
  @Nested
  class SomeConditionsDropped {

    private void partlyNull(WhereDeclaration c) {
      c.eq(e.id, nullId);
      c.eq(e.name, "a");
    }

    @Test
    void delete_runsWithRemainingConditions() {
      Statement<Integer> stmt = dsl.delete(e).where(this::partlyNull);
      assertEquals("delete from EMP t0_ where t0_.NAME = 'a'", stmt.asSql().getFormattedSql());
    }

    @Test
    void update_runsWithRemainingConditions() {
      Statement<Integer> stmt =
          dsl.update(e).set(c -> c.value(e.salary, new BigDecimal("10"))).where(this::partlyNull);
      assertEquals(
          "update EMP t0_ set SALARY = 10 where t0_.NAME = 'a'", stmt.asSql().getFormattedSql());
    }

    @Test
    void select_runsWithRemainingConditions() {
      assertEquals(SELECT + " where t0_.NAME = 'a'", selectWhere(this::partlyNull));
    }
  }

  /** Case 3: null values inside {@code and}, {@code or}, and {@code not} groups. */
  @Nested
  class NullInsideGroups {

    @Test
    void and_partlyNull_keepsRemainingConditionsInGroup() {
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.and(
                    () -> {
                      c.eq(e.name, nullName);
                      c.eq(e.salary, new BigDecimal("10"));
                    });
              });
      assertEquals(SELECT + " where t0_.ID = 1 and (t0_.SALARY = 10)", sql);
    }

    @Test
    void and_allNull_dropsGroup() {
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.and(() -> c.eq(e.name, nullName));
              });
      assertEquals(SELECT + " where t0_.ID = 1", sql);
    }

    @Test
    void or_partlyNull_keepsRemainingConditionsInGroup() {
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.or(
                    () -> {
                      c.eq(e.name, nullName);
                      c.eq(e.salary, new BigDecimal("10"));
                    });
              });
      assertEquals(SELECT + " where t0_.ID = 1 or (t0_.SALARY = 10)", sql);
    }

    @Test
    void or_allNull_dropsGroupAndNarrowsNothing() {
      // The intended "ID = 1 or NAME = ?" collapses to "ID = 1".
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.or(() -> c.eq(e.name, nullName));
              });
      assertEquals(SELECT + " where t0_.ID = 1", sql);
    }

    @Test
    void not_partlyNull_keepsRemainingConditionsInGroup() {
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.not(
                    () -> {
                      c.eq(e.name, nullName);
                      c.eq(e.salary, new BigDecimal("10"));
                    });
              });
      assertEquals(SELECT + " where t0_.ID = 1 and not (t0_.SALARY = 10)", sql);
    }

    @Test
    void not_allNull_dropsGroup() {
      // The intended "ID = 1 and not (NAME = ?)" becomes "ID = 1", not "match nothing".
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.not(() -> c.eq(e.name, nullName));
              });
      assertEquals(SELECT + " where t0_.ID = 1", sql);
    }

    @Test
    void nestedGroups_allNull_dropsEveryLevel() {
      String sql =
          selectWhere(
              c -> {
                c.eq(e.id, 1);
                c.and(() -> c.or(() -> c.not(() -> c.eq(e.name, nullName))));
              });
      assertEquals(SELECT + " where t0_.ID = 1", sql);
    }
  }

  /** Case 4: the operators that turn null into IS NULL / IS NOT NULL instead of dropping it. */
  @Nested
  class OrIsNullOperatorsKeepNull {

    @Test
    void eqOrIsNull_null_rendersIsNull() {
      assertEquals(
          SELECT + " where t0_.NAME is null", selectWhere(c -> c.eqOrIsNull(e.name, nullName)));
    }

    @Test
    void eqOrIsNull_value_rendersEq() {
      assertEquals(SELECT + " where t0_.NAME = 'a'", selectWhere(c -> c.eqOrIsNull(e.name, "a")));
    }

    @Test
    void neOrIsNotNull_null_rendersIsNotNull() {
      assertEquals(
          SELECT + " where t0_.NAME is not null",
          selectWhere(c -> c.neOrIsNotNull(e.name, nullName)));
    }

    @Test
    void neOrIsNotNull_value_rendersNe() {
      assertEquals(
          SELECT + " where t0_.NAME <> 'a'", selectWhere(c -> c.neOrIsNotNull(e.name, "a")));
    }

    @Test
    void delete_eqOrIsNull_null_keepsWhereClause() {
      Statement<Integer> stmt = dsl.delete(e).where(c -> c.eqOrIsNull(e.id, nullId));
      assertEquals("delete from EMP t0_ where t0_.ID is null", stmt.asSql().getFormattedSql());
    }
  }
}
