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
package org.seasar.doma.it.dao;

import java.util.List;
import java.util.Optional;
import org.seasar.doma.BatchDelete;
import org.seasar.doma.BatchInsert;
import org.seasar.doma.BatchUpdate;
import org.seasar.doma.Dao;
import org.seasar.doma.Delete;
import org.seasar.doma.Insert;
import org.seasar.doma.MultiInsert;
import org.seasar.doma.Returning;
import org.seasar.doma.Select;
import org.seasar.doma.Update;
import org.seasar.doma.it.entity.Salesman;
import org.seasar.doma.jdbc.query.DuplicateKeyType;

/**
 * @author nakamura
 */
@Dao
public interface SalesmanDao {

  @Select
  Salesman selectById(Integer id);

  @Select
  List<Salesman> selectAll();

  @Update
  int update(Salesman salesman);

  @BatchUpdate
  int[] update(List<Salesman> salesman);

  @Delete
  int delete(Salesman salesman);

  @BatchDelete
  int[] delete(List<Salesman> salesman);

  @Insert(duplicateKeyType = DuplicateKeyType.UPDATE)
  int insertOnDuplicateKeyUpdate(Salesman salesman);

  @BatchInsert(duplicateKeyType = DuplicateKeyType.UPDATE)
  int[] insertOnDuplicateKeyUpdate(List<Salesman> salesmen);

  @MultiInsert(duplicateKeyType = DuplicateKeyType.UPDATE)
  int insertMultiRowsOnDuplicateKeyUpdate(List<Salesman> salesmen);

  @Insert(returning = @Returning, duplicateKeyType = DuplicateKeyType.UPDATE)
  Optional<Salesman> insertOnDuplicateKeyUpdateReturning(Salesman salesman);
}
