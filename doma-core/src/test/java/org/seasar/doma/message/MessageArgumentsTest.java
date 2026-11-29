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

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.seasar.doma.DomaException;
import org.seasar.doma.jdbc.SqlLocationException;

/**
 * Checks that every use of a {@link Message} constant in the main sources passes exactly as many
 * arguments as its pattern uses.
 *
 * <p>{@link MessageFormat} prints a missing argument as its placeholder, such as {@code {3}}, and
 * drops an extra one, so neither mistake fails at runtime or in other tests.
 *
 * <p>The sources are attributed with the compiler API. For each constructor that takes a {@link
 * MessageResource}, the check follows its {@code super(...)} or {@code this(...)} call down to
 * {@link DomaException}, to find which of its parameters become the message arguments. A use of a
 * constant then counts the arguments that it passes to those parameters. A use that the check
 * cannot follow, such as a constant stored in a variable or arguments passed in an existing array,
 * fails too, so that no use goes unchecked.
 */
class MessageArgumentsTest {

  private static final Path SOURCES = Path.of("src/main/java");

  @Test
  void argumentsMatchPlaceholders() throws IOException {
    Scanner scanner = scan();
    System.out.println("Checked " + scanner.checked + " uses of Message constants");
    // Guard against a scan that silently finds nothing
    assertTrue(scanner.checked > 200, "Too few uses were checked: " + scanner.checked);
    assertTrue(
        scanner.violations.isEmpty(),
        () ->
            "Pass exactly the arguments that the message pattern uses. A missing argument is"
                + " printed as its placeholder, such as {1}, and an extra one is dropped, so change"
                + " the pattern or the arguments so that they match:\n"
                + String.join("\n", scanner.violations));
  }

  private static Scanner scan() throws IOException {
    List<Path> files;
    try (Stream<Path> stream = Files.walk(SOURCES)) {
      files = stream.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
      JavacTask task =
          (JavacTask)
              compiler.getTask(
                  null,
                  fileManager,
                  null,
                  List.of("-proc:none", "-classpath", System.getProperty("java.class.path")),
                  null,
                  fileManager.getJavaFileObjectsFromPaths(files));
      Iterable<? extends CompilationUnitTree> units = task.parse();
      task.analyze();
      Scanner scanner = new Scanner(task);
      for (CompilationUnitTree unit : units) {
        scanner.scanUnit(unit);
      }
      scanner.reportUnfollowedReferences();
      return scanner;
    }
  }

  /**
   * Where a message argument comes from in a constructor: one parameter, the elements of an array
   * or varargs parameter, or an expression that is not a parameter.
   */
  private record Slot(int param, boolean expand) {
    static final Slot FIXED = new Slot(-1, false);
  }

  private static class Scanner extends TreePathScanner<Void, Void> {

    private final Trees trees;

    private final Types types;

    private final Elements elements;

    private final TypeMirror messageResource;

    /** The message argument slots of each constructor, or empty if they cannot be found. */
    private final Map<ExecutableElement, Optional<List<Slot>>> slotsCache = new HashMap<>();

    /** Every reference to a Message constant, with where it is. */
    private final Map<Tree, String> references = new IdentityHashMap<>();

    /** The references that a check has followed. */
    private final Set<Tree> followed = Collections.newSetFromMap(new IdentityHashMap<>());

    private final List<String> violations = new ArrayList<>();

    private int checked;

    private CompilationUnitTree unit;

    Scanner(JavacTask task) {
      this.trees = Trees.instance(task);
      this.types = task.getTypes();
      this.elements = task.getElements();
      this.messageResource = elements.getTypeElement(MessageResource.class.getName()).asType();
    }

    void scanUnit(CompilationUnitTree unit) {
      this.unit = unit;
      scan(unit, null);
    }

    void reportUnfollowedReferences() {
      references.forEach(
          (tree, where) -> {
            if (!followed.contains(tree)) {
              violations.add(
                  where
                      + " cannot be checked. Pass the constant directly to an exception"
                      + " constructor, or call getMessage or getSimpleMessage on it");
            }
          });
    }

    // -------------------------------------------------------------------------------------------
    // Uses of Message constants

    @Override
    public Void visitIdentifier(IdentifierTree node, Void unused) {
      recordReference(node);
      return super.visitIdentifier(node, unused);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree node, Void unused) {
      recordReference(node);
      return super.visitMemberSelect(node, unused);
    }

    @Override
    public Void visitNewClass(NewClassTree node, Void unused) {
      checkConstructorCall(node.getArguments());
      return super.visitNewClass(node, unused);
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
      if (node.getMethodSelect() instanceof MemberSelectTree select
          && messageOf(select.getExpression()) != null) {
        ExpressionTree receiver = select.getExpression();
        switch (select.getIdentifier().toString()) {
          case "getMessage", "getSimpleMessage" -> {
            followed.add(receiver);
            check(receiver, countVarargs(node.getArguments(), 0), node);
          }
          // Reusing the pattern of another constant, as in Message itself, passes no argument
          case "getMessagePattern", "getCode", "name" -> followed.add(receiver);
          default -> {}
        }
      } else {
        // super(...) and this(...)
        checkConstructorCall(node.getArguments());
      }
      return super.visitMethodInvocation(node, unused);
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree node, Void unused) {
      // Message.DOMAnnnn::getMessage, which a functional interface calls with its parameters
      String name = node.getName().toString();
      ExpressionTree receiver = node.getQualifierExpression();
      if ((name.equals("getMessage") || name.equals("getSimpleMessage"))
          && messageOf(receiver) != null) {
        followed.add(receiver);
        check(receiver, functionalParameterCount(), node);
      }
      return super.visitMemberReference(node, unused);
    }

    /** Checks a call that passes a Message constant to a constructor. */
    private void checkConstructorCall(List<? extends ExpressionTree> args) {
      ExpressionTree messageArg =
          args.stream().filter(a -> messageOf(a) != null).findFirst().orElse(null);
      if (messageArg == null
          || !(trees.getElement(getCurrentPath()) instanceof ExecutableElement constructor)
          || constructor.getKind() != ElementKind.CONSTRUCTOR) {
        return;
      }
      followed.add(messageArg);
      Optional<List<Slot>> slots = slots(constructor);
      int count = slots.isPresent() ? count(slots.get(), args, constructor) : -1;
      check(messageArg, count, getCurrentPath().getLeaf());
    }

    /** Counts the message arguments that {@code args} pass to the slots, or returns -1. */
    private int count(
        List<Slot> slots, List<? extends ExpressionTree> args, ExecutableElement callee) {
      int count = 0;
      for (Slot slot : slots) {
        if (slot == Slot.FIXED || !slot.expand()) {
          count++;
          continue;
        }
        int n =
            callee.isVarArgs() && slot.param() == callee.getParameters().size() - 1
                ? countVarargs(args, slot.param())
                : countArray(args.get(slot.param()));
        if (n < 0) {
          return -1;
        }
        count += n;
      }
      return count;
    }

    private int countVarargs(List<? extends ExpressionTree> args, int start) {
      if (args.size() == start + 1) {
        ExpressionTree only = args.get(start);
        TypeMirror type = trees.getTypeMirror(new TreePath(getCurrentPath(), only));
        if (type != null && type.getKind() == TypeKind.ARRAY) {
          return countArray(only);
        }
      }
      return args.size() - start;
    }

    /** Counts the elements of an array written out in the call, or returns -1. */
    private int countArray(ExpressionTree arg) {
      if (arg instanceof NewArrayTree array && array.getInitializers() != null) {
        return array.getInitializers().size();
      }
      return -1;
    }

    /** Returns the number of parameters of the functional interface of the current tree. */
    private int functionalParameterCount() {
      if (!(trees.getTypeMirror(getCurrentPath()) instanceof DeclaredType declared)) {
        return -1;
      }
      for (ExecutableElement method :
          ElementFilter.methodsIn(elements.getAllMembers((TypeElement) declared.asElement()))) {
        if (method.getModifiers().contains(Modifier.ABSTRACT)) {
          ExecutableType type = (ExecutableType) types.asMemberOf(declared, method);
          List<? extends TypeMirror> params = type.getParameterTypes();
          boolean array = params.size() == 1 && params.get(0).getKind() == TypeKind.ARRAY;
          return array ? -1 : params.size();
        }
      }
      return -1;
    }

    private void check(ExpressionTree messageTree, int count, Tree call) {
      Message message = messageOf(messageTree);
      String where = location(call) + " " + message.name();
      if (count < 0) {
        violations.add(
            where
                + " cannot be checked. Pass the message arguments directly, not in an existing"
                + " array");
        return;
      }
      checked++;
      int expected =
          new MessageFormat(message.getMessagePattern()).getFormatsByArgumentIndex().length;
      if (count != expected) {
        violations.add(where + " uses " + expected + " argument(s), but " + count + " are passed");
      }
    }

    // -------------------------------------------------------------------------------------------
    // Message argument slots of constructors

    /**
     * Returns where the message arguments of a constructor come from, by following its {@code
     * super(...)} or {@code this(...)} call down to {@link DomaException}.
     */
    private Optional<List<Slot>> slots(ExecutableElement constructor) {
      if (slotsCache.containsKey(constructor)) {
        return slotsCache.get(constructor);
      }
      slotsCache.put(constructor, Optional.empty()); // guards against a cycle
      Optional<List<Slot>> result = computeSlots(constructor);
      slotsCache.put(constructor, result);
      return result;
    }

    private Optional<List<Slot>> computeSlots(ExecutableElement constructor) {
      TypeElement owner = (TypeElement) constructor.getEnclosingElement();
      List<? extends VariableElement> params = constructor.getParameters();
      int last = params.size() - 1;
      if (owner.getQualifiedName().contentEquals(DomaException.class.getName())) {
        // DomaException(MessageResource, Object...) and (MessageResource, Throwable, Object...)
        return Optional.of(List.of(new Slot(last, true)));
      }
      if (owner.getQualifiedName().contentEquals(SqlLocationException.class.getName())) {
        // The SQL, the line, and the column become {0}, {1}, and {2}; see prependLocation
        return Optional.of(
            List.of(
                new Slot(last - 3, false),
                new Slot(last - 2, false),
                new Slot(last - 1, false),
                new Slot(last, true)));
      }
      TreePath path = trees.getPath(constructor);
      if (path == null) {
        return Optional.empty();
      }
      MethodInvocationTree delegation = delegation((MethodTree) path.getLeaf());
      if (delegation == null) {
        return Optional.empty();
      }
      TreePath delegationPath = TreePath.getPath(path, delegation);
      if (!(trees.getElement(delegationPath) instanceof ExecutableElement target)) {
        return Optional.empty();
      }
      Optional<List<Slot>> targetSlots = slots(target);
      if (targetSlots.isEmpty()) {
        return Optional.empty();
      }
      List<? extends ExpressionTree> args = delegation.getArguments();
      List<Slot> result = new ArrayList<>();
      for (Slot slot : targetSlots.get()) {
        if (slot == Slot.FIXED) {
          result.add(Slot.FIXED);
          continue;
        }
        List<? extends ExpressionTree> passed =
            slot.expand() && target.isVarArgs() && slot.param() == target.getParameters().size() - 1
                ? args.subList(slot.param(), args.size())
                : List.of(args.get(slot.param()));
        if (slot.expand() && passed.size() == 1 && isArray(delegationPath, passed.get(0))) {
          // The elements of an array become the message arguments
          ExpressionTree only = passed.get(0);
          int param = paramIndex(delegationPath, only, params);
          if (param >= 0) {
            result.add(new Slot(param, true));
            continue;
          }
          if (!(only instanceof NewArrayTree array) || array.getInitializers() == null) {
            return Optional.empty(); // an array that cannot be counted
          }
          passed = array.getInitializers();
        }
        for (ExpressionTree arg : passed) {
          int param = paramIndex(delegationPath, arg, params);
          result.add(param < 0 ? Slot.FIXED : new Slot(param, false));
        }
      }
      return Optional.of(result);
    }

    private boolean isArray(TreePath parent, ExpressionTree tree) {
      TypeMirror type = trees.getTypeMirror(new TreePath(parent, tree));
      return type != null && type.getKind() == TypeKind.ARRAY;
    }

    /** Returns the {@code super(...)} or {@code this(...)} call that starts a constructor. */
    private MethodInvocationTree delegation(MethodTree constructor) {
      BlockTree body = constructor.getBody();
      if (body == null || body.getStatements().isEmpty()) {
        return null;
      }
      StatementTree first = body.getStatements().get(0);
      if (first instanceof ExpressionStatementTree statement
          && statement.getExpression() instanceof MethodInvocationTree invocation
          && invocation.getMethodSelect() instanceof IdentifierTree name
          && (name.getName().contentEquals("super") || name.getName().contentEquals("this"))) {
        return invocation;
      }
      return null;
    }

    /** Returns the index of the parameter that {@code arg} refers to, or -1. */
    private int paramIndex(
        TreePath delegationPath, ExpressionTree arg, List<? extends VariableElement> params) {
      if (!(arg instanceof IdentifierTree)) {
        return -1;
      }
      Element element = trees.getElement(new TreePath(delegationPath, arg));
      return params.indexOf(element);
    }

    // -------------------------------------------------------------------------------------------
    // Helpers

    private void recordReference(Tree tree) {
      Message message = messageOf(tree);
      if (message != null) {
        references.put(tree, location(tree) + " " + message.name());
      }
    }

    /** Returns the Message constant that {@code tree} refers to, or null. */
    private Message messageOf(Tree tree) {
      Element element = trees.getElement(new TreePath(getCurrentPath(), tree));
      if (element == null
          || element.getKind() != ElementKind.ENUM_CONSTANT
          || !((TypeElement) element.getEnclosingElement())
              .getQualifiedName()
              .contentEquals(Message.class.getName())) {
        return null;
      }
      return Message.valueOf(element.getSimpleName().toString());
    }

    private String location(Tree tree) {
      long position = trees.getSourcePositions().getStartPosition(unit, tree);
      long line = unit.getLineMap().getLineNumber(position);
      Path file = Path.of(unit.getSourceFile().toUri());
      return SOURCES.toAbsolutePath().relativize(file) + ":" + line;
    }
  }
}
