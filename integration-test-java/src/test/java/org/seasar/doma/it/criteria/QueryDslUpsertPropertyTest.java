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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import org.seasar.doma.it.IntegrationTestEnvironment;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.criteria.QueryDsl;
import org.seasar.doma.jdbc.dialect.Dialect;

/**
 * Property tests for {@code onDuplicateKeyUpdate()} and {@code onDuplicateKeyIgnore()} in the
 * Criteria API.
 *
 * <p>Each repetition draws a random sequence of inserts and upserts, with keys that often collide
 * with existing rows, from a seed derived from {@link #BASE_SEED} and the repetition number. It
 * applies the same operations to an in-memory map, and checks that the table ends up with the same
 * rows as the map. {@link #upsert} works on DEPARTMENT, where only the primary key can collide.
 * {@link #upsertWithKeys} works on a table with an identity column, and names its unique column
 * with {@code keys(...)}. The seeds are fixed, so a failure reproduces on every run; the assertion
 * message shows the seed and the operations.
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

  private static final List<String> VALUES =
      Collections.unmodifiableList(Arrays.asList("A", "B", "C", null));

  private final Dialect dialect;
  private final QueryDsl dsl;

  public QueryDslUpsertPropertyTest(Config config) {
    Objects.requireNonNull(config);
    this.dialect = config.getDialect();
    this.dsl = new QueryDsl(config);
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

  private record IdentityRow(String uniqueValue, String value) {

    static IdentityRow of(IdentityTable entity) {
      return new IdentityRow(entity.getUniqueValue(), entity.getValue());
    }
  }

  @RepeatedTest(value = 40, name = RepeatedTest.LONG_DISPLAY_NAME)
  void upsert(RepetitionInfo info) {
    long seed = BASE_SEED + info.getCurrentRepetition();
    Random random = randomFor(seed);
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
      List<Integer> ids = randomIds(random, action, shape, model.keySet());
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

      int inserted = 0;
      for (Department department : departments) {
        if (apply(model, action, department.getDepartmentId(), Row.of(department))) {
          inserted++;
        }
      }
      assertCount(action, inserted, count, log);
    }

    List<Row> actual =
        dsl.from(d).orderBy(c -> c.asc(d.departmentId)).fetch().stream().map(Row::of).toList();
    assertEquals(List.copyOf(model.values()), actual, () -> String.join("\n", log));
  }

  /**
   * Like {@link #upsert}, but on a table whose ID is an identity column, so that the rows collide
   * on the unique column UNIQUE_VALUE, which the upserts name with {@code keys(...)}. The generated
   * IDs are not compared, because databases number them differently, for example when MySQL
   * consumes a value for an upsert that updates. Multi-row statements are drawn only where the
   * dialect supports them for an identity column; SQLite, SQL Server and Oracle do not.
   */
  @RepeatedTest(value = 30, name = RepeatedTest.LONG_DISPLAY_NAME)
  void upsertWithKeys(RepetitionInfo info) {
    long seed = BASE_SEED + 1000 + info.getCurrentRepetition();
    Random random = randomFor(seed);
    IdentityTable_ t = new IdentityTable_();
    List<Shape> shapes =
        dialect.supportsAutoIncrementWhenInsertingMultipleRows()
            ? List.of(Shape.values())
            : List.of(Shape.SINGLE, Shape.BATCH);

    Map<String, IdentityRow> model = new TreeMap<>();
    for (IdentityTable entity : dsl.from(t).fetch()) {
      model.put(entity.getUniqueValue(), IdentityRow.of(entity));
    }
    List<String> log = new ArrayList<>();
    log.add("seed=" + seed);

    int operations = 1 + random.nextInt(MAX_OPERATIONS);
    for (int i = 0; i < operations; i++) {
      Action action = Action.values()[random.nextInt(Action.values().length)];
      Shape shape = shapes.get(random.nextInt(shapes.size()));
      Set<Integer> existing =
          IntStream.rangeClosed(1, MAX_ID)
              .filter(n -> model.containsKey(uniqueValue(n)))
              .boxed()
              .collect(Collectors.toSet());
      List<Integer> numbers = randomIds(random, action, shape, existing);
      if (numbers.isEmpty()) {
        continue;
      }
      List<IdentityTable> entities = new ArrayList<>();
      for (Integer n : numbers) {
        IdentityTable entity = new IdentityTable();
        entity.setUniqueValue(uniqueValue(n));
        entity.setValue(VALUES.get(random.nextInt(VALUES.size())));
        entities.add(entity);
      }
      log.add(action + " " + shape + " " + numbers);

      int count = execute(t, action, shape, entities);

      int inserted = 0;
      for (IdentityTable entity : entities) {
        if (apply(model, action, entity.getUniqueValue(), IdentityRow.of(entity))) {
          inserted++;
        }
      }
      assertCount(action, inserted, count, log);
    }

    List<IdentityRow> actual =
        dsl.from(t).fetch().stream()
            .map(IdentityRow::of)
            .sorted(Comparator.comparing(IdentityRow::uniqueValue))
            .toList();
    assertEquals(List.copyOf(model.values()), actual, () -> String.join("\n", log));
  }

  /** Returns the unique value for a drawn number: "K1" to "K8", which sort like the numbers. */
  private static String uniqueValue(int n) {
    return "K" + n;
  }

  /**
   * Applies one row to the model, and returns whether the row is inserted. The rows of a statement
   * are applied in order, as a batch runs them, so a row that collides with an earlier row of the
   * same batch updates or is ignored.
   */
  private static <K, R> boolean apply(Map<K, R> model, Action action, K key, R row) {
    if (!model.containsKey(key)) {
      model.put(key, row);
      return true;
    }
    if (action == Action.UPSERT_UPDATE) {
      model.put(key, row);
    }
    return false;
  }

  /**
   * Checks the update count of a plain insert and of an upsert that ignores duplicates. An upsert
   * that updates is not checked, because the count differs: MySQL counts an updated row as 2, or as
   * 0 when no value changes.
   */
  private static void assertCount(Action action, int inserted, int count, List<String> log) {
    if (action != Action.UPSERT_UPDATE) {
      assertEquals(inserted, count, () -> "update count of the last operation in " + log);
    }
  }

  /**
   * Draws the keys for one statement, as numbers from 1 to {@link #MAX_ID}.
   *
   * <p>A plain insert only uses keys that are not in the table, because a duplicate would fail. A
   * multi-row insert uses distinct keys: PostgreSQL and SQL Server reject an upsert that affects
   * the same row twice in one statement, and that is the database's rule, not Doma's. A batch may
   * repeat a key, because it runs one statement per row.
   */
  private static List<Integer> randomIds(
      Random random, Action action, Shape shape, Set<Integer> existing) {
    int size = shape == Shape.SINGLE ? 1 : 1 + random.nextInt(MAX_ROWS_PER_STATEMENT);
    List<Integer> candidates =
        new ArrayList<>(
            IntStream.rangeClosed(1, MAX_ID)
                .boxed()
                .filter(id -> action != Action.INSERT || !existing.contains(id))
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

  /** Runs one statement on DEPARTMENT and returns the total update count. */
  private int execute(Department_ d, Action action, Shape shape, List<Department> departments) {
    return switch (shape) {
      case SINGLE -> {
        var statement = dsl.insert(d).single(departments.get(0));
        yield switch (action) {
          case INSERT -> statement.execute().getCount();
          case UPSERT_UPDATE -> statement.onDuplicateKeyUpdate().execute().getCount();
          case UPSERT_IGNORE -> statement.onDuplicateKeyIgnore().execute().getCount();
        };
      }
      case BATCH -> {
        var statement = dsl.insert(d).batch(departments);
        int[] counts =
            switch (action) {
              case INSERT -> statement.execute().getCounts();
              case UPSERT_UPDATE -> statement.onDuplicateKeyUpdate().execute().getCounts();
              case UPSERT_IGNORE -> statement.onDuplicateKeyIgnore().execute().getCounts();
            };
        yield IntStream.of(counts).sum();
      }
      case MULTI -> {
        var statement = dsl.insert(d).multi(departments);
        yield switch (action) {
          case INSERT -> statement.execute().getCount();
          case UPSERT_UPDATE -> statement.onDuplicateKeyUpdate().execute().getCount();
          case UPSERT_IGNORE -> statement.onDuplicateKeyIgnore().execute().getCount();
        };
      }
    };
  }

  /** Runs one statement on the identity table, keyed by UNIQUE_VALUE, and returns the count. */
  private int execute(IdentityTable_ t, Action action, Shape shape, List<IdentityTable> entities) {
    return switch (shape) {
      case SINGLE -> {
        var statement = dsl.insert(t).single(entities.get(0));
        yield switch (action) {
          case INSERT -> statement.execute().getCount();
          case UPSERT_UPDATE ->
              statement.onDuplicateKeyUpdate().keys(t.uniqueValue).execute().getCount();
          case UPSERT_IGNORE ->
              statement.onDuplicateKeyIgnore().keys(t.uniqueValue).execute().getCount();
        };
      }
      case BATCH -> {
        var statement = dsl.insert(t).batch(entities);
        int[] counts =
            switch (action) {
              case INSERT -> statement.execute().getCounts();
              case UPSERT_UPDATE ->
                  statement.onDuplicateKeyUpdate().keys(t.uniqueValue).execute().getCounts();
              case UPSERT_IGNORE ->
                  statement.onDuplicateKeyIgnore().keys(t.uniqueValue).execute().getCounts();
            };
        yield IntStream.of(counts).sum();
      }
      case MULTI -> {
        var statement = dsl.insert(t).multi(entities);
        yield switch (action) {
          case INSERT -> statement.execute().getCount();
          case UPSERT_UPDATE ->
              statement.onDuplicateKeyUpdate().keys(t.uniqueValue).execute().getCount();
          case UPSERT_IGNORE ->
              statement.onDuplicateKeyIgnore().keys(t.uniqueValue).execute().getCount();
        };
      }
    };
  }

  /**
   * Returns the generator for a case. Consecutive seeds give {@link Random} nearly the same first
   * values, so the seed is mixed through {@link SplittableRandom} first.
   */
  private static Random randomFor(long seed) {
    return new Random(new SplittableRandom(seed).nextLong());
  }
}
