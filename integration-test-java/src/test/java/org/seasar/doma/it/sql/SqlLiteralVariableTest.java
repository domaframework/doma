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
package org.seasar.doma.it.sql;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.seasar.doma.it.IntegrationTestEnvironment;
import org.seasar.doma.it.dao.DepartmentDao;
import org.seasar.doma.it.dao.DepartmentDaoImpl;
import org.seasar.doma.it.domain.Location;
import org.seasar.doma.it.entity.Department;
import org.seasar.doma.jdbc.Config;
import org.seasar.doma.jdbc.JdbcException;
import org.seasar.doma.message.Message;

@ExtendWith(IntegrationTestEnvironment.class)
public class SqlLiteralVariableTest {

  private static final String INJECTION = "DALLAS' OR '1'='1";

  @Test
  public void domain(Config config) {
    DepartmentDao dao = new DepartmentDaoImpl(config);
    List<Department> list = dao.selectByLocationLiteral(new Location<>("DALLAS"));
    assertEquals(1, list.size());
    assertEquals("RESEARCH", list.get(0).getDepartmentName());
  }

  @Test
  public void domain_containsSingleQuote(Config config) {
    DepartmentDao dao = new DepartmentDaoImpl(config);
    JdbcException ex =
        assertThrows(
            JdbcException.class, () -> dao.selectByLocationLiteral(new Location<>(INJECTION)));
    assertEquals(Message.DOMA2224, ex.getMessageResource());
  }

  @Test
  public void optionalDomain(Config config) {
    DepartmentDao dao = new DepartmentDaoImpl(config);
    List<Department> list =
        dao.selectByOptionalLocationLiteral(Optional.of(new Location<>("DALLAS")));
    assertEquals(1, list.size());
    assertEquals("RESEARCH", list.get(0).getDepartmentName());
  }

  @Test
  public void optionalDomain_containsSingleQuote(Config config) {
    DepartmentDao dao = new DepartmentDaoImpl(config);
    JdbcException ex =
        assertThrows(
            JdbcException.class,
            () -> dao.selectByOptionalLocationLiteral(Optional.of(new Location<>(INJECTION))));
    assertEquals(Message.DOMA2224, ex.getMessageResource());
  }
}
