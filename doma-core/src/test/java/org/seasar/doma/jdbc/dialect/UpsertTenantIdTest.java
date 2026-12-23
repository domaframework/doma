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
package org.seasar.doma.jdbc.dialect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import example.entity.Salesman;
import example.entity._Salesman;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.seasar.doma.internal.jdbc.mock.MockConfig;
import org.seasar.doma.internal.jdbc.sql.PreparedSqlBuilder;
import org.seasar.doma.jdbc.Naming;
import org.seasar.doma.jdbc.SqlKind;
import org.seasar.doma.jdbc.SqlLogType;
import org.seasar.doma.jdbc.entity.EntityPropertyType;
import org.seasar.doma.jdbc.query.DuplicateKeyType;
import org.seasar.doma.jdbc.query.QueryOperand;
import org.seasar.doma.jdbc.query.QueryOperandPair;
import org.seasar.doma.jdbc.query.UpsertAssemblerContext;
import org.seasar.doma.jdbc.query.UpsertAssemblerContextBuilder;

/** The update branch of an upsert must not change a row that belongs to another tenant. */
class UpsertTenantIdTest {

  private final _Salesman entityType = _Salesman.getSingletonInternal();

  private PreparedSqlBuilder newBuf(Dialect dialect) {
    MockConfig config = new MockConfig();
    config.dialect = dialect;
    return new PreparedSqlBuilder(config, SqlKind.INSERT, SqlLogType.RAW);
  }

  private String assembleEntity(
      Dialect dialect,
      DuplicateKeyType duplicateKeyType,
      List<EntityPropertyType<Salesman, ?>> duplicateKeys) {
    PreparedSqlBuilder buf = newBuf(dialect);
    Salesman salesman = new Salesman();
    salesman.setId(1);
    salesman.setName("aaa");
    salesman.setTenantId("t1");
    salesman.setVersion(1);
    UpsertAssemblerContext context =
        UpsertAssemblerContextBuilder.buildFromEntity(
            buf,
            entityType,
            duplicateKeyType,
            duplicateKeys,
            Naming.NONE,
            dialect,
            entityType.getIdPropertyTypes(),
            entityType.getEntityPropertyTypes(),
            salesman);
    dialect.getUpsertAssembler(context).assemble();
    return buf.build(s -> s).getRawSql();
  }

  private String assembleValues(
      Dialect dialect,
      List<EntityPropertyType<Salesman, ?>> insertProperties,
      List<EntityPropertyType<Salesman, ?>> setProperties) {
    PreparedSqlBuilder buf = newBuf(dialect);
    UpsertAssemblerContext context =
        UpsertAssemblerContextBuilder.build(
            buf,
            entityType,
            DuplicateKeyType.UPDATE,
            Naming.NONE,
            dialect,
            Collections.emptyList(),
            pairs(insertProperties),
            pairs(setProperties));
    dialect.getUpsertAssembler(context).assemble();
    return buf.build(s -> s).getRawSql();
  }

  private List<QueryOperandPair> pairs(List<EntityPropertyType<Salesman, ?>> properties) {
    List<QueryOperandPair> pairs = new ArrayList<>();
    for (EntityPropertyType<Salesman, ?> p : properties) {
      pairs.add(new QueryOperandPair(new QueryOperand.Prop(p), new QueryOperand.Prop(p)));
    }
    return pairs;
  }

  private EntityPropertyType<Salesman, ?> property(String name) {
    return entityType.getEntityPropertyType(name);
  }

  private String assembleEntity(Dialect dialect) {
    return assembleEntity(dialect, DuplicateKeyType.UPDATE, Collections.emptyList());
  }

  @Test
  void postgres() {
    assertEquals(
        "insert into SALESMAN as target (ID, NAME, SALARY, TENANT_ID, VERSION) values (?, ?, ?, ?, ?)"
            + " on conflict (ID) do update set NAME = excluded.NAME, SALARY = excluded.SALARY,"
            + " VERSION = excluded.VERSION where target.TENANT_ID = excluded.TENANT_ID",
        assembleEntity(new PostgresDialect()));
  }

  @Test
  void sqlite() {
    assertEquals(
        "insert into SALESMAN as target (ID, NAME, SALARY, TENANT_ID, VERSION) values (?, ?, ?, ?, ?)"
            + " on conflict (ID) do update set NAME = excluded.NAME, SALARY = excluded.SALARY,"
            + " VERSION = excluded.VERSION where target.TENANT_ID = excluded.TENANT_ID",
        assembleEntity(new SqliteDialect()));
  }

  @Test
  void h2() {
    assertEquals(
        "merge into SALESMAN as target using (select ID, NAME, SALARY, TENANT_ID, VERSION from values"
            + " (?, ?, ?, ?, ?) as x (ID, NAME, SALARY, TENANT_ID, VERSION)) as excluded on target.ID"
            + " = excluded.ID when not matched then insert (ID, NAME, SALARY, TENANT_ID, VERSION)"
            + " values (excluded.ID, excluded.NAME, excluded.SALARY, excluded.TENANT_ID,"
            + " excluded.VERSION) when matched and target.TENANT_ID = excluded.TENANT_ID then update"
            + " set target.NAME = excluded.NAME, target.SALARY = excluded.SALARY, target.VERSION ="
            + " excluded.VERSION",
        assembleEntity(new H2Dialect()));
  }

  @Test
  void mssql() {
    assertEquals(
        "merge into SALESMAN as target using (values (?, ?, ?, ?, ?)) as excluded (ID, NAME,"
            + " SALARY, TENANT_ID, VERSION) on target.ID = excluded.ID when not matched then insert"
            + " (ID, NAME, SALARY, TENANT_ID, VERSION) values (excluded.ID, excluded.NAME,"
            + " excluded.SALARY, excluded.TENANT_ID, excluded.VERSION) when matched and"
            + " target.TENANT_ID = excluded.TENANT_ID then update set target.NAME = excluded.NAME,"
            + " target.SALARY = excluded.SALARY, target.VERSION = excluded.VERSION ;",
        assembleEntity(new MssqlDialect()));
  }

  @Test
  void oracle() {
    assertEquals(
        "merge into SALESMAN target using (select ? as ID, ? as NAME, ? as SALARY, ? as TENANT_ID,"
            + " ? as VERSION from dual) excluded on (target.ID = excluded.ID) when not matched then"
            + " insert (ID, NAME, SALARY, TENANT_ID, VERSION) values (excluded.ID, excluded.NAME,"
            + " excluded.SALARY, excluded.TENANT_ID, excluded.VERSION) when matched then update set"
            + " target.NAME = excluded.NAME, target.SALARY = excluded.SALARY, target.VERSION ="
            + " excluded.VERSION where target.TENANT_ID = excluded.TENANT_ID",
        assembleEntity(new OracleDialect()));
  }

  @Test
  void mysql5() {
    assertEquals(
        "insert into SALESMAN (ID, NAME, SALARY, TENANT_ID, VERSION) values (?, ?, ?, "
            + "?, ?)  on duplicate key update NAME = if(SALESMAN.TENANT_ID = "
            + "values(TENANT_ID), values(NAME), SALESMAN.NAME), SALARY = "
            + "if(SALESMAN.TENANT_ID = values(TENANT_ID), values(SALARY), SALESMAN.SALARY), "
            + "VERSION = if(SALESMAN.TENANT_ID = values(TENANT_ID), values(VERSION), "
            + "SALESMAN.VERSION)",
        assembleEntity(new MysqlDialect(MysqlDialect.MySqlVersion.V5)));
  }

  @Test
  void mysql8() {
    assertEquals(
        "insert into SALESMAN (ID, NAME, SALARY, TENANT_ID, VERSION) values (?, ?, ?, "
            + "?, ?) as excluded on duplicate key update NAME = if(SALESMAN.TENANT_ID = "
            + "excluded.TENANT_ID, excluded.NAME, SALESMAN.NAME), SALARY = "
            + "if(SALESMAN.TENANT_ID = excluded.TENANT_ID, excluded.SALARY, "
            + "SALESMAN.SALARY), VERSION = if(SALESMAN.TENANT_ID = excluded.TENANT_ID, "
            + "excluded.VERSION, SALESMAN.VERSION)",
        assembleEntity(new MysqlDialect(MysqlDialect.MySqlVersion.V8)));
  }

  @Test
  void mysql_tenantIdAssignedLast() {
    String sql =
        assembleValues(
            new MysqlDialect(MysqlDialect.MySqlVersion.V5),
            List.of(property("id"), property("name"), property("tenantId")),
            List.of(property("tenantId"), property("name")));
    assertTrue(
        sql.endsWith(
            " on duplicate key update NAME = if(SALESMAN.TENANT_ID = values(TENANT_ID), "
                + "values(NAME), SALESMAN.NAME), TENANT_ID = if(SALESMAN.TENANT_ID = "
                + "values(TENANT_ID), values(TENANT_ID), SALESMAN.TENANT_ID)"),
        sql);
  }

  @Test
  void tenantIdInDuplicateKeys() {
    List<EntityPropertyType<Salesman, ?>> keys =
        entityType.getEntityPropertyTypes().stream()
            .filter(p -> p.isId() || p.isTenantId())
            .collect(Collectors.toList());
    assertEquals(
        "insert into SALESMAN as target (ID, NAME, SALARY, TENANT_ID, VERSION) values (?, ?, ?, ?, ?)"
            + " on conflict (ID, TENANT_ID) do update set NAME = excluded.NAME, SALARY ="
            + " excluded.SALARY, VERSION = excluded.VERSION",
        assembleEntity(new PostgresDialect(), DuplicateKeyType.UPDATE, keys));
  }

  @Test
  void tenantIdNotInserted() {
    String sql =
        assembleValues(
            new PostgresDialect(),
            List.of(property("id"), property("name")),
            List.of(property("name")));
    assertFalse(sql.contains("TENANT_ID"), sql);
  }

  @Test
  void ignore() {
    assertEquals(
        "insert into SALESMAN as target (ID, NAME, SALARY, TENANT_ID, VERSION) values (?, ?, ?, ?, ?)"
            + " on conflict do nothing",
        assembleEntity(new PostgresDialect(), DuplicateKeyType.IGNORE, Collections.emptyList()));
  }
}
