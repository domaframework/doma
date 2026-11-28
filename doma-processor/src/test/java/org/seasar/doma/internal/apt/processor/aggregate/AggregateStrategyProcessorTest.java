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
package org.seasar.doma.internal.apt.processor.aggregate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.Extension;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestTemplateInvocationContext;
import org.junit.jupiter.api.extension.TestTemplateInvocationContextProvider;
import org.seasar.doma.internal.apt.AbstractCompilerTest;
import org.seasar.doma.internal.apt.DomaProcessor;
import org.seasar.doma.internal.apt.GeneratedClassNameParameterResolver;
import org.seasar.doma.internal.apt.ResourceParameterResolver;
import org.seasar.doma.internal.apt.SimpleParameterResolver;
import org.seasar.doma.message.Message;

class AggregateStrategyProcessorTest extends AbstractCompilerTest {

  @BeforeEach
  void beforeEach() {
    addProcessor(new DomaProcessor());
    addCompilationUnit(Emp.class);
    addCompilationUnit(Dept.class);
    addCompilationUnit(Address.class);
    addCompilationUnit(ChildEntity.class);
  }

  @TestTemplate
  @ExtendWith(SuccessInvocationContextProvider.class)
  void success(Class<?> clazz, URL expectedResourceUrl, String generatedClassName, String[] options)
      throws Exception {
    addOption(options);
    addCompilationUnit(clazz);
    compile();
    assertEqualsGeneratedSourceWithResource(expectedResourceUrl, generatedClassName);
    assertTrue(getCompiledResult());
    assertNoMessage(Message.DOMA4502);
  }

  @Test
  void warning_rootEntityWithoutId() throws Exception {
    addCompilationUnit(NoIdDept.class);
    addCompilationUnit(NoIdRootStrategy.class);
    compile();
    assertTrue(getCompiledResult());
    assertMessage(Message.DOMA4502);
  }

  @Test
  void warning_suppressed() throws Exception {
    addCompilationUnit(NoIdDept.class);
    addCompilationUnit(SuppressedNoIdRootStrategy.class);
    compile();
    assertTrue(getCompiledResult());
    assertNoMessage(Message.DOMA4502);
  }

  @Test
  void warning_associatedEntityWithoutId() throws Exception {
    addCompilationUnit(IdDept.class);
    addCompilationUnit(NoIdEmp.class);
    addCompilationUnit(NoIdTargetStrategy.class);
    compile();
    assertTrue(getCompiledResult());
    assertMessage(Message.DOMA4502);
  }

  static class SuccessInvocationContextProvider implements TestTemplateInvocationContextProvider {
    @Override
    public boolean supportsTestTemplate(ExtensionContext context) {
      return true;
    }

    @Override
    public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(
        ExtensionContext context) {
      return Stream.of(
          invocationContext(EmpStrategy.class),
          invocationContext(DeptStrategy.class),
          invocationContext(ChildEntityStrategy.class),
          invocationContext(EmpStrategy_BiConsumer.class));
    }

    private TestTemplateInvocationContext invocationContext(
        Class<?> compilationUnit, String... options) {
      return new TestTemplateInvocationContext() {
        @Override
        public String getDisplayName(int invocationIndex) {
          return compilationUnit.getSimpleName();
        }

        @Override
        public List<Extension> getAdditionalExtensions() {
          return Arrays.asList(
              new SimpleParameterResolver(compilationUnit),
              new ResourceParameterResolver(compilationUnit),
              new GeneratedClassNameParameterResolver(compilationUnit),
              new SimpleParameterResolver(options));
        }
      };
    }

    private TestTemplateInvocationContext invocationContext(
        Class<?> compilationUnit, Class<?> annotatedClass, String... options) {
      return new TestTemplateInvocationContext() {
        @Override
        public String getDisplayName(int invocationIndex) {
          return compilationUnit.getSimpleName();
        }

        @Override
        public List<Extension> getAdditionalExtensions() {
          return Arrays.asList(
              new SimpleParameterResolver(compilationUnit),
              new ResourceParameterResolver(compilationUnit),
              new GeneratedClassNameParameterResolver(annotatedClass),
              new SimpleParameterResolver(options));
        }
      };
    }
  }

  @TestTemplate
  @ExtendWith(ErrorInvocationContextProvider.class)
  void error(Class<?> clazz, Message message, String... options) throws Exception {
    addOption(options);
    addCompilationUnit(clazz);
    compile();
    assertFalse(getCompiledResult());
    assertMessage(message);
  }

  static class ErrorInvocationContextProvider implements TestTemplateInvocationContextProvider {
    @Override
    public boolean supportsTestTemplate(ExtensionContext context) {
      return true;
    }

    @Override
    public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(
        ExtensionContext context) {
      return Stream.of(
          invocationContext(NonInterface.class, Message.DOMA4482),
          invocationContext(InvalidRoot.class, Message.DOMA4478),
          invocationContext(DuplicateTableAlias.class, Message.DOMA4481),
          invocationContext(BlankPropertyPath.class, Message.DOMA4472),
          invocationContext(BlankTableAlias.class, Message.DOMA4468),
          invocationContext(NonBiFunction.class, Message.DOMA4465),
          invocationContext(Invalid1stParamTypeOfBiFunction.class, Message.DOMA4466),
          invocationContext(Invalid2ndParamTypeOfBiFunction.class, Message.DOMA4466),
          invocationContext(Invalid3rdParamTypeOfBiFunction.class, Message.DOMA4466),
          invocationContext(Invalid1stAnd3rdTypeParamsOfBiFunction.class, Message.DOMA4467),
          invocationContext(InvalidAssociationSource.class, Message.DOMA4475),
          invocationContext(InvalidAssociationTarget.class, Message.DOMA4476),
          invocationContext(InvalidPropertyPath.class, Message.DOMA4474),
          invocationContext(Subtype.class, Message.DOMA4487),
          invocationContext(DuplicatePropertyPath.class, Message.DOMA4489),
          invocationContext(UnreachableAssociation.class, Message.DOMA4488),
          invocationContext(Invalid1stParamTypeOfBiConsumer.class, Message.DOMA4497),
          invocationContext(Invalid2ndParamTypeOfBiConsumer.class, Message.DOMA4497));
    }

    private TestTemplateInvocationContext invocationContext(
        Class<?> clazz, Message message, String... options) {
      return new TestTemplateInvocationContext() {
        @Override
        public String getDisplayName(int invocationIndex) {
          return clazz.getSimpleName();
        }

        @Override
        public List<Extension> getAdditionalExtensions() {
          return Arrays.asList(
              new SimpleParameterResolver(clazz),
              new SimpleParameterResolver(message),
              new SimpleParameterResolver(options));
        }
      };
    }
  }
}
