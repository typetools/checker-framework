package org.checkerframework.javacutil;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LambdaExpressionTree.BodyKind;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberReferenceTree.ReferenceMode;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.Tree.Kind;
import com.sun.source.tree.TreeVisitor;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.SimpleTreeVisitor;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.TypeTag;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.tree.JCTree;
import com.sun.tools.javac.tree.JCTree.JCAnnotatedType;
import com.sun.tools.javac.tree.JCTree.JCAnnotation;
import com.sun.tools.javac.tree.JCTree.JCExpression;
import com.sun.tools.javac.tree.JCTree.JCExpressionStatement;
import com.sun.tools.javac.tree.JCTree.JCFieldAccess;
import com.sun.tools.javac.tree.JCTree.JCLambda;
import com.sun.tools.javac.tree.JCTree.JCLambda.ParameterKind;
import com.sun.tools.javac.tree.JCTree.JCLiteral;
import com.sun.tools.javac.tree.JCTree.JCMemberReference;
import com.sun.tools.javac.tree.JCTree.JCMemberReference.OverloadKind;
import com.sun.tools.javac.tree.JCTree.JCMethodDecl;
import com.sun.tools.javac.tree.JCTree.JCMethodInvocation;
import com.sun.tools.javac.tree.JCTree.JCNewArray;
import com.sun.tools.javac.tree.JCTree.JCNewClass;
import com.sun.tools.javac.tree.JCTree.JCTypeParameter;
import com.sun.tools.javac.tree.JCTree.JCVariableDecl;
import com.sun.tools.javac.tree.TreeInfo;
import com.sun.tools.javac.tree.TreeMaker;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.Position;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.StringJoiner;
import java.util.stream.Collectors;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.interning.qual.PolyInterned;
import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.KeyForBottom;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.javacutil.TreeUtilsAfterJava17.CaseUtils;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.UniqueIdMap;

/**
 * Utility methods for analyzing a javac {@code Tree}.
 *
 * @see TreePathUtil
 */
public final class TreeUtils {

  // Class cannot be instantiated.
  private TreeUtils() {
    throw new AssertionError("Class TreeUtils cannot be instantiated.");
  }

  /** Unique IDs for trees. Used instead of hash codes, so output is deterministic. */
  public static final UniqueIdMap<Tree> treeUids = new UniqueIdMap<>();

  /** The latest source version supported by this compiler. */
  private static final int sourceVersionNumber =
      Integer.parseInt(SourceVersion.latest().toString().substring("RELEASE_".length()));

  /** True if we are running on at least Java 21. */
  private static final boolean atLeastJava21 = sourceVersionNumber >= 21;

  /** The kind of a {@code DeconstructionPatternTree}, or null if javac has no such kind. */
  private static final Tree.@Nullable Kind DECONSTRUCTION_PATTERN_KIND =
      atLeastJava21 ? Tree.Kind.valueOf("DECONSTRUCTION_PATTERN") : null;

  /**
   * The {@code TreeMaker.Select(JCExpression, Symbol)} method. Return type changes for JDK21+. Only
   * needs to be used while the code is compiled with JDK below 21.
   */
  private static final @Nullable Method TREEMAKER_SELECT;

  /**
   * The field {@code JCVariableDecl.startPos}, or null if javac has no such field. On JDK 25 and
   * earlier, javac sets that field to a value other than {@link Position#NOPOS} exactly for a
   * variable that is declared using {@code var}. JDK 26 and later have no such field.
   */
  private static final @Nullable Field JCVARIABLEDECL_STARTPOS = getJCVariableDeclStartPosField();

  /** Tree kinds that represent a binary comparison. */
  private static final Set<Tree.Kind> BINARY_COMPARISON_TREE_KINDS =
      EnumSet.of(
          Tree.Kind.EQUAL_TO,
          Tree.Kind.NOT_EQUAL_TO,
          Tree.Kind.LESS_THAN,
          Tree.Kind.GREATER_THAN,
          Tree.Kind.LESS_THAN_EQUAL,
          Tree.Kind.GREATER_THAN_EQUAL);

  static {
    try {
      TREEMAKER_SELECT = TreeMaker.class.getMethod("Select", JCExpression.class, Symbol.class);
    } catch (NoSuchMethodException e) {
      Error err = new AssertionError("Unexpected error in TreeUtils static initializer");
      err.initCause(e);
      throw err;
    }
  }

  /**
   * Returns the field {@code JCVariableDecl.startPos}, or null if javac has no such field.
   *
   * @return the field {@code JCVariableDecl.startPos}, or null if javac has no such field
   */
  private static @Nullable Field getJCVariableDeclStartPosField() {
    try {
      return JCVariableDecl.class.getField("startPos");
    } catch (NoSuchFieldException e) {
      return null;
    }
  }

  /**
   * Checks if the provided method is a constructor method or not.
   *
   * @param tree a tree defining the method
   * @return true iff tree describes a constructor
   */
  public static boolean isConstructor(MethodTree tree) {
    return tree.getName().contentEquals("<init>");
  }

  /**
   * Checks if the method invocation is a call to super.
   *
   * @param tree a tree defining a method invocation
   * @return true iff tree describes a call to super
   */
  public static boolean isSuperConstructorCall(MethodInvocationTree tree) {
    return isNamedMethodCall("super", tree);
  }

  /**
   * Checks if the method invocation is a call to "this".
   *
   * @param tree a tree defining a method invocation
   * @return true iff tree describes a call to this
   */
  public static boolean isThisConstructorCall(MethodInvocationTree tree) {
    return isNamedMethodCall("this", tree);
  }

  /**
   * Returns the explicit {@code this(...)} or {@code super(...)} call in the given constructor's
   * body, or null if it contains neither.
   *
   * @param methodTree a constructor
   * @return the explicit constructor call in the constructor's body, or null
   */
  public static @Nullable MethodInvocationTree getExplicitConstructorCall(MethodTree methodTree) {
    BlockTree body = methodTree.getBody();
    if (body == null) {
      return null;
    }
    // The call need not be the first statement:  since Java 25, a constructor may run other
    // statements before it.
    for (StatementTree statement : body.getStatements()) {
      if (statement instanceof ExpressionStatementTree expressionStatement
          && expressionStatement.getExpression() instanceof MethodInvocationTree invocation
          && (isThisConstructorCall(invocation) || isSuperConstructorCall(invocation))) {
        return invocation;
      }
    }
    return null;
  }

  /**
   * Checks if the method call is a call to the given method name.
   *
   * @param name a method name
   * @param tree a tree defining a method invocation
   * @return true iff tree is a call to the given method
   */
  private static boolean isNamedMethodCall(String name, MethodInvocationTree tree) {
    return getMethodName(tree.getMethodSelect()).contentEquals(name);
  }

  /**
   * Returns true if the tree is a tree that 'looks like' either an access of a field or an
   * invocation of a method that are owned by the same accessing instance.
   *
   * <p>It would only return true if the access tree is of the form:
   *
   * <pre>
   *   field
   *   this.field
   *
   *   method()
   *   this.method()
   * </pre>
   *
   * It does not perform any semantic check to differentiate between fields and local variables, or
   * between local methods and imported static methods.
   *
   * @param tree expression tree representing an access to an object member
   * @return {@code true} iff the member is a member of {@code this} instance
   */
  public static boolean isSelfAccess(ExpressionTree tree) {
    ExpressionTree tr = withoutParens(tree);
    // If method invocation, check the method select.
    if (tr instanceof ArrayAccessTree) {
      return false;
    }

    if (tr instanceof MethodInvocationTree mit) {
      tr = mit.getMethodSelect();
    }
    tr = withoutParens(tr);
    if (tr instanceof TypeCastTree tct) {
      tr = tct.getExpression();
    }
    tr = withoutParens(tr);

    if (tr instanceof IdentifierTree) {
      return true;
    }

    if (tr instanceof MemberSelectTree) {
      tr = ((MemberSelectTree) tr).getExpression();
      if (tr instanceof IdentifierTree) {
        Name ident = ((IdentifierTree) tr).getName();
        return ident.contentEquals("this") || ident.contentEquals("super");
      }
    }

    return false;
  }

  /**
   * If the given tree is a parenthesized tree, returns the enclosed non-parenthesized tree.
   * Otherwise, returns the same tree.
   *
   * @param tree an expression tree
   * @return the outermost non-parenthesized tree enclosed by the given tree
   */
  @SuppressWarnings("interning:return") // polymorphism implementation
  public static @PolyInterned ExpressionTree withoutParens(@PolyInterned ExpressionTree tree) {
    ExpressionTree t = tree;
    while (t instanceof ParenthesizedTree) {
      t = ((ParenthesizedTree) t).getExpression();
    }
    return t;
  }

  /**
   * If the given tree is a parenthesized tree or cast tree, returns the enclosed non-parenthesized,
   * non-cast tree. Otherwise, returns the same tree.
   *
   * @param tree an expression tree
   * @return the outermost non-parenthesized non-cast tree enclosed by the given tree
   */
  @SuppressWarnings("interning:return") // polymorphism implementation
  public static @PolyInterned ExpressionTree withoutParensOrCasts(
      @PolyInterned ExpressionTree tree) {
    ExpressionTree t = withoutParens(tree);
    while (t instanceof TypeCastTree) {
      t = withoutParens(((TypeCastTree) t).getExpression());
    }
    return t;
  }

  /**
   * Returns the given tree, with any enclosing parentheses and reference casts removed. A cast
   * between reference types does not change the identity of its operand's value, so the result
   * evaluates to the same object as the argument does. This method does not remove a cast that
   * involves a primitive type, such as a boxing or unboxing conversion.
   *
   * <p>Unlike {@link #withoutParensOrCasts}, this method uses type information: each cast in the
   * tree, and the operand of each cast, must have been attributed.
   *
   * @param tree an attributed expression tree
   * @return the tree, without enclosing parentheses and reference casts
   */
  @SuppressWarnings("interning:return") // polymorphism implementation
  public static @PolyInterned ExpressionTree withoutParensOrReferenceCasts(
      @PolyInterned ExpressionTree tree) {
    ExpressionTree result = withoutParens(tree);
    while (result instanceof TypeCastTree typeCast
        && !typeOf(typeCast).getKind().isPrimitive()
        && !typeOf(typeCast.getExpression()).getKind().isPrimitive()) {
      result = withoutParens(typeCast.getExpression());
    }
    return result;
  }

  // Obtaining Elements from Trees.
  // There are three sets of methods:
  //  * use elementFromDeclaration whenever the tree is a declaration
  //  * use elementFromUse when the tree is a use
  //  * use elementFromTree in other cases; note that it may return null
  // This section of the file groups methods by their receiver type; that is, it puts all
  // `elementFrom*(FooTree)` methods together.

  /**
   * Returns the type element corresponding to the given class declaration.
   *
   * <p>This method returns null for a local or anonymous class whose enclosing top-level class has
   * not yet been attributed. javac attributes one top-level class at a time, but the Checker
   * Framework might visit an entire compilation unit (e.g., when processing an ajava file) after
   * only its first class is attributed. An example is Ordering$1 in PolyCollectorTypeVars.java in
   * the all-systems test suite.
   *
   * @param tree class declaration
   * @return the element for the given class, or null if {@code tree} has not been attributed
   */
  public static @Nullable TypeElement elementFromDeclaration(ClassTree tree) {
    TypeElement result = (TypeElement) TreeInfo.symbolFor((JCTree) tree);
    return result;
  }

  /**
   * Returns the type element corresponding to the given class declaration.
   *
   * <p>The TypeElement might be null for a local or anonymous class that has not been attributed.
   *
   * @param tree the {@link ClassTree} node to get the element for
   * @return the {@link TypeElement} for the given tree
   * @deprecated use {@link #elementFromDeclaration(ClassTree)}
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable TypeElement elementFromTree(ClassTree tree) {
    return elementFromDeclaration(tree);
  }

  /**
   * Returns the type element corresponding to the given class declaration.
   *
   * @param tree the {@link ClassTree} node to get the element for
   * @return the {@link TypeElement} for the given tree
   * @deprecated use {@link #elementFromDeclaration(ClassTree)}
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable TypeElement elementFromUse(ClassTree tree) {
    return elementFromDeclaration(tree);
  }

  /**
   * Returns the fields that are declared within the given class declaration.
   *
   * @param tree the {@link ClassTree} node to get the fields for
   * @return the list of fields that are declared within the given class declaration
   */
  public static List<VariableTree> fieldsFromClassTree(ClassTree tree) {
    return tree.getMembers().stream()
        .filter(t -> t instanceof VariableTree)
        .map(t -> (VariableTree) t)
        .collect(Collectors.toList());
  }

  /**
   * Returns the element corresponding to the given tree.
   *
   * @param tree the tree corresponding to a use of an element
   * @return the element for the corresponding declaration, {@code null} otherwise
   * @deprecated use {@link #elementFromUse(ExpressionTree)} or {@link
   *     #elementFromTree(ExpressionTree)}
   */
  @Pure
  @Deprecated // not for removal; retain to prevent calls to this overload
  public static @Nullable Element elementFromDeclaration(ExpressionTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Returns the element corresponding to the given tree.
   *
   * @param tree the tree corresponding to a use of an element
   * @return the element for the corresponding declaration, {@code null} otherwise
   */
  @Pure
  public static @Nullable Element elementFromTree(ExpressionTree tree) {
    return elementFromTree((Tree) tree);
  }

  /**
   * Gets the element for the declaration corresponding to this use of an element. To get the
   * element for a declaration, use {@link #elementFromDeclaration(ClassTree)}, {@link
   * #elementFromDeclaration(MethodTree)}, or {@link #elementFromDeclaration(VariableTree)} instead.
   *
   * <p>This method is just a wrapper around {@link TreeUtils#elementFromTree(Tree)}, but this class
   * might be the first place someone looks for this functionality.
   *
   * @param tree the tree, which must be a use of an element
   * @return the element for the corresponding declaration
   */
  @Pure
  public static Element elementFromUse(ExpressionTree tree) {
    Element result = elementFromTree(tree);
    if (result == null) {
      throw new BugInCF(
          "argument to elementFromUse() has no element: %s [%s]", tree, tree.getClass());
    }
    return result;
  }

  /**
   * Returns the VariableElement corresponding to the given use.
   *
   * @param tree the tree corresponding to a use of a VariableElement
   * @return the element for the corresponding declaration
   */
  @Pure
  public static VariableElement variableElementFromUse(ExpressionTree tree) {
    VariableElement result = variableElementFromTree(tree);
    if (result == null) {
      throw new BugInCF("null element for %s [%s]", tree, tree.getClass());
    }
    return result;
  }

  /**
   * Returns the element for the given expression.
   *
   * @param tree the {@link Tree} node to get the element for
   * @return the element for the given tree, or null if one could not be found
   * @deprecated use elementFromUse
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable Element elementFromDeclaration(MemberSelectTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Returns the element for the given expression.
   *
   * @param tree the {@link Tree} node to get the element for
   * @return the element for the given tree, or null if one could not be found
   * @deprecated use elementFromUse
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable Element elementFromTree(MemberSelectTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Returns the element for the given expression.
   *
   * @param tree a method call
   * @return the element for the called method
   */
  @Pure
  public static Element elementFromUse(MemberSelectTree tree) {
    Element result = TreeInfo.symbolFor((JCTree) tree);
    if (result == null) {
      throw new BugInCF("tree = " + tree);
    }
    return result;
  }

  /**
   * Returns the ExecutableElement for the called method.
   *
   * @param tree the {@link Tree} node to get the element for
   * @return the Element for the given tree, or null if one could not be found
   * @deprecated use elementFromUse
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable ExecutableElement elementFromDeclaration(MethodInvocationTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Returns the ExecutableElement for the called method.
   *
   * @param tree the {@link Tree} node to get the element for
   * @return the Element for the given tree, or null if one could not be found
   * @deprecated use elementFromUse
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable ExecutableElement elementFromTree(MethodInvocationTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Returns the ExecutableElement for the called method.
   *
   * @param tree a method call
   * @return the ExecutableElement for the called method
   */
  @Pure
  public static ExecutableElement elementFromUse(MethodInvocationTree tree) {
    Element result = TreeInfo.symbolFor((JCTree) tree);
    if (result == null) {
      throw new BugInCF("tree = %s [%s]", tree, tree.getClass());
    }
    if (!(result instanceof ExecutableElement executableElement)) {
      throw new BugInCF(
          "Method elements should be ExecutableElement. Found: %s [%s]", result, result.getClass());
    }
    return executableElement;
  }

  /**
   * Returns the ExecutableElement for the method reference.
   *
   * @param tree a method reference
   * @return the ExecutableElement for the method reference
   */
  @Pure
  public static ExecutableElement elementFromUse(MemberReferenceTree tree) {
    Element result = elementFromUse((ExpressionTree) tree);
    if (!(result instanceof ExecutableElement executableElement)) {
      throw new BugInCF(
          "Method reference elements should be ExecutableElement. Found: %s [%s]",
          result, result.getClass());
    }
    return executableElement;
  }

  /**
   * Returns the ExecutableElement for the given method declaration.
   *
   * <p>The result can be null, when {@code tree} is a method in an anonymous class and that class
   * has not been processed yet. To work around this, adapt your processing order.
   *
   * @param tree a method declaration
   * @return the element for the given method
   */
  public static @Nullable ExecutableElement elementFromDeclaration(MethodTree tree) {
    ExecutableElement result = (ExecutableElement) TreeInfo.symbolFor((JCTree) tree);
    return result;
  }

  /**
   * Returns the ExecutableElement for the given method declaration.
   *
   * @param tree the {@link MethodTree} node to get the element for
   * @return the Element for the given tree
   * @deprecated use elementFromDeclaration
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable ExecutableElement elementFromTree(MethodTree tree) {
    return elementFromDeclaration(tree);
  }

  /**
   * Returns the ExecutableElement for the given method declaration.
   *
   * @param tree the {@link MethodTree} node to get the element for
   * @return the Element for the given tree
   * @deprecated use elementFromDeclaration
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable ExecutableElement elementFromUse(MethodTree tree) {
    return elementFromDeclaration(tree);
  }

  /**
   * Returns the ExecutableElement for the given constructor invocation.
   *
   * @param tree the {@link NewClassTree} node to get the element for
   * @return the {@link ExecutableElement} for the given tree, or null if one could not be found
   * @throws IllegalArgumentException if {@code tree} is null or is not a valid javac-internal tree
   *     (JCTree)
   * @deprecated use elementFromUse
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static ExecutableElement elementFromDeclaration(NewClassTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Gets the ExecutableElement for the called constructor, from a constructor invocation.
   *
   * @param tree the {@link NewClassTree} node to get the element for
   * @return the {@link ExecutableElement} for the given tree, or null if one could not be found
   * @throws IllegalArgumentException if {@code tree} is null or is not a valid javac-internal tree
   *     (JCTree)
   * @deprecated use elementFromUse
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static ExecutableElement elementFromTree(NewClassTree tree) {
    return elementFromUse(tree);
  }

  /**
   * Gets the ExecutableElement for the called constructor, from a constructor invocation.
   *
   * @param tree a constructor invocation
   * @return the ExecutableElement for the called constructor
   * @see #elementFromUse(NewClassTree)
   */
  @Pure
  public static ExecutableElement elementFromUse(NewClassTree tree) {
    Element result = TreeInfo.symbolFor((JCTree) tree);
    if (result == null) {
      throw new BugInCF("null element for %s", tree);
    }
    if (!(result instanceof ExecutableElement executableElement)) {
      throw new BugInCF(
          "Constructor elements should be ExecutableElement. Found: %s [%s]",
          result, result.getClass());
    }
    return executableElement;
  }

  /**
   * Returns the VariableElement corresponding to the given variable declaration.
   *
   * @param tree the variable
   * @return the element for the given variable, or null if {@code tree} has not been attributed
   */
  public static @Nullable VariableElement elementFromDeclaration(VariableTree tree) {
    VariableElement result = (VariableElement) TreeInfo.symbolFor((JCTree) tree);
    // `result` is null for a local variable whose enclosing top-level class has not yet been
    // attributed.  javac attributes one top-level class at a time, but the Checker Framework may
    // visit an entire compilation unit (e.g., when processing an ajava file) after only its first
    // class is attributed.
    return result;
  }

  /**
   * Returns the VariableElement corresponding to the given variable declaration.
   *
   * @param tree the {@link VariableTree} node to get the element for
   * @return the {@link VariableElement} for the given tree
   * @deprecated use elementFromDeclaration
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable VariableElement elementFromTree(VariableTree tree) {
    return elementFromDeclaration(tree);
  }

  /**
   * Returns the VariableElement corresponding to the given variable declaration.
   *
   * @param tree the {@link VariableTree} node to get the element for
   * @return the {@link VariableElement} for the given tree
   * @deprecated use elementFromDeclaration
   */
  @Deprecated // not for removal; retain to prevent calls to this overload
  @Pure
  public static @Nullable VariableElement elementFromUse(VariableTree tree) {
    return elementFromDeclaration(tree);
  }

  /**
   * Returns the {@link VariableElement} for the given Tree API node.
   *
   * @param tree the {@link Tree} node to get the element for
   * @return the {@link VariableElement} for the given tree
   * @throws IllegalArgumentException if {@code tree} is null or is not a valid javac-internal tree
   *     (JCTree)
   */
  @Pure
  public static VariableElement variableElementFromTree(Tree tree) {
    VariableElement result = (VariableElement) TreeInfo.symbolFor((JCTree) tree);
    if (result == null) {
      throw new BugInCF("null element for %s [%s]", tree, tree.getClass());
    }
    return result;
  }

  /**
   * Returns the {@link Element} for the given Tree API node. For an object instantiation returns
   * the value of the {@link JCNewClass#constructor} field.
   *
   * <p>Use this only when you do not statically know whether the tree is a declaration or a use of
   * an element.
   *
   * @param tree the {@link Tree} node to get the element for
   * @return the {@link Element} for the given tree, or null if one could not be found
   * @throws BugInCF if {@code tree} is null or is not a valid javac-internal tree (JCTree)
   */
  @Pure
  public static @Nullable Element elementFromTree(Tree tree) {
    if (tree == null) {
      throw new BugInCF("elementFromTree: tree is null");
    }

    if (!(tree instanceof JCTree)) {
      throw new BugInCF("elementFromTree: tree is not a valid Javac tree but a " + tree.getClass());
    }

    if (isExpressionTree(tree)) {
      tree = withoutParensOrCasts((ExpressionTree) tree);
    }

    return switch (tree.getKind()) {
      // symbol() only works on MethodSelects, so we need to get it manually
      // for method invocations.
      case METHOD_INVOCATION -> TreeInfo.symbol(((JCMethodInvocation) tree).getMethodSelect());
      case ASSIGNMENT -> TreeInfo.symbol((JCTree) ((AssignmentTree) tree).getVariable());
      case ARRAY_ACCESS -> elementFromTree(((ArrayAccessTree) tree).getExpression());
      case NEW_CLASS -> ((JCNewClass) tree).constructor;
      case MEMBER_REFERENCE -> (ExecutableElement) ((JCMemberReference) tree).sym;
      default -> {
        Element defaultResult;
        if (isTypeDeclaration(tree) || tree instanceof VariableTree || tree instanceof MethodTree) {
          defaultResult = TreeInfo.symbolFor((JCTree) tree);
        } else {
          defaultResult = TreeInfo.symbol((JCTree) tree);
        }
        yield defaultResult;
      }
    };
  }

  /**
   * Returns the constructor invoked by {@code newClassTree} unless {@code newClassTree} is creating
   * an anonymous class, in which case the super constructor is returned.
   *
   * @param newClassTree the constructor invocation
   * @return the super constructor invoked in the body of the anonymous constructor; or {@link
   *     #elementFromUse(NewClassTree)} if {@code newClassTree} is not creating an anonymous class
   */
  public static ExecutableElement getSuperConstructor(NewClassTree newClassTree) {
    if (newClassTree.getClassBody() == null) {
      return elementFromUse(newClassTree);
    }
    JCNewClass jcNewClass = (JCNewClass) newClassTree;
    // Anonymous constructor bodies, which are always synthetic, contain exactly one statement
    // in the form:
    //    super(arg1, ...)
    // or
    //    o.super(arg1, ...)
    //
    // which is a method invocation of the super constructor.

    // The anonymous constructor is a member of the class body.  Searching only the members, rather
    // than calling TreeInfo.declarationFor, avoids scanning the entire class body.
    for (JCTree member : jcNewClass.def.defs) {
      if (member instanceof JCMethodDecl anonConstructor
          && jcNewClass.constructor.equals(anonConstructor.sym)) {
        assert anonConstructor.body.stats.size() == 1;
        JCExpressionStatement stmt = (JCExpressionStatement) anonConstructor.body.stats.head;
        JCMethodInvocation superInvok = (JCMethodInvocation) stmt.expr;
        return (ExecutableElement) TreeInfo.symbol(superInvok.meth);
      }
    }
    throw new BugInCF("No anonymous constructor in %s", newClassTree);
  }

  /**
   * Returns true if the given ExpressionTree has an underlying element.
   *
   * @param tree the ExpressionTree to test
   * @return true if the tree refers to an identifier, member select, or method invocation
   */
  @SuppressWarnings("nullness:contracts.conditional.postcondition") // CF doesn't handle switch expr
  @EnsuresNonNullIf(result = true, expression = "elementFromTree(#1)")
  @EnsuresNonNullIf(result = true, expression = "elementFromUse(#1)")
  @Pure
  public static boolean isUseOfElement(ExpressionTree tree) {
    ExpressionTree realnode = withoutParens(tree);
    return switch (realnode.getKind()) {
      case IDENTIFIER, MEMBER_SELECT, METHOD_INVOCATION, NEW_CLASS -> {
        assert elementFromTree(tree) != null : "@AssumeAssertion(nullness): inspection";
        assert elementFromUse(tree) != null : "@AssumeAssertion(nullness): inspection";
        yield true;
      }
      default -> false;
    };
  }

  /**
   * Returns the name of the invoked method.
   *
   * @param tree the method invocation
   * @return the name of the invoked method
   */
  public static Name methodName(MethodInvocationTree tree) {
    ExpressionTree expr = tree.getMethodSelect();
    if (expr instanceof IdentifierTree identifierTree) {
      return identifierTree.getName();
    } else if (expr instanceof MemberSelectTree memberSelectTree) {
      return memberSelectTree.getIdentifier();
    }
    throw new BugInCF("methodName: cannot be here: " + tree);
  }

  /**
   * Returns true if the first statement in the body is a self constructor invocation within a
   * constructor.
   *
   * @param tree the method declaration
   * @return true if the first statement in the body is a self constructor invocation within a
   *     constructor
   */
  public static boolean containsThisConstructorInvocation(MethodTree tree) {
    if (!isConstructor(tree) || tree.getBody().getStatements().isEmpty()) {
      return false;
    }

    StatementTree st = tree.getBody().getStatements().get(0);
    if (!(st instanceof ExpressionStatementTree est)
        || !(est.getExpression() instanceof MethodInvocationTree invocation)) {
      return false;
    }

    return "this".contentEquals(methodName(invocation));
  }

  /**
   * Returns the first statement of the tree if it is a block. If it is not a block or an empty
   * block, tree is returned.
   *
   * @param tree any kind of tree
   * @return the first statement of the tree if it is a block. If it is not a block or an empty
   *     block, tree is returned.
   */
  public static Tree firstStatement(Tree tree) {
    Tree first;
    if (tree instanceof BlockTree block) {
      if (block.getStatements().isEmpty()) {
        first = block;
      } else {
        first = block.getStatements().iterator().next();
      }
    } else {
      first = tree;
    }
    return first;
  }

  /**
   * Returns true if the given class contains an explicit constructor.
   *
   * @param tree a class tree
   * @return true iff there is an explicit constructor
   */
  public static boolean hasExplicitConstructor(ClassTree tree) {
    TypeElement elem = elementFromDeclaration(tree);
    if (elem == null) {
      return false;
    }
    for (ExecutableElement constructorElt :
        ElementFilter.constructorsIn(elem.getEnclosedElements())) {
      if (!isSynthetic(constructorElt)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given method is synthetic. Also returns true if the method is a generated
   * default constructor, which does not appear in source code but is not considered synthetic.
   *
   * @param ee a method or constructor element
   * @return true iff the given method is synthetic
   */
  public static boolean isSynthetic(ExecutableElement ee) {
    MethodSymbol ms = (MethodSymbol) ee;
    long mod = ms.flags();
    // GENERATEDCONSTR is for generated constructors, which do not have SYNTHETIC set.
    return (mod & (Flags.SYNTHETIC | Flags.GENERATEDCONSTR)) != 0;
  }

  /**
   * Returns true if the given method is synthetic.
   *
   * @param tree a method declaration tree
   * @return true iff the given method is synthetic
   */
  public static boolean isSynthetic(MethodTree tree) {
    ExecutableElement ee = elementFromDeclaration(tree);
    return ee != null && isSynthetic(ee);
  }

  /**
   * Returns true if the tree is of a diamond type. In contrast to the implementation in TreeInfo,
   * this version works on Trees.
   *
   * @param tree a tree
   * @see com.sun.tools.javac.tree.TreeInfo#isDiamond(JCTree)
   */
  public static boolean isDiamondTree(Tree tree) {
    return switch (tree.getKind()) {
      case ANNOTATED_TYPE -> isDiamondTree(((AnnotatedTypeTree) tree).getUnderlyingType());
      case PARAMETERIZED_TYPE -> ((ParameterizedTypeTree) tree).getTypeArguments().isEmpty();
      case NEW_CLASS -> isDiamondTree(((NewClassTree) tree).getIdentifier());
      default -> false;
    };
  }

  /**
   * Returns the type arguments to the given new class tree.
   *
   * @param tree a new class tree
   * @return the type arguments to the given new class tree
   */
  public static List<? extends Tree> getTypeArgumentsToNewClassTree(NewClassTree tree) {
    Tree typeTree = tree.getIdentifier();
    if (typeTree instanceof AnnotatedTypeTree) {
      typeTree = ((AnnotatedTypeTree) typeTree).getUnderlyingType();
    }

    if (typeTree instanceof ParameterizedTypeTree) {
      return ((ParameterizedTypeTree) typeTree).getTypeArguments();
    }
    return Collections.emptyList();
  }

  /**
   * Returns true if the tree represents a {@code String} concatenation operation.
   *
   * @param tree a tree
   * @return true if the tree represents a {@code String} concatenation operation
   */
  public static boolean isStringConcatenation(Tree tree) {
    return (tree.getKind() == Tree.Kind.PLUS && TypesUtils.isString(typeOf(tree)));
  }

  /**
   * Returns true if the compound assignment tree is a string concatenation.
   *
   * @param tree a compound assignment tree
   * @return true if the compound assignment tree is a string concatenation
   */
  public static boolean isStringCompoundConcatenation(CompoundAssignmentTree tree) {
    return (tree.getKind() == Tree.Kind.PLUS_ASSIGNMENT && TypesUtils.isString(typeOf(tree)));
  }

  /**
   * Returns true if the method's declared return type is "void".
   *
   * @param tree a method declaration
   * @return true iff method's declared return type is "void"
   */
  public static boolean isVoidReturn(MethodTree tree) {
    return typeOf(tree.getReturnType()).getKind() == TypeKind.VOID;
  }

  /**
   * Returns true if the body of {@code method} is exactly one statement, {@code throw new E(...)},
   * where {@code E} is {@code exceptionClass} or a subclass of it. Returns false if {@code method}
   * has no body, as an abstract or native method does not.
   *
   * <p>This method compares types rather than names, so a class that shadows {@code
   * exceptionClass}'s simple name does not satisfy the test.
   *
   * @param method a method declaration
   * @param exceptionClass an exception class, such as {@code UnsupportedOperationException.class}
   * @param env the processing environment
   * @return true if the body of {@code method} is exactly {@code throw new E(...)}, where {@code E}
   *     is {@code exceptionClass} or a subclass of it
   */
  public static boolean bodyIsThrowNew(
      MethodTree method, Class<? extends Throwable> exceptionClass, ProcessingEnvironment env) {
    BlockTree body = method.getBody();
    if (body == null) {
      return false;
    }
    List<? extends StatementTree> statements = body.getStatements();
    if (statements.size() != 1) {
      return false;
    }
    if (!(statements.get(0) instanceof ThrowTree tt)) {
      return false;
    }
    ExpressionTree exception = tt.getExpression();
    if (!(exception instanceof NewClassTree)) {
      return false;
    }
    javax.lang.model.util.Types types = env.getTypeUtils();
    TypeMirror exceptionType =
        TypesUtils.typeFromClass(exceptionClass, types, env.getElementUtils());
    return TypesUtils.isErasedSubtype(typeOf(exception), exceptionType, types);
  }

  /**
   * Returns true if the tree is a constant-time expression.
   *
   * <p>A tree is a constant-time expression if it is:
   *
   * <ol>
   *   <li>a literal tree
   *   <li>a reference to a final variable initialized with a compile time constant
   *   <li>a String concatenation of two compile time constants
   * </ol>
   *
   * @param tree the tree to check
   * @return true if the tree is a constant-time expression
   */
  public static boolean isCompileTimeString(ExpressionTree tree) {
    tree = withoutParens(tree);
    if (tree instanceof LiteralTree) {
      return true;
    }

    if (isUseOfElement(tree)) {
      Element elt = elementFromUse(tree);
      return ElementUtils.isCompileTimeConstant(elt);
    } else if (isStringConcatenation(tree)) {
      BinaryTree binOp = (BinaryTree) tree;
      return isCompileTimeString(binOp.getLeftOperand())
          && isCompileTimeString(binOp.getRightOperand());
    } else {
      return false;
    }
  }

  /**
   * Returns true if the tree is a constant expression (JLS 15.29), such as {@code 3}, {@code 1 +
   * 2}, {@code "a" + "b"}, or a use of a constant variable.
   *
   * @param tree an expression tree
   * @return true if the tree is a constant expression
   */
  public static boolean isCompileTimeConstant(ExpressionTree tree) {
    Type type = (Type) typeOf(tree);
    return type != null && type.constValue() != null;
  }

  /**
   * Returns the receiver tree of a field access or a method invocation.
   *
   * @param expression a field access or a method invocation
   * @return the expression's receiver tree, or null if it does not have an explicit receiver
   */
  public static @Nullable ExpressionTree getReceiverTree(ExpressionTree expression) {
    ExpressionTree receiver;
    switch (expression.getKind()) {
      case METHOD_INVOCATION -> {
        // Trying to handle receiver calls to trees of the form
        //     ((m).getArray())
        // returns the type of 'm' in this case
        receiver = ((MethodInvocationTree) expression).getMethodSelect();

        if (receiver instanceof MemberSelectTree memberSelectTree) {
          receiver = memberSelectTree.getExpression();
        } else {
          // It's a method call "m(foo)" without an explicit receiver
          return null;
        }
      }
      case NEW_CLASS -> receiver = ((NewClassTree) expression).getEnclosingExpression();
      case ARRAY_ACCESS -> receiver = ((ArrayAccessTree) expression).getExpression();
      case MEMBER_SELECT -> {
        receiver = ((MemberSelectTree) expression).getExpression();
        // Avoid int.class
        if (receiver instanceof PrimitiveTypeTree) {
          return null;
        }
      }
      case IDENTIFIER -> {
        // It's a field access on implicit this or a local variable/parameter.
        return null;
      }
      default -> {
        return null;
      }
    }
    if (receiver == null) {
      return null;
    }

    return withoutParens(receiver);
  }

  // TODO: What about anonymous classes?
  // Adding Tree.Kind.NEW_CLASS here doesn't work, because then a
  // tree gets cast to ClassTree when it is actually a NewClassTree,
  // for example in enclosingClass above.
  /** The kinds that represent classes. */
  private static final Set<Tree.Kind> classTreeKinds;

  static {
    classTreeKinds = EnumSet.noneOf(Tree.Kind.class);
    for (Tree.Kind kind : Tree.Kind.values()) {
      if (kind.asInterface() == ClassTree.class) {
        classTreeKinds.add(kind);
      }
    }
  }

  /** Kinds that represent a class or method tree. */
  private static final Set<Tree.Kind> classAndMethodTreeKinds;

  static {
    classAndMethodTreeKinds = EnumSet.copyOf(classTreeKinds());
    classAndMethodTreeKinds.add(Tree.Kind.METHOD);
  }

  /**
   * Returns the set of kinds that represent classes and methods.
   *
   * @return the set of kinds that represent classes and methods
   */
  public static Set<Tree.Kind> classAndMethodTreeKinds() {
    return classAndMethodTreeKinds;
  }

  /**
   * Returns the set of kinds that represent classes.
   *
   * @return the set of kinds that represent classes
   */
  public static Set<Tree.Kind> classTreeKinds() {
    return classTreeKinds;
  }

  /**
   * Returns true if the given tree is a class, i.e., a class, enum, interface, or annotation type.
   *
   * @param tree the tree to test
   * @return true iff the kind of the given tree is a class kind
   */
  public static boolean isClassTree(Tree tree) {
    return classTreeKinds().contains(tree.getKind());
  }

  /**
   * The kinds that represent declarations that might have {@code @SuppressWarnings} written on
   * them: classes, methods, and variables.
   */
  private static final Set<Tree.Kind> declarationTreeKinds;

  static {
    declarationTreeKinds = EnumSet.noneOf(Tree.Kind.class);
    declarationTreeKinds.addAll(classTreeKinds);
    declarationTreeKinds.add(Tree.Kind.METHOD);
    declarationTreeKinds.add(Tree.Kind.VARIABLE);
  }

  /**
   * Returns the set of kinds that represent declarations: classes, methods, and variables.
   *
   * @return the set of kinds that represent declarations
   */
  public static Set<Tree.Kind> declarationTreeKinds() {
    return declarationTreeKinds;
  }

  /**
   * Returns true if the given tree is a declaration.
   *
   * @param tree the tree to test
   * @return true if the given tree is a declaration
   */
  public static boolean isDeclarationTree(Tree tree) {
    return declarationTreeKinds.contains(tree.getKind());
  }

  /** The kinds that represent types. */
  private static final Set<Tree.Kind> typeTreeKinds =
      EnumSet.of(
          Tree.Kind.PRIMITIVE_TYPE,
          Tree.Kind.PARAMETERIZED_TYPE,
          Tree.Kind.TYPE_PARAMETER,
          Tree.Kind.ARRAY_TYPE,
          Tree.Kind.UNBOUNDED_WILDCARD,
          Tree.Kind.EXTENDS_WILDCARD,
          Tree.Kind.SUPER_WILDCARD,
          Tree.Kind.ANNOTATED_TYPE);

  /**
   * Returns the set of kinds that represent types.
   *
   * @return the set of kinds that represent types
   */
  public static Set<Tree.Kind> typeTreeKinds() {
    return typeTreeKinds;
  }

  /**
   * Returns true if the given tree is a type instantiation.
   *
   * <p>TODO: this is an under-approximation: e.g., an identifier could be either a type use or an
   * expression. How can we distinguish them?
   *
   * @param tree the tree to test
   * @return true iff the given tree is a type
   */
  public static boolean isTypeTree(Tree tree) {
    return typeTreeKinds().contains(tree.getKind());
  }

  /**
   * Returns true if the given tree is an invocation of the method, or of any method that overrides
   * that one.
   *
   * @param tree a tree
   * @param method a method
   * @param env the processing environment
   * @return true if the tree is an invocation of {@code method} or of a method that overrides it
   */
  public static boolean isMethodInvocation(
      Tree tree, ExecutableElement method, ProcessingEnvironment env) {
    if (!(tree instanceof MethodInvocationTree methInvok)) {
      return false;
    }
    ExecutableElement invoked = elementFromUse(methInvok);
    if (invoked == null) {
      return false;
    }
    return ElementUtils.isMethod(invoked, method, env);
  }

  /**
   * Returns true if the argument is an invocation of one of the given methods, or of any method
   * that overrides them.
   *
   * @param tree a tree that might be a method invocation
   * @param methods the methods to check for
   * @param processingEnv the processing environment
   * @return true if the argument is an invocation of one of the given methods, or of any method
   *     that overrides them
   */
  public static boolean isMethodInvocation(
      Tree tree, List<ExecutableElement> methods, ProcessingEnvironment processingEnv) {
    if (!(tree instanceof MethodInvocationTree methInvok)) {
      return false;
    }
    ExecutableElement invoked = elementFromUse(methInvok);
    if (invoked == null) {
      return false;
    }
    for (ExecutableElement method : methods) {
      if (ElementUtils.isMethod(invoked, method, processingEnv)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the ExecutableElement for a method declaration. Errs if there is not exactly one
   * matching method. If more than one method takes the same number of formal parameters, then use
   * {@link #getMethod(String, String, ProcessingEnvironment, String...)}.
   *
   * @param type the class that contains the method
   * @param methodName the name of the method
   * @param params the number of formal parameters
   * @param env the processing environment
   * @return the ExecutableElement for the specified method
   */
  public static ExecutableElement getMethod(
      Class<?> type, String methodName, int params, ProcessingEnvironment env) {
    String typeName = type.getCanonicalName();
    if (typeName == null) {
      throw new BugInCF("getMethod: class %s has no canonical name", type);
    }
    return getMethod(typeName, methodName, params, env);
  }

  /**
   * Returns the ExecutableElement for a method declaration. Errs if there is not exactly one
   * matching method. If more than one method takes the same number of formal parameters, then use
   * {@link #getMethod(String, String, ProcessingEnvironment, String...)}.
   *
   * @param typeName the class that contains the method
   * @param methodName the name of the method
   * @param params the number of formal parameters
   * @param env the processing environment
   * @return the ExecutableElement for the specified method
   */
  public static ExecutableElement getMethod(
      @FullyQualifiedName String typeName,
      String methodName,
      int params,
      ProcessingEnvironment env) {
    List<ExecutableElement> methods = getMethods(typeName, methodName, params, env);
    if (methods.size() == 1) {
      return methods.get(0);
    }
    throw new BugInCF(
        "getMethod(%s, %s, %d): expected 1 match, found %d: %s",
        typeName, methodName, params, methods.size(), methods);
  }

  /**
   * Returns the ExecutableElement for a method declaration. Returns null if there is no matching
   * method. Errs if there is more than one matching method. If more than one method takes the same
   * number of formal parameters, then use {@link #getMethod(String, String, ProcessingEnvironment,
   * String...)}.
   *
   * @param typeName the class that contains the method
   * @param methodName the name of the method
   * @param params the number of formal parameters
   * @param env the processing environment
   * @return the ExecutableElement for the specified method, or null
   */
  public static @Nullable ExecutableElement getMethodOrNull(
      @FullyQualifiedName String typeName,
      String methodName,
      int params,
      ProcessingEnvironment env) {
    List<ExecutableElement> methods = getMethods(typeName, methodName, params, env);
    if (methods.isEmpty()) {
      return null;
    } else if (methods.size() == 1) {
      return methods.get(0);
    } else {
      throw new BugInCF(
          "getMethod(%s, %s, %d): expected 0 or 1 match, found %d",
          typeName, methodName, params, methods.size());
    }
  }

  /**
   * Returns all ExecutableElements for method declarations of methodName, in class typeName, with
   * params formal parameters.
   *
   * @param typeName the class that contains the method
   * @param methodName the name of the method
   * @param params the number of formal parameters
   * @param env the processing environment
   * @return the ExecutableElements for all matching methods
   */
  public static List<ExecutableElement> getMethods(
      @FullyQualifiedName String typeName,
      String methodName,
      int params,
      ProcessingEnvironment env) {
    List<ExecutableElement> methods = new ArrayList<>(1);
    TypeElement typeElt = env.getElementUtils().getTypeElement(typeName);
    if (typeElt == null) {
      throw new UserError("Configuration problem! Could not load type: " + typeName);
    }
    for (ExecutableElement exec : ElementFilter.methodsIn(typeElt.getEnclosedElements())) {
      if (exec.getSimpleName().contentEquals(methodName) && exec.getParameters().size() == params) {
        methods.add(exec);
      }
    }
    return methods;
  }

  /**
   * Returns the ExecutableElement for a method declaration. Errs if there is no matching method.
   *
   * @param type the class that contains the method
   * @param methodName the name of the method
   * @param env the processing environment
   * @param paramTypes the method's formal parameter types
   * @return the ExecutableElement for the specified method
   */
  public static ExecutableElement getMethod(
      Class<?> type, String methodName, ProcessingEnvironment env, String... paramTypes) {
    String typeName = type.getCanonicalName();
    if (typeName == null) {
      throw new BugInCF("getMethod: class %s has no canonical name", type);
    }
    return getMethod(typeName, methodName, env, paramTypes);
  }

  /**
   * Returns the ExecutableElement for a method declaration. Errs if there is no matching method.
   *
   * @param typeName the class that contains the method
   * @param methodName the name of the method
   * @param env the processing environment
   * @param paramTypes the method's formal parameter types
   * @return the ExecutableElement for the specified method
   */
  public static ExecutableElement getMethod(
      @FullyQualifiedName String typeName,
      String methodName,
      ProcessingEnvironment env,
      String... paramTypes) {
    TypeElement typeElt = env.getElementUtils().getTypeElement(typeName);
    for (ExecutableElement exec : ElementFilter.methodsIn(typeElt.getEnclosedElements())) {
      if (exec.getSimpleName().contentEquals(methodName)
          && exec.getParameters().size() == paramTypes.length) {
        boolean typesMatch = true;
        List<? extends VariableElement> params = exec.getParameters();
        for (int i = 0; i < paramTypes.length; i++) {
          VariableElement ve = params.get(i);
          TypeMirror tm = TypeAnnotationUtils.unannotatedType(ve.asType());
          if (!tm.toString().equals(paramTypes[i])) {
            typesMatch = false;
            break;
          }
        }
        if (typesMatch) {
          return exec;
        }
      }
    }

    // Didn't find an answer.  Compose an error message.
    List<String> candidates = new ArrayList<>();
    for (ExecutableElement exec : ElementFilter.methodsIn(typeElt.getEnclosedElements())) {
      if (exec.getSimpleName().contentEquals(methodName)) {
        candidates.add(executableElementToString(exec));
      }
    }
    if (candidates.isEmpty()) {
      for (ExecutableElement exec : ElementFilter.methodsIn(typeElt.getEnclosedElements())) {
        candidates.add(executableElementToString(exec));
      }
    }
    throw new BugInCF(
        "getMethod: found no match for %s.%s(%s); candidates: %s",
        typeName, methodName, Arrays.toString(paramTypes), candidates);
  }

  /**
   * Formats the ExecutableElement in the way that getMethod() expects it.
   *
   * @param exec an executable element
   * @return the ExecutableElement, formatted in the way that getMethod() expects it
   */
  private static String executableElementToString(ExecutableElement exec) {
    StringJoiner result = new StringJoiner(", ", exec.getSimpleName() + "(", ")");
    for (VariableElement param : exec.getParameters()) {
      result.add(TypeAnnotationUtils.unannotatedType(param.asType()).toString());
    }
    return result.toString();
  }

  /**
   * Returns true if the given expression is either "this" or an outer "C.this".
   *
   * <p>TODO: Should this also handle "super"?
   *
   * @param expr an expression tree
   * @return true if the given expression is either "this" or an outer "C.this"
   */
  public static boolean isExplicitThisDereference(ExpressionTree expr) {
    if (expr instanceof IdentifierTree identifierTree
        && identifierTree.getName().contentEquals("this")) {
      // Explicit this reference "this"
      return true;
    }

    if (!(expr instanceof MemberSelectTree memSelTree)) {
      return false;
    }

    if (memSelTree.getIdentifier().contentEquals("this")) {
      // Outer this reference "C.this"
      return true;
    }
    return false;
  }

  /**
   * Returns true if {@code tree} is a class literal, such as:
   *
   * <pre>
   *   <em>Object</em> . <em>class</em>
   * </pre>
   *
   * @param tree a tree
   * @return true iff the tree is a class literal
   */
  public static boolean isClassLiteral(Tree tree) {
    if (!(tree instanceof MemberSelectTree memberSelectTree)) {
      return false;
    }
    return "class".equals(memberSelectTree.getIdentifier().toString());
  }

  /**
   * Returns true if {@code tree} is a field access expression, such as:
   *
   * <pre>
   *   <em>f</em>
   *   <em>obj</em> . <em>f</em>
   * </pre>
   *
   * This method currently also returns true for class literals and qualified this.
   *
   * @param tree a tree that might be a field access
   * @return true iff tree is a field access expression (implicit or explicit)
   */
  public static boolean isFieldAccess(Tree tree) {
    return asFieldAccess(tree) != null;
  }

  /**
   * Returns the field that {@code tree} is a field access expression for, or null.
   *
   * <pre>
   *   <em>f</em>
   *   <em>obj</em> . <em>f</em>
   * </pre>
   *
   * This method currently also returns a non-null value for class literals and qualified this.
   *
   * @param tree a tree that might be a field access
   * @return the element if tree is a field access expression (implicit or explicit); null otherwise
   */
  // TODO: fix value for class literals and qualified this, which are not field accesses.
  public static @Nullable VariableElement asFieldAccess(Tree tree) {
    if (tree instanceof MemberSelectTree memberSelect) {
      // explicit member access (or a class literal or a qualified this)
      assert isUseOfElement(memberSelect) : "@AssumeAssertion(nullness): tree kind";
      Element el = elementFromUse(memberSelect);
      if (el.getKind().isField()) {
        return (VariableElement) el;
      }
    } else if (tree instanceof IdentifierTree ident) {
      // implicit field access
      assert isUseOfElement(ident) : "@AssumeAssertion(nullness): tree kind";
      Element el = elementFromUse(ident);
      if (el.getKind().isField()
          && !ident.getName().contentEquals("this")
          && !ident.getName().contentEquals("super")) {
        return (VariableElement) el;
      }
    }
    return null;
  }

  /**
   * Returns the {@code statementTree} as an instance of {@link AssignmentTree}, or null.
   *
   * @param statementTree a statement tree that might represent an assignment
   * @return the {@code statementTree} as an instance of {@link AssignmentTree}, or null
   */
  public static @Nullable AssignmentTree asAssignmentTree(StatementTree statementTree) {
    if (!(statementTree instanceof ExpressionStatementTree est)) {
      return null;
    }
    ExpressionTree exprTree = est.getExpression();
    if (!(exprTree instanceof AssignmentTree assignmentTree)) {
      return null;
    }
    return assignmentTree;
  }

  /**
   * Returns the name of the field that the field access {@code tree} accesses. Requires {@code
   * tree} to be a field access, as determined by {@code isFieldAccess} (which currently also
   * returns true for class literals and qualified this).
   *
   * @param tree a field access tree
   * @return the name of the field accessed by {@code tree}
   */
  public static String getFieldName(Tree tree) {
    assert isFieldAccess(tree);
    if (tree instanceof MemberSelectTree mtree) {
      return mtree.getIdentifier().toString();
    } else {
      IdentifierTree itree = (IdentifierTree) tree;
      return itree.getName().toString();
    }
  }

  /**
   * Returns true if {@code tree} refers to a method element, such as "m" or "obj.m" in:
   *
   * <pre>
   *   <em>m</em>(...)
   *   <em>obj</em> . <em>m</em>(...)
   * </pre>
   *
   * @param tree a tree
   * @return true iff the tree is a method access expression (implicit or explicit)
   */
  public static boolean isMethodAccess(Tree tree) {
    if (tree instanceof MemberSelectTree memberSelect) {
      // explicit method access
      assert isUseOfElement(memberSelect) : "@AssumeAssertion(nullness): tree kind";
      Element el = elementFromUse(memberSelect);
      return el.getKind() == ElementKind.METHOD || el.getKind() == ElementKind.CONSTRUCTOR;
    } else if (tree instanceof IdentifierTree ident) {
      // implicit method access
      // The field "super" and "this" are also legal methods
      if (ident.getName().contentEquals("super") || ident.getName().contentEquals("this")) {
        return true;
      }
      assert isUseOfElement(ident) : "@AssumeAssertion(nullness): tree kind";
      Element el = elementFromUse(ident);
      return el.getKind() == ElementKind.METHOD || el.getKind() == ElementKind.CONSTRUCTOR;
    }
    return false;
  }

  /**
   * Returns the name of the method that the method access {@code tree} accesses. Requires {@code
   * tree} to be a method access, as determined by {@code isMethodAccess}.
   *
   * @param tree a method access tree
   * @return the name of the method accessed by {@code tree}
   */
  public static String getMethodName(Tree tree) {
    assert isMethodAccess(tree)
        : "Call getMethodName with a method access, not " + tree.getKind() + " " + tree;
    if (tree instanceof MemberSelectTree mtree) {
      return mtree.getIdentifier().toString();
    } else {
      IdentifierTree itree = (IdentifierTree) tree;
      return itree.getName().toString();
    }
  }

  /**
   * Returns {@code true} if and only if {@code tree} can have a type annotation.
   *
   * @return {@code true} if and only if {@code tree} can have a type annotation
   */
  // TODO: is this implementation precise enough? E.g. does a .class literal work correctly?
  public static boolean canHaveTypeAnnotation(Tree tree) {
    return ((JCTree) tree).type != null;
  }

  /**
   * Returns true if and only if the given {@code tree} represents a field access of the given
   * {@link VariableElement}.
   */
  public static boolean isSpecificFieldAccess(Tree tree, VariableElement var) {
    if (tree instanceof MemberSelectTree memSel) {
      assert isUseOfElement(memSel) : "@AssumeAssertion(nullness): tree kind";
      Element field = elementFromUse(memSel);
      return field.equals(var);
    } else if (tree instanceof IdentifierTree idTree) {
      assert isUseOfElement(idTree) : "@AssumeAssertion(nullness): tree kind";
      Element field = elementFromUse(idTree);
      return field.equals(var);
    } else {
      return false;
    }
  }

  /**
   * Returns the VariableElement for a field declaration.
   *
   * @param typeName the class where the field is declared
   * @param fieldName the name of the field
   * @param env the processing environment
   * @return the VariableElement for typeName.fieldName
   */
  public static VariableElement getField(
      @FullyQualifiedName String typeName, String fieldName, ProcessingEnvironment env) {
    TypeElement mapElt = env.getElementUtils().getTypeElement(typeName);
    for (VariableElement var : ElementFilter.fieldsIn(mapElt.getEnclosedElements())) {
      if (var.getSimpleName().contentEquals(fieldName)) {
        return var;
      }
    }
    throw new BugInCF("getField: shouldn't be here");
  }

  /**
   * Returns true if the given tree represents an ExpressionTree.
   *
   * @param tree the Tree to test
   * @return true if the tree is an ExpressionTree
   */
  public static boolean isExpressionTree(Tree tree) {
    return tree instanceof ExpressionTree;
  }

  /**
   * Returns true if this is a super call to the {@link Enum} constructor.
   *
   * @param tree the method invocation to check
   * @return true if this is a super call to the {@link Enum} constructor
   */
  public static boolean isEnumSuperCall(MethodInvocationTree tree) {
    ExecutableElement ex = elementFromUse(tree);
    assert ex != null : "@AssumeAssertion(nullness): tree kind";
    Name name = ElementUtils.getQualifiedClassName(ex);
    assert name != null : "@AssumeAssertion(nullness): assumption";
    boolean correctClass = "java.lang.Enum".contentEquals(name);
    boolean correctMethod = "<init>".contentEquals(ex.getSimpleName());
    return correctClass && correctMethod;
  }

  /**
   * Returns true if the given tree represents a declaration of a type (including type parameters).
   *
   * @param tree the Tree to test
   * @return true if the tree is a type declaration
   */
  public static boolean isTypeDeclaration(Tree tree) {
    return isClassTree(tree) || tree instanceof TypeParameterTree;
  }

  /**
   * Returns true if tree is an access of array length.
   *
   * @param tree tree to check
   * @return true if tree is an access of array length
   */
  public static boolean isArrayLengthAccess(Tree tree) {
    if (tree instanceof MemberSelectTree memberSelectTree
        && isFieldAccess(tree)
        && getFieldName(tree).equals("length")) {
      ExpressionTree expressionTree = memberSelectTree.getExpression();
      if (typeOf(expressionTree).getKind() == TypeKind.ARRAY) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given {@link MethodTree} is an anonymous constructor (the constructor for
   * an anonymous class).
   *
   * @param method a method tree that might be an anonymous constructor
   * @return true if the given method is an anonymous constructor, false if it is not
   */
  public static boolean isAnonymousConstructor(MethodTree method) {
    Element e = elementFromTree(method);
    if (e == null || e.getKind() != ElementKind.CONSTRUCTOR) {
      return false;
    }
    TypeElement typeElement = (TypeElement) e.getEnclosingElement();
    return typeElement.getNestingKind() == NestingKind.ANONYMOUS;
  }

  /**
   * Returns true if {@code con} is an anonymous constructor and {@code tree} has an explicit
   * enclosing expression, as in {@code outer.new Inner(...) {...}}.
   *
   * @param con the constructor invoked by {@code tree}
   * @param tree a constructor invocation
   * @return true if {@code con} is an anonymous constructor and {@code tree} has an explicit
   *     enclosing expression
   */
  public static boolean isAnonymousConstructorWithExplicitEnclosingExpression(
      ExecutableElement con, NewClassTree tree) {

    return (tree.getEnclosingExpression() != null)
        && con.getKind() == ElementKind.CONSTRUCTOR
        && ((TypeElement) con.getEnclosingElement()).getNestingKind() == NestingKind.ANONYMOUS;
  }

  /**
   * Returns the elements of {@code params} that correspond to the arguments of {@code tree}.
   *
   * <p>For {@code outer.new Inner(...) {...}}, javac gives the anonymous constructor an extra first
   * parameter for the enclosing instance {@code outer}, which is not among the arguments of {@code
   * tree}. This method omits that parameter. Otherwise, this method returns {@code params}.
   *
   * <p>For a {@link NewClassTree} that creates an anonymous class, a client that needs parameter
   * elements, such as for their names or declaration annotations, should instead use the parameters
   * of {@link #getSuperConstructor}. The anonymous constructor's parameters have synthesized names
   * and do not carry the declaration annotations of the super constructor's parameters.
   *
   * @param <T> the type of the elements of {@code params}
   * @param executable the method or constructor invoked by {@code tree}
   * @param tree a method or constructor invocation
   * @param params the parameters of {@code executable}, or their types, in order
   * @return the elements of {@code params} that correspond to the arguments of {@code tree}
   */
  public static <@KeyForBottom T> List<T> parametersForArguments(
      ExecutableElement executable, Tree tree, List<T> params) {
    if (tree instanceof NewClassTree newClassTree
        && isAnonymousConstructorWithExplicitEnclosingExpression(executable, newClassTree)) {
      return params.subList(1, params.size());
    }
    return params;
  }

  /**
   * Returns true if the given {@link MethodTree} is a compact canonical constructor (the
   * constructor for a record where the parameters are implicitly declared and implicitly assigned
   * to the record's fields). This can be an explicitly declared compact canonical constructor or an
   * implicitly generated one.
   *
   * @param method a method tree that might be a compact canonical constructor
   * @return true if the given method is a compact canonical constructor
   */
  public static boolean isCompactCanonicalRecordConstructor(MethodTree method) {
    Symbol s = (Symbol) elementFromTree(method);
    if (s == null) {
      throw new BugInCF(
          "isCompactCanonicalRecordConstructor: null symbol for method tree: " + method);
    }
    return (s.flags() & Flags.RECORD) != 0;
  }

  /**
   * Returns true if the given {@link Tree} is part of a record that has been automatically
   * generated by the compiler. This can be a field that is derived from the record's header field
   * list, or an automatically generated canonical constructor.
   *
   * @param member the {@link Tree} for a member of a record
   * @return true if the given member is generated by the compiler
   */
  public static boolean isAutoGeneratedRecordMember(Tree member) {
    Element e = elementFromTree(member);
    if (e == null) {
      throw new BugInCF("isAutoGeneratedRecordMember: null element for member tree: " + member);
    }
    return ElementUtils.isAutoGeneratedRecordMember(e);
  }

  /**
   * Converts the given AnnotationTrees to AnnotationMirrors.
   *
   * @param annoTrees list of annotation trees to convert to annotation mirrors
   * @return list of annotation mirrors that represent the given annotation trees
   */
  public static List<AnnotationMirror> annotationsFromTypeAnnotationTrees(
      List<? extends AnnotationTree> annoTrees) {
    return CollectionsP.mapList(TreeUtils::annotationFromAnnotationTree, annoTrees);
  }

  /**
   * Converts the given AnnotationTree to an AnnotationMirror.
   *
   * @param tree annotation tree to convert to an annotation mirror
   * @return annotation mirror that represents the given annotation tree
   */
  public static AnnotationMirror annotationFromAnnotationTree(AnnotationTree tree) {
    return ((JCAnnotation) tree).attribute;
  }

  /**
   * Converts the given AnnotatedTypeTree to a list of AnnotationMirrors.
   *
   * @param tree annotated type tree to convert
   * @return list of AnnotationMirrors from the tree
   */
  public static List<? extends AnnotationMirror> annotationsFromTree(AnnotatedTypeTree tree) {
    return annotationsFromTypeAnnotationTrees(((JCAnnotatedType) tree).annotations);
  }

  /**
   * Converts the given TypeParameterTree to a list of AnnotationMirrors.
   *
   * @param tree type parameter tree to convert
   * @return list of AnnotationMirrors from the tree
   */
  public static List<? extends AnnotationMirror> annotationsFromTree(TypeParameterTree tree) {
    return annotationsFromTypeAnnotationTrees(((JCTypeParameter) tree).annotations);
  }

  /**
   * Converts the given NewArrayTree to a list of AnnotationMirrors.
   *
   * @param tree new array tree
   * @return list of AnnotationMirrors from the tree
   */
  public static List<? extends AnnotationMirror> annotationsFromArrayCreation(
      NewArrayTree tree, int level) {

    assert tree instanceof JCNewArray;
    JCNewArray newArray = ((JCNewArray) tree);

    if (level == -1) {
      return annotationsFromTypeAnnotationTrees(newArray.annotations);
    }

    if (newArray.dimAnnotations.length() > 0
        && (level >= 0)
        && (level < newArray.dimAnnotations.size())) {
      return annotationsFromTypeAnnotationTrees(newArray.dimAnnotations.get(level));
    }

    return Collections.emptyList();
  }

  /**
   * Returns true if the tree is the declaration or use of a local variable.
   *
   * @param tree the tree to check
   * @return true if the tree is the declaration or use of a local variable
   */
  public static boolean isLocalVariable(Tree tree) {
    if (tree instanceof VariableTree variableTree) {
      VariableElement varElt = elementFromDeclaration(variableTree);
      return varElt != null && ElementUtils.isLocalVariable(varElt);
    } else if (tree instanceof IdentifierTree etree) {
      assert isUseOfElement(etree) : "@AssumeAssertion(nullness): tree kind";
      return ElementUtils.isLocalVariable(elementFromUse(etree));
    }
    return false;
  }

  /**
   * Returns the type as a TypeMirror of {@code tree}. To obtain {@code tree}'s AnnotatedTypeMirror,
   * call {@code AnnotatedTypeFactory.getAnnotatedType()}.
   *
   * <p>Note that for the expression "super", this method returns the type of "this", not "this"'s
   * superclass.
   *
   * @return the type as a TypeMirror of {@code tree}
   */
  public static TypeMirror typeOf(Tree tree) {
    return ((JCTree) tree).type;
  }

  /**
   * Returns true if {@code prefixTree} denotes {@code enclosingType} or a subtype of it, ignoring
   * type arguments and annotations. For example, the tree {@code Outer<@Nullable String>} denotes
   * {@code Outer<T>} when type arguments and annotations are ignored.
   *
   * <p>{@code prefixTree} is the prefix of a member select, that is, the part before the last dot,
   * such as {@code Outer<String>} in {@code Outer<String>.Inner}. Usually the prefix is the
   * enclosing type of the member class. It is a subtype of the enclosing type if the member class
   * is inherited, as in {@code Sub<String>.Inner} where {@code Inner} is a member of {@code Super},
   * a superclass of {@code Sub}. It is neither if the prefix is a package name, as is {@code
   * java.util} in {@code java.util.List}.
   *
   * @param prefixTree the prefix of a member select, such as {@code Outer<String>} in {@code
   *     Outer<String>.Inner} or {@code java.util} in {@code java.util.List}
   * @param enclosingType the enclosing type of the member class that the member select denotes,
   *     such as {@code Outer<T>}
   * @param types the type utilities
   * @return true if {@code prefixTree} denotes a declared type whose erasure is a subtype of the
   *     erasure of {@code enclosingType}
   */
  public static boolean prefixIsEnclosingTypeOrSubtype(
      ExpressionTree prefixTree, TypeMirror enclosingType, javax.lang.model.util.Types types) {
    TypeMirror prefixType = typeOf(prefixTree);
    return prefixType != null
        && prefixType.getKind() == TypeKind.DECLARED
        && TypesUtils.isErasedSubtype(prefixType, enclosingType, types);
  }

  /**
   * Determines the type for a method invocation at its call site, which has all type variables
   * substituted with the type arguments at the call site.
   *
   * <p>{@link javax.lang.model.type.TypeVariable} in the returned type should be compared using
   * {@link TypesUtils#areSame(TypeVariable, TypeVariable)} because the {@code TypeVariable} will be
   * freshly created by this method and will not be the same using {@link Object#equals(Object)} or
   * {@link javax.lang.model.util.Types#isSameType(TypeMirror, TypeMirror)}.
   *
   * @param tree the method invocation
   * @return the {@link ExecutableType} corresponding to the method invocation at its call site
   */
  @Pure
  public static ExecutableType typeFromUse(MethodInvocationTree tree) {
    TypeMirror typeFromUse = typeOf(tree.getMethodSelect());
    if (!(typeFromUse instanceof ExecutableType executableTypeFromUse)) {
      throw new BugInCF(
          "typeFromUse(MethodInvocationTree): type of method select in method"
              + " invocation should be ExecutableType. Found: %s",
          typeFromUse);
    }

    ExecutableElement element = elementFromUse(tree);
    if (element.isVarArgs()) {
      // Sometimes when the method type is viewpoint-adapted, the vararg parameter disappears,
      // just return the declared type.
      // For example,
      // static void call(MethodHandle methodHandle) throws Throwable {
      //   methodHandle.invoke();
      // }
      // See framework/tests/all-systems/Issue6078.java.
      List<? extends TypeMirror> params = executableTypeFromUse.getParameterTypes();

      if (params.size() != element.getParameters().size()) {
        return (ExecutableType) element.asType();
      }

      if (params.get(params.size() - 1).getKind() != TypeKind.ARRAY) {
        return (ExecutableType) element.asType();
      }
    }
    return executableTypeFromUse;
  }

  /**
   * Determines the type for a constructor at its call site given an invocation via {@code new},
   * which has all type variables substituted with the type arguments at the call site.
   *
   * @param tree the constructor invocation
   * @return the {@link ExecutableType} corresponding to the constructor call (i.e., the given
   *     {@code tree}) at its call site
   */
  @Pure
  public static ExecutableType typeFromUse(NewClassTree tree) {
    if (!(tree instanceof JCTree.JCNewClass newClassTree)) {
      throw new BugInCF("typeFromUse(NewClassTree): not a javac internal tree");
    }

    TypeMirror type = newClassTree.constructorType;

    if (!(type instanceof ExecutableType executableType)) {
      throw new BugInCF(
          "typeFromUse(NewClassTree): type of constructor in new class tree"
              + " should be ExecutableType. Found: %s",
          type);
    }
    return executableType;
  }

  /**
   * The type of the lambda or method reference tree is a functional interface type. This method
   * returns the single abstract method declared by that functional interface. (The type of this
   * method is referred to as the function type.)
   *
   * @param tree lambda or member reference tree
   * @param env the processing environment
   * @return the single abstract method declared by the type of the tree
   */
  public static ExecutableElement findFunction(Tree tree, ProcessingEnvironment env) {
    Context ctx = ((JavacProcessingEnvironment) env).getContext();
    Types javacTypes = Types.instance(ctx);
    return (ExecutableElement) javacTypes.findDescriptorSymbol(((Type) typeOf(tree)).asElement());
  }

  /**
   * Returns true if {@code tree} is an implicitly typed lambda.
   *
   * <p>A lambda expression whose formal type parameters have inferred types is an implicitly typed
   * lambda. (See JLS 15.27.1)
   *
   * @param tree any kind of tree
   * @return true iff {@code tree} is an implicitly typed lambda
   */
  public static boolean isImplicitlyTypedLambda(Tree tree) {
    return tree instanceof LambdaExpressionTree
        && ((JCLambda) tree).paramKind == ParameterKind.IMPLICIT;
  }

  /**
   * This is a duplication of {@code
   * com.sun.tools.javac.tree.JCTree.JCMemberReference.ReferenceKind}, which is not part of the
   * supported javac API.
   */
  public enum MemberReferenceKind {
    /** super # instMethod. */
    SUPER(ReferenceMode.INVOKE, false),
    /** Type # instMethod. */
    UNBOUND(ReferenceMode.INVOKE, true),
    /** Type # staticMethod. */
    STATIC(ReferenceMode.INVOKE, false),
    /** Expr # instMethod. */
    BOUND(ReferenceMode.INVOKE, false),
    /** Inner # new. */
    IMPLICIT_INNER(ReferenceMode.NEW, false),
    /** Toplevel # new. */
    TOPLEVEL(ReferenceMode.NEW, false),
    /** ArrayType # new. */
    ARRAY_CTOR(ReferenceMode.NEW, false);

    /** True if this kind is a method reference or a constructor reference. */
    final ReferenceMode mode;

    /** True if this kind is unbound. */
    final boolean unbound;

    /**
     * Creates a MemberReferenceKind.
     *
     * @param mode true if this kind is a method reference or a constructor reference
     * @param unbound true if the kind is not bound
     */
    MemberReferenceKind(ReferenceMode mode, boolean unbound) {
      this.mode = mode;
      this.unbound = unbound;
    }

    /**
     * Returns true if this kind is unbound.
     *
     * @return true if this kind is unbound
     */
    public boolean isUnbound() {
      return unbound;
    }

    /**
     * Returns true if this kind is a constructor reference.
     *
     * @return true if this kind is a constructor reference
     */
    public boolean isConstructorReference() {
      return mode == ReferenceMode.NEW;
    }

    /**
     * Returns the kind of member reference {@code tree} is.
     *
     * @param tree a member reference tree
     * @return the kind of member reference {@code tree} is
     */
    public static MemberReferenceKind getMemberReferenceKind(MemberReferenceTree tree) {
      JCMemberReference memberTree = (JCMemberReference) tree;
      return switch (memberTree.kind) {
        case SUPER -> SUPER;
        case UNBOUND -> UNBOUND;
        case STATIC -> STATIC;
        case BOUND -> BOUND;
        case IMPLICIT_INNER -> IMPLICIT_INNER;
        case TOPLEVEL -> TOPLEVEL;
        case ARRAY_CTOR -> ARRAY_CTOR;
        default -> throw new BugInCF("Unexpected ReferenceKind: %s", memberTree.kind);
      };
    }
  }

  /**
   * Returns true if an expression {@link ExpressionTree} has the constant value true, according to
   * the compiler logic.
   *
   * @param tree the expression to be checked
   * @return true if {@code tree} has the constant value true
   */
  public static boolean isExprConstTrue(ExpressionTree tree) {
    assert tree instanceof JCExpression;
    if (((JCExpression) tree).type.isTrue()) {
      return true;
    }
    tree = withoutParens(tree);
    if (tree instanceof JCTree.JCBinary binTree) {
      JCExpression ltree = binTree.lhs;
      JCExpression rtree = binTree.rhs;
      switch (binTree.getTag()) {
        case AND -> {
          return isExprConstTrue(ltree) && isExprConstTrue(rtree);
        }
        case OR -> {
          return isExprConstTrue(ltree) || isExprConstTrue(rtree);
        }
        default -> {}
      }
    }
    return false;
  }

  /**
   * Returns toString(), but without line separators.
   *
   * @param tree a tree
   * @return a one-line string representation of the tree
   */
  public static String toStringOneLine(Tree tree) {
    return tree.toString().trim().replaceAll("\\s+", " ");
  }

  /**
   * Returns either {@link #toStringOneLine} if it is no more than {@code length} characters, or
   * {@link #toStringOneLine} quoted and truncated.
   *
   * @param tree a tree
   * @param length the maximum length for the result; must be at least 6
   * @return a one-line string representation of the tree that is no longer than {@code length}
   *     characters
   */
  public static String toStringTruncated(Tree tree, int length) {
    if (length < 6) {
      throw new BugInCF("toStringTruncated: bad length " + length);
    }
    String result = toStringOneLine(tree);
    if (result.length() > length) {
      // The quoting increases the likelihood that all delimiters are balanced in the result.
      // That makes it easier to manipulate the result (such as skipping over it) in an
      // editor.  The quoting also makes clear that the value is truncated.
      result = "\"" + result.substring(0, length - 5) + "...\"";
    }
    return result;
  }

  /**
   * Given a javac ExpressionTree representing a fully qualified name such as "java.lang.Object",
   * creates a String containing the name.
   *
   * @param nameExpr an ExpressionTree representing a fully qualified name
   * @return a String representation of the fully qualified name
   */
  public static String nameExpressionToString(ExpressionTree nameExpr) {
    TreeVisitor<String, Void> visitor =
        new SimpleTreeVisitor<String, Void>() {
          @Override
          public String visitIdentifier(IdentifierTree tree, Void p) {
            return tree.toString();
          }

          @Override
          public String visitMemberSelect(MemberSelectTree tree, Void p) {
            return tree.getExpression().accept(this, null) + "." + tree.getIdentifier().toString();
          }
        };
    return nameExpr.accept(visitor, null);
  }

  /**
   * Returns true if the binary operator might do a widening primitive conversion. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-5.html">JLS chapter 5</a>.
   *
   * @param tree a binary tree
   * @return true if the tree's operator does numeric promotion on its arguments
   */
  public static boolean isWideningBinary(BinaryTree tree) {
    return switch (tree.getKind()) {
      case LEFT_SHIFT,
          LEFT_SHIFT_ASSIGNMENT,
          RIGHT_SHIFT,
          RIGHT_SHIFT_ASSIGNMENT,
          UNSIGNED_RIGHT_SHIFT,
          UNSIGNED_RIGHT_SHIFT_ASSIGNMENT ->
          // Strictly speaking, these operators do unary promotion on each argument
          // separately.
          true;
      case MULTIPLY,
          MULTIPLY_ASSIGNMENT,
          DIVIDE,
          DIVIDE_ASSIGNMENT,
          REMAINDER,
          REMAINDER_ASSIGNMENT,
          PLUS,
          PLUS_ASSIGNMENT,
          MINUS,
          MINUS_ASSIGNMENT,
          LESS_THAN,
          LESS_THAN_EQUAL,
          GREATER_THAN,
          GREATER_THAN_EQUAL,
          EQUAL_TO,
          NOT_EQUAL_TO,
          AND,
          XOR,
          OR ->
          // These operators do binary promotion on the two arguments together.
          // TODO: CONDITIONAL_EXPRESSION (?:) sometimes does numeric promotion.
          true;
      default -> false;
    };
  }

  /**
   * Returns the annotations explicitly written on the given type.
   *
   * @param annoTrees annotations written before a variable/method declaration; null if this type is
   *     not from such a location. This might contain type annotations that the Java parser attached
   *     to the declaration rather than to the type.
   * @param typeTree the type whose annotations to return
   * @return the annotations explicitly written on the given type
   */
  public static List<? extends AnnotationTree> getExplicitAnnotationTrees(
      @Nullable List<? extends AnnotationTree> annoTrees, Tree typeTree) {
    while (true) {
      switch (typeTree.getKind()) {
        case IDENTIFIER, PRIMITIVE_TYPE -> {
          if (annoTrees == null) {
            return Collections.emptyList();
          }
          return annoTrees;
        }
        case ANNOTATED_TYPE -> {
          return ((AnnotatedTypeTree) typeTree).getAnnotations();
        }
        case ARRAY_TYPE, TYPE_PARAMETER, UNBOUNDED_WILDCARD, EXTENDS_WILDCARD, SUPER_WILDCARD -> {
          return Collections.emptyList();
        }
        case MEMBER_SELECT -> {
          if (annoTrees == null) {
            return Collections.emptyList();
          }
          typeTree = ((MemberSelectTree) typeTree).getExpression();
        }
        case PARAMETERIZED_TYPE -> typeTree = ((ParameterizedTypeTree) typeTree).getType();
        case UNION_TYPE -> {
          List<? extends Tree> alternatives = ((UnionTypeTree) typeTree).getTypeAlternatives();
          List<AnnotationTree> result = new ArrayList<>(alternatives.size());
          for (Tree alternative : alternatives) {
            result.addAll(getExplicitAnnotationTrees(null, alternative));
          }
          return result;
        }
        default ->
            throw new BugInCF(
                "getExplicitAnnotationTrees: what typeTree? %s %s %s",
                typeTree.getKind(), typeTree.getClass(), typeTree);
      }
    }
  }

  /**
   * Returns a tree for the default value of the given type. The default value is 0, false, or null.
   *
   * @param typeMirror a type
   * @param processingEnv the processing environment
   * @return a tree for {@code typeMirror}'s default value
   */
  public static LiteralTree getDefaultValueTree(
      TypeMirror typeMirror, ProcessingEnvironment processingEnv) {
    typeMirror = TypeAnnotationUtils.unannotatedType(typeMirror);
    return switch (typeMirror.getKind()) {
      case BYTE, SHORT, INT ->
          // Byte should be (byte) 0, but this probably doesn't matter so just use int 0;
          // Short should be (short) 0, but this probably doesn't matter so just use int 0;
          createLiteral(TypeTag.INT, 0, typeMirror, processingEnv);
      case CHAR ->
          // Value of a char literal needs to be stored as an integer because
          // LiteralTree#getValue converts it from an integer to a char before being
          // returned.
          createLiteral(TypeTag.CHAR, (int) '\u0000', typeMirror, processingEnv);
      case LONG -> createLiteral(TypeTag.LONG, 0L, typeMirror, processingEnv);
      case FLOAT -> createLiteral(TypeTag.FLOAT, 0.0f, typeMirror, processingEnv);
      case DOUBLE -> createLiteral(TypeTag.DOUBLE, 0.0d, typeMirror, processingEnv);
      case BOOLEAN ->
          // Value of a boolean literal needs to be stored as an integer because
          // LiteralTree#getValue converts it from an integer to a boolean before being
          // returned.
          createLiteral(TypeTag.BOOLEAN, 0, typeMirror, processingEnv);
      default ->
          createLiteral(
              TypeTag.BOT, null, processingEnv.getTypeUtils().getNullType(), processingEnv);
    };
  }

  /**
   * Creates a LiteralTree for the given value.
   *
   * @param typeTag the literal's type tag
   * @param value a wrapped primitive, null, or a String
   * @param typeMirror the typeMirror for the literal
   * @param processingEnv the processing environment
   * @return a LiteralTree for the given type tag and value
   */
  public static LiteralTree createLiteral(
      TypeTag typeTag,
      @Nullable Object value,
      TypeMirror typeMirror,
      ProcessingEnvironment processingEnv) {
    Context context = ((JavacProcessingEnvironment) processingEnv).getContext();
    TreeMaker maker = TreeMaker.instance(context);
    LiteralTree result = maker.Literal(typeTag, value);
    ((JCLiteral) result).type = (Type) typeMirror;
    return result;
  }

  /**
   * Returns true if the given tree evaluates to {@code null}.
   *
   * @param t a tree
   * @return true if the given tree evaluates to {@code null}
   */
  public static boolean isNullExpression(Tree t) {
    while (true) {
      switch (t.getKind()) {
        case PARENTHESIZED -> t = ((ParenthesizedTree) t).getExpression();
        case TYPE_CAST -> t = ((TypeCastTree) t).getExpression();
        case NULL_LITERAL -> {
          return true;
        }
        default -> {
          return false;
        }
      }
    }
  }

  /**
   * Returns true if two expressions originating from the same scope are identical, i.e. they are
   * syntactically represented in the same way (modulo parentheses) and represent the same value.
   *
   * <p>If the expression includes one or more method calls, assumes the method calls are
   * deterministic.
   *
   * @param expr1 the first expression to compare
   * @param expr2 the second expression to compare; expr2 must originate from the same scope as
   *     expr1
   * @return true if the expressions expr1 and expr2 are syntactically identical
   */
  public static boolean sameTree(ExpressionTree expr1, ExpressionTree expr2) {
    expr1 = withoutParens(expr1);
    expr2 = withoutParens(expr2);
    // Converting to a string in order to compare is somewhat inefficient, and it doesn't handle
    // internal parentheses.  We could create a visitor instead.
    return expr1.getKind() == expr2.getKind() && expr1.toString().equals(expr2.toString());
  }

  /**
   * Returns true if {@code tree} is a {@code BindingPatternTree}.
   *
   * @param tree a tree to check
   * @return true if {@code tree} is a {@code BindingPatternTree}
   * @deprecated Use {@code tree instanceof BindingPatternTree}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  public static boolean isBindingPatternTree(Tree tree) {
    return tree instanceof BindingPatternTree;
  }

  /**
   * Returns true if {@code tree} is a {@code DeconstructionPatternTree}.
   *
   * @param tree a tree to check
   * @return true if {@code tree} is a {@code DeconstructionPatternTree}
   */
  public static boolean isDeconstructionPatternTree(Tree tree) {
    return tree.getKind() == DECONSTRUCTION_PATTERN_KIND;
  }

  /**
   * Returns true if {@code switchTree} has a null case label.
   *
   * @param switchTree a {@link SwitchTree} or a {@code SwitchExpressionTree}
   * @return true if {@code switchTree} has a null case label
   */
  public static boolean hasNullCaseLabel(Tree switchTree) {
    if (!atLeastJava21) {
      return false;
    }
    List<? extends CaseTree> cases;
    if (switchTree instanceof SwitchExpressionTree switchExpressionTree) {
      cases = switchExpressionTree.getCases();
    } else {
      cases = ((SwitchTree) switchTree).getCases();
    }
    for (CaseTree caseTree : cases) {
      List<? extends Tree> labels = CaseUtils.getLabels(caseTree);
      for (Tree label : labels) {
        if (label.getKind() == Kind.NULL_LITERAL) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if the given tree is a switch statement (as opposed to a switch expression).
   *
   * @param tree the switch statement or expression to check
   * @return true if the given tree is a switch statement (as opposed to a switch expression)
   */
  public static boolean isSwitchStatement(Tree tree) {
    return tree instanceof SwitchTree;
  }

  /**
   * Returns the selector expression of the switch statement or switch expression {@code
   * switchTree}.
   *
   * @param switchTree a {@link SwitchTree} or a {@link SwitchExpressionTree}
   * @return the selector expression of {@code switchTree}
   */
  public static ExpressionTree switchSelector(Tree switchTree) {
    return switchTree instanceof SwitchTree switchStatement
        ? switchStatement.getExpression()
        : ((SwitchExpressionTree) switchTree).getExpression();
  }

  /**
   * Returns true if the given tree is a switch expression.
   *
   * @param tree a tree to check
   * @return true if the given tree is a switch expression
   * @deprecated Use {@code tree instanceof SwitchExpressionTree}
   */
  @Deprecated
  public static boolean isSwitchExpression(Tree tree) {
    return tree instanceof SwitchExpressionTree;
  }

  /**
   * Returns true if the given tree is a yield expression.
   *
   * @param tree a tree to check
   * @return true if the given tree is a yield expression
   * @deprecated Use {@code tree instanceof YieldTree}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  public static boolean isYield(Tree tree) {
    return tree instanceof YieldTree;
  }

  /**
   * Returns true if the given switch statement tree is an enhanced switch statement, as described
   * in <a href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-14.html#jls-14.11.2">JLS
   * 14.11.2</a>.
   *
   * @param switchTree the switch statement to check
   * @return true if the given tree is an enhanced switch statement
   */
  public static boolean isEnhancedSwitchStatement(SwitchTree switchTree) {
    TypeMirror exprType = typeOf(switchTree.getExpression());
    // TODO: this should be only char, byte, short, int, Character, Byte, Short, Integer. Is the
    // over-approximation a problem?
    Element exprElem = TypesUtils.getTypeElement(exprType);
    boolean isNotEnum = exprElem == null || exprElem.getKind() != ElementKind.ENUM;
    if (!TypesUtils.isPrimitiveOrBoxed(exprType) && !TypesUtils.isString(exprType) && isNotEnum) {
      return true;
    }

    for (CaseTree caseTree : switchTree.getCases()) {
      for (Tree caseLabel : CaseUtils.getLabels(caseTree)) {
        if (caseLabel.getKind() == Tree.Kind.NULL_LITERAL
            || isBindingPatternTree(caseLabel)
            || isDeconstructionPatternTree(caseLabel)) {
          return true;
        }
      }
    }

    return false;
  }

  /**
   * Returns true if {@code variableTree} is declared using the {@code var} Java keyword, and on
   * some JDK versions if {@code variableTree} is a formal parameter of an implicitly typed lambda.
   *
   * <p>For a formal parameter of an implicitly typed lambda, such as {@code x} in {@code x ->
   * x.toString()}, the result depends on the JDK version, because different versions of javac
   * represent the type of such a parameter differently. Before javac attributes the lambda, the
   * result is true. After javac attributes the lambda, the result is true on JDK 21 and JDK 27, but
   * false on JDK 25 and JDK 26. To determine on every JDK version whether a variable's type is
   * written in source code, use {@link #isVariableTypeInferred(TreePath)}.
   *
   * @param variableTree a variable declaration, including a binding variable
   * @return true if {@code variableTree} is declared using the {@code var} Java keyword; for a
   *     formal parameter of an implicitly typed lambda, a result that depends on the JDK version
   */
  public static boolean isVariableTreeDeclaredUsingVar(VariableTree variableTree) {
    JCVariableDecl variableDecl = (JCVariableDecl) variableTree;
    if (variableDecl.declaredUsingVar()) {
      return true;
    }
    if (variableDecl.sym != null && variableDecl.sym.getKind() == ElementKind.BINDING_VARIABLE) {
      // Before javac 27, `declaredUsingVar()` is false for a binding variable, and after
      // attribution its type tree may be null (javac 21) or have a source position (javac 25), so
      // the test of the type tree's position below does not work for a binding variable.  The
      // parser sets the start position of a binding variable only if its type is not written.  In
      // javac 27, `JCVariableDecl` has no `startPos` field, but `declaredUsingVar()` is correct
      // for a binding variable.
      if (JCVARIABLEDECL_STARTPOS == null) {
        return false;
      }
      try {
        return JCVARIABLEDECL_STARTPOS.getInt(variableDecl) != Position.NOPOS;
      } catch (IllegalAccessException e) {
        throw new BugInCF(e);
      }
    }
    // On JDK 25 and earlier, `declaredUsingVar()` returns false for a binding variable that a
    // record pattern declares using `var`, such as `v` in `o instanceof R(var v)`. On those JDK
    // versions, javac sets `startPos` for every variable that is declared using `var`.
    if (JCVARIABLEDECL_STARTPOS != null) {
      try {
        if (JCVARIABLEDECL_STARTPOS.getInt(variableDecl) != Position.NOPOS) {
          return true;
        }
      } catch (IllegalAccessException e) {
        throw new BugInCF(e);
      }
    }
    JCExpression type = variableDecl.vartype;
    return type == null || type.pos == Position.NOPOS;
  }

  /**
   * Returns true if the type of the given variable is not written in source code. That is, the
   * variable is declared using {@code var} or is a formal parameter of an implicitly typed lambda,
   * such as {@code x} in {@code x -> x.toString()}.
   *
   * @param path a path whose leaf is a variable declaration
   * @return true if the type of the variable that the leaf of {@code path} declares is not written
   *     in source code
   */
  public static boolean isVariableTypeInferred(TreePath path) {
    if (isVariableTreeDeclaredUsingVar((VariableTree) path.getLeaf())) {
      return true;
    }
    // On JDK 25 and JDK 26, isVariableTreeDeclaredUsingVar returns false for a formal parameter of
    // an implicitly typed lambda.
    TreePath parentPath = path.getParentPath();
    return parentPath != null && isImplicitlyTypedLambda(parentPath.getLeaf());
  }

  /**
   * Returns true if javac applies the method that {@code methref} refers to in variable-arity mode
   * (JLS 15.13.1, 15.12.2.4). In that mode, the referenced method's varargs parameter receives the
   * trailing arguments of the functional interface method as the elements of a new array. For
   * example, suppose that the functional interface method is {@code void run(String... args)}. The
   * result is true for {@code C::consume}, where {@code consume} is declared as {@code static void
   * consume(Object first, Object... rest)}: {@code first} receives the array {@code args}, and
   * {@code rest} is empty.
   *
   * <p>The result is false if javac applies the referenced method in fixed-arity mode, even if the
   * referenced method has a varargs formal parameter. For example, the result is false for {@code
   * C::consumeVarargs}, where {@code consumeVarargs} is declared as {@code static void
   * consumeVarargs(String... rest)}: {@code rest} receives the array {@code args}.
   *
   * @param methref a method reference
   * @return true if javac applies the method that {@code methref} refers to in variable-arity mode
   */
  public static boolean isVarargsCall(MemberReferenceTree methref) {
    JCMemberReference jcMethoRef = (JCMemberReference) methref;
    return jcMethoRef.varargsElement != null;
  }

  /**
   * Returns true if javac applies the method that {@code methref} refers to in variable-arity mode.
   *
   * @param methref a method reference
   * @return true if javac applies the method that {@code methref} refers to in variable-arity mode
   * @deprecated use {@link #isVarargsCall(MemberReferenceTree)}
   */
  @Deprecated // 2026-12-03
  public static boolean hasVarargsParameter(MemberReferenceTree methref) {
    return isVarargsCall(methref);
  }

  /**
   * Returns true if {@code tree} is a method or constructor invocation that is a varargs
   * invocation, or a method reference whose referenced method javac applies in variable-arity mode
   * (see {@link #isVarargsCall(MemberReferenceTree)}).
   *
   * @param tree a method or constructor invocation, or a method reference
   * @return true if {@code tree} is a varargs invocation or a method reference whose referenced
   *     method javac applies in variable-arity mode
   */
  public static boolean isVarargsCall(Tree tree) {
    return switch (tree.getKind()) {
      case METHOD_INVOCATION -> isVarargsCall((MethodInvocationTree) tree);
      case NEW_CLASS -> isVarargsCall((NewClassTree) tree);
      case MEMBER_REFERENCE -> isVarargsCall((MemberReferenceTree) tree);
      default -> false;
    };
  }

  /**
   * Returns true if the given method invocation is a varargs invocation.
   *
   * @param invok the method invocation
   * @return true if the given method invocation is a varargs invocation
   */
  public static boolean isVarargsCall(MethodInvocationTree invok) {
    if (((JCMethodInvocation) invok).varargsElement != null) {
      return true;
    }

    // For some calls the varargsElement element disappears when it should not. This seems to
    // only be a problem with MethodHandle#invoke and only with no arguments.  See
    // framework/tests/all-systems/Issue6078.java.
    // So also check for a mismatch between parameter and argument size.
    // Such a mismatch occurs for every enum constructor: no args, two params (String name, int
    // ordinal).

    List<? extends VariableElement> parameters = elementFromUse(invok).getParameters();
    int numParameters = parameters.size();
    if (numParameters != invok.getArguments().size()) {
      if (numParameters > 0 && parameters.get(numParameters - 1).asType() instanceof ArrayType) {
        return true;
      }
    } else if (numParameters == invok.getArguments().size()) {
      ExecutableElement e = elementFromUse(invok);
      if (e.isVarArgs() && e.getSimpleName().contentEquals("invoke")) {
        TypeMirror type = TreeUtils.typeOf(invok.getArguments().get(numParameters - 1));
        return type.getKind().isPrimitive() || TypesUtils.isBoxedPrimitive(type);
      }
    }

    return false;
  }

  /**
   * Returns true if the given method invocation is an invocation of a method with a vararg
   * parameter, and the invocation has zero vararg actuals.
   *
   * @param invok the method invocation
   * @return true if the given method invocation is an invocation of a method with a vararg
   *     parameter, and the invocation has zero vararg actuals
   */
  public static boolean isCallToVarargsMethodWithZeroVarargsActuals(MethodInvocationTree invok) {
    if (!isVarargsCall(invok)) {
      return false;
    }
    int numParams = elementFromUse(invok).getParameters().size();
    // The comparison of the number of arguments to the number of formals (minus one) checks
    // whether there are no varargs actuals.
    return invok.getArguments().size() == numParams - 1;
  }

  /**
   * Returns true if the given constructor invocation is a varargs invocation.
   *
   * @param newClassTree the constructor invocation
   * @return true if the given constructor invocation is a varargs invocation
   */
  public static boolean isVarargsCall(NewClassTree newClassTree) {
    return ((JCNewClass) newClassTree).varargsElement != null;
  }

  /**
   * Returns true if the given tree is of Kind RECORD, in a way that works on all versions of Java.
   *
   * @param tree the tree to get the kind for
   * @return true if the tree is of the kind RECORD
   * @deprecated Use {@link Tree.Kind#RECORD}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  public static boolean isRecordTree(Tree tree) {
    return tree.getKind() == Tree.Kind.RECORD;
  }

  /**
   * Calls getKind() on the given tree, but returns CLASS if the Kind is RECORD. This is needed
   * because the Checker Framework runs on JDKs before the RECORD item was added, so RECORD can't be
   * used in case statements, and usually we want to treat them the same as classes.
   *
   * @param tree the tree to get the kind for
   * @return the kind of the tree, but CLASS if the kind was RECORD
   * @deprecated Use {@link Tree.Kind#RECORD}
   */
  @Deprecated(forRemoval = true, since = "4.0.0")
  public static Tree.Kind getKindRecordAsClass(Tree tree) {
    if (isRecordTree(tree)) {
      return Tree.Kind.CLASS;
    }
    return tree.getKind();
  }

  /**
   * Returns true if the {@code tree} is a binary tree that performs a comparison.
   *
   * @param tree the tree to check
   * @return true if the tree represents a binary comparison
   */
  public static boolean isBinaryComparison(BinaryTree tree) {
    return BINARY_COMPARISON_TREE_KINDS.contains(tree.getKind());
  }

  /**
   * Returns the result of {@code treeMaker.Select(base, sym)}.
   *
   * @param treeMaker the TreeMaker to use
   * @param base the expression for the select
   * @param sym the symbol to select
   * @return the JCFieldAccess tree to select sym in base
   */
  public static JCFieldAccess Select(TreeMaker treeMaker, Tree base, Symbol sym) {
    // The return type of TreeMaker.Select changed in
    // https://github.com/openjdk/jdk/commit/a917fb3fcf0fe1a4c4de86c08ae4041462848b82#diff-0f1b4da56622ccb5ff716ce5a9532819fc5573179a1eb2c803d053196824891aR726
    // When the ECF is compiled with Java 21+, even with `--source/target 8`, this will lead to
    // a java.lang.NoSuchMethodError: 'com.sun.tools.javac.tree.JCTree$JCFieldAccess
    // com.sun.tools.javac.tree.TreeMaker.Select(com.sun.tools.javac.tree.JCTree$JCExpression,
    // com.sun.tools.javac.code.Symbol)'
    // when executed on Java <21.
    // Therefore, always use reflection to access TreeMaker.Select.
    // Hopefully, the JVM optimizes the reflective access quickly.
    try {
      assert TREEMAKER_SELECT != null : "@AssumeAssertion(nullness): initialization";
      JCFieldAccess jfa = (JCFieldAccess) TREEMAKER_SELECT.invoke(treeMaker, base, sym);
      if (jfa != null) {
        return jfa;
      } else {
        throw new BugInCF("Select: TreeMaker.Select returned null for tree: %s", base);
      }
    } catch (InvocationTargetException | IllegalAccessException e) {
      throw new BugInCF("Select: reflection failed for tree: %s", base, e);
    }
  }

  /**
   * Returns the result of {@code treeMaker.Select(base, name)}.
   *
   * @param treeMaker the TreeMaker to use
   * @param base the expression for the select
   * @param name the name to select
   * @return the JCFieldAccess tree to select name in base
   */
  public static JCFieldAccess Select(
      TreeMaker treeMaker, Tree base, com.sun.tools.javac.util.Name name) {
    // There's no need for reflection here. The only reason we even declare this method
    // is so that callers don't have to remember which overload we provide a wrapper around.
    return treeMaker.Select((JCExpression) base, name);
  }

  /**
   * Returns true if {@code tree} is an explicitly typed lambda.
   *
   * <p>A lambda whose formal type parameters have declared types or with no parameters is an
   * explicitly typed lambda. (See JLS 15.27.1)
   *
   * @param tree any kind of tree
   * @return true iff {@code tree} is an explicitly typed lambda
   */
  public static boolean isExplicitlyTypeLambda(Tree tree) {
    return tree instanceof LambdaExpressionTree
        && ((JCLambda) tree).paramKind == ParameterKind.EXPLICIT;
  }

  /**
   * Returns all expressions that might be the result of {@code lambda}; that is, the result
   * expressions of {@code lambda} as defined in JLS 15.27.2.
   *
   * @param lambda a lambda with or without a body
   * @return a list of expressions that are returned by {@code lambda}
   */
  public static List<ExpressionTree> getReturnedExpressions(LambdaExpressionTree lambda) {
    if (lambda.getBodyKind() == BodyKind.EXPRESSION) {
      return Collections.singletonList((ExpressionTree) lambda.getBody());
    }

    List<ExpressionTree> returnExpressions = new ArrayList<>();
    TreeScanner<Void, Void> scanner =
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitReturn(ReturnTree tree, Void o) {
            if (tree.getExpression() != null) {
              returnExpressions.add(tree.getExpression());
            }
            return super.visitReturn(tree, o);
          }

          @Override
          public Void visitLambdaExpression(LambdaExpressionTree node, Void unused) {
            // Don't visit inside anther lambda.
            return null;
          }

          @Override
          public Void visitClass(ClassTree node, Void unused) {
            // Don't visit inside a class declared in the body.
            return null;
          }
        };
    scanner.scan(lambda.getBody(), null);
    return returnExpressions;
  }

  /**
   * Returns true if {@code ref} is an exact method reference.
   *
   * <p>From JLS 15.13.1 "If there is only one possible compile-time declaration with only one
   * possible invocation, it is said to be exact."
   *
   * @param ref a method reference
   * @return true if {@code ref} is an exact method reference
   */
  public static boolean isExactMethodReference(MemberReferenceTree ref) {
    // Seems like overloaded means the same thing as inexact.
    // overloadKind is set
    // com.sun.tools.javac.comp.DeferredAttr.DeferredChecker.visitReference()
    // IsExact: https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html#jls-15.13.1-400
    // Treat OverloadKind.ERROR as overloaded.
    return ((JCMemberReference) ref).getOverloadKind() == OverloadKind.UNOVERLOADED;
  }

  /**
   * Returns true if {@code expression} is a poly expression as defined in JLS 15.2.
   *
   * @param expression expression
   * @return true if {@code expression} is a poly expression
   */
  public static boolean isPolyExpression(ExpressionTree expression) {
    return !isStandaloneExpression(expression);
  }

  /**
   * Returns true if {@code expression} is a standalone expression as defined in JLS 15.2.
   *
   * @param expression expression
   * @return true if {@code expression} is a standalone expression
   */
  public static boolean isStandaloneExpression(ExpressionTree expression) {
    expression = withoutParens(expression);
    if (expression instanceof JCTree.JCExpression jcExpr) {
      if (jcExpr.isStandalone()) {
        return true;
      }
      if (expression instanceof MethodInvocationTree mit) {
        // This seems to be a bug in at least Java 11.  If a method has type arguments, then
        // it is a standalone expression.
        return !mit.getTypeArguments().isEmpty();
      }
    }
    return false;
  }

  /**
   * Returns true if the tree is a reference to a constructor of a generic class whose type argument
   * isn't specified. For example, {@code HashSet::new}.
   *
   * @param tree a tree that might or might not be a {@link MemberReferenceTree}
   * @return true if tree is a reference to a constructor of a generic class whose type argument
   *     isn't specified
   */
  public static boolean isDiamondMemberReference(ExpressionTree tree) {
    if (!(tree instanceof MemberReferenceTree memRef)) {
      return false;
    }
    TypeMirror type = typeOf(memRef.getQualifierExpression());
    if (memRef.getMode() == ReferenceMode.NEW && type.getKind() == TypeKind.DECLARED) {
      // No need to check array::new because the generic arrays can't be created.
      TypeElement classElt = (TypeElement) ((Type) type).asElement();
      DeclaredType classTypeMirror = (DeclaredType) classElt.asType();
      return !classTypeMirror.getTypeArguments().isEmpty()
          && ((Type) type).getTypeArguments().isEmpty();
    }
    return false;
  }

  /**
   * Returns true if {@code tree} is a method reference with a raw type to the left of {@code ::}.
   * For example, {@code Class::getName}.
   *
   * @param tree a tree
   * @return true if {@code tree} is a method reference with a raw type to the left of {@code ::}
   * @deprecated use {@link #isRawTypedMemberReference(ExpressionTree)}
   */
  @Deprecated // 2026-08-31
  public static boolean isLikeDiamondMemberReference(ExpressionTree tree) {
    return isRawTypedMemberReference(tree);
  }

  /**
   * Returns true if {@code tree} is a method reference with a raw type to the left of {@code ::}.
   * For example, {@code Class::getName}.
   *
   * @param tree a tree
   * @return true if {@code tree} is a method reference with a raw type to the left of {@code ::}
   */
  public static boolean isRawTypedMemberReference(ExpressionTree tree) {
    if (!(tree instanceof MemberReferenceTree memberReferenceTree)) {
      return false;
    }
    if (MemberReferenceKind.getMemberReferenceKind(memberReferenceTree).isUnbound()) {
      TypeMirror preColonTreeType = typeOf(memberReferenceTree.getQualifierExpression());
      return TypesUtils.isRaw(preColonTreeType);
    }
    return false;
  }

  /**
   * Returns true if the method reference tree needs type argument inference.
   *
   * @param memberReferenceTree a method reference tree
   * @return true if the method reference tree needs type argument inference
   */
  public static boolean needsTypeArgInference(MemberReferenceTree memberReferenceTree) {
    if (isDiamondMemberReference(memberReferenceTree)
        || isRawTypedMemberReference(memberReferenceTree)) {
      return true;
    }

    ExecutableElement element = elementFromUse(memberReferenceTree);
    return !element.getTypeParameters().isEmpty()
        && (memberReferenceTree.getTypeArguments() == null
            || memberReferenceTree.getTypeArguments().isEmpty());
  }

  /**
   * Returns true if the receiver of {@code methodInvocationTree} is raw.
   *
   * @param methodInvocationTree the method invocation to check
   * @param path path to {@code methodInvocationTree}
   * @param env the processing environment
   * @return true if the receiver of {@code methodInvocationTree} is raw
   */
  public static boolean isRawCall(
      MethodInvocationTree methodInvocationTree, TreePath path, ProcessingEnvironment env) {
    TypeMirror receiverType;
    if (TreeUtils.isSuperConstructorCall(methodInvocationTree)) {
      // For `super(...)` there is no receiver tree, and for the qualified form
      // `outer.super(...)` the receiver tree is the enclosing instance rather than a receiver.
      // In both cases the invoked constructor is a member of the superclass, which isRawCall
      // finds by walking up from the subtype, so pass the enclosing class.
      ClassTree enclosingClass = TreePathUtil.enclosingClass(path);
      assert enclosingClass != null
          : "@AssumeAssertion(nullness): a super call must have an enclosing class.";
      receiverType = TreeUtils.typeOf(enclosingClass);
    } else {
      Tree receiverTree = TreeUtils.getReceiverTree(methodInvocationTree);
      if (receiverTree != null) {
        receiverType = TreeUtils.typeOf(receiverTree);
      } else {
        // The receiver is implicit: `this` or `Outer.this`.  A method inherited from a raw
        // supertype is erased even when it is invoked without a receiver.
        return isRawImplicitReceiverCall(TreeUtils.elementFromUse(methodInvocationTree), path, env);
      }
    }
    ExecutableElement methodElement = TreeUtils.elementFromUse(methodInvocationTree);

    return TypesUtils.isRawCall(receiverType, methodElement, env);
  }

  /**
   * Returns true if the implicit receiver of a call to {@code methodElement} is raw.
   *
   * <p>The implicit receiver is {@code this} or {@code Outer.this}: javac resolves it to the
   * innermost enclosing class that has {@code methodElement} as a member, which is not necessarily
   * the innermost enclosing class. Only that class's rawness matters, so this method walks outward
   * and tests the first enclosing class that has the method as a member.
   *
   * @param methodElement the method being invoked with an implicit receiver
   * @param path path to the method invocation
   * @param env the processing environment
   * @return true if the implicit receiver of the call is raw
   */
  private static boolean isRawImplicitReceiverCall(
      ExecutableElement methodElement, TreePath path, ProcessingEnvironment env) {
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(methodElement);
    if (declaringClass == null) {
      return false;
    }
    javax.lang.model.util.Types types = env.getTypeUtils();
    for (TreePath classPath = TreePathUtil.pathTillClass(path);
        classPath != null;
        classPath = TreePathUtil.pathTillClass(classPath.getParentPath())) {
      TypeMirror enclosingType = TreeUtils.typeOf(classPath.getLeaf());
      if (TypesUtils.isErasedSubtype(enclosingType, declaringClass.asType(), types)) {
        return TypesUtils.isRawCall(enclosingType, methodElement, env);
      }
    }
    return false;
  }
}
