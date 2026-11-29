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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EOF;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EOL;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.WHITESPACE;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenizerTableDrivenTest.concat;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenizerTableDrivenTest.escape;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.Tag;
import net.jqwik.api.Tuple;
import net.jqwik.api.statistics.Statistics;
import org.seasar.doma.internal.jdbc.sql.SqlTokenizerTableDrivenTest.Token;
import org.seasar.doma.jdbc.SqlParseException;
import org.seasar.doma.message.Message;

/**
 * Property-based tests for {@link SqlTokenizer}.
 *
 * <p>Inputs are built from SQL-like fragments rather than from arbitrary characters, so that most
 * of them reach the keyword, comment, quote, and directive branches.
 *
 * <p>Each property runs twice:
 *
 * <ul>
 *   <li>a few hundred tries with a fixed seed, in {@code ./gradlew :doma-core:test}, so that the
 *       result of a pull request does not depend on luck
 *   <li>many tries with a new seed each time, tagged {@value #EXPLORATORY}, in {@code ./gradlew
 *       :doma-core:exploratoryTest}, which a scheduled workflow runs to find inputs that the fixed
 *       seed never tries
 * </ul>
 *
 * <p>When an exploratory run fails, the report shows the seed and the shrunk sample. To replay it,
 * set that seed in the {@code seed} attribute of the failed property. Add the sample to {@code
 * SqlTokenizerTableDrivenTest} as a regression case before fixing the bug.
 */
class SqlTokenizerPropertyTest {

  static final String EXPLORATORY = "exploratory";

  private static final String SEED = "20261129";

  private static final int TRIES = 300;

  private static final int EXPLORATORY_TRIES = 10_000;

  /** The errors that {@link SqlTokenizer} reports for malformed SQL. */
  private static final Set<Message> PARSE_ERRORS =
      Set.of(Message.DOMA2101, Message.DOMA2102, Message.DOMA2119);

  private static final List<String> KEYWORDS =
      List.of(
          "select",
          "set",
          "where",
          "for update",
          "from",
          "order by",
          "or",
          "update",
          "union",
          "intersect",
          "in",
          "and",
          "group by",
          "having",
          "distinct",
          "except",
          "minus",
          "option (");

  private static final List<String> SINGLE_WHITESPACES =
      List.of(" ", "\t", "\u000B", "\f", "\u001C", "\u001F", "\u2003", "\u3000");

  // ---------------------------------------------------------------------------------------------
  // Properties

  /**
   * The tokenizer is lossless: every character of the input belongs to exactly one token, so the
   * tokens concatenate to the input, and no token is empty.
   */
  @Property(tries = TRIES, seed = SEED)
  void tokensConcatenateToInput(@ForAll("wellFormedSql") String sql) {
    checkLossless(sql);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void tokensConcatenateToInput_exploratory(@ForAll("wellFormedSql") String sql) {
    checkLossless(sql);
  }

  /**
   * Fragments placed next to each other may interact, for example "-" followed by "-1" starts a
   * line comment, or a quote may stay open. Whenever tokenizing succeeds, it is still lossless.
   */
  @Property(tries = TRIES, seed = SEED)
  void tokensConcatenateToInput_adjacentFragments(@ForAll("sqlFragments") String sql) {
    checkLosslessWhenSucceeded(sql);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void tokensConcatenateToInput_adjacentFragments_exploratory(@ForAll("sqlFragments") String sql) {
    checkLosslessWhenSucceeded(sql);
  }

  /**
   * Tokenizing SQL-like input either succeeds or reports one of the documented parse errors, at a
   * line and column inside the input. It never fails with another exception.
   */
  @Property(tries = TRIES, seed = SEED)
  void onlyParseErrorsAreThrown(@ForAll("sqlFragments") String sql) {
    checkParseErrorsOnly(sql);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void onlyParseErrorsAreThrown_exploratory(@ForAll("sqlFragments") String sql) {
    checkParseErrorsOnly(sql);
  }

  /** The same as {@link #onlyParseErrorsAreThrown}, for any string, including surrogates. */
  @Property(tries = TRIES, seed = SEED)
  void onlyParseErrorsAreThrown_anyString(@ForAll String sql) {
    checkParseErrorsOnly(sql);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void onlyParseErrorsAreThrown_anyString_exploratory(@ForAll String sql) {
    checkParseErrorsOnly(sql);
  }

  /**
   * Whitespace and line breaks between tokens do not change the other tokens.
   *
   * <p>The atoms are joined with one space and then with a random run of whitespace and line
   * breaks. Only the WHITESPACE and EOL tokens may differ. An atom never ends with "for", "group",
   * "order" or "option", because one space between such a word and "update", "by" or "(" makes a
   * single keyword token (see {@code SqlTokenizerTableDrivenTest#tokenSequences}).
   */
  @Property(tries = TRIES, seed = SEED)
  void extraWhitespaceKeepsOtherTokens(@ForAll("spacedSql") SpacedSql spaced) {
    checkExtraWhitespace(spaced);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void extraWhitespaceKeepsOtherTokens_exploratory(@ForAll("spacedSql") SpacedSql spaced) {
    checkExtraWhitespace(spaced);
  }

  /**
   * The line number and column of a token are those of its end: the line number counts the line
   * breaks before the end ("\r\n" counts once), and the column counts the characters between the
   * last line break and the end.
   */
  @Property(tries = TRIES, seed = SEED)
  void lineNumberAndPositionPointToTokenEnd(@ForAll("wellFormedSql") String sql) {
    checkLineNumberAndPosition(sql);
  }

  @Property(tries = EXPLORATORY_TRIES)
  @Tag(EXPLORATORY)
  void lineNumberAndPositionPointToTokenEnd_exploratory(@ForAll("wellFormedSql") String sql) {
    checkLineNumberAndPosition(sql);
  }

  // ---------------------------------------------------------------------------------------------
  // Checks

  private static void checkLossless(String sql) {
    List<Token> tokens = tokenize(sql);
    assertEquals(sql, concat(tokens));
    tokens.forEach(token -> assertFalse(token.text().isEmpty(), tokens::toString));
  }

  private static void checkLosslessWhenSucceeded(String sql) {
    Result result = tryTokenize(sql);
    Statistics.label("outcome").collect(result.outcome());
    if (result.tokens() != null) {
      assertEquals(sql, concat(result.tokens()));
    }
    // Make sure that the generator does not produce mostly malformed SQL
    Statistics.label("outcome").coverage(c -> c.check("ok").percentage(p -> p > 50.0));
  }

  private static void checkParseErrorsOnly(String sql) {
    try {
      List<Token> tokens = tokenize(sql);
      assertEquals(sql, concat(tokens));
    } catch (SqlParseException e) {
      assertTrue(PARSE_ERRORS.contains(e.getMessageResource()), e::toString);
      Object[] args = (Object[]) e.getArgs();
      int lineNumber = (Integer) args[1];
      int column = (Integer) args[2];
      List<String> lines = splitLines(sql);
      assertTrue(1 <= lineNumber && lineNumber <= lines.size(), e::toString);
      int lineLength = lines.get(lineNumber - 1).length();
      assertTrue(0 <= column && column <= lineLength + 1, e::toString);
    }
  }

  private static void checkExtraWhitespace(SpacedSql spaced) {
    List<Token> expected = withoutWhitespace(tokenize(String.join(" ", spaced.atoms())));
    List<Token> actual = withoutWhitespace(tokenize(spaced.toSql()));
    assertEquals(expected, actual);
  }

  private static void checkLineNumberAndPosition(String sql) {
    SqlTokenizer tokenizer = new SqlTokenizer(sql);
    int end = 0;
    for (SqlTokenType type = tokenizer.next(); type != EOF; type = tokenizer.next()) {
      end += tokenizer.getToken().length();
      String before = sql.substring(0, end);
      String context = escape(before);
      assertEquals(1 + countLineBreaks(before), tokenizer.getLineNumber(), context);
      assertEquals(end - lineStart(before), tokenizer.getPosition(), context);
    }
  }

  // ---------------------------------------------------------------------------------------------
  // Generators

  /** Well-formed atoms separated by whitespace. Tokenizing them never fails. */
  @Provide
  Arbitrary<String> wellFormedSql() {
    return spacedSql().map(SpacedSql::toSql);
  }

  @Provide
  Arbitrary<SpacedSql> spacedSql() {
    return atom()
        .list()
        .ofMinSize(1)
        .ofMaxSize(20)
        .flatMap(
            atoms ->
                whitespaceRun()
                    .list()
                    .ofSize(atoms.size() + 1)
                    .map(gaps -> new SpacedSql(atoms, gaps)));
  }

  /** Well-formed and malformed fragments placed next to each other. */
  @Provide
  Arbitrary<String> sqlFragments() {
    Arbitrary<String> fragment =
        Arbitraries.frequencyOf(
            Tuple.of(6, atom()), Tuple.of(3, whitespaceRun()), Tuple.of(1, junk()));
    return fragment.list().ofMaxSize(20).map(list -> String.join("", list));
  }

  /** A fragment that is one token, or a fixed short sequence of tokens. */
  private Arbitrary<String> atom() {
    return Arbitraries.oneOf(
        keyword(),
        nearMissKeyword(),
        identifier(),
        number(),
        Arbitraries.of("=", "<>", "<=", ">", ",", "*", "/", "+", "-", "||", ".", "(", ")", ";"),
        quote(),
        blockComment(),
        lineComment(),
        Arbitraries.of(
            "/*a*/1",
            "/* b */'x'",
            "/*^c*/2",
            "/*#d*/",
            "/*%if a > 0*/",
            "/*%elseif b*/",
            "/*%else*/",
            "/*%end*/",
            "/*%for x : xs*/",
            "/*%expand*/",
            "/*%expand e*/",
            "/*%populate*/",
            "/*%!x*/"));
  }

  /** A keyword in random case, with a random single whitespace between the words. */
  private Arbitrary<String> keyword() {
    return Arbitraries.of(KEYWORDS)
        .flatMap(
            k ->
                Arbitraries.of(SINGLE_WHITESPACES)
                    .flatMap(
                        ws ->
                            Arbitraries.integers()
                                .between(0, (1 << k.length()) - 1)
                                .map(mask -> applyCase(k.replace(" ", ws), mask))));
  }

  /** A keyword followed by an identifier character, so that it is a plain word. */
  private Arbitrary<String> nearMissKeyword() {
    return Arbitraries.of(KEYWORDS)
        .filter(k -> !k.equals("option ("))
        .flatMap(
            k ->
                Arbitraries.of("_x", "1", "X", "%")
                    .flatMap(
                        suffix ->
                            Arbitraries.integers()
                                .between(0, (1 << k.length()) - 1)
                                .map(mask -> applyCase(k, mask) + suffix)));
  }

  private Arbitrary<String> identifier() {
    return Arbitraries.strings()
        .withCharRange('a', 'z')
        .withChars('_', '$', '.', '\u3042')
        .ofMaxLength(6)
        .map(s -> "x_" + s);
  }

  private Arbitrary<String> number() {
    return Arbitraries.oneOf(
        Arbitraries.integers().between(-99_999, 99_999).map(String::valueOf),
        Arbitraries.integers().between(0, 999).map(i -> "+" + i),
        Arbitraries.of("1.5", "-0.25", "1e10", "+3.0"));
  }

  private Arbitrary<String> quote() {
    return Arbitraries.of("a", "b", " ", "''", "\n", "\r\n", "\r", "--", "/*", "*/", "%", ";")
        .list()
        .ofMaxSize(5)
        .map(parts -> "'" + String.join("", parts) + "'");
  }

  private Arbitrary<String> blockComment() {
    // The first character decides the kind of comment; '%' would make it a directive
    Arbitrary<String> first = Arbitraries.of("", " ", "+", "!", "*", "a", "^", "#", "\r\n");
    Arbitrary<String> body =
        Arbitraries.of("a", " ", "\n", "\r", "\r\n", "'", "--", "*", "/", "%")
            .list()
            .ofMaxSize(5)
            .map(parts -> String.join("", parts));
    return first
        .flatMap(f -> body.map(b -> "/*" + f + b + "*/"))
        // "/*%" starts a directive, and a "*/" in the body would close the comment early
        .filter(c -> !c.startsWith("/*%") && c.indexOf("*/") == c.length() - 2)
        // A line break right after "/*" is not counted, see
        // SqlTokenizerTableDrivenTest#lineBreakRightAfterCommentStart
        .filter(c -> !(c.startsWith("/*\n") || c.startsWith("/*\r") && !c.startsWith("/*\r\n")));
  }

  /** A line comment, which ends with its line break so that it cannot swallow the next atom. */
  private Arbitrary<String> lineComment() {
    return Arbitraries.of("", "a", " x", "'", "/*", "*/", "--")
        .flatMap(body -> Arbitraries.of("\n", "\r\n", "\r").map(eol -> "--" + body + eol));
  }

  private Arbitrary<String> whitespaceRun() {
    return Arbitraries.of(" ", "  ", "\t", "\n", "\r\n", "\r", "\u000B", "\f", "\u2003")
        .list()
        .ofMinSize(1)
        .ofMaxSize(3)
        .map(parts -> String.join("", parts));
  }

  /** Fragments that are malformed on their own, or that change the meaning of their neighbors. */
  private Arbitrary<String> junk() {
    return Arbitraries.oneOf(
        Arbitraries.of(
            "'",
            "''",
            "/*",
            "*/",
            "/*%",
            "/*%x*/",
            "/*%IF*/",
            "/*%iff*/",
            "/*%populat",
            "--",
            "-",
            "+",
            "*",
            "/",
            "%",
            "\r",
            "\u3042",
            "\u00A0",
            "/*^",
            "/*#",
            "/*%!",
            "(",
            ")",
            ";",
            ",",
            "for",
            "update",
            "group",
            "by",
            "option"),
        Arbitraries.chars().all().map(String::valueOf));
  }

  // ---------------------------------------------------------------------------------------------
  // Helpers

  /** Atoms and the whitespace before, between, and after them. */
  record SpacedSql(List<String> atoms, List<String> gaps) {
    SpacedSql {
      Objects.requireNonNull(atoms);
      Objects.requireNonNull(gaps);
      if (gaps.size() != atoms.size() + 1) {
        throw new IllegalArgumentException("gaps");
      }
    }

    String toSql() {
      StringBuilder sb = new StringBuilder(gaps.get(0));
      for (int i = 0; i < atoms.size(); i++) {
        sb.append(atoms.get(i)).append(gaps.get(i + 1));
      }
      return sb.toString();
    }

    @Override
    public String toString() {
      return escape(toSql());
    }
  }

  private record Result(List<Token> tokens, String outcome) {}

  private static List<Token> tokenize(String sql) {
    return SqlTokenizerTableDrivenTest.tokenize(sql);
  }

  private static Result tryTokenize(String sql) {
    try {
      return new Result(tokenize(sql), "ok");
    } catch (SqlParseException e) {
      return new Result(null, e.getMessageResource().getCode());
    }
  }

  private static List<Token> withoutWhitespace(List<Token> tokens) {
    return tokens.stream()
        .filter(t -> t.type() != WHITESPACE && t.type() != EOL)
        .collect(Collectors.toList());
  }

  private static String applyCase(String s, int mask) {
    StringBuilder sb = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      sb.append((mask & (1 << i)) != 0 ? Character.toUpperCase(c) : c);
    }
    return sb.toString();
  }

  /** Counts "\r\n", "\r", and "\n" as one line break each. */
  private static int countLineBreaks(String s) {
    return splitLines(s).size() - 1;
  }

  /** The index just after the last line break in {@code s}, or 0 if there is none. */
  private static int lineStart(String s) {
    return Math.max(s.lastIndexOf('\n'), s.lastIndexOf('\r')) + 1;
  }

  private static List<String> splitLines(String s) {
    List<String> lines = new ArrayList<>();
    int start = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\r' || c == '\n') {
        lines.add(s.substring(start, i));
        if (c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n') {
          i++;
        }
        start = i + 1;
      }
    }
    lines.add(s.substring(start));
    return lines;
  }
}
