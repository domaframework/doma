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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.seasar.doma.it.IntegrationTestEnvironment;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.criteria.QueryDsl;

/**
 * Property tests for {@code onDuplicateKeyUpdate()} and {@code onDuplicateKeyIgnore()} in the
 * Criteria API.
 *
 * <p>Each repetition draws a random sequence of inserts and upserts on the DEPARTMENT table, with
 * IDs that often collide with existing rows, from a seed derived from {@link #BASE_SEED} and the
 * repetition number. It applies the same operations to an in-memory map, and checks that the table
 * ends up with the same rows as the map. The seeds are fixed, so a failure reproduces on every run;
 * the assertion message shows the seed and the operations.
 *
 * <p>The tests use JUnit's {@code @RepeatedTest} rather than jqwik, so that {@link
 * IntegrationTestEnvironment} resets the data and opens a transaction for each case, as it does for
 * every other integration test.
 */
@ExtendWith(IntegrationTestEnvironment.class)
public class QueryDslUpsertPropertyTest {

  private static final long BASE_SEED = 0x5EED_0002L;

  /** IDs 1 to 4 exist when a test starts, so about half of the drawn IDs are duplicates. */
  private static final int MAX_ID = 8;

  private static final int MAX_OPERATIONS = 8;

  private static final int MAX_ROWS_PER_STATEMENT = 4;

  /** No empty string: Oracle stores it as NULL. */
  private static final List<String> NAMES =
      Collections.unmodifiableList(Arrays.asList("PLANNING", "DEVELOPMENT", "SUPPORT", null));

  private static final List<String> LOCATIONS =
      Collections.unmodifiableList(Arrays.asList("TOKYO", "KYOTO", "OSAKA", null));

  private final QueryDsl dsl;

  public QueryDslUpsertPropertyTest(Config config) {
    this.dsl = new QueryDsl(Objects.requireNonNull(config));
  }

  private enum Action {
    INSERT,
    UPSERT_UPDATE,
    UPSERT_IGNORE
  }

  private enum Shape {
    SINGLE,
    BATCH,
    MULTI
  }

  private record Row(
      Integer departmentId,
      Integer departmentNo,
      String departmentName,
      String location,
      Integer version) {

    static Row of(Department department) {
      return new Row(
          department.getDepartmentId(),
          department.getDepartmentNo(),
          department.getDepartmentName(),
          department.getLocation(),
          department.getVersion());
    }
  }

  @RepeatedTest(value = 40, name = RepeatedTest.LONG_DISPLAY_NAME)
  void upsert(RepetitionInfo info) {
    long seed = BASE_SEED + info.getCurrentRepetition();
    Random random = new Random(seed);
    Department_ d = new Department_();

    Map<Integer, Row> model = new TreeMap<>();
    for (Department department : dsl.from(d).fetch()) {
      model.put(department.getDepartmentId(), Row.of(department));
    }
    // DEPARTMENT_NO is unique too. Give every row a fresh number, so that the only key that can
    // collide is the primary key. The existing rows use 10 to 40, and at most
    // MAX_OPERATIONS * MAX_ROWS_PER_STATEMENT (32) rows are added, so the numbers stay within
    // 100 to 131 and fit Oracle's NUMERIC(3).
    int nextDepartmentNo = 100;
    List<String> log = new ArrayList<>();
    log.add("seed=" + seed);

    int operations = 1 + random.nextInt(MAX_OPERATIONS);
    for (int i = 0; i < operations; i++) {
      Action action = Action.values()[random.nextInt(Action.values().length)];
      Shape shape = Shape.values()[random.nextInt(Shape.values().length)];
      List<Integer> ids = randomIds(random, action, shape, model);
      if (ids.isEmpty()) {
        continue;
      }
      List<Department> departments = new ArrayList<>();
      for (Integer id : ids) {
        Department department = new Department();
        department.setDepartmentId(id);
        department.setDepartmentNo(nextDepartmentNo++);
        department.setDepartmentName(NAMES.get(random.nextInt(NAMES.size())));
        department.setLocation(LOCATIONS.get(random.nextInt(LOCATIONS.size())));
        departments.add(department);
      }
      log.add(action + " " + shape + " " + ids);

      int count = execute(d, action, shape, departments);

      // Apply the rows in order, as a batch does. A row that a later row of the same batch
      // collides with has already been inserted by then.
      int inserted = 0;
      for (Department department : departments) {
        Integer id = department.getDepartmentId();
        if (!model.containsKey(id)) {
          inserted++;
          model.put(id, Row.of(department));
        } else if (action == Action.UPSERT_UPDATE) {
          model.put(id, Row.of(department));
        }
      }
      // Only an ignored duplicate has the same update count on every database: MySQL counts an
      // updated row as 2, or as 0 when no value changes.
      if (action == Action.UPSERT_IGNORE) {
        assertEquals(inserted, count, () -> "update count of the last operation in " + log);
      }
    }

    List<Row> actual =
        dsl.from(d).orderBy(c -> c.asc(d.departmentId)).fetch().stream().map(Row::of).toList();
    assertEquals(List.copyOf(model.values()), actual, () -> String.join("\n", log));
  }

  /**
   * Draws the IDs for one statement.
   *
   * <p>A plain insert only uses IDs that are not in the table, because a duplicate would fail. A
   * multi-row insert uses distinct IDs: PostgreSQL and SQL Server reject an upsert that affects the
   * same row twice in one statement, and that is the database's rule, not Doma's. A batch may
   * repeat an ID, because it runs one statement per row.
   */
  private static List<Integer> randomIds(
      Random random, Action action, Shape shape, Map<Integer, Row> model) {
    int size = shape == Shape.SINGLE ? 1 : 1 + random.nextInt(MAX_ROWS_PER_STATEMENT);
    List<Integer> candidates =
        new ArrayList<>(
            IntStream.rangeClosed(1, MAX_ID)
                .boxed()
                .filter(id -> action != Action.INSERT || !model.containsKey(id))
                .toList());
    if (action == Action.INSERT || shape == Shape.MULTI) {
      Collections.shuffle(candidates, random);
      return List.copyOf(candidates.subList(0, Math.min(size, candidates.size())));
    }
    List<Integer> ids = new ArrayList<>();
    for (int i = 0; i < size; i++) {
      ids.add(candidates.get(random.nextInt(candidates.size())));
    }
    return ids;
  }

  /** Runs one statement and returns the total update count. */
  private int execute(Department_ d, Action action, Shape shape, List<Department> departments) {
    switch (shape) {
      case SINGLE:
        {
          var statement = dsl.insert(d).single(departments.get(0));
          return switch (action) {
            case INSERT -> statement.execute().getCount();
            case UPSERT_UPDATE -> statement.onDuplicateKeyUpdate().execute().getCount();
            case UPSERT_IGNORE -> statement.onDuplicateKeyIgnore().execute().getCount();
          };
        }
      case BATCH:
        {
          var statement = dsl.insert(d).batch(departments);
          int[] counts =
              switch (action) {
                case INSERT -> statement.execute().getCounts();
                case UPSERT_UPDATE -> statement.onDuplicateKeyUpdate().execute().getCounts();
                case UPSERT_IGNORE -> statement.onDuplicateKeyIgnore().execute().getCounts();
              };
          return IntStream.of(counts).sum();
        }
      default:
        {
          var statement = dsl.insert(d).multi(departments);
          return switch (action) {
            case INSERT -> statement.execute().getCount();
            case UPSERT_UPDATE -> statement.onDuplicateKeyUpdate().execute().getCount();
            case UPSERT_IGNORE -> statement.onDuplicateKeyIgnore().execute().getCount();
          };
        }
    }
  }
}
