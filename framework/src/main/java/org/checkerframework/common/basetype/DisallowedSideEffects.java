package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.ValueLiteral;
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

  /**
   * The local variables that hold an object, typically an array, that might hold or reach an object
   * that existed before the call and that the {@link SideEffectsOnly} annotation does not permit to
   * be modified, because the method being checked stores such an object into it, lets it escape, or
   * passes it to calls along with such an object. Even if such a variable is in {@link
   * #freshLocals}, so that assigning to its elements or fields is not visible to the caller, a
   * callee that modifies the object might also modify that pre-existing object, which is visible to
   * the caller.
   */
  protected final Set<VariableElement> localsWithNonFreshContents;

  /**
   * The local variables that always hold the value of an expression that the {@link
   * SideEffectsOnly} annotation permits to be side-effected, such as {@code List<T> list =
   * this.list;} when the annotation lists {@code this}. Assignments are the only aliasing that
   * checking of {@code @SideEffectsOnly} considers.
   */
  protected final List<LocalVariable> sideEffectsOnlyLocals;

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
    this.assumeSideEffectFree = assumeSideEffectFree;
    this.assumePureGetters = assumePureGetters;
    LocalAssignmentScanner localAssignments =
        new LocalAssignmentScanner(
            checker.getTypeFactory(), assumeSideEffectFree, assumePureGetters);
    for (Tree tree : checkedCode) {
      localAssignments.scan(tree, null);
    }
    this.freshLocals = freshLocals(localAssignments);
    // Use the expressions with `super` replaced by `this`, because `expressionFromTree` so rewrites
    // the values that are assigned to local variables.
    this.sideEffectsOnlyLocals =
        sideEffectsOnlyLocals(
            localAssignments,
            sideEffectsOnlyExpressionsFromAnnotation,
            checker.getTypeFactory(),
            thisType,
            representatives);
    this.localsWithNonFreshContents =
        localsWithNonFreshContents(
            localAssignments,
            freshLocals,
            sideEffectsOnlyExpressionsFromAnnotation,
            sideEffectsOnlyLocals,
            checker.getTypeFactory(),
            thisType,
            representatives);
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
    return modifiesNothing(elt, checker.getTypeFactory(), assumeSideEffectFree, assumePureGetters);
  }

  /**
   * Returns true if the given method promises to modify nothing that existed before it was called.
   *
   * @param elt a method or constructor
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   * @return true if the given method modifies nothing
   */
  private static boolean modifiesNothing(
      ExecutableElement elt,
      AnnotatedTypeFactory atypeFactory,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    if (assumeSideEffectFree || (assumePureGetters && ElementUtils.isGetter(elt))) {
      // The user asked that the method be assumed to modify nothing.
      return true;
    }
    return PurityUtils.isSideEffectFree(atypeFactory, elt);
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
        if (isCleanArrayArgument(
            atDeclaration, invokedElem, node.getArguments(), TreeUtils.isVarargsCall(node))) {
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

  /**
   * Returns true if the given expression denotes, at the given call site, an array that the call
   * site creates and whose elements are all fresh or permitted: either an argument that is a {@code
   * new} expression for an array, as in {@code m(new Node[] {new Node()})}, or the array that a
   * varargs call builds out of its trailing arguments, as in {@code m(new Node())}. A callee that
   * modifies that array, or the objects in it, modifies nothing that the caller can observe and
   * that the {@link SideEffectsOnly} annotation does not permit.
   *
   * <p>This test is made on the trees, rather than on the {@link ArrayCreation} that viewpoint
   * adaptation produces, because {@link JavaExpression#fromTree} maps a {@code new} expression for
   * an object, and a cast, to {@link org.checkerframework.dataflow.expression.Unknown}.
   *
   * @param atDeclaration an expression written at the declaration of the invoked method
   * @param invokedElem the invoked method or constructor
   * @param argTrees the arguments at the call site
   * @param isVarargsCall true if the call passes its trailing arguments to a varargs formal
   *     parameter as separate arguments
   * @return true if {@code atDeclaration} denotes an array that the call site creates and whose
   *     elements are all fresh or permitted
   */
  protected boolean isCleanArrayArgument(
      JavaExpression atDeclaration,
      ExecutableElement invokedElem,
      List<? extends ExpressionTree> argTrees,
      boolean isVarargsCall) {
    if (!(atDeclaration instanceof FormalParameter formalParameter)) {
      return false;
    }
    // `FormalParameter.getIndex` is 1-based.
    int index = formalParameter.getIndex();
    int numParams = invokedElem.getParameters().size();
    if (isVarargsCall && index == numParams) {
      for (int i = numParams - 1; i < argTrees.size(); i++) {
        if (!isFreshOrPermittedContent(argTrees.get(i))) {
          return false;
        }
      }
      return true;
    }
    if (index > argTrees.size()) {
      return false;
    }
    ExpressionTree arg = TreeUtils.withoutParensOrReferenceCasts(argTrees.get(index - 1));
    return arg instanceof NewArrayTree && isFreshOrPermittedContent(arg);
  }

  /**
   * Returns true if storing the given value into an element of a fresh array does not make the
   * array hold a pre-existing object whose modification the {@link SideEffectsOnly} annotation does
   * not permit.
   *
   * @param value an expression tree
   * @return true if {@code value} is fresh or permitted
   * @see #isFreshOrPermittedContent(ExpressionTree, Set, Set, List, List, AnnotatedTypeFactory,
   *     TypeMirror, Map, boolean)
   */
  private boolean isFreshOrPermittedContent(ExpressionTree value) {
    return isFreshOrPermittedContent(
        value,
        freshLocals,
        localsWithNonFreshContents,
        sideEffectsOnlyExpressionsFromAnnotation,
        sideEffectsOnlyLocals,
        checker.getTypeFactory(),
        thisType,
        representatives,
        true);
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
      ExecutableElement iteratorMethod =
          ElementUtils.resolveNoArgumentCall(
              iterableType, "iterator", checker.getProcessingEnvironment());
      if (iteratorMethod == null) {
        checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", "iterator");
        return super.visitEnhancedForLoop(node, aVoid);
      }
      // A `new` expression has no `JavaExpression` representation, but the object it creates is
      // one that no caller can refer to, which is what a null receiver denotes.
      checkImplicitCall(
          node,
          iteratorMethod,
          isNewObjectTree(iterableExpr) ? null : expressionFromTree(iterableExpr));
      // The receiver of `hasNext()` and `next()` is the iterator.  Only the compiler-generated
      // variable `i` refers to the iterator, and `iterator()` is assumed to return a new object, so
      // no caller can observe a modification of the iterator itself, such as advancing it.  A null
      // receiver denotes such an object.  Anything else that `hasNext()` or `next()` modifies is
      // still checked.
      TypeMirror iteratorType = iteratorMethod.getReturnType();
      for (String iteratorMethodName : new String[] {"hasNext", "next"}) {
        ExecutableElement iteratorElem =
            ElementUtils.resolveNoArgumentCall(
                iteratorType, iteratorMethodName, checker.getProcessingEnvironment());
        if (iteratorElem == null) {
          checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", iteratorMethodName);
        } else {
          checkImplicitCall(node, iteratorElem, null);
        }
      }
    }
    return super.visitEnhancedForLoop(node, aVoid);
  }

  @Override
  public Void visitTry(TryTree node, Void aVoid) {
    if (assumeSideEffectFree) {
      // The user asked that every callee be assumed to modify nothing.
      return super.visitTry(node, aVoid);
    }
    for (Tree resource : node.getResources()) {
      // Each resource's `close()` method is called when the block exits.
      JavaExpression resourceExpr;
      if (resource instanceof VariableTree variableTree) {
        resourceExpr = JavaExpression.fromVariableTree(variableTree);
      } else {
        resourceExpr = expressionFromTree((ExpressionTree) resource);
      }
      ExecutableElement closeMethod =
          ElementUtils.resolveNoArgumentCall(
              TreeUtils.typeOf(resource), "close", checker.getProcessingEnvironment());
      if (closeMethod == null) {
        checker.reportErrorOnce(resource, "purity.unknown.sideeffectsonly", "close");
      } else {
        checkImplicitCall(resource, closeMethod, resourceExpr);
      }
    }
    return super.visitTry(node, aVoid);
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
              ElementUtils.getSimpleDescription(invokedElem));
          return;
        }
        atDeclaration = normalizeCalleeSideEffectsOnlyExpression(atDeclaration, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return;
        }
        JavaExpression atCallSite;
        if (receiver == null) {
          if (atDeclaration instanceof ThisReference) {
            // The expression is the object that no caller can refer to, so modifying it is not a
            // side effect that is visible to the caller.
            continue;
          }
          if (atDeclaration.containedOfClass(ThisReference.class) != null) {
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
        if (isDisallowedSideEffectedExpression(atCallSite)) {
          disallowedSideEffects.add(IPair.of(node, atCallSite));
        }
      }
    }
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
      if (isCleanArrayArgument(
          atDeclaration, constructorElt, node.getArguments(), TreeUtils.isVarargsCall(node))) {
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
   *       being checked created}, or it {@linkplain #mightHoldNonFreshContents might hold a
   *       pre-existing object} in an element or field.
   *   <li>Modification to the expression is not {@linkplain #sideEffectsOnlyPermitsModification
   *       permitted} by the {@link SideEffectsOnly} annotation.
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
        && !(isFreshlyAllocated(expr) && !mightHoldNonFreshContents(expr))
        && !sideEffectsOnlyPermitsModification(expr);
  }

  /**
   * Returns true if the given expression might evaluate to an array or object that holds or
   * reaches, in an element or field, an object that existed before the call and that the {@link
   * SideEffectsOnly} annotation does not permit to be modified. Modifying the value of such an
   * expression might modify that object, even if the array or object itself is freshly allocated.
   * That is, the expression is one of these:
   *
   * <ul>
   *   <li>a local variable in {@link #localsWithNonFreshContents}, or
   *   <li>an array creation expression, such as {@code new Node[] {n}} or the array that a call
   *       site builds out of the arguments to a varargs formal parameter, some element of which
   *       might be a pre-existing modifiable object whose modification the annotation does not
   *       permit.
   * </ul>
   *
   * <p>For example, given {@code @SideEffectsOnly("this")}, this returns false for {@code new
   * Node[] {this.head}}: a callee that modifies the array may modify {@code this.head}.
   *
   * @param expr an expression
   * @return true if the given expression might evaluate to an array or object that holds a
   *     pre-existing object whose modification the {@link SideEffectsOnly} annotation does not
   *     permit
   */
  protected boolean mightHoldNonFreshContents(JavaExpression expr) {
    if (expr instanceof ArrayCreation arrayCreation) {
      for (JavaExpression element : arrayCreation.getInitializers()) {
        if (!isUnmodifiableOrFresh(element) && !sideEffectsOnlyPermitsModification(element)) {
          return true;
        }
      }
      return false;
    }
    return expr instanceof LocalVariable localVariable
        && localsWithNonFreshContents.contains(localVariable.getElement());
  }

  /**
   * Returns true if the given expression, an element of an array creation expression, evaluates to
   * a value that cannot be modified, or to an object that the method being checked created and that
   * holds no pre-existing object.
   *
   * <p>A {@code new} expression for an object is not recognized, because {@link
   * JavaExpression#fromTree} maps it to {@link org.checkerframework.dataflow.expression.Unknown};
   * see {@link #isNewObjectTree}. Treating it as possibly pre-existing is conservative. {@link
   * #isCleanArrayArgument} examines the trees of an array that a call site creates, and so does
   * recognize such an element.
   *
   * @param element an expression
   * @return true if the value of {@code element} is unmodifiable or fresh
   */
  private boolean isUnmodifiableOrFresh(JavaExpression element) {
    return element instanceof ValueLiteral
        || TypesUtils.isImmutableTypeInJdk(element.getType())
        || (isFreshlyAllocated(element) && !mightHoldNonFreshContents(element));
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
   *   <li>Modification to the expression is not {@linkplain #sideEffectsOnlyPermitsModification
   *       permitted} by the {@link SideEffectsOnly} annotation.
   * </ul>
   *
   * @param expr the expression that is assigned to
   * @return true if assigning to the given expression is a side effect beyond what is listed in the
   *     {@link SideEffectsOnly} annotation
   */
  protected boolean isDisallowedAssignmentTarget(JavaExpression expr) {
    return expr.isAssignableByOtherCode()
        && !isPartOfFreshlyAllocated(expr)
        && !sideEffectsOnlyPermitsModification(expr);
  }

  /**
   * Returns true if the given expression always evaluates to {@code null} or to an object that the
   * method being checked created: an array creation expression, or a local variable that always
   * holds {@code null} or such an object. The object did not exist before the call, so modifying it
   * is not a side effect that is visible to the caller.
   *
   * <p>If the object escapes -- that is, if the method stores it into pre-existing state -- then
   * that store is itself a side effect, which is reported unless the {@link SideEffectsOnly}
   * annotation permits it. If it is permitted, then so is every modification of the object, because
   * the object is then reached through a listed expression.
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
   * method being checked or is reached through one of the listed expressions or through a local
   * variable in {@link #sideEffectsOnlyLocals}.
   *
   * <p>A static field is not reached through any expression other than its declaring class, even if
   * it is written as {@code p.staticField}: it is not part of any object.
   *
   * @param expr the expression to look for
   * @return true if modifications to the given expression are permitted by the {@link
   *     SideEffectsOnly} annotation
   */
  protected boolean sideEffectsOnlyPermitsModification(JavaExpression expr) {
    return permitsModification(
        expr,
        sideEffectsOnlyExpressionsFromAnnotation,
        sideEffectsOnlyLocals,
        checker.getTypeFactory(),
        thisType,
        representatives);
  }

  /**
   * Returns true if the given expression is one of the given expressions or local variables, or is
   * reached through one of them.
   *
   * @param expr the expression to look for
   * @param seOnlyExpressions expressions from a {@link SideEffectsOnly} annotation
   * @param sideEffectsOnlyLocals local variables that always hold the value of an expression that
   *     {@code seOnlyExpressions} permits to be side-effected
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param representatives a cache for {@link #canonicalize}
   * @return true if the given expressions or local variables permit modification of the given
   *     expression
   */
  private static boolean permitsModification(
      JavaExpression expr,
      List<JavaExpression> seOnlyExpressions,
      List<LocalVariable> sideEffectsOnlyLocals,
      AnnotatedTypeFactory atypeFactory,
      TypeMirror thisType,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    JavaExpression canonicalExpr = canonicalize(expr, thisType, atypeFactory, representatives);
    for (JavaExpression seOnlyExpression : seOnlyExpressions) {
      if (canonicalExpr.containsAsReceiver(atypeFactory, seOnlyExpression)) {
        return true;
      }
    }
    for (LocalVariable sideEffectsOnlyLocal : sideEffectsOnlyLocals) {
      if (canonicalExpr.containsAsReceiver(atypeFactory, sideEffectsOnlyLocal)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the local variables upon which {@link SideEffectsOnly} permits side-effecting
   * operations.
   *
   * <p>For example, given {@code @SideEffectsOnly("this")}, then {@code cur} is in the result for
   * {@code Node cur = this.head; ... cur = cur.next;}: {@code this.head} is reached through {@code
   * this}, and {@code cur.next} is reached through {@code cur}.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param seOnlyExpressions expressions from a {@link SideEffectsOnly} annotation
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param representatives a cache for {@link #canonicalize}
   * @return the local variables that always hold the value of an expression that {@code
   *     seOnlyExpressions} permits to be side-effected
   */
  private static List<LocalVariable> sideEffectsOnlyLocals(
      LocalAssignmentScanner localAssignments,
      List<JavaExpression> seOnlyExpressions,
      AnnotatedTypeFactory atypeFactory,
      TypeMirror thisType,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    // A candidate is a local variable whose every assignment is a simple assignment or
    // initializer, as opposed to a compound assignment such as `x += 1` or the variable of an
    // enhanced `for` loop.
    // Maps each candidate local variable to the values that are assigned to it.
    Map<LocalVariable, List<JavaExpression>> candidates = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (localAssignments.otherwiseAssigned.contains(local)) {
        continue;
      }
      List<JavaExpression> values = new ArrayList<>(entry.getValue().size());
      for (ExpressionTree value : entry.getValue()) {
        addPossibleValues(value, values);
      }
      candidates.put(new LocalVariable(local), values);
    }

    // Start with every candidate, and repeatedly remove any local variable that is assigned a
    // value that the current set does not permit.  The result is sound because Java's definite
    // assignment rules ensure that every local variable that a value mentions has already been
    // assigned, so by induction over the execution it holds a permitted value.
    boolean changed = true;
    while (changed) {
      changed = false;
      List<LocalVariable> candidateLocals = new ArrayList<>(candidates.keySet());
      Iterator<List<JavaExpression>> itor = candidates.values().iterator();
      while (itor.hasNext()) {
        for (JavaExpression value : itor.next()) {
          if (!permitsModification(
              value, seOnlyExpressions, candidateLocals, atypeFactory, thisType, representatives)) {
            itor.remove();
            changed = true;
            break;
          }
        }
      }
    }
    return new ArrayList<>(candidates.keySet());
  }

  /**
   * Adds to {@code values} the expressions that the given tree might evaluate to: for a conditional
   * expression, those of both branches; for an assignment expression, those of its right-hand side;
   * for a {@code switch} expression, those of its {@linkplain #switchResults results}; for an
   * access to an instance field, the field of each value that the receiver might evaluate to, as
   * {@code this.left.f} and {@code this.right.f} are for {@code (flag ? this.left : this.right).f};
   * for the {@code null} literal, nothing; and otherwise the tree itself, without enclosing
   * parentheses and reference casts, and without reference casts on the arrays and receivers that
   * it accesses (see {@link #locationFromTree}).
   *
   * <p>The {@code null} literal is omitted because {@code null} has no state to modify: a write
   * through a variable that holds {@code null} throws an exception before it modifies anything. So
   * a local variable that is assigned {@code null} as well as permitted expressions is still in
   * {@link #sideEffectsOnlyLocals}.
   *
   * @param tree an expression tree
   * @param values the list to which to add the expressions
   */
  private static void addPossibleValues(ExpressionTree tree, List<JavaExpression> values) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (stripped instanceof ConditionalExpressionTree conditional) {
      addPossibleValues(conditional.getTrueExpression(), values);
      addPossibleValues(conditional.getFalseExpression(), values);
    } else if (stripped instanceof AssignmentTree assignment) {
      // The value of `x = e` is the value of `e`.  `LocalAssignmentScanner` records the assignment
      // to `x` separately.
      addPossibleValues(assignment.getExpression(), values);
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        addPossibleValues(result, values);
      }
    } else if (stripped instanceof MemberSelectTree memberSelect
        && isInstanceFieldAccess(memberSelect)) {
      // The receiver might be a conditional expression, as in `(flag ? this.left : this.right).f`.
      // The field is read from each value that the receiver might evaluate to.
      List<JavaExpression> receivers = new ArrayList<>(1);
      addPossibleValues(memberSelect.getExpression(), receivers);
      TypeMirror fieldType = TreeUtils.typeOf(memberSelect);
      VariableElement field = (VariableElement) TreeUtils.elementFromUse(memberSelect);
      for (JavaExpression receiver : receivers) {
        values.add(new FieldAccess(receiver, fieldType, field));
      }
    } else if (stripped.getKind() != Tree.Kind.NULL_LITERAL) {
      values.add(locationFromTree(stripped));
    }
  }

  /**
   * Returns the expressions that the given {@code switch} expression might evaluate to: the
   * expression of each case of the form {@code case L -> e}, and the operand of each {@code yield}
   * statement that belongs to the {@code switch} expression. A {@code yield} statement within a
   * nested {@code switch} expression belongs to that one.
   *
   * @param switchExpression a {@code switch} expression
   * @return the expressions that {@code switchExpression} might evaluate to
   */
  private static List<ExpressionTree> switchResults(SwitchExpressionTree switchExpression) {
    List<ExpressionTree> result = new ArrayList<>(switchExpression.getCases().size());
    TreeScanner<Void, Void> yieldScanner =
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitYield(YieldTree node, Void aVoid) {
            result.add(node.getValue());
            return super.visitYield(node, aVoid);
          }

          @Override
          public Void visitSwitchExpression(SwitchExpressionTree node, Void aVoid) {
            // A `yield` within it belongs to it.  Its selector cannot contain a `yield` statement
            // that belongs to the enclosing `switch` expression.
            return null;
          }

          @Override
          public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
            return null;
          }

          @Override
          public Void visitClass(ClassTree node, Void aVoid) {
            return null;
          }
        };
    for (CaseTree caseTree : switchExpression.getCases()) {
      if (caseTree.getCaseKind() == CaseTree.CaseKind.RULE
          && caseTree.getBody() instanceof ExpressionTree body) {
        result.add(body);
      } else {
        // A block or a sequence of statements, in which `yield` statements give the result.  A
        // `throw` statement gives no result.
        yieldScanner.scan(caseTree, null);
      }
    }
    return result;
  }

  /**
   * Returns true if the given tree is an access to an instance field, other than a qualified {@code
   * this} or {@code super}, as {@code p.f} is. {@link #locationFromTree} represents such an access
   * as a {@link FieldAccess}.
   *
   * @param memberSelect a member select tree
   * @return true if {@code memberSelect} is an access to an instance field
   */
  private static boolean isInstanceFieldAccess(MemberSelectTree memberSelect) {
    Element field = TreeUtils.elementFromUse(memberSelect);
    // javac represents a qualified `this` or `super`, as in `Outer.this`, as a field named `this`
    // or `super`.
    return field.getKind() == ElementKind.FIELD
        && !ElementUtils.isStatic(field)
        && !TreeUtils.isExplicitThisDereference(memberSelect)
        && !memberSelect.getIdentifier().contentEquals("super");
  }

  /**
   * Returns the given expression, rewritten so that two expressions that denote the same location
   * or value are syntactically equal. The rewriting makes two changes:
   *
   * <ul>
   *   <li>The receiver of every access to a static field becomes the class that declares the field.
   *       A static field can be written in several ways, such as {@code global}, {@code
   *       Node.global}, and {@code p.global}, all of which denote the same location. After this
   *       rewriting, they are syntactically equal, and {@code p.global} is no longer reached
   *       through {@code p}.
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
    if (!expr.containsOfClass(FieldAccess.class) && !expr.containsOfClass(MethodCall.class)) {
      return expr;
    }
    Types types = atypeFactory.getProcessingEnv().getTypeUtils();
    JavaExpressionConverter converter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitFieldAccess(FieldAccess fieldAccessExpr, Void unused) {
            if (!fieldAccessExpr.isStatic()) {
              return super.visitFieldAccess(fieldAccessExpr, unused);
            }
            VariableElement field = fieldAccessExpr.getField();
            TypeElement declaringClass = ElementUtils.enclosingTypeElement(field);
            if (declaringClass == null) {
              return fieldAccessExpr;
            }
            return new FieldAccess(
                new ClassName(types.erasure(declaringClass.asType())),
                fieldAccessExpr.getType(),
                field);
          }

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
            return new MethodCall(
                converted.getType(), representative, receiver, converted.getArguments());
          }
        };
    return converter.convert(expr);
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

    // The methods in `sameSignature` that no other method in `sameSignature` overrides.
    List<ExecutableElement> notOverridden = new ArrayList<>();
    for (ExecutableElement m : sameSignature) {
      boolean overridden = false;
      for (ExecutableElement other : sameSignature) {
        if (!other.equals(m) && elements.overrides(other, m, receiverClass)) {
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

  /**
   * Returns the expression for the given tree, after removing reference casts from the array of
   * each array access and from the receiver of each instance field access in it, as in {@code
   * ((Node[]) a)[0]} or {@code ((Node) o).next}. A reference cast does not change which array or
   * object is accessed, so the result denotes the same location as {@code tree} does. By contrast,
   * {@link #expressionFromTree} makes a cast an unknown expression, so that the array or object
   * that its result accesses is unknown.
   *
   * @param tree an expression tree, such as the left-hand side of an assignment
   * @return the expression for {@code tree}, without reference casts on the arrays and receivers
   *     that it accesses
   */
  protected static JavaExpression locationFromTree(ExpressionTree tree) {
    ExpressionTree t = TreeUtils.withoutParens(tree);
    if (t instanceof ArrayAccessTree arrayAccess) {
      JavaExpression array =
          locationFromTree(TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression()));
      return new ArrayAccess(
          TreeUtils.typeOf(arrayAccess), array, expressionFromTree(arrayAccess.getIndex()));
    }
    // `expressionFromTree` converts a qualified `this` or `super`, as in `Outer.this`, to a
    // `ThisReference`.
    if (t instanceof MemberSelectTree memberSelect && isInstanceFieldAccess(memberSelect)) {
      JavaExpression receiver =
          locationFromTree(TreeUtils.withoutParensOrReferenceCasts(memberSelect.getExpression()));
      return new FieldAccess(
          receiver,
          TreeUtils.typeOf(memberSelect),
          (VariableElement) TreeUtils.elementFromUse(memberSelect));
    }
    return expressionFromTree(t);
  }

  @Override
  public Void visitAssignment(AssignmentTree node, Void aVoid) {
    JavaExpression lhs = locationFromTree(node.getVariable());
    if (isDisallowedAssignmentTarget(lhs)) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitAssignment(node, aVoid);
  }

  @Override
  public Void visitUnary(UnaryTree node, Void aVoid) {
    switch (node.getKind()) {
      case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
        JavaExpression operand = locationFromTree(node.getExpression());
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
    JavaExpression lhs = locationFromTree(node.getVariable());
    if (isDisallowedAssignmentTarget(lhs)) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitCompoundAssignment(node, aVoid);
  }

  /**
   * Returns the local variables that always hold {@code null} or an object that the given code
   * created: those that are assigned only {@linkplain #isNewOrNullOrLocal {@code new} expressions,
   * {@code null}, and other such local variables}. For example, after {@code Node[] a = new
   * Node[1]; Node[] b = flag ? a : null;}, both {@code a} and {@code b} are in the result.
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
      if (allNewOrNullOrLocal(entry.getValue())) {
        result.add(local);
      }
    }
    // Compute a greatest fixed point.  Removing a local variable from the result can make another
    // local variable that is assigned its value not fresh.
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Iterator<VariableElement> iter = result.iterator(); iter.hasNext(); ) {
        VariableElement local = iter.next();
        List<ExpressionTree> values = localAssignments.assignedValues.get(local);
        assert values != null
            : "@AssumeAssertion(nullness): result contains only keys of assignedValues";
        Set<VariableElement> valueLocals = new HashSet<>(2);
        for (ExpressionTree value : values) {
          addPossibleLocals(value, valueLocals);
        }
        if (!result.containsAll(valueLocals)) {
          iter.remove();
          changed = true;
        }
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
   * Returns true if every given expression {@linkplain #isNewOrNullOrLocal is a {@code new}
   * expression, {@code null}, or a local variable}.
   *
   * @param values expression trees
   * @return true if every given expression is a {@code new} expression, {@code null}, or a local
   *     variable
   */
  private static boolean allNewOrNullOrLocal(List<ExpressionTree> values) {
    for (ExpressionTree value : values) {
      if (!isNewOrNullOrLocal(value)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if every value that the given expression might evaluate to is a {@code new}
   * expression, the {@code null} literal, or a local variable, possibly within parentheses and
   * reference casts. A conditional expression is examined branch by branch, as in {@code b ? a :
   * null}, and an assignment expression is examined by its right-hand side, as in {@code (c = a)}.
   *
   * <p>As for {@link #isNewOrNull}, a conditional expression or an assignment expression of
   * primitive type is rejected, because boxing its result might yield a cached object.
   *
   * @param tree an expression tree
   * @return true if {@code tree} evaluates to a {@code new} expression, {@code null}, or a local
   *     variable
   */
  private static boolean isNewOrNullOrLocal(ExpressionTree tree) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (isNewOrNull(t) || possibleLocal(t) != null) {
      return true;
    }
    if (t instanceof ConditionalExpressionTree conditional) {
      return !TreeUtils.typeOf(conditional).getKind().isPrimitive()
          && isNewOrNullOrLocal(conditional.getTrueExpression())
          && isNewOrNullOrLocal(conditional.getFalseExpression());
    }
    if (t instanceof AssignmentTree assignment) {
      return !TreeUtils.typeOf(assignment).getKind().isPrimitive()
          && isNewOrNullOrLocal(assignment.getExpression());
    }
    return false;
  }

  /**
   * Returns the local variable that the given tree is, possibly within parentheses and reference
   * casts, or null if the tree is not a local variable.
   *
   * @param tree an expression tree
   * @return the local variable that {@code tree} is, or null
   */
  private static @Nullable VariableElement possibleLocal(ExpressionTree tree) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (!(stripped instanceof IdentifierTree)) {
      return null;
    }
    return LocalAssignmentScanner.localVariable(TreeUtils.elementFromTree(stripped));
  }

  /**
   * Returns the local variables that might hold an object (typically an array) that the code being
   * checked created, but that might hold or reach an object that existed before the method being
   * checked was called and whose modification the {@link SideEffectsOnly} annotation does not
   * permit. A callee that modifies such a local variable's value might modify that pre-existing
   * object. A local variable is in the result if any of the following holds:
   *
   * <ul>
   *   <li>The code stores into its contents -- an element, as in {@code a[0] = v}, or a field, as
   *       in {@code a.f = v} -- a value that is not {@linkplain #isFreshOrPermittedContent fresh or
   *       permitted}.
   *   <li>Its value {@linkplain LocalAssignmentScanner#escaped escapes}: the code stores it
   *       somewhere other than in a local variable or in the contents of another local variable's
   *       object, as in {@code this.saved = a}. Code can then modify its contents through that
   *       other location, as in {@code this.saved[0] = n}, without mentioning the local variable.
   *       Even if the {@link SideEffectsOnly} annotation permits that store, the contents are
   *       thereafter unknown. A store into the contents of the object that another local variable
   *       holds, as in {@code h.saved = a}, is an escape too if {@code h} is not {@linkplain
   *       #freshLocals fresh}, because {@code h} might hold a pre-existing object. (A store into a
   *       fresh local variable's object, as in {@code b[0] = a}, makes {@code b}'s object contain
   *       {@code a}'s object, in the sense of the next paragraph.)
   *   <li>The code that the local variable is assigned, such as {@code new Holder(n)}, might put a
   *       value that is not fresh or permitted into the object: the constructor might store its
   *       arguments, its enclosing instance, or the variables that a local or anonymous class
   *       captures.
   *   <li>It is passed, as an argument or receiver, to a call that also receives, in the same
   *       operand or in another one, a value that is not fresh, such as {@code install(a, n)} or
   *       {@code install(new Object[] {a, n})}. The callee might store that value into the
   *       contents, or might store the local variable's value into that value, so that a later
   *       modification of the contents modifies a pre-existing object. A value whose modification
   *       the annotation permits counts as not fresh here, as does a fresh local variable whose
   *       object might reach a pre-existing object, permitted or not: the callee might publish the
   *       local variable's object through it. This applies only if an object that the local
   *       variable might hold or reach might be received by more than one call that is not
   *       side-effect-free, or by one such call within a loop: otherwise, the call itself is the
   *       only one that sees the changed contents, and what the callee does to them is checked
   *       against its own annotation. Calls through different local variables count together if the
   *       local variables might hold or reach the same object; see {@link #callCounts}. The
   *       implicit call to {@code close()} on the resource of a try-with-resources statement, and
   *       the implicit call to {@code iterator()} on the {@code Iterable} of an enhanced {@code
   *       for} loop, count too. This rule does not account for a callee that stores into the
   *       contents a pre-existing object that it reaches without receiving it, such as the value of
   *       a static field.
   * </ul>
   *
   * <p>The stores are recorded per variable, not per object, so an object that two local variables
   * share must be treated alike for both. For example, after {@code Node[] a = new Node[1]; Node[]
   * b = a; b[0] = n;}, the array that {@code a} holds contains the pre-existing {@code n}. So if
   * one local variable is assigned the value of another, then either both are in the result or
   * neither is. The same holds if one local variable is assigned a value, such as a method call as
   * in {@code Node[] view = identity(a);}, that might yield an object that another local variable
   * that the value mentions holds or reaches, and for a pattern binding and the local variables
   * that the tested expression mentions; see {@link LocalAssignmentScanner#opaqueAliasPairs}. If a
   * local variable that is read from another's object, as in {@code Node[] row = box[0];}, is in
   * the result, then so is every local variable whose object it might hold. If one local variable's
   * object might contain another's, as after {@code b[0] = a} or {@code Node[] a = b[0];} (see
   * {@link LocalAssignmentScanner#contentAliasPairs}), then the container is in the result if the
   * contained one is. The contained one is in the result if the container's deeper contents might
   * change: if the container escapes or is contaminated by a call, or if the code stores a value
   * that is not fresh or permitted into an object that is reached from the container, as in {@code
   * b[0][0] = n}. A store into the container's own elements or fields, as in {@code b[1] = n}, does
   * not change the contained object.
   *
   * <p>This analysis is flow-insensitive: a store that can execute only after a call still affects
   * the checking of that call. That is conservative.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created
   * @param seOnlyExpressions expressions from a {@link SideEffectsOnly} annotation
   * @param sideEffectsOnlyLocals local variables that always hold the value of an expression that
   *     {@code seOnlyExpressions} permits to be side-effected
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param representatives a cache for {@link #canonicalize}
   * @return the local variables whose value might hold or reach a pre-existing object whose
   *     modification is not permitted
   */
  private static Set<VariableElement> localsWithNonFreshContents(
      LocalAssignmentScanner localAssignments,
      Set<VariableElement> freshLocals,
      List<JavaExpression> seOnlyExpressions,
      List<LocalVariable> sideEffectsOnlyLocals,
      AnnotatedTypeFactory atypeFactory,
      TypeMirror thisType,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives) {
    NonFreshContents sets = new NonFreshContents();
    for (VariableElement local : localAssignments.escaped) {
      sets.addDeepUnpermitted(local);
    }
    for (IPair<VariableElement, VariableElement> pair : localAssignments.storeAliasPairs) {
      if (!freshLocals.contains(pair.first)) {
        // The store, such as `h.saved = a`, might put the object that `a` holds into an object
        // that existed before the call.  That is an escape.
        sets.addDeepUnpermitted(pair.second);
      }
    }
    for (VariableElement local : localAssignments.unknownContents) {
      sets.addUnpermitted(local);
    }
    if (localAssignments.contentAssignedValues.isEmpty()
        && localAssignments.deepContentAssignedValues.isEmpty()
        && localAssignments.callSites.isEmpty()
        && sets.unpermitted.isEmpty()) {
      // Nothing can put a local variable in the result.
      return sets.unpermitted;
    }

    // Pairs of local variables that might hold the same object, because the first is assigned the
    // value of the second.
    List<IPair<VariableElement, VariableElement>> identityPairs = new ArrayList<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      Set<VariableElement> aliased = new HashSet<>(1);
      for (ExpressionTree value : entry.getValue()) {
        addPossibleLocals(value, aliased);
      }
      for (VariableElement other : aliased) {
        identityPairs.add(IPair.of(entry.getKey(), other));
      }
    }
    // A local variable that might hold the result of a method call, a pattern binding, and so on,
    // is treated as if it were assigned each local variable that the value mentions.
    identityPairs.addAll(localAssignments.opaqueAliasPairs);

    PointsTo pointsTo = PointsTo.compute(localAssignments, identityPairs);
    Map<VariableElement, Integer> callCounts = callCounts(localAssignments, pointsTo);

    // Compute a least fixed point.  Adding a local variable to a set can make a stored value or an
    // operand that is that local variable no longer fresh, and can affect the local variable's
    // aliases and the objects that its object contains or is contained in.
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
          localAssignments.contentAssignedValues.entrySet()) {
        VariableElement local = entry.getKey();
        for (ExpressionTree value : entry.getValue()) {
          if (!sets.unpermitted.contains(local)
              && !isFreshOrPermittedContent(
                  value,
                  freshLocals,
                  sets.unpermitted,
                  seOnlyExpressions,
                  sideEffectsOnlyLocals,
                  atypeFactory,
                  thisType,
                  representatives,
                  true)) {
            changed |= sets.addUnpermitted(local);
          }
          if (!sets.preExisting.contains(local)
              && !isFreshOrPermittedContent(
                  value,
                  freshLocals,
                  sets.preExisting,
                  seOnlyExpressions,
                  sideEffectsOnlyLocals,
                  atypeFactory,
                  thisType,
                  representatives,
                  false)) {
            changed |= sets.addPreExisting(local);
          }
        }
      }
      for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
          localAssignments.deepContentAssignedValues.entrySet()) {
        VariableElement local = entry.getKey();
        for (ExpressionTree value : entry.getValue()) {
          if (!sets.deepUnpermitted.contains(local)
              && !isFreshOrPermittedContent(
                  value,
                  freshLocals,
                  sets.unpermitted,
                  seOnlyExpressions,
                  sideEffectsOnlyLocals,
                  atypeFactory,
                  thisType,
                  representatives,
                  true)) {
            changed |= sets.addDeepUnpermitted(local);
          }
          if (!sets.deepPreExisting.contains(local)
              && !isFreshOrPermittedContent(
                  value,
                  freshLocals,
                  sets.preExisting,
                  seOnlyExpressions,
                  sideEffectsOnlyLocals,
                  atypeFactory,
                  thisType,
                  representatives,
                  false)) {
            changed |= sets.addDeepPreExisting(local);
          }
        }
      }
      for (CallSite callSite : localAssignments.callSites) {
        List<ExpressionTree> operands = callSite.operands();
        for (int i = 0; i < operands.size(); i++) {
          for (VariableElement local : callSite.operandLocals().get(i)) {
            if (sets.deepUnpermitted.contains(local) || callCounts.getOrDefault(local, 0) < 2) {
              continue;
            }
            boolean contaminated = callSite.implicitReceiver();
            // Operand `i` itself is examined too:  `new Object[] {a, n}` carries both `a` and `n`.
            for (int j = 0; j < operands.size() && !contaminated; j++) {
              if (j == i
                  && (callSite.resourceVariable()
                      || Objects.equals(possibleLocal(operands.get(j)), local))) {
                // The operand is the local variable itself, so it gives the callee no object other
                // than the local variable's own.  Even if the local variable might hold a
                // pre-existing object, as `b` does after `b = fresh; b = p;`, the callee cannot
                // store that object into a different one.  The operand contaminates only if the
                // local variable's object might reach a pre-existing object, which the callee
                // might store the object into.
                contaminated = sets.preExisting.contains(local);
                continue;
              }
              // A permitted value contaminates too:  the callee might store the local variable's
              // value into it, after which the contents can be modified without mentioning the
              // local variable.  So does a fresh local variable whose object reaches such a value.
              contaminated =
                  !isFreshOrPermittedContent(
                      operands.get(j),
                      freshLocals,
                      sets.preExisting,
                      seOnlyExpressions,
                      sideEffectsOnlyLocals,
                      atypeFactory,
                      thisType,
                      representatives,
                      false);
            }
            if (contaminated) {
              changed |= sets.addDeepUnpermitted(local);
            }
          }
        }
      }
      for (IPair<VariableElement, VariableElement> pair : identityPairs) {
        changed |= sets.addLike(pair.first, pair.second);
        changed |= sets.addLike(pair.second, pair.first);
      }
      for (IPair<VariableElement, VariableElement> pair : localAssignments.contentAliasPairs) {
        changed |= sets.addContainment(pair.first, pair.second);
      }
      // A local variable that is read from another's object, as `row` is in `Node[] row = box[0];`,
      // might hold any object in that object's contents, such as the object that `a` holds after
      // `Node[][] box = {a};`.  If `row`'s object escapes, so does `a`'s object.  (The analysis
      // does not distinguish the elements or fields of an object, so if `box` also contains `c`'s
      // object, then `c`'s object is treated as escaping too.)
      for (Map.Entry<VariableElement, Set<VariableElement>> entry :
          pointsTo.pointsTo().entrySet()) {
        VariableElement local = entry.getKey();
        for (VariableElement object : entry.getValue()) {
          if (!object.equals(local)) {
            changed |= sets.addLike(object, local);
          }
        }
      }
    }
    return sets.unpermitted;
  }

  /**
   * The sets of local variables that {@link DisallowedSideEffects#localsWithNonFreshContents}
   * computes. The add methods maintain these subset relations: {@link #deepUnpermitted} is a subset
   * of {@link #unpermitted} and of {@link #deepPreExisting}, each of which is a subset of {@link
   * #preExisting}.
   */
  private static class NonFreshContents {

    /**
     * The local variables whose object might hold or reach an object that existed before the call
     * and whose modification the {@link SideEffectsOnly} annotation does not permit. This is the
     * result of {@link DisallowedSideEffects#localsWithNonFreshContents}.
     */
    final Set<VariableElement> unpermitted = new HashSet<>(2);

    /**
     * The local variables whose object might hold or reach an object that existed before the call,
     * even one whose modification the {@link SideEffectsOnly} annotation permits. A callee that
     * receives such a local variable might store another value into that object.
     */
    final Set<VariableElement> preExisting = new HashSet<>(2);

    /**
     * The local variables in {@link #unpermitted} such that every object that is reached from their
     * object, at any depth, might have changed: their object has escaped or has been passed to a
     * contaminating call, or the code stores a value that is not fresh or permitted into an object
     * that is reached from it. The objects that their object contains are in {@link #unpermitted}
     * too.
     */
    final Set<VariableElement> deepUnpermitted = new HashSet<>(2);

    /**
     * The local variables in {@link #preExisting} such that the objects that their object contains
     * might hold or reach an object that existed before the call; see {@link #deepUnpermitted}.
     */
    final Set<VariableElement> deepPreExisting = new HashSet<>(2);

    /** Creates a new NonFreshContents, all of whose sets are empty. */
    NonFreshContents() {}

    /**
     * Adds the given local variable to {@link #unpermitted} and {@link #preExisting}.
     *
     * @param local a local variable
     * @return true if a set changed
     */
    boolean addUnpermitted(VariableElement local) {
      boolean changed = unpermitted.add(local);
      changed |= preExisting.add(local);
      return changed;
    }

    /**
     * Adds the given local variable to {@link #preExisting}.
     *
     * @param local a local variable
     * @return true if the set changed
     */
    boolean addPreExisting(VariableElement local) {
      return preExisting.add(local);
    }

    /**
     * Adds the given local variable to every set.
     *
     * @param local a local variable
     * @return true if a set changed
     */
    boolean addDeepUnpermitted(VariableElement local) {
      boolean changed = deepUnpermitted.add(local);
      changed |= deepPreExisting.add(local);
      changed |= addUnpermitted(local);
      return changed;
    }

    /**
     * Adds the given local variable to {@link #deepPreExisting} and {@link #preExisting}.
     *
     * @param local a local variable
     * @return true if a set changed
     */
    boolean addDeepPreExisting(VariableElement local) {
      boolean changed = deepPreExisting.add(local);
      changed |= preExisting.add(local);
      return changed;
    }

    /**
     * Adds {@code to} to every set that contains {@code from}, because they might hold the same
     * object.
     *
     * @param to a local variable
     * @param from a local variable
     * @return true if a set changed
     */
    boolean addLike(VariableElement to, VariableElement from) {
      boolean changed = false;
      if (deepUnpermitted.contains(from)) {
        changed |= addDeepUnpermitted(to);
      }
      if (unpermitted.contains(from)) {
        changed |= addUnpermitted(to);
      }
      if (deepPreExisting.contains(from)) {
        changed |= addDeepPreExisting(to);
      }
      if (preExisting.contains(from)) {
        changed |= addPreExisting(to);
      }
      return changed;
    }

    /**
     * Updates the sets for two local variables such that the object that {@code container} holds
     * might contain the object that {@code contained} holds. Whatever the contained object reaches,
     * the container reaches too. If the container's deeper contents might have changed, then so
     * might the contained object and what it reaches. But a store into the container's own elements
     * or fields does not change the contained object.
     *
     * @param container a local variable
     * @param contained a local variable whose object might be in the contents of {@code
     *     container}'s object
     * @return true if a set changed
     */
    boolean addContainment(VariableElement container, VariableElement contained) {
      boolean changed = false;
      if (unpermitted.contains(contained)) {
        changed |= addUnpermitted(container);
      }
      if (preExisting.contains(contained)) {
        changed |= addPreExisting(container);
      }
      if (deepUnpermitted.contains(container)) {
        changed |= addDeepUnpermitted(contained);
      }
      if (deepPreExisting.contains(container)) {
        changed |= addDeepPreExisting(contained);
      }
      return changed;
    }
  }

  /**
   * Returns, for each local variable that a call in the code being checked receives, the largest
   * number of calls that might receive an object that the local variable might hold or reach. A
   * call within a loop counts twice. Only calls that are not side-effect-free are counted; see
   * {@link LocalAssignmentScanner#callSites}.
   *
   * <p>This is computed over abstract objects. Each local variable stands for the objects that it
   * is assigned other than by copying another local variable's value. A local variable might hold
   * the objects that it stands for, those that the local variables whose values it is assigned
   * might hold, and, if it is assigned a value that is read from another local variable's object,
   * as in {@code Node[] row = a[0];}, those that are reached from that object. So after {@code
   * Node[] b = a;}, a call that receives {@code a} and a call that receives {@code b} count
   * together, but after {@code Node[] choice = flag ? a : b;}, a call that receives {@code a} and a
   * call that receives {@code b} do not, even though a call that receives {@code choice} counts
   * with each of them.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param pointsToResult the abstract objects that each local variable might hold, and the
   *     contents of each abstract object
   * @return for each local variable that a call receives, the largest number of calls that might
   *     receive an object that it might hold or reach
   */
  private static Map<VariableElement, Integer> callCounts(
      LocalAssignmentScanner localAssignments, PointsTo pointsToResult) {
    Map<VariableElement, Set<VariableElement>> pointsTo = pointsToResult.pointsTo();
    Map<VariableElement, Set<VariableElement>> contents = pointsToResult.contents();

    Map<VariableElement, Integer> objectCallCounts = new HashMap<>(2);
    for (CallSite callSite : localAssignments.callSites) {
      Set<VariableElement> received = new HashSet<>(2);
      for (VariableElement local : callSite.locals()) {
        received.addAll(pointsTo(pointsTo, local));
      }
      for (VariableElement object : reachableObjects(received, contents)) {
        objectCallCounts.merge(object, callSite.inLoop() ? 2 : 1, Integer::sum);
      }
    }

    Map<VariableElement, Integer> result = new HashMap<>(2);
    for (CallSite callSite : localAssignments.callSites) {
      for (VariableElement local : callSite.locals()) {
        if (result.containsKey(local)) {
          continue;
        }
        int max = 0;
        for (VariableElement object : reachableObjects(pointsTo(pointsTo, local), contents)) {
          max = Math.max(max, objectCallCounts.getOrDefault(object, 0));
        }
        result.put(local, max);
      }
    }
    return result;
  }

  /**
   * The abstract objects that each local variable might hold, and the abstract objects that might
   * be in the contents of each abstract object. See {@link #callCounts}.
   *
   * @param pointsTo maps each local variable to the abstract objects that it might hold
   * @param contents maps each abstract object to the abstract objects that might be in its contents
   */
  private record PointsTo(
      Map<VariableElement, Set<VariableElement>> pointsTo,
      Map<VariableElement, Set<VariableElement>> contents) {

    /**
     * Computes the abstract objects that each local variable might hold, and the contents of each
     * abstract object.
     *
     * @param localAssignments the assignments to local variables in the code being checked
     * @param identityPairs pairs of local variables such that the first might hold the objects that
     *     the second holds
     * @return the abstract objects that each local variable might hold, and the contents of each
     */
    static PointsTo compute(
        LocalAssignmentScanner localAssignments,
        List<IPair<VariableElement, VariableElement>> identityPairs) {
      Map<VariableElement, Set<VariableElement>> pointsTo = new HashMap<>(2);
      Map<VariableElement, Set<VariableElement>> contents = new HashMap<>(2);
      boolean changed = true;
      while (changed) {
        changed = false;
        for (IPair<VariableElement, VariableElement> pair : identityPairs) {
          // Copy the source, which is the same set as the target if a variable is assigned itself.
          List<VariableElement> source =
              new ArrayList<>(DisallowedSideEffects.pointsTo(pointsTo, pair.second));
          changed |= DisallowedSideEffects.pointsTo(pointsTo, pair.first).addAll(source);
        }
        for (IPair<VariableElement, VariableElement> pair : localAssignments.contentAliasPairs) {
          Set<VariableElement> containedObjects =
              DisallowedSideEffects.pointsTo(pointsTo, pair.second);
          for (VariableElement container :
              new ArrayList<>(DisallowedSideEffects.pointsTo(pointsTo, pair.first))) {
            changed |=
                contents.computeIfAbsent(container, k -> new HashSet<>(2)).addAll(containedObjects);
          }
        }
        for (IPair<VariableElement, VariableElement> pair : localAssignments.projectionPairs) {
          Set<VariableElement> read = new HashSet<>(2);
          for (VariableElement container : DisallowedSideEffects.pointsTo(pointsTo, pair.first)) {
            Set<VariableElement> containedObjects = contents.get(container);
            if (containedObjects != null) {
              read.addAll(containedObjects);
            }
          }
          changed |=
              DisallowedSideEffects.pointsTo(pointsTo, pair.second)
                  .addAll(reachableObjects(read, contents));
        }
      }
      return new PointsTo(pointsTo, contents);
    }
  }

  /**
   * Returns the abstract objects that the given local variable might hold, according to the given
   * map, adding an entry for the local variable if there is none. Initially, a local variable might
   * hold only the abstract object that it stands for. See {@link #callCounts}.
   *
   * @param pointsTo maps each local variable to the abstract objects that it might hold
   * @param local a local variable
   * @return the modifiable set of abstract objects that {@code local} might hold
   */
  private static Set<VariableElement> pointsTo(
      Map<VariableElement, Set<VariableElement>> pointsTo, VariableElement local) {
    return pointsTo.computeIfAbsent(local, k -> singletonSet(k));
  }

  /**
   * Returns the given abstract objects, and those that might be in their contents, transitively.
   *
   * @param start abstract objects
   * @param contents maps each abstract object to the abstract objects that might be in its contents
   * @return the abstract objects that are reachable from {@code start}, including those in it
   */
  private static Set<VariableElement> reachableObjects(
      Set<VariableElement> start, Map<VariableElement, Set<VariableElement>> contents) {
    Set<VariableElement> result = new HashSet<>(start);
    ArrayDeque<VariableElement> worklist = new ArrayDeque<>(start);
    while (!worklist.isEmpty()) {
      Set<VariableElement> containedObjects = contents.get(worklist.pop());
      if (containedObjects != null) {
        for (VariableElement contained : containedObjects) {
          if (result.add(contained)) {
            worklist.push(contained);
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns a new modifiable set that contains only the given local variable.
   *
   * @param local a local variable
   * @return a new modifiable set that contains only {@code local}
   */
  private static Set<VariableElement> singletonSet(VariableElement local) {
    Set<VariableElement> result = new HashSet<>(2);
    result.add(local);
    return result;
  }

  /**
   * Returns true if storing the given value into the contents of a fresh object does not make the
   * object hold a pre-existing object whose modification the {@link SideEffectsOnly} annotation
   * does not permit. That is, every value that the tree might evaluate to (in the sense of {@link
   * #addPossibleValues}) is one of these:
   *
   * <ul>
   *   <li>a value of primitive type or of an immutable JDK type, such as String,
   *   <li>the {@code null} literal,
   *   <li>a {@code new} expression for an array whose initializer elements (if any) satisfy this
   *       predicate,
   *   <li>a {@code new} expression for an object whose arguments and written enclosing instance (if
   *       any) satisfy this predicate, and that {@linkplain
   *       LocalAssignmentScanner#mightRetainUnwrittenValues retains no value that it is not
   *       passed}; the constructor might store its arguments in the new object,
   *   <li>a local variable in {@code freshLocals} but not in {@code nonFreshContentsLocals}, or an
   *       element of the array that such a local variable holds, as in {@code a[0]} or {@code
   *       a[0][1]}, or
   *   <li>if {@code allowPermitted} is true, an expression whose modification {@code
   *       seOnlyExpressions} or {@code sideEffectsOnlyLocals} permits.
   * </ul>
   *
   * <p>An element of a fresh array whose local variable is not in {@code nonFreshContentsLocals}
   * satisfies this predicate, because every value stored into that array does. By contrast, a field
   * of a fresh object does not: the object's constructor might have stored a pre-existing object
   * there.
   *
   * @param value an expression tree that is stored into the contents of an object
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created
   * @param nonFreshContentsLocals the local variables currently known to hold an object that might
   *     hold a pre-existing object whose modification is not permitted
   * @param seOnlyExpressions expressions from a {@link SideEffectsOnly} annotation
   * @param sideEffectsOnlyLocals local variables that always hold the value of an expression that
   *     {@code seOnlyExpressions} permits to be side-effected
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param representatives a cache for {@link #canonicalize}
   * @param allowPermitted true if a value whose modification the {@link SideEffectsOnly} annotation
   *     permits satisfies this predicate
   * @return true if storing {@code value} into the contents of a fresh object keeps the object free
   *     of pre-existing objects whose modification is not permitted
   */
  private static boolean isFreshOrPermittedContent(
      ExpressionTree value,
      Set<VariableElement> freshLocals,
      Set<VariableElement> nonFreshContentsLocals,
      List<JavaExpression> seOnlyExpressions,
      List<LocalVariable> sideEffectsOnlyLocals,
      AnnotatedTypeFactory atypeFactory,
      TypeMirror thisType,
      Map<IPair<ExecutableElement, TypeElement>, ExecutableElement> representatives,
      boolean allowPermitted) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
    if (TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))) {
      return true;
    }
    // The subexpressions, every one of which must satisfy this predicate.
    List<? extends ExpressionTree> parts;
    if (stripped instanceof ConditionalExpressionTree conditional) {
      parts = List.of(conditional.getTrueExpression(), conditional.getFalseExpression());
    } else if (stripped instanceof AssignmentTree assignment) {
      parts = List.of(assignment.getExpression());
    } else if (stripped instanceof NewArrayTree newArray) {
      List<? extends ExpressionTree> initializers = newArray.getInitializers();
      parts = initializers == null ? Collections.emptyList() : initializers;
    } else if (stripped instanceof NewClassTree newClass) {
      if (LocalAssignmentScanner.mightRetainUnwrittenValues(newClass)) {
        return false;
      }
      parts = LocalAssignmentScanner.constructorOperands(newClass);
    } else {
      if (stripped.getKind() == Tree.Kind.NULL_LITERAL) {
        return true;
      }
      ExpressionTree array = stripped;
      while (array instanceof ArrayAccessTree arrayAccess) {
        array = TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression());
      }
      VariableElement local = possibleLocal(array);
      if (local != null && freshLocals.contains(local) && !nonFreshContentsLocals.contains(local)) {
        return true;
      }
      return allowPermitted
          && permitsModification(
              locationFromTree(stripped),
              seOnlyExpressions,
              sideEffectsOnlyLocals,
              atypeFactory,
              thisType,
              representatives);
    }
    for (ExpressionTree part : parts) {
      if (!isFreshOrPermittedContent(
          part,
          freshLocals,
          nonFreshContentsLocals,
          seOnlyExpressions,
          sideEffectsOnlyLocals,
          atypeFactory,
          thisType,
          representatives,
          allowPermitted)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Adds to {@code locals} the local variables whose value the given tree might evaluate to, in the
   * sense of {@link #addPossibleValues}.
   *
   * @param tree an expression tree
   * @param locals the set to which to add the local variables
   */
  private static void addPossibleLocals(ExpressionTree tree, Set<VariableElement> locals) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (stripped instanceof ConditionalExpressionTree conditional) {
      addPossibleLocals(conditional.getTrueExpression(), locals);
      addPossibleLocals(conditional.getFalseExpression(), locals);
    } else if (stripped instanceof AssignmentTree assignment) {
      addPossibleLocals(assignment.getExpression(), locals);
    } else if (stripped instanceof IdentifierTree) {
      VariableElement local =
          LocalAssignmentScanner.localVariable(TreeUtils.elementFromTree(stripped));
      if (local != null) {
        locals.add(local);
      }
    }
  }

  /**
   * Collects the values that are assigned to each local variable, the values that are stored into
   * the contents of the object that each local variable holds, the local variables whose values
   * escape, and the calls that are passed local variables.
   *
   * <p>Like {@link DisallowedSideEffects} itself, this scanner does not descend into the body of a
   * lambda or of a local or anonymous class. Such a body runs only when a method of the functional
   * interface or of the class is called, and that call is checked where it appears. Furthermore,
   * such a body cannot assign to a local variable of the code being checked: Java permits the body
   * to use a local variable of an enclosing method only if that variable is effectively final, and
   * assigning to a variable makes it not effectively final. Skipping the body keeps facts about
   * code that might never run, such as aliases between the body's own local variables and those of
   * the code being checked, out of the analysis. The scanner does record which local variables of
   * the code being checked a named local class captures, because creating an object of the class
   * might store them into the object; see {@link #localClassCaptures}.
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

    /**
     * The values stored into an element or field of the object that each local variable holds, as
     * in {@code a[i] = v} or {@code a.f = v}. Such an assignment does not change which object the
     * variable holds, so it is kept separate from {@link #assignedValues}. It is relevant to
     * whether the object might hold or reach a pre-existing object; see {@link
     * DisallowedSideEffects#localsWithNonFreshContents}. The elements of an array initializer that
     * is assigned to the variable, as in {@code Node[] a = {n};}, and the arguments of a
     * constructor call that is assigned to it, as in {@code Holder a = new Holder(n);}, are
     * recorded too; see {@link #recordInitialContents}. A value of primitive type or of an
     * immutable JDK type is not recorded; see {@link #recordContent}. A stored array initializer,
     * as in {@code a[0] = new Node[] {n};}, is recorded as is; {@link
     * DisallowedSideEffects#isFreshOrPermittedContent} examines its elements.
     *
     * <p>A store that might change an object that is reached from the variable's object, rather
     * than the variable's object itself, is recorded in {@link #deepContentAssignedValues} instead.
     */
    final Map<VariableElement, List<ExpressionTree>> contentAssignedValues = new HashMap<>(2);

    /**
     * The values stored into the contents of an object that might be reached from the object that
     * each local variable holds, as in {@code a[i][j] = v} or {@code a[i].f = v}. Such a store
     * might change an object that another local variable holds, such as {@code b} after {@code a[0]
     * = b}. The value is recorded for every local variable that the assignment target mentions,
     * other than in an array index, because the target's location might be reached through any of
     * them. See {@link #contentAssignedValues}, which records a store into the variable's own
     * object.
     */
    final Map<VariableElement, List<ExpressionTree>> deepContentAssignedValues = new HashMap<>(2);

    /**
     * The local variables whose value might be stored somewhere other than in a local variable or
     * in the contents of the object that a local variable holds (for which see {@link
     * #contentAliasPairs}), as in {@code this.saved = a} or {@code p[0] = a} where {@code p} is a
     * formal parameter. After such a store, code can modify the object that the local variable
     * holds without mentioning the local variable. Every local variable that the stored value
     * mentions is included, as {@code a} is for {@code this.saved = a[0]}.
     */
    final Set<VariableElement> escaped = new HashSet<>(2);

    /**
     * The local variables that are assigned a new object that might hold a value that the code does
     * not show being stored into it, such as the implicit enclosing instance of an inner class, or
     * a variable that an anonymous or local class captures. See {@link #recordInitialContents}.
     */
    final Set<VariableElement> unknownContents = new HashSet<>(2);

    /**
     * Pairs of local variables such that the object that the second holds might be in the contents
     * of the object that the first holds. That is so after a store such as {@code a[0] = b}, after
     * an initialization such as {@code Node[][] a = {b};} or {@code Holder a = new Holder(b);}, if
     * the first is assigned a new object of a local or anonymous class that captures the second, if
     * the first is assigned a lambda that captures the second or a bound method reference whose
     * receiver mentions the second, and if the second is read from the contents of the first, as in
     * {@code Node[] b = a[0];} or {@code for (Node[] b : a)}. Thereafter, the contents of the
     * object that {@code b} holds can be changed through {@code a}.
     */
    final List<IPair<VariableElement, VariableElement>> contentAliasPairs = new ArrayList<>(2);

    /**
     * The pairs in {@link #contentAliasPairs} that record a store, as in {@code a[0] = b} or {@code
     * a.f.g = b}. If the first local variable might hold an object that existed before the call,
     * then the store puts the second one's object into pre-existing state.
     */
    final List<IPair<VariableElement, VariableElement>> storeAliasPairs = new ArrayList<>(2);

    /**
     * The pairs in {@link #contentAliasPairs} that record a read: the second local variable is
     * assigned a value that is read from the contents of the object that the first holds, as in
     * {@code Node[] b = a[0];} or {@code for (Node[] b : a)}. The second might therefore hold any
     * object that is in those contents.
     */
    final List<IPair<VariableElement, VariableElement>> projectionPairs = new ArrayList<>(2);

    /**
     * Pairs of local variables such that the first might hold an object that the second holds or
     * reaches, by way of a value that the analysis does not model precisely. That is so if the
     * first is assigned a value such as a method call or a {@code switch} expression that mentions
     * the second, as in {@code Node[] view = identity(a);} (see {@link #addOpaqueSources}); if the
     * first is a pattern binding and the second is mentioned in the tested expression, as in {@code
     * x instanceof Node[] row}; and if the first is the variable of an enhanced {@code for} loop
     * over an array initializer that mentions the second, as in {@code for (Node[] row : new
     * Node[][] {a})} (see {@link #recordElementSources}). {@link
     * DisallowedSideEffects#localsWithNonFreshContents} treats them like a local variable that is
     * assigned another's value.
     */
    final List<IPair<VariableElement, VariableElement>> opaqueAliasPairs = new ArrayList<>(2);

    /**
     * The expressions that the enclosing {@code instanceof} expressions and {@code switch}
     * statements and expressions test against patterns, innermost first. A pattern binding holds
     * the value of the innermost one, or a component of it.
     */
    private final ArrayDeque<ExpressionTree> patternTargets = new ArrayDeque<>(1);

    /**
     * The calls, other than calls to side-effect-free methods, that are passed a local variable,
     * including the implicit call to {@code close()} on the resource of a try-with-resources
     * statement and the implicit call to {@code iterator()} on the {@code Iterable} of an enhanced
     * {@code for} loop.
     */
    final List<CallSite> callSites = new ArrayList<>(2);

    /**
     * The local variables that each named local class that is declared in the code being checked
     * captures: those that its body mentions, other than those declared within it, and those that
     * its superclass captures if that is also such a class. Creating an object of the class might
     * store them into the object.
     */
    private final Map<TypeElement, Set<VariableElement>> localClassCaptures = new HashMap<>(1);

    /** The type factory, for determining which methods are side-effect-free. */
    private final AnnotatedTypeFactory atypeFactory;

    /** True if every method should be assumed to be side-effect-free. */
    private final boolean assumeSideEffectFree;

    /** True if every getter should be assumed to be side-effect-free. */
    private final boolean assumePureGetters;

    /** The number of loops that enclose the tree being scanned. */
    private int loopDepth = 0;

    /**
     * Creates a LocalAssignmentScanner.
     *
     * @param atypeFactory the type factory, for determining which methods are side-effect-free
     * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
     * @param assumePureGetters true if every getter should be assumed to be side-effect-free
     */
    LocalAssignmentScanner(
        AnnotatedTypeFactory atypeFactory,
        boolean assumeSideEffectFree,
        boolean assumePureGetters) {
      this.atypeFactory = atypeFactory;
      this.assumeSideEffectFree = assumeSideEffectFree;
      this.assumePureGetters = assumePureGetters;
    }

    @Override
    public Void visitForLoop(ForLoopTree node, Void aVoid) {
      // The initializer is executed once each time the loop statement is executed, so it is
      // scanned at the enclosing loop depth.  The condition, the update, and the body can repeat.
      scan(node.getInitializer(), aVoid);
      loopDepth++;
      try {
        scan(node.getCondition(), aVoid);
        scan(node.getUpdate(), aVoid);
        scan(node.getStatement(), aVoid);
        return null;
      } finally {
        loopDepth--;
      }
    }

    @Override
    public Void visitWhileLoop(WhileLoopTree node, Void aVoid) {
      loopDepth++;
      try {
        return super.visitWhileLoop(node, aVoid);
      } finally {
        loopDepth--;
      }
    }

    @Override
    public Void visitDoWhileLoop(DoWhileLoopTree node, Void aVoid) {
      loopDepth++;
      try {
        return super.visitDoWhileLoop(node, aVoid);
      } finally {
        loopDepth--;
      }
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree node, Void aVoid) {
      ExecutableElement invokedElem = TreeUtils.elementFromUse(node);
      if (invokedElem != null
          && !modifiesNothing(invokedElem, atypeFactory, assumeSideEffectFree, assumePureGetters)) {
        List<ExpressionTree> operands = new ArrayList<>(node.getArguments().size() + 1);
        ExpressionTree receiver = TreeUtils.getReceiverTree(node);
        boolean isStatic = ElementUtils.isStatic(invokedElem);
        // A static method does not receive the receiver expression, as in `Util.m(a)`.
        if (receiver != null && !isStatic) {
          operands.add(receiver);
        }
        operands.addAll(node.getArguments());
        // A call such as `m(a)` to an instance method has the implicit receiver `this`.  A
        // `this(...)` or `super(...)` call has no receiver tree either; its receiver is the object
        // under construction.
        boolean implicitReceiver = receiver == null && !isStatic;
        recordCallSite(operands, implicitReceiver);
      }
      return super.visitMethodInvocation(node, aVoid);
    }

    @Override
    public Void visitNewClass(NewClassTree node, Void aVoid) {
      ExecutableElement constructorElt = TreeUtils.elementFromUse(node);
      if (constructorElt != null
          && !modifiesNothing(
              constructorElt, atypeFactory, assumeSideEffectFree, assumePureGetters)) {
        List<ExpressionTree> operands = constructorOperands(node);
        boolean retainsUnwritten = mightRetainUnwrittenValues(node);
        if (retainsUnwritten && !capturedLocals(node).isEmpty()) {
          // The constructor receives the variables that the class captures.  The `new` expression
          // stands for them: `mentionedLocals` of it includes them.
          operands.add(node);
        }
        recordCallSite(operands, retainsUnwritten);
      }
      return super.visitNewClass(node, aVoid);
    }

    /**
     * Returns the local variables that the class of the object that the given {@code new}
     * expression creates captures, and that the constructor therefore receives without the call
     * site writing them: for an anonymous class, those that its body mentions; for a named local
     * class, those in {@link #localClassCaptures}. Either way, the captures of a superclass that is
     * a named local class are included.
     *
     * @param newClass a {@code new} expression for an object
     * @return the local variables that the new object's class captures
     */
    private Set<VariableElement> capturedLocals(NewClassTree newClass) {
      ClassTree body = newClass.getClassBody();
      if (body != null) {
        return capturedLocals(body);
      }
      Element classElt = TreeUtils.elementFromUse(newClass).getEnclosingElement();
      Set<VariableElement> captured = localClassCaptures.get(classElt);
      return captured == null ? Collections.emptySet() : captured;
    }

    /**
     * Returns the local variables that the given class captures: those that its body mentions,
     * other than those declared within it, and those that its superclass captures if that is a
     * named local class in {@link #localClassCaptures}.
     *
     * @param classTree the declaration of a local or anonymous class, or of an anonymous class body
     * @return the local variables that the class captures
     */
    private Set<VariableElement> capturedLocals(ClassTree classTree) {
      Set<VariableElement> result = mentionedLocals(classTree, false);
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitVariable(VariableTree node, Void aVoid) {
          VariableElement declared = TreeUtils.elementFromDeclaration(node);
          if (declared != null) {
            result.remove(declared);
          }
          return super.visitVariable(node, aVoid);
        }
      }.scan(classTree, null);
      TypeElement classElt = TreeUtils.elementFromDeclaration(classTree);
      if (classElt != null) {
        result.addAll(superclassCaptures(classElt));
      }
      return result;
    }

    /**
     * Returns the local variables that the superclass of the given class captures, if the
     * superclass is a named local class in {@link #localClassCaptures}, and the empty set
     * otherwise. The superclass's constructor runs when an object of the given class is created.
     *
     * @param classElt a class
     * @return the local variables that the superclass of {@code classElt} captures
     */
    private Set<VariableElement> superclassCaptures(TypeElement classElt) {
      TypeMirror superclass = classElt.getSuperclass();
      if (superclass.getKind() != TypeKind.DECLARED) {
        return Collections.emptySet();
      }
      Set<VariableElement> captured =
          localClassCaptures.get(((DeclaredType) superclass).asElement());
      return captured == null ? Collections.emptySet() : captured;
    }

    @Override
    public Void visitTry(TryTree node, Void aVoid) {
      // Each resource's `close()` method is called when the block exits.  See
      // `DisallowedSideEffects.visitTry`.
      for (Tree resource : node.getResources()) {
        Set<VariableElement> locals;
        // The tree that stands for the receiver of `close()`.
        ExpressionTree operand;
        boolean resourceVariable;
        if (resource instanceof VariableTree variableTree) {
          locals = new HashSet<>(1);
          VariableElement local = localVariable(TreeUtils.elementFromDeclaration(variableTree));
          if (local != null) {
            locals.add(local);
          }
          // A resource variable is final, so it holds the value of its initializer.
          operand = variableTree.getInitializer();
          resourceVariable = true;
        } else {
          operand = (ExpressionTree) resource;
          locals = mentionedLocals(operand);
          resourceVariable = false;
        }
        ExecutableElement closeMethod =
            ElementUtils.resolveNoArgumentCall(
                TreeUtils.typeOf(resource), "close", atypeFactory.getProcessingEnv());
        if (!locals.isEmpty()
            && (closeMethod == null
                || !modifiesNothing(
                    closeMethod, atypeFactory, assumeSideEffectFree, assumePureGetters))) {
          // The call has no operand other than its receiver, the resource.  It counts as a call
          // that receives the resource, and the resource contaminates itself if it reaches a
          // pre-existing object; see `localsWithNonFreshContents`.
          List<ExpressionTree> operands =
              operand == null ? Collections.emptyList() : Collections.singletonList(operand);
          List<Set<VariableElement>> operandLocals =
              operand == null ? Collections.emptyList() : Collections.singletonList(locals);
          callSites.add(
              new CallSite(
                  locals, operands, operandLocals, false, loopDepth > 0, resourceVariable));
        }
      }
      return super.visitTry(node, aVoid);
    }

    /**
     * Records a call, if some operand of it mentions a local variable.
     *
     * @param operands the receiver (if written, and if the callee receives it) and the arguments of
     *     the call
     * @param implicitReceiver true if the call has a receiver or enclosing instance that is not
     *     written, or might retain a captured variable; see {@link CallSite}
     */
    private void recordCallSite(List<ExpressionTree> operands, boolean implicitReceiver) {
      Set<VariableElement> allLocals = new HashSet<>(2);
      List<Set<VariableElement>> operandLocals = new ArrayList<>(operands.size());
      for (ExpressionTree operand : operands) {
        // An operand of primitive type or of an immutable JDK type, such as `a.length`, gives the
        // callee no reference to the objects that the local variables it mentions hold.  Any call
        // within the operand is recorded separately when the scanner reaches it.
        Set<VariableElement> locals =
            TypesUtils.isImmutableTypeInJdk(
                    TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(operand)))
                ? new HashSet<>(0)
                : mentionedLocals(operand);
        operandLocals.add(locals);
        allLocals.addAll(locals);
      }
      if (!allLocals.isEmpty()) {
        callSites.add(
            new CallSite(
                allLocals, operands, operandLocals, implicitReceiver, loopDepth > 0, false));
      }
    }

    /**
     * Returns the values that the given {@code new} expression passes to the constructor and that
     * the call site writes: the enclosing instance, if written, as in {@code outer.new Inner()},
     * and the arguments.
     *
     * @param newClass a {@code new} expression for an object
     * @return the enclosing instance (if written) and the arguments of {@code newClass}
     */
    static List<ExpressionTree> constructorOperands(NewClassTree newClass) {
      List<ExpressionTree> result = new ArrayList<>(newClass.getArguments().size() + 1);
      ExpressionTree enclosing = newClass.getEnclosingExpression();
      if (enclosing != null) {
        result.add(enclosing);
      }
      result.addAll(newClass.getArguments());
      return result;
    }

    /**
     * Returns true if the object that the given {@code new} expression creates might hold a value
     * that the call site does not write as an operand: an implicit enclosing instance, which is
     * {@code this}, or a variable that an anonymous or local class captures.
     *
     * @param newClass a {@code new} expression for an object
     * @return true if the new object might hold a value that is not one of {@link
     *     #constructorOperands}
     */
    static boolean mightRetainUnwrittenValues(NewClassTree newClass) {
      if (newClass.getClassBody() != null) {
        // An anonymous class.
        return true;
      }
      Element classElt = TreeUtils.elementFromUse(newClass).getEnclosingElement();
      NestingKind nestingKind = ((TypeElement) classElt).getNestingKind();
      return switch (nestingKind) {
        case ANONYMOUS, LOCAL -> true;
        // An inner class's constructor receives an enclosing instance, which is implicitly `this`
        // unless the call site writes it.
        case MEMBER ->
            !ElementUtils.isStatic(classElt) && newClass.getEnclosingExpression() == null;
        case TOP_LEVEL -> false;
      };
    }

    @Override
    public Void visitAnnotation(AnnotationTree node, Void aVoid) {
      // An annotation assigns nothing; see `DisallowedSideEffects.visitAnnotation`.
      return null;
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
      // See the class Javadoc and `DisallowedSideEffects.visitLambdaExpression`.
      return null;
    }

    @Override
    public Void visitClass(ClassTree node, Void aVoid) {
      // See the class Javadoc and `DisallowedSideEffects.visitClass`.  The body is not scanned, but
      // the variables that a named local class captures are recorded, because creating an object
      // of the class might store them into the object.  A local class can be used only after its
      // declaration, which this scanner therefore visits first.
      TypeElement classElt = TreeUtils.elementFromDeclaration(node);
      if (classElt != null && classElt.getNestingKind() == NestingKind.LOCAL) {
        localClassCaptures.put(classElt, capturedLocals(node));
      }
      return null;
    }

    @Override
    public Void visitVariable(VariableTree node, Void aVoid) {
      VariableElement declared = TreeUtils.elementFromDeclaration(node);
      if (declared != null && declared.getKind() == ElementKind.BINDING_VARIABLE) {
        // A successful match assigns the binding the tested value, or a component of it.  That
        // assignment does not appear in the source code, so the binding is never fresh or in
        // `sideEffectsOnlyLocals`; but it might hold an object that the tested expression's local
        // variables hold or reach.
        otherwiseAssigned.add(declared);
        ExpressionTree tested = patternTargets.peek();
        if (tested != null && !TypesUtils.isImmutableTypeInJdk(declared.asType())) {
          for (VariableElement source : mentionedLocals(tested, true)) {
            opaqueAliasPairs.add(IPair.of(declared, source));
          }
        }
      }
      ExpressionTree initializer = node.getInitializer();
      if (initializer != null) {
        // A declaration with no initializer says nothing about what the variable holds.
        record(declared, initializer);
      }
      return super.visitVariable(node, aVoid);
    }

    @Override
    public Void visitInstanceOf(InstanceOfTree node, Void aVoid) {
      scan(node.getExpression(), aVoid);
      patternTargets.push(node.getExpression());
      try {
        scan(node.getPattern(), aVoid);
      } finally {
        patternTargets.pop();
      }
      return null;
    }

    @Override
    public Void visitSwitch(SwitchTree node, Void aVoid) {
      scan(node.getExpression(), aVoid);
      patternTargets.push(node.getExpression());
      try {
        // A binding in a case body belongs to a nested pattern, which pushes its own target.
        scan(node.getCases(), aVoid);
      } finally {
        patternTargets.pop();
      }
      return null;
    }

    @Override
    public Void visitSwitchExpression(SwitchExpressionTree node, Void aVoid) {
      scan(node.getExpression(), aVoid);
      patternTargets.push(node.getExpression());
      try {
        scan(node.getCases(), aVoid);
      } finally {
        patternTargets.pop();
      }
      return null;
    }

    @Override
    public Void visitEnhancedForLoop(EnhancedForLoopTree node, Void aVoid) {
      // Each iteration assigns the loop variable an element of the iterable or array, which might
      // be an object that existed before the method was called.  That assignment does not appear
      // in the source code, so neither `visitVariable` nor `visitAssignment` adds it to
      // `assignedValues`.  Adding the variable to `otherwiseAssigned` prevents the variable from
      // being treated as fresh or as in `sideEffectsOnlyLocals`.  For example, in
      // `for (Object o : list) { o = new Object(); ... }`, `o` is not fresh, even though the only
      // assignment in the source code assigns a `new` expression.
      VariableElement local = localVariable(TreeUtils.elementFromDeclaration(node.getVariable()));
      ExpressionTree iterable = node.getExpression();
      if (local != null) {
        otherwiseAssigned.add(local);
        // The loop variable holds an element of the iterable or array.
        recordElementSources(local, iterable);
      }
      TypeMirror iterableType = TreeUtils.typeOf(iterable);
      if (iterableType.getKind() != TypeKind.ARRAY) {
        // A loop over an `Iterable` calls `iterator()` on it, once each time the loop statement is
        // executed; see `DisallowedSideEffects.visitEnhancedForLoop`.  A loop over an array calls
        // no method.  The calls to `hasNext()` and `next()` receive only the iterator.
        ExecutableElement iteratorMethod =
            ElementUtils.resolveNoArgumentCall(
                iterableType, "iterator", atypeFactory.getProcessingEnv());
        if (iteratorMethod == null
            || !modifiesNothing(
                iteratorMethod, atypeFactory, assumeSideEffectFree, assumePureGetters)) {
          // This is recorded before `loopDepth` is incremented, because the iterable expression is
          // evaluated outside the loop's iterations.
          recordCallSite(Collections.singletonList(iterable), false);
        }
      }
      // The variable and the iterable expression are scanned at the enclosing loop depth, because
      // the iterable expression is evaluated once each time the loop statement is executed.
      scan(node.getVariable(), aVoid);
      scan(iterable, aVoid);
      loopDepth++;
      try {
        scan(node.getStatement(), aVoid);
        return null;
      } finally {
        loopDepth--;
      }
    }

    /**
     * Records the local variables whose objects the variable of an enhanced {@code for} loop over
     * the given expression might hold. For a local variable, as in {@code for (Node[] row : a)},
     * and for a read from a local variable's object, as in {@code for (Node[] row : a.rows)}, the
     * loop variable holds a value that is read from the contents of that object; see {@link
     * #recordProjection}. Each branch of a conditional expression is examined separately, as in
     * {@code flag ? a : b}. For an array initializer, as in {@code new Node[][] {a, b}}, the loop
     * variable might hold the value of any of the elements, and an empty initializer contributes
     * nothing. For any other expression, such as a method call, the loop variable might hold an
     * object that any local variable that the expression mentions holds or reaches.
     *
     * @param local the variable of an enhanced {@code for} loop
     * @param iterable the expression that the loop iterates over
     */
    private void recordElementSources(VariableElement local, ExpressionTree iterable) {
      if (TypesUtils.isImmutableTypeInJdk(local.asType())) {
        return;
      }
      ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(iterable);
      if (stripped instanceof ConditionalExpressionTree conditional) {
        recordElementSources(local, conditional.getTrueExpression());
        recordElementSources(local, conditional.getFalseExpression());
      } else if (stripped instanceof AssignmentTree assignment) {
        recordElementSources(local, assignment.getExpression());
      } else if (stripped instanceof IdentifierTree) {
        VariableElement root = localVariable(TreeUtils.elementFromTree(stripped));
        if (root != null) {
          recordProjection(root, local);
        }
      } else if (stripped instanceof NewArrayTree newArray) {
        List<? extends ExpressionTree> initializers = newArray.getInitializers();
        if (initializers != null) {
          for (ExpressionTree element : initializers) {
            // The loop variable holds the element's value, as if it were assigned the element.
            recordValueSources(local, element);
            recordInitialContents(local, element);
          }
        }
      } else {
        VariableElement root = projectionRoot(stripped);
        if (root != null) {
          recordProjection(root, local);
        } else if (stripped.getKind() != Tree.Kind.NULL_LITERAL) {
          // For example, a method call.  Even a `new` expression, which `addOpaqueSources` does
          // not handle, might yield the objects that its constructor's operands hold.
          for (VariableElement source : mentionedLocals(stripped, true)) {
            opaqueAliasPairs.add(IPair.of(local, source));
          }
        }
      }
    }

    @Override
    public Void visitAssignment(AssignmentTree node, Void aVoid) {
      ExpressionTree target = node.getVariable();
      ExpressionTree value = node.getExpression();
      Element assigned = assignedVariable(target);
      record(assigned, value);
      if (assigned == null && !isStaticField(target)) {
        // The assignment stores into the contents of an object, as in `a[0] = v` or `a.f = v`.
        // A store into a static field, as in `a.staticField = v`, changes no object.
        VariableElement shallowRoot = shallowRootLocal(target);
        for (VariableElement local : mentionedLocals(target, true)) {
          recordContent(local, value, !Objects.equals(local, shallowRoot));
        }
      }
      if (localVariable(assigned) == null
          && !TypesUtils.isImmutableTypeInJdk(
              TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(value)))) {
        // The assignment stores the value somewhere other than in a local variable.
        Set<VariableElement> valueLocals = mentionedLocals(value);
        if (!valueLocals.isEmpty()) {
          VariableElement root = rootLocal(target);
          if (root == null) {
            escaped.addAll(valueLocals);
          } else {
            // The value is stored into the contents of the object that `root` holds, as in
            // `a[0] = b`.  A later store into those contents, as in `a[0].f = n`, is recorded
            // against `root`, but it also changes what `b` reaches.  If `root` might hold an
            // object that existed before the call, `localsWithNonFreshContents` treats the store
            // as an escape.
            for (VariableElement valueLocal : valueLocals) {
              IPair<VariableElement, VariableElement> pair = IPair.of(root, valueLocal);
              contentAliasPairs.add(pair);
              storeAliasPairs.add(pair);
            }
          }
        }
      }
      return super.visitAssignment(node, aVoid);
    }

    /**
     * Returns true if the given assignment target is a static field accessed through an expression,
     * as in {@code a.staticField}.
     *
     * @param target the left-hand side of an assignment
     * @return true if {@code target} is a static field accessed through an expression
     */
    private static boolean isStaticField(ExpressionTree target) {
      return TreeUtils.withoutParens(target) instanceof MemberSelectTree memberSelect
          && ElementUtils.isStatic(TreeUtils.elementFromUse(memberSelect));
    }

    /**
     * Returns the local variable through which the given assignment target is reached, if the
     * target is in the contents of the object that a local variable holds, as {@code a[0]}, {@code
     * a.f}, {@code a[0].f}, and {@code a.get().f} are. Returns null otherwise, as for {@code
     * this.f}, {@code p.f} where {@code p} is a formal parameter, {@code a.staticField}, or {@code
     * a.staticMethod().f}.
     *
     * @param target the left-hand side of an assignment
     * @return the local variable through which {@code target} is reached, or null
     */
    private static @Nullable VariableElement rootLocal(ExpressionTree target) {
      ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(target);
      while (true) {
        if (t instanceof ArrayAccessTree arrayAccess) {
          t = TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression());
        } else if (t instanceof MemberSelectTree memberSelect) {
          if (ElementUtils.isStatic(TreeUtils.elementFromUse(memberSelect))) {
            return null;
          }
          t = TreeUtils.withoutParensOrReferenceCasts(memberSelect.getExpression());
        } else if (t instanceof MethodInvocationTree invocation) {
          ExpressionTree receiver = TreeUtils.getReceiverTree(invocation);
          // A static method does not receive its qualifier, as in `h.shared()`, so its result is
          // not reached through the qualifier.
          if (receiver == null || ElementUtils.isStatic(TreeUtils.elementFromUse(invocation))) {
            return null;
          }
          t = TreeUtils.withoutParensOrReferenceCasts(receiver);
        } else if (t instanceof IdentifierTree) {
          return localVariable(TreeUtils.elementFromTree(t));
        } else {
          return null;
        }
      }
    }

    /**
     * Returns the local variable whose own object the given assignment target is an element or
     * field of, as {@code a[0]}, {@code ((Node[]) a)[0]}, and {@code a.f} are of {@code a}'s
     * object. Returns null otherwise, as for {@code a[0][1]} and {@code a[0].f}, which are in an
     * object that is reached from {@code a}'s object.
     *
     * @param target the left-hand side of an assignment
     * @return the local variable whose own object {@code target} is in, or null
     */
    private static @Nullable VariableElement shallowRootLocal(ExpressionTree target) {
      ExpressionTree t = TreeUtils.withoutParens(target);
      ExpressionTree object;
      if (t instanceof ArrayAccessTree arrayAccess) {
        object = arrayAccess.getExpression();
      } else if (t instanceof MemberSelectTree memberSelect) {
        object = memberSelect.getExpression();
      } else {
        return null;
      }
      object = TreeUtils.withoutParensOrReferenceCasts(object);
      if (!(object instanceof IdentifierTree)) {
        return null;
      }
      return localVariable(TreeUtils.elementFromTree(object));
    }

    /**
     * Returns the local variable from whose object the given expression reads a value through array
     * accesses and instance field accesses, as {@code a[0]}, {@code a.f}, and {@code ((Node[])
     * a.f)[0]} do from {@code a}'s object. Returns null if the expression is not such a read, as
     * for {@code a} itself, {@code a.get()}, {@code this.f}, {@code a.staticField}, or {@code p[0]}
     * where {@code p} is a formal parameter.
     *
     * @param tree an expression tree, without enclosing parentheses and reference casts
     * @return the local variable from whose object {@code tree} reads a value, or null
     */
    private static @Nullable VariableElement projectionRoot(ExpressionTree tree) {
      if (!(tree instanceof ArrayAccessTree) && !(tree instanceof MemberSelectTree)) {
        return null;
      }
      ExpressionTree t = tree;
      while (true) {
        if (t instanceof ArrayAccessTree arrayAccess) {
          t = TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression());
        } else if (t instanceof MemberSelectTree memberSelect) {
          Element field = TreeUtils.elementFromUse(memberSelect);
          if (field.getKind() != ElementKind.FIELD
              || ElementUtils.isStatic(field)
              || TreeUtils.isExplicitThisDereference(memberSelect)) {
            return null;
          }
          t = TreeUtils.withoutParensOrReferenceCasts(memberSelect.getExpression());
        } else if (t instanceof IdentifierTree) {
          return localVariable(TreeUtils.elementFromTree(t));
        } else {
          return null;
        }
      }
    }

    /**
     * Records that the given local variable holds a value that is read from the contents of the
     * object that {@code root} holds. Does nothing if the variable's type is primitive or an
     * immutable JDK type, because then its value cannot be a modifiable object.
     *
     * @param root the local variable from whose object the value is read
     * @param local the local variable that holds the value
     */
    private void recordProjection(VariableElement root, VariableElement local) {
      if (TypesUtils.isImmutableTypeInJdk(local.asType())) {
        return;
      }
      IPair<VariableElement, VariableElement> pair = IPair.of(root, local);
      contentAliasPairs.add(pair);
      projectionPairs.add(pair);
    }

    /**
     * Records one value that is stored into the contents of the object that the given local
     * variable holds. Does nothing if the value cannot be modified: a value of primitive type, or
     * of an immutable JDK type such as String, cannot be a modifiable object that existed before
     * the call, so storing it does not make the object hold one.
     *
     * @param local a local variable
     * @param value the value stored into the contents of the object that {@code local} holds
     * @param deep false if the value is stored into an element or field of the object that {@code
     *     local} holds, and true if it might be stored into an object that is reached from that
     *     object; see {@link #deepContentAssignedValues}
     */
    private void recordContent(VariableElement local, ExpressionTree value, boolean deep) {
      if (TypesUtils.isImmutableTypeInJdk(
          TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(value)))) {
        return;
      }
      (deep ? deepContentAssignedValues : contentAssignedValues)
          .computeIfAbsent(local, k -> new ArrayList<>(1))
          .add(value);
    }

    /**
     * Returns the local variables that the given tree mentions, including within the body of a
     * lambda or of a class, which might capture them, and including those that a named local class
     * captures if the tree creates an object of it.
     *
     * @param tree an expression tree
     * @return the local variables that {@code tree} mentions
     */
    private Set<VariableElement> mentionedLocals(ExpressionTree tree) {
      return mentionedLocals(tree, false);
    }

    /**
     * Returns the local variables that the given tree mentions, including within the body of a
     * lambda or of a class, which might capture them, and including those that a named local class
     * captures if the tree creates an object of it.
     *
     * @param tree an expression tree, or a class declaration
     * @param skipIndexes if true, omit the local variables that are mentioned only in the index of
     *     an array access, such as {@code i} in {@code a[i]}; the index does not affect which array
     *     is accessed
     * @return the local variables that {@code tree} mentions
     */
    private Set<VariableElement> mentionedLocals(Tree tree, boolean skipIndexes) {
      Set<VariableElement> result = new HashSet<>(2);
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitIdentifier(IdentifierTree node, Void aVoid) {
          VariableElement local = localVariable(TreeUtils.elementFromTree(node));
          if (local != null) {
            result.add(local);
          }
          return null;
        }

        @Override
        public Void visitArrayAccess(ArrayAccessTree node, Void aVoid) {
          if (skipIndexes) {
            return scan(node.getExpression(), aVoid);
          }
          return super.visitArrayAccess(node, aVoid);
        }

        @Override
        public Void visitNewClass(NewClassTree node, Void aVoid) {
          // The body of an anonymous class is scanned, but not that of a named local class or of
          // the superclass of an anonymous class.
          ClassTree body = node.getClassBody();
          if (body == null) {
            Set<VariableElement> captured =
                localClassCaptures.get(TreeUtils.elementFromUse(node).getEnclosingElement());
            if (captured != null) {
              result.addAll(captured);
            }
          } else {
            TypeElement anonymousClass = TreeUtils.elementFromDeclaration(body);
            if (anonymousClass != null) {
              result.addAll(superclassCaptures(anonymousClass));
            }
          }
          return super.visitNewClass(node, aVoid);
        }
      }.scan(tree, null);
      return result;
    }

    /**
     * Records, as stored into the contents of the object that the given local variable holds, the
     * values that the given value puts there when it creates the object:
     *
     * <ul>
     *   <li>the elements of an array initializer, as in {@code Node[] a = {n};}. An element that is
     *       itself an array initializer, as in {@code Node[][] a = {{n}};}, contributes its own
     *       elements instead.
     *   <li>the enclosing instance (if written) and the arguments of a {@code new} expression for
     *       an object, as in {@code Holder a = new Holder(n);}, which the constructor might store
     *       into the new object. If the new object might also hold a value that is not written, as
     *       the implicit enclosing instance of an inner class is not, then the local variable is
     *       added to {@link #unknownContents}, and the local variables that the new object's class
     *       captures are recorded in {@link #contentAliasPairs}.
     *   <li>the local variables that a lambda captures, as in {@code Factory f = () -> a;}, and the
     *       receiver of a bound method reference, as in {@code Factory f = h::getRow;}, which are
     *       recorded in {@link #contentAliasPairs}. The lambda's body is not scanned, so a store in
     *       it is not recorded.
     * </ul>
     *
     * <p>Each branch of a conditional expression, and the right-hand side of an assignment
     * expression, is examined, as in {@code Node[] a = flag ? new Node[] {n} : new Node[1];}.
     *
     * @param local a local variable
     * @param value a value assigned to {@code local}
     */
    private void recordInitialContents(VariableElement local, ExpressionTree value) {
      ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
      if (stripped instanceof ConditionalExpressionTree conditional) {
        recordInitialContents(local, conditional.getTrueExpression());
        recordInitialContents(local, conditional.getFalseExpression());
      } else if (stripped instanceof AssignmentTree assignment) {
        recordInitialContents(local, assignment.getExpression());
      } else if (stripped instanceof NewArrayTree newArray) {
        List<? extends ExpressionTree> initializers = newArray.getInitializers();
        if (initializers == null) {
          return;
        }
        for (ExpressionTree element : initializers) {
          if (TreeUtils.withoutParens(element) instanceof NewArrayTree nested
              && nested.getInitializers() != null) {
            recordInitialContents(local, nested);
          } else {
            recordStoredValue(local, element);
          }
        }
      } else if (stripped instanceof NewClassTree newClass) {
        if (mightRetainUnwrittenValues(newClass)) {
          unknownContents.add(local);
          // The constructor might store a captured variable into the new object.
          for (VariableElement captured : capturedLocals(newClass)) {
            contentAliasPairs.add(IPair.of(local, captured));
          }
        }
        for (ExpressionTree operand : constructorOperands(newClass)) {
          recordStoredValue(local, operand);
        }
      } else if (stripped instanceof LambdaExpressionTree) {
        // The lambda retains the local variables that its body mentions.  Its body is not scanned
        // for assignments; see the class Javadoc.
        for (VariableElement captured : mentionedLocals(stripped)) {
          contentAliasPairs.add(IPair.of(local, captured));
        }
      } else if (stripped instanceof MemberReferenceTree memberReference
          && TreeUtils.MemberReferenceKind.getMemberReferenceKind(memberReference)
              == TreeUtils.MemberReferenceKind.BOUND) {
        // A bound method reference, as in `h::getRow`, retains its receiver.  An unbound or static
        // method reference, as in `Holder::getRow`, retains none.
        for (VariableElement captured : mentionedLocals(memberReference.getQualifierExpression())) {
          contentAliasPairs.add(IPair.of(local, captured));
        }
      }
    }

    /**
     * Records one value that is stored into the contents of the object that the given local
     * variable holds, and records that the local variables that the value mentions might be reached
     * through the object, as {@link #visitAssignment} does for {@code a[0] = b}.
     *
     * <p>The value is recorded in {@link #contentAssignedValues}, even if it is an element of a
     * nested array initializer, as {@code n} is in {@code Node[][] a = {{n}};}: the nested array is
     * a new object that no other local variable holds.
     *
     * @param local a local variable
     * @param value the value stored into the contents of the object that {@code local} holds
     */
    private void recordStoredValue(VariableElement local, ExpressionTree value) {
      recordContent(local, value, false);
      if (!TypesUtils.isImmutableTypeInJdk(
          TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(value)))) {
        for (VariableElement valueLocal : mentionedLocals(value)) {
          contentAliasPairs.add(IPair.of(local, valueLocal));
        }
      }
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
      // The only compound assignment that applies to a reference type is `+=` on a String.  Its
      // result is a fresh String, but a String cannot be modified, so nothing is gained by
      // treating the variable as fresh or as in `sideEffectsOnlyLocals`.
      VariableElement local = localVariable(assignedVariable(node.getVariable()));
      if (local != null) {
        otherwiseAssigned.add(local);
      }
      return super.visitCompoundAssignment(node, aVoid);
    }

    /**
     * Returns the variable that an assignment to the given target changes, if the target is a
     * variable itself, and null otherwise. For example, this returns null for an array access such
     * as {@code a[0]}: assigning to it changes an element of the array, not the variable {@code a}.
     * ({@link TreeUtils#elementFromTree} would return the element for {@code a}.)
     *
     * @param target the left-hand side of an assignment
     * @return the variable that the assignment changes, or null if it changes no variable
     */
    private static @Nullable Element assignedVariable(ExpressionTree target) {
      ExpressionTree stripped = TreeUtils.withoutParens(target);
      if (stripped instanceof IdentifierTree) {
        return TreeUtils.elementFromTree(stripped);
      }
      return null;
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
      recordInitialContents(local, value);
      recordProjections(local, value);
      Set<VariableElement> sources = new HashSet<>(2);
      addOpaqueSources(value, sources);
      for (VariableElement source : sources) {
        opaqueAliasPairs.add(IPair.of(local, source));
      }
    }

    /**
     * Records that the given local variable holds the given value, as if it were assigned it, but
     * without adding the value to {@link #assignedValues}: in {@link #opaqueAliasPairs}, the local
     * variables whose objects the value might be, and in {@link #projectionPairs}, the local
     * variables from whose objects the value might be read.
     *
     * @param local a local variable
     * @param value a value that {@code local} holds
     */
    private void recordValueSources(VariableElement local, ExpressionTree value) {
      Set<VariableElement> sources = new HashSet<>(2);
      addPossibleLocals(value, sources);
      addOpaqueSources(value, sources);
      for (VariableElement source : sources) {
        opaqueAliasPairs.add(IPair.of(local, source));
      }
      recordProjections(local, value);
    }

    /**
     * Adds to {@code sources} the local variables that the given value mentions, if the value is of
     * a form that the analysis does not otherwise model, such as a method call, as in {@code
     * identity(a)}, or a {@code switch} expression. Such a value might be, or might reach, an
     * object that any of those local variables holds or reaches. Nothing is added for a value of
     * primitive type or of an immutable JDK type, nor for a value whose relation to local variables
     * is modeled elsewhere: a local variable (see {@link #addPossibleLocals}), a {@code new}
     * expression, a lambda, or a method reference (see {@link #recordInitialContents}), a read from
     * a local variable's object (see {@link #recordProjections}), or {@code null}. Each branch of a
     * conditional expression, and the right-hand side of an assignment expression, is examined.
     *
     * @param value an expression tree
     * @param sources the set to which to add the local variables
     */
    private void addOpaqueSources(ExpressionTree value, Set<VariableElement> sources) {
      ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
      if (TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))) {
        return;
      }
      if (stripped instanceof ConditionalExpressionTree conditional) {
        addOpaqueSources(conditional.getTrueExpression(), sources);
        addOpaqueSources(conditional.getFalseExpression(), sources);
      } else if (stripped instanceof AssignmentTree assignment) {
        addOpaqueSources(assignment.getExpression(), sources);
      } else if (!(stripped instanceof IdentifierTree
              || stripped instanceof NewClassTree
              || stripped instanceof NewArrayTree
              || stripped instanceof LambdaExpressionTree
              || stripped instanceof MemberReferenceTree
              || stripped.getKind() == Tree.Kind.NULL_LITERAL)
          && projectionRoot(stripped) == null) {
        sources.addAll(mentionedLocals(stripped, true));
      }
    }

    /**
     * Records, in {@link #projectionPairs}, that the given local variable holds a value that the
     * given value reads from the contents of another local variable's object, as in {@code Node[]
     * row = a[0];}. Each branch of a conditional expression, and the right-hand side of an
     * assignment expression, is examined.
     *
     * @param local a local variable
     * @param value a value assigned to {@code local}
     */
    private void recordProjections(VariableElement local, ExpressionTree value) {
      ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
      if (stripped instanceof ConditionalExpressionTree conditional) {
        recordProjections(local, conditional.getTrueExpression());
        recordProjections(local, conditional.getFalseExpression());
      } else if (stripped instanceof AssignmentTree assignment) {
        recordProjections(local, assignment.getExpression());
      } else {
        VariableElement root = projectionRoot(stripped);
        if (root != null) {
          recordProjection(root, local);
        }
      }
    }

    /**
     * Returns the given element if it is a local variable, a try-with-resources resource variable,
     * or a pattern binding, and null otherwise.
     *
     * @param element an element, or null
     * @return the element if it is a local variable, otherwise null
     */
    private static @Nullable VariableElement localVariable(@Nullable Element element) {
      if (element != null
          && (element.getKind() == ElementKind.LOCAL_VARIABLE
              || element.getKind() == ElementKind.RESOURCE_VARIABLE
              || element.getKind() == ElementKind.BINDING_VARIABLE)) {
        return (VariableElement) element;
      }
      return null;
    }
  }

  /**
   * A call, other than a call to a side-effect-free method, that is passed a local variable. See
   * {@link #localsWithNonFreshContents}.
   *
   * @param locals the local variables that the call receives: those that the operands mention, and
   *     for the implicit call to {@code close()} in a try-with-resources statement, the resource
   * @param operands the receiver (if written, and if the callee receives it) and the arguments of
   *     the call; for the implicit call to {@code close()}, the resource expression, or the
   *     initializer of the resource variable
   * @param operandLocals the local variables that each operand mentions, other than in an operand
   *     of primitive type or of an immutable JDK type; parallel to {@code operands}. For the
   *     implicit call to {@code close()} on a resource variable, the resource variable.
   * @param implicitReceiver true if the call has a receiver or enclosing instance that is not
   *     written, which is {@code this}, or if it is a {@code new} expression whose anonymous or
   *     local class might capture variables
   * @param inLoop true if the call is within a loop, so it might be executed more than once
   * @param resourceVariable true if the call is the implicit call to {@code close()} on a resource
   *     variable, whose only operand stands for the resource variable itself
   */
  private record CallSite(
      Set<VariableElement> locals,
      List<ExpressionTree> operands,
      List<Set<VariableElement>> operandLocals,
      boolean implicitReceiver,
      boolean inLoop,
      boolean resourceVariable) {}
}
