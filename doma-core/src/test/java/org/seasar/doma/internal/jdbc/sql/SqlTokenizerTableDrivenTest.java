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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.AND_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.BIND_VARIABLE_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.CLOSED_PARENS;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.DELIMITER;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.DISTINCT_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.ELSEIF_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.ELSE_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EMBEDDED_VARIABLE_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.END_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EOF;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EOL;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EXCEPT_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.EXPAND_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.FOR_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.FOR_UPDATE_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.FROM_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.GROUP_BY_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.HAVING_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.IF_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.INTERSECT_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.IN_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.LINE_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.LITERAL_VARIABLE_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.MINUS_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.OPENED_PARENS;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.OPTION_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.ORDER_BY_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.OR_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.OTHER;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.PARSER_LEVEL_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.POPULATE_BLOCK_COMMENT;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.QUOTE;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.SELECT_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.SET_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.UNION_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.UPDATE_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.WHERE_WORD;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.WHITESPACE;
import static org.seasar.doma.internal.jdbc.sql.SqlTokenType.WORD;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.seasar.doma.internal.util.SqlTokenUtil;
import org.seasar.doma.jdbc.SqlParseException;
import org.seasar.doma.message.Message;

/**
 * Table-driven tests for {@link SqlTokenizer}.
 *
 * <p>The keyword matchers in {@code SqlTokenizer} compare the input one character at a time, so
 * each comparison is a branch of its own. The tables below try a keyword in every case, every
 * whitespace that may separate the words of a two-word keyword, a near miss at every position, and
 * every proper prefix at the end of the input.
 */
class SqlTokenizerTableDrivenTest {

  record Token(SqlTokenType type, String text) {
    Token {
      Objects.requireNonNull(type);
      Objects.requireNonNull(text);
    }

    @Override
    public String toString() {
      return type + "[" + escape(text) + "]";
    }
  }

  record Keyword(SqlTokenType type, String spelling) {}

  /** The keywords that {@code peekWord} recognizes, except OPTION, which needs a "(". */
  private static final List<Keyword> KEYWORDS =
      List.of(
          new Keyword(SELECT_WORD, "select"),
          new Keyword(SET_WORD, "set"),
          new Keyword(WHERE_WORD, "where"),
          new Keyword(FOR_UPDATE_WORD, "for update"),
          new Keyword(FROM_WORD, "from"),
          new Keyword(ORDER_BY_WORD, "order by"),
          new Keyword(OR_WORD, "or"),
          new Keyword(UPDATE_WORD, "update"),
          new Keyword(UNION_WORD, "union"),
          new Keyword(INTERSECT_WORD, "intersect"),
          new Keyword(IN_WORD, "in"),
          new Keyword(AND_WORD, "and"),
          new Keyword(GROUP_BY_WORD, "group by"),
          new Keyword(HAVING_WORD, "having"),
          new Keyword(DISTINCT_WORD, "distinct"),
          new Keyword(EXCEPT_WORD, "except"),
          new Keyword(MINUS_WORD, "minus"));

  /** Every character that {@link SqlTokenUtil#isWhitespace(char)} accepts, plus two non-ASCII. */
  private static final List<String> SINGLE_WHITESPACES =
      List.of(
          " ", "\t", "\u000B", "\f", "\u001C", "\u001D", "\u001E", "\u001F", "\u2003", "\u3000");

  private static final List<String> DIRECTIVES =
      List.of("if", "for", "populate", "expand", "elseif", "else", "end");

  static List<Token> tokenize(String sql) {
    SqlTokenizer tokenizer = new SqlTokenizer(sql);
    List<Token> tokens = new ArrayList<>();
    // Every token but EOF consumes at least one character, so this bound is never reached
    for (int i = 0; i <= sql.length(); i++) {
      SqlTokenType type = tokenizer.next();
      if (type == EOF) {
        return tokens;
      }
      tokens.add(new Token(type, tokenizer.getToken()));
    }
    throw new AssertionError("No EOF after " + sql.length() + " tokens: " + escape(sql));
  }

  static String escape(String s) {
    StringBuilder sb = new StringBuilder();
    for (char c : s.toCharArray()) {
      switch (c) {
        case '\r' -> sb.append("\\r");
        case '\n' -> sb.append("\\n");
        case '\t' -> sb.append("\\t");
        default -> {
          if (c < 0x20 || c > 0x7E) {
            sb.append(String.format("\\u%04X", (int) c));
          } else {
            sb.append(c);
          }
        }
      }
    }
    return sb.toString();
  }

  private static Named<String> sql(String sql) {
    return Named.of(escape(sql), sql);
  }

  private static Token t(SqlTokenType type, String text) {
    return new Token(type, text);
  }

  private static Arguments tokens(String sql, Token... expected) {
    return Arguments.of(sql(sql), List.of(expected));
  }

  private static String alternateCase(String s, boolean upperFirst) {
    StringBuilder sb = new StringBuilder();
    boolean upper = upperFirst;
    for (char c : s.toCharArray()) {
      if (Character.isLetter(c)) {
        sb.append(upper ? Character.toUpperCase(c) : Character.toLowerCase(c));
        upper = !upper;
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  /** The text of the first token when the input starts with a word that is not a keyword. */
  private static String firstWord(String sql) {
    int end = 0;
    while (end < sql.length()
        && !SqlTokenUtil.isWhitespace(sql.charAt(end))
        && sql.charAt(end) != '(') {
      end++;
    }
    return sql.substring(0, end);
  }

  // ---------------------------------------------------------------------------------------------
  // Keywords

  static Stream<Arguments> keywordsInAnyCase() {
    return KEYWORDS.stream()
        .flatMap(
            k ->
                Stream.of(
                        k.spelling(),
                        k.spelling().toUpperCase(Locale.ROOT),
                        alternateCase(k.spelling(), true),
                        alternateCase(k.spelling(), false))
                    .distinct()
                    .map(s -> Arguments.of(sql(s), k.type())));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void keywordsInAnyCase(String sql, SqlTokenType expected) {
    assertEquals(List.of(t(expected, sql)), tokenize(sql));
  }

  /** What may come before and after a keyword without changing how it is recognized. */
  private static final List<String[]> KEYWORD_CONTEXTS =
      List.of(
          new String[] {"", ""},
          new String[] {"x ", ""},
          new String[] {"", " x"},
          new String[] {"(", ")"},
          new String[] {",", ","},
          new String[] {"", ";"},
          new String[] {"\n", "\r\n"},
          new String[] {"\r", "\r"},
          new String[] {"\t", "\t"},
          new String[] {"\u2003", "\u2003"},
          new String[] {"/**/", "/**/"},
          new String[] {"", "--c"},
          new String[] {"--c\n", ""},
          new String[] {"'a'", " 'b'"},
          new String[] {"/*a*/", ""},
          new String[] {"/*%if a*/", "/*%end*/"},
          new String[] {"1=", "=1"},
          new String[] {"", "-1"},
          new String[] {"", "+1"},
          new String[] {"", "*"},
          new String[] {"", "<>"},
          new String[] {"", "/"},
          new String[] {"", "("});

  static Stream<Arguments> keywordsInContext() {
    return KEYWORDS.stream()
        .flatMap(
            k ->
                KEYWORD_CONTEXTS.stream()
                    .map(c -> Arguments.of(sql(c[0] + k.spelling() + c[1]), c[0].length(), k)));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void keywordsInContext(String sql, int keywordStart, Keyword keyword) {
    List<Token> tokens = tokenize(sql);
    int start = 0;
    Token found = null;
    for (Token token : tokens) {
      if (start == keywordStart) {
        found = token;
        break;
      }
      start += token.text().length();
    }
    assertEquals(t(keyword.type(), keyword.spelling()), found, tokens::toString);
    assertEquals(sql, concat(tokens));
  }

  static Stream<Arguments> multiWordKeywordsWithAnySingleWhitespace() {
    return KEYWORDS.stream()
        .filter(k -> k.spelling().contains(" "))
        .flatMap(
            k ->
                SINGLE_WHITESPACES.stream()
                    .flatMap(
                        ws ->
                            Stream.of(k.spelling(), alternateCase(k.spelling(), true))
                                .map(s -> Arguments.of(sql(s.replace(" ", ws)), k.type()))));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void multiWordKeywordsWithAnySingleWhitespace(String sql, SqlTokenType expected) {
    assertEquals(List.of(t(expected, sql)), tokenize(sql));
  }

  static Stream<String> optionWithAnySingleWhitespace() {
    return SINGLE_WHITESPACES.stream()
        .flatMap(ws -> Stream.of("option", "OpTiOn").map(o -> o + ws));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void optionWithAnySingleWhitespace(String option) {
    String sql = option + "(1)";
    String word = option.substring(0, 6);
    String ws = option.substring(6);
    assertEquals(
        List.of(
            t(OPTION_WORD, word),
            t(WHITESPACE, ws),
            t(OPENED_PARENS, "("),
            t(WORD, "1"),
            t(CLOSED_PARENS, ")")),
        tokenize(sql));
  }

  /**
   * Inputs that look like a keyword but are not one: a character replaced with '_' at every
   * position, an identifier character after the keyword, and every proper prefix at the end of the
   * input. Each starts with a plain word that ends at the first whitespace.
   */
  static Stream<Named<String>> nearMissesAreWords() {
    List<String> spellings = new ArrayList<>();
    KEYWORDS.forEach(k -> spellings.add(k.spelling()));
    spellings.add("option (");
    List<String> keywordSpellings = KEYWORDS.stream().map(Keyword::spelling).toList();

    List<String> inputs = new ArrayList<>();
    for (String s : spellings) {
      for (int i = 1; i < s.length(); i++) {
        inputs.add(s.substring(0, i) + '_' + s.substring(i + 1));
      }
      if (!s.equals("option (")) {
        for (String suffix : List.of("_", "x", "X", "1", "'q'", "%", "\u00A0")) {
          inputs.add(s + suffix);
        }
      }
      for (int i = 1; i < s.length(); i++) {
        String prefix = s.substring(0, i);
        if (!keywordSpellings.contains(prefix)) {
          inputs.add(prefix);
        }
      }
    }
    // Hand-picked near misses
    inputs.addAll(
        List.of(
            "for_update",
            "forupdate",
            "intersection",
            "forx",
            "insert",
            "inner",
            "order",
            "orders by",
            "grouping by",
            "options (",
            "setting",
            "selected",
            "fromage",
            "wherever",
            "unions",
            "updated",
            "andy",
            "having1",
            "distinctly",
            "exception",
            "minus1",
            "s",
            "w",
            "f",
            "o",
            "u",
            "i",
            "a",
            "g",
            "h",
            "d",
            "e",
            "m"));
    return inputs.stream().distinct().map(SqlTokenizerTableDrivenTest::sql);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void nearMissesAreWords(String sql) {
    List<Token> tokens = tokenize(sql);
    assertEquals(t(WORD, firstWord(sql)), tokens.get(0), tokens::toString);
    assertEquals(sql, concat(tokens));
  }

  // ---------------------------------------------------------------------------------------------
  // Whole token sequences

  static Stream<Arguments> tokenSequences() {
    return Stream.of(
        // Two-word keywords accept exactly one whitespace character, and no line break
        tokens("for  update", t(WORD, "for"), t(WHITESPACE, " "), t(WHITESPACE, " "), upd()),
        tokens("for\nupdate", t(WORD, "for"), t(EOL, "\n"), upd()),
        tokens("for\r\nupdate", t(WORD, "for"), t(EOL, "\r\n"), upd()),
        tokens("for\u00A0update", t(WORD, "for\u00A0update")),
        tokens("for/**/update", t(WORD, "for"), t(BLOCK_COMMENT, "/**/"), upd()),
        tokens("for updatex", t(WORD, "for"), t(WHITESPACE, " "), t(WORD, "updatex")),
        tokens("group  by", t(WORD, "group"), t(WHITESPACE, " "), t(WHITESPACE, " "), by()),
        tokens("group\nby", t(WORD, "group"), t(EOL, "\n"), by()),
        tokens("order\r\nby", t(WORD, "order"), t(EOL, "\r\n"), by()),
        tokens("order\tby", t(ORDER_BY_WORD, "order\tby")),
        tokens("order byx", t(WORD, "order"), t(WHITESPACE, " "), t(WORD, "byx")),
        // OPTION needs exactly one whitespace character and then "("
        tokens("option(", t(WORD, "option"), t(OPENED_PARENS, "(")),
        tokens("option  (", t(WORD, "option"), ws(), ws(), t(OPENED_PARENS, "(")),
        tokens("option\n(", t(WORD, "option"), t(EOL, "\n"), t(OPENED_PARENS, "(")),
        tokens("option", t(WORD, "option")),
        // A quote right after a keyword makes it a word
        tokens("select'a'", t(WORD, "select'a'")),
        tokens("'a'select", t(QUOTE, "'a'"), t(SELECT_WORD, "select")),
        tokens("select*", t(SELECT_WORD, "select"), t(OTHER, "*")),
        tokens(
            "select/*a*/1",
            t(SELECT_WORD, "select"),
            t(BIND_VARIABLE_BLOCK_COMMENT, "/*a*/"),
            t(WORD, "1")),
        tokens("select--c", t(SELECT_WORD, "select"), t(LINE_COMMENT, "--c")),
        tokens(
            "where/*%if a*/x/*%end*/",
            t(WHERE_WORD, "where"),
            t(IF_BLOCK_COMMENT, "/*%if a*/"),
            t(WORD, "x"),
            t(END_BLOCK_COMMENT, "/*%end*/")),
        // Signed and unsigned numbers
        tokens("1", t(WORD, "1")),
        tokens("-1", t(WORD, "-1")),
        tokens("+1", t(WORD, "+1")),
        tokens("-1.5", t(WORD, "-1.5")),
        tokens("-1\n", t(WORD, "-1"), t(EOL, "\n")),
        tokens("a,-1", t(WORD, "a"), t(OTHER, ","), t(WORD, "-1")),
        tokens("a, -1", t(WORD, "a"), t(OTHER, ","), ws(), t(WORD, "-1")),
        tokens("a,+1", t(WORD, "a"), t(OTHER, ","), t(WORD, "+1")),
        tokens("(-1)", t(OPENED_PARENS, "("), t(WORD, "-1"), t(CLOSED_PARENS, ")")),
        tokens("a=-1", t(WORD, "a"), t(OTHER, "="), t(WORD, "-1")),
        tokens("a<>+1", t(WORD, "a"), t(OTHER, "<"), t(OTHER, ">"), t(WORD, "+1")),
        tokens("a*-1", t(WORD, "a"), t(OTHER, "*"), t(WORD, "-1")),
        tokens("a/-1", t(WORD, "a"), t(OTHER, "/"), t(WORD, "-1")),
        tokens("a-1", t(WORD, "a"), t(WORD, "-1")),
        tokens("1-1", t(WORD, "1"), t(WORD, "-1")),
        tokens("a - 1", t(WORD, "a"), ws(), t(OTHER, "-"), ws(), t(WORD, "1")),
        tokens("1e-5", t(WORD, "1e"), t(WORD, "-5")),
        tokens(
            "values(-1,+2)",
            t(WORD, "values"),
            t(OPENED_PARENS, "("),
            t(WORD, "-1"),
            t(OTHER, ","),
            t(WORD, "+2"),
            t(CLOSED_PARENS, ")")),
        tokens(
            "in(-1)",
            t(IN_WORD, "in"),
            t(OPENED_PARENS, "("),
            t(WORD, "-1"),
            t(CLOSED_PARENS, ")")),
        tokens("/*a*/-1", t(BIND_VARIABLE_BLOCK_COMMENT, "/*a*/"), t(WORD, "-1")),
        tokens("--1", t(LINE_COMMENT, "--1")),
        tokens("-", t(OTHER, "-")),
        tokens("+", t(OTHER, "+")),
        tokens("-x", t(OTHER, "-"), t(WORD, "x")),
        tokens("- 1", t(OTHER, "-"), ws(), t(WORD, "1")),
        tokens("-\n", t(OTHER, "-"), t(EOL, "\n")),
        // Characters that are not words
        tokens("/", t(OTHER, "/")),
        tokens("/x", t(OTHER, "/"), t(WORD, "x")),
        tokens("//", t(OTHER, "/"), t(OTHER, "/")),
        tokens("*", t(OTHER, "*")),
        tokens("=", t(OTHER, "=")),
        tokens(",", t(OTHER, ",")),
        tokens(";", t(DELIMITER, ";")),
        tokens("a;b", t(WORD, "a"), t(DELIMITER, ";"), t(WORD, "b")),
        tokens("%", t(WORD, "%")),
        tokens(".", t(WORD, ".")),
        tokens("a.b", t(WORD, "a.b")),
        tokens("\u3042\u3044", t(WORD, "\u3042\u3044")),
        tokens("\u00A0", t(WORD, "\u00A0")),
        tokens("\u2003", t(WHITESPACE, "\u2003")),
        tokens("\u3000", t(WHITESPACE, "\u3000")),
        tokens("\u000B", t(WHITESPACE, "\u000B")),
        tokens("\f", t(WHITESPACE, "\f")),
        tokens("\u001C\u001F", t(WHITESPACE, "\u001C"), t(WHITESPACE, "\u001F")),
        // Line breaks
        tokens("\n", t(EOL, "\n")),
        tokens("\r", t(EOL, "\r")),
        tokens("\r\n", t(EOL, "\r\n")),
        tokens("\n\r", t(EOL, "\n"), t(EOL, "\r")),
        tokens("\ra", t(EOL, "\r"), t(WORD, "a")),
        tokens("\r\r\n", t(EOL, "\r"), t(EOL, "\r\n")),
        // Line comments end before the line break
        tokens("--", t(LINE_COMMENT, "--")),
        tokens("--\n", t(LINE_COMMENT, "--"), t(EOL, "\n")),
        tokens("--a\nb", t(LINE_COMMENT, "--a"), t(EOL, "\n"), t(WORD, "b")),
        tokens("--a\rb", t(LINE_COMMENT, "--a"), t(EOL, "\r"), t(WORD, "b")),
        tokens("--a\r\nb", t(LINE_COMMENT, "--a"), t(EOL, "\r\n"), t(WORD, "b")),
        tokens("--a/*b", t(LINE_COMMENT, "--a/*b")),
        tokens("--'a", t(LINE_COMMENT, "--'a")),
        // Block comments
        tokens("/**/", t(BLOCK_COMMENT, "/**/")),
        tokens("/***/", t(BLOCK_COMMENT, "/***/")),
        tokens("/*+hint*/", t(BLOCK_COMMENT, "/*+hint*/")),
        tokens("/*!a*/", t(BLOCK_COMMENT, "/*!a*/")),
        // A comment that starts with a space or an identifier is a bind variable, as in "/* name
        // */"
        tokens("/* * */", t(BIND_VARIABLE_BLOCK_COMMENT, "/* * */")),
        tokens("/* a */", t(BIND_VARIABLE_BLOCK_COMMENT, "/* a */")),
        tokens("/* a\rb */", t(BIND_VARIABLE_BLOCK_COMMENT, "/* a\rb */")),
        tokens("/* -- */x", t(BIND_VARIABLE_BLOCK_COMMENT, "/* -- */"), t(WORD, "x")),
        tokens("/* ' */x", t(BIND_VARIABLE_BLOCK_COMMENT, "/* ' */"), t(WORD, "x")),
        tokens("/*a*/", t(BIND_VARIABLE_BLOCK_COMMENT, "/*a*/")),
        tokens("/*a**/", t(BIND_VARIABLE_BLOCK_COMMENT, "/*a**/")),
        tokens("/*a\r\nb*/", t(BIND_VARIABLE_BLOCK_COMMENT, "/*a\r\nb*/")),
        tokens("/*^a*/", t(LITERAL_VARIABLE_BLOCK_COMMENT, "/*^a*/")),
        tokens("/*#a*/", t(EMBEDDED_VARIABLE_BLOCK_COMMENT, "/*#a*/")),
        // Directives
        tokens("/*%if a*/", t(IF_BLOCK_COMMENT, "/*%if a*/")),
        tokens("/*%if(a)*/", t(IF_BLOCK_COMMENT, "/*%if(a)*/")),
        tokens("/*%if\na*/", t(IF_BLOCK_COMMENT, "/*%if\na*/")),
        tokens("/*%elseif a*/", t(ELSEIF_BLOCK_COMMENT, "/*%elseif a*/")),
        tokens("/*%else*/", t(ELSE_BLOCK_COMMENT, "/*%else*/")),
        tokens("/*%else */", t(ELSE_BLOCK_COMMENT, "/*%else */")),
        tokens("/*%end*/", t(END_BLOCK_COMMENT, "/*%end*/")),
        tokens("/*%for a : b*/", t(FOR_BLOCK_COMMENT, "/*%for a : b*/")),
        tokens("/*%expand*/", t(EXPAND_BLOCK_COMMENT, "/*%expand*/")),
        tokens("/*%expand a*/", t(EXPAND_BLOCK_COMMENT, "/*%expand a*/")),
        tokens("/*%populate*/", t(POPULATE_BLOCK_COMMENT, "/*%populate*/")),
        tokens("/*%!*/", t(PARSER_LEVEL_BLOCK_COMMENT, "/*%!*/")),
        tokens("/*%!x*/", t(PARSER_LEVEL_BLOCK_COMMENT, "/*%!x*/")),
        // Quotes
        tokens("'a'", t(QUOTE, "'a'")),
        tokens("''", t(QUOTE, "''")),
        tokens("''''", t(QUOTE, "''''")),
        tokens("'it''s'", t(QUOTE, "'it''s'")),
        tokens("'a\rb'", t(QUOTE, "'a\rb'")),
        tokens("'a\r\nb'", t(QUOTE, "'a\r\nb'")),
        tokens("'/*'", t(QUOTE, "'/*'")),
        tokens("'--'x", t(QUOTE, "'--'"), t(WORD, "x")),
        tokens("'a''b'c", t(QUOTE, "'a''b'"), t(WORD, "c")),
        tokens("'a'b", t(QUOTE, "'a'"), t(WORD, "b")),
        tokens("'a' 'b'", t(QUOTE, "'a'"), ws(), t(QUOTE, "'b'")),
        tokens("a'b''c'd", t(WORD, "a'b''c'"), t(WORD, "d")),
        tokens("N'abc'", t(WORD, "N'abc'")),
        tokens("-1'a'", t(WORD, "-1'a'")));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void tokenSequences(String sql, List<Token> expected) {
    assertEquals(expected, tokenize(sql));
  }

  private static Token upd() {
    return t(UPDATE_WORD, "update");
  }

  private static Token by() {
    return t(WORD, "by");
  }

  private static Token ws() {
    return t(WHITESPACE, " ");
  }

  // ---------------------------------------------------------------------------------------------
  // Errors

  static Stream<Arguments> invalidInputs() {
    List<Arguments> args = new ArrayList<>();
    // Unknown directives: every directive with a character replaced, with a suffix, and cut short
    for (String d : DIRECTIVES) {
      for (int i = 0; i < d.length(); i++) {
        String mutated = d.substring(0, i) + '_' + d.substring(i + 1);
        args.add(Arguments.of(sql("/*%" + mutated + "*/"), Message.DOMA2119));
      }
      args.add(Arguments.of(sql("/*%" + d + "x*/"), Message.DOMA2119));
      args.add(Arguments.of(sql("/*%" + d.toUpperCase(Locale.ROOT) + "*/"), Message.DOMA2119));
      for (int i = 0; i < d.length(); i++) {
        String prefix = d.substring(0, i);
        if (!DIRECTIVES.contains(prefix)) {
          args.add(Arguments.of(sql("/*%" + prefix), Message.DOMA2119));
          args.add(Arguments.of(sql("/*%" + prefix + "*/"), Message.DOMA2119));
        }
      }
    }
    for (String s : List.of("/*%", "/*% if a*/", "/*%x*/", "/*%%*/", "/*%iff*/", "/*%IF a*/")) {
      args.add(Arguments.of(sql(s), Message.DOMA2119));
    }
    // Unterminated block comments
    for (String s :
        List.of(
            "/*", "/*/", "/* *", "/* \r", "/* \r\n", "/* \n", "/*a", "/*^a", "/*#a", "/*%if a",
            "/*%end", "/*%!", "/** x\r")) {
      args.add(Arguments.of(sql(s), Message.DOMA2102));
    }
    // Unterminated quotes
    for (String s : List.of("'", "'a", "'a''", "a'b", "-1'", "'a\r", "'\r\n", "'\n", "x 'a")) {
      args.add(Arguments.of(sql(s), Message.DOMA2101));
    }
    return args.stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource
  void invalidInputs(String sql, Message expected) {
    SqlParseException e = assertThrows(SqlParseException.class, () -> tokenize(sql));
    assertEquals(expected, e.getMessageResource());
  }

  // ---------------------------------------------------------------------------------------------
  // Line numbers

  static Stream<Arguments> lineBreakRightAfterCommentStart() {
    return Stream.of(
        Arguments.of(sql("/*\n*/x"), 2, 3),
        Arguments.of(sql("/*\rx*/x"), 2, 4),
        Arguments.of(sql("/*\n * header\n */\nselect"), 4, 6),
        Arguments.of(sql("select /*\nname*/'a'\nfrom"), 3, 4));
  }

  /**
   * The line number and column of the last token, when a line break follows "/*" right away.
   *
   * <p>{@code handleBlockComment} reads the character after "/*" to decide the kind of comment. A
   * line break is whitespace, so {@code ExpressionUtil.isExpressionIdentifierStart} accepts it as
   * the start of a bind variable, and {@code consumeBlockCommentContent} starts after it without
   * counting it. All later tokens, and the line numbers in DOMA2101, DOMA2102, and DOMA2119, are
   * then one line too low. "\r\n" is not affected, because its "\n" is still counted.
   */
  @Disabled(
      "Bug: a line break right after \"/*\" is not counted, so the following tokens get a line"
          + " number one too low")
  @ParameterizedTest(name = "{0}")
  @MethodSource
  void lineBreakRightAfterCommentStart(String sql, int lineNumber, int position) {
    SqlTokenizer tokenizer = new SqlTokenizer(sql);
    int lastLineNumber = 0;
    int lastPosition = 0;
    while (tokenizer.next() != EOF) {
      lastLineNumber = tokenizer.getLineNumber();
      lastPosition = tokenizer.getPosition();
    }
    assertEquals(lineNumber, lastLineNumber, "line number");
    assertEquals(position, lastPosition, "position");
  }

  static String concat(List<Token> tokens) {
    StringBuilder sb = new StringBuilder();
    tokens.forEach(token -> sb.append(token.text()));
    return sb.toString();
  }
}
