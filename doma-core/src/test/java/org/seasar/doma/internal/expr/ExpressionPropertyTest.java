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
package org.seasar.doma.internal.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.seasar.doma.internal.expr.ExpressionTokenType.EOE;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tag;
import net.jqwik.api.Tuple;
import net.jqwik.api.statistics.Statistics;
import org.seasar.doma.internal.expr.node.ExpressionNode;
import org.seasar.doma.jdbc.ClassHelper;
import org.seasar.doma.jdbc.dialect.StandardDialect;

/**
 * Property-based tests for {@link ExpressionTokenizer}, {@link ExpressionParser}, and {@link
 * ExpressionEvaluator}, which handle the expressions in SQL directives such as {@code %if}.
 *
 * <p>The annotation processor parses every expression in a SQL file at compile time and reports an
 * {@link ExpressionException} as a compile error. Any other exception crashes the processor, so the
 * properties check that no other exception is thrown, and that the column in the error message is a
 * position in the expression.
 *
 * <p>Each property runs with a fixed seed in {@code ./gradlew :doma-core:test} and with a new seed
 * in {@code ./gradlew :doma-core:exploratoryTest}, as described in {@code
 * SqlTokenizerPropertyTest}. When an exploratory run fails, add the shrunk sample to {@code
 * ExpressionTokenizerTest}, {@code ExpressionParserTest}, or {@code ExpressionExceptionTest} as a
 * regression case before fixing the bug.
 */
class ExpressionPropertyTest {

  private static final String EXPLORATORY = "exploratory";

  private static final String SEED = "20261129";

  private static final int TRIES = 500;

  private static final int EXPLORATORY_TRIES = 10_000;

  // ---------------------------------------------------------------------------------------------
  // Properties

  /**
   * Whenever tokenizing succeeds, it is lossless: the tokens concatenate to the expression, and no
   * token is empty or has no type.
   */
  @Property(tries = TRIES, seed = SEED)
  void tokensConcatenateToExpression(@ForAll("expressionFragments") String expression) {
    checkLosslessWhenSucceeded(expression);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void tokensConcatenateToExpression_exploratory(@ForAll("expressionFragments") String expression) {
    checkLosslessWhenSucceeded(expression);
  }

  /**
   * Parsing either succeeds or throws an {@link ExpressionException} that points to a column of the
   * expression. It never fails with another exception.
   */
  @Property(tries = TRIES, seed = SEED)
  void onlyExpressionExceptionsAreThrownByParser(@ForAll("expressionFragments") String expression) {
    checkParse(expression);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void onlyExpressionExceptionsAreThrownByParser_exploratory(
      @ForAll("expressionFragments") String expression) {
    checkParse(expression);
  }

  /** The same as {@link #onlyExpressionExceptionsAreThrownByParser}, for any string. */
  @Property(tries = TRIES, seed = SEED)
  void onlyExpressionExceptionsAreThrownByParser_anyString(@ForAll String expression) {
    checkParse(expression);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void onlyExpressionExceptionsAreThrownByParser_anyString_exploratory(@ForAll String expression) {
    checkParse(expression);
  }

  /**
   * Evaluating a well-formed expression with operands of any type, including null, NaN, and the
   * extreme values, either succeeds or throws an {@link ExpressionException} that points to a
   * column of the expression.
   */
  @Property(tries = TRIES, seed = SEED)
  void onlyExpressionExceptionsAreThrownByEvaluator(
      @ForAll("wellFormedExpression") String expression,
      @ForAll("operand") Value a,
      @ForAll("operand") Value b) {
    checkEvaluate(expression, a, b);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void onlyExpressionExceptionsAreThrownByEvaluator_exploratory(
      @ForAll("wellFormedExpression") String expression,
      @ForAll("operand") Value a,
      @ForAll("operand") Value b) {
    checkEvaluate(expression, a, b);
  }

  /**
   * Putting an expression in parentheses does not change its outcome, and moves the column of an
   * error by exactly one. This checks that the columns of errors inside nested parentheses refer to
   * the whole expression.
   */
  @Property(tries = TRIES, seed = SEED)
  void parenthesesMoveErrorColumnByOne(
      @ForAll("wellFormedExpression") String expression,
      @ForAll("operand") Value a,
      @ForAll("operand") Value b) {
    checkParentheses(expression, a, b);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void parenthesesMoveErrorColumnByOne_exploratory(
      @ForAll("wellFormedExpression") String expression,
      @ForAll("operand") Value a,
      @ForAll("operand") Value b) {
    checkParentheses(expression, a, b);
  }

  // ---------------------------------------------------------------------------------------------
  // Checks

  private static void checkLosslessWhenSucceeded(String expression) {
    List<String> tokens = null;
    try {
      tokens = tokenize(expression);
      Statistics.label("outcome").collect("ok");
    } catch (ExpressionException e) {
      Statistics.label("outcome").collect("error");
    }
    if (tokens != null) {
      List<String> t = tokens;
      assertEquals(expression, String.join("", t), t::toString);
      t.forEach(token -> assertFalse(token.isEmpty(), t::toString));
    }
    // Make sure that the generator does not produce mostly malformed expressions
    Statistics.label("outcome").coverage(c -> c.check("ok").percentage(p -> p > 50.0));
  }

  private static void checkParse(String expression) {
    try {
      new ExpressionParser(expression).parse();
    } catch (ExpressionException e) {
      checkLocation(expression, e);
    }
  }

  private static void checkEvaluate(String expression, Value a, Value b) {
    ExpressionNode node;
    try {
      node = new ExpressionParser(expression).parse();
    } catch (ExpressionException e) {
      checkLocation(expression, e);
      Statistics.label("outcome").collect("parse error");
      checkMostlyParsed();
      return;
    }
    ExpressionEvaluator evaluator =
        new ExpressionEvaluator(
            new StandardDialect().getExpressionFunctions(), new ClassHelper() {});
    evaluator.add("a", a);
    evaluator.add("b", b);
    try {
      evaluator.evaluate(node);
      Statistics.label("outcome").collect("ok");
    } catch (ExpressionException e) {
      checkLocation(expression, e);
      Statistics.label("outcome").collect(e.getMessageResource().getCode());
    }
    checkMostlyParsed();
  }

  private static void checkParentheses(String expression, Value a, Value b) {
    Outcome outcome = evaluate(expression, a, b);
    Outcome parenthesized = evaluate("(" + expression + ")", a, b);
    Statistics.label("outcome").collect(outcome.code());
    Outcome expected =
        outcome.code().equals("ok") ? outcome : new Outcome(outcome.code(), outcome.column() + 1);
    assertEquals(expected, parenthesized);
  }

  /** Make sure that most expressions reach the evaluator, and that many of them succeed. */
  private static void checkMostlyParsed() {
    Statistics.label("outcome")
        .coverage(
            c -> {
              c.check("parse error").percentage(p -> p < 20.0);
              c.check("ok").percentage(p -> p > 20.0);
            });
  }

  /** Every DOMA30xx message starts with the expression {0} and the column {1}. */
  private static void checkLocation(String expression, ExpressionException e) {
    Object[] args = (Object[]) e.getArgs();
    assertEquals(expression, args[0], e::toString);
    assertTrue(args[1] instanceof Integer, e::toString);
    int column = (Integer) args[1];
    assertTrue(0 <= column && column <= expression.length(), e::toString);
  }

  // ---------------------------------------------------------------------------------------------
  // Generators

  /** Well-formed and malformed fragments placed next to each other. */
  @Provide
  Arbitrary<String> expressionFragments() {
    Arbitrary<String> fragment =
        Arbitraries.frequencyOf(
            Tuple.of(4, primary()),
            Tuple.of(3, operator()),
            Tuple.of(2, whitespace()),
            Tuple.of(1, junk()));
    return fragment.list().ofMaxSize(12).map(list -> String.join("", list));
  }

  /** An expression built from the grammar, with operands "a" and "b" among others. */
  @Provide
  Arbitrary<String> wellFormedExpression() {
    return expression(3);
  }

  /** A variable value of a type that the operators handle in different ways. */
  @Provide
  Arbitrary<Value> operand() {
    return Arbitraries.oneOf(
        Arbitraries.of(0, 1, -1, Integer.MAX_VALUE, Integer.MIN_VALUE)
            .map(v -> new Value(int.class, v)),
        Arbitraries.of(0L, 3L, Long.MAX_VALUE, Long.MIN_VALUE).map(v -> new Value(Long.class, v)),
        Arbitraries.of((short) 2, Short.MIN_VALUE).map(v -> new Value(short.class, v)),
        Arbitraries.of((byte) 2, Byte.MAX_VALUE).map(v -> new Value(Byte.class, v)),
        Arbitraries.of(
                0.0, 0.5, -0.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)
            .map(v -> new Value(double.class, v)),
        Arbitraries.of(0.5f, Float.NaN, Float.POSITIVE_INFINITY)
            .map(v -> new Value(Float.class, v)),
        Arbitraries.of(BigDecimal.ZERO, new BigDecimal("1.25"), new BigDecimal("1E+3"))
            .map(v -> new Value(BigDecimal.class, v)),
        Arbitraries.of(BigInteger.ZERO, BigInteger.TEN.pow(30))
            .map(v -> new Value(BigInteger.class, v)),
        Arbitraries.of("", " ", "abc", "a%_").map(v -> new Value(String.class, v)),
        Arbitraries.of('a', '%').map(v -> new Value(char.class, v)),
        Arbitraries.of(true, false).map(v -> new Value(boolean.class, v)),
        Arbitraries.of(String.class, Integer.class, Boolean.class, Object.class)
            .map(type -> new Value(type, null)),
        Arbitraries.just(new Value(Object.class, new Object())),
        Arbitraries.just(new Value(List.class, List.of(1, 2))));
  }

  private Arbitrary<String> expression(int depth) {
    if (depth == 0) {
      return primary();
    }
    Arbitrary<String> sub = Arbitraries.lazy(() -> expression(depth - 1));
    return Arbitraries.frequencyOf(
        Tuple.of(3, primary()),
        Tuple.of(
            4,
            Combinators.combine(sub, binaryOperator(), sub, whitespace(), whitespace())
                .as((l, op, r, ws1, ws2) -> l + ws1 + op + ws2 + r)),
        Tuple.of(1, sub.map(e -> "(" + e + ")")),
        Tuple.of(1, sub.map(e -> "!(" + e + ")")),
        Tuple.of(
            1,
            Combinators.combine(sub, sub)
                .as((e1, e2) -> "@java.lang.String@format(\"%s%s\", " + e1 + ", " + e2 + ")")));
  }

  /** A literal, a variable, or a field access or a call that the evaluator can resolve. */
  private Arbitrary<String> primary() {
    return Arbitraries.frequencyOf(
        Tuple.of(6, Arbitraries.of("a", "b")),
        Tuple.of(
            4,
            Arbitraries.of(
                "null",
                "true",
                "false",
                "0",
                "1",
                "-1",
                "+2",
                "2147483647",
                "10L",
                "-1L",
                "0.5B",
                "1.5F",
                "2.5D",
                "'a'",
                "\"\"",
                "\"x\"",
                "\"a'b\"")),
        Tuple.of(
            3,
            Arbitraries.of(
                "a.toString()",
                "a.hashCode()",
                "a.equals(b)",
                "a.compareTo(b)",
                "a.length()",
                "a.isEmpty()",
                "a.size()",
                "a.get(0)",
                "a.MAX_VALUE",
                "\"abc\".length()",
                "\"abc\".substring(1, 2)",
                "@isEmpty(a)",
                "@isNotBlank(b)",
                "@prefix(a)",
                "@escape(a, '$')",
                "@roundDownTimePart(a)",
                "@java.lang.Integer@MAX_VALUE",
                "@java.lang.Math@abs(a)",
                "@java.lang.String@valueOf(a)",
                "new java.lang.String(b)",
                "new java.math.BigDecimal(a)")));
  }

  private Arbitrary<String> binaryOperator() {
    return Arbitraries.of("==", "!=", "<", "<=", ">", ">=", "&&", "||", "+", "-", "*", "/", "%");
  }

  private Arbitrary<String> operator() {
    return Arbitraries.oneOf(binaryOperator(), Arbitraries.of("!", "(", ")", ",", ".", "@"));
  }

  private Arbitrary<String> whitespace() {
    return Arbitraries.of("", "", " ", "  ", "\t", "\n", "\r\n", "　");
  }

  /** Fragments that are malformed on their own, or that change the meaning of their neighbors. */
  private Arbitrary<String> junk() {
    return Arbitraries.oneOf(
        Arbitraries.of(
            "'",
            "''",
            "'ab'",
            "\"",
            "\"\\",
            "\"a\\\"b\"",
            "@isEmpty",
            "@java.lang.String",
            "@java.lang.String@",
            "@a.b",
            "@1",
            "a.",
            ".1",
            "1.",
            "1..2",
            "1L2",
            "2147483648",
            "-9223372036854775809L",
            "1e400D",
            "1b",
            "0x1",
            "new",
            "new ",
            "newx",
            "nul",
            "nullx",
            "&",
            "|",
            "=",
            "あ",
            " ",
            "$"),
        Arbitraries.chars().all().map(String::valueOf));
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers

  /** The result of parsing and evaluating an expression: "ok", or a message code and a column. */
  private record Outcome(String code, int column) {}

  private static Outcome evaluate(String expression, Value a, Value b) {
    ExpressionEvaluator evaluator =
        new ExpressionEvaluator(
            new StandardDialect().getExpressionFunctions(), new ClassHelper() {});
    evaluator.add("a", a);
    evaluator.add("b", b);
    try {
      evaluator.evaluate(new ExpressionParser(expression).parse());
      return new Outcome("ok", -1);
    } catch (ExpressionException e) {
      Object[] args = (Object[]) e.getArgs();
      return new Outcome(e.getMessageResource().getCode(), (Integer) args[1]);
    }
  }

  private static List<String> tokenize(String expression) {
    List<String> tokens = new ArrayList<>();
    ExpressionTokenizer tokenizer = new ExpressionTokenizer(expression);
    for (ExpressionTokenType type = tokenizer.next(); type != EOE; type = tokenizer.next()) {
      assertNotNull(type, tokens::toString);
      tokens.add(tokenizer.getToken());
      // Every token has at least one character, so more tokens mean that the tokenizer is stuck
      assertTrue(tokens.size() <= expression.length(), tokens::toString);
    }
    return tokens;
  }
}
