package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.IPair;

/**
 * Scanner that collects the expressions a method side-effects, beyond those listed in its {@link
 * SideEffectsOnly} annotation, and reports an error for each one.
 *
 * <p>Clients use the static method {@link #checkSideEffectsOnly}.
 */
public class DisallowedSideEffects extends TreePathScanner<Void, Void> {

  /** Expressions the method side-effects that are not in its {@link SideEffectsOnly} annotation. */
  protected final List<IPair<Tree, JavaExpression>> disallowedSideEffects = new ArrayList<>(2);

  /**
   * List of expressions specified as annotation arguments in the {@link SideEffectsOnly} annotation
   * of the method being checked, with {@code super} replaced by {@code this} except where it is the
   * receiver of a method call, as in {@link #expressionFromTree}.
   *
   * <p>Each expression is {@linkplain #canonicalize canonicalized}.
   */
  protected final List<JavaExpression> sideEffectsOnlyExpressionsFromAnnotation;

  /**
   * The type of {@code this} in the code being checked: the class that contains it. {@link
   * #canonicalize} uses it to rewrite expressions.
   */
  protected final TypeMirror thisType;

  /**
   * A cache for {@link #canonicalize}: maps a method and the class of a call's receiver to the
   * method's {@linkplain #dispatchRepresentative representative}.
   */
  private final Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives =
      new HashMap<>();

  /**
   * The local variables that always hold {@code null} or an object that the method being checked
   * created. Modifying such an object is not a side effect that is visible to the caller.
   */
  protected final Set<VariableElement> freshLocals;

  /** The checker to use. */
  protected final BaseTypeChecker checker;

  /** True if "-AassumeSideEffectFree" or "-AassumePure" was passed on the command line. */
  protected final boolean assumeSideEffectFree;

  /** True if "-AassumePureGetters" was passed on the command line. */
  protected final boolean assumePureGetters;

  /**
   * Creates a new DisallowedSideEffects.
   *
   * @param sideEffectsOnlyExpressions the arguments/values of the {@link SideEffectsOnly}
   *     annotation of the method being checked
   * @param checkedCode the code being checked: the body of the method, plus the instance
   *     initializers if the method is a constructor
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param checker the checker to use
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  protected DisallowedSideEffects(
      List<JavaExpression> sideEffectsOnlyExpressions,
      List<? extends Tree> checkedCode,
      TypeMirror thisType,
      BaseTypeChecker checker,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    this.sideEffectsOnlyExpressionsFromAnnotation =
        CollectionsP.mapList(
            seOnlyExpression ->
                canonicalize(
                    JavaExpression.superToThisExceptCallReceivers(seOnlyExpression),
                    thisType,
                    checker.getTypeFactory(),
                    representatives),
            sideEffectsOnlyExpressions);
    this.thisType = thisType;
    this.checker = checker;
    LocalAssignmentScanner localAssignments = new LocalAssignmentScanner();
    for (Tree tree : checkedCode) {
      localAssignments.scan(tree, null);
    }
    this.freshLocals = freshLocals(localAssignments);
    this.assumeSideEffectFree = assumeSideEffectFree;
    this.assumePureGetters = assumePureGetters;
  }

  /**
   * Issues warnings about side effects in {@code statement} beyond the {@code @SideEffectsOnly}
   * annotation.
   *
   * @param statement the statement to check; currently, at the only call site it is a method body
   * @param sideEffectsOnlyExpressions the values in the {@link SideEffectsOnly} annotation
   * @param checker the checker to use
   * @param methodTree the method that contains {@code statement}
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  public static void checkSideEffectsOnly(
      TreePath statement,
      List<JavaExpression> sideEffectsOnlyExpressions,
      BaseTypeChecker checker,
      MethodTree methodTree,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    if (TreeUtils.isConstructor(methodTree)) {
      checkSideEffectsOnlyConstructor(
          statement,
          sideEffectsOnlyExpressions,
          checker,
          methodTree,
          assumeSideEffectFree,
          assumePureGetters);
    } else {
      checkSideEffectsOnly(
          statement,
          sideEffectsOnlyExpressions,
          checker,
          methodTree.getName(),
          assumeSideEffectFree,
          assumePureGetters);
    }
  }

  /**
   * Issues warnings about side effects in the given constructor beyond the {@code @SideEffectsOnly}
   * annotation.
   *
   * <p>{@code this} is treated as if it appeared in the annotation, whether or not it does. Also,
   * the code that runs before the constructor's body -- the superclass constructor and the
   * enclosing class's instance initializers -- is checked along with the body.
   *
   * @param statement the constructor body to check
   * @param sideEffectsOnlyExpressions the values in the {@link SideEffectsOnly} annotation
   * @param checker the checker to use
   * @param methodTree the constructor that contains {@code statement}
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  private static void checkSideEffectsOnlyConstructor(
      TreePath statement,
      List<JavaExpression> sideEffectsOnlyExpressions,
      BaseTypeChecker checker,
      MethodTree methodTree,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    // A constructor implicitly side-effects the object under construction, which did not exist
    // before the call, so modifying it is not a side effect that is visible to the caller.  The
    // effect is the same as if the programmer had written `this` in the annotation, which is also
    // permitted.
    ExecutableElement constructorElt = TreeUtils.elementFromDeclaration(methodTree);
    assert constructorElt != null
        : "@AssumeAssertion(nullness): a constructor being visited has an element";
    List<JavaExpression> seOnlyExpressions = new ArrayList<>(sideEffectsOnlyExpressions);
    seOnlyExpressions.add(new ThisReference(constructorElt.getEnclosingElement().asType()));

    // Calling constructor c runs:
    // * the superclass's no-argument constructor, unless c contains a constructor call.
    // * the class's instance initializers, unless c delegates to another constructor of the same
    //   class
    // * its body
    // javac does not put the extra code in the constructor's AST until after the Checker Framework
    // has run, so check them here.
    MethodInvocationTree explicitCall = TreeUtils.getExplicitConstructorCall(methodTree);
    List<TreePath> initializers = TreePathUtil.getInstanceInitializersRunBy(methodTree, statement);

    List<Tree> checkedCodeTrees = new ArrayList<>(initializers.size() + 1);
    for (TreePath initializer : initializers) {
      checkedCodeTrees.add(initializer.getLeaf());
    }
    checkedCodeTrees.add(statement.getLeaf());
    DisallowedSideEffects scanner =
        new DisallowedSideEffects(
            seOnlyExpressions,
            checkedCodeTrees,
            constructorElt.getEnclosingElement().asType(),
            checker,
            assumeSideEffectFree,
            assumePureGetters);
    if (explicitCall == null) {
      scanner.checkImplicitSuperCall(methodTree, constructorElt);
    }
    for (TreePath initializer : initializers) {
      scanner.scan(initializer, null);
    }
    scanner.scan(statement, null);
    scanner.report(ElementUtils.getSimpleDescription(constructorElt));
  }

  /**
   * Checks the call to the superclass's no-argument constructor that the compiler inserts in a
   * constructor that contains no explicit {@code this(...)} or {@code super(...)} call, and records
   * any side effect of it that is beyond what the {@link SideEffectsOnly} annotation of the
   * constructor being checked permits.
   *
   * @param node the tree to report an error at
   * @param constructorElt the constructor being checked
   */
  protected void checkImplicitSuperCall(Tree node, ExecutableElement constructorElt) {
    TypeElement classElt = (TypeElement) constructorElt.getEnclosingElement();
    TypeMirror superclass = classElt.getSuperclass();
    if (superclass.getKind() != TypeKind.DECLARED) {
      // The class has no superclass, so it is `java.lang.Object`, and no call is inserted.
      return;
    }
    ElementKind classKind = classElt.getKind();
    if (classKind == ElementKind.ENUM || classKind == ElementKind.RECORD) {
      // The inserted call is to the constructor of `java.lang.Enum` or of `java.lang.Record`,
      // which modifies only the object under construction.
      return;
    }
    TypeElement superclassElt = (TypeElement) ((DeclaredType) superclass).asElement();
    ExecutableElement superConstructor = ElementUtils.getNoArgumentConstructor(superclassElt);
    if (superConstructor == null) {
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", TypesUtils.simpleTypeName(superclass));
      return;
    }
    // The receiver of the inserted call is the object under construction, which the constructor
    // being checked also writes as `this`.  `checkSideEffectsOnlyConstructor` has put `this` in the
    // permitted expressions, so what the superclass constructor does to the object under
    // construction is permitted, exactly as if the constructor's own body did it.
    checkImplicitCall(node, superConstructor, new ThisReference(classElt.asType()));
  }

  /**
   * Issues warnings about side effects beyond the given expressions, which come from a
   * {@code @SideEffectsOnly} annotation.
   *
   * <p>Unlike the other overload, this one does not treat the code as a constructor body: the
   * caller has already put every permitted expression in {@code sideEffectsOnlyExpressions}.
   *
   * @param statement the statement to check; a method body or the body of a lambda
   * @param sideEffectsOnlyExpressions the expressions that the code is permitted to side-effect,
   *     written in terms of the code being checked
   * @param checker the checker to use
   * @param methodName the name to use in diagnostics for the code being checked
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  public static void checkSideEffectsOnly(
      TreePath statement,
      List<JavaExpression> sideEffectsOnlyExpressions,
      BaseTypeChecker checker,
      CharSequence methodName,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(statement);
    assert enclosingClass != null : "@AssumeAssertion(nullness): checked code is in a class";
    TypeElement enclosingClassElt = TreeUtils.elementFromDeclaration(enclosingClass);
    assert enclosingClassElt != null
        : "@AssumeAssertion(nullness): a class being visited has an element";
    DisallowedSideEffects scanner =
        new DisallowedSideEffects(
            sideEffectsOnlyExpressions,
            Collections.singletonList(statement.getLeaf()),
            enclosingClassElt.asType(),
            checker,
            assumeSideEffectFree,
            assumePureGetters);
    scanner.scan(statement, null);
    scanner.report(methodName);
  }

  /**
   * Reports an error for each side effect that this scanner found and that the {@link
   * SideEffectsOnly} annotation does not permit.
   *
   * @param methodName the name to use in diagnostics for the code that was checked
   */
  protected void report(CharSequence methodName) {
    for (IPair<Tree, JavaExpression> s : disallowedSideEffects) {
      checker.reportErrorOnce(s.first, "purity.incorrect.sideeffectsonly", methodName, s.second);
    }
  }

  /**
   * Returns the JavaExpression for {@code tree}, rewritten by {@link
   * JavaExpression#superToThisExceptCallReceivers}. The constructor rewrites the expressions of the
   * {@link SideEffectsOnly} annotation of the method being checked in the same way, so that this
   * class can compare them with the result.
   *
   * @param tree an expression tree
   * @return the JavaExpression for the tree, written in terms of {@code this} rather than {@code
   *     super} except where {@code super} is the receiver of a method call
   */
  protected static JavaExpression expressionFromTree(ExpressionTree tree) {
    return JavaExpression.superToThisExceptCallReceivers(JavaExpression.fromTree(tree));
  }

  /**
   * Returns {@code atDeclaration} rewritten by {@link
   * JavaExpression#superToThisExceptCallReceivers}, so that a field access through the callee's
   * {@code super}, such as {@code super.f}, is viewpoint-adapted along with the callee's {@code
   * this}; or returns null, after reporting {@code purity.unknown.sideeffectsonly}, if the result
   * still contains {@code super}.
   *
   * <p>The result contains {@code super} only as the receiver of a call such as {@code super.m()},
   * which invokes the callee's superclass's {@code m} directly. No expression at the call site
   * denotes its result.
   *
   * @param atDeclaration an expression written in the {@link SideEffectsOnly} annotation of {@code
   *     invokedElem}, or of a method that {@code invokedElem} inherits it from
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the rewritten expression, or null if it cannot be viewpoint-adapted
   */
  protected @Nullable JavaExpression normalizeCalleeSideEffectsOnlyExpression(
      JavaExpression atDeclaration, Tree node, ExecutableElement invokedElem) {
    JavaExpression result = JavaExpression.superToThisExceptCallReceivers(atDeclaration);
    if (result.containsOfClass(SuperReference.class)) {
      checker.reportError(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return null;
    }
    return result;
  }

  // A `this(...)` or `super(...)` call is a MethodInvocationTree, so `visitMethodInvocation`
  // handles it.  A `new` expression is handled by `visitNewClass`.
  @Override
  public Void visitMethodInvocation(MethodInvocationTree node, Void aVoid) {
    checkMethodInvocation(node);
    return super.visitMethodInvocation(node, aVoid);
  }

  /**
   * Records the disallowed side effects of the given method invocation, and reports an error if the
   * callee has no side-effect annotation. Does not scan the subtrees of the invocation.
   *
   * @param node a method invocation
   */
  protected void checkMethodInvocation(MethodInvocationTree node) {
    ExecutableElement invokedElem = TreeUtils.elementFromUse(node);
    if (invokedElem == null || TreeUtils.isEnumSuperCall(node)) {
      return;
    }
    if (modifiesNothing(invokedElem)) {
      return;
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    if (PurityChecker.functionalParameterCallPurity(
            atypeFactory,
            TreeUtils.getReceiverTree(node),
            invokedElem,
            TreePathUtil.enclosingMethod(getCurrentPath()),
            atypeFactory.getProcessingEnv())
        .contains(PurityKind.SIDE_EFFECT_FREE)) {
      // The call runs code that every caller of the enclosing method was required to check.
      return;
    }
    // The callee might inherit its `@SideEffectsOnly` annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(invokedElem);
    if (seOnlyExpressionStrings == null) {
      // The callee has no side-effect annotation, so it might modify arbitrary state.
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return;
    }

    // The callee modifies at most the expressions listed in its own `@SideEffectsOnly` annotation.
    for (JavaExpression expr :
        calleeSideEffectedExpressions(node, invokedElem, seOnlyExpressionStrings)) {
      if (isDisallowedSideEffectedExpression(expr)) {
        disallowedSideEffects.add(IPair.of(node, expr));
      }
    }
  }

  /**
   * Returns true if the given method promises to modify nothing that existed before it was called.
   *
   * @param elt a method or constructor
   * @return true if the given method modifies nothing
   */
  protected boolean modifiesNothing(ExecutableElement elt) {
    if (assumeSideEffectFree || (assumePureGetters && ElementUtils.isGetter(elt))) {
      // The user asked that the method be assumed to modify nothing.
      return true;
    }
    return PurityUtils.isSideEffectFree(checker.getTypeFactory(), elt);
  }

  /**
   * Returns the expressions that the invoked method is permitted to side-effect: the
   * arguments/elements of its {@link SideEffectsOnly} annotation, viewpoint-adapted to the given
   * call site.
   *
   * <p>An expression that denotes an object that {@linkplain #isNewObjectTree the call site
   * allocates} is omitted from the result.
   *
   * @param node a call to a method to which a {@link SideEffectsOnly} annotation applies
   * @param invokedElem the invoked method
   * @param seOnlyExpressionStrings the {@link SideEffectsOnly} expressions that apply to {@code
   *     invokedElem}, indexed by the method whose declaration contains them
   * @return the expressions that the invoked method side-effects, viewpoint-adapted to {@code node}
   */
  protected List<JavaExpression> calleeSideEffectedExpressions(
      MethodInvocationTree node,
      ExecutableElement invokedElem,
      Map<ExecutableElement, List<String>> seOnlyExpressionStrings) {
    List<JavaExpression> result = new ArrayList<>(seOnlyExpressionStrings.size());
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // invoked method, unless the invoked method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      for (String exprString : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `invokedElem`.
          atDeclaration = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, checker);
        } catch (JavaExpressionParseException ex) {
          checker.reportErrorOnce(
              node,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(invokedElem));
          // If an expression cannot be parsed at the call site, the checker cannot tell what the
          // callee modifies.  The error above informs the user; report no further side effect for
          // this call, because none can be determined.
          return Collections.emptyList();
        }
        atDeclaration = normalizeCalleeSideEffectsOnlyExpression(atDeclaration, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        ExpressionTree denotedTree =
            callSiteTree(
                atDeclaration, invokedElem, TreeUtils.getReceiverTree(node), node.getArguments());
        if (denotedTree != null && isNewObjectTree(denotedTree)) {
          // The expression denotes an object that this call site allocates, so no caller can
          // observe a modification of it.
          continue;
        }
        // The receiver and arguments are normalized as `expressionFromTree` normalizes the
        // caller's own expressions.  At a call of the form `super.m()`, the receiver `super`
        // becomes `this`, which denotes the same object; every call on the callee's `this`
        // dispatches virtually, and so does the corresponding call on the caller's `this`.  A call
        // such as `super.pick()` that the caller writes in an argument keeps its `super`, because
        // it dispatches directly.  (`normalizeCalleeSideEffectsOnlyExpression` has already
        // rejected any `super` that the callee's annotation itself contains.)
        result.add(
            atDeclaration.atMethodInvocation(node, JavaExpression::superToThisExceptCallReceivers));
      }
    }
    return result;
  }

  /**
   * Returns the tree at the given call site that the given expression denotes in its entirety: the
   * receiver if the expression is {@code this}, or the corresponding argument if the expression is
   * a formal parameter. Returns null if the expression is neither, or if there is no such tree.
   *
   * <p>A larger expression that merely <em>contains</em> {@code this} or a formal parameter, such
   * as {@code this.f}, has no such tree: {@code this.f} denotes a different object than {@code
   * this} does, and that object might have existed before the call.
   *
   * @param atDeclaration an expression written at the declaration of the invoked method
   * @param invokedElem the invoked method or constructor
   * @param receiverTree the receiver at the call site, or null if there is none
   * @param argTrees the arguments at the call site
   * @return the tree that {@code atDeclaration} denotes at the call site, or null if there is none
   */
  protected static @Nullable ExpressionTree callSiteTree(
      JavaExpression atDeclaration,
      ExecutableElement invokedElem,
      @Nullable ExpressionTree receiverTree,
      List<? extends ExpressionTree> argTrees) {
    if (atDeclaration instanceof ThisReference) {
      return receiverTree;
    }
    if (atDeclaration instanceof FormalParameter formalParameter) {
      // `FormalParameter.getIndex` is 1-based.
      int index = formalParameter.getIndex();
      if (invokedElem.isVarArgs() && index == invokedElem.getParameters().size()) {
        // The last formal parameter of a varargs method may stand for an array that the call site
        // creates out of several arguments, rather than for a single argument expression.  That
        // array is freshly allocated, which `isFreshlyAllocated` recognizes after viewpoint
        // adaptation turns the formal parameter into an `ArrayCreation`.
        return null;
      }
      if (index <= argTrees.size()) {
        return argTrees.get(index - 1);
      }
    }
    return null;
  }

  /**
   * Returns true if the given tree is a {@code new} expression for an object, so its value is an
   * object that the code being checked just created. Modifying such an object is not a side effect
   * that is visible to the caller.
   *
   * <p>This test is made on the tree rather than on the {@link JavaExpression}, because {@link
   * JavaExpression#fromTree} maps such a tree to {@link
   * org.checkerframework.dataflow.expression.Unknown}, which does not record that the object is
   * freshly allocated. A {@code new} expression for an <em>array</em> needs no such treatment:
   * {@code fromTree} maps it to an {@link ArrayCreation}, which {@link #isFreshlyAllocated}
   * recognizes.
   *
   * @param tree an expression tree
   * @return true if the given tree is a {@code new} expression for an object
   */
  protected static boolean isNewObjectTree(ExpressionTree tree) {
    return TreeUtils.withoutParens(tree) instanceof NewClassTree;
  }

  // An enhanced `for` loop and a try-with-resources statement contain calls that appear only after
  // the compiler desugars them.  `visitEnhancedForLoop` and `visitTry` check those calls.  The
  // methods they call are supposed to side effect at most the receiver, so these checks should
  // rarely report anything.
  //
  // One other desugaring introduces an implicit call: string concatenation calls `toString()` on a
  // reference operand.  That call is not checked, so an overriding `toString()` that modifies
  // arbitrary state goes unreported; for example, `String s = "" + f;` in a method annotated
  // `@SideEffectsOnly("this")` runs `f.toString()`.  This matches `PurityChecker`, which also does
  // not treat string concatenation as a call.

  @Override
  public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void aVoid) {
    if (assumeSideEffectFree) {
      // The user asked that every callee be assumed to modify nothing.
      return super.visitEnhancedForLoop(node, aVoid);
    }
    ExpressionTree iterableExpr = node.getExpression();
    TypeMirror iterableType = TreeUtils.typeOf(iterableExpr);
    // A loop over an array calls no method.  A loop over an `Iterable` is compiled to
    //   `Iterator<T> i = expr.iterator(); while (i.hasNext()) { T x = i.next(); ... }`
    // so it calls `iterator()` on `expr`, then `hasNext()` and `next()` on the iterator.
    if (iterableType.getKind() != TypeKind.ARRAY) {
      List<ExecutableElement> iteratorMethods =
          ElementUtils.mostSpecificNoArgumentMethods(
              iterableType, "iterator", checker.getProcessingEnvironment());
      if (iteratorMethods.isEmpty()) {
        checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", "iterator");
        return super.visitEnhancedForLoop(node, aVoid);
      }
      // The method that javac's resolution chooses, which determines the type of the iterator.
      ExecutableElement iteratorMethod = iteratorMethods.get(0);
      reportUnparseableSideEffectsOnly(node, iteratorMethods);
      // A `new` expression has no `JavaExpression` representation, but the object it creates is
      // one that no caller can refer to, which is what a null receiver denotes.
      checkImplicitCall(
          node,
          withoutBlockedDefaultMethods(iterableType, iteratorMethods, "iterator"),
          isNewObjectTree(iterableExpr) ? null : expressionFromTree(iterableExpr),
          iterableType);
      // The receiver of `hasNext()` and `next()` is the iterator.  Only the compiler-generated
      // variable `i` refers to the iterator, and `iterator()` is assumed to return a new object, so
      // no caller can observe a modification of the iterator itself, such as advancing it.  A null
      // receiver denotes such an object.  Anything else that `hasNext()` or `next()` modifies is
      // still checked.
      // javac's translation (JLS 14.14.2), like the CFG, calls `Iterator.hasNext()` and
      // `Iterator.next()`.  This check instead uses the methods of the type that `iterator()`
      // returns, which dispatch reaches at run time, because their specifications can reveal more
      // side effects.  For example, `@SideEffectsOnly("this.backing")` on an override of `next()`
      // reveals a modification of `this.backing`, which might be an object that existed before the
      // loop.  `Iterator.next()`'s `@SideEffectsOnly("this")` hides that modification, because no
      // caller can observe a modification of the new iterator.
      // For a raw receiver, the member's return type is erased (JLS 4.8), which would lose the
      // bounds of a class type parameter such as `I` in `class C<I extends Iterator<String> &
      // Special>`, whose `iterator()` returns `I`.  The object that `iterator()` returns is still
      // an `I`, so use the declared return type, whose bounds reveal the methods that dispatch
      // reaches.
      TypeMirror iteratorType =
          TypesUtils.isRawCall(iterableType, iteratorMethod, checker.getProcessingEnvironment())
              ? iteratorMethod.getReturnType()
              : TypesUtils.substituteMethodReturnType(
                  iteratorMethod, iterableType, checker.getProcessingEnvironment());
      for (String iteratorMethodName : new String[] {"hasNext", "next"}) {
        // If the iterator's type inherits several abstract declarations of the method, such as
        // `Iterator<Object>.next()` and an unrelated interface's `String next()`, then the method
        // that runs overrides each of them, so the check uses the contract of each of them.
        List<ExecutableElement> iteratorElems =
            ElementUtils.mostSpecificNoArgumentMethods(
                iteratorType, iteratorMethodName, checker.getProcessingEnvironment());
        // The method that javac's resolution chooses.
        ExecutableElement iteratorElem = iteratorElems.isEmpty() ? null : iteratorElems.get(0);
        // A default method that resolution chose never runs if a class declares an abstract
        // method that the default method cannot implement:  every concrete subclass must implement
        // that abstract method, and the implementation overrides the default method too.  So treat
        // such a default method like an abstract one.
        boolean resolvedMayNotRun =
            iteratorElem != null
                && (iteratorElem.getModifiers().contains(Modifier.ABSTRACT)
                    || isDefaultMethodBlockedByAbstractClassMethod(
                        iteratorType, iteratorElem, iteratorMethodName));
        if (resolvedMayNotRun
            && someSupertypeClassMethodModifiesNothing(iteratorType, iteratorMethodName)) {
          // The method that runs is a method that a class declares, or it overrides that method,
          // and the override check makes it obey that method's contract.  If that method modifies
          // nothing, so does the method that runs, even if resolution chose another one, such as a
          // default method with a more specific return type.
          // A method that an interface declares gives no such guarantee:  the method that runs
          // might be inherited from a superclass that does not implement the interface, and no
          // override check relates the two methods.
          // Still report a malformed contract, as checkImplicitCall does.
          reportUnparseableSideEffectsOnly(node, iteratorElems);
          continue;
        }
        if (iteratorElem == null
            || (!anyHasSideEffectContract(iteratorElems) && resolvedMayNotRun)) {
          // The abstract (or blocked default) methods that resolution found might have no
          // side-effect contract even though a method that they override does.  For example, the
          // iterator's type might override `next()` without a side-effect annotation, or it might
          // extend both `Iterator<Object>` and an unrelated interface that declares an unannotated
          // `String next()`.  The method that runs overrides the method of the declared return type
          // of
          // `iterator()`, and `Iterator`'s method, so it obeys their contracts.  Prefer the
          // declared return type's method, whose contract may be more specific than `Iterator`'s,
          // which is the contract of the call that javac's translation makes.
          // A concrete method (including a default method) that resolution chose might be the
          // method that runs, such as an unannotated `next()` that the iterator's class inherits
          // from a superclass that does not implement `Iterator`.  No override check relates it to
          // `Iterator.next()`, so its own (unknown) contract is used.
          // First, prefer the contracts other than `Iterator`'s that supertypes of the substituted
          // iterator type declare.  The declared return type of `iterator()` might be a type
          // variable whose bound does not reveal them, as for `I` in `Source<I extends
          // Iterator<Object>>` when the iterator's type is `Source<Both>`.  The method that runs
          // obeys every one of those contracts, so check each of them.
          List<ExecutableElement> substitutedElems =
              supertypeMethodsWithSideEffectsOnly(iteratorType, iteratorMethodName);
          List<ExecutableElement> declaredElems =
              !substitutedElems.isEmpty()
                  ? substitutedElems
                  : ElementUtils.mostSpecificNoArgumentMethods(
                      iteratorMethod.getReturnType(),
                      iteratorMethodName,
                      checker.getProcessingEnvironment());
          if (anyHasSideEffectContract(declaredElems)) {
            iteratorElems = declaredElems;
          } else {
            ExecutableElement interfaceElem = iteratorInterfaceMethod(iteratorMethodName);
            iteratorElems =
                interfaceElem == null
                    ? Collections.emptyList()
                    : Collections.singletonList(interfaceElem);
          }
        }
        if (iteratorElems.isEmpty()) {
          checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", iteratorMethodName);
        } else {
          reportUnparseableSideEffectsOnly(node, iteratorElems);
          checkImplicitCall(
              node,
              withoutBlockedDefaultMethods(iteratorType, iteratorElems, iteratorMethodName),
              null,
              iteratorType);
        }
      }
    }
    return super.visitEnhancedForLoop(node, aVoid);
  }

  /**
   * Returns true if {@code method} is a default method that never runs on a value of type {@code
   * type}, because some supertype of {@code type} that is a class declares an abstract method named
   * {@code methodName} that takes no arguments. Every concrete subclass must implement that
   * abstract method, and the implementation overrides {@code method}.
   *
   * @param type a type
   * @param method a method that resolution chose for a call named {@code methodName} on a receiver
   *     of type {@code type}
   * @param methodName the name of {@code method}
   * @return true if {@code method} is a default method that an abstract method of a class blocks
   */
  protected boolean isDefaultMethodBlockedByAbstractClassMethod(
      TypeMirror type, ExecutableElement method, String methodName) {
    if (!method.getModifiers().contains(Modifier.DEFAULT)) {
      return false;
    }
    for (ExecutableElement m : supertypeMethods(type, methodName)) {
      TypeElement declaringType = ElementUtils.enclosingTypeElement(m);
      if (m.getModifiers().contains(Modifier.ABSTRACT)
          && declaringType != null
          && !declaringType.getKind().isInterface()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given method has a side-effect contract: it is assumed or annotated to
   * modify nothing, or a {@link SideEffectsOnly} annotation applies to it.
   *
   * @param elt a method
   * @return true if the given method has a side-effect contract
   */
  protected boolean hasSideEffectContract(ExecutableElement elt) {
    return modifiesNothing(elt)
        || checker.getTypeFactory().getSideEffectsOnlyExpressionMap(elt) != null;
  }

  /**
   * Returns true if some supertype of {@code type} (including {@code type} itself) is a class that
   * declares a public or protected instance method that is named {@code methodName}, takes no
   * arguments, and modifies nothing. The method that runs for a no-argument call named {@code
   * methodName} on a value of type {@code type} is every such method or overrides it.
   *
   * @param type a type
   * @param methodName the name of a method
   * @return true if some supertype of {@code type} is a class that declares a public or protected
   *     instance method that is named {@code methodName}, takes no arguments, and modifies nothing
   */
  protected boolean someSupertypeClassMethodModifiesNothing(TypeMirror type, String methodName) {
    for (ExecutableElement m : supertypeMethods(type, methodName)) {
      TypeElement declaringType = ElementUtils.enclosingTypeElement(m);
      if (declaringType != null && !declaringType.getKind().isInterface() && modifiesNothing(m)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the public or protected instance methods that some supertype of {@code type} (including
   * {@code type} itself) declares, that are named {@code methodName}, and that take no arguments. A
   * method declared in a subtype of {@code type} that takes no arguments and is named {@code
   * methodName} overrides every such method.
   *
   * @param type a type
   * @param methodName the name of a method
   * @return the public or protected instance methods of the supertypes of {@code type} that are
   *     named {@code methodName} and take no arguments, starting with those of the most specific
   *     types
   */
  protected List<ExecutableElement> supertypeMethods(TypeMirror type, String methodName) {
    ProcessingEnvironment env = checker.getProcessingEnvironment();
    TypeMirror upperBound = TypesUtils.upperBoundForMemberLookup(type);
    List<TypeMirror> bounds = new ArrayList<>();
    if (upperBound.getKind() == TypeKind.INTERSECTION) {
      bounds.addAll(((IntersectionType) upperBound).getBounds());
    } else {
      bounds.add(upperBound);
    }
    List<ExecutableElement> result = new ArrayList<>();
    for (TypeMirror bound : bounds) {
      if (bound.getKind() != TypeKind.DECLARED) {
        continue;
      }
      TypeElement boundElt = (TypeElement) ((DeclaredType) bound).asElement();
      for (TypeElement supertype : ElementUtils.getAllSupertypes(boundElt, env)) {
        for (ExecutableElement m : ElementFilter.methodsIn(supertype.getEnclosedElements())) {
          Set<Modifier> modifiers = m.getModifiers();
          if (m.getSimpleName().contentEquals(methodName)
              && m.getParameters().isEmpty()
              && !modifiers.contains(Modifier.STATIC)
              && (modifiers.contains(Modifier.PUBLIC) || modifiers.contains(Modifier.PROTECTED))
              && !result.contains(m)) {
            result.add(m);
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns the methods that some supertype of {@code type} declares, as {@link #supertypeMethods}
   * finds them, to which a {@link SideEffectsOnly} annotation of a method other than a method of
   * {@code java.util.Iterator} applies. A method that overrides all of them obeys all of their
   * contracts, so a caller must check each of them: one contract might hide an effect that another
   * contract reveals.
   *
   * @param type a type
   * @param methodName the name of a method
   * @return the methods of the supertypes of {@code type} to which a {@code SideEffectsOnly}
   *     annotation of a method other than a method of {@code java.util.Iterator} applies; empty if
   *     there are none
   */
  protected List<ExecutableElement> supertypeMethodsWithSideEffectsOnly(
      TypeMirror type, String methodName) {
    List<ExecutableElement> result = new ArrayList<>();
    for (ExecutableElement m : supertypeMethods(type, methodName)) {
      Map<ExecutableElement, List<String>> seOnlyMap =
          checker.getTypeFactory().getSideEffectsOnlyExpressionMap(m);
      if (seOnlyMap == null) {
        continue;
      }
      for (ExecutableElement annotated : seOnlyMap.keySet()) {
        TypeElement declaringType = ElementUtils.enclosingTypeElement(annotated);
        if (declaringType != null
            && !declaringType.getQualifiedName().contentEquals("java.util.Iterator")) {
          result.add(m);
          break;
        }
      }
    }
    return result;
  }

  /**
   * Returns true if any of the given methods has a side-effect contract, as determined by {@link
   * #hasSideEffectContract}.
   *
   * @param elts methods
   * @return true if any of the given methods has a side-effect contract
   */
  protected boolean anyHasSideEffectContract(List<ExecutableElement> elts) {
    for (ExecutableElement elt : elts) {
      if (hasSideEffectContract(elt)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the no-argument method of {@code java.util.Iterator} with the given name, or null if
   * there is no such method.
   *
   * @param methodName the name of a method of {@code java.util.Iterator}
   * @return the method of {@code java.util.Iterator} with the given name, or null
   */
  protected @Nullable ExecutableElement iteratorInterfaceMethod(String methodName) {
    TypeElement iteratorElt =
        checker.getProcessingEnvironment().getElementUtils().getTypeElement("java.util.Iterator");
    if (iteratorElt == null) {
      return null;
    }
    return ElementUtils.resolveNoArgumentCall(
        iteratorElt.asType(), methodName, checker.getProcessingEnvironment());
  }

  @Override
  public Void visitTry(TryTree node, Void aVoid) {
    if (assumeSideEffectFree) {
      // The user asked that every callee be assumed to modify nothing.
      return super.visitTry(node, aVoid);
    }
    for (Tree resource : node.getResources()) {
      // Each resource's `close()` method is called when the block exits, unless the resource is
      // null (JLS 14.20.3.1).  Its initializer is checked by `super.visitTry`.
      if (TreeUtils.isDefinitelyNullResource(resource)) {
        continue;
      }
      JavaExpression resourceExpr;
      if (resource instanceof VariableTree variableTree) {
        resourceExpr = JavaExpression.fromVariableTree(variableTree);
      } else {
        resourceExpr = expressionFromTree((ExpressionTree) resource);
      }
      TypeMirror resourceType = TreeUtils.typeOf(resource);
      List<ExecutableElement> closeMethods =
          ElementUtils.mostSpecificNoArgumentMethods(
              resourceType, "close", checker.getProcessingEnvironment());
      if (closeMethods.isEmpty()) {
        checker.reportErrorOnce(resource, "purity.unknown.sideeffectsonly", "close");
      } else {
        reportUnparseableSideEffectsOnly(resource, closeMethods);
        checkImplicitCall(
            resource,
            withoutBlockedDefaultMethods(resourceType, closeMethods, "close"),
            resourceExpr,
            resourceType);
      }
    }
    return super.visitTry(node, aVoid);
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, where the invoked
   * method might be any of several declarations, and records any side effect of it that is beyond
   * what the {@link SideEffectsOnly} annotation of the method being checked permits.
   *
   * <p>The method that runs overrides each of the declarations, so it obeys the contract of each of
   * them. If a class declares one of them and that declaration modifies nothing, then the call
   * modifies nothing. If a class declares one of them and the {@link SideEffectsOnly} annotation of
   * the method being checked covers everything that the contract of that declaration permits (see
   * {@link #isCoveredImplicitCall}), then the call's side effects are permitted. A declaration in
   * an interface gives no such guarantee: the method that runs might be inherited from a superclass
   * that does not implement the interface, and no override check relates the two methods.
   * Otherwise, this method checks each declaration that has a side-effect contract, so that no
   * contract hides an effect that another contract reveals. If some declaration (in a class or in an
   * interface) has no contract, then the call might modify arbitrary state, even if another
   * declaration has a contract: the method that runs might be inherited from a superclass whose
   * override check relates it only to the declaration without a contract. In every case, an
   * expression in any declaration's contract that cannot be parsed is reported.
   *
   * <p>A caller should omit a default method that never runs (see {@link
   * #withoutBlockedDefaultMethods}), so that its contract does not count. The caller should first
   * call {@link #reportUnparseableSideEffectsOnly}, so that a malformed contract of the omitted
   * method is still reported.
   *
   * <p>This check is conservative: it does not intersect the contracts. If two contracts permit
   * modifying different expressions, such as {@code State.a} and {@code State.b}, then it reports
   * both of them even though the method that runs may modify only an object that both expressions
   * reach. The two expressions might be aliased, and this check has no alias information that would
   * prove otherwise.
   *
   * @param node the tree to report an error at
   * @param declarations the declarations that the implicit call might invoke, as returned by {@link
   *     ElementUtils#mostSpecificNoArgumentMethods}; non-empty
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   * @param receiverType the type of the receiver of the call
   */
  protected void checkImplicitCall(
      Tree node,
      List<ExecutableElement> declarations,
      @Nullable JavaExpression receiver,
      TypeMirror receiverType) {
    // Report a malformed contract even if another declaration's contract permits the call's side
    // effects.  The malformed contract might come from a declaration that is not being compiled,
    // whose annotation is checked nowhere else.
    reportUnparseableSideEffectsOnly(node, declarations);
    for (ExecutableElement declaration : declarations) {
      TypeElement declaringType = ElementUtils.enclosingTypeElement(declaration);
      if (declaringType != null
          && !declaringType.getKind().isInterface()
          && (modifiesNothing(declaration)
              || isCoveredImplicitCall(declaration, receiver, receiverType))) {
        return;
      }
    }
    // A declaration without a contract might be the only one that an override check relates to the
    // method that runs, so it is reported even if another declaration has a contract.  It is
    // reported once, as for the first such declaration.
    @Nullable ExecutableElement uncontracted = null;
    for (ExecutableElement declaration : declarations) {
      if (hasSideEffectContract(declaration)) {
        checkImplicitCall(node, declaration, receiver, receiverType);
      } else if (uncontracted == null) {
        uncontracted = declaration;
      }
    }
    if (uncontracted != null) {
      // This reports that the call might modify arbitrary state.
      checkImplicitCall(node, uncontracted, receiver, receiverType);
    }
  }

  /**
   * Returns the given declarations, omitting each default method that never runs on a value of type
   * {@code type}, as {@link #isDefaultMethodBlockedByAbstractClassMethod} determines. Returns
   * {@code declarations} itself if that would omit all of them.
   *
   * @param type the type of the receiver of an implicit call
   * @param declarations the declarations that the implicit call might invoke, as returned by {@link
   *     ElementUtils#mostSpecificNoArgumentMethods}
   * @param methodName the name of the implicitly invoked method
   * @return the declarations that might run, or {@code declarations} if none of them might
   */
  protected List<ExecutableElement> withoutBlockedDefaultMethods(
      TypeMirror type, List<ExecutableElement> declarations, String methodName) {
    List<ExecutableElement> result = new ArrayList<>(declarations.size());
    for (ExecutableElement declaration : declarations) {
      if (!isDefaultMethodBlockedByAbstractClassMethod(type, declaration, methodName)) {
        result.add(declaration);
      }
    }
    return result.isEmpty() ? declarations : result;
  }

  /**
   * Reports {@code purity.unparseable.sideeffectsonly} at {@code node} for each expression in the
   * {@link SideEffectsOnly} contract of any of the given declarations that cannot be parsed. This
   * reports the same error that {@link #checkImplicitCall(Tree, ExecutableElement, JavaExpression,
   * TypeMirror)} reports for such an expression, and {@code reportErrorOnce} reports it only once.
   * The error names the method whose annotation contains the expression, so it is reported only
   * once even if several declarations inherit that annotation.
   *
   * @param node the tree to report an error at
   * @param declarations the declarations that an implicit call might invoke
   */
  protected void reportUnparseableSideEffectsOnly(Tree node, List<ExecutableElement> declarations) {
    for (ExecutableElement declaration : declarations) {
      if (modifiesNothing(declaration)) {
        // checkImplicitCall(Tree, ExecutableElement, JavaExpression, TypeMirror) does not parse the
        // contract.
        continue;
      }
      Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
          checker.getTypeFactory().getSideEffectsOnlyExpressionMap(declaration);
      if (seOnlyExpressionStrings == null) {
        continue;
      }
      for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
        ExecutableElement declaringMethod = entry.getKey();
        for (String exprString : entry.getValue()) {
          try {
            StringToJavaExpression.atMethodDecl(exprString, declaringMethod, checker);
          } catch (JavaExpressionParseException ex) {
            checker.reportErrorOnce(
                node,
                "purity.unparseable.sideeffectsonly",
                exprString,
                ElementUtils.getSimpleDescription(declaringMethod));
          }
        }
      }
    }
  }

  /**
   * Returns true if the {@link SideEffectsOnly} annotation of the method being checked covers every
   * expression that the contract of the given declaration permits an implicit call on the given
   * receiver to modify. Then the call's side effects are permitted, because the method that runs
   * obeys that contract. Reports no error.
   *
   * <p>An expression counts as covered only if it is listed in the annotation of the method being
   * checked or reached through one of the listed expressions, or if it cannot be modified at all.
   * An expression that is dismissed because it denotes an object that no caller can refer to, such
   * as the receiver {@code this} of a call whose receiver is null or a freshly allocated object,
   * does not count: another declaration's contract might reveal that the call modifies an object
   * reached through that object, which might have existed before the call.
   *
   * @param declaration a declaration that the implicit call might invoke
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to
   * @param receiverType the type of the receiver of the call
   * @return true if the annotation of the method being checked covers everything that {@code
   *     declaration}'s contract permits the call to modify
   */
  protected boolean isCoveredImplicitCall(
      ExecutableElement declaration, @Nullable JavaExpression receiver, TypeMirror receiverType) {
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        checker.getTypeFactory().getSideEffectsOnlyExpressionMap(declaration);
    if (seOnlyExpressionStrings == null) {
      return false;
    }
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      ExecutableElement declaringMethod = entry.getKey();
      for (String exprString : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          atDeclaration = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, checker);
        } catch (JavaExpressionParseException ex) {
          return false;
        }
        // As in `normalizeCalleeSideEffectsOnlyExpression`, but without reporting an error.
        atDeclaration = JavaExpression.superToThisExceptCallReceivers(atDeclaration);
        if (atDeclaration.containsOfClass(SuperReference.class)) {
          return false;
        }
        TypeMirror type = typeAsMemberOfReceiver(atDeclaration, declaringMethod, receiverType);
        if (receiver == null && atDeclaration.containsOfClass(ThisReference.class)) {
          if (!isModifiableImplicitCallEffect(atDeclaration, type)) {
            // The value is immutable, such as a `String` that `this.token()` returns, regardless of
            // what `this` is.
            continue;
          }
          // The expression is, or is reached through, an object that no caller can refer to.
          return false;
        }
        JavaExpression atCallSite =
            receiver == null ? atDeclaration : withReceiver(atDeclaration, receiver);
        if (isModifiableImplicitCallEffect(atCallSite, type)
            && !isCoveredByAnnotation(atCallSite)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, and records any
   * side effect of it that is beyond what the {@link SideEffectsOnly} annotation of the method
   * being checked permits.
   *
   * @param node the tree to report an error at
   * @param invokedElem the implicitly invoked method or constructor, which takes no arguments
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   */
  protected void checkImplicitCall(
      Tree node, ExecutableElement invokedElem, @Nullable JavaExpression receiver) {
    checkImplicitCall(node, invokedElem, receiver, receiver == null ? null : receiver.getType());
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, as {@link
   * #checkImplicitCall(Tree, ExecutableElement, JavaExpression)} does, where the type of the
   * receiver is known even if no expression denotes the receiver.
   *
   * @param node the tree to report an error at
   * @param invokedElem the implicitly invoked method or constructor, which takes no arguments
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   * @param receiverType the type of the receiver of the call, whose type arguments determine the
   *     types of the expressions in the contract; or null if it is unknown
   */
  protected void checkImplicitCall(
      Tree node,
      ExecutableElement invokedElem,
      @Nullable JavaExpression receiver,
      @Nullable TypeMirror receiverType) {
    if (modifiesNothing(invokedElem)) {
      return;
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // The callee might inherit its `@SideEffectsOnly` annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(invokedElem);
    if (seOnlyExpressionStrings == null) {
      // The callee has no side-effect annotation, so it might modify arbitrary state.
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return;
    }

    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // invoked method, unless the invoked method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      for (String exprString : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          // An expression is parsed in the scope of the method that declares it, which is not
          // necessarily the scope of `invokedElem`.
          atDeclaration = StringToJavaExpression.atMethodDecl(exprString, declaringMethod, checker);
        } catch (JavaExpressionParseException ex) {
          checker.reportErrorOnce(
              node,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(declaringMethod));
          return;
        }
        atDeclaration = normalizeCalleeSideEffectsOnlyExpression(atDeclaration, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return;
        }
        TypeMirror type = typeAsMemberOfReceiver(atDeclaration, declaringMethod, receiverType);
        JavaExpression atCallSite;
        if (receiver == null) {
          if (atDeclaration instanceof ThisReference) {
            // The expression is the object that no caller can refer to, so modifying it is not a
            // side effect that is visible to the caller.
            continue;
          }
          if (atDeclaration.containedOfClass(ThisReference.class) != null) {
            if (!isModifiableImplicitCallEffect(atDeclaration, type)) {
              // The value is immutable, such as a `String` that `this.token()` returns, regardless
              // of what `this` is.
              continue;
            }
            // The expression is reached through the object that no caller can refer to.  That
            // object is not nameable here, so the expression cannot be viewpoint-adapted; and its
            // value may be an object that existed before the call, so it cannot be dismissed as
            // unobservable either.
            checker.reportErrorOnce(
                node,
                "purity.unknown.sideeffectsonly",
                ElementUtils.getSimpleDescription(invokedElem));
            return;
          }
          // The expression mentions no `this`, so viewpoint adaptation would not change it.
          atCallSite = atDeclaration;
        } else {
          atCallSite = withReceiver(atDeclaration, receiver);
        }
        if (isModifiableImplicitCallEffect(atCallSite, type)
            && !isFreshlyAllocated(atCallSite)
            && !isCoveredByAnnotation(atCallSite)) {
          disallowedSideEffects.add(IPair.of(node, atCallSite));
        }
      }
    }
  }

  /**
   * Returns true if the value of the given expression, which the contract of an implicitly invoked
   * method permits the call to modify, might be modifiable by other code.
   *
   * <p>This differs from {@link JavaExpression#isModifiableByOtherCode()} in two ways:
   *
   * <ul>
   *   <li>For a method call, that method returns false if the call's receiver and arguments are
   *       unmodifiable, even though the method might return a mutable object, as a static getter
   *       that returns a global list does. So, a method call's value is considered unmodifiable
   *       only if its type is immutable.
   *   <li>For a final field, that method returns true if the receiver's type is mutable, even if
   *       the field's type is immutable. A final field whose type is immutable, such as a {@code
   *       static final String} field, is considered unmodifiable.
   * </ul>
   *
   * <p>If the type of a method call or field is a type variable, such as {@code T} in {@code <T
   * extends String> T m()}, then the type variable's bound determines whether it is immutable.
   *
   * @param expr an expression that an implicit call's contract permits the call to modify, written
   *     at the call site; or, if no expression denotes the call's receiver, written at the
   *     declaration
   * @param type the type of {@code expr}, as computed by {@link #typeAsMemberOfReceiver}
   * @return true if the value of {@code expr} might be modifiable by other code
   */
  protected boolean isModifiableImplicitCallEffect(JavaExpression expr, TypeMirror type) {
    boolean isMethodCall = expr instanceof MethodCall;
    if (!isMethodCall && !(expr instanceof FieldAccess fieldAccess && fieldAccess.isFinal())) {
      return expr.isModifiableByOtherCode();
    }
    // The erasure of a type variable is the erasure of its leftmost bound.
    Types types = checker.getProcessingEnvironment().getTypeUtils();
    if (TypesUtils.isImmutableTypeInJdk(types.erasure(type))) {
      return false;
    }
    return isMethodCall || expr.isModifiableByOtherCode();
  }

  /**
   * Returns the type of the given expression, where the type of an instance method call or instance
   * field access is computed as a member of its receiver's type. For example, if {@code
   * TokenIterator<T>} declares {@code T token()}, then the type of {@code this.token()} is {@code
   * String} if the type of {@code this} is {@code TokenIterator<String>}. By contrast, {@link
   * JavaExpression#getType} returns {@code T} for an expression that was parsed at a declaration in
   * {@code TokenIterator}, even after viewpoint adaptation.
   *
   * <p>The receiver's type is not the type of an enclosing instance such as {@code Outer.this},
   * even if the receiver's class extends {@code Outer}. The type of an enclosing instance is the
   * type that the {@link ThisReference} records, in which the type parameters of {@code Outer} are
   * not instantiated.
   *
   * @param expr an expression, written at the declaration of {@code declaringMethod}
   * @param declaringMethod the method whose contract contains {@code expr}
   * @param receiverType the type of the receiver of a call to {@code declaringMethod}, or null to
   *     use the type that the {@link ThisReference} records
   * @return the type of the given expression
   */
  private TypeMirror typeAsMemberOfReceiver(
      JavaExpression expr, ExecutableElement declaringMethod, @Nullable TypeMirror receiverType) {
    if (expr instanceof ThisReference && receiverType != null) {
      // Compare to the class that declares the method, not to the receiver's class, which might be
      // a subclass that is not nested in the enclosing class.
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(declaringMethod);
      if (declaringClass != null
          && !isPossiblyEnclosingInstance(expr.getType(), declaringClass.asType())) {
        return receiverType;
      }
    }
    if (expr instanceof MethodCall methodCall && !ElementUtils.isStatic(methodCall.getElement())) {
      return TypesUtils.substituteMethodReturnType(
          methodCall.getElement(),
          typeAsMemberOfReceiver(methodCall.getReceiver(), declaringMethod, receiverType),
          checker.getProcessingEnvironment());
    }
    if (expr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      return TypesUtils.substituteFieldType(
          fieldAccess.getField(),
          typeAsMemberOfReceiver(fieldAccess.getReceiver(), declaringMethod, receiverType),
          checker.getProcessingEnvironment());
    }
    return expr.getType();
  }

  /**
   * Returns the given expression with every use of {@code this} replaced by the given receiver.
   * This is viewpoint adaptation for a call that takes no arguments, so no formal parameter needs
   * to be replaced.
   *
   * @param expr an expression written at a method's declaration
   * @param receiver the receiver of a call to that method
   * @return the expression, written at the call site
   */
  protected static JavaExpression withReceiver(JavaExpression expr, JavaExpression receiver) {
    if (!expr.containsOfClass(ThisReference.class)) {
      return expr;
    }
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
            return receiver;
          }
        };
    return converter.convert(expr);
  }

  /**
   * Returns the no-argument method with the given name that a call on an expression of the given
   * type invokes, or null if there is no such method.
   *
   * @param receiverType the type of the receiver of the call
   * @param methodName the name of the method
   * @return the invoked method, or null if the type has no such method
   * @deprecated use {@link ElementUtils#resolveNoArgumentCall}
   */
  @Deprecated // 2026-10-27
  protected @Nullable ExecutableElement noArgumentMethod(
      TypeMirror receiverType, String methodName) {
    return ElementUtils.resolveNoArgumentCall(
        receiverType, methodName, checker.getProcessingEnvironment());
  }

  @Override
  public Void visitNewClass(NewClassTree node, Void aVoid) {
    ExecutableElement constructorElt = TreeUtils.elementFromUse(node);
    if (constructorElt == null) {
      return super.visitNewClass(node, aVoid);
    }
    if (modifiesNothing(constructorElt)) {
      return super.visitNewClass(node, aVoid);
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // A constructor overrides nothing, so it cannot inherit a `@SideEffectsOnly` annotation, and
    // `getDeclAnnotation` finds every annotation that applies to it.
    AnnotationMirror seOnlyAnnotation =
        atypeFactory.getDeclAnnotation(constructorElt, SideEffectsOnly.class);
    if (seOnlyAnnotation == null) {
      // The constructor has no side-effect annotation, so it might modify arbitrary state.
      checker.reportErrorOnce(
          node,
          "purity.unknown.sideeffectsonly",
          ElementUtils.getSimpleDescription(constructorElt));
      return super.visitNewClass(node, aVoid);
    }

    // The constructor modifies at most the expressions listed in its own `@SideEffectsOnly`
    // annotation.
    for (JavaExpression expr :
        constructorSideEffectedExpressions(node, constructorElt, seOnlyAnnotation)) {
      if (isDisallowedSideEffectedExpression(expr)) {
        disallowedSideEffects.add(IPair.of(node, expr));
      }
    }
    return super.visitNewClass(node, aVoid);
  }

  /**
   * Returns the expressions that the invoked constructor side-effects: the arguments/elements of
   * its {@link SideEffectsOnly} annotation, viewpoint-adapted to the given call site.
   *
   * <p>The expression {@code this} is omitted from the result. In a constructor's annotation,
   * {@code this} is the object being constructed, which did not exist before the call, so modifying
   * it is not a side effect that is visible to the caller. A larger expression that merely
   * <em>contains</em> {@code this}, such as {@code this.f}, gets no such exemption: its value might
   * be an object that existed before the call, as it does for a constructor whose body contains
   * {@code this.f = p;} where {@code p} is a formal parameter.
   *
   * <p>An expression that denotes an object that {@linkplain #isNewObjectTree the call site
   * allocates} is also omitted.
   *
   * <p>If an expression cannot be parsed, this reports {@code purity.unparseable.sideeffectsonly}
   * and returns an empty list, just as {@link #calleeSideEffectedExpressions} does.
   *
   * @param node a call to a constructor that is annotated with {@link SideEffectsOnly}
   * @param constructorElt the invoked constructor
   * @param seOnlyAnnotation the invoked constructor's {@link SideEffectsOnly} annotation
   * @return the expressions that the invoked constructor side-effects, viewpoint-adapted to {@code
   *     node}
   */
  protected List<JavaExpression> constructorSideEffectedExpressions(
      NewClassTree node, ExecutableElement constructorElt, AnnotationMirror seOnlyAnnotation) {
    List<String> exprStrings =
        checker.getTypeFactory().getSideEffectsOnlyExpressions(seOnlyAnnotation);
    List<JavaExpression> result = new ArrayList<>(exprStrings.size());
    for (String exprString : exprStrings) {
      JavaExpression atDeclaration;
      try {
        atDeclaration = StringToJavaExpression.atMethodDecl(exprString, constructorElt, checker);
      } catch (JavaExpressionParseException ex) {
        checker.reportErrorOnce(
            node,
            "purity.unparseable.sideeffectsonly",
            exprString,
            ElementUtils.getSimpleDescription(constructorElt));
        return Collections.emptyList();
      }
      atDeclaration = normalizeCalleeSideEffectsOnlyExpression(atDeclaration, node, constructorElt);
      if (atDeclaration == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      if (atDeclaration instanceof ThisReference) {
        // The expression is the object under construction, which no caller can refer to, so
        // modifying it is not a side effect that is visible to the caller.
        continue;
      }
      if (atDeclaration.containedOfClass(ThisReference.class) != null) {
        // The expression is reached through the object under construction.  That object is not
        // nameable at the call site, so the expression cannot be viewpoint-adapted; and its value
        // may be an object that existed before the call, so it cannot be dismissed as unobservable
        // either.
        checker.reportErrorOnce(
            node,
            "purity.unknown.sideeffectsonly",
            ElementUtils.getSimpleDescription(constructorElt));
        return Collections.emptyList();
      }
      // The receiver is null because the code above has already handled every expression that
      // mentions the constructor's `this`.
      ExpressionTree denotedTree =
          callSiteTree(atDeclaration, constructorElt, null, node.getArguments());
      if (denotedTree != null && isNewObjectTree(denotedTree)) {
        // The expression denotes an object that this call site allocates, so no caller can observe
        // a modification of it.
        continue;
      }
      result.add(atDeclaration.atConstructorInvocation(node));
    }
    return result;
  }

  /**
   * Returns true if the given expression is a side-effected expression beyond what is listed in the
   * {@link SideEffectsOnly} annotation. That is, all of the following hold:
   *
   * <ul>
   *   <li>The expression's value is modifiable by other code.
   *   <li>The expression is not {@linkplain #isFreshlyAllocated null or an object that the method
   *       being checked created}.
   *   <li>The expression is not {@linkplain #isCoveredByAnnotation covered} by the {@link
   *       SideEffectsOnly} annotation.
   * </ul>
   *
   * <p>Use this for an expression whose <em>value</em> is mutated, such as an expression that a
   * callee modifies (e.g., one of the arguments). For an expression that is <em>assigned to</em>,
   * use {@link #isDisallowedAssignmentTarget}.
   *
   * @param expr the expression to check for side-effecting
   * @return true if the given expression is a side-effected expression beyond what is listed in the
   *     {@link SideEffectsOnly} annotation
   */
  protected boolean isDisallowedSideEffectedExpression(JavaExpression expr) {
    return expr.isModifiableByOtherCode()
        && !isFreshlyAllocated(expr)
        && !isCoveredByAnnotation(expr);
  }

  /**
   * Returns true if assigning to the given expression is a side effect beyond what is listed in the
   * {@link SideEffectsOnly} annotation. That is, all of the following hold:
   *
   * <ul>
   *   <li>The expression is assignable by other code; equivalently, the assignment is visible
   *       outside the method being checked. (Assigning to a local variable is not.)
   *   <li>The expression is not {@linkplain #isPartOfFreshlyAllocated part of an object that the
   *       method being checked created}.
   *   <li>The expression is not {@linkplain #isCoveredByAnnotation covered} by the {@link
   *       SideEffectsOnly} annotation.
   * </ul>
   *
   * @param expr the expression that is assigned to
   * @return true if assigning to the given expression is a side effect beyond what is listed in the
   *     {@link SideEffectsOnly} annotation
   */
  protected boolean isDisallowedAssignmentTarget(JavaExpression expr) {
    return expr.isAssignableByOtherCode()
        && !isPartOfFreshlyAllocated(expr)
        && !isCoveredByAnnotation(expr);
  }

  /**
   * Returns true if the given expression always evaluates to {@code null} or to an object that the
   * method being checked created: an array creation expression, or a local variable that always
   * holds {@code null} or such an object. The object did not exist before the call, so modifying it
   * is not a side effect that is visible to the caller.
   *
   * <p>If the object escapes -- if the method stores it into pre-existing state -- then that store
   * is itself a side effect, which is reported unless the annotation covers it. If it is covered,
   * then so is every modification of the object, because the object is then reached through a
   * listed expression.
   *
   * <p>A {@code new} expression for an object, rather than for an array, has no {@link
   * JavaExpression} representation; see {@link #isNewObjectTree}.
   *
   * @param expr an expression
   * @return true if the given expression evaluates to {@code null} or to an object that this method
   *     created
   */
  protected boolean isFreshlyAllocated(JavaExpression expr) {
    if (expr instanceof ArrayCreation) {
      // The expression is an array that the code being checked creates: either a `new` expression
      // for an array, or the array that a call site builds out of the arguments to a varargs
      // formal parameter.
      return true;
    }
    return expr instanceof LocalVariable localVariable
        && freshLocals.contains(localVariable.getElement());
  }

  /**
   * Returns true if the given expression is a field or an array element of an object that the
   * method being checked created. Assigning to it is not visible to the caller.
   *
   * <p>Only the object's own fields and elements qualify. A field of a field does not: {@code
   * fresh.f} might be an object that existed before the call, so assigning to {@code fresh.f.g} is
   * visible to the caller. Nor does a static field, even if it is accessed through such an object,
   * as in {@code fresh.staticField}: it is not part of any object.
   *
   * @param expr an expression
   * @return true if the given expression is a field or array element of an object that this method
   *     created
   */
  protected boolean isPartOfFreshlyAllocated(JavaExpression expr) {
    if (expr instanceof FieldAccess fieldAccess) {
      return !fieldAccess.isStatic() && isFreshlyAllocated(fieldAccess.getReceiver());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return isFreshlyAllocated(arrayAccess.getArray());
    } else {
      return false;
    }
  }

  /**
   * Returns true if the given expression is listed in the {@link SideEffectsOnly} annotation of the
   * method being checked or is reached through one of the listed expressions.
   *
   * <p>A static field is not reached through any expression other than its declaring class, even if
   * it is written as {@code p.staticField}: it is not part of any object.
   *
   * @param expr the expression to look for
   * @return true if the given expression is covered by the {@link SideEffectsOnly} annotation
   */
  protected boolean isCoveredByAnnotation(JavaExpression expr) {
    JavaExpression canonicalExpr =
        canonicalize(expr, thisType, checker.getTypeFactory(), representatives);
    for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
      if (canonicalExpr.containsAsReceiver(checker.getTypeFactory(), seOnlyExpression)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the given expression, rewritten so that two expressions that denote the same location
   * or value are syntactically equal. The rewriting makes two changes:
   *
   * <ul>
   *   <li>The receiver of every access to a static field becomes the class that declares the field;
   *       see {@link JavaExpression#qualifyStaticFieldsByDeclaringClass}. After this rewriting,
   *       {@code p.global} is no longer reached through {@code p}.
   *   <li>The method of every call that dispatches virtually becomes the method that {@link
   *       #dispatchRepresentative} returns for the call's receiver. A callee's {@link
   *       SideEffectsOnly} annotation names the methods of the callee's class, and the caller's
   *       annotation names the methods of the caller's class, which might override them. For
   *       example, in a class {@code C} that implements an interface {@code I} and overrides its
   *       method {@code box()}, the result for {@code this.box()} names {@code C.box}, whether
   *       {@code this.box()} is written in {@code I}, where it names {@code I.box}, or in {@code
   *       C}.
   * </ul>
   *
   * <p>A call whose receiver is {@code super} does not dispatch virtually, so the result retains
   * the method of such a call. The result also retains a method if the method that represents it is
   * not equally side-effect-free: {@link JavaExpression#containsAsReceiver} treats the result of a
   * call to a side-effect-free method as reached through its receiver, and the rewriting must not
   * change that.
   *
   * @param expr an expression
   * @param thisType the type of the object that {@code this} denotes in {@code expr}. It can be a
   *     subtype of the type that a {@link ThisReference} in {@code expr} records, as when {@code
   *     expr} is written in a supertype or when {@code this} replaced {@code super}. This method
   *     does not use {@code thisType} for a {@link ThisReference} that might denote an enclosing
   *     instance, as {@code Outer.this} does.
   * @param atypeFactory the type factory, used to determine whether a method is side-effect-free
   * @param representatives a cache that maps a method and the class of a call's receiver to the
   *     method's representative; this method reads and updates it
   * @return the expression, with every static field access written in terms of its declaring class
   *     and with the method of every virtual call replaced by its representative
   */
  protected static JavaExpression canonicalize(
      JavaExpression expr,
      TypeMirror thisType,
      AnnotatedTypeFactory atypeFactory,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    Types types = atypeFactory.getProcessingEnv().getTypeUtils();
    JavaExpression result = JavaExpression.qualifyStaticFieldsByDeclaringClass(expr, types);
    if (!result.containsOfClass(MethodCall.class)) {
      return result;
    }
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitMethodCall(MethodCall methodCallExpr, Void unused) {
            MethodCall converted = (MethodCall) super.visitMethodCall(methodCallExpr, unused);
            JavaExpression receiver = converted.getReceiver();
            if (receiver instanceof SuperReference) {
              return converted;
            }
            TypeMirror receiverType = receiver.getType();
            if (receiver instanceof ThisReference
                && types.isSubtype(types.erasure(thisType), types.erasure(receiverType))
                && !isPossiblyEnclosingInstance(receiverType, thisType)) {
              receiverType = thisType;
            }
            TypeElement receiverClass = TypesUtils.getTypeElement(types.erasure(receiverType));
            if (receiverClass == null) {
              return converted;
            }
            ExecutableElement method = converted.getElement();
            ExecutableElement representative =
                representatives.computeIfAbsent(
                    IPair.of(method, receiverClass),
                    key -> dispatchRepresentative(method, receiverClass, atypeFactory));
            if (representative.equals(method)
                || isSideEffectFree(atypeFactory, representative)
                    != isSideEffectFree(atypeFactory, method)) {
              return converted;
            }
            // Use the return type of `representative`, which can differ from that of `method`,
            // because the representative of an enclosing method call depends on it.  If the
            // receiver's type is a type variable, this uses the type arguments in its bound.
            TypeMirror returnType =
                TypesUtils.substituteMethodReturnType(
                    representative, receiverType, atypeFactory.getProcessingEnv());
            return new MethodCall(returnType, representative, receiver, converted.getArguments());
          }
        };
    return converter.convert(result);
  }

  /**
   * Returns true if a {@link ThisReference} whose type is {@code thisReferenceType} might denote an
   * enclosing instance, as {@code Outer.this} does, in code where {@code this} has type {@code
   * thisType}. For example, if a non-static class {@code Inner} is nested in {@code Outer} and
   * extends it, then within {@code Inner}, {@code Outer.this} is not {@code this}, but the two
   * {@link ThisReference}s are equal and both have a type that is a supertype of {@code Inner}.
   *
   * @param thisReferenceType the type of a {@link ThisReference}
   * @param thisType the type of {@code this} in the code that contains the {@link ThisReference}
   * @return true if the {@link ThisReference} might denote an enclosing instance
   */
  private static boolean isPossiblyEnclosingInstance(
      TypeMirror thisReferenceType, TypeMirror thisType) {
    TypeElement thisReferenceClass = TypesUtils.getTypeElement(thisReferenceType);
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (thisReferenceClass == null || thisClass == null) {
      return true;
    }
    return !thisReferenceClass.equals(thisClass)
        && TypesUtils.hasEnclosingInstanceOfType(thisClass, thisReferenceClass);
  }

  /**
   * Returns the method that represents {@code method} in a call whose receiver is an instance of
   * {@code receiverClass}.
   *
   * <p>The representative is the method that implements {@code method} in {@code receiverClass}:
   * one that {@code receiverClass} declares or inherits and that overrides {@code method}, or
   * {@code method} itself if no such method overrides it. For example, suppose that {@code C}
   * implements two unrelated interfaces {@code I} and {@code J}, each of which declares {@code
   * box()}. The representative of both {@code I.box} and {@code J.box} is {@code C.box} if {@code
   * C} declares {@code box()}, or the {@code box()} that {@code C} inherits from its superclass.
   *
   * <p>If no method implements {@code method} in {@code receiverClass}, and {@code receiverClass}
   * inherits several abstract methods that have the same signature as {@code method}, then every
   * implementation in a subclass overrides all of them. The representative is the one whose
   * declaring type has the lexicographically least binary name, such as {@code "pkg.Outer$1Local"}
   * for a local interface {@code Local}. Distinct types have distinct binary names, so exactly one
   * declaring type has the least binary name, and the result does not depend on the order in which
   * javac reports the supertypes.
   *
   * <p>The result is {@code method} itself if {@code method} is static or private, if {@code
   * receiverClass} is not a subtype of the class that declares {@code method}, or if several
   * methods that have the same signature as {@code method} are implementations in {@code
   * receiverClass}, none of which overrides the others.
   *
   * @param method a method that a call invokes
   * @param receiverClass the class of the call's receiver
   * @param atypeFactory the type factory
   * @return the method that represents {@code method} in a call whose receiver is an instance of
   *     {@code receiverClass}
   */
  private static ExecutableElement dispatchRepresentative(
      ExecutableElement method, TypeElement receiverClass, AnnotatedTypeFactory atypeFactory) {
    if (ElementUtils.isStatic(method) || method.getModifiers().contains(Modifier.PRIVATE)) {
      return method;
    }
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    Types types = env.getTypeUtils();
    Elements elements = env.getElementUtils();
    DeclaredType receiverClassType = (DeclaredType) receiverClass.asType();
    if (declaringClass == null
        || !types.isSubtype(
            types.erasure(receiverClassType), types.erasure(declaringClass.asType()))) {
      return method;
    }
    ExecutableType methodType = (ExecutableType) types.asMemberOf(receiverClassType, method);

    // The methods that `receiverClass` declares or inherits and that have the same signature as
    // `method`, as members of `receiverClass`.
    List<ExecutableElement> sameSignature = new ArrayList<>();
    List<TypeElement> classes =
        new ArrayList<>(ElementUtils.getSuperTypes(receiverClass, elements));
    classes.add(receiverClass);
    for (TypeElement c : classes) {
      for (ExecutableElement m : ElementFilter.methodsIn(c.getEnclosedElements())) {
        if (m.getSimpleName() != method.getSimpleName()
            || ElementUtils.isStatic(m)
            || m.getModifiers().contains(Modifier.PRIVATE)) {
          continue;
        }
        ExecutableType mType = (ExecutableType) types.asMemberOf(receiverClassType, m);
        if (types.isSubsignature(mType, methodType) || types.isSubsignature(methodType, mType)) {
          sameSignature.add(m);
        }
      }
    }
    removeUnrelatedMethods(sameSignature, method, receiverClass, elements);

    // The methods in `sameSignature` that no other method in `sameSignature` overrides.
    List<ExecutableElement> notOverridden = new ArrayList<>();
    for (ExecutableElement m : sameSignature) {
      boolean overridden = false;
      for (ExecutableElement other : sameSignature) {
        if (!other.equals(m) && overridesIn(other, m, receiverClass, elements)) {
          overridden = true;
          break;
        }
      }
      if (!overridden) {
        notOverridden.add(m);
      }
    }

    if (notOverridden.size() == 1) {
      return notOverridden.get(0);
    }
    ExecutableElement result = method;
    String resultClassName = null;
    for (ExecutableElement m : notOverridden) {
      if (!m.getModifiers().contains(Modifier.ABSTRACT)) {
        // Several implementations, none of which overrides the others.  The call might run
        // either one.
        return method;
      }
      TypeElement mClass = ElementUtils.enclosingTypeElement(m);
      if (mClass == null) {
        return method;
      }
      String mClassName = ElementUtils.getBinaryName(mClass);
      if (resultClassName == null || mClassName.compareTo(resultClassName) < 0) {
        result = m;
        resultClassName = mClassName;
      }
    }
    return result;
  }

  /**
   * Removes, from a list of methods that have the same signature as {@code method}, those that a
   * call of {@code method} does not run and whose contracts and return types say nothing about what
   * it runs. Only a package-private method can be unrelated to another method that has the same
   * signature. For example, suppose that {@code p.Base} declares a package-private {@code box()},
   * and that its subclass {@code q.Child} declares a public {@code box()}. Neither overrides the
   * other, so a call of {@code Base.box()} on a {@code Child} runs {@code Base.box()}.
   *
   * @param sameSignature the methods that {@code receiverClass} and its supertypes declare and that
   *     have the same signature as {@code method}, including {@code method}; this method
   *     side-effects it
   * @param method a method that a call invokes; neither static nor private
   * @param receiverClass the class of the call's receiver
   * @param elements the element utilities
   */
  private static void removeUnrelatedMethods(
      List<ExecutableElement> sameSignature,
      ExecutableElement method,
      TypeElement receiverClass,
      Elements elements) {
    // `method` and the methods that override it, directly or transitively.  The iteration visits
    // the elements that it adds.
    List<ExecutableElement> overriders = new ArrayList<>();
    overriders.add(method);
    for (int i = 0; i < overriders.size(); i++) {
      ExecutableElement overridden = overriders.get(i);
      for (ExecutableElement m : sameSignature) {
        if (!overriders.contains(m) && overridesIn(m, overridden, receiverClass, elements)) {
          overriders.add(m);
        }
      }
    }
    // A class has only one implementation of all its public and protected methods that have a given
    // signature.  So, if `method` or an overrider is public or protected, then all the public and
    // protected methods are related to `method`.
    boolean allPackagePrivate =
        overriders.stream().allMatch(DisallowedSideEffects::isPackagePrivate);
    sameSignature.removeIf(
        m -> !overriders.contains(m) && (allPackagePrivate || isPackagePrivate(m)));
  }

  /**
   * Returns true if {@code overrider} overrides {@code overridden} in {@code receiverClass} or in
   * the class that declares {@code overrider}. {@link Elements#overrides} returns false if {@code
   * overridden} is not a member of the given class. Therefore, using only {@code receiverClass}
   * would miss an override of a package-private method in a superclass from another package.
   *
   * @param overrider a method
   * @param overridden a method
   * @param receiverClass a class that is a subtype of the classes that declare the two methods
   * @param elements the element utilities
   * @return true if {@code overrider} overrides {@code overridden}
   */
  private static boolean overridesIn(
      ExecutableElement overrider,
      ExecutableElement overridden,
      TypeElement receiverClass,
      Elements elements) {
    if (elements.overrides(overrider, overridden, receiverClass)) {
      return true;
    }
    TypeElement overriderClass = ElementUtils.enclosingTypeElement(overrider);
    return overriderClass != null && elements.overrides(overrider, overridden, overriderClass);
  }

  /**
   * Returns true if the given method is package-private.
   *
   * @param method a method
   * @return true if the given method is package-private
   */
  private static boolean isPackagePrivate(ExecutableElement method) {
    Set<Modifier> modifiers = method.getModifiers();
    return !modifiers.contains(Modifier.PUBLIC)
        && !modifiers.contains(Modifier.PROTECTED)
        && !modifiers.contains(Modifier.PRIVATE);
  }

  /**
   * Returns true if {@code method} is side-effect-free, as {@link MethodCall#containsAsReceiver}
   * determines it.
   *
   * @param atypeFactory the type factory
   * @param method a method
   * @return true if {@code method} is side-effect-free
   */
  private static boolean isSideEffectFree(
      AnnotatedTypeFactory atypeFactory, ExecutableElement method) {
    return PurityUtils.isSideEffectFree(atypeFactory, method)
        || atypeFactory.isSideEffectFree(method);
  }

  @Override
  public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
    // The body of a lambda runs when the lambda is invoked, which is not necessarily within the
    // method being checked.  Wherever it is invoked, the invocation is a call to a method of a
    // functional interface, and `visitMethodInvocation` checks that call.  The body itself is
    // checked against that interface method's annotation, by
    // `BaseTypeVisitor.checkLambdaSideEffectsOnly`.
    return null;
  }

  @Override
  public Void visitClass(ClassTree node, Void aVoid) {
    // Likewise for the methods of an anonymous, local, or nested class that is declared within
    // the method being checked.  Their bodies run when those methods are called, and each such
    // call is checked where it appears.  (Instance initializers run when the class is
    // instantiated, and `visitNewClass` checks that.)
    return null;
  }

  @Override
  public Void visitAnnotation(AnnotationTree node, Void aVoid) {
    // An annotation is not code that runs, so it has no side effect.  Its arguments must not be
    // scanned: an argument such as the `value = 1` of `@A(value = 1)` is an AssignmentTree whose
    // left-hand side stands for an annotation element rather than for a variable.
    return null;
  }

  @Override
  public Void visitAssignment(AssignmentTree node, Void aVoid) {
    JavaExpression lhs = expressionFromTree(node.getVariable());
    if (isDisallowedAssignmentTarget(lhs)) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitAssignment(node, aVoid);
  }

  @Override
  public Void visitUnary(UnaryTree node, Void aVoid) {
    switch (node.getKind()) {
      case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
        JavaExpression operand = expressionFromTree(node.getExpression());
        if (isDisallowedAssignmentTarget(operand)) {
          disallowedSideEffects.add(IPair.of(node, operand));
        }
      }
      default -> {}
    }
    return super.visitUnary(node, aVoid);
  }

  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
    JavaExpression lhs = expressionFromTree(node.getVariable());
    if (isDisallowedAssignmentTarget(lhs)) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitCompoundAssignment(node, aVoid);
  }

  /**
   * Returns the local variables that always hold {@code null} or an object that the given code
   * created: those that are assigned only {@linkplain #isNewOrNull {@code new} expressions or
   * {@code null}}.
   *
   * <p>Only a {@code new} expression is guaranteed to yield an object that did not exist before the
   * method being checked was called. Any other value might be an object that the caller can also
   * reach; for example, a string literal is interned, so {@code String s = "hello";} does not make
   * {@code s} fresh. (That is of no consequence for a String, which cannot be modified.)
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @return the local variables that always hold {@code null} or an object that the code being
   *     checked created
   */
  private static Set<VariableElement> freshLocals(LocalAssignmentScanner localAssignments) {
    Set<VariableElement> result = new HashSet<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (localAssignments.otherwiseAssigned.contains(local)) {
        continue;
      }
      boolean allNewOrNull = true;
      for (ExpressionTree value : entry.getValue()) {
        if (!isNewOrNull(value)) {
          allNewOrNull = false;
          break;
        }
      }
      if (allNewOrNull) {
        result.add(local);
      }
    }
    return result;
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the
   * expression itself creates. That is, the expression is a {@code new} expression or the {@code
   * null} literal, possibly within parentheses and reference casts, or it is a conditional
   * expression each of whose branches is such an expression. An example is {@code (b ? new Node() :
   * null)}.
   *
   * <p>This method does not look through a cast that involves a primitive type. For example, {@code
   * (int) new Integer(5)} unboxes the new object, and boxing the result might yield a cached {@code
   * Integer} that existed before the call. Likewise, this method does not look through a
   * conditional expression of primitive type.
   *
   * @param tree an expression tree
   * @return true if the given expression evaluates to {@code null} or to an object that it creates
   */
  private static boolean isNewOrNull(ExpressionTree tree) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    return switch (t.getKind()) {
      case NEW_CLASS, NEW_ARRAY, NULL_LITERAL -> true;
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) t;
        // A conditional expression of primitive type, such as `b ? new Integer(1) : new Long(2)`,
        // unboxes its operands; boxing its result might yield a cached object.
        yield !TreeUtils.typeOf(conditional).getKind().isPrimitive()
            && isNewOrNull(conditional.getTrueExpression())
            && isNewOrNull(conditional.getFalseExpression());
      }
      default -> false;
    };
  }

  /**
   * Collects the values that are assigned to each local variable.
   *
   * <p>This scanner descends into the body of a lambda and of a local or anonymous class, which
   * {@link DisallowedSideEffects} itself does not scan. That is harmless. Such a body can assign to
   * a local variable only if the body itself declares that variable: Java permits the body to use a
   * local variable of an enclosing method only if that variable is effectively final, and assigning
   * to a variable makes it not effectively final. Therefore, the extra variables that this scanner
   * finds in such a body are ones that the code being checked cannot refer to, and no assignment to
   * a local variable of the code being checked goes unseen.
   */
  private static class LocalAssignmentScanner extends TreeScanner<Void, Void> {

    /**
     * The values assigned to each local variable, by a declaration's initializer or by an
     * assignment. A local variable that is never so assigned is absent.
     */
    final Map<VariableElement, List<ExpressionTree>> assignedValues = new HashMap<>(2);

    /**
     * The local variables that are assigned a value that is not recorded in {@link
     * #assignedValues}: the target of a compound assignment, and the variable of an enhanced {@code
     * for} loop, which each iteration assigns.
     */
    final Set<VariableElement> otherwiseAssigned = new HashSet<>(2);

    /** Creates a LocalAssignmentScanner. */
    LocalAssignmentScanner() {}

    @Override
    public Void visitAnnotation(AnnotationTree node, Void aVoid) {
      // An annotation assigns nothing; see `DisallowedSideEffects.visitAnnotation`.
      return null;
    }

    @Override
    public Void visitVariable(VariableTree node, Void aVoid) {
      ExpressionTree initializer = node.getInitializer();
      if (initializer != null) {
        // A declaration with no initializer says nothing about what the variable holds.
        record(TreeUtils.elementFromDeclaration(node), initializer);
      }
      return super.visitVariable(node, aVoid);
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void aVoid) {
      // Each iteration assigns the loop variable an element of the iterable or array, which might
      // be an object that existed before the method was called.  That assignment does not appear
      // in the source code, so neither `visitVariable` nor `visitAssignment` adds it to
      // `assignedValues`.  Adding the variable to `otherwiseAssigned` prevents the variable from
      // being treated as fresh.  For example, in `for (Object o : list) { o = new Object(); ... }`,
      // `o` is not fresh, even though the only assignment in the source code assigns a `new`
      // expression.
      VariableElement local = localVariable(TreeUtils.elementFromDeclaration(node.getVariable()));
      if (local != null) {
        otherwiseAssigned.add(local);
      }
      return super.visitEnhancedForLoop(node, aVoid);
    }

    @Override
    public Void visitAssignment(AssignmentTree node, Void aVoid) {
      record(TreeUtils.elementFromTree(node.getVariable()), node.getExpression());
      return super.visitAssignment(node, aVoid);
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
      // The only compound assignment that applies to a reference type is `+=` on a String.  Its
      // result is a fresh String, but a String cannot be modified, so nothing is gained by
      // treating the variable as fresh.
      VariableElement local = localVariable(TreeUtils.elementFromTree(node.getVariable()));
      if (local != null) {
        otherwiseAssigned.add(local);
      }
      return super.visitCompoundAssignment(node, aVoid);
    }

    /**
     * Records one assignment of a value to a variable. Does nothing if the variable is not a local
     * variable.
     *
     * @param element the variable that is assigned to, or null if the assignment target is not a
     *     variable
     * @param value the assigned value
     */
    private void record(@Nullable Element element, ExpressionTree value) {
      VariableElement local = localVariable(element);
      if (local == null) {
        return;
      }
      assignedValues.computeIfAbsent(local, k -> new ArrayList<>(1)).add(value);
    }

    /**
     * Returns the given element if it is a local variable or a try-with-resources resource
     * variable, and null otherwise.
     *
     * @param element an element, or null
     * @return the element if it is a local variable, otherwise null
     */
    private static @Nullable VariableElement localVariable(@Nullable Element element) {
      if (element != null
          && (element.getKind() == ElementKind.LOCAL_VARIABLE
              || element.getKind() == ElementKind.RESOURCE_VARIABLE)) {
        return (VariableElement) element;
      }
      return null;
    }
  }
}
