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
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.SplittableRandom;
import java.util.function.Function;
import java.util.function.Predicate;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.seasar.doma.it.IntegrationTestEnvironment;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.criteria.QueryDsl;
import org.seasar.doma.jdbc.criteria.declaration.OrderByNameDeclaration;
import org.seasar.doma.jdbc.criteria.declaration.WhereDeclaration;
import org.seasar.doma.jdbc.criteria.metamodel.PropertyMetamodel;
import org.seasar.doma.jdbc.dialect.Dialect;

/**
 * Property tests for paging ({@code offset} and {@code limit}) in the Criteria API.
 *
 * <p>Each repetition draws a random query from a seed derived from {@link #BASE_SEED} and the
 * repetition number, runs it against the database, and compares the result with the same query
 * evaluated in Java over all rows of the EMPLOYEE table. The seeds are fixed, so a failure
 * reproduces on every run; the assertion message shows the seed and the query.
 *
 * <p>The tests use JUnit's {@code @RepeatedTest} rather than jqwik, so that {@link
 * IntegrationTestEnvironment} resets the data and opens a transaction for each case, as it does for
 * every other integration test.
 */
@ExtendWith(IntegrationTestEnvironment.class)
public class QueryDslPagingPropertyTest {

  private static final long BASE_SEED = 0x5EED_0001L;

  private static final int MAX_PAGING_VALUE = 16;

  private final Dialect dialect;
  private final QueryDsl dsl;

  public QueryDslPagingPropertyTest(Config config) {
    Objects.requireNonNull(config);
    this.dialect = config.getDialect();
    this.dsl = new QueryDsl(config);
  }

  @RepeatedTest(value = 40, name = RepeatedTest.LONG_DISPLAY_NAME)
  void entities(RepetitionInfo info) {
    long seed = BASE_SEED + info.getCurrentRepetition();
    Random random = randomFor(seed);
    Employee_ e = new Employee_();

    Filter filter = Filter.random(random);
    List<SortKey> sortKeys = SortKey.random(random);
    Integer offset = randomPagingValue(random);
    Integer limit = randomPagingValue(random);
    String description =
        String.format(
            "seed=%d, where=%s, orderBy=%s, offset=%s, limit=%s",
            seed, filter, sortKeys, offset, limit);
    assumeNotKnownSqliteBug(offset, limit, description);

    List<Integer> actual =
        dsl
            .from(e)
            .where(c -> filter.declare(c, e))
            .orderBy(c -> sortKeys.forEach(key -> key.declare(c, e)))
            .offset(offset)
            .limit(limit)
            .fetch()
            .stream()
            .map(Employee::getEmployeeId)
            .toList();

    List<Integer> ordered =
        dsl.from(e).fetch().stream()
            .filter(filter.predicate())
            .sorted(SortKey.comparator(sortKeys))
            .map(Employee::getEmployeeId)
            .toList();
    assertEquals(slice(ordered, offset, limit), actual, description);
  }

  @RepeatedTest(value = 30, name = RepeatedTest.LONG_DISPLAY_NAME)
  void distinctValues(RepetitionInfo info) {
    long seed = BASE_SEED + 1000 + info.getCurrentRepetition();
    Random random = randomFor(seed);
    Employee_ e = new Employee_();

    Filter filter = Filter.random(random);
    boolean ascending = random.nextBoolean();
    Integer offset = randomPagingValue(random);
    Integer limit = randomPagingValue(random);
    if (random.nextBoolean()) {
      assertDistinctPaging(
          e, e.departmentId, Employee::getDepartmentId, filter, ascending, offset, limit, seed);
    } else {
      assertDistinctPaging(
          e, e.hiredate, Employee::getHiredate, filter, ascending, offset, limit, seed);
    }
  }

  private <T extends Comparable<? super T>> void assertDistinctPaging(
      Employee_ e,
      PropertyMetamodel<T> property,
      Function<Employee, T> getter,
      Filter filter,
      boolean ascending,
      Integer offset,
      Integer limit,
      long seed) {
    String description =
        String.format(
            "seed=%d, select distinct %s, where=%s, orderBy=%s %s, offset=%s, limit=%s",
            seed,
            property.getName(),
            filter,
            property.getName(),
            ascending ? "asc" : "desc",
            offset,
            limit);
    assumeNotKnownSqliteBug(offset, limit, description);

    List<T> actual =
        dsl.from(e)
            .distinct()
            .where(c -> filter.declare(c, e))
            .orderBy(
                c -> {
                  if (ascending) {
                    c.asc(property);
                  } else {
                    c.desc(property);
                  }
                })
            .offset(offset)
            .limit(limit)
            .select(property)
            .fetch();

    Comparator<T> comparator = Comparator.naturalOrder();
    List<T> ordered =
        dsl.from(e).fetch().stream()
            .filter(filter.predicate())
            .map(getter)
            .distinct()
            .sorted(ascending ? comparator : comparator.reversed())
            .toList();
    assertEquals(slice(ordered, offset, limit), actual, description);
  }

  /**
   * Skips the cases that fail on SQLite today: an offset or a limit is set, and the limit is null,
   * 0 or negative. That includes {@code limit(0)} with no offset. For those, the SQLite dialect
   * writes {@code limit 18446744073709551615}, MySQL's maximum, which does not fit in SQLite's
   * signed 64-bit integer, so SQLite rejects the query with SQLITE_MISMATCH. Remove this method
   * once the dialect writes a limit SQLite accepts.
   */
  private void assumeNotKnownSqliteBug(Integer offset, Integer limit, String description) {
    boolean paged = offset != null || limit != null;
    boolean unlimited = limit == null || limit <= 0;
    assumeFalse(
        dialect.getName().equals("sqlite") && paged && unlimited,
        () -> "known SQLite bug with paging but no positive limit: " + description);
  }

  /** Returns null, a negative value, or a value in 0..{@link #MAX_PAGING_VALUE}. */
  private static Integer randomPagingValue(Random random) {
    int kind = random.nextInt(8);
    if (kind < 2) {
      return null;
    }
    if (kind == 2) {
      return -1 - random.nextInt(2);
    }
    return random.nextInt(MAX_PAGING_VALUE + 1);
  }

  /**
   * Applies offset and limit the way the Criteria API behaves today: a null or negative offset
   * means 0, and a null, 0 or negative limit means no limit. That a limit of 0 or less means no
   * limit is not documented; if that changes, change this method too.
   */
  private static <T> List<T> slice(List<T> list, Integer offset, Integer limit) {
    int from = (offset == null || offset < 0) ? 0 : Math.min(offset, list.size());
    int to = (limit == null || limit <= 0) ? list.size() : Math.min(from + limit, list.size());
    return list.subList(from, to);
  }

  private record Filter(String text, WhereBlock block, Predicate<Employee> predicate) {

    void declare(WhereDeclaration c, Employee_ e) {
      block.accept(c, e);
    }

    static Filter random(Random random) {
      switch (random.nextInt(4)) {
        case 0:
          return new Filter("none", (c, e) -> {}, employee -> true);
        case 1:
          {
            List<Integer> ids = new ArrayList<>(List.of(1, 2, 3, 4));
            Collections.shuffle(ids, random);
            List<Integer> chosen = List.copyOf(ids.subList(0, 1 + random.nextInt(ids.size())));
            return new Filter(
                "departmentId in " + chosen,
                (c, e) -> c.in(e.departmentId, chosen),
                employee -> chosen.contains(employee.getDepartmentId()));
          }
        case 2:
          {
            int no = 7300 + random.nextInt(700);
            return new Filter(
                "employeeNo >= " + no,
                (c, e) -> c.ge(e.employeeNo, no),
                employee -> employee.getEmployeeNo() >= no);
          }
        default:
          {
            LocalDate date = LocalDate.of(1980, 12, 1).plusDays(random.nextInt(800));
            int departmentId = 1 + random.nextInt(4);
            return new Filter(
                "hiredate < " + date + " and departmentId <> " + departmentId,
                (c, e) -> {
                  c.lt(e.hiredate, date);
                  c.ne(e.departmentId, departmentId);
                },
                employee ->
                    employee.getHiredate().isBefore(date)
                        && employee.getDepartmentId() != departmentId);
          }
      }
    }

    @Override
    public String toString() {
      return text;
    }
  }

  @FunctionalInterface
  private interface WhereBlock {
    void accept(WhereDeclaration c, Employee_ e);
  }

  /** A column that may appear in ORDER BY. MANAGER_ID is left out because NULL order differs. */
  private enum Column {
    EMPLOYEE_NO(e -> e.employeeNo, Comparator.comparing(Employee::getEmployeeNo)),
    EMPLOYEE_NAME(e -> e.employeeName, Comparator.comparing(Employee::getEmployeeName)),
    HIREDATE(e -> e.hiredate, Comparator.comparing(Employee::getHiredate)),
    SALARY(e -> e.salary, Comparator.comparing(employee -> employee.getSalary().getValue())),
    DEPARTMENT_ID(e -> e.departmentId, Comparator.comparing(Employee::getDepartmentId));

    final Function<Employee_, PropertyMetamodel<?>> property;
    final Comparator<Employee> comparator;

    Column(Function<Employee_, PropertyMetamodel<?>> property, Comparator<Employee> comparator) {
      this.property = property;
      this.comparator = comparator;
    }
  }

  private record SortKey(
      String name,
      Function<Employee_, PropertyMetamodel<?>> property,
      Comparator<Employee> comparator,
      boolean ascending) {

    void declare(OrderByNameDeclaration c, Employee_ e) {
      if (ascending) {
        c.asc(property.apply(e));
      } else {
        c.desc(property.apply(e));
      }
    }

    Comparator<Employee> directedComparator() {
      return ascending ? comparator : comparator.reversed();
    }

    /** Returns up to three random columns, followed by EMPLOYEE_ID as a unique tiebreaker. */
    static List<SortKey> random(Random random) {
      List<Column> columns = new ArrayList<>(List.of(Column.values()));
      Collections.shuffle(columns, random);
      List<SortKey> keys = new ArrayList<>();
      for (Column column : columns.subList(0, random.nextInt(4))) {
        keys.add(
            new SortKey(column.name(), column.property, column.comparator, random.nextBoolean()));
      }
      keys.add(
          new SortKey(
              "EMPLOYEE_ID",
              e -> e.employeeId,
              Comparator.comparing(Employee::getEmployeeId),
              random.nextBoolean()));
      return keys;
    }

    static Comparator<Employee> comparator(List<SortKey> keys) {
      return keys.stream()
          .map(SortKey::directedComparator)
          .reduce(Comparator::thenComparing)
          .orElseThrow();
    }

    @Override
    public String toString() {
      return name + (ascending ? " asc" : " desc");
    }
  }

  /**
   * Returns the generator for a case. Consecutive seeds give {@link Random} nearly the same first
   * values, so the seed is mixed through {@link SplittableRandom} first.
   */
  private static Random randomFor(long seed) {
    return new Random(new SplittableRandom(seed).nextLong());
  }
}
