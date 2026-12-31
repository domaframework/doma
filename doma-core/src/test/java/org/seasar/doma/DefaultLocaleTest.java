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
package org.seasar.doma;

import static org.junit.jupiter.api.Assertions.assertEquals;

import example.entity.Emp;
import example.entity._Emp;
import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.seasar.doma.internal.jdbc.command.EntityProvider;
import org.seasar.doma.internal.jdbc.mock.ColumnMetaData;
import org.seasar.doma.internal.jdbc.mock.MockConfig;
import org.seasar.doma.internal.jdbc.mock.MockResultSet;
import org.seasar.doma.internal.jdbc.mock.MockResultSetMetaData;
import org.seasar.doma.internal.jdbc.mock.RowData;
import org.seasar.doma.internal.util.StringUtil;
import org.seasar.doma.jdbc.entity.NamingType;
import org.seasar.doma.jdbc.query.SqlSelectQuery;

/**
 * Checks that case conversion of identifiers does not depend on the default locale. In Turkish, the
 * uppercase of "i" is a dotted capital I, and the lowercase of "I" is a dotless small i.
 */
class DefaultLocaleTest {

  private Locale defaultLocale;

  @BeforeEach
  void setUp() {
    defaultLocale = Locale.getDefault();
    Locale.setDefault(new Locale("tr", "TR"));
  }

  @AfterEach
  void tearDown() {
    Locale.setDefault(defaultLocale);
  }

  @Test
  void namingType() {
    assertEquals("EMPLOYEE_ID", NamingType.SNAKE_UPPER_CASE.apply("employeeId"));
    assertEquals("employee_id", NamingType.SNAKE_LOWER_CASE.apply("employeeId"));
    assertEquals("employeeId", NamingType.SNAKE_UPPER_CASE.revert("EMPLOYEE_ID"));
    assertEquals("ID", NamingType.UPPER_CASE.apply("id"));
    assertEquals("id", NamingType.LOWER_CASE.apply("ID"));
  }

  @Test
  void mapKeyNamingType() {
    assertEquals("ID", MapKeyNamingType.UPPER_CASE.apply("id"));
    assertEquals("id", MapKeyNamingType.LOWER_CASE.apply("ID"));
  }

  @Test
  void fromSnakeCaseToCamelCase() {
    assertEquals("idList", StringUtil.fromSnakeCaseToCamelCase("ID_LIST"));
  }

  @Test
  void entityProvider_columnLabelsInDifferentCase() throws SQLException {
    MockResultSetMetaData metaData = new MockResultSetMetaData();
    metaData.columns.add(new ColumnMetaData("id"));
    metaData.columns.add(new ColumnMetaData("name"));
    metaData.columns.add(new ColumnMetaData("salary"));
    metaData.columns.add(new ColumnMetaData("version"));
    MockResultSet resultSet = new MockResultSet(metaData);
    resultSet.rows.add(new RowData(1, "aaa", new BigDecimal(10), 100));
    resultSet.next();
    SqlSelectQuery query = new SqlSelectQuery();
    query.setConfig(new MockConfig());

    Emp emp = new EntityProvider<>(_Emp.getSingletonInternal(), query, false).get(resultSet);

    assertEquals(1, emp.getId());
    assertEquals(100, emp.getVersion());
  }
}
