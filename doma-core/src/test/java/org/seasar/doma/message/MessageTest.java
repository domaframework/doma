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
package org.seasar.doma.message;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

public class MessageTest {

  @Test
  public void testDOMA0001() {
    String message = Message.DOMA0001.getMessage("aaa", "bbb");
    assertNotNull(message);
    System.out.println(message);
  }

  @Test
  public void testDOMA4019() {
    String message = Message.DOMA4019.getMessage("aaa", "bbb");
    assertNotNull(message);
    System.out.println(message);
  }

  @Test
  public void testDOMA4501() {
    String message = Message.DOMA4501.getMessage("Update");
    assertTrue(message.contains("because @Update generates"), message);
    assertTrue(message.contains("set \"sqlFile = true\" in @Update"), message);
  }

  @Test
  public void testDOMA4502() {
    String message = Message.DOMA4502.getMessage("example.Dept", "example.DeptStrategy");
    assertTrue(message.contains("The entity class \"example.Dept\" has no property"), message);
    assertTrue(message.contains("the aggregate strategy \"example.DeptStrategy\""), message);
  }

  @Test
  public void testDOMA4021() {
    String message = Message.DOMA4021.getMessage("aaa", "bbb");
    assertNotNull(message);
    System.out.println(message);
  }
}
