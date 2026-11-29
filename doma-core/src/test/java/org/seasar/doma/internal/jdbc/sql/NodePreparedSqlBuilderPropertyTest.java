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
package org.seasar.doma.internal.jdbc.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tag;
import net.jqwik.api.Tuple;
import net.jqwik.api.statistics.Statistics;
import org.seasar.doma.internal.expr.ExpressionEvaluator;
import org.seasar.doma.internal.expr.Value;
import org.seasar.doma.internal.jdbc.mock.MockConfig;
import org.seasar.doma.jdbc.PreparedSql;
import org.seasar.doma.jdbc.SqlBuildException;
import org.seasar.doma.jdbc.SqlKind;
import org.seasar.doma.jdbc.SqlLogType;
import org.seasar.doma.jdbc.SqlNode;

/**
 * Property-based tests for building SQL from a template with {@link SqlParser} and {@link
 * NodePreparedSqlBuilder}.
 *
 * <p>The templates are generated from a small grammar of clauses, conditions, and directives, so
 * that they always parse. The variables {@code a}, {@code b}, and {@code list} take values of the
 * types that the directives handle in different ways, including null, empty and null lists, arrays,
 * and values that cannot be bound.
 *
 * <p>Each property runs with a fixed seed in {@code ./gradlew :doma-core:test} and with a new seed
 * in {@code ./gradlew :doma-core:exploratoryTest}, as described in {@code
 * SqlTokenizerPropertyTest}. When an exploratory run fails, add the shrunk sample to {@code
 * SqlParserTest} as a regression case before fixing the bug.
 */
class NodePreparedSqlBuilderPropertyTest {

  private static final String EXPLORATORY = "exploratory";

  private static final String SEED = "20261129";

  private static final int TRIES = 500;

  private static final int EXPLORATORY_TRIES = 10_000;

  private static final MockConfig CONFIG = new MockConfig();

  /** An AND or OR that the builder should have removed, next to a keyword or a parenthesis. */
  private static final Pattern DANGLING_OPERATOR =
      Pattern.compile("(where|having|\\()\\s+(and|or)\\b|\\b(and|or)\\s*(\\)|$)");

  /** A WHERE or ORDER BY clause that the builder should have removed, because it is empty. */
  private static final Pattern EMPTY_CLAUSE = Pattern.compile("\\b(where|order by)( for update)?$");

  // ---------------------------------------------------------------------------------------------
  // Properties

  /**
   * Building either succeeds or throws a {@link SqlBuildException}. When it succeeds, the SQL has
   * one "?" for each bind parameter, no AND or OR is left at the start or end of a condition, and
   * no empty WHERE or ORDER BY clause is left.
   */
  @Property(tries = TRIES, seed = SEED)
  void buildsWellFormedSql(
      @ForAll("template") String template,
      @ForAll("scalar") Value a,
      @ForAll("scalar") Value b,
      @ForAll("sequence") Value list) {
    checkBuild(template, a, b, list);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void buildsWellFormedSql_exploratory(
      @ForAll("template") String template,
      @ForAll("scalar") Value a,
      @ForAll("scalar") Value b,
      @ForAll("sequence") Value list) {
    checkBuild(template, a, b, list);
  }

  // ---------------------------------------------------------------------------------------------
  // Checks

  private static void checkBuild(String template, Value a, Value b, Value list) {
    // The grammar produces only templates that parse
    SqlNode node = new SqlParser(template).parse();
    ExpressionEvaluator evaluator =
        new ExpressionEvaluator(
            CONFIG.getDialect().getExpressionFunctions(), CONFIG.getClassHelper());
    evaluator.add("a", a);
    evaluator.add("b", b);
    evaluator.add("list", list);
    NodePreparedSqlBuilder builder =
        new NodePreparedSqlBuilder(
            CONFIG, SqlKind.SELECT, "dummyPath", evaluator, SqlLogType.FORMATTED);
    PreparedSql sql;
    try {
      sql = builder.build(node, Function.identity());
    } catch (SqlBuildException e) {
      Statistics.label("outcome").collect(e.getMessageResource().getCode());
      checkMostlyBuilt();
      return;
    }
    Statistics.label("outcome").collect("ok");
    String rawSql = sql.getRawSql();
    long placeholders = rawSql.chars().filter(c -> c == '?').count();
    assertEquals(placeholders, sql.getParameters().size(), rawSql);
    String normalized = rawSql.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    assertFalse(DANGLING_OPERATOR.matcher(normalized).find(), rawSql);
    assertFalse(EMPTY_CLAUSE.matcher(normalized).find(), rawSql);
    checkMostlyBuilt();
  }

  /** Make sure that most templates are built, so that the checks on the SQL run. */
  private static void checkMostlyBuilt() {
    Statistics.label("outcome").coverage(c -> c.check("ok").percentage(p -> p > 50.0));
  }

  // ---------------------------------------------------------------------------------------------
  // Generators

  @Provide
  Arbitrary<String> template() {
    Arbitrary<String> where = conditions(3, false, true).map(c -> " where " + c);
    Arbitrary<String> orderBy =
        Arbitraries.of(
            "",
            " order by x",
            " order by /*%if a != null*/x/*%end*/",
            " order by /*#b*/x",
            " order by x /*%if b != null*/, y/*%end*/");
    return Combinators.combine(
            Arbitraries.of("select * from t", "select x, /*a*/1 from t"),
            Arbitraries.oneOf(Arbitraries.just(""), where),
            orderBy,
            Arbitraries.of("", " for update"))
        .as((select, w, o, f) -> select + w + o + f);
  }

  /**
   * Conditions joined by AND or OR, following the documented convention: a condition that a
   * directive may leave out carries its own AND or OR inside the directive, as in {@code x = 1
   * /*%if a != null*}{@code / and y = 2 /*%end*}{@code /}. Only the first condition may be left out
   * without an operator, and then the builder removes the operator that follows.
   *
   * @param depth how deep conditions may nest
   * @param inLoop whether the loop variable {@code e} is available
   * @param firstOptional whether the first condition may be left out, which is not the case right
   *     after an operator
   */
  private Arbitrary<String> conditions(int depth, boolean inLoop, boolean firstOptional) {
    Arbitrary<String> first =
        depth == 0 || !firstOptional
            ? required(depth, inLoop)
            : Arbitraries.frequencyOf(
                Tuple.of(3, required(depth, inLoop)),
                Tuple.of(2, optional(depth, inLoop, "")),
                Tuple.of(1, loop(depth)));
    Arbitrary<String> rest =
        depth == 0
            ? Arbitraries.of(" and ", " or ").flatMap(op -> predicate(inLoop).map(c -> op + c))
            : Arbitraries.frequencyOf(
                Tuple.of(
                    2,
                    Combinators.combine(
                            Arbitraries.of(" and ", " or ", "\nAND "), required(depth, inLoop))
                        .as((op, c) -> op + c)),
                Tuple.of(
                    3,
                    Arbitraries.of("and ", "or ")
                        .flatMap(op -> optional(depth, inLoop, op).map(c -> " " + c))));
    return Combinators.combine(first, rest.list().ofMaxSize(3))
        .as((f, r) -> f + String.join("", r));
  }

  /** A condition that is always in the SQL. */
  private Arbitrary<String> required(int depth, boolean inLoop) {
    if (depth == 0) {
      return predicate(inLoop);
    }
    Arbitrary<String> sub = Arbitraries.lazy(() -> conditions(depth - 1, inLoop, false));
    if (depth == 1) {
      return Arbitraries.frequencyOf(
          Tuple.of(3, predicate(inLoop)), Tuple.of(1, sub.map(c -> "(" + c + ")")));
    }
    // The first condition in parentheses may be left out, and then the builder removes the
    // operator after "(". A required condition follows, so that the parentheses are never empty.
    Arbitrary<String> optionalFirst =
        Combinators.combine(
                Arbitraries.lazy(() -> optional(depth - 1, inLoop, "")),
                Arbitraries.of(" and ", " or "),
                sub)
            .as((o, op, c) -> "(" + o + op + c + ")");
    return Arbitraries.frequencyOf(
        Tuple.of(3, predicate(inLoop)),
        Tuple.of(1, sub.map(c -> "(" + c + ")")),
        Tuple.of(1, optionalFirst));
  }

  /** A condition in a condition directive, with the operator {@code op} inside each branch. */
  private Arbitrary<String> optional(int depth, boolean inLoop, String op) {
    Arbitrary<String> sub = Arbitraries.lazy(() -> conditions(depth - 1, inLoop, op.isEmpty()));
    Arbitrary<String> elseif =
        Arbitraries.oneOf(
            Arbitraries.just(""),
            Combinators.combine(expression(inLoop), sub)
                .as((e, c) -> "/*%elseif " + e + "*/" + op + c));
    Arbitrary<String> otherwise =
        Arbitraries.oneOf(Arbitraries.just(""), sub.map(c -> "/*%else*/" + op + c));
    return Combinators.combine(expression(inLoop), sub, elseif, otherwise)
        .as((e, c, ei, el) -> "/*%if " + e + "*/" + op + c + ei + el + "/*%end*/");
  }

  /** A loop over {@code list} that joins its conditions with OR. */
  private Arbitrary<String> loop(int depth) {
    return Arbitraries.lazy(() -> conditions(depth - 1, true, false))
        .map(c -> "/*%for e : list*/(" + c + ")/*%if e_has_next*/ or /*%end*//*%end*/");
  }

  private Arbitrary<String> predicate(boolean inLoop) {
    Arbitrary<String> common =
        Arbitraries.of(
            "x = 1",
            "x = /*a*/1",
            "x = /*b*/'s'",
            "x = /*^a*/0",
            "x like /*@prefix(b)*/'s'",
            "x in /*list*/(1, 2)",
            "x in /*a*/(1)",
            "x is null",
            "/*#b*/ = 1",
            "exists (select 1 from u where u.x = /*a*/0)");
    if (!inLoop) {
      return common;
    }
    return Arbitraries.oneOf(
        common, Arbitraries.of("y = /*e*/0", "y = /*e_index*/0", "y in /*e*/(1)"));
  }

  private Arbitrary<String> expression(boolean inLoop) {
    Arbitrary<String> common =
        Arbitraries.of(
            "a != null",
            "a == null",
            "b != null",
            "list != null",
            "true",
            "false",
            "a",
            "@isNotEmpty(b)",
            "list.size() > 1");
    if (!inLoop) {
      return common;
    }
    return Arbitraries.oneOf(common, Arbitraries.of("e != null", "e_index > 0", "e_has_next"));
  }

  /**
   * A value for {@code a} or {@code b}. Values that the directives reject, such as a string with a
   * quotation mark in a literal variable or a value that cannot be bound, are less frequent, so
   * that most templates are built.
   */
  @Provide
  Arbitrary<Value> scalar() {
    Arbitrary<Value> accepted =
        Arbitraries.of(
            new Value(String.class, null),
            new Value(String.class, "x"),
            new Value(String.class, "%_"),
            new Value(String.class, ""),
            new Value(int.class, 1),
            new Value(Integer.class, null),
            new Value(boolean.class, true),
            new Value(BigDecimal.class, BigDecimal.ONE));
    Arbitrary<Value> rejected =
        Arbitraries.of(
            new Value(String.class, "it's"),
            new Value(String.class, "a;b"),
            new Value(List.class, List.of(1, 2)),
            new Value(Object.class, new Object()));
    return Arbitraries.frequencyOf(Tuple.of(6, accepted), Tuple.of(1, rejected));
  }

  /** A value for {@code list}, which the IN lists and the loops use. */
  @Provide
  Arbitrary<Value> sequence() {
    Arbitrary<Value> accepted =
        Arbitraries.of(
            new Value(List.class, List.of(1, 2)),
            new Value(List.class, List.of()),
            new Value(List.class, List.of("a", "b", "c")),
            new Value(int[].class, new int[] {1, 2}),
            new Value(String[].class, new String[] {"a"}));
    Arbitrary<Value> rejected =
        Arbitraries.of(
            new Value(List.class, null),
            new Value(int[].class, null),
            new Value(List.class, Arrays.asList(1, null)),
            new Value(List.class, List.of(List.of(1), List.of())),
            new Value(String.class, "x"));
    return Arbitraries.frequencyOf(Tuple.of(6, accepted), Tuple.of(1, rejected));
  }
}
