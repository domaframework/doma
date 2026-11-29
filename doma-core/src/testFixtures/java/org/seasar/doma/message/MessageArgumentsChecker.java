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

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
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
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.seasar.doma.DomaException;
import org.seasar.doma.jdbc.SqlLocationException;

/**
 * Checks that every use of a {@link Message} constant in a source tree passes exactly as many
 * arguments as its pattern uses.
 *
 * <p>{@link MessageFormat} prints a missing argument as its placeholder, such as {@code {3}}, and
 * drops an extra one, so neither mistake fails at runtime or in other tests.
 *
 * <p>The sources are attributed with the compiler API, with the classpath of the running JVM. When
 * a constant is passed to a constructor or method as a {@link MessageResource}, the check follows
 * what the callee does with that parameter: passes it on to another constructor or method, such as
 * {@code super(...)}, or calls {@link MessageResource#getMessage} on it. It stops at {@link
 * DomaException}, which formats the message, and so finds which parameters of the callee become the
 * message arguments. A use of a constant then counts the arguments that it passes to those
 * parameters. A use that the check cannot follow, such as a constant stored in a variable or
 * arguments passed in an existing array, is reported too, so that no use goes unchecked.
 */
public final class MessageArgumentsChecker {

  private MessageArgumentsChecker() {}

  /**
   * The result of a check.
   *
   * @param checked the number of uses that were checked
   * @param violations the uses whose arguments do not match their pattern or that cannot be checked
   */
  public record Result(int checked, List<String> violations) {

    /** Returns a message that lists the violations and says how to fix them. */
    public String describeViolations() {
      return "Pass exactly the arguments that the message pattern uses. A missing argument is"
          + " printed as its placeholder, such as {1}, and an extra one is dropped, so change"
          + " the pattern or the arguments so that they match:\n"
          + String.join("\n", violations);
    }
  }

  /**
   * Checks the Java sources under a directory.
   *
   * @param sources the directory of the sources, such as {@code src/main/java}
   * @return the result
   * @throws IOException if the sources cannot be read
   */
  public static Result check(Path sources) throws IOException {
    List<Path> files;
    try (Stream<Path> stream = Files.walk(sources)) {
      // Without module-info.java, the sources and the classpath are in the unnamed module
      files =
          stream
              .filter(p -> p.toString().endsWith(".java"))
              .filter(p -> !p.getFileName().toString().equals("module-info.java"))
              .collect(Collectors.toList());
    }
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    try (StandardJavaFileManager fileManager =
        compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
      JavacTask task =
          (JavacTask)
              compiler.getTask(
                  null,
                  fileManager,
                  diagnostics,
                  List.of("-proc:none", "-classpath", System.getProperty("java.class.path")),
                  null,
                  fileManager.getJavaFileObjectsFromPaths(files));
      Iterable<? extends CompilationUnitTree> units = task.parse();
      task.analyze();
      List<String> errors =
          diagnostics.getDiagnostics().stream()
              .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
              .map(Object::toString)
              .collect(Collectors.toList());
      if (!errors.isEmpty()) {
        throw new IllegalStateException(
            "The sources cannot be attributed, so they cannot be checked:\n"
                + String.join("\n", errors));
      }
      Scanner scanner = new Scanner(task, sources);
      for (CompilationUnitTree unit : units) {
        scanner.scanUnit(unit);
      }
      scanner.reportUnfollowedReferences();
      return new Result(scanner.checked, List.copyOf(scanner.violations));
    }
  }

  /**
   * Where a message argument comes from in a callee: one parameter, the elements of an array or
   * varargs parameter, or an expression that is not a parameter.
   */
  private record Slot(int param, boolean expand) {
    static final Slot FIXED = new Slot(-1, false);
  }

  /**
   * How a callee formats the message passed in one of its parameters.
   *
   * @param known whether the check could follow the parameter
   * @param slots where the message arguments come from, or null if the callee does not format the
   *     message
   */
  private record Formatting(boolean known, List<Slot> slots) {
    static final Formatting UNKNOWN = new Formatting(false, null);
    static final Formatting NONE = new Formatting(true, null);

    static Formatting of(List<Slot> slots) {
      return new Formatting(true, List.copyOf(slots));
    }
  }

  /** A parameter of a callee, or its receiver if {@code index} is -1. */
  private record Key(ExecutableElement callee, int index) {}

  private static class Scanner extends TreePathScanner<Void, Void> {

    private final Trees trees;

    private final Types types;

    private final Elements elements;

    private final Path sources;

    private final TypeMirror messageResource;

    private final Map<Key, Formatting> formattingCache = new HashMap<>();

    /** Every reference to a Message constant, with where it is. */
    private final Map<Tree, String> references = new IdentityHashMap<>();

    /** The references that a check has followed. */
    private final Set<Tree> followed = Collections.newSetFromMap(new IdentityHashMap<>());

    private final List<String> violations = new ArrayList<>();

    private int checked;

    private CompilationUnitTree unit;

    Scanner(JavacTask task, Path sources) {
      this.trees = Trees.instance(task);
      this.types = task.getTypes();
      this.elements = task.getElements();
      this.sources = sources;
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
                      + " cannot be checked. Pass the constant directly to a constructor or"
                      + " method parameter of type MessageResource or Message, or call getMessage"
                      + " or getSimpleMessage on it");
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
      checkCall(node.getArguments());
      return super.visitNewClass(node, unused);
    }

    @Override
    public Void visitBinary(BinaryTree node, Void unused) {
      // Comparing a constant, as in suppressMessage == Message.DOMAnnnn, formats no message
      if (node.getKind() == Tree.Kind.EQUAL_TO || node.getKind() == Tree.Kind.NOT_EQUAL_TO) {
        for (ExpressionTree operand : List.of(node.getLeftOperand(), node.getRightOperand())) {
          if (messageOf(operand) != null) {
            followed.add(operand);
          }
        }
      }
      return super.visitBinary(node, unused);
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
        checkCall(node.getArguments());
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

    /** Checks a call that passes a Message constant to a constructor or method. */
    private void checkCall(List<? extends ExpressionTree> args) {
      if (!(trees.getElement(getCurrentPath()) instanceof ExecutableElement callee)) {
        return;
      }
      for (int i = 0; i < args.size(); i++) {
        ExpressionTree messageArg = args.get(i);
        if (messageOf(messageArg) == null || !takesMessageResource(callee, i)) {
          // Left unfollowed, so that reportUnfollowedReferences reports it
          continue;
        }
        followed.add(messageArg);
        Formatting formatting = formatting(callee, i);
        if (!formatting.known()) {
          violations.add(
              location(getCurrentPath().getLeaf())
                  + " "
                  + messageOf(messageArg).name()
                  + " cannot be checked, because the check cannot follow how "
                  + describe(callee)
                  + " formats the message. Make it pass its MessageResource parameter on to one"
                  + " constructor or method that formats it, such as super(...) or getMessage(...),"
                  + " and pass the message arguments as they are");
          continue;
        }
        if (formatting.slots() != null) {
          int count = count(formatting.slots(), args, callee);
          check(messageArg, count, getCurrentPath().getLeaf());
        }
      }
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
                + " cannot be checked. Pass the message arguments directly, or in an array"
                + " created in the call such as new Object[] {a, b}, not in an existing array");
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
    // How callees format a message

    /**
     * Returns how a callee formats the message passed in a parameter, or in its receiver if {@code
     * index} is -1.
     */
    private Formatting formatting(ExecutableElement callee, int index) {
      Key key = new Key(callee, index);
      Formatting cached = formattingCache.get(key);
      if (cached != null) {
        return cached;
      }
      formattingCache.put(key, Formatting.UNKNOWN); // guards against a cycle
      Formatting result = computeFormatting(callee, index);
      formattingCache.put(key, result);
      return result;
    }

    private Formatting computeFormatting(ExecutableElement callee, int index) {
      TypeElement owner = (TypeElement) callee.getEnclosingElement();
      List<? extends VariableElement> params = callee.getParameters();
      int last = params.size() - 1;
      if (index < 0) {
        // messageResource.getMessage(args) and getSimpleMessage(args) format the message
        String name = callee.getSimpleName().toString();
        boolean formats = name.equals("getMessage") || name.equals("getSimpleMessage");
        return formats && types.isAssignable(owner.asType(), messageResource) && last >= 0
            ? Formatting.of(List.of(new Slot(last, true)))
            : Formatting.UNKNOWN;
      }
      if (callee.getKind() == ElementKind.CONSTRUCTOR) {
        if (owner.getQualifiedName().contentEquals(DomaException.class.getName())) {
          // DomaException(MessageResource, Object...) and (MessageResource, Throwable, Object...)
          return Formatting.of(List.of(new Slot(last, true)));
        }
        if (owner.getQualifiedName().contentEquals(SqlLocationException.class.getName())) {
          // The SQL, the line, and the column become {0}, {1}, and {2}; see prependLocation
          return Formatting.of(
              List.of(
                  new Slot(last - 3, false),
                  new Slot(last - 2, false),
                  new Slot(last - 1, false),
                  new Slot(last, true)));
        }
      }
      TreePath path = trees.getPath(callee);
      if (path == null) {
        return Formatting.UNKNOWN; // no source
      }
      VariableElement param = params.get(index);
      List<TreePath> uses = new ArrayList<>();
      new TreePathScanner<Void, Void>() {
        @Override
        public Void visitIdentifier(IdentifierTree node, Void unused) {
          if (param.equals(trees.getElement(getCurrentPath()))) {
            uses.add(getCurrentPath());
          }
          return super.visitIdentifier(node, unused);
        }
      }.scan(path, null);
      Formatting result = Formatting.NONE;
      for (TreePath use : uses) {
        Formatting formatting = formattingOfUse(use, params);
        if (!formatting.known()) {
          return Formatting.UNKNOWN;
        }
        if (formatting.slots() == null) {
          continue;
        }
        if (result.slots() != null && !result.equals(formatting)) {
          return Formatting.UNKNOWN; // formatted in two ways
        }
        result = formatting;
      }
      return result;
    }

    /**
     * Returns how one use of a MessageResource parameter in the body of {@code params}' callee
     * formats the message, in terms of those parameters.
     */
    private Formatting formattingOfUse(TreePath use, List<? extends VariableElement> params) {
      TreePath parentPath = use.getParentPath();
      Tree parent = parentPath.getLeaf();
      if (parent instanceof MemberSelectTree select) {
        String name = select.getIdentifier().toString();
        if (!name.equals("getMessage") && !name.equals("getSimpleMessage")) {
          return Formatting.NONE; // such as getCode() or getMessagePattern()
        }
        TreePath invocationPath = parentPath.getParentPath();
        if (!(invocationPath.getLeaf() instanceof MethodInvocationTree invocation)) {
          return Formatting.UNKNOWN; // a method reference
        }
        return passOn(invocationPath, invocation.getArguments(), -1, params);
      }
      List<? extends ExpressionTree> args;
      if (parent instanceof MethodInvocationTree invocation) {
        args = invocation.getArguments();
      } else if (parent instanceof NewClassTree newClass) {
        args = newClass.getArguments();
      } else if (parent.getKind() == Tree.Kind.EQUAL_TO
          || parent.getKind() == Tree.Kind.NOT_EQUAL_TO) {
        return Formatting.NONE; // such as message == other
      } else {
        return Formatting.UNKNOWN; // stored, returned, or passed in some other way
      }
      int index = args.indexOf((ExpressionTree) use.getLeaf());
      if (index < 0 || !(trees.getElement(parentPath) instanceof ExecutableElement callee)) {
        return Formatting.UNKNOWN;
      }
      if (takesMessageResource(callee, index)) {
        return passOn(parentPath, args, index, params);
      }
      if (isDiscardedObjectsCall(callee, parentPath)) {
        return Formatting.NONE; // Objects.requireNonNull(messageResource) and the like
      }
      // A parameter of type Object cannot format the message without a cast
      return takesObject(callee, index) ? Formatting.NONE : Formatting.UNKNOWN;
    }

    /**
     * Returns whether a call is to a method of {@link java.util.Objects}, discarding its result.
     */
    private boolean isDiscardedObjectsCall(ExecutableElement callee, TreePath invocationPath) {
      return callee.getKind() == ElementKind.METHOD
          && ((TypeElement) callee.getEnclosingElement())
              .getQualifiedName()
              .contentEquals("java.util.Objects")
          && invocationPath.getParentPath().getLeaf() instanceof ExpressionStatementTree;
    }

    /**
     * Returns how a call that passes a MessageResource on to another callee formats the message, in
     * terms of the parameters of the caller.
     */
    private Formatting passOn(
        TreePath invocationPath,
        List<? extends ExpressionTree> args,
        int index,
        List<? extends VariableElement> params) {
      if (!(trees.getElement(invocationPath) instanceof ExecutableElement target)) {
        return Formatting.UNKNOWN;
      }
      Formatting targetFormatting = formatting(target, index);
      if (targetFormatting.slots() == null) {
        return targetFormatting;
      }
      List<Slot> result = new ArrayList<>();
      for (Slot slot : targetFormatting.slots()) {
        if (slot == Slot.FIXED) {
          result.add(Slot.FIXED);
          continue;
        }
        List<? extends ExpressionTree> passed =
            slot.expand() && target.isVarArgs() && slot.param() == target.getParameters().size() - 1
                ? args.subList(slot.param(), args.size())
                : List.of(args.get(slot.param()));
        if (slot.expand() && passed.size() == 1 && isArray(invocationPath, passed.get(0))) {
          // The elements of an array become the message arguments
          ExpressionTree only = passed.get(0);
          int param = paramIndex(invocationPath, only, params);
          if (param >= 0) {
            result.add(new Slot(param, true));
            continue;
          }
          if (!(only instanceof NewArrayTree array) || array.getInitializers() == null) {
            return Formatting.UNKNOWN; // an array that cannot be counted
          }
          passed = array.getInitializers();
        }
        for (ExpressionTree arg : passed) {
          int param = paramIndex(invocationPath, arg, params);
          result.add(param < 0 ? Slot.FIXED : new Slot(param, false));
        }
      }
      return Formatting.of(result);
    }

    /** Returns whether the parameter that receives the argument at {@code index} is a resource. */
    private boolean takesMessageResource(ExecutableElement callee, int index) {
      List<? extends VariableElement> params = callee.getParameters();
      if (index >= params.size() || callee.isVarArgs() && index == params.size() - 1) {
        return false;
      }
      TypeMirror type = params.get(index).asType();
      return type.getKind() == TypeKind.DECLARED && types.isAssignable(type, messageResource);
    }

    /** Returns whether the argument at {@code index} is passed as an Object. */
    private boolean takesObject(ExecutableElement callee, int index) {
      List<? extends VariableElement> params = callee.getParameters();
      if (params.isEmpty()) {
        return false;
      }
      TypeMirror type;
      if (callee.isVarArgs() && index >= params.size() - 1) {
        type = ((ArrayType) params.get(params.size() - 1).asType()).getComponentType();
      } else if (index < params.size()) {
        type = params.get(index).asType();
      } else {
        return false;
      }
      return type.getKind() == TypeKind.DECLARED
          && ((TypeElement) types.asElement(type))
              .getQualifiedName()
              .contentEquals("java.lang.Object");
    }

    private boolean isArray(TreePath parent, ExpressionTree tree) {
      TypeMirror type = trees.getTypeMirror(new TreePath(parent, tree));
      return type != null && type.getKind() == TypeKind.ARRAY;
    }

    /** Returns the index of the parameter that {@code arg} refers to, or -1. */
    private int paramIndex(
        TreePath invocationPath, ExpressionTree arg, List<? extends VariableElement> params) {
      if (!(arg instanceof IdentifierTree)) {
        return -1;
      }
      Element element = trees.getElement(new TreePath(invocationPath, arg));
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

    private String describe(ExecutableElement callee) {
      TypeElement owner = (TypeElement) callee.getEnclosingElement();
      String name =
          callee.getKind() == ElementKind.CONSTRUCTOR
              ? owner.getSimpleName().toString()
              : owner.getSimpleName() + "." + callee.getSimpleName();
      return name
          + callee.getParameters().stream()
              .map(p -> types.erasure(p.asType()).toString())
              .collect(Collectors.joining(", ", "(", ")"));
    }

    private String location(Tree tree) {
      long position = trees.getSourcePositions().getStartPosition(unit, tree);
      long line = unit.getLineMap().getLineNumber(position);
      Path file = Path.of(unit.getSourceFile().toUri());
      return sources.toAbsolutePath().relativize(file) + ":" + line;
    }
  }
}
