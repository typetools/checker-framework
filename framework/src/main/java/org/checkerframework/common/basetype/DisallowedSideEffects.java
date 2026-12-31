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
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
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
import org.checkerframework.framework.source.DiagMessage;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.InternalUtils;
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
          ElementUtils.resolveNoArgumentCallDeclarations(
              iterableType, "iterator", checker.getProcessingEnvironment());
      if (iteratorMethods.isEmpty()) {
        checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", "iterator");
        return super.visitEnhancedForLoop(node, aVoid);
      }
      // A `new` expression has no `JavaExpression` representation, but the object it creates is
      // one that no caller can refer to, which is what a null receiver denotes.
      checkImplicitCallObeyingAll(
          node,
          iteratorMethods,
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
      List<TypeMirror> iteratorTypes = implicitCallResultTypes(iteratorMethods, iterableType);
      // The method that runs is, or overrides, each `hasNext()` or `next()` that
      // `mostSpecificContractMethods` returns, so it obeys each of their contracts.  The method
      // that resolution chooses might have no contract, or a less informative one than another
      // supertype's method.  For example, if the iterator's type extends both `Iterator<Object>`
      // and an unrelated interface that declares an unannotated `String next()`, then resolution
      // chooses the latter for its more specific return type, and a third supertype's `next()`
      // might be annotated `@SideEffectsOnly("this.backing")`.  Therefore, the call has only the
      // side effects that every one of those contracts permits.
      // Each iterator type is checked separately.  Thus, a bound or type argument that is not
      // guaranteed can reveal a side effect, but it cannot hide one that the guaranteed type
      // reveals.
      for (String iteratorMethodName : new String[] {"hasNext", "next"}) {
        boolean foundMethod = false;
        for (TypeMirror iteratorType : iteratorTypes) {
          List<ExecutableElement> iteratorElems =
              mostSpecificContractMethods(iteratorType, iteratorMethodName);
          if (!iteratorElems.isEmpty()) {
            foundMethod = true;
            checkImplicitCallObeyingAll(node, iteratorElems, null, iteratorType);
          }
        }
        if (!foundMethod) {
          checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", iteratorMethodName);
        }
      }
    }
    return super.visitEnhancedForLoop(node, aVoid);
  }

  /**
   * Returns the types that the result of an implicit call, which might invoke any of the given
   * declarations, has or might have. The first element is the type that the result is guaranteed to
   * have. Each other element is a more specific type that the result might have.
   *
   * <p>The method that runs overrides each of the declarations, so its result is an instance of the
   * return type of each of them. Usually, the guaranteed type is the return type of the first
   * declaration, which is the most specific one. However, a return type whose erasure is less
   * specific can have a bound that the first declaration's return type lacks. For example, if a
   * type inherits both {@code Iterator<String> iterator()} and {@code <I extends Iterator<String> &
   * Special> I iterator()}, then resolution chooses the former, but the result is also a {@code
   * Special}. In that case, the guaranteed type is an intersection type that includes each such
   * bound.
   *
   * <p>If a declaration is a member of a raw type, then its return type is erased (JLS 4.8), so
   * only the erasure of the leftmost bound of its declared return type is guaranteed; neither the
   * other bounds nor any type arguments are. For example, suppose that {@code iterator()} in {@code
   * interface C<I extends Iterator<String> & Special>} returns {@code I}. A class that implements
   * the raw type {@code C} may return an {@code Iterator} that is not a {@code Special}. However,
   * the result is probably a {@code Special}, whose methods can reveal more side effects than those
   * of {@code Iterator} do. Likewise, type arguments make the types of nested calls in a contract
   * more precise, which can reveal more side effects. Therefore, for each declaration whose return
   * type loses bounds or type arguments to erasure, the returned list contains the intersection of
   * the guaranteed type and the unerased bounds.
   *
   * @param declarations the declarations that the implicit call might invoke, as returned by {@link
   *     ElementUtils#resolveNoArgumentCallDeclarations}; non-empty
   * @param receiverType the type of the receiver of the call
   * @return the guaranteed type of the call's result, followed by more specific types that the
   *     result might have
   */
  protected List<TypeMirror> implicitCallResultTypes(
      List<ExecutableElement> declarations, TypeMirror receiverType) {
    ProcessingEnvironment env = checker.getProcessingEnvironment();
    Types types = env.getTypeUtils();
    TypeMirror firstType = null;
    // The bounds that the result is guaranteed to have.
    List<DeclaredType> guaranteedBounds = new ArrayList<>(2);
    boolean changedBounds = false;
    // For each declaration that is a member of a raw type, the bounds of its unerased return type.
    List<List<DeclaredType>> unerasedBounds = new ArrayList<>(1);
    for (ExecutableElement declaration : declarations) {
      boolean isRaw = TypesUtils.isRawCall(receiverType, declaration, env);
      TypeMirror returnType =
          isRaw
              ? declaration.getReturnType()
              : TypesUtils.substituteMethodReturnType(declaration, receiverType, env);
      List<DeclaredType> returnBounds = new ArrayList<>(2);
      addDeclaredBounds(returnType, returnBounds);
      if (isRaw && !returnBounds.isEmpty()) {
        unerasedBounds.add(returnBounds);
        // The erasure of the return type is that of its leftmost bound.
        DeclaredType erasedBound = (DeclaredType) types.erasure(returnBounds.get(0));
        returnType = erasedBound;
        returnBounds = List.of(erasedBound);
      }
      if (firstType == null) {
        firstType = returnType;
        guaranteedBounds.addAll(returnBounds);
      } else if (addUnimpliedBounds(returnBounds, guaranteedBounds)) {
        changedBounds = true;
      }
    }
    if (firstType == null) {
      throw new BugInCF("implicitCallResultTypes: no declarations for receiver " + receiverType);
    }
    List<TypeMirror> result = new ArrayList<>(1 + unerasedBounds.size());
    result.add(changedBounds ? intersectionOf(guaranteedBounds) : firstType);
    for (List<DeclaredType> unerased : unerasedBounds) {
      List<DeclaredType> possibleBounds = new ArrayList<>(guaranteedBounds);
      if (addUnimpliedBounds(unerased, possibleBounds)) {
        result.add(intersectionOf(possibleBounds));
      }
    }
    return result;
  }

  /**
   * Adds to {@code bounds} each element of {@code newBounds} that is not a supertype of an element
   * of {@code bounds}. Compares erasures, because only the class or interface determines which
   * methods a type has, and because an intersection type may not contain two parameterizations of
   * one type. However, if an element of {@code bounds} is the erasure of a parameterized element of
   * {@code newBounds}, then the latter replaces the former, because its type arguments make the
   * types of its members more precise.
   *
   * @param newBounds the types to add
   * @param bounds the list to add to; is side-effected by this method
   * @return true if this method changed {@code bounds}
   */
  private boolean addUnimpliedBounds(List<DeclaredType> newBounds, List<DeclaredType> bounds) {
    Types types = checker.getProcessingEnvironment().getTypeUtils();
    boolean changed = false;
    for (DeclaredType newBound : newBounds) {
      TypeMirror newErased = types.erasure(newBound);
      boolean isImplied = false;
      for (int i = 0; i < bounds.size(); i++) {
        DeclaredType bound = bounds.get(i);
        if (types.isSubtype(types.erasure(bound), newErased)) {
          isImplied = true;
          if (types.isSameType(bound, newErased) && !types.isSameType(newBound, newErased)) {
            bounds.set(i, newBound);
            changed = true;
          }
          break;
        }
      }
      if (!isImplied) {
        bounds.add(newBound);
        changed = true;
      }
    }
    return changed;
  }

  /**
   * Returns the intersection of the given bounds of the result of an implicit call.
   *
   * <p>Any class among the bounds is first, as an intersection type requires. The erasure of the
   * first declaration's return type is a subtype of the erasure of every other return type, which
   * is that of its leftmost bound, so every bound that {@link #implicitCallResultTypes} adds to
   * those of the first declaration is an interface.
   *
   * @param bounds one or more types, of which only the first may be a class
   * @return the intersection of the given types, which is the type itself if there is only one
   */
  private TypeMirror intersectionOf(List<DeclaredType> bounds) {
    if (bounds.size() == 1) {
      return bounds.get(0);
    }
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(
            InternalUtils.getJavacContext(checker.getProcessingEnvironment()));
    List<Type> javacBounds = new ArrayList<>(bounds.size());
    for (DeclaredType bound : bounds) {
      javacBounds.add((Type) bound);
    }
    return javacTypes.makeIntersectionType(com.sun.tools.javac.util.List.from(javacBounds));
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
   * Returns the no-argument instance methods with the given name, declared in the given type or its
   * supertypes, that the given type inherits, and that no other such method overrides, among those
   * that {@linkplain #hasSideEffectContract have a side-effect contract} or are concrete methods of
   * a class.
   *
   * <p>A method that runs when {@code methodName()} is called on an expression of the given type
   * is, or overrides, each of these methods, so it obeys every one of their contracts. A method
   * that another such method overrides is omitted, because the method that runs is the overriding
   * method or an override of it, and the overriding method need not obey the overridden method's
   * contract. For example, if a class {@code C} extends a class {@code B} and implements an
   * interface {@code I}, then {@code B.next()} overrides {@code I.next()} in {@code C}, but not in
   * {@code B}, so no override check compares their contracts. That holds even if {@code B.next()}
   * has no contract, so the result can contain a concrete method that has no contract; then the
   * call might modify arbitrary state. An abstract method that has no contract is omitted, and it
   * does not cause another method to be omitted, because it imposes no restriction and the method
   * that runs is not that method. A method that the given type does not inherit, such as a
   * package-private method of a class in another package, is omitted, because the run-time method
   * need not override it.
   *
   * <p>A method whose contract cannot be used, such as one that cannot be parsed, does not cause a
   * method that it overrides in its own class to be omitted: the method that runs obeys the
   * overridden method's contract too, and that contract might be usable. If the method is concrete,
   * it does cause the omission of a method that it overrides only in a subclass of its own class,
   * whose contract it need not obey.
   *
   * @param type a receiver type
   * @param methodName a method name
   * @return the methods whose contracts a call {@code methodName()} on {@code type} obeys
   */
  protected List<ExecutableElement> mostSpecificContractMethods(
      TypeMirror type, String methodName) {
    ProcessingEnvironment env = checker.getProcessingEnvironment();
    Elements elements = env.getElementUtils();
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));
    // The class or interface of each declared type that bounds `type`.  The receiver is an
    // instance of each of them.
    List<DeclaredType> declaredBounds = new ArrayList<>(2);
    addDeclaredBounds(type, declaredBounds);
    Set<TypeElement> origins = new LinkedHashSet<>(2);
    for (DeclaredType declaredBound : declaredBounds) {
      origins.add((TypeElement) declaredBound.asElement());
    }
    TypeMirror upperBound = TypesUtils.upperBound(type);
    IntersectionType intersectionBound =
        upperBound.getKind() == TypeKind.INTERSECTION ? (IntersectionType) upperBound : null;
    // The supertypes of each origin, including the origin itself.
    Map<TypeElement, Set<TypeElement>> supertypesOfOrigin = new LinkedHashMap<>(2);
    // The methods that some origin inherits, whether or not they have a contract.
    Set<ExecutableElement> inheritedMethods = new LinkedHashSet<>(2);
    for (TypeElement origin : origins) {
      List<TypeElement> supertypes = ElementUtils.getAllSupertypes(origin, env);
      supertypesOfOrigin.put(origin, new HashSet<>(supertypes));
      for (TypeElement supertype : supertypes) {
        for (ExecutableElement method : ElementFilter.methodsIn(supertype.getEnclosedElements())) {
          // `getEnclosedElements()` omits synthetic methods, such as bridge methods, which carry
          // none of the declaration annotations of the method that they forward to.  A method
          // that the origin does not inherit, such as a package-private method of a class in
          // another package, is not invoked through the receiver, and the run-time method need
          // not override it.
          if (method.getSimpleName().contentEquals(methodName)
              && method.getParameters().isEmpty()
              && !method.getModifiers().contains(Modifier.STATIC)
              && !method.getModifiers().contains(Modifier.PRIVATE)
              && ((Symbol) method).isInheritedIn((Symbol) origin, javacTypes)) {
            inheritedMethods.add(method);
          }
        }
      }
    }
    List<ExecutableElement> candidates = new ArrayList<>(inheritedMethods.size());
    for (ExecutableElement method : inheritedMethods) {
      if (hasSideEffectContract(method) || isConcreteClassMethod(method)) {
        candidates.add(method);
      }
    }
    // The candidates that can cause another candidate to be omitted:  those whose contract can be
    // used, and the concrete methods, one of which might be the method that runs.
    List<ExecutableElement> overriders = new ArrayList<>(candidates.size());
    // The overriders that have a contract that cannot be used.
    Set<ExecutableElement> unusable = new HashSet<>(2);
    for (ExecutableElement candidate : candidates) {
      if (parseImplicitCallContract(candidate, new ArrayList<>(2)) == null) {
        overriders.add(candidate);
      } else if (isConcreteClassMethod(candidate)) {
        overriders.add(candidate);
        if (hasSideEffectContract(candidate)) {
          unusable.add(candidate);
        }
      }
    }
    // The overriders that another method overrides in the class or interface that declares the
    // overriding method.  Such a method is shadowed:  it is not a member of the receiver's type, so
    // it does not override anything as a member of an origin or of an intersection type.  That is
    // true even if the overriding method has no contract or an unusable one.
    Set<ExecutableElement> shadowed = new HashSet<>(2);
    for (ExecutableElement overrider : overriders) {
      for (ExecutableElement other : inheritedMethods) {
        if (other != overrider
            && elements.overrides(other, overrider, (TypeElement) other.getEnclosingElement())) {
          shadowed.add(overrider);
          break;
        }
      }
    }
    List<ExecutableElement> result = new ArrayList<>(candidates.size());
    for (ExecutableElement method : candidates) {
      if (!isOverriddenByAny(
          method,
          overriders,
          unusable,
          shadowed,
          supertypesOfOrigin,
          intersectionBound,
          elements,
          javacTypes)) {
        result.add(method);
      }
    }
    return result;
  }

  /**
   * Returns true if the given method is a concrete method of a class: not abstract, and not a
   * method of an interface.
   *
   * @param method a method
   * @return true if the given method is a concrete method of a class
   */
  private static boolean isConcreteClassMethod(ExecutableElement method) {
    return !method.getEnclosingElement().getKind().isInterface()
        && !method.getModifiers().contains(Modifier.ABSTRACT);
  }

  /**
   * Returns true if a method in {@code others} other than {@code method} overrides {@code method},
   * either as a member of the class or interface that declares the overriding method, or as a
   * member of one of the given origins, whose supertypes declare both methods, or as a member of
   * each class whose instances have type {@code intersectionBound}.
   *
   * <p>Overriding is checked in the origins too, because a class can inherit a method that
   * overrides a method of an interface that the class implements, even though the class that
   * declares the inherited method does not implement that interface. For example, if {@code
   * Combined extends Base implements Extra}, then {@code Base.next()} overrides {@code
   * Extra.next()} in {@code Combined} but not in {@code Base}. Likewise, if the receiver's type is
   * a type variable bounded by {@code Base & Extra}, then {@code Base.next()} overrides {@code
   * Extra.next()} in each class whose instances have that type, though neither origin is a subtype
   * of the other. A method in {@code shadowed} is not a member of the origins, so it is not
   * considered to override anything as a member of an origin or of an intersection type.
   *
   * <p>A method in {@code unusable} is not considered to override a method that it overrides as a
   * member of the class that declares it. It must obey that method's contract, which might be
   * usable even though its own is not.
   *
   * @param method a method
   * @param others methods, possibly including {@code method}
   * @param unusable methods of {@code others} that have a contract that cannot be used
   * @param shadowed methods of {@code others} that another method, which is not necessarily in
   *     {@code others}, overrides in the class or interface that declares the overriding method
   * @param supertypesOfOrigin the supertypes, including itself, of each class or interface of which
   *     the receiver is an instance
   * @param intersectionBound the upper bound of the receiver's type if it is an intersection type,
   *     or null
   * @param elements the element utilities
   * @param javacTypes the javac type utilities
   * @return true if a method in {@code others} overrides {@code method}
   */
  private static boolean isOverriddenByAny(
      ExecutableElement method,
      List<ExecutableElement> others,
      Set<ExecutableElement> unusable,
      Set<ExecutableElement> shadowed,
      Map<TypeElement, Set<TypeElement>> supertypesOfOrigin,
      @Nullable IntersectionType intersectionBound,
      Elements elements,
      com.sun.tools.javac.code.Types javacTypes) {
    TypeElement methodOwner = (TypeElement) method.getEnclosingElement();
    for (ExecutableElement other : others) {
      if (other == method) {
        continue;
      }
      TypeElement otherOwner = (TypeElement) other.getEnclosingElement();
      if (elements.overrides(other, method, otherOwner)) {
        if (unusable.contains(other)) {
          continue;
        }
        return true;
      }
      if (shadowed.contains(other)) {
        continue;
      }
      for (Map.Entry<TypeElement, Set<TypeElement>> entry : supertypesOfOrigin.entrySet()) {
        Set<TypeElement> supertypes = entry.getValue();
        if (supertypes.contains(methodOwner)
            && supertypes.contains(otherOwner)
            && elements.overrides(other, method, entry.getKey())) {
          return true;
        }
      }
      if (intersectionBound != null
          && overridesInIntersection(other, method, intersectionBound, javacTypes)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code other} overrides {@code method} in each class whose instances have type
   * {@code intersection}, because {@code other} is a concrete method of a class and {@code method}
   * is an abstract or default method of an interface, and {@code other}'s signature is a
   * subsignature of {@code method}'s signature (JLS 8.4.8.1). Each such class inherits {@code
   * other} or overrides it.
   *
   * <p>For example, if {@code intersection} is {@code Base & Extra}, where the class {@code Base}
   * declares a concrete {@code next()} and the interface {@code Extra} declares an abstract {@code
   * next()}, then {@code Base.next()} overrides {@code Extra.next()} in each class that extends
   * {@code Base} and implements {@code Extra}.
   *
   * @param other a method that the classes whose instances have type {@code intersection} inherit
   * @param method another method that those classes inherit
   * @param intersection an intersection type
   * @param javacTypes the javac type utilities
   * @return true if {@code other} overrides {@code method} in each class whose instances have type
   *     {@code intersection}
   */
  private static boolean overridesInIntersection(
      ExecutableElement other,
      ExecutableElement method,
      IntersectionType intersection,
      com.sun.tools.javac.code.Types javacTypes) {
    if (other.getEnclosingElement().getKind().isInterface()
        || other.getModifiers().contains(Modifier.ABSTRACT)
        || !method.getEnclosingElement().getKind().isInterface()) {
      return false;
    }
    Type intersectionType = (Type) intersection;
    return javacTypes.isSubSignature(
        javacTypes.memberType(intersectionType, (Symbol) other),
        javacTypes.memberType(intersectionType, (Symbol) method));
  }

  /**
   * Adds {@code type} to {@code result}, if it is a declared type. For an intersection type or a
   * type variable, adds the declared types of each of its bounds instead.
   *
   * @param type a type
   * @param result the list to which to add the declared types
   */
  private static void addDeclaredBounds(TypeMirror type, List<DeclaredType> result) {
    TypeMirror upperBound = TypesUtils.upperBound(type);
    switch (upperBound.getKind()) {
      case DECLARED -> result.add((DeclaredType) upperBound);
      case INTERSECTION -> {
        for (TypeMirror bound : ((IntersectionType) upperBound).getBounds()) {
          addDeclaredBounds(bound, result);
        }
      }
      case TYPEVAR -> addDeclaredBounds(((TypeVariable) upperBound).getUpperBound(), result);
      default -> {}
    }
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
          ElementUtils.resolveNoArgumentCallDeclarations(
              resourceType, "close", checker.getProcessingEnvironment());
      if (closeMethods.isEmpty()) {
        checker.reportErrorOnce(resource, "purity.unknown.sideeffectsonly", "close");
      } else {
        // The method that runs overrides each of the declarations, so it obeys each of their
        // contracts.
        checkImplicitCallObeyingAll(resource, closeMethods, resourceExpr, resourceType);
      }
    }
    return super.visitTry(node, aVoid);
  }

  /**
   * Reports {@code purity.unparseable.sideeffectsonly} at {@code node} for each expression in the
   * {@link SideEffectsOnly} contract of any of the given declarations that cannot be parsed. This
   * reports the same error that {@link #parseImplicitCallContract} returns for such an expression,
   * and {@code reportErrorOnce} reports it only once. The error names the method whose annotation
   * contains the expression, so it is reported only once even if several declarations inherit that
   * annotation.
   *
   * @param node the tree to report an error at
   * @param declarations the declarations that an implicit call might invoke
   */
  protected void reportUnparseableSideEffectsOnly(Tree node, List<ExecutableElement> declarations) {
    for (ExecutableElement declaration : declarations) {
      if (modifiesNothing(declaration)) {
        // parseImplicitCallContract does not parse the contract.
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
   * being checked permits. If {@code invokedElem}'s contract cannot be used, issues {@code
   * purity.unknown.sideeffectsonly} or {@code purity.unparseable.sideeffectsonly} at {@code node}.
   *
   * @param node the tree to report an error at
   * @param invokedElem the implicitly invoked method or constructor, which takes no arguments
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   */
  protected void checkImplicitCall(
      Tree node, ExecutableElement invokedElem, @Nullable JavaExpression receiver) {
    List<JavaExpression> disallowed = new ArrayList<>(2);
    DiagMessage error =
        collectImplicitCallSideEffects(
            invokedElem, receiver, receiver == null ? null : receiver.getType(), disallowed);
    if (error != null) {
      checker.reportErrorOnce(node, error.getMessageKey(), error.getArgs());
    }
    for (JavaExpression expr : disallowed) {
      disallowedSideEffects.add(IPair.of(node, expr));
    }
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, and records any
   * side effect of it that is beyond what the {@link SideEffectsOnly} annotation of the method
   * being checked permits. The method that runs obeys the contract of every one of the given
   * methods, so the call has only the side effects that every contract permits.
   *
   * <p>The contracts are intersected before the side effects that the method being checked permits
   * are removed. If {@code receiver} is non-null, then the contracts are first adapted to it, so
   * that if the receiver is {@code C.r}, then {@code this.f} in one contract and {@code C.r.f} in
   * another are the same expression. Otherwise, the contracts are intersected as they are written
   * at their declarations. For example, {@code @SideEffectsOnly("this")} permits modifying {@code
   * this.backing}, so its intersection with {@code @SideEffectsOnly("this.backing")} is {@code
   * this.backing}, which might be an object that existed before the call, even if the receiver is
   * not.
   *
   * <p>The intersection compares expressions, not the objects that they evaluate to. If two
   * contracts permit modifying different expressions, such as {@code State.a} and {@code State.b},
   * then their intersection is empty, even though the two expressions might be aliased and the
   * method that runs may modify an object that both expressions reach. This check has no alias
   * information, so it does not report such a modification.
   *
   * <p>If any of the methods modifies nothing, then neither does the call. If the {@link
   * SideEffectsOnly} annotation of the method being checked covers everything that the contract of
   * any of the methods permits (see {@link #isCoveredImplicitCall}), then the call's side effects
   * are permitted.
   *
   * <p>A method that has no side-effect contract does not restrict the call; if none of the given
   * methods has a contract, then the call might modify arbitrary state. A contract that cannot be
   * used, such as one that is unparseable, does not restrict the side effects that the other
   * contracts permit. In every case, this method issues {@code purity.unparseable.sideeffectsonly}
   * at {@code node} for each expression in any contract that cannot be parsed. It issues {@code
   * purity.unknown.sideeffectsonly} at {@code node} for each other contract that cannot be used,
   * unless the usable contracts show that the call has no side effect that the annotation of the
   * method being checked does not permit. They do not show that if they permit modifying an object
   * that no caller can refer to: the call might modify an object that is reached through that one
   * and that existed before the call, and the unusable contract might say so.
   *
   * @param node the tree to report an error at
   * @param invokedElems methods, each of whose contracts the method that runs obeys; not empty
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   * @param receiverType the type of the receiver of the call
   */
  protected void checkImplicitCallObeyingAll(
      Tree node,
      List<ExecutableElement> invokedElems,
      @Nullable JavaExpression receiver,
      TypeMirror receiverType) {
    // Report a malformed contract even if another method's contract permits the call's side
    // effects.  The malformed contract might come from a declaration that is not being compiled,
    // whose annotation is checked nowhere else.
    reportUnparseableSideEffectsOnly(node, invokedElems);
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // The members of a union type, such as that of a multi-catch parameter, are those of the least
    // upper bound of its alternatives.
    TypeMirror thisTypeAtDeclaration = TypesUtils.upperBoundForMemberLookup(receiverType);
    // For each usable contract, its expressions as written at the declaration, each paired with the
    // method whose annotation contains it.
    List<List<IPair<JavaExpression, ExecutableElement>>> contracts =
        new ArrayList<>(invokedElems.size());
    // For each usable contract, its expressions, canonicalized so that they can be compared.
    List<List<JavaExpression>> canonicalContracts = new ArrayList<>(invokedElems.size());
    // For each usable contract, the method whose contract it is.
    List<ExecutableElement> contractMethods = new ArrayList<>(invokedElems.size());
    // An error for each contract that cannot be used.
    List<DiagMessage> errors = new ArrayList<>(1);
    for (ExecutableElement invokedElem : invokedElems) {
      if (!hasSideEffectContract(invokedElem)) {
        // The method permits arbitrary side effects, so it does not restrict the call.
        continue;
      }
      List<IPair<JavaExpression, ExecutableElement>> contract = new ArrayList<>(2);
      DiagMessage error = parseImplicitCallContract(invokedElem, contract);
      if (error != null) {
        errors.add(error);
      } else if (contract.isEmpty()) {
        // The method modifies nothing, so neither does the call.
        return;
      } else if (isCoveredImplicitCall(invokedElem, receiver, receiverType)) {
        // The annotation of the method being checked permits everything that this contract
        // permits, and the method that runs obeys this contract.
        return;
      } else {
        contracts.add(contract);
        canonicalContracts.add(
            CollectionsP.mapList(
                e ->
                    receiver == null
                        ? canonicalize(
                            e.first, thisTypeAtDeclaration, atypeFactory, representatives)
                        // After `this` is replaced by the receiver, any `this` in the expression is
                        // that of the method being checked.
                        : canonicalize(
                            withReceiver(e.first, receiver),
                            thisType,
                            atypeFactory,
                            representatives),
                contract));
        contractMethods.add(invokedElem);
      }
    }
    if (contracts.isEmpty() && errors.isEmpty()) {
      // No method has a contract, so the call might modify arbitrary state.
      errors.add(unknownContract(invokedElems.get(0)));
    }

    // The error from adapting the intersection to the call site, if any.
    DiagMessage adaptationError = null;
    // True if every usable contract permits modifying an object that no caller can refer to.
    boolean permitsModifyingNewObject = false;
    List<JavaExpression> disallowed = new ArrayList<>(2);
    // The canonicalized expressions that need not be adapted again.
    Set<JavaExpression> seen = new HashSet<>(2);
    for (int i = 0; i < contracts.size(); i++) {
      List<IPair<JavaExpression, ExecutableElement>> contract = contracts.get(i);
      List<JavaExpression> canonicalContract = canonicalContracts.get(i);
      for (int j = 0; j < contract.size(); j++) {
        JavaExpression canonical = canonicalContract.get(j);
        if (seen.contains(canonical)
            || !isReachedThroughEveryOther(canonical, canonicalContracts, i, atypeFactory)) {
          continue;
        }
        JavaExpression atDeclaration = contract.get(j).first;
        if (denotesNewObject(atDeclaration, receiver)) {
          permitsModifyingNewObject = true;
        }
        int numDisallowed = disallowed.size();
        DiagMessage error =
            adaptImplicitCallSideEffect(
                atDeclaration,
                contract.get(j).second,
                contractMethods.get(i),
                receiver,
                receiverType,
                disallowed);
        if (error != null && adaptationError == null) {
          adaptationError = error;
        }
        if (error != null || disallowed.size() > numDisallowed) {
          seen.add(canonical);
        }
        // Otherwise, do not skip an equal expression in the same contract.  `this.token()` and
        // `Outer.this.token()` are equal, but only one of them might have an immutable type.
      }
      seen.addAll(canonicalContract);
    }
    if (!contracts.isEmpty()
        && adaptationError == null
        && disallowed.isEmpty()
        && !permitsModifyingNewObject) {
      // The usable contracts show that the call has no disallowed side effect.  The method that
      // runs obeys them, whatever the unusable contracts say.
      return;
    }
    if (adaptationError != null) {
      errors.add(adaptationError);
    }
    for (DiagMessage error : errors) {
      checker.reportErrorOnce(node, error.getMessageKey(), error.getArgs());
    }
    for (JavaExpression expr : disallowed) {
      disallowedSideEffects.add(IPair.of(node, expr));
    }
  }

  /**
   * Returns true if the given expression, in the contract of an implicitly invoked method, denotes
   * an object that no caller can refer to. {@link #adaptImplicitCallSideEffect} ignores such an
   * expression, because modifying the object is not visible to the caller. However, the expression
   * also permits modifying whatever is reached through the object, which might have existed before
   * the call.
   *
   * @param atDeclaration an expression that a contract permits an implicit call to modify, as
   *     written at a declaration
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to
   * @return true if {@code atDeclaration} denotes an object that no caller can refer to
   */
  private boolean denotesNewObject(
      JavaExpression atDeclaration, @Nullable JavaExpression receiver) {
    return receiver == null
        ? atDeclaration instanceof ThisReference
        : isFreshlyAllocated(withReceiver(atDeclaration, receiver));
  }

  /**
   * Returns true if {@code expr} is an expression of each contract in {@code contracts} other than
   * the one at index {@code index}, or is reached through one of its expressions. Then every
   * contract permits modifying {@code expr}.
   *
   * <p>For example, if one contract is [{@code C.holder}] and another is [{@code C.holder.items}],
   * then both permit modifying {@code C.holder.items}.
   *
   * @param expr a canonicalized expression of the contract at index {@code index}
   * @param contracts canonicalized side-effected expressions of each of several contracts
   * @param index the index of the contract that contains {@code expr}
   * @param atypeFactory the type factory
   * @return true if every contract in {@code contracts} permits modifying {@code expr}
   */
  private static boolean isReachedThroughEveryOther(
      JavaExpression expr,
      List<List<JavaExpression>> contracts,
      int index,
      AnnotatedTypeFactory atypeFactory) {
    for (int i = 0; i < contracts.size(); i++) {
      if (i == index) {
        continue;
      }
      boolean reached = false;
      for (JavaExpression other : contracts.get(i)) {
        if (expr.containsAsReceiver(atypeFactory, other)) {
          reached = true;
          break;
        }
      }
      if (!reached) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns a {@code purity.unknown.sideeffectsonly} error for a call to {@code invokedElem}.
   *
   * @param invokedElem a method whose side-effect contract cannot be used
   * @return a {@code purity.unknown.sideeffectsonly} error for a call to {@code invokedElem}
   */
  private static DiagMessage unknownContract(ExecutableElement invokedElem) {
    return new DiagMessage(
        Diagnostic.Kind.ERROR,
        "purity.unknown.sideeffectsonly",
        ElementUtils.getSimpleDescription(invokedElem));
  }

  /**
   * Adds to {@code result} each side effect of a call that the compiler introduces when it desugars
   * the source code that the {@link SideEffectsOnly} annotation of the called method permits but
   * that of the method being checked does not. Reports nothing: if the called method's contract
   * cannot be used, returns the error for the caller to report.
   *
   * @param invokedElem a method or constructor that a call introduced by desugaring invokes, which
   *     takes no arguments
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   * @param receiverType the type of the receiver of the call, whose type arguments determine the
   *     types of the expressions in the contract; or null if it is unknown
   * @param result the list to which to add disallowed side effects, written at the call site
   * @return null if {@code invokedElem}'s contract can be used; otherwise, the error to report at
   *     the call: {@code purity.unknown.sideeffectsonly} or {@code
   *     purity.unparseable.sideeffectsonly}
   */
  protected @Nullable DiagMessage collectImplicitCallSideEffects(
      ExecutableElement invokedElem,
      @Nullable JavaExpression receiver,
      @Nullable TypeMirror receiverType,
      List<JavaExpression> result) {
    List<IPair<JavaExpression, ExecutableElement>> contract = new ArrayList<>(2);
    DiagMessage error = parseImplicitCallContract(invokedElem, contract);
    if (error != null) {
      return error;
    }
    for (IPair<JavaExpression, ExecutableElement> atDeclaration : contract) {
      error =
          adaptImplicitCallSideEffect(
              atDeclaration.first,
              atDeclaration.second,
              invokedElem,
              receiver,
              receiverType,
              result);
      if (error != null) {
        return error;
      }
    }
    return null;
  }

  /**
   * Adds to {@code result} the expressions that the side-effect contract of {@code invokedElem}
   * permits a call to modify, as written at the declaration that contains each one: the {@link
   * SideEffectsOnly} expressions that apply to {@code invokedElem}, with {@code super} replaced by
   * {@code this}. Adds nothing if {@code invokedElem} modifies nothing. Reports nothing: if the
   * contract cannot be used, returns the error for the caller to report.
   *
   * @param invokedElem a method or constructor that takes no arguments
   * @param result the list to which to add the expressions, each paired with the method whose
   *     {@link SideEffectsOnly} annotation contains it
   * @return null if {@code invokedElem}'s contract can be used; otherwise, the error to report at a
   *     call: {@code purity.unknown.sideeffectsonly} or {@code purity.unparseable.sideeffectsonly}
   */
  protected @Nullable DiagMessage parseImplicitCallContract(
      ExecutableElement invokedElem, List<IPair<JavaExpression, ExecutableElement>> result) {
    if (modifiesNothing(invokedElem)) {
      return null;
    }
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // The callee might inherit its `@SideEffectsOnly` annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(invokedElem);
    if (seOnlyExpressionStrings == null) {
      // The callee has no side-effect annotation, so it might modify arbitrary state.
      return unknownContract(invokedElem);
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
          return new DiagMessage(
              Diagnostic.Kind.ERROR,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(declaringMethod));
        }
        // As in `normalizeCalleeSideEffectsOnlyExpression`, which reports its error rather than
        // returning it.
        atDeclaration = JavaExpression.superToThisExceptCallReceivers(atDeclaration);
        if (atDeclaration.containsOfClass(SuperReference.class)) {
          return unknownContract(invokedElem);
        }
        result.add(IPair.of(atDeclaration, declaringMethod));
      }
    }
    return null;
  }

  /**
   * Adds {@code atDeclaration}, adapted to a call that the compiler introduces when it desugars the
   * source code, to {@code result} if the {@link SideEffectsOnly} annotation of the method being
   * checked does not permit modifying it. Reports nothing: if the expression cannot be adapted to
   * the call, returns the error for the caller to report.
   *
   * @param atDeclaration an expression that the contract of {@code invokedElem} permits a call to
   *     modify, as written at a declaration, with {@code super} replaced by {@code this}
   * @param declaringMethod the method whose {@link SideEffectsOnly} annotation contains {@code
   *     atDeclaration}: {@code invokedElem}, or a method that it inherits the annotation from
   * @param invokedElem the method whose contract permits modifying {@code atDeclaration}
   * @param receiver the receiver of the call, or null if the receiver is an object that no caller
   *     can refer to: one that the desugaring created, or one that a {@code new} expression in the
   *     code being checked created
   * @param receiverType the type of the receiver of the call, whose type arguments determine the
   *     type of {@code atDeclaration}; or null if it is unknown
   * @param result the list to which to add disallowed side effects, written at the call site
   * @return null if {@code atDeclaration} can be adapted to the call; otherwise, the {@code
   *     purity.unknown.sideeffectsonly} error to report at the call
   */
  protected @Nullable DiagMessage adaptImplicitCallSideEffect(
      JavaExpression atDeclaration,
      ExecutableElement declaringMethod,
      ExecutableElement invokedElem,
      @Nullable JavaExpression receiver,
      @Nullable TypeMirror receiverType,
      List<JavaExpression> result) {
    TypeMirror type = typeAsMemberOfReceiver(atDeclaration, declaringMethod, receiverType);
    JavaExpression atCallSite;
    if (receiver == null) {
      if (atDeclaration instanceof ThisReference) {
        // The expression is the object that no caller can refer to, so modifying it is not a
        // side effect that is visible to the caller.
        return null;
      }
      if (atDeclaration.containedOfClass(ThisReference.class) != null) {
        if (!isModifiableImplicitCallEffect(atDeclaration, type)) {
          // The value is immutable, such as a `String` that `this.token()` returns, regardless of
          // what `this` is.
          return null;
        }
        // The expression is reached through the object that no caller can refer to.  That object
        // is not nameable here, so the expression cannot be viewpoint-adapted; and its value may
        // be an object that existed before the call, so it cannot be dismissed as unobservable
        // either.
        return unknownContract(invokedElem);
      }
      // The expression mentions no `this`, so viewpoint adaptation would not change it.
      atCallSite = atDeclaration;
    } else {
      atCallSite = withReceiver(atDeclaration, receiver);
    }
    if (isModifiableImplicitCallEffect(atCallSite, type)
        && !isFreshlyAllocated(atCallSite)
        && !isCoveredByAnnotation(atCallSite)) {
      result.add(atCallSite);
    }
    return null;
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
   * Returns the given expression with every formal parameter replaced by the formal parameter of
   * {@code overrider} that has the same index. {@link #canonicalize} uses a formal parameter's type
   * to determine which method a call on it dispatches to, and the type that {@code overrider}
   * declares can be more specific than the one in the overridden method. For example, if {@code A<T
   * extends Box>} declares {@code m(T)}, then a method {@code m(SubBox)} in a subclass of {@code
   * A<SubBox>} overrides it.
   *
   * @param expr an expression written at the declaration of {@code overrider} or of a method that
   *     {@code overrider} overrides
   * @param overrider a method
   * @return the expression, written in terms of the formal parameters of {@code overrider}
   */
  public static JavaExpression withParametersOf(JavaExpression expr, ExecutableElement overrider) {
    if (!expr.containsOfClass(FormalParameter.class)) {
      return expr;
    }
    List<? extends VariableElement> parameters = overrider.getParameters();
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitFormalParameter(
              FormalParameter parameterExpr, Void unused) {
            // `FormalParameter.getIndex` is 1-based.
            int index = parameterExpr.getIndex();
            return new FormalParameter(index, parameters.get(index - 1));
          }
        };
    return converter.convert(expr);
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
   *       C}. If the call's receiver is itself a call, then its type is the most specific return
   *       type that the called method has in its own receiver's class; see {@link #dispatchType}.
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
  public static JavaExpression canonicalize(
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
            TypeMirror receiverType = dispatchType(receiver, thisType, atypeFactory);
            TypeElement receiverClass = classForDispatch(receiverType, types);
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
   * Returns the most specific type that is known for the value of the given expression, which is
   * the receiver of a method call. This is the expression's own type, with two exceptions:
   *
   * <ul>
   *   <li>For {@code this}, it is {@code thisType}, unless the expression might denote an enclosing
   *       instance.
   *   <li>For a call that dispatches virtually, it is the most specific return type among the
   *       methods that the call might invoke. For example, suppose that a class {@code C}
   *       implements two unrelated interfaces {@code I} and {@code J}, where {@code I} declares
   *       {@code Box box()} and {@code J} declares {@code SubBox box()}. In {@code C}, the result
   *       for {@code this.box()} is {@code SubBox}, whether {@code this.box()} is written in {@code
   *       I} or in {@code J}, because every implementation of {@code box()} in {@code C} returns a
   *       {@code SubBox}.
   * </ul>
   *
   * @param receiver the receiver of a method call
   * @param thisType the type of the object that {@code this} denotes in {@code receiver}; see
   *     {@link #canonicalize}
   * @param atypeFactory the type factory
   * @return the most specific type that is known for the value of {@code receiver}
   */
  private static TypeMirror dispatchType(
      JavaExpression receiver, TypeMirror thisType, AnnotatedTypeFactory atypeFactory) {
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    Types types = env.getTypeUtils();
    TypeMirror result = receiver.getType();
    if (receiver instanceof ThisReference) {
      return isErasedSubtype(thisType, result, types)
              && !isPossiblyEnclosingInstance(result, thisType)
          ? thisType
          : result;
    }
    if (!(receiver instanceof MethodCall call) || call.getReceiver() instanceof SuperReference) {
      return result;
    }
    TypeMirror callReceiverType = dispatchType(call.getReceiver(), thisType, atypeFactory);
    TypeElement callReceiverClass = classForDispatch(callReceiverType, types);
    if (callReceiverClass == null) {
      return result;
    }
    for (ExecutableElement method :
        dispatchCandidates(call.getElement(), callReceiverClass, atypeFactory)) {
      TypeMirror returnType = TypesUtils.substituteMethodReturnType(method, callReceiverType, env);
      if (!isErasedSubtype(returnType, result, types)) {
        continue;
      }
      // If the erasures are the same, then compare the type arguments.  For example, `G<String>` is
      // more specific than the raw type `G`.
      if (!isErasedSubtype(result, returnType, types)
          || (types.isSubtype(returnType, result) && !types.isSubtype(result, returnType))) {
        result = returnType;
      }
    }
    return result;
  }

  /**
   * Returns the class to use as the class of a receiver of the given type. For a type whose upper
   * bound is an intersection type, that is the class that javac synthesizes for the intersection
   * type, whose direct supertypes are the bounds. Unlike the erasure of the intersection type,
   * which is the erasure of its first bound, that class inherits the methods of every bound.
   *
   * @param type the type of a receiver
   * @param types the type utilities
   * @return the class to use as the class of a receiver of the given type, or null if there is none
   */
  private static @Nullable TypeElement classForDispatch(TypeMirror type, Types types) {
    TypeMirror upperBound = TypesUtils.upperBoundForMemberLookup(type);
    if (upperBound.getKind() == TypeKind.INTERSECTION) {
      boolean allDeclared = true;
      for (TypeMirror bound : ((IntersectionType) upperBound).getBounds()) {
        if (bound.getKind() != TypeKind.DECLARED) {
          // The supertypes of the synthesized class are not all classes and interfaces.
          allDeclared = false;
          break;
        }
      }
      if (allDeclared) {
        return (TypeElement) ((Type) upperBound).tsym;
      }
    }
    return TypesUtils.getTypeElement(types.erasure(type));
  }

  /**
   * Returns true if the erasure of {@code subtype} is a subtype of the erasure of {@code
   * supertype}. If the upper bound of {@code subtype} is an intersection type, returns true if that
   * holds for any of its bounds.
   *
   * @param subtype a type
   * @param supertype a type
   * @param types the type utilities
   * @return true if {@code subtype} is a subtype of {@code supertype}, ignoring type arguments
   */
  private static boolean isErasedSubtype(TypeMirror subtype, TypeMirror supertype, Types types) {
    TypeMirror upperBound = TypesUtils.upperBoundForMemberLookup(subtype);
    if (upperBound.getKind() == TypeKind.INTERSECTION) {
      for (TypeMirror bound : ((IntersectionType) upperBound).getBounds()) {
        if (isErasedSubtype(bound, supertype, types)) {
          return true;
        }
      }
      return false;
    }
    return types.isSubtype(types.erasure(subtype), types.erasure(supertype));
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
    if (thisType.getKind() == TypeKind.INTERSECTION) {
      // An instance of the intersection type is an instance of each of its bounds.
      for (TypeMirror bound : ((IntersectionType) thisType).getBounds()) {
        if (isPossiblyEnclosingInstance(thisReferenceType, bound)) {
          return true;
        }
      }
      return false;
    }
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
   * @param receiverClass the class of the call's receiver, which might be one that javac
   *     synthesizes for an intersection type; see {@link #classForDispatch}
   * @param atypeFactory the type factory
   * @return the method that represents {@code method} in a call whose receiver is an instance of
   *     {@code receiverClass}
   */
  private static ExecutableElement dispatchRepresentative(
      ExecutableElement method, TypeElement receiverClass, AnnotatedTypeFactory atypeFactory) {
    List<ExecutableElement> candidates = dispatchCandidates(method, receiverClass, atypeFactory);
    if (candidates.size() == 1) {
      return candidates.get(0);
    }
    ExecutableElement result = method;
    String resultClassName = null;
    for (ExecutableElement m : candidates) {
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
   * Returns the methods that {@code receiverClass} declares or inherits, that have the same
   * signature as {@code method}, and that no other such method overrides in {@code receiverClass}.
   * A call of {@code method} on an instance of {@code receiverClass} runs one of them or an
   * override of it.
   *
   * @param method a method that a call invokes
   * @param receiverClass the class of the call's receiver, which might be one that javac
   *     synthesizes for an intersection type; see {@link #classForDispatch}
   * @param atypeFactory the type factory
   * @return the methods that a call of {@code method} on an instance of {@code receiverClass} might
   *     invoke; empty if {@code method} is static or private, or if {@code receiverClass} is not a
   *     subtype of the class that declares {@code method}
   */
  private static List<ExecutableElement> dispatchCandidates(
      ExecutableElement method, TypeElement receiverClass, AnnotatedTypeFactory atypeFactory) {
    if (ElementUtils.isStatic(method) || method.getModifiers().contains(Modifier.PRIVATE)) {
      return Collections.emptyList();
    }
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
    ProcessingEnvironment env = atypeFactory.getProcessingEnv();
    Types types = env.getTypeUtils();
    Elements elements = env.getElementUtils();
    DeclaredType receiverClassType = (DeclaredType) receiverClass.asType();
    if (declaringClass == null
        || !isErasedSubtype(receiverClassType, declaringClass.asType(), types)) {
      return Collections.emptyList();
    }
    ExecutableType methodType = (ExecutableType) types.asMemberOf(receiverClassType, method);

    // The methods that `receiverClass` declares or inherits and that have the same signature as
    // `method`, as members of `receiverClass`.
    List<ExecutableElement> sameSignature = new ArrayList<>();
    List<TypeElement> classes =
        new ArrayList<>(ElementUtils.getSuperTypes(receiverClass, elements));
    if (receiverClassType.getKind() != TypeKind.INTERSECTION) {
      // The class that javac synthesizes for an intersection type declares no methods.
      classes.add(receiverClass);
    }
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
    return notOverridden;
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
