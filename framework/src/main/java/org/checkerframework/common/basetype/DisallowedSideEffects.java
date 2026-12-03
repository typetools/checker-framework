package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberSelectTree;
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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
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
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.IPair;

/**
 * Scanner that collects the expressions a method side-effects, beyond those listed in its {@link
 * SideEffectsOnly} annotation, and reports an error for each one.
 *
 * <p>Clients use the static method {@link #checkSideEffectsOnly}.
 */
public class DisallowedSideEffects extends TreePathScanner<Void, Void> {

  /**
   * A side effect of the code being checked: an assignment, or a modification that a callee is
   * permitted to make.
   *
   * @param tree the tree that performs the side effect; used for diagnostics
   * @param expr the expression that is assigned to, or whose value is mutated
   * @param isAssignmentTarget true if {@code expr} is assigned to, and false if its value is
   *     mutated
   * @param call an integer, such as 3, that identifies the call that performs the side effect, or
   *     -1 if the code being checked performs the side effect itself. Each call in the code being
   *     checked has a different integer, including each call that the compiler introduces, such as
   *     the call to {@code iterator()} of an enhanced {@code for} loop.
   * @param callMightAssign true if the call might assign to {@code expr} itself, as for {@code
   *     this.f} in the callee's annotation; false if it cannot, as for {@code this} or one of the
   *     callee's formal parameters, or if {@code call} is -1
   */
  protected record SideEffect(
      Tree tree,
      JavaExpression expr,
      boolean isAssignmentTarget,
      int call,
      boolean callMightAssign) {}

  /**
   * The side effects of the code being checked. Whether one is permitted depends on every
   * assignment in the code being checked, including those that callees might perform, so {@link
   * #report} decides only after the whole code has been scanned.
   */
  protected final List<SideEffect> sideEffects = new ArrayList<>(2);

  /** The number of calls in the code being checked that have been scanned so far. */
  private int numCalls = 0;

  /**
   * List of expressions specified as annotation arguments in the {@link SideEffectsOnly} annotation
   * of the method being checked, with every use of {@code super} replaced by {@code this}, as in
   * {@link #expressionFromTree}.
   *
   * <p>An expression that mentions a formal parameter that the code being checked reassigns is
   * usually omitted. Such an expression denotes, on entry, an object that the annotation permits
   * modifying; but after the reassignment, the same expression might denote a different object. For
   * example, given {@code @SideEffectsOnly("#1.next")}, after {@code p = q;} the expression {@code
   * p.next} denotes {@code q.next}. A reassignment includes a compound assignment and an increment
   * or decrement: given {@code @SideEffectsOnly("#1[#2]")}, after {@code i++;} the expression
   * {@code a[i]} denotes a different element than it did on entry.
   *
   * <p>The exception is a formal parameter that is assigned only values that are {@linkplain
   * #isFreshOrNull fresh or {@code null}}, and that is the root receiver of the expression, as
   * {@code p} is in {@code p.next}. Such a parameter is an assignment target, in {@link
   * #newAssignmentTargets}, so writes through it are checked as writes through any other expression
   * that is assigned a new object are.
   *
   * <p>Every static field access has the declaring class as its receiver; see {@link
   * #canonicalize}.
   */
  protected final List<JavaExpression> sideEffectsOnlyExpressionsFromAnnotation;

  /**
   * The expressions, such as fields and array elements, that the code being checked assigns a value
   * that might be an object that existed before the call: a value that is not {@linkplain
   * #isFreshOrNull fresh or {@code null}}. Each has {@code super} replaced by {@code this}, as in
   * {@link #expressionFromTree}, and is {@link #canonicalize canonicalized}.
   *
   * <p>This list contains no local variable and no formal parameter.
   */
  protected final List<JavaExpression> nonFreshAssignmentTargets;

  /**
   * The expressions, such as fields and array elements, that the code being checked assigns an
   * object that it created: a value that is {@linkplain #isFreshOrNull fresh or {@code null}}, but
   * that is not {@linkplain #isNullOnly always {@code null}}. Each has {@code super} replaced by
   * {@code this}, as in {@link #expressionFromTree}, and is {@link #canonicalize canonicalized}.
   *
   * <p>This list contains no local variable. It contains a formal parameter only if the code being
   * checked assigns that parameter only fresh or {@code null} values; see {@link
   * #sideEffectsOnlyExpressionsFromAnnotation}.
   */
  protected final List<JavaExpression> newAssignmentTargets;

  /**
   * The local variables that always hold {@code null} or an object that the method being checked
   * created. Modifying such an object is not a side effect that is visible to the caller.
   */
  protected final Set<VariableElement> freshLocals;

  /**
   * The local variables that hold an array into which the method being checked might store an
   * object that existed before the call. Even if such a variable is in {@link #freshLocals}, so
   * that assigning to its elements is not visible to the caller, a callee that modifies the array
   * might also modify that pre-existing object, which is visible to the caller.
   */
  protected final Set<VariableElement> localsWithNonFreshElements;

  /**
   * The local variables that always hold an object that the {@link SideEffectsOnly} annotation
   * permits modifying, in the sense of {@link #permitsModifyingObject}, such as {@code List<T> list
   * = this.list;} when the annotation lists {@code this}. Assignments are the only aliasing that
   * checking of {@code @SideEffectsOnly} considers.
   *
   * <p>A write through such a local variable is checked as a write through the expression that it
   * aliases would be. For example, given {@code @SideEffectsOnly("#1.next")}, {@code alias} is not
   * in this list for {@code p.next = SHARED; Node alias = p.next;}, because {@code alias} might
   * hold {@code SHARED}.
   *
   * <p>{@link #report} fills in this list and {@link #sideEffectsOnlyReceiverLocals} after the
   * scan, because they depend on the assignments that callees might perform.
   */
  protected final List<LocalVariable> sideEffectsOnlyLocals = new ArrayList<>(2);

  /**
   * The local variables in {@link #sideEffectsOnlyLocals} through which the {@link SideEffectsOnly}
   * annotation also permits modifying the objects that are reached. Such a variable always holds an
   * object that existed when the method was called.
   *
   * <p>For example, given {@code @SideEffectsOnly("#1")}, {@code alias} is in {@link
   * #sideEffectsOnlyLocals} but not in this list for {@code p.next = new Node(); Node alias =
   * p.next;}. Then {@code alias.value++} is permitted, but {@code alias.next.value++} is not,
   * because a field of the new object might be an object that existed before the call.
   */
  protected final List<LocalVariable> sideEffectsOnlyReceiverLocals = new ArrayList<>(2);

  /**
   * The local variables that might be in {@link #sideEffectsOnlyLocals}, each mapped to the values
   * that the code being checked assigns to it. See {@link
   * #sideEffectsOnlyLocalCandidates(LocalAssignmentScanner)}.
   */
  private final Map<LocalVariable, List<JavaExpression>> sideEffectsOnlyLocalCandidates;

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
   * @param checker the checker to use
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  protected DisallowedSideEffects(
      List<JavaExpression> sideEffectsOnlyExpressions,
      List<? extends Tree> checkedCode,
      BaseTypeChecker checker,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    this.checker = checker;
    LocalAssignmentScanner localAssignments = new LocalAssignmentScanner();
    for (Tree tree : checkedCode) {
      localAssignments.scan(tree, null);
    }
    this.freshLocals = freshLocals(localAssignments);
    this.localsWithNonFreshElements = localsWithNonFreshElements(localAssignments);
    Set<VariableElement> nullOnlyLocals = nullOnlyLocals(localAssignments);

    // `checkedAssignments` holds each assignment whose target the redirect checks of
    // `sideEffectsOnlyPermitsModification` examine.  A formal parameter that is assigned only
    // values that are
    // fresh or null is treated like a field that is assigned such values: its assignments are in
    // `checkedAssignments`.  Any other reassigned formal parameter is in `nonFreshParameters`.
    List<IPair<JavaExpression, ExpressionTree>> checkedAssignments =
        new ArrayList<>(localAssignments.nonLocalAssignments);
    Set<VariableElement> nonFreshParameters = new HashSet<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.parameterAssignedValues.entrySet()) {
      VariableElement parameter = entry.getKey();
      boolean allFreshOrNull = true;
      for (ExpressionTree value : entry.getValue()) {
        if (!isFreshOrNull(value, freshLocals)) {
          allFreshOrNull = false;
          break;
        }
      }
      if (allFreshOrNull) {
        for (ExpressionTree value : entry.getValue()) {
          checkedAssignments.add(IPair.of(new LocalVariable(parameter), value));
        }
      } else {
        nonFreshParameters.add(parameter);
      }
    }

    // An expression that mentions a reassigned formal parameter is kept only if the parameter is
    // assigned only fresh values or null, and it is the expression's root receiver, as `p` is in
    // `p.next`.  Then the redirect checks of `sideEffectsOnlyPermitsModification` apply to it.
    this.sideEffectsOnlyExpressionsFromAnnotation =
        new ArrayList<>(sideEffectsOnlyExpressions.size());
    for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressions) {
      if (!mentionsAny(seOnlyExpression, nonFreshParameters)
          && !mentionsOtherThanAsRoot(
              seOnlyExpression, localAssignments.parameterAssignedValues.keySet())) {
        this.sideEffectsOnlyExpressionsFromAnnotation.add(
            canonicalize(JavaExpression.superToThis(seOnlyExpression), checker.getTypeUtils()));
      }
    }

    // The targets are classified only after `freshLocals` is computed, because a value that is a
    // fresh local variable is an object that the code being checked created.
    this.nonFreshAssignmentTargets = new ArrayList<>(2);
    this.newAssignmentTargets = new ArrayList<>(2);
    for (IPair<JavaExpression, ExpressionTree> assignment : checkedAssignments) {
      JavaExpression target = canonicalize(assignment.first, checker.getTypeUtils());
      ExpressionTree value = assignment.second;
      if (!isFreshOrNull(value, freshLocals)) {
        nonFreshAssignmentTargets.add(target);
      } else if (!isNullOnly(value, nullOnlyLocals)) {
        newAssignmentTargets.add(target);
      }
    }
    this.sideEffectsOnlyLocalCandidates = sideEffectsOnlyLocalCandidates(localAssignments);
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
            seOnlyExpressions, checkedCodeTrees, checker, assumeSideEffectFree, assumePureGetters);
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
      checker.reportError(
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
    DisallowedSideEffects scanner =
        new DisallowedSideEffects(
            sideEffectsOnlyExpressions,
            Collections.singletonList(statement.getLeaf()),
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
    initSideEffectsOnlyLocals();
    for (SideEffect sideEffect : sideEffects) {
      boolean disallowed =
          sideEffect.isAssignmentTarget()
              ? isDisallowedAssignmentTarget(sideEffect)
              : isDisallowedSideEffectedExpression(sideEffect);
      if (disallowed) {
        checker.reportError(
            sideEffect.tree(), "purity.incorrect.sideeffectsonly", methodName, sideEffect.expr());
      }
    }
  }

  /**
   * Returns the JavaExpression for the given tree, with every use of {@code super} replaced by
   * {@code this}. {@code super.f} and {@code this.f} are the same location, so they must be
   * compared alike against the {@link SideEffectsOnly} annotation, whose expressions are rewritten
   * the same way. A {@link FieldAccess} stores the field that it refers to, so rewriting {@code
   * super.f} as {@code this.f} does not change which field it denotes, even if a field of the
   * current class hides {@code f}.
   *
   * @param tree an expression tree
   * @return the JavaExpression for the tree, written in terms of {@code this} rather than {@code
   *     super}
   */
  protected static JavaExpression expressionFromTree(ExpressionTree tree) {
    return JavaExpression.superToThis(JavaExpression.fromTree(tree));
  }

  // A `this(...)` or `super(...)` call is a MethodInvocationTree, so `visitMethodInvocation`
  // handles it.  A `new` expression is handled by `visitNewClass`.
  @Override
  public Void visitMethodInvocation(MethodInvocationTree node, Void aVoid) {
    checkMethodInvocation(node);
    return super.visitMethodInvocation(node, aVoid);
  }

  /**
   * Records the side effects of the given method invocation, and reports an error if the callee has
   * no side-effect annotation. Does not scan the subtrees of the invocation.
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
      checker.reportError(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return;
    }

    // The callee modifies at most the expressions listed in its own `@SideEffectsOnly` annotation.
    sideEffects.addAll(
        calleeSideEffectedExpressions(node, invokedElem, seOnlyExpressionStrings, numCalls++));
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
   * Returns the side effects that the invoked method is permitted to perform: one for each
   * argument/element of its {@link SideEffectsOnly} annotation, viewpoint-adapted to the given call
   * site.
   *
   * <p>An expression that denotes an object that the call site allocates, in the sense of {@link
   * #isNewObjectTree}, is omitted from the result.
   *
   * @param node a call to a method to which a {@link SideEffectsOnly} annotation applies
   * @param invokedElem the invoked method
   * @param seOnlyExpressionStrings the {@link SideEffectsOnly} expressions that apply to {@code
   *     invokedElem}, indexed by the method whose declaration contains them
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @return the side effects of the invoked method, viewpoint-adapted to {@code node}
   */
  protected List<SideEffect> calleeSideEffectedExpressions(
      MethodInvocationTree node,
      ExecutableElement invokedElem,
      Map<ExecutableElement, List<String>> seOnlyExpressionStrings,
      int call) {
    List<SideEffect> result = new ArrayList<>(seOnlyExpressionStrings.size());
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
          checker.reportError(
              node,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(invokedElem));
          // If an expression cannot be parsed at the call site, the checker cannot tell what the
          // callee modifies.  The error above informs the user; report no further side effect for
          // this call, because none can be determined.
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
        // At a call of the form `super.m()`, viewpoint-adapting the callee's `this` yields `super`,
        // which denotes the same object that the caller writes as `this`.  See
        // `expressionFromTree`.
        result.add(
            new SideEffect(
                node,
                JavaExpression.superToThis(atDeclaration.atMethodInvocation(node)),
                false,
                call,
                atDeclaration.isAssignableByOtherCode()));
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
      ExecutableElement iteratorMethod =
          ElementUtils.resolveNoArgumentCall(
              iterableType, "iterator", checker.getProcessingEnvironment());
      if (iteratorMethod == null) {
        checker.reportError(node, "purity.unknown.sideeffectsonly", "iterator");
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
          checker.reportError(node, "purity.unknown.sideeffectsonly", iteratorMethodName);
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
        checker.reportError(resource, "purity.unknown.sideeffectsonly", "close");
      } else {
        checkImplicitCall(resource, closeMethod, resourceExpr);
      }
    }
    return super.visitTry(node, aVoid);
  }

  /**
   * Checks a call that the compiler introduces when it desugars the source code, and records its
   * side effects.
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
    int call = numCalls++;
    AnnotatedTypeFactory atypeFactory = checker.getTypeFactory();
    // The callee might inherit its `@SideEffectsOnly` annotation rather than declare it, and
    // `@SideEffectsOnly` is not inherited as an annotation, so `getDeclAnnotation` would not find
    // it; see `AnnotatedTypeFactory.getSideEffectsOnlyExpressionMap`.
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(invokedElem);
    if (seOnlyExpressionStrings == null) {
      // The callee has no side-effect annotation, so it might modify arbitrary state.
      checker.reportError(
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
          checker.reportError(
              node,
              "purity.unparseable.sideeffectsonly",
              exprString,
              ElementUtils.getSimpleDescription(invokedElem));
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
            checker.reportError(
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
        sideEffects.add(
            new SideEffect(node, atCallSite, false, call, atDeclaration.isAssignableByOtherCode()));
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
      checker.reportError(
          node,
          "purity.unknown.sideeffectsonly",
          ElementUtils.getSimpleDescription(constructorElt));
      return super.visitNewClass(node, aVoid);
    }

    // The constructor modifies at most the expressions listed in its own `@SideEffectsOnly`
    // annotation.
    sideEffects.addAll(
        constructorSideEffectedExpressions(node, constructorElt, seOnlyAnnotation, numCalls++));
    return super.visitNewClass(node, aVoid);
  }

  /**
   * Returns the side effects of the invoked constructor: one for each argument/element of its
   * {@link SideEffectsOnly} annotation, viewpoint-adapted to the given call site.
   *
   * <p>The expression {@code this} is omitted from the result. In a constructor's annotation,
   * {@code this} is the object being constructed, which did not exist before the call, so modifying
   * it is not a side effect that is visible to the caller. A larger expression that merely
   * <em>contains</em> {@code this}, such as {@code this.f}, gets no such exemption: its value might
   * be an object that existed before the call, as it does for a constructor whose body contains
   * {@code this.f = p;} where {@code p} is a formal parameter.
   *
   * <p>An expression that denotes an object that the call site allocates, in the sense of {@link
   * #isNewObjectTree}, is also omitted.
   *
   * <p>If an expression cannot be parsed, this reports {@code purity.unparseable.sideeffectsonly}
   * and returns an empty list, just as {@link #calleeSideEffectedExpressions} does.
   *
   * @param node a call to a constructor that is annotated with {@link SideEffectsOnly}
   * @param constructorElt the invoked constructor
   * @param seOnlyAnnotation the invoked constructor's {@link SideEffectsOnly} annotation
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @return the side effects of the invoked constructor, viewpoint-adapted to {@code node}
   */
  protected List<SideEffect> constructorSideEffectedExpressions(
      NewClassTree node,
      ExecutableElement constructorElt,
      AnnotationMirror seOnlyAnnotation,
      int call) {
    List<String> exprStrings =
        checker.getTypeFactory().getSideEffectsOnlyExpressions(seOnlyAnnotation);
    List<SideEffect> result = new ArrayList<>(exprStrings.size());
    for (String exprString : exprStrings) {
      JavaExpression atDeclaration;
      try {
        atDeclaration = StringToJavaExpression.atMethodDecl(exprString, constructorElt, checker);
      } catch (JavaExpressionParseException ex) {
        checker.reportError(
            node,
            "purity.unparseable.sideeffectsonly",
            exprString,
            ElementUtils.getSimpleDescription(constructorElt));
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
        checker.reportError(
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
      result.add(
          new SideEffect(
              node,
              atDeclaration.atConstructorInvocation(node),
              false,
              call,
              atDeclaration.isAssignableByOtherCode()));
    }
    return result;
  }

  /**
   * Returns true if the given side effect, which mutates the value of an expression, is beyond what
   * is listed in the {@link SideEffectsOnly} annotation. That is, all of the following hold:
   *
   * <ul>
   *   <li>The expression's value is modifiable by other code.
   *   <li>The expression is not an object that the method being checked created, in the sense of
   *       {@link #isFreshlyAllocated}, or it might hold a pre-existing object, in the sense of
   *       {@link #mightHoldNonFreshElements}.
   *   <li>Modification to the expression is not permitted by the {@link SideEffectsOnly}
   *       annotation.
   * </ul>
   *
   * <p>Use this for an expression whose <em>value</em> is mutated, such as an expression that a
   * callee modifies (e.g., one of the arguments). For an expression that is <em>assigned to</em>,
   * use {@link #isDisallowedAssignmentTarget}.
   *
   * @param sideEffect a side effect that mutates the value of an expression
   * @return true if the given side effect is beyond what is listed in the {@link SideEffectsOnly}
   *     annotation
   */
  protected boolean isDisallowedSideEffectedExpression(SideEffect sideEffect) {
    JavaExpression expr = sideEffect.expr();
    return expr.isModifiableByOtherCode()
        && !(isFreshlyAllocated(expr) && !mightHoldNonFreshElements(expr))
        && !sideEffectsOnlyPermitsModification(sideEffect);
  }

  /**
   * Returns true if the given expression is a local variable in {@link
   * #localsWithNonFreshElements}: it holds an array into which the method being checked might store
   * an object that existed before the call. Modifying the value of such an expression might modify
   * that object, even if the array itself is freshly allocated.
   *
   * @param expr an expression
   * @return true if the given expression is a local variable that might hold an array that holds a
   *     pre-existing object
   */
  protected boolean mightHoldNonFreshElements(JavaExpression expr) {
    return expr instanceof LocalVariable localVariable
        && localsWithNonFreshElements.contains(localVariable.getElement());
  }

  /**
   * Returns true if the given side effect, which assigns to an expression, is beyond what is listed
   * in the {@link SideEffectsOnly} annotation. That is, all of the following hold:
   *
   * <ul>
   *   <li>The expression is assignable by other code; equivalently, the assignment is visible
   *       outside the method being checked. (Assigning to a local variable is not.)
   *   <li>The expression is not part of an object that the method being checked created, in the
   *       sense of {@link #isPartOfFreshlyAllocated}.
   *   <li>Modification to the expression is not permitted by the {@link SideEffectsOnly}
   *       annotation.
   * </ul>
   *
   * @param sideEffect a side effect that assigns to an expression
   * @return true if the given side effect is beyond what is listed in the {@link SideEffectsOnly}
   *     annotation
   */
  protected boolean isDisallowedAssignmentTarget(SideEffect sideEffect) {
    JavaExpression expr = sideEffect.expr();
    return expr.isAssignableByOtherCode()
        && !isPartOfFreshlyAllocated(expr)
        && !sideEffectsOnlyPermitsModification(sideEffect);
  }

  /**
   * Returns true if the given expression always evaluates to an object that the method being
   * checked created: an array creation expression, or a local variable that always holds such an
   * object. The object did not exist before the call, so modifying it is not a side effect that is
   * visible to the caller.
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
   * @return true if the given expression evaluates to an object that this method created
   */
  protected final boolean isFreshlyAllocated(JavaExpression expr) {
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
  protected final boolean isPartOfFreshlyAllocated(JavaExpression expr) {
    if (expr instanceof FieldAccess fieldAccess) {
      return !fieldAccess.isStatic() && isFreshlyAllocated(fieldAccess.getReceiver());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return isFreshlyAllocated(arrayAccess.getArray());
    } else {
      return false;
    }
  }

  /**
   * Returns true if the {@link SideEffectsOnly} annotation of the method being checked permits the
   * given side effect. That is, one of the following holds:
   *
   * <ul>
   *   <li>The expression is assigned to, the annotation lists it, and its receiver (if any) denotes
   *       the same object as when the method was called or an object that the code being checked
   *       created. Assigning to the expression changes its value, which the annotation permits. For
   *       example, under {@code @SideEffectsOnly("#1.next")}, a method can assign {@code p.next =
   *       q}.
   *   <li>The side effect changes the state of an object {@linkplain #permitsModifyingObject that
   *       the annotation permits modifying}. That object is:
   *       <ul>
   *         <li>the expression itself, if the expression's value is mutated. For example, under
   *             {@code @SideEffectsOnly("#1")}, a method can call {@code reset(p.next)}, where
   *             {@code reset} is annotated as {@code @SideEffectsOnly("#1")}: the call modifies the
   *             object that {@code p.next} denotes, which is reached through {@code p}.
   *         <li>the expression's receiver, if the expression is a field or array element that is
   *             assigned to. For example, under {@code @SideEffectsOnly("#1")}, a method can assign
   *             {@code p.next.value = 0}, which modifies the object that {@code p.next} denotes.
   *             But if the method first assigns {@code p.next = q}, then {@code p.next.value = 0}
   *             is not permitted: it modifies {@code q}, which the annotation does not permit
   *             modifying.
   *       </ul>
   * </ul>
   *
   * <p>A static field is not reached through any expression other than its declaring class, even if
   * it is written as {@code p.staticField}: it is not part of any object.
   *
   * @param sideEffect a side effect
   * @return true if the {@link SideEffectsOnly} annotation of the method being checked permits the
   *     given side effect
   */
  protected boolean sideEffectsOnlyPermitsModification(SideEffect sideEffect) {
    JavaExpression expr = sideEffect.expr();
    boolean isAssignmentTarget = sideEffect.isAssignmentTarget();
    JavaExpression canonicalExpr = canonicalize(expr, checker.getTypeUtils());
    boolean isListedTarget = false;
    if (isAssignmentTarget) {
      for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
        if (canonicalExpr.syntacticEquals(seOnlyExpression)) {
          isListedTarget = true;
          break;
        }
      }
    }
    // The object whose state the side effect changes.  A static field is not part of any object,
    // even if it is accessed through an expression such as `p.next.staticField`.
    JavaExpression modified;
    if (!isAssignmentTarget) {
      modified = canonicalExpr;
    } else if (canonicalExpr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      modified = fieldAccess.getReceiver();
    } else if (canonicalExpr instanceof ArrayAccess arrayAccess) {
      modified = arrayAccess.getArray();
    } else {
      // A static field has no receiver that an assignment could redirect.
      return isListedTarget;
    }
    if (isListedTarget) {
      // Even a listed target is not permitted if its receiver might denote a different object than
      // on entry.  For example, under `@SideEffectsOnly({"#1.next", "#1.next.value"})`, after
      // `p.next = q;` the target `p.next.value` is `q.value`.
      return isNotRedirected(modified, true, sideEffect.call());
    }
    return permitsModifyingObject(modified, true, sideEffect.call());
  }

  /**
   * Returns true if the {@link SideEffectsOnly} annotation permits modifying the state of the
   * object that {@code objectExpr} denotes (if {@code isModifiedObject} is true), or of an object
   * that is reached through {@code objectExpr} (if {@code isModifiedObject} is false). That is,
   * both of the following hold:
   *
   * <ul>
   *   <li>{@code objectExpr} is listed in the annotation, or it is reached through a listed
   *       expression or through a local variable in {@link #sideEffectsOnlyReceiverLocals}. If
   *       {@code isModifiedObject} is true, {@code objectExpr} can also be a local variable in
   *       {@link #sideEffectsOnlyLocals}.
   *   <li>No assignment in the code being checked might change which object {@code objectExpr}
   *       denotes, in the sense of {@link #mightDenoteReceiverWithin}. If {@code isModifiedObject}
   *       is true, the code being checked can assign a {@code new} object to {@code objectExpr}
   *       itself. The assignments include those that a call in the code being checked, other than
   *       {@code call}, might perform, in the sense of {@link SideEffect#callMightAssign}.
   * </ul>
   *
   * <p>{@code objectExpr} might denote a different object if the code being checked assigns, to it
   * or to a receiver within it, a value that might be an object that existed before the call. For
   * example, under {@code @SideEffectsOnly("#1")}, a method can assign {@code p.next = q}, but then
   * {@code p.next.value++} is not permitted: it might modify {@code q}, which the annotation does
   * not permit modifying. The same holds if the code assigns a {@code new} object to a receiver
   * strictly within {@code objectExpr}, because a field of the new object might be an object that
   * existed before the call. This method compares each assignment target with {@code objectExpr}
   * and its receivers by field rather than syntactically, in the sense of {@link
   * #mightDenoteReceiverWithin}. For example, after {@code q.next = r;}, {@code p.next.value++} is
   * not permitted by {@code @SideEffectsOnly({"#1.next", "#2"})}, because {@code p} and {@code q}
   * might be the same object. (A callee that is permitted to side-effect an expression is also
   * permitted to assign to a field that is reached through it. This method does not consider such
   * an assignment.)
   *
   * @param objectExpr an expression for an object whose state a side effect changes, or through
   *     which the side effect reaches the object whose state it changes
   * @param isModifiedObject true if the side effect changes the state of the object that {@code
   *     objectExpr} denotes, and false if it changes the state of an object that is reached through
   *     {@code objectExpr}
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it. The assignments of that call are not
   *     considered: before the call, it has not yet assigned anything, and its own check ensures
   *     that it does not modify an object through an expression that it assigns.
   * @return true if the {@link SideEffectsOnly} annotation permits the side effect
   */
  private boolean permitsModifyingObject(
      JavaExpression objectExpr, boolean isModifiedObject, int call) {
    return isReachedThroughPermitted(objectExpr, isModifiedObject)
        && isNotRedirected(objectExpr, isModifiedObject, call);
  }

  /**
   * Returns true if {@code objectExpr} satisfies the second condition of {@link
   * #permitsModifyingObject}: no assignment in the code being checked might change which object
   * {@code objectExpr} denotes, in the sense of {@link #mightDenoteReceiverWithin}. If {@code
   * isModifiedObject} is true, the code being checked can assign a {@code new} object to {@code
   * objectExpr} itself. The assignments include those that a call in the code being checked, other
   * than {@code call}, might perform, in the sense of {@link SideEffect#callMightAssign}.
   *
   * @param objectExpr an expression for an object
   * @param isModifiedObject true if a side effect changes the state of the object that {@code
   *     objectExpr} denotes, and false if it changes the state of an object that is reached through
   *     {@code objectExpr}
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @return true if no assignment in the code being checked might change which object {@code
   *     objectExpr} denotes
   */
  private boolean isNotRedirected(JavaExpression objectExpr, boolean isModifiedObject, int call) {
    for (JavaExpression target : nonFreshAssignmentTargets) {
      if (mightDenoteReceiverWithin(target, objectExpr, false)) {
        return false;
      }
    }
    for (JavaExpression target : newAssignmentTargets) {
      if (mightDenoteReceiverWithin(target, objectExpr, isModifiedObject)) {
        return false;
      }
    }
    for (SideEffect callSideEffect : sideEffects) {
      if (callSideEffect.callMightAssign()
          && callSideEffect.call() != call
          && mightDenoteReceiverWithin(
              canonicalize(callSideEffect.expr(), checker.getTypeUtils()), objectExpr, false)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if {@code objectExpr} satisfies the first condition of {@link
   * #permitsModifyingObject}: it is listed in the {@link SideEffectsOnly} annotation, or it is
   * reached through a listed expression or through a local variable in {@link
   * #sideEffectsOnlyReceiverLocals}, or {@code isModifiedObject} is true and {@code objectExpr} is
   * a local variable in {@link #sideEffectsOnlyLocals}.
   *
   * @param objectExpr an expression for an object
   * @param isModifiedObject true if a side effect changes the state of the object that {@code
   *     objectExpr} denotes, and false if it changes the state of an object that is reached through
   *     {@code objectExpr}
   * @return true if {@code objectExpr} is listed or is reached through a listed expression or an
   *     alias of one
   */
  private boolean isReachedThroughPermitted(JavaExpression objectExpr, boolean isModifiedObject) {
    if (isModifiedObject && sideEffectsOnlyLocals.contains(objectExpr)) {
      return true;
    }
    AnnotationProvider provider = checker.getTypeFactory();
    for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
      if (objectExpr.containsAsReceiver(provider, seOnlyExpression)) {
        return true;
      }
    }
    for (LocalVariable local : sideEffectsOnlyReceiverLocals) {
      if (objectExpr.containsAsReceiver(provider, local)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code target}, which the code being checked assigns to, might be {@code
   * objectExpr} or a receiver within it; that is, if the assignment might change which object
   * {@code objectExpr} denotes.
   *
   * <p>The test is not merely syntactic, because two different expressions might denote the same
   * object. For example, after {@code Node alias = p;}, assigning to {@code alias.next} changes
   * which object {@code p.next} denotes; and if formal parameters {@code p} and {@code q} are the
   * same object, assigning to {@code q.next} does too. Therefore, {@code target} might be any field
   * access of the same field, or any array access of reference type, within {@code objectExpr}. The
   * exception is a {@code target} that is part of an object that the code being checked created, in
   * the sense of {@link #isPartOfFreshlyAllocated}: that object is not reached through {@code
   * objectExpr} on entry.
   *
   * @param target an expression that the code being checked assigns to
   * @param objectExpr an expression for an object
   * @param strictlyWithin true if {@code objectExpr} itself is not considered, only the receivers
   *     within it
   * @return true if {@code target} might be {@code objectExpr} or a receiver within it
   */
  private boolean mightDenoteReceiverWithin(
      JavaExpression target, JavaExpression objectExpr, boolean strictlyWithin) {
    if (objectExpr.containsAsReceiver(checker.getTypeFactory(), target)
        && !(strictlyWithin && objectExpr.syntacticEquals(target))) {
      return true;
    }
    if (isPartOfFreshlyAllocated(target)) {
      return false;
    }
    for (JavaExpression e = strictlyWithin ? receiverOf(objectExpr) : objectExpr;
        e != null;
        e = receiverOf(e)) {
      if (e instanceof FieldAccess fieldAccess && target instanceof FieldAccess targetAccess) {
        if (fieldAccess.getField().equals(targetAccess.getField())) {
          return true;
        }
      } else if (e instanceof ArrayAccess
          && target instanceof ArrayAccess
          && !target.getType().getKind().isPrimitive()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the expression that {@code expr} is reached through: the receiver of a non-static field
   * access or of a method call, or the array of an array access. Returns null for any other
   * expression.
   *
   * <p>This over-approximates {@link JavaExpression#containsAsReceiver}, which does not look
   * through a method call that might have side effects.
   *
   * @param expr an expression
   * @return the expression that {@code expr} is reached through, or null if there is none
   */
  private static @Nullable JavaExpression receiverOf(JavaExpression expr) {
    if (expr instanceof FieldAccess fieldAccess) {
      return fieldAccess.isStatic() ? null : fieldAccess.getReceiver();
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return arrayAccess.getArray();
    } else if (expr instanceof MethodCall methodCall) {
      return methodCall.getReceiver();
    } else {
      return null;
    }
  }

  /**
   * Returns the local variables that might be in {@link #sideEffectsOnlyLocals}, each mapped to the
   * values that the code being checked assigns to it. Such a local variable is one whose every
   * assignment is a simple assignment or initializer, as opposed to a compound assignment such as
   * {@code x += 1} or the variable of an enhanced {@code for} loop.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @return the local variables that might be in {@link #sideEffectsOnlyLocals}, with their values
   */
  private static Map<LocalVariable, List<JavaExpression>> sideEffectsOnlyLocalCandidates(
      LocalAssignmentScanner localAssignments) {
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
    return candidates;
  }

  /**
   * Fills in {@link #sideEffectsOnlyLocals} and {@link #sideEffectsOnlyReceiverLocals}, which must
   * be empty. {@link #report} calls this method after the scan, because the result depends on the
   * assignments that callees might perform.
   *
   * <p>For example, given {@code @SideEffectsOnly("this")}, {@code cur} is in both lists for {@code
   * Node cur = this.head; ... cur = cur.next;}: {@code this.head} is reached through {@code this},
   * and {@code cur.next} is reached through {@code cur}.
   */
  private void initSideEffectsOnlyLocals() {
    Map<LocalVariable, List<JavaExpression>> candidates = sideEffectsOnlyLocalCandidates;
    // Start with every candidate in both lists, and repeatedly remove any local variable that is
    // assigned a value that the current lists do not permit.  The result is sound because Java's
    // definite assignment rules ensure that every local variable that a value mentions has already
    // been assigned, so by induction over the execution it holds a permitted value.
    sideEffectsOnlyLocals.addAll(candidates.keySet());
    sideEffectsOnlyReceiverLocals.addAll(candidates.keySet());
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Map.Entry<LocalVariable, List<JavaExpression>> entry : candidates.entrySet()) {
        LocalVariable local = entry.getKey();
        for (JavaExpression value : entry.getValue()) {
          if (sideEffectsOnlyReceiverLocals.contains(local)
              && !permitsModifyingObject(value, false, -1)) {
            sideEffectsOnlyReceiverLocals.remove(local);
            changed = true;
          }
          if (sideEffectsOnlyLocals.contains(local) && !permitsModifyingObject(value, true, -1)) {
            sideEffectsOnlyLocals.remove(local);
            changed = true;
          }
        }
      }
    }
  }

  /**
   * Adds to {@code values} the expressions that the given tree might evaluate to: for a conditional
   * expression, those of both branches; for an assignment expression, those of its right-hand side;
   * and otherwise the tree itself, without enclosing parentheses and reference casts.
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
    } else {
      values.add(expressionFromTree(stripped));
    }
  }

  /**
   * Returns true if the given expression mentions any of the given variables.
   *
   * @param expr an expression
   * @param variables variables to look for
   * @return true if {@code expr} mentions any of {@code variables}
   */
  private static boolean mentionsAny(JavaExpression expr, Set<VariableElement> variables) {
    for (VariableElement variable : variables) {
      if (expr.containsSyntacticEqualJavaExpression(new LocalVariable(variable))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression mentions any of the given variables, other than as its
   * root receiver. For example, {@code p} is the root receiver of {@code p.next} and {@code
   * p.arr[0]}, but {@code i} is not the root receiver of {@code a[i]}.
   *
   * @param expr an expression
   * @param variables variables to look for
   * @return true if {@code expr} mentions any of {@code variables} other than as its root receiver
   */
  private static boolean mentionsOtherThanAsRoot(
      JavaExpression expr, Set<VariableElement> variables) {
    JavaExpression e = expr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        if (mentionsAny(arrayAccess.getIndex(), variables)) {
          return true;
        }
        e = arrayAccess.getArray();
      } else if (e instanceof LocalVariable) {
        return false;
      } else {
        return mentionsAny(e, variables);
      }
    }
  }

  /**
   * Returns the given expression, with the receiver of every access to a static field replaced by
   * the class that declares the field. A static field can be written in several ways, such as
   * {@code global}, {@code Node.global}, and {@code p.global}, all of which denote the same
   * location. After this rewriting, they are syntactically equal, and {@code p.global} is no longer
   * reached through {@code p}.
   *
   * @param expr an expression
   * @param types the type utilities, used to erase the type of each declaring class
   * @return the expression, with every static field access written in terms of its declaring class
   */
  protected static JavaExpression canonicalize(JavaExpression expr, Types types) {
    if (!expr.containsOfClass(FieldAccess.class)) {
      return expr;
    }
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
        };
    return converter.convert(expr);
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
    sideEffects.add(new SideEffect(node, lhs, true, -1, false));
    return super.visitAssignment(node, aVoid);
  }

  @Override
  public Void visitUnary(UnaryTree node, Void aVoid) {
    switch (node.getKind()) {
      case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
        JavaExpression operand = expressionFromTree(node.getExpression());
        sideEffects.add(new SideEffect(node, operand, true, -1, false));
      }
      default -> {}
    }
    return super.visitUnary(node, aVoid);
  }

  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
    JavaExpression lhs = expressionFromTree(node.getVariable());
    sideEffects.add(new SideEffect(node, lhs, true, -1, false));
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
      if (allNewOrNull(entry.getValue())) {
        result.add(local);
      }
    }
    return result;
  }

  /**
   * Returns the local variables that hold an array into whose elements the given code stores a
   * value other than a {@code new} expression or {@code null}, in the sense of {@link
   * #isNewOrNull}. Such a value might be an object that existed before the method being checked was
   * called.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @return the local variables that hold an array into which the code being checked might store a
   *     pre-existing object
   */
  private static Set<VariableElement> localsWithNonFreshElements(
      LocalAssignmentScanner localAssignments) {
    Set<VariableElement> result = new HashSet<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.elementAssignedValues.entrySet()) {
      if (!allNewOrNull(entry.getValue())) {
        result.add(entry.getKey());
      }
    }
    return result;
  }

  /**
   * Returns true if every given expression is a {@code new} expression or {@code null}, in the
   * sense of {@link #isNewOrNull}.
   *
   * @param values expression trees
   * @return true if every given expression is a {@code new} expression or {@code null}
   */
  private static boolean allNewOrNull(List<ExpressionTree> values) {
    for (ExpressionTree value : values) {
      if (!isNewOrNull(value)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the
   * expression itself creates. That is, the expression is a {@code new} expression or the {@code
   * null} literal, possibly within parentheses and reference casts, or it is a conditional
   * expression each of whose branches is such an expression. An example is {@code (b ? new Node() :
   * null)}.
   *
   * <p>A cast that involves a primitive type is not looked through. For example, {@code (int) new
   * Integer(5)} unboxes the new object, and boxing the result might yield a cached {@code Integer}
   * that existed before the call.
   *
   * @param tree an expression tree
   * @return true if the given expression evaluates to {@code null} or to an object that it creates
   */
  private static boolean isNewOrNull(ExpressionTree tree) {
    return isFreshOrNull(tree, Collections.emptySet());
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the code
   * being checked created. This is like {@link #isNewOrNull}, except that each branch may also be
   * one of the given fresh local variables.
   *
   * @param tree an expression tree
   * @param freshLocals local variables that always hold {@code null} or an object that the code
   *     being checked created
   * @return true if the given expression evaluates to {@code null} or to an object that the code
   *     being checked created
   */
  private static boolean isFreshOrNull(ExpressionTree tree, Set<VariableElement> freshLocals) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    return switch (t.getKind()) {
      case NEW_CLASS, NEW_ARRAY, NULL_LITERAL -> true;
      case IDENTIFIER -> {
        Element element = TreeUtils.elementFromUse((IdentifierTree) t);
        yield element instanceof VariableElement && freshLocals.contains(element);
      }
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) t;
        yield isFreshOrNull(conditional.getTrueExpression(), freshLocals)
            && isFreshOrNull(conditional.getFalseExpression(), freshLocals);
      }
      default -> false;
    };
  }

  /**
   * Returns true if the given expression always evaluates to {@code null}: it is the {@code null}
   * literal, possibly within parentheses and reference casts, or it is a conditional expression
   * each of whose branches is such an expression.
   *
   * @param tree an expression tree
   * @return true if the given expression always evaluates to {@code null}
   */
  private static boolean isNullOnly(ExpressionTree tree) {
    return isNullOnly(tree, Collections.emptySet());
  }

  /**
   * Returns true if the given expression always evaluates to {@code null}. This is like {@link
   * #isNullOnly(ExpressionTree)}, except that each branch may also be one of the given local
   * variables.
   *
   * @param tree an expression tree
   * @param nullOnlyLocals local variables that always hold {@code null}
   * @return true if the given expression always evaluates to {@code null}
   */
  private static boolean isNullOnly(ExpressionTree tree, Set<VariableElement> nullOnlyLocals) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    return switch (t.getKind()) {
      case NULL_LITERAL -> true;
      case IDENTIFIER -> {
        Element element = TreeUtils.elementFromUse((IdentifierTree) t);
        yield element instanceof VariableElement && nullOnlyLocals.contains(element);
      }
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) t;
        yield isNullOnly(conditional.getTrueExpression(), nullOnlyLocals)
            && isNullOnly(conditional.getFalseExpression(), nullOnlyLocals);
      }
      default -> false;
    };
  }

  /**
   * Returns the local variables that always hold {@code null}: those that are assigned only values
   * that are {@linkplain #isNullOnly(ExpressionTree) always {@code null}}.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @return the local variables that always hold {@code null}
   */
  private static Set<VariableElement> nullOnlyLocals(LocalAssignmentScanner localAssignments) {
    Set<VariableElement> result = new HashSet<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (localAssignments.otherwiseAssigned.contains(local)) {
        continue;
      }
      boolean allNull = true;
      for (ExpressionTree value : entry.getValue()) {
        if (!isNullOnly(value)) {
          allNull = false;
          break;
        }
      }
      if (allNull) {
        result.add(local);
      }
    }
    return result;
  }

  /**
   * Collects the assignments in the code being checked. For each assignment, this scanner records
   * the assigned expression: a tree, such as {@code new Node()} in {@code p.next = new Node();},
   * not a run-time value. It records the expressions assigned to each local variable, to each
   * formal parameter, and to each other expression, such as a field or an array element.
   *
   * <p>This scanner descends into the body of a lambda and of a local or anonymous class, which
   * {@link DisallowedSideEffects} itself does not scan. That is harmless. Such a body can assign to
   * a local variable only if the body itself declares that variable: Java permits the body to use a
   * local variable of an enclosing method only if that variable is effectively final, and assigning
   * to a variable makes it not effectively final. Therefore, the extra variables that this scanner
   * finds in such a body are ones that the code being checked cannot refer to, and no assignment to
   * a local variable of the code being checked goes unseen. An assignment to an expression that is
   * not a local variable, in such a body, might run during the code being checked, so it is correct
   * to collect it -- unless it assigns to a field of the {@code this} of such a class, which is a
   * different object than the {@code this} of the code being checked.
   */
  private static class LocalAssignmentScanner extends TreeScanner<Void, Void> {

    /**
     * The expressions assigned to each local variable: each initializer of its declaration and the
     * right-hand side of each assignment to it. A local variable that is never so assigned is
     * absent.
     */
    final Map<VariableElement, List<ExpressionTree>> assignedValues = new HashMap<>(2);

    /**
     * The local variables that are assigned a value that is not recorded in {@link
     * #assignedValues}: the target of a compound assignment, and the variable of an enhanced {@code
     * for} loop, which each iteration assigns.
     */
    final Set<VariableElement> otherwiseAssigned = new HashSet<>(2);

    /**
     * The assignments to expressions other than local variables, such as fields and array elements:
     * each is a pair of the target and the assigned expression. Each target has {@code super}
     * replaced by {@code this}, as in {@link DisallowedSideEffects#expressionFromTree}.
     *
     * <p>An assignment to a field of an object of a class that is declared within the code being
     * checked is omitted; see {@link #isFieldOfNestedObject}.
     */
    final List<IPair<JavaExpression, ExpressionTree>> nonLocalAssignments = new ArrayList<>(2);

    /**
     * The classes, declared within the code being checked, whose bodies are being scanned. The
     * innermost is first.
     */
    private final ArrayDeque<TypeElement> nestedClasses = new ArrayDeque<>(1);

    /**
     * The expressions assigned to each formal parameter that is assigned to: the right-hand side of
     * each assignment to it. For a compound assignment such as {@code i += 1}, or an increment or
     * decrement such as {@code i++}, the expression is that tree itself, which is not {@linkplain
     * DisallowedSideEffects#isFreshOrNull fresh or {@code null}}. Such an update changes which
     * location an expression such as {@code a[i]} denotes, even though it cannot change the state
     * of an object.
     */
    final Map<VariableElement, List<ExpressionTree>> parameterAssignedValues = new HashMap<>(2);

    /**
     * The values assigned to the elements of each local variable that holds an array, as in {@code
     * a[i] = v} or {@code a[i][j] = v}. Such an assignment does not change which array the variable
     * holds, so it is kept separate from {@link #assignedValues}. It is relevant to whether the
     * array might hold a pre-existing object; see {@link
     * DisallowedSideEffects#localsWithNonFreshElements}.
     */
    final Map<VariableElement, List<ExpressionTree>> elementAssignedValues = new HashMap<>(2);

    /** Creates a LocalAssignmentScanner. */
    LocalAssignmentScanner() {}

    @Override
    public Void visitAnnotation(AnnotationTree node, Void aVoid) {
      // An annotation assigns nothing; see `DisallowedSideEffects.visitAnnotation`.
      return null;
    }

    @Override
    public Void visitClass(ClassTree node, Void aVoid) {
      TypeElement classElt = TreeUtils.elementFromDeclaration(node);
      if (classElt == null) {
        return super.visitClass(node, aVoid);
      }
      nestedClasses.push(classElt);
      try {
        return super.visitClass(node, aVoid);
      } finally {
        nestedClasses.pop();
      }
    }

    @Override
    public Void visitVariable(VariableTree node, Void aVoid) {
      ExpressionTree initializer = node.getInitializer();
      if (initializer != null) {
        // A declaration with no initializer says nothing about what the variable holds.
        VariableElement element = TreeUtils.elementFromDeclaration(node);
        record(element, initializer);
        if (element != null
            && element.getKind() == ElementKind.FIELD
            && !ElementUtils.isStatic(element)
            && nestedClasses.isEmpty()) {
          // An instance field initializer, which runs as part of a constructor, assigns to
          // `this.field`.  A field declared in a class within the code being checked is a field of
          // an object of that class, not of the `this` of the code being checked.
          recordNonLocalAssignment(JavaExpression.fromVariableTree(node), initializer);
        }
      }
      return super.visitVariable(node, aVoid);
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
      if (local != null) {
        otherwiseAssigned.add(local);
      }
      return super.visitEnhancedForLoop(node, aVoid);
    }

    @Override
    public Void visitAssignment(AssignmentTree node, Void aVoid) {
      ExpressionTree value = node.getExpression();
      Element assigned = assignedVariable(node.getVariable());
      record(assigned, value);
      recordParameterAssignment(node.getVariable(), value);
      if (!isFieldOfNestedObject(node.getVariable())) {
        recordNonLocalAssignment(expressionFromTree(node.getVariable()), value);
      }
      VariableElement arrayLocal = localVariable(assignedArrayVariable(node.getVariable()));
      if (arrayLocal != null) {
        elementAssignedValues.computeIfAbsent(arrayLocal, k -> new ArrayList<>(1)).add(value);
      }
      return super.visitAssignment(node, aVoid);
    }

    /**
     * Returns true if the given assignment target is reached, through field accesses and array
     * accesses, from the {@code this} of a class that is declared within the code being checked.
     * Such a {@code this} is an object of that class, not the {@code this} of the code being
     * checked, even though their {@link ThisReference}s are syntactically equal.
     *
     * <p>Returns false if the target is reached through some other expression, such as {@code
     * Outer.this} where {@code Outer} is a class that encloses the code being checked. Also returns
     * false in cases that this method does not recognize, which is conservative: it causes the
     * assignment to be recorded.
     *
     * @param target the left-hand side of an assignment
     * @return true if {@code target} is reached from the {@code this} of a nested class
     */
    private boolean isFieldOfNestedObject(ExpressionTree target) {
      if (nestedClasses.isEmpty()) {
        return false;
      }
      ExpressionTree t = TreeUtils.withoutParens(target);
      while (true) {
        if (t instanceof ArrayAccessTree arrayAccess) {
          t = TreeUtils.withoutParens(arrayAccess.getExpression());
        } else if (t instanceof MemberSelectTree memberSelect) {
          if (TreeUtils.isExplicitThisDereference(memberSelect)) {
            // `C.this`
            Element classElt = TypesUtils.getTypeElement(TreeUtils.typeOf(memberSelect));
            return classElt != null && nestedClasses.contains(classElt);
          }
          Element element = TreeUtils.elementFromUse(memberSelect);
          if (element == null
              || element.getKind() != ElementKind.FIELD
              || ElementUtils.isStatic(element)) {
            return false;
          }
          t = TreeUtils.withoutParens(memberSelect.getExpression());
        } else if (t instanceof IdentifierTree identifier) {
          Name name = identifier.getName();
          if (name.contentEquals("this") || name.contentEquals("super")) {
            // An unqualified `this` or `super` is the innermost class's.
            return true;
          }
          Element element = TreeUtils.elementFromUse(identifier);
          if (element == null
              || element.getKind() != ElementKind.FIELD
              || ElementUtils.isStatic(element)) {
            return false;
          }
          // The implicit receiver of the field is the `this` of the innermost enclosing class of
          // which the field is a member.
          for (TypeElement nestedClass : nestedClasses) {
            if (isMemberField((VariableElement) element, nestedClass)) {
              return true;
            }
          }
          return false;
        } else {
          return false;
        }
      }
    }

    /**
     * Returns true if the given instance field is a member of the given class: the class declares
     * it, or inherits it from a superclass.
     *
     * @param field an instance field
     * @param classElt a class
     * @return true if {@code field} is a member of {@code classElt}
     */
    private static boolean isMemberField(VariableElement field, TypeElement classElt) {
      Element declaringClass = field.getEnclosingElement();
      if (declaringClass.equals(classElt)) {
        return true;
      }
      Set<Modifier> modifiers = field.getModifiers();
      if (modifiers.contains(Modifier.PRIVATE)) {
        return false;
      }
      boolean samePackageRequired =
          !modifiers.contains(Modifier.PUBLIC) && !modifiers.contains(Modifier.PROTECTED);
      for (TypeElement superclass = ElementUtils.getSuperClass(classElt);
          superclass != null;
          superclass = ElementUtils.getSuperClass(superclass)) {
        if (superclass.equals(declaringClass)) {
          return !samePackageRequired
              || ElementUtils.enclosingPackage(declaringClass)
                  .equals(ElementUtils.enclosingPackage(classElt));
        }
      }
      return false;
    }

    /**
     * Records one assignment to an expression, in {@link #nonLocalAssignments}. Does nothing if the
     * target is a local variable.
     *
     * <p>A final field is recorded, even though no other code can assign to it: its initializer, or
     * an assignment in a constructor, determines what it denotes.
     *
     * @param target the expression that is assigned to
     * @param value the assigned expression
     */
    private void recordNonLocalAssignment(JavaExpression target, ExpressionTree value) {
      if (!(target instanceof LocalVariable)) {
        nonLocalAssignments.add(IPair.of(target, value));
      }
    }

    /**
     * Returns the variable that holds the array whose element the given target is, if the target is
     * an array access, possibly nested, whose array is a variable; returns null otherwise. For
     * example, this returns the element for {@code a} given {@code a[0]} or {@code a[0][1]}.
     *
     * @param target the left-hand side of an assignment
     * @return the variable that holds the array whose element is assigned, or null
     */
    private static @Nullable Element assignedArrayVariable(ExpressionTree target) {
      ExpressionTree t = TreeUtils.withoutParens(target);
      if (!(t instanceof ArrayAccessTree)) {
        return null;
      }
      while (t instanceof ArrayAccessTree arrayAccess) {
        t = TreeUtils.withoutParens(arrayAccess.getExpression());
      }
      return assignedVariable(t);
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
      recordParameterAssignment(node.getVariable(), node);
      return super.visitCompoundAssignment(node, aVoid);
    }

    @Override
    public Void visitUnary(UnaryTree node, Void aVoid) {
      switch (node.getKind()) {
        case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT ->
            recordParameterAssignment(node.getExpression(), node);
        default -> {}
      }
      return super.visitUnary(node, aVoid);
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
     * Records one assignment to a formal parameter, in {@link #parameterAssignedValues}. Does
     * nothing if the target is not a formal parameter.
     *
     * @param target the expression that is assigned to
     * @param value the assigned expression, or the compound assignment or increment or decrement
     *     itself
     */
    private void recordParameterAssignment(ExpressionTree target, ExpressionTree value) {
      ExpressionTree variable = TreeUtils.withoutParens(target);
      if (variable instanceof IdentifierTree) {
        Element element = TreeUtils.elementFromTree(variable);
        if (element != null && element.getKind() == ElementKind.PARAMETER) {
          parameterAssignedValues
              .computeIfAbsent((VariableElement) element, k -> new ArrayList<>(1))
              .add(value);
        }
      }
    }

    /**
     * Records one assignment to a variable. Does nothing if the variable is not a local variable.
     *
     * @param element the variable that is assigned to, or null if the assignment target is not a
     *     variable
     * @param value the assigned expression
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
