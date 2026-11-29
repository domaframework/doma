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
package org.seasar.doma.internal.apt;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.seasar.doma.message.Message;
import org.seasar.doma.message.MessageArgumentsChecker;

/**
 * Checks that every use of a {@link Message} constant in the main sources of doma-processor, such
 * as {@code new AptException(Message.DOMA4xxx, element, new Object[] {...})} and {@link
 * Reporter#report}, passes exactly as many arguments as its pattern uses. These messages are the
 * compile errors that users see. See {@link MessageArgumentsChecker}.
 */
class MessageArgumentsTest {

  @Test
  void argumentsMatchPlaceholders() throws IOException {
    MessageArgumentsChecker.Result result = MessageArgumentsChecker.check(Path.of("src/main/java"));
    System.out.println("Checked " + result.checked() + " uses of Message constants");
    // Guard against a scan that silently finds nothing
    assertTrue(result.checked() > 300, "Too few uses were checked: " + result.checked());
    assertTrue(result.violations().isEmpty(), result::describeViolations);
  }
}
