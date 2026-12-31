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

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.seasar.doma.internal.jdbc.sql.PreparedSqlBuilder;
import org.seasar.doma.jdbc.entity.EntityPropertyType;
import org.seasar.doma.jdbc.entity.EntityType;
import org.seasar.doma.jdbc.query.DuplicateKeyType;
import org.seasar.doma.jdbc.query.InsertRow;
import org.seasar.doma.jdbc.query.QueryOperand;
import org.seasar.doma.jdbc.query.QueryOperandPair;
import org.seasar.doma.jdbc.query.UpsertAssembler;
import org.seasar.doma.jdbc.query.UpsertAssemblerContext;
import org.seasar.doma.jdbc.query.UpsertAssemblerSupport;

public class MysqlUpsertAssembler implements UpsertAssembler {
  private final PreparedSqlBuilder buf;
  private final EntityType<?> entityType;
  private final DuplicateKeyType duplicateKeyType;
  private final UpsertAssemblerSupport upsertAssemblerSupport;
  private final List<? extends EntityPropertyType<?, ?>> insertPropertyTypes;
  private final List<InsertRow> insertRows;
  private final List<QueryOperandPair> setValues;
  private final EntityPropertyType<?, ?> tenantIdPropertyType;
  private final QueryOperand.Visitor queryOperandVisitor = new QueryOperandVisitor();
  private final MysqlDialect.MySqlVersion version;

  public MysqlUpsertAssembler(UpsertAssemblerContext context, MysqlDialect.MySqlVersion version) {
    this.buf = context.buf;
    this.entityType = context.entityType;
    this.duplicateKeyType = context.duplicateKeyType;
    this.insertPropertyTypes = context.insertPropertyTypes;
    this.insertRows = context.insertRows;
    this.setValues = context.setValues;
    this.tenantIdPropertyType = context.tenantIdPropertyType;
    this.version = version;
    this.upsertAssemblerSupport = new UpsertAssemblerSupport(context.naming, context.dialect);
  }

  @Override
  public void assemble() {
    buf.appendSql("insert");
    if (duplicateKeyType == DuplicateKeyType.IGNORE) {
      buf.appendSql(" ignore");
    }
    buf.appendSql(" into ");
    tableNameOnly(entityType);
    join(insertPropertyTypes, ", ", " (", ")", buf, this::column);
    buf.appendSql(" values ");
    join(
        insertRows,
        ", ",
        "",
        "",
        buf,
        row -> join(row, ", ", "(", ")", buf, p -> p.accept(queryOperandVisitor)));
    switch (version) {
      case V5:
        buf.appendSql(" ");
        break;
      case V8:
        buf.appendSql(" as ");
        excludeAlias();
        break;
      default:
        throw new IllegalStateException(version.toString());
    }
    if (duplicateKeyType == DuplicateKeyType.UPDATE) {
      buf.appendSql(" on duplicate key update ");
      join(
          orderSetValues(),
          ", ",
          "",
          "",
          buf,
          p -> {
            column(p.getLeft().getEntityPropertyType());
            buf.appendSql(" = ");
            if (tenantIdPropertyType == null) {
              p.getRight().accept(queryOperandVisitor);
            } else {
              // MySQL has no WHERE clause for ON DUPLICATE KEY UPDATE, so keep the current value
              // unless the existing row belongs to the incoming tenant. The columns of the
              // existing row are qualified with the table name, because the row alias of MySQL 8
              // makes unqualified column names ambiguous.
              buf.appendSql("if(");
              qualifiedColumn(tenantIdPropertyType);
              buf.appendSql(" = ");
              new QueryOperand.Prop(tenantIdPropertyType).accept(queryOperandVisitor);
              buf.appendSql(", ");
              p.getRight().accept(queryOperandVisitor);
              buf.appendSql(", ");
              qualifiedColumn(p.getLeft().getEntityPropertyType());
              buf.appendSql(")");
            }
          });
    }
  }

  /**
   * Returns the set values with the tenant ID assignment, if any, moved to the end.
   *
   * <p>MySQL evaluates the assignments of ON DUPLICATE KEY UPDATE from left to right, and an
   * assignment sees the columns that the preceding assignments updated. The tenant ID comparison in
   * each assignment must see the tenant ID of the existing row, so the tenant ID must be updated
   * last.
   */
  private List<QueryOperandPair> orderSetValues() {
    if (tenantIdPropertyType == null) {
      return setValues;
    }
    String tenantIdName = tenantIdPropertyType.getName();
    List<QueryOperandPair> others = new ArrayList<>(setValues.size());
    List<QueryOperandPair> tenantIds = new ArrayList<>(1);
    for (QueryOperandPair pair : setValues) {
      if (pair.getLeft().getEntityPropertyType().getName().equals(tenantIdName)) {
        tenantIds.add(pair);
      } else {
        others.add(pair);
      }
    }
    others.addAll(tenantIds);
    return others;
  }

  private void tableNameOnly(EntityType<?> entityType) {
    String sql =
        this.upsertAssemblerSupport.targetTable(
            entityType, UpsertAssemblerSupport.TableNameType.NAME);
    buf.appendSql(sql);
  }

  private void excludeAlias() {
    String sql = this.upsertAssemblerSupport.excludeAlias();
    buf.appendSql(sql);
  }

  private void column(EntityPropertyType<?, ?> propertyType) {
    String sql = this.upsertAssemblerSupport.prop(propertyType);
    buf.appendSql(sql);
  }

  private void qualifiedColumn(EntityPropertyType<?, ?> propertyType) {
    String table =
        this.upsertAssemblerSupport.targetTable(
            entityType, UpsertAssemblerSupport.TableNameType.NAME);
    buf.appendSql(table);
    buf.appendSql(".");
    column(propertyType);
  }

  private <T> void join(
      Iterable<T> iterable,
      String delimiter,
      String start,
      String end,
      PreparedSqlBuilder buf,
      Consumer<T> consumer) {
    buf.appendSql(start);
    for (T val : iterable) {
      consumer.accept(val);
      buf.appendSql(delimiter);
    }
    buf.cutBackSql(delimiter.length());
    buf.appendSql(end);
  }

  class QueryOperandVisitor implements QueryOperand.Visitor {
    @Override
    public void visit(QueryOperand.Param param) {
      buf.appendParameter(param.inParameter);
    }

    @Override
    public void visit(QueryOperand.Prop prop) {
      switch (version) {
        case V5:
          {
            String sql =
                upsertAssemblerSupport.excludeProp(
                    prop.propertyType, UpsertAssemblerSupport.ColumnNameType.NAME);
            buf.appendSql("values(");
            buf.appendSql(sql);
            buf.appendSql(")");
            break;
          }
        case V8:
          {
            String sql =
                upsertAssemblerSupport.excludeProp(
                    prop.propertyType, UpsertAssemblerSupport.ColumnNameType.NAME_ALIAS);
            buf.appendSql(sql);
            break;
          }
        default:
          throw new IllegalStateException(version.toString());
      }
    }
  }
}
