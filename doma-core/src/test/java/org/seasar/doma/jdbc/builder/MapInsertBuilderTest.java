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
package org.seasar.doma.jdbc.builder;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.seasar.doma.DomaIllegalArgumentException;
import org.seasar.doma.internal.jdbc.mock.MockConfig;
import org.seasar.doma.jdbc.SqlParameter;

/**
 * @author bakenezumi
 */
public class MapInsertBuilderTest {

  @SuppressWarnings("serial")
  @Test
  public void test() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");
    builder.execute(
        new LinkedHashMap<>() {
          {
            put("name", "SMITH");
            put("salary", 100);
          }
        });
  }

  @SuppressWarnings("serial")
  @Test
  public void testGetSql() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");

    builder.execute(
        new LinkedHashMap<>() {
          {
            put("name", "SMITH");
            put("salary", 100);
          }
        });

    String expectedSql = String.format("insert into Emp" + " (name, salary)%n" + "values (?, ?)");
    assertEquals(expectedSql, builder.getSql().getRawSql());

    List<? extends SqlParameter> parameters = builder.getSql().getParameters();
    assertEquals(2, parameters.size());
    assertEquals("SMITH", parameters.get(0).getValue());
    assertEquals(100, parameters.get(1).getValue());
  }

  @SuppressWarnings("serial")
  @Test
  public void testNullValue() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");
    builder.execute(
        new LinkedHashMap<>() {
          {
            put("name", null);
            put("salary", 100);
          }
        });

    String expectedSql =
        String.format("insert into Emp" + " (name, salary)%n" + "values (%nNULL, ?)");
    assertEquals(expectedSql, builder.getSql().getRawSql());

    List<? extends SqlParameter> parameters = builder.getSql().getParameters();
    assertEquals(1, parameters.size());
    assertEquals(100, parameters.get(0).getValue());
  }

  @SuppressWarnings("serial")
  @Test
  public void testLastNullValue() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");
    builder.execute(
        new LinkedHashMap<>() {
          {
            put("salary", 100);
            put("name", null);
          }
        });

    String expectedSql =
        String.format("insert into Emp" + " (salary, name)%n" + "values (?, %nNULL)");
    assertEquals(expectedSql, builder.getSql().getRawSql());

    List<? extends SqlParameter> parameters = builder.getSql().getParameters();
    assertEquals(1, parameters.size());
    assertEquals(100, parameters.get(0).getValue());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"Emp'", "Emp; delete from Emp", "Emp -- comment", "Emp /*%if true*//*%end*/"})
  public void testIllegalTableName(String tableName) {
    assertThrows(
        DomaIllegalArgumentException.class,
        () -> MapInsertBuilder.newInstance(new MockConfig(), tableName));
  }

  @ParameterizedTest
  @ValueSource(strings = {"name'", "name; delete from Emp", "name -- comment", "/*^name*/name"})
  public void testIllegalKey(String key) {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");
    Map<String, Object> parameter = new LinkedHashMap<>();
    parameter.put(key, "SMITH");
    assertThrows(DomaIllegalArgumentException.class, () -> builder.execute(parameter));
  }

  @Test
  public void testIllegalKey_directiveIsNotEvaluated() {
    String property = MapInsertBuilderTest.class.getName() + ".executed";
    String key =
        "/*%if @java.lang.System@setProperty(\"" + property + "\", \"true\") == null*//*%end*/name";
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");
    Map<String, Object> parameter = new LinkedHashMap<>();
    parameter.put(key, "SMITH");
    try {
      assertAll(
          () -> assertThrows(DomaIllegalArgumentException.class, () -> builder.execute(parameter)),
          () -> assertNull(System.getProperty(property)));
    } finally {
      System.clearProperty(property);
    }
  }

  @Test
  public void testNullKey() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "Emp");
    Map<String, Object> parameter = new HashMap<>();
    parameter.put(null, "SMITH");
    assertThrows(DomaIllegalArgumentException.class, () -> builder.execute(parameter));
  }

  @Test
  public void testAllowedNames() {
    MapInsertBuilder builder = MapInsertBuilder.newInstance(new MockConfig(), "[dbo].[#temp]");
    Map<String, Object> parameter = new LinkedHashMap<>();
    parameter.put("\"last name\"", "SMITH");
    parameter.put("`社員番号`", 1);
    parameter.put("a-b/c", 2);
    builder.execute(parameter);

    String expectedSql =
        String.format("insert into [dbo].[#temp] (\"last name\", `社員番号`, a-b/c)%nvalues (?, ?, ?)");
    assertEquals(expectedSql, builder.getSql().getRawSql());
  }
}
