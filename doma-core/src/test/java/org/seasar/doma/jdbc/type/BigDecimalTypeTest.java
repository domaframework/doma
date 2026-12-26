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
package org.seasar.doma.jdbc.type;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

public class BigDecimalTypeTest {

  private final BigDecimalType type = new BigDecimalType();

  @Test
  public void testConvertToLogFormat_plain() {
    assertEquals("12300", type.convertToLogFormat(new BigDecimal("1.23E+4")));
    assertEquals("0.000123", type.convertToLogFormat(new BigDecimal("1.23E-4")));
    assertEquals("123.45", type.convertToLogFormat(new BigDecimal("123.45")));
  }

  @Test
  public void testConvertToLogFormat_hugePositiveExponent() {
    assertEquals("1E+100000000", type.convertToLogFormat(new BigDecimal("1E+100000000")));
  }

  @Test
  public void testConvertToLogFormat_hugeNegativeExponent() {
    assertEquals("1E-100000000", type.convertToLogFormat(new BigDecimal("1E-100000000")));
  }

  @Test
  public void testConvertToLogFormat_boundary() {
    BigDecimal value = BigDecimal.ONE.scaleByPowerOfTen(BigDecimalType.MAX_PLAIN_STRING_PADDING);
    assertEquals(
        BigDecimalType.MAX_PLAIN_STRING_PADDING + 1, type.convertToLogFormat(value).length());
    assertEquals(
        "1E+" + (BigDecimalType.MAX_PLAIN_STRING_PADDING + 1),
        type.convertToLogFormat(value.scaleByPowerOfTen(1)));
  }

  @Test
  public void testConvertToLogFormat_null() {
    assertEquals("null", type.convertToLogFormat(null));
  }
}
