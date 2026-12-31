package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.StatementTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symtab;
import com.sun.tools.javac.code.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.Name;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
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
import org.checkerframework.dataflow.expression.BinaryOperation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.FormalParameter;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionConverter;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.UnaryOperation;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.dataflow.qual.SideEffectsOnly;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.dataflow.util.PurityKind;
import org.checkerframework.dataflow.util.PurityUtils;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.InternalUtils;
import org.checkerframework.javacutil.Resolver;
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
   * The expressions, such as fields and array elements, that the code being checked assigns a value
   * that might be an object that existed before the call: a value that is not {@linkplain
   * #isFreshOrNull fresh or {@code null}} and that is not the object under construction, as
   * described in {@link #newAssignmentTargets}. Each has {@code super} replaced by {@code this}, as
   * in {@link #expressionFromTree}, and is {@link #canonicalize canonicalized}.
   *
   * <p>This list contains no local variable and no formal parameter.
   */
  protected final List<Store> nonFreshAssignmentTargets;

  /**
   * The expressions, such as fields and array elements, that the code being checked assigns an
   * object that it created: a value that is {@linkplain #isFreshOrNull fresh or {@code null}}, but
   * that is not {@linkplain #isNullOnly always {@code null}}, or, within a constructor, the object
   * under construction, written as an unqualified {@code this}. Each has {@code super} replaced by
   * {@code this}, as in {@link #expressionFromTree}, and is {@link #canonicalize canonicalized}.
   *
   * <p>This list contains no local variable and no formal parameter. It omits the targets in {@link
   * #newPrimitiveArrayAssignmentTargets}.
   */
  protected final List<Store> newAssignmentTargets;

  /**
   * The expressions, such as fields and array elements, that the code being checked assigns but
   * that are in none of {@link #nonFreshAssignmentTargets}, {@link #newAssignmentTargets}, and
   * {@link #newPrimitiveArrayAssignmentTargets}: those that it assigns a value that is {@linkplain
   * #isNullOnly always {@code null}}, and those that it updates by an increment, a decrement, or a
   * compound assignment such as {@code +=}. Each has {@code super} replaced by {@code this}, as in
   * {@link #expressionFromTree}, and is {@link #canonicalize canonicalized}.
   *
   * <p>Such an assignment does not make an expression denote another object through a field or
   * array access: {@code null} has no fields or elements, and an updated value is a primitive or a
   * String. But it can change the value of an array index, such as {@code this.index} in {@code
   * #1[this.index]} or {@code this.slot()} in {@code #1[this.slot()]}; see {@link
   * #mightChangeIndexWithin}. And it can change what a method returns; see {@link
   * #mightChangeCallResultWithin}.
   *
   * <p>This list contains no local variable and no formal parameter.
   */
  protected final List<Store> otherAssignmentTargets;

  /**
   * The expressions that the code being checked assigns an object that it created, as for {@link
   * #newAssignmentTargets}, where that object is an array of primitives, such as {@code int[]}. No
   * element of such an array is an object, so no object that existed before the call is reached
   * through it. The test is on the assigned value, not on the declared type of the target, which
   * might be {@code Object}.
   */
  protected final List<Store> newPrimitiveArrayAssignmentTargets;

  // Each of the four lists above holds a `Store`, rather than only its target, so that the store
  // being checked can be told apart from another store with a syntactically equal target, such as
  // one in a previous statement.

  /** The stores in {@link #nonFreshAssignmentTargets}, indexed; see {@link #candidateStores}. */
  private final StoreIndex nonFreshStoreIndex;

  /** The stores in {@link #newAssignmentTargets}, indexed; see {@link #candidateStores}. */
  private final StoreIndex newStoreIndex;

  /**
   * The stores in {@link #newPrimitiveArrayAssignmentTargets}, indexed; see {@link
   * #candidateStores}.
   */
  private final StoreIndex newPrimitiveArrayStoreIndex;

  /** The stores in {@link #otherAssignmentTargets}, indexed; see {@link #candidateStores}. */
  private final StoreIndex otherStoreIndex;

  /**
   * An assignment, an increment, a decrement, or a compound assignment in the code being checked,
   * to an expression other than a local variable.
   *
   * @param target the expression that is assigned to, with {@code super} replaced by {@code this},
   *     as in {@link #expressionFromTree}, and {@link #canonicalize canonicalized}
   * @param site the tree that performs the store: an {@link AssignmentTree}, a {@link UnaryTree}, a
   *     {@link CompoundAssignmentTree}, or the {@link VariableTree} of a field with an initializer
   */
  protected record Store(JavaExpression target, Tree site) {}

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
   * The local variables whose value does not depend on the state of any object that the code being
   * checked created: every value assigned to them satisfies {@link #isIndependentOfNewObjects}. For
   * example, {@code i} is in this set after {@code int i = 0;}, but not after {@code int i =
   * scratch.f;} where {@code scratch} holds a new object. See {@link #mightPassFreshObject}.
   */
  private final Set<VariableElement> localsIndependentOfNewObjects;

  /**
   * True if the code being checked is a constructor, so {@code this} is an object that did not
   * exist before the call; see {@link #isIndependentOfNewObjects}.
   */
  private final boolean thisIsNew;

  /**
   * The local variables that always hold {@code null} or an object that the method being checked
   * created. Modifying such an object is not a side effect that is visible to the caller. A local
   * variable that holds an array to whose elements the method assigns other objects is absent; see
   * {@link #freshLocals(LocalAssignmentScanner, Set)}.
   */
  protected final Set<VariableElement> freshLocals;

  /**
   * True if the code being checked is a constructor whose object under construction does not
   * escape: no expression that is reached through an object that existed before the call can denote
   * it. See {@link LocalAssignmentScanner#thisMightEscape}. A constructor of a class whose
   * superclass is not {@code Object} is treated as letting {@code this} escape, because the
   * superclass constructor, which might be implicit, is passed {@code this}.
   */
  private final boolean isConstructorOfUnescapedObject;

  /** The checker to use. */
  protected final BaseTypeChecker checker;

  /** True if "-AassumeSideEffectFree" or "-AassumePure" was passed on the command line. */
  protected final boolean assumeSideEffectFree;

  /** True if "-AassumePureGetters" was passed on the command line. */
  protected final boolean assumePureGetters;

  /**
   * The constructor being checked, or null if the code being checked is not a constructor. Within a
   * constructor, {@code this} is an object that did not exist when the constructor's arguments were
   * evaluated.
   */
  private final @Nullable ExecutableElement constructorBeingChecked;

  /**
   * The class of the object that {@code this} denotes in the code being checked, or null if it is
   * not known. It is null if the code is static, or if the class is neither a top-level class nor a
   * member class. If the class has an enclosing instance, then the {@code this} of that enclosing
   * instance might be written as a {@link ThisReference} too; see {@link #receiverType}.
   *
   * <p>The type of a {@link ThisReference} need not be this class. For example, for an unqualified
   * use {@code next} of a field that a superclass {@code Base} declares, the {@link ThisReference}
   * has type {@code Base}; see {@link #receiverType}.
   */
  private @Nullable TypeElement thisClass = null;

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
    this(
        sideEffectsOnlyExpressions,
        checkedCode,
        thisType,
        checker,
        assumeSideEffectFree,
        assumePureGetters,
        null);
  }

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
   * @param constructorBeingChecked the constructor being checked, or null if the code being checked
   *     is not a constructor
   */
  protected DisallowedSideEffects(
      List<JavaExpression> sideEffectsOnlyExpressions,
      List<? extends Tree> checkedCode,
      TypeMirror thisType,
      BaseTypeChecker checker,
      boolean assumeSideEffectFree,
      boolean assumePureGetters,
      @Nullable ExecutableElement constructorBeingChecked) {
    this.constructorBeingChecked = constructorBeingChecked;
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
    TypeElement constructorClass =
        constructorBeingChecked == null
            ? null
            : ElementUtils.enclosingTypeElement(constructorBeingChecked);
    TypeElement constructorSuperclass =
        constructorClass == null ? null : ElementUtils.getSuperClass(constructorClass);
    this.isConstructorOfUnescapedObject =
        constructorSuperclass != null
            && constructorSuperclass.getQualifiedName().contentEquals("java.lang.Object")
            && !localAssignments.thisMightEscape;
    Set<VariableElement> nullOnlyLocals = nullOnlyLocals(localAssignments);
    this.freshLocals = freshLocals(localAssignments, nullOnlyLocals);
    Set<VariableElement> primitiveArrayLocals =
        localsAssignedOnly(localAssignments, DisallowedSideEffects::isNewPrimitiveArrayOrNull);
    // Within a constructor, `this` is a new object.
    boolean thisIsNew = constructorBeingChecked != null;
    this.thisIsNew = thisIsNew;
    this.localsIndependentOfNewObjects =
        localsAssignedOnly(
            localAssignments,
            (value, independentLocals) ->
                isIndependentOfNewObjects(value, independentLocals, thisIsNew));

    // The targets are classified only after `freshLocals` is computed, because a value that is a
    // fresh local variable is an object that the code being checked created.
    this.nonFreshAssignmentTargets = new ArrayList<>(2);
    this.newAssignmentTargets = new ArrayList<>(2);
    this.otherAssignmentTargets = new ArrayList<>(2);
    this.newPrimitiveArrayAssignmentTargets = new ArrayList<>(0);
    for (LocalAssignmentScanner.NonLocalAssignment assignment :
        localAssignments.nonLocalAssignments) {
      Store store =
          new Store(
              canonicalize(
                  assignment.target(), thisType, checker.getTypeFactory(), representatives),
              assignment.site());
      ExpressionTree value = assignment.value();
      if (isNullOnly(value, nullOnlyLocals)) {
        // Assigning `null` does not make a field or array access denote another object:  `null` has
        // no fields or elements.  It can change the value of an array index or what a method
        // returns, though.
        otherAssignmentTargets.add(store);
      } else if (isNewPrimitiveArrayOrNull(value, primitiveArrayLocals)) {
        // A local variable whose static type is `Object` might always hold a new array of
        // primitives, as `scratch` and `copy` do after
        // `Object scratch = new int[1]; Object copy = scratch;`.  `freshLocals` does not contain
        // `copy`.
        newPrimitiveArrayAssignmentTargets.add(store);
      } else if (isFreshOrNullOrUnderConstruction(
          value,
          assignment.unqualifiedThisIsOwn(),
          constructorBeingChecked == null ? null : constructorBeingChecked.getEnclosingElement(),
          freshLocals)) {
        if (isPrimitiveArray(store.target().getType())
            || isPrimitiveArray(TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(value)))) {
          newPrimitiveArrayAssignmentTargets.add(store);
        } else {
          newAssignmentTargets.add(store);
        }
      } else {
        nonFreshAssignmentTargets.add(store);
      }
    }
    for (Store updated : localAssignments.nonLocalUpdates) {
      otherAssignmentTargets.add(
          new Store(
              canonicalize(updated.target(), thisType, checker.getTypeFactory(), representatives),
              updated.site()));
    }
    this.nonFreshStoreIndex = StoreIndex.of(nonFreshAssignmentTargets);
    this.newStoreIndex = StoreIndex.of(newAssignmentTargets);
    this.otherStoreIndex = StoreIndex.of(otherAssignmentTargets);
    this.newPrimitiveArrayStoreIndex = StoreIndex.of(newPrimitiveArrayAssignmentTargets);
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
            assumePureGetters,
            constructorElt);
    scanner.thisClass = thisClassOf(statement);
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
    scanner.thisClass = thisClassOf(statement);
    scanner.scan(statement, null);
    scanner.report(methodName);
  }

  /**
   * Returns the class of the object that {@code this} denotes in the given code, if it is known, in
   * the sense of {@link #thisClass}.
   *
   * @param statement a method body or the body of a lambda
   * @return the class of {@code this} in {@code statement}, or null if it is not known
   */
  private static @Nullable TypeElement thisClassOf(TreePath statement) {
    MethodTree method = TreePathUtil.enclosingMethod(statement);
    if (method == null || method.getModifiers().getFlags().contains(Modifier.STATIC)) {
      return null;
    }
    ClassTree classTree = TreePathUtil.enclosingClass(statement);
    if (classTree == null) {
      return null;
    }
    TypeElement classElt = TreeUtils.elementFromDeclaration(classTree);
    if (classElt == null) {
      return null;
    }
    NestingKind nesting = classElt.getNestingKind();
    if (!(nesting == NestingKind.TOP_LEVEL || nesting == NestingKind.MEMBER)) {
      return null;
    }
    return classElt;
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
        && !isCoveredByAnnotation(expr, false, null);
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
   * <p>The store at {@code singleExecutionSite} is not considered to change what the receiver or an
   * index of {@code expr} denotes: the store executes only after they are evaluated.
   *
   * <p>This method replaces the former {@code isDisallowedAssignmentTarget(JavaExpression)}. A
   * subclass that overrode that method must override this one instead.
   *
   * @param expr the expression that is assigned to
   * @param singleExecutionSite the store that assigns to {@code expr}, if it executes at most once
   *     per execution of the code being checked; otherwise null
   * @return true if assigning to the given expression is a side effect beyond what is listed in the
   *     {@link SideEffectsOnly} annotation
   */
  protected boolean isDisallowedAssignmentTarget(
      JavaExpression expr, @Nullable Tree singleExecutionSite) {
    return expr.isAssignableByOtherCode()
        && !isPartOfFreshlyAllocated(expr)
        && !isCoveredByAnnotation(expr, true, singleExecutionSite);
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
   * Returns true if the given expression is covered by the {@link SideEffectsOnly} annotation of
   * the method being checked. That is, one of the following holds:
   *
   * <ul>
   *   <li>The expression is assigned to, the annotation lists it, and its receiver (if any) denotes
   *       the same object as when the method was called or an object that the code being checked
   *       created, as described below. Assigning to the expression changes its value, which the
   *       annotation permits. For example, under {@code @SideEffectsOnly("#1.next")}, a method can
   *       assign {@code p.next = q}.
   *   <li>The side effect changes the state of an object that the annotation permits modifying. The
   *       annotation permits modifying the object if the object's expression is listed in the
   *       annotation or is reached through a listed expression, and the object's expression denotes
   *       either the object that it denoted when the method was called or an object that the code
   *       being checked created. The object's expression is:
   *       <ul>
   *         <li>the expression itself, if the expression's value is mutated. For example, under
   *             {@code @SideEffectsOnly("#1")}, a method can call {@code reset(p.next)}, where
   *             {@code reset} is annotated as {@code @SideEffectsOnly("#1")}: the call modifies the
   *             object that {@code p.next} denotes, which is reached through {@code p}.
   *         <li>the expression's receiver, if the expression is a field or array element that is
   *             assigned to. For example, under {@code @SideEffectsOnly("#1")}, a method can assign
   *             {@code p.next.value = 0}, which modifies the object that {@code p.next} denotes.
   *             But if the method first assigns {@code p.next = q}, then {@code p.next.value = 0}
   *             is not covered: it modifies {@code q}, which the annotation does not permit
   *             modifying.
   *       </ul>
   * </ul>
   *
   * <p>The object's expression might denote a different object if the code being checked assigns,
   * to the object's expression or to a receiver within it, a value that might be an object that
   * existed before the call, as {@code p.next = q} does. The same holds if the code assigns a
   * {@code new} object to a receiver strictly within the object's expression, because a field of
   * the new object might be an object that existed before the call. If the expression's value is
   * mutated, the same holds even if the code assigns a {@code new} object to the object's
   * expression itself: the mutation is made by a callee, which might also modify the objects that
   * are reached through the new object. For example, after {@code p.next = new Node(q);}, a call
   * {@code reset(p.next)} is not covered by {@code @SideEffectsOnly("#1")}, even though {@code
   * p.next.value = 0} is.
   *
   * <p>If the expression's value is mutated and its type (see {@link #instantiatedType}) is
   * immutable, such as {@code int}, then an assignment to the expression itself does not matter,
   * only an assignment to a receiver strictly within it. A callee cannot modify such a value; at
   * most, it assigns to the field or array element that the expression denotes. For example, after
   * {@code p.value = 1}, {@code p.value} still denotes a field of the same object. But after {@code
   * p.next = q}, {@code p.next.value} denotes a field of {@code q}.
   *
   * <p>This method compares each assignment target with the object's expression and its receivers
   * by field rather than syntactically, in the sense of {@link #mightDenoteReceiverWithin}. For
   * example, after {@code q.next = r;}, {@code p.next.value++} is not covered by the annotation
   * {@code @SideEffectsOnly({"#1.next", "#2"})}, because {@code p} and {@code q} might be the same
   * object.
   *
   * <p>A listed expression that contains an array access, such as {@code #1.children[#1.index]},
   * neither is a listed target nor covers the expressions reached through it if the code being
   * checked might change the value of an index within it, because then it might denote a different
   * array element than on entry.
   *
   * <p>A static field is not reached through any expression other than its declaring class, even if
   * it is written as {@code p.staticField}: it is not part of any object.
   *
   * <p>An enclosing instance, such as {@code Outer.this}, is reached through {@code this}, so a
   * listed {@code this} covers it, except in a constructor. There, {@code this} covers only the
   * object under construction, because an enclosing instance existed before the call.
   *
   * <p>The store that assigns to {@code expr}, if it executes at most once, is not considered to
   * change which object {@code expr}'s receiver denotes or the value of an index within {@code
   * expr}: Java evaluates them before it performs the store. For example, under the annotation
   * {@code @SideEffectsOnly("#1.getNext()")}, a method can assign {@code p.getNext().value = 1}. A
   * store within a loop gets no such exemption, because a previous iteration might have changed
   * what {@code p.getNext()} returns.
   *
   * @param expr an expression to look for
   * @param isAssignmentTarget true if {@code expr} is assigned to, and false if its value is
   *     mutated
   * @param singleExecutionSite if {@code expr} is assigned to, the store that assigns to it,
   *     provided that the store executes at most once per execution of the code being checked;
   *     otherwise null
   * @return true if the given expression is covered by the {@link SideEffectsOnly} annotation of
   *     the method being checked
   */
  protected boolean isCoveredByAnnotation(
      JavaExpression expr, boolean isAssignmentTarget, @Nullable Tree singleExecutionSite) {
    JavaExpression canonicalExpr =
        canonicalize(expr, thisType, checker.getTypeFactory(), representatives);
    boolean isListedTarget = false;
    if (isAssignmentTarget) {
      for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
        // `ThisReference.syntacticEquals` ignores types, so `Outer.this.next` is syntactically
        // equal to `this.next`.
        if (canonicalExpr.syntacticEquals(seOnlyExpression)
            && !haveIncompatibleThisRoots(canonicalExpr, seOnlyExpression)
            && !mightChangeIndexWithin(seOnlyExpression, singleExecutionSite)) {
          isListedTarget = true;
          break;
        }
      }
    }
    // The object whose state the side effect changes.  A static field is not part of any object,
    // even if it is accessed through an expression such as `p.next.staticField`:  `canonicalize`
    // makes its declaring class its receiver, and assigning to it changes the state of that class.
    JavaExpression modified;
    if (!isAssignmentTarget) {
      modified = canonicalExpr;
    } else if (canonicalExpr instanceof FieldAccess fieldAccess) {
      modified = fieldAccess.getReceiver();
    } else if (canonicalExpr instanceof ArrayAccess arrayAccess) {
      modified = arrayAccess.getArray();
    } else {
      return isListedTarget;
    }
    AnnotationProvider provider = checker.getTypeFactory();
    if (!isListedTarget) {
      boolean reachedThroughListed = false;
      for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
        // `ThisReference.syntacticEquals` ignores types, so `containsAsReceiver` does not
        // distinguish `Outer.this` from `this`.  In a method, `@SideEffectsOnly("this")` covers an
        // enclosing instance such as `Outer.this`, which is reached through `this`.  But
        // `this.next` does not cover `Outer.this.next`.  And in a constructor, `this` covers only
        // the object under construction:  a caller disregards the constructor's modifications of
        // `this`, but an enclosing instance existed before the call.
        boolean coversEnclosingInstances =
            seOnlyExpression instanceof ThisReference && constructorBeingChecked == null;
        if (modified.containsAsReceiver(provider, seOnlyExpression)
            && (coversEnclosingInstances || !haveIncompatibleThisRoots(modified, seOnlyExpression))
            && !mightChangeIndexWithin(seOnlyExpression, singleExecutionSite)) {
          reachedThroughListed = true;
          break;
        }
      }
      if (!reachedThroughListed) {
        return false;
      }
    }
    if (modified instanceof LocalVariable
        || modified instanceof ThisReference
        || modified instanceof ClassName) {
      // No store in the code being checked changes which object or class such an expression
      // denotes:  the stores are to expressions other than local variables, and `this` and a class
      // name cannot be assigned.
      return true;
    }
    // Even a listed target is not covered if its receiver might denote a different object than on
    // entry.  For example, under `@SideEffectsOnly({"#1.next", "#1.next.value"})`, after
    // `p.next = q;` the target `p.next.value` is `q.value`.
    // If the value of `modified` is immutable, then a callee can only assign to the location that
    // `modified` denotes, so an assignment to `modified` itself is irrelevant.
    boolean isImmutable =
        TypesUtils.isImmutableTypeInJdk(modified.getType())
            || TypesUtils.isImmutableTypeInJdk(TypesUtils.upperBound(instantiatedType(modified)));
    for (Store store : candidateStores(nonFreshStoreIndex, modified, isImmutable)) {
      if (!store.site().equals(singleExecutionSite)
          && mightDenoteReceiverWithin(store.target(), modified, isImmutable)) {
        return false;
      }
    }
    // A new object that is assigned to `modified` itself is not visible to the caller, so a write
    // to one of its own fields is covered.  But a callee that is passed `modified` might also
    // modify the objects that are reached through it, and a field of the new object might be an
    // object that existed before the call.  A new array of primitives has no such field.
    boolean ignoreModified = isAssignmentTarget || isImmutable;
    for (Store store : candidateStores(newStoreIndex, modified, ignoreModified)) {
      if (!store.site().equals(singleExecutionSite)
          && mightDenoteReceiverWithin(store.target(), modified, ignoreModified)) {
        return false;
      }
    }
    for (Store store : candidateStores(newPrimitiveArrayStoreIndex, modified, true)) {
      if (!store.site().equals(singleExecutionSite)
          && mightDenoteReceiverWithin(store.target(), modified, true)) {
        return false;
      }
    }
    // Assigning `null` or updating a value does not redirect a field or array access, but it can
    // change what a method call returns.  For example, a pure `pick()` might return
    // `next == null ? SHARED : next`, so after `p.next = null;`, `p.pick()` is `SHARED`.  If
    // `modified` is not reached through a method call, no such store can change it.
    if (receiverChainContainsCall(modified)) {
      for (Store store : otherAssignmentTargets) {
        if (!store.site().equals(singleExecutionSite)
            && mightChangeCallResultWithin(store.target(), modified)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * Returns the type of the given expression, where the type of an instance field is its type as a
   * member of its receiver's type. For example, suppose that a class {@code Box<T>} declares a
   * field {@code T value}. If {@code b} has type {@code Box<String>}, then the result for {@code
   * b.value} is {@code String}. By contrast, if {@code b.value} came from a {@link SideEffectsOnly}
   * annotation, then {@link JavaExpression#getType} returns the field's declared type, {@code T}.
   *
   * <p>A receiver whose type is a type variable has the members of its upper bound. For example,
   * the result for {@code b.value} is also {@code String} if {@code b} has type {@code B}, where
   * {@code B extends Box<String>} or {@code B extends Box<String> & Runnable}. The result can
   * itself be a type variable or a wildcard.
   *
   * @param expr an expression
   * @return the type of {@code expr}, in terms of the type arguments of its receivers
   */
  private TypeMirror instantiatedType(JavaExpression expr) {
    if (expr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      VariableElement field = fieldAccess.getField();
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(field);
      if (declaringClass != null) {
        Types types = checker.getTypeFactory().getProcessingEnv().getTypeUtils();
        DeclaredType receiverType =
            declaredSubtypeOf(instantiatedType(fieldAccess.getReceiver()), declaringClass, types);
        // `asMemberOf` throws an exception if the field is not a member of the type.
        if (receiverType != null) {
          return types.asMemberOf(receiverType, field);
        }
      }
    } else if (expr instanceof ArrayAccess arrayAccess) {
      TypeMirror arrayType = instantiatedType(arrayAccess.getArray());
      if (arrayType.getKind() == TypeKind.ARRAY) {
        return ((ArrayType) arrayType).getComponentType();
      }
    }
    return expr.getType();
  }

  /**
   * Returns the upper bound of the given type if it is a class or interface type that is a subtype
   * of the given class. If the upper bound is an intersection type, returns the first of its
   * components that is such a type. For example, if the upper bound is {@code Box<String> &
   * Runnable} and the class is {@code Box}, then the result is {@code Box<String>}.
   *
   * @param type a type
   * @param classElt a class or interface
   * @param types the type utilities
   * @return the upper bound of {@code type}, or a component of it, that is a subtype of {@code
   *     classElt}, or null if there is none
   */
  private static @Nullable DeclaredType declaredSubtypeOf(
      TypeMirror type, TypeElement classElt, Types types) {
    TypeMirror upperBound = TypesUtils.upperBound(type);
    if (upperBound instanceof IntersectionType intersection) {
      for (TypeMirror component : intersection.getBounds()) {
        DeclaredType result = declaredSubtypeOf(component, classElt, types);
        if (result != null) {
          return result;
        }
      }
      return null;
    }
    if (upperBound.getKind() == TypeKind.DECLARED
        && types.isSubtype(types.erasure(upperBound), types.erasure(classElt.asType()))) {
      return (DeclaredType) upperBound;
    }
    return null;
  }

  /**
   * Stores, indexed so that {@link #candidateStores} can find the ones that might change a chain of
   * field and array accesses without examining every store.
   *
   * @param all all the stores
   * @param byField the stores whose targets are field accesses, indexed by field
   * @param bySlot the stores whose targets are array accesses whose index is an integral literal,
   *     indexed by the value of that literal, in the sense of {@link #integralLiteralValue}
   * @param unknownSlot the stores whose targets are array accesses whose index is not an integral
   *     literal
   * @param arrayElements the stores whose targets are array accesses: the union of the lists in
   *     {@code bySlot} and {@code unknownSlot}
   */
  private record StoreIndex(
      List<Store> all,
      Map<VariableElement, List<Store>> byField,
      Map<Long, List<Store>> bySlot,
      List<Store> unknownSlot,
      List<Store> arrayElements) {

    /**
     * Returns an index of the given stores.
     *
     * @param stores stores
     * @return an index of {@code stores}
     */
    static StoreIndex of(List<Store> stores) {
      Map<VariableElement, List<Store>> byField = new HashMap<>();
      Map<Long, List<Store>> bySlot = new HashMap<>();
      List<Store> unknownSlot = new ArrayList<>(0);
      List<Store> arrayElements = new ArrayList<>(0);
      for (Store store : stores) {
        if (store.target() instanceof FieldAccess fieldAccess) {
          byField.computeIfAbsent(fieldAccess.getField(), k -> new ArrayList<>(1)).add(store);
        } else if (store.target() instanceof ArrayAccess arrayAccess) {
          arrayElements.add(store);
          Long slot = integralLiteralValue(arrayAccess.getIndex());
          if (slot == null) {
            unknownSlot.add(store);
          } else {
            bySlot.computeIfAbsent(slot, k -> new ArrayList<>(1)).add(store);
          }
        }
      }
      return new StoreIndex(stores, byField, bySlot, unknownSlot, arrayElements);
    }
  }

  /**
   * Returns the stores in the given index that might make {@link #mightDenoteReceiverWithin} or
   * {@link #mightChangeCallResultWithin} return true for {@code objectExpr}.
   *
   * <p>Suppose that {@code objectExpr} is a chain of field and array accesses whose innermost
   * receiver is a local variable, {@code this}, or a class name. It contains no method call as a
   * receiver, so only a store to one of its fields or to an array element can change which object
   * it denotes or its value. Moreover, a store to an element whose index is a literal can change an
   * array access within {@code objectExpr} only if that access's index is not a literal with a
   * different value: a store to {@code a[1]} does not change {@code p.items[0]}. (The index of an
   * array access is not a receiver within it; see {@link JavaExpression#containsAsReceiver}.) Using
   * the index to find those stores avoids a quadratic number of checks in a method that has many
   * stores. For any other {@code objectExpr}, this returns all of the stores.
   *
   * <p>If {@code strictlyWithin} is true, then the outermost field or array access of {@code
   * objectExpr} is not used, unless its field or slot also appears farther inside {@code
   * objectExpr}: {@link #mightDenoteReceiverWithin} ignores {@code objectExpr} itself.
   *
   * <p>The result is a view of the lists in {@code index}, not a copy, so a caller that stops at
   * the first matching store does not pay to copy the others.
   *
   * @param index an index of stores
   * @param objectExpr an expression for an object or a value
   * @param strictlyWithin the value that will be passed to {@link #mightDenoteReceiverWithin}
   * @return the stores in {@code index} that might change which object {@code objectExpr} denotes
   *     or its value
   */
  private static Iterable<Store> candidateStores(
      StoreIndex index, JavaExpression objectExpr, boolean strictlyWithin) {
    // The lists of stores to the fields and array elements of the chain, each list once.
    List<List<Store>> buckets = new ArrayList<>(2);
    Set<VariableElement> fields = new HashSet<>(2);
    Set<Long> slots = new HashSet<>(2);
    boolean hasUnknownSlot = false;
    // True if `e` is `objectExpr` itself and `mightDenoteReceiverWithin` will ignore it.
    boolean ignore = strictlyWithin;
    JavaExpression e = objectExpr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess) {
        VariableElement field = fieldAccess.getField();
        if (!ignore && fields.add(field)) {
          List<Store> fieldStores = index.byField().get(field);
          if (fieldStores != null) {
            buckets.add(fieldStores);
          }
        }
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        if (!ignore) {
          Long slot = integralLiteralValue(arrayAccess.getIndex());
          if (slot == null) {
            hasUnknownSlot = true;
          } else {
            slots.add(slot);
          }
        }
        e = arrayAccess.getArray();
      } else {
        break;
      }
      ignore = false;
    }
    if (!(e instanceof LocalVariable || e instanceof ThisReference || e instanceof ClassName)) {
      return index.all();
    }
    if (hasUnknownSlot) {
      // A store to any element might be a store to an element of the chain.
      buckets.add(index.arrayElements());
    } else if (!slots.isEmpty()) {
      buckets.add(index.unknownSlot());
      for (Long slot : slots) {
        List<Store> slotStores = index.bySlot().get(slot);
        if (slotStores != null) {
          buckets.add(slotStores);
        }
      }
    }
    return () -> buckets.stream().flatMap(List::stream).iterator();
  }

  /**
   * Returns true if the given expression is, or is reached through, a method call, in the sense of
   * {@link #receiverOf}.
   *
   * @param expr an expression
   * @return true if {@code expr} or an expression that it is reached through is a method call
   */
  private static boolean receiverChainContainsCall(JavaExpression expr) {
    for (JavaExpression e = expr; e != null; e = receiverOf(e)) {
      if (e instanceof MethodCall) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given type is an array type whose elements are of primitive type, such as
   * {@code int[]}. No element of such an array is an object.
   *
   * @param type a type
   * @return true if {@code type} is an array of primitives
   */
  private static boolean isPrimitiveArray(TypeMirror type) {
    return type.getKind() == TypeKind.ARRAY
        && ((ArrayType) type).getComponentType().getKind().isPrimitive();
  }

  /**
   * Returns true if {@code tree} evaluates to {@code null}, to an object that the code being
   * checked created, or, within a constructor, to the object under construction. That is, {@code
   * tree} is such an expression in the sense of {@link #isFreshOrNull}, or it denotes the object
   * under construction, possibly within parentheses and reference casts, or it is a conditional
   * expression of reference type each of whose branches is such an expression, or it is an
   * assignment expression of reference type whose right-hand side is such an expression. Examples
   * are {@code (b ? this : null)} within a constructor, and {@code (x = new Node())}.
   *
   * @param tree an expression tree
   * @param unqualifiedThisIsOwn true if an unqualified {@code this} in {@code tree} denotes the
   *     {@code this} of the code being checked; see {@link
   *     LocalAssignmentScanner.NonLocalAssignment}
   * @param constructedClass the class of the constructor being checked, or null if the code being
   *     checked is not a constructor
   * @param freshLocals local variables that always hold {@code null} or an object that the code
   *     being checked created
   * @return true if {@code tree} evaluates to {@code null}, to an object that the code being
   *     checked created, or to the object under construction
   */
  private static boolean isFreshOrNullOrUnderConstruction(
      ExpressionTree tree,
      boolean unqualifiedThisIsOwn,
      @Nullable Element constructedClass,
      Set<VariableElement> freshLocals) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (constructedClass != null
        && ((unqualifiedThisIsOwn
                && t instanceof IdentifierTree identifier
                && identifier.getName().contentEquals("this"))
            || isQualifiedThisOf(t, constructedClass))) {
      return true;
    }
    if (t instanceof ConditionalExpressionTree conditional
        && !TreeUtils.typeOf(conditional).getKind().isPrimitive()) {
      return isFreshOrNullOrUnderConstruction(
              conditional.getTrueExpression(), unqualifiedThisIsOwn, constructedClass, freshLocals)
          && isFreshOrNullOrUnderConstruction(
              conditional.getFalseExpression(),
              unqualifiedThisIsOwn,
              constructedClass,
              freshLocals);
    }
    // The value of an assignment expression of primitive type is not an object; boxing it might
    // yield a cached object.
    if (t instanceof AssignmentTree assignment
        && !TreeUtils.typeOf(assignment).getKind().isPrimitive()) {
      return isFreshOrNullOrUnderConstruction(
          assignment.getExpression(), unqualifiedThisIsOwn, constructedClass, freshLocals);
    }
    return isFreshOrNull(t, freshLocals);
  }

  /**
   * Returns true if the given expression is {@code C.this}, possibly within parentheses and
   * reference casts, where {@code C} is the given class. Within a constructor of {@code C}, such an
   * expression denotes the object under construction, even within a class that is declared in the
   * constructor. {@code Outer.this}, within a constructor of a class nested in {@code Outer},
   * denotes an object that existed before the call.
   *
   * @param tree an expression tree
   * @param classElt a class
   * @return true if {@code tree} is {@code C.this}, where {@code C} is {@code classElt}
   */
  private static boolean isQualifiedThisOf(ExpressionTree tree, Element classElt) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    return t instanceof MemberSelectTree memberSelect
        && TreeUtils.isExplicitThisDereference(memberSelect)
        && Objects.equals(classElt, TypesUtils.getTypeElement(TreeUtils.typeOf(memberSelect)));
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
   * access of the same field, or any array access whose element might be the same slot, within
   * {@code objectExpr}, unless the receivers or arrays have types that no object can have both of,
   * such as {@code String[]} and {@code Node[]}, or unless the receivers are the object that the
   * constructor being checked creates and a formal parameter of that constructor that it does not
   * reassign. Likewise, {@code target} is not an array access whose index is a literal that differs
   * from the index of an array access within {@code objectExpr}, as {@code a[0]} differs from
   * {@code a[1]}. The exception is a {@code target} that is part of an object that the code being
   * checked created, in the sense of {@link #isUnreachableFrom}: that object is not reached through
   * {@code objectExpr} on entry.
   *
   * <p>If {@code objectExpr} is or contains a method call as a receiver, any {@code target} might
   * change which object it denotes, because the method might read the state that {@code target}
   * denotes. This is so even if the method is pure: a pure method returns the same value only when
   * the state that it reads is unchanged. The exception is a method that returns a chain of fields
   * and array elements of its receiver, in the sense of {@link #fieldsReturnedByCall}: then the
   * method call is treated like that chain. For example, if a final method {@code self()} returns
   * {@code this}, then {@code p.next.self()} is treated as {@code p.next}, including when {@code
   * strictlyWithin} is true.
   *
   * <p>A {@code target} that is part of an object that the code being checked created might still
   * change the result of a method call that might be passed that object, in the sense of {@link
   * #mightPassFreshObject}, as in {@code p.pick(fresh)}.
   *
   * @param target an expression that the code being checked assigns to
   * @param objectExpr an expression for an object
   * @param strictlyWithin true if {@code objectExpr} itself is not considered, only the receivers
   *     within it
   * @return true if {@code target} might be {@code objectExpr} or a receiver within it
   */
  private boolean mightDenoteReceiverWithin(
      JavaExpression target, JavaExpression objectExpr, boolean strictlyWithin) {
    // `objectExpr`, with each call that returns a chain of fields replaced by that chain, which
    // denotes the same object.  A call within `objectExpr` is replaced too:  if a final `node()`
    // returns a static field, then `p.holder.node().next` does not depend on `p.holder`.
    JavaExpression resolved = withCallsResolved(objectExpr);
    if (resolved.containsAsReceiver(checker.getTypeFactory(), target)
        && !(strictlyWithin && resolved.syntacticEquals(target))
        // `ThisReference.syntacticEquals` ignores types, so `Outer.this.next` is syntactically
        // equal to `this.next`.  If the two `this` cannot be the same object, the field-by-field
        // comparison below decides.
        && !haveIncompatibleThisRoots(resolved, target)) {
      return true;
    }
    // A field or element of an object that the code being checked created is not reached through
    // `objectExpr` on entry, so assigning to it does not redirect a field or array access within
    // `objectExpr`.  But a method call might read it.
    boolean isFreshTarget = isUnreachableFrom(target, objectExpr);
    // True while `e` is `resolved` itself, rather than a receiver within it.
    boolean atObjectExpr = true;
    for (JavaExpression e = resolved; e != null; e = receiverOf(e), atObjectExpr = false) {
      // A loop, because a method that returns `this` yields its receiver, which might be a call.
      while (e instanceof MethodCall methodCall) {
        JavaExpression fields = fieldsReturnedByCall(methodCall);
        if (fields == null) {
          // The result of a method call depends on state that the method reads, which need not be
          // its receiver or arguments.  For example, a pure `getNext()` might return `this.next`,
          // so after `p.next = q;`, `p.getNext()` is `q`.  Any store might change that state.  This
          // holds even when `strictlyWithin` is true: a new object that is assigned to a field
          // that the method reads might lead the method to an object that existed before the call.
          // A store to an object that the code being checked created can change that state only
          // if the method can reach the object:  through an argument, or through state into which
          // the code being checked stored the object.  That store is itself a target.
          if (!isFreshTarget || mightPassFreshObject(methodCall)) {
            return true;
          }
          // Go on to the receiver of the call.
          break;
        }
        // The call denotes the same object as `fields`, in every state.
        e = fields;
      }
      if (isFreshTarget || (strictlyWithin && atObjectExpr)) {
        continue;
      }
      if (e instanceof FieldAccess fieldAccess && target instanceof FieldAccess targetAccess) {
        if (fieldAccess.getField().equals(targetAccess.getField())
            && (fieldAccess.isStatic()
                || targetAccess.isStatic()
                || mightBeSameReceiver(fieldAccess.getReceiver(), targetAccess.getReceiver()))) {
          return true;
        }
      } else if (e instanceof ArrayAccess arrayAccess
          && target instanceof ArrayAccess targetAccess
          && mightBeSameArraySlot(arrayAccess, targetAccess)
          && mightBeSameObject(
              arrayAccess.getArray().getType(), targetAccess.getArray().getType())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the given expression, with each method call that {@link #fieldsReturnedByCall} handles
   * replaced by the chain of fields or the literal that it returns. The result denotes the same
   * object or value as {@code expr} in every state. This replaces the calls along the chain of
   * receivers and arrays of {@code expr}, up to the first call that {@link #fieldsReturnedByCall}
   * does not handle.
   *
   * <p>For example, if a final method {@code node()} returns the static field {@code SHARED}, then
   * {@code p.holder.node().next} becomes {@code C.SHARED.next}, which does not depend on {@code
   * p.holder}. If {@code node()} returns {@code this.node}, then it becomes {@code
   * p.holder.node.next}, which does.
   *
   * @param expr an expression
   * @return {@code expr}, with the calls that return a chain of fields or a literal replaced
   */
  @SuppressWarnings("interning:not.interned") // tests whether a recursive call changed its input
  private JavaExpression withCallsResolved(JavaExpression expr) {
    if (expr instanceof MethodCall methodCall) {
      JavaExpression fields = fieldsReturnedByCall(methodCall);
      // The receiver within `fields` might itself be a call.
      return fields == null ? expr : withCallsResolved(fields);
    } else if (expr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      JavaExpression receiver = fieldAccess.getReceiver();
      JavaExpression resolvedReceiver = withCallsResolved(receiver);
      return resolvedReceiver == receiver
          ? expr
          : new FieldAccess(resolvedReceiver, fieldAccess.getType(), fieldAccess.getField());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      JavaExpression array = arrayAccess.getArray();
      JavaExpression resolvedArray = withCallsResolved(array);
      return resolvedArray == array
          ? expr
          : new ArrayAccess(arrayAccess.getType(), resolvedArray, arrayAccess.getIndex());
    } else {
      return expr;
    }
  }

  /**
   * Returns true if {@code target}, which the code being checked assigns to, might change the
   * result of a method call within {@code objectExpr}: that is, if {@code objectExpr} is or
   * contains as a receiver a method call that {@link #fieldsReturnedByCall} does not handle, and
   * {@code target} is not part of an object that the code being checked created, in the sense of
   * {@link #isUnreachableFrom}.
   *
   * <p>This is used for an assignment of {@code null} and for an update of a value, which do not
   * redirect a field or array access but can change what a method returns. A method call that
   * {@link #fieldsReturnedByCall} handles is a chain of field and array accesses, which such an
   * assignment does not redirect.
   *
   * <p>A {@code target} that is part of an object that the code being checked created changes the
   * result of a method call only if the call might be passed that object, in the sense of {@link
   * #mightPassFreshObject}, as in {@code p.pick(fresh)}.
   *
   * @param target an expression that the code being checked assigns to
   * @param objectExpr an expression for an object
   * @return true if {@code target} might change the result of a method call within {@code
   *     objectExpr}
   */
  private boolean mightChangeCallResultWithin(JavaExpression target, JavaExpression objectExpr) {
    boolean isFreshTarget = isUnreachableFrom(target, objectExpr);
    for (JavaExpression e = objectExpr; e != null; e = receiverOf(e)) {
      while (e instanceof MethodCall methodCall) {
        JavaExpression fields = fieldsReturnedByCall(methodCall);
        if (fields == null) {
          if (!isFreshTarget || mightPassFreshObject(methodCall)) {
            return true;
          }
          // Go on to the receiver of the call.
          break;
        }
        e = fields;
      }
    }
    return false;
  }

  /**
   * Returns true if {@code target}, which the code being checked assigns to, is part of an object
   * that the code being checked created and that is not reached through {@code objectExpr} on
   * entry. That is, either:
   *
   * <ul>
   *   <li>{@code target} is {@linkplain #isPartOfFreshlyAllocated part of an object that the code
   *       being checked created}, or
   *   <li>the code being checked is a constructor whose object under construction does not escape
   *       (see {@link #isConstructorOfUnescapedObject}), {@code target} is a field of that object,
   *       as in {@code this.marker}, and {@code objectExpr} contains no {@code this}.
   * </ul>
   *
   * A method call within {@code objectExpr} might still read {@code target} if the call might be
   * passed the object; see {@link #mightPassFreshObject}.
   *
   * @param target an expression that the code being checked assigns to
   * @param objectExpr an expression for an object or a value
   * @return true if {@code target} is part of an object that the code being checked created and
   *     that {@code objectExpr} does not reach on entry
   */
  private boolean isUnreachableFrom(JavaExpression target, JavaExpression objectExpr) {
    if (isPartOfFreshlyAllocated(target)) {
      return true;
    }
    if (!isConstructorOfUnescapedObject
        || !(target instanceof FieldAccess fieldAccess)
        || fieldAccess.isStatic()
        || !(fieldAccess.getReceiver() instanceof ThisReference thisReference)
        || objectExpr.containsOfClass(ThisReference.class)) {
      return false;
    }
    // `thisReference` denotes the object under construction, rather than an enclosing instance.
    Types types = checker.getTypeUtils();
    TypeMirror receiverType = thisReference.getType();
    return types.isSubtype(types.erasure(thisType), types.erasure(receiverType))
        && !isPossiblyEnclosingInstance(receiverType, thisType);
  }

  /**
   * Returns true if an argument of the given method call might evaluate to an object that the code
   * being checked created, such as one that a {@linkplain #freshLocals fresh local variable} holds,
   * or to a primitive value that depends on the state of such an object, as {@code scratch.read()}
   * does. The method might read the state of that object, or its result might depend on the value.
   *
   * <p>This returns false only if every local variable within the arguments is a formal parameter
   * that the code being checked does not reassign or is a variable of primitive type in {@link
   * #localsIndependentOfNewObjects}, and every expression within the arguments that {@link
   * JavaExpression} does not represent is of primitive type and satisfies {@link
   * #isIndependentOfNewObjects}, as {@code flag ? 0 : 1} does. Any other local variable, such as
   * {@code alias} after {@code Node alias = fresh;}, might hold an object that the code being
   * checked created; so might an unrepresented expression of reference type, such as the cast
   * {@code (Node) fresh}. A formal parameter that is not reassigned holds an object that existed
   * before the call. A field or an array element holds an object that the code being checked
   * created only if the code stores the object there, and that store is itself an assignment
   * target.
   *
   * @param call a method call
   * @return true if an argument of {@code call} might be, or might depend on the state of, an
   *     object that the code being checked created
   */
  private boolean mightPassFreshObject(MethodCall call) {
    boolean[] result = {false};
    JavaExpressionScanner<Void> scanner =
        new JavaExpressionScanner<Void>() {
          @Override
          protected Void visitLocalVariable(LocalVariable localVarExpr, Void unused) {
            VariableElement element = localVarExpr.getElement();
            boolean isUnchangedParameter =
                element.getKind() == ElementKind.PARAMETER
                    && ElementUtils.isEffectivelyFinal(element);
            // A primitive value is not a reference to any object, but it might have been read from
            // an object that the code being checked created.
            boolean isIndependentPrimitive =
                element.asType().getKind().isPrimitive()
                    && localsIndependentOfNewObjects.contains(element);
            if (!isUnchangedParameter && !isIndependentPrimitive) {
              result[0] = true;
            }
            return null;
          }

          @Override
          protected Void visitUnknown(Unknown unknownExpr, Void unused) {
            boolean isIndependentPrimitive =
                unknownExpr.getType().getKind().isPrimitive()
                    && unknownExpr.getTree() instanceof ExpressionTree tree
                    && isIndependentOfNewObjects(tree, localsIndependentOfNewObjects, thisIsNew);
            if (!isIndependentPrimitive) {
              result[0] = true;
            }
            return null;
          }
        };
    for (JavaExpression argument : call.getArguments()) {
      scanner.scan(argument, null);
    }
    return result[0];
  }

  /**
   * Returns true if the value of the given expression surely does not depend on the state of an
   * object that the code being checked created, unless the code stores that object, or a value read
   * from it, somewhere other than in a local variable. (Such a store is itself an assignment
   * target, which is checked separately.)
   *
   * <p>This returns false if the expression creates an object, or if it mentions a local variable
   * that is not in {@code independentLocals} or a formal parameter that the code being checked
   * reassigns. If {@code thisIsNew} is true, this also returns false if the expression mentions
   * {@code this}, explicitly or implicitly.
   *
   * @param tree an expression tree
   * @param independentLocals local variables whose values do not depend on the state of an object
   *     that the code being checked created
   * @param thisIsNew true if the code being checked is a constructor, so {@code this} is an object
   *     that did not exist before the call
   * @return true if the value of {@code tree} does not depend on the state of a new object
   */
  private static boolean isIndependentOfNewObjects(
      ExpressionTree tree, Set<VariableElement> independentLocals, boolean thisIsNew) {
    boolean[] result = {true};
    TreeScanner<Void, Void> scanner =
        new TreeScanner<>() {
          @Override
          public Void visitIdentifier(IdentifierTree node, Void unused) {
            Name name = node.getName();
            if (name.contentEquals("this") || name.contentEquals("super")) {
              if (thisIsNew) {
                result[0] = false;
              }
              return null;
            }
            Element element = TreeUtils.elementFromUse(node);
            switch (element.getKind()) {
              case LOCAL_VARIABLE, RESOURCE_VARIABLE, EXCEPTION_PARAMETER, BINDING_VARIABLE -> {
                if (!independentLocals.contains(element)) {
                  result[0] = false;
                }
              }
              case PARAMETER -> {
                if (!ElementUtils.isEffectivelyFinal(element)) {
                  result[0] = false;
                }
              }
              case FIELD, METHOD -> {
                // The implicit receiver might be `this`.
                if (thisIsNew && !ElementUtils.isStatic(element)) {
                  result[0] = false;
                }
              }
              default -> {}
            }
            return null;
          }

          @Override
          public Void visitMemberSelect(MemberSelectTree node, Void unused) {
            if (thisIsNew
                && (node.getIdentifier().contentEquals("this")
                    || node.getIdentifier().contentEquals("super"))) {
              result[0] = false;
            }
            return super.visitMemberSelect(node, unused);
          }

          @Override
          public Void visitNewClass(NewClassTree node, Void unused) {
            result[0] = false;
            return null;
          }

          @Override
          public Void visitNewArray(NewArrayTree node, Void unused) {
            result[0] = false;
            return null;
          }

          @Override
          public Void visitLambdaExpression(LambdaExpressionTree node, Void unused) {
            result[0] = false;
            return null;
          }

          @Override
          public Void visitMemberReference(MemberReferenceTree node, Void unused) {
            result[0] = false;
            return null;
          }
        };
    scanner.scan(tree, null);
    return result[0];
  }

  /**
   * If the given method call always returns the value of a chain of fields and array elements of
   * its receiver, returns that chain, written in terms of the call's receiver. If it always returns
   * the same literal, returns that literal. Otherwise returns null.
   *
   * <p>The method must take no arguments, the call must not dispatch to an overriding method (the
   * method is static, private, or final, its class is final, the receiver's type is a final class
   * or has one as its upper bound, or the receiver is {@code super}), its source code must be
   * available, and its body must consist of a single statement {@code return e;}, where {@code e}
   * is a literal, {@code this}, {@code C.this} for the method's class {@code C}, a field, a field
   * access whose receiver is such an expression, or an access of an element of such an expression
   * whose index is a literal, as {@code slots[0]} is. For example, if a final method {@code
   * getNode()} has the body {@code return node;}, then this method returns {@code p.node} for
   * {@code p.getNode()}. A store that does not change {@code p.node}, such as {@code
   * p.getNode().value = 1}, does not change what {@code p.getNode()} returns.
   *
   * <p>If the receiver's type is a final class or has one as its upper bound, the body that is
   * examined is that of the method that the class declares or inherits, which might override the
   * call's method.
   *
   * @param call a method call
   * @return the chain of field and array accesses or the literal that {@code call} returns, or null
   *     if it is not known
   */
  private @Nullable JavaExpression fieldsReturnedByCall(MethodCall call) {
    if (!call.getArguments().isEmpty()) {
      return null;
    }
    ExecutableElement method = call.getElement();
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
    if (declaringClass == null) {
      return null;
    }
    Set<Modifier> modifiers = method.getModifiers();
    boolean isOverridable =
        !modifiers.contains(Modifier.STATIC)
            && !modifiers.contains(Modifier.PRIVATE)
            && !modifiers.contains(Modifier.FINAL)
            && !declaringClass.getModifiers().contains(Modifier.FINAL)
            && !(call.getReceiver() instanceof SuperReference);
    if (isOverridable) {
      // If the receiver's class is final, then the call runs the implementation of the method in
      // that class:  either an overriding method or the inherited one.  The call's method element
      // need not be that implementation; for example, viewpoint adaptation keeps the method of the
      // callee's annotation even when the receiver's type is a final subclass that overrides it.
      // For an unqualified call of an inherited method, `receiverType` is the class of `this`
      // rather than the class that declares the method.
      TypeMirror receiverType = receiverType(call.getReceiver());
      if (!isFinalClassType(receiverType)) {
        return null;
      }
      ExecutableElement implementation = implementationIn(method, finalClassOf(receiverType));
      if (implementation == null) {
        return null;
      }
      method = implementation;
      declaringClass = ElementUtils.enclosingTypeElement(method);
      if (declaringClass == null) {
        return null;
      }
    }
    Tree declaration = checker.getTypeFactory().declarationFromElement(method);
    if (!(declaration instanceof MethodTree methodTree)) {
      return null;
    }
    BlockTree body = methodTree.getBody();
    if (body == null) {
      return null;
    }
    List<? extends StatementTree> statements = body.getStatements();
    if (statements.size() != 1 || !(statements.get(0) instanceof ReturnTree returnTree)) {
      return null;
    }
    ExpressionTree returned = returnTree.getExpression();
    if (returned == null) {
      return null;
    }
    if (TreeUtils.withoutParens(returned) instanceof LiteralTree literal) {
      // The method returns the same value in every state.
      return literalExpression(literal);
    }
    JavaExpression chain = fieldChain(returned, call.getReceiver(), declaringClass, methodTree);
    return chain == null
        ? null
        : canonicalize(chain, thisType, checker.getTypeFactory(), representatives);
  }

  /**
   * Returns the implementation of the given instance method that a call on an object of the given
   * class runs: the method that the class declares or inherits, from a superclass or as a default
   * method of an interface, and that overrides or is {@code method}.
   *
   * @param method an instance method
   * @param classElt a class, or null
   * @return the implementation of {@code method} in {@code classElt}, or null if it is not known
   */
  private @Nullable ExecutableElement implementationIn(
      ExecutableElement method, @Nullable TypeElement classElt) {
    if (classElt == null) {
      return null;
    }
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(
            InternalUtils.getJavacContext(checker.getProcessingEnvironment()));
    Symbol.MethodSymbol methodSym = (Symbol.MethodSymbol) method;
    Symbol.ClassSymbol classSym = (Symbol.ClassSymbol) classElt;
    // This finds a method that `classElt` or one of its superclasses declares, which overrides any
    // default method that `classElt` inherits from an interface.
    Symbol.MethodSymbol implementation = methodSym.implementation(classSym, javacTypes, true);
    if (implementation != null) {
      return implementation;
    }
    // No class implements the method, so a call runs the default method that `classElt` inherits
    // from an interface, if there is exactly one most specific such method.
    com.sun.tools.javac.util.List<Symbol.MethodSymbol> candidates =
        javacTypes.interfaceCandidates(classSym.type, methodSym);
    if (candidates.size() == 1 && candidates.head.isDefault()) {
      return candidates.head;
    }
    return null;
  }

  /**
   * Returns the value of the given literal as a {@link JavaExpression}. Unlike {@link
   * JavaExpression#fromTree}, this does not require the literal to have been attributed: the body
   * of a method in a class that javac has not yet attributed has no types.
   *
   * @param literal a literal
   * @return the value of {@code literal}, or null if its type is not known
   */
  private @Nullable JavaExpression literalExpression(LiteralTree literal) {
    Types types = checker.getTypeUtils();
    TypeMirror type =
        switch (literal.getKind()) {
          case INT_LITERAL -> types.getPrimitiveType(TypeKind.INT);
          case LONG_LITERAL -> types.getPrimitiveType(TypeKind.LONG);
          case FLOAT_LITERAL -> types.getPrimitiveType(TypeKind.FLOAT);
          case DOUBLE_LITERAL -> types.getPrimitiveType(TypeKind.DOUBLE);
          case BOOLEAN_LITERAL -> types.getPrimitiveType(TypeKind.BOOLEAN);
          case CHAR_LITERAL -> types.getPrimitiveType(TypeKind.CHAR);
          case STRING_LITERAL ->
              TypesUtils.typeFromClass(String.class, types, checker.getElementUtils());
          case NULL_LITERAL -> types.getNullType();
          default -> null;
        };
    return type == null ? null : new ValueLiteral(type, literal.getValue());
  }

  /**
   * Returns true if every object of the given type is an instance of one final class, in the sense
   * of {@link #finalClassOf}, so no object of that type is an instance of a subclass.
   *
   * @param type a type
   * @return true if every object of type {@code type} is an instance of one final class
   */
  private static boolean isFinalClassType(TypeMirror type) {
    return finalClassOf(type) != null;
  }

  /**
   * Returns the final class of which every object of the given type is an instance: the class of the
   * type, or of its upper bound if it is a type variable or a wildcard. If the upper bound is an
   * intersection type, returns the class of its component that is a final class. For example, if the
   * upper bound is {@code String & Comparable<String>}, then the result is {@code String}.
   *
   * @param type a type
   * @return the final class of which every object of type {@code type} is an instance, or null if
   *     there is none
   */
  private static @Nullable TypeElement finalClassOf(TypeMirror type) {
    TypeMirror upperBound = TypesUtils.upperBound(type);
    if (upperBound instanceof IntersectionType intersection) {
      for (TypeMirror component : intersection.getBounds()) {
        TypeElement result = finalClassOf(component);
        if (result != null) {
          return result;
        }
      }
      return null;
    }
    if (upperBound.getKind() != TypeKind.DECLARED) {
      return null;
    }
    TypeElement typeElt = TypesUtils.getTypeElement(upperBound);
    return typeElt != null && typeElt.getModifiers().contains(Modifier.FINAL) ? typeElt : null;
  }

  /**
   * Returns the given expression from the body of a method, written in terms of the receiver of a
   * call to the method, if the expression is {@code this}, {@code C.this} where {@code C} is the
   * class that declares the method, a field (including an enum constant or the {@code length} of an
   * array), a field access whose receiver is such an expression, or an access of an element of such
   * an expression whose index is an integral or character literal, as {@code slots[0]} is.
   * Otherwise returns null.
   *
   * <p>This does not require the method's class to have been attributed. The field of an
   * unattributed field access is looked up in the class of its receiver, or in the class or type
   * parameter that its qualifier names, as in {@code C.f}. An unattributed simple name can also
   * denote a statically imported field.
   *
   * @param tree an expression in the body of a method
   * @param receiver the receiver of a call to the method
   * @param declaringClass the class that declares the method
   * @param method the declaration of the method
   * @return {@code tree}, with {@code this} replaced by {@code receiver}, or null
   */
  private @Nullable JavaExpression fieldChain(
      ExpressionTree tree, JavaExpression receiver, TypeElement declaringClass, MethodTree method) {
    ExpressionTree t = TreeUtils.withoutParens(tree);
    if (t instanceof ArrayAccessTree arrayAccessTree) {
      // A store that changes the element is an array-element store, which might change which
      // object or value the result denotes; see `mightDenoteReceiverWithin`.
      if (!(TreeUtils.withoutParens(arrayAccessTree.getIndex()) instanceof LiteralTree literal)) {
        return null;
      }
      JavaExpression index = literalExpression(literal);
      if (index == null || integralLiteralValue(index) == null) {
        return null;
      }
      JavaExpression array =
          fieldChain(arrayAccessTree.getExpression(), receiver, declaringClass, method);
      if (array == null || array.getType().getKind() != TypeKind.ARRAY) {
        return null;
      }
      return new ArrayAccess(((ArrayType) array.getType()).getComponentType(), array, index);
    }
    JavaExpression fieldReceiver;
    VariableElement field;
    if (t instanceof IdentifierTree identifier) {
      Name name = identifier.getName();
      if (name.contentEquals("this") || name.contentEquals("super")) {
        // A field access through `super`, as in `super.next`, is a field of `this`.
        return receiver;
      }
      Element element = TreeUtils.elementFromTree(identifier);
      if (element == null && !isParameterName(name, method)) {
        // The method's class has not been attributed.
        element = unattributedField(name, declaringClass);
        if (element == null) {
          element = staticallyImportedField(name, declaringClass);
        }
      }
      if (!(element instanceof VariableElement variable) || !variable.getKind().isField()) {
        return null;
      }
      field = variable;
      if (ElementUtils.isStatic(field)) {
        fieldReceiver = null;
      } else if (LocalAssignmentScanner.isMemberField(field, declaringClass)) {
        // The implicit receiver of the field is `this`, not the `this` of an enclosing class.
        fieldReceiver = receiver;
      } else {
        return null;
      }
    } else if (t instanceof MemberSelectTree memberSelect) {
      if (TreeUtils.isExplicitThisDereference(memberSelect)) {
        // `C.this`, where `C` is the class that declares the method, is the method's receiver.
        // `Outer.this`, for a class `Outer` that encloses `C`, is a different object.
        return isThisOf(memberSelect, declaringClass) ? receiver : null;
      }
      if (TreeUtils.isClassLiteral(memberSelect)) {
        // A class literal such as `C.class` has a symbol of kind FIELD, but it is not a field.
        return null;
      }
      ExpressionTree qualifier = TreeUtils.withoutParens(memberSelect.getExpression());
      // `qualifier`, written in terms of `receiver`, if it has been computed.
      JavaExpression qualifierChain = null;
      // The `ExpressionTree` overload of `elementFromTree` returns null, rather than throwing an
      // exception, if the tree has no symbol because the method's class has not been attributed.
      Element element = TreeUtils.elementFromTree((ExpressionTree) memberSelect);
      if (element == null) {
        // The method's class has not been attributed.  The field is a member of the class of
        // `qualifier`.  For `this.f`, that is the class that declares the method, and `f` denotes
        // the field that `f` would denote if no formal parameter were named `f`.  For `super.f`, it
        // is the superclass of that class, so a field that hides `f` is ignored.
        boolean isSuper =
            qualifier instanceof IdentifierTree id && id.getName().contentEquals("super");
        TypeElement qualifierClass = null;
        if (isThisOf(qualifier, declaringClass)) {
          qualifierClass = declaringClass;
        } else if (isSuper) {
          qualifierClass = ElementUtils.getSuperClass(declaringClass);
        } else {
          qualifierChain = fieldChain(qualifier, receiver, declaringClass, method);
          // Java looks up the field in the type that `qualifier` has within the method's class,
          // not in the type that it has at the call.  For example, if a field has type `T`, then
          // the type argument at the call might be a class that hides a field of the bound of `T`.
          TypeMirror qualifierType =
              qualifierChain == null
                  ? null
                  : declaredTypeOfChain(qualifierChain, receiver, declaringClass);
          if (qualifierChain == null
              && qualifier instanceof IdentifierTree typeName
              && !isParameterName(typeName.getName(), method)) {
            // `qualifier` is not a field, so it might be the name of a class or type parameter, as
            // in `C.f`.
            qualifierType = unattributedType(typeName.getName(), declaringClass, method);
          }
          if (qualifierType != null) {
            // The members of a type variable are those of its bound.
            TypeMirror qualifierBound = TypesUtils.upperBound(qualifierType);
            if (qualifierBound.getKind() == TypeKind.ARRAY
                && memberSelect.getIdentifier().contentEquals("length")) {
              // No class declares the `length` field of an array.  This is the symbol that javac
              // uses for it when it attributes an expression.
              element =
                  Symtab.instance(InternalUtils.getJavacContext(checker.getProcessingEnvironment()))
                      .lengthVar;
            } else {
              element = unattributedFieldOfType(memberSelect.getIdentifier(), qualifierBound);
            }
          }
        }
        if (qualifierClass != null) {
          element = unattributedField(memberSelect.getIdentifier(), qualifierClass);
        }
      }
      if (!(element instanceof VariableElement variable) || !variable.getKind().isField()) {
        return null;
      }
      field = variable;
      if (ElementUtils.isStatic(field)) {
        fieldReceiver = null;
      } else {
        fieldReceiver =
            qualifierChain != null
                ? qualifierChain
                : fieldChain(qualifier, receiver, declaringClass, method);
        if (fieldReceiver == null) {
          return null;
        }
      }
    } else {
      return null;
    }
    if (fieldReceiver == null) {
      // The receiver of a static field is the class that declares it.
      TypeElement fieldClass = ElementUtils.enclosingTypeElement(field);
      if (fieldClass == null) {
        return null;
      }
      fieldReceiver = new ClassName(fieldClass.asType());
    }
    return new FieldAccess(fieldReceiver, typeAsMemberOf(field, fieldReceiver.getType()), field);
  }

  /**
   * Returns the type of the given field when it is accessed through a receiver of the given type.
   * For example, if a class {@code Holder<T>} declares {@code T item}, then the type of {@code
   * item} accessed through a {@code Holder<Node>} is {@code Node}.
   *
   * @param field a field
   * @param type the type of the receiver of an access of {@code field}
   * @return the type of {@code field}, as a member of {@code type}; or the declared type of {@code
   *     field}, if {@code type} is not known to have the field
   */
  private TypeMirror typeAsMemberOf(VariableElement field, TypeMirror type) {
    TypeMirror declaredType = field.asType();
    TypeElement fieldClass = ElementUtils.enclosingTypeElement(field);
    if (fieldClass == null || ElementUtils.isStatic(field)) {
      return declaredType;
    }
    Types types = checker.getTypeUtils();
    // If the upper bound of `type` is an intersection type, this is the component with the field.
    DeclaredType receiverType = declaredSubtypeOf(type, fieldClass, types);
    if (receiverType == null) {
      return declaredType;
    }
    // Capture conversion replaces a wildcard, as in `Holder<? extends Node>`, by a type variable.
    return types.asMemberOf((DeclaredType) types.capture(receiverType), field);
  }

  /**
   * Returns the type that the given result of {@link #fieldChain} has within the class of the
   * method that contains it: the type of the last field, or of an element of it, as a member of the
   * type that its receiver has within that class. For example, if a class {@code Generic<T>}
   * declares {@code T item}, then within a class that extends {@code Generic<Node>}, the type of
   * {@code this.item} is {@code Node}. Unlike {@link JavaExpression#getType}, the result is not
   * adapted to the receiver of the call, so it can be a type variable.
   *
   * @param chain a result of {@link #fieldChain}
   * @param receiver the receiver of the call, which stands for the method's {@code this} within
   *     {@code chain}
   * @param declaringClass the class that declares the method
   * @return the type that {@code chain} has within the method's class, or null if it is not known
   */
  @SuppressWarnings("interning:not.interned") // tests for the object that `fieldChain` was passed
  private @Nullable TypeMirror declaredTypeOfChain(
      JavaExpression chain, JavaExpression receiver, TypeElement declaringClass) {
    if (chain == receiver) {
      return declaringClass.asType();
    } else if (chain instanceof FieldAccess fieldAccess) {
      VariableElement field = fieldAccess.getField();
      if (fieldAccess.isStatic()) {
        return field.asType();
      }
      TypeMirror receiverType =
          declaredTypeOfChain(fieldAccess.getReceiver(), receiver, declaringClass);
      return receiverType == null ? null : typeAsMemberOf(field, receiverType);
    } else if (chain instanceof ArrayAccess arrayAccess) {
      TypeMirror arrayType = declaredTypeOfChain(arrayAccess.getArray(), receiver, declaringClass);
      return arrayType != null && arrayType.getKind() == TypeKind.ARRAY
          ? ((ArrayType) arrayType).getComponentType()
          : null;
    } else {
      return null;
    }
  }

  /**
   * Returns true if the given receivers of two accesses of the same instance field might denote the
   * same object. Returns false if their types have no common instance, in the sense of {@link
   * #mightBeSameObject}, or if one is the object that the constructor being checked creates and the
   * other is a formal parameter of that constructor that it does not reassign: the argument existed
   * before the object did.
   *
   * @param receiver1 the receiver of a field access
   * @param receiver2 the receiver of an access of the same field
   * @return false if {@code receiver1} and {@code receiver2} cannot denote the same object
   */
  private boolean mightBeSameReceiver(JavaExpression receiver1, JavaExpression receiver2) {
    if ((isObjectUnderConstruction(receiver1) && isUnchangedConstructorParameter(receiver2))
        || (isObjectUnderConstruction(receiver2) && isUnchangedConstructorParameter(receiver1))) {
      return false;
    }
    return mightBeSameObject(receiverType(receiver1), receiverType(receiver2));
  }

  /**
   * Returns the type of the given receiver of a field access or method call. This is the receiver's
   * own type, except for a {@code this} that denotes the object of class {@link #thisClass}: then
   * it is that class, even if the {@link ThisReference} has a supertype, as it does for an
   * unqualified use of an inherited field or method.
   *
   * <p>Within the code being checked, a {@link ThisReference} whose type is a supertype of {@link
   * #thisClass} denotes the object that {@link #thisClass} describes, unless the class of an
   * enclosing instance, which {@code Outer.this} denotes, is a subtype of that type too. (The
   * {@code this} of a class declared within the code being checked is not the receiver of an
   * assignment target; see {@link LocalAssignmentScanner#isFieldOfNestedObject}.) For example, in a
   * non-static member class {@code Inner} that extends {@code Base}, the receiver of an unqualified
   * use {@code next} of a field that {@code Base} declares is an {@code Inner}, unless the class
   * that encloses {@code Inner} is a subtype of {@code Base} too.
   *
   * @param receiver the receiver of a field access or method call
   * @return the type of the object that {@code receiver} denotes
   */
  private TypeMirror receiverType(JavaExpression receiver) {
    TypeMirror type = receiver.getType();
    TypeElement classElt = thisClass;
    if (classElt != null && receiver instanceof ThisReference) {
      Types types = checker.getTypeUtils();
      TypeMirror classType = types.erasure(classElt.asType());
      TypeMirror erasedType = types.erasure(type);
      if (types.isSubtype(classType, erasedType)
          && !hasEnclosingInstanceOfSubtype(classElt, erasedType)) {
        return classType;
      }
    }
    return type;
  }

  /**
   * Returns true if an instance of the given class has an enclosing instance, directly or
   * transitively, whose class is a subtype of the given type. The given class might be a member of
   * a local or anonymous class, which has an enclosing instance if the code that declares it does.
   *
   * @param classElt a class
   * @param type an erased type
   * @return true if an enclosing instance of an instance of {@code classElt} might have type {@code
   *     type}
   */
  private boolean hasEnclosingInstanceOfSubtype(TypeElement classElt, TypeMirror type) {
    Types types = checker.getTypeUtils();
    // `enclosing` is a class, or it is a method or variable whose body or initializer declares a
    // local or anonymous class.  Code in a static element has no enclosing instance.
    for (Element enclosing = classElt;
        enclosing != null && !ElementUtils.isStatic(enclosing);
        enclosing = enclosing.getEnclosingElement()) {
      if (enclosing.getEnclosingElement() instanceof TypeElement outerClass
          && types.isSubtype(types.erasure(outerClass.asType()), type)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression is {@code this}, and it denotes the object that the
   * constructor being checked creates. Returns false if the code being checked is not a
   * constructor.
   *
   * <p>If the class has an enclosing instance, then a {@code this} whose type is a supertype of the
   * class might be that enclosing instance, as {@code Outer.this} is if the class extends {@code
   * Outer}. So, for such a class, only a {@code this} whose type, in the sense of {@link
   * #receiverType}, is the class itself is the object under construction: no enclosing instance has
   * exactly that type.
   *
   * @param expr an expression
   * @return true if {@code expr} denotes the object that the constructor being checked creates
   */
  private boolean isObjectUnderConstruction(JavaExpression expr) {
    ExecutableElement constructor = constructorBeingChecked;
    if (constructor == null || !(expr instanceof ThisReference)) {
      return false;
    }
    TypeElement classElt = (TypeElement) constructor.getEnclosingElement();
    NestingKind nesting = classElt.getNestingKind();
    if (!(nesting == NestingKind.TOP_LEVEL || nesting == NestingKind.MEMBER)) {
      return false;
    }
    Types types = checker.getTypeUtils();
    TypeMirror classType = types.erasure(classElt.asType());
    TypeMirror exprType = types.erasure(receiverType(expr));
    if (TypesUtils.hasEnclosingType(classElt.asType())) {
      return types.isSameType(classType, exprType);
    }
    return types.isSubtype(classType, exprType);
  }

  /**
   * Returns true if the given expression is a formal parameter of the constructor being checked,
   * and the constructor does not reassign it.
   *
   * @param expr an expression
   * @return true if {@code expr} is a formal parameter of the constructor being checked, which it
   *     does not reassign
   */
  private boolean isUnchangedConstructorParameter(JavaExpression expr) {
    ExecutableElement constructor = constructorBeingChecked;
    if (constructor == null || !(expr instanceof LocalVariable local)) {
      return false;
    }
    VariableElement element = local.getElement();
    return constructor.getParameters().contains(element)
        && ElementUtils.isEffectivelyFinal(element);
  }

  /**
   * Returns true if an expression of type {@code type1} and an expression of type {@code type2}
   * might denote the same object. Returns false only if no object is an instance of both types,
   * such as {@code String[]} and {@code Node[]}, or two classes neither of which is a subclass of
   * the other.
   *
   * @param type1 a type
   * @param type2 a type
   * @return false if no object is an instance of both types
   */
  private boolean mightBeSameObject(TypeMirror type1, TypeMirror type2) {
    Types types = checker.getTypeUtils();
    TypeMirror erased1 = types.erasure(type1);
    TypeMirror erased2 = types.erasure(type2);
    if (!isClassOrArrayType(erased1) || !isClassOrArrayType(erased2)) {
      // Be conservative about a type that this method does not reason about.
      return true;
    }
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(
            InternalUtils.getJavacContext(checker.getProcessingEnvironment()));
    Type javacErased1 = (Type) erased1;
    Type javacErased2 = (Type) erased2;
    return javacTypes.isCastable(javacErased1, javacErased2)
        || javacTypes.isCastable(javacErased2, javacErased1);
  }

  /**
   * Returns true if the given type is a declared type or an array type.
   *
   * @param type a type
   * @return true if the given type is a declared type or an array type
   */
  private static boolean isClassOrArrayType(TypeMirror type) {
    TypeKind kind = type.getKind();
    return kind == TypeKind.DECLARED || kind == TypeKind.ARRAY;
  }

  /**
   * Returns true if the given expression, from the body of a method of the given class, is {@code
   * this} or {@code C.this}, where {@code C} is that class, possibly within parentheses. Such an
   * expression denotes the receiver of the method. This does not require the expression to have
   * been attributed.
   *
   * <p>{@code Outer.this}, for a class {@code Outer} that encloses the given class, denotes a
   * different object. No class that encloses a class has the same simple name as it (JLS 8.1), so
   * an unattributed simple name that is the given class's simple name denotes the given class.
   *
   * @param tree an expression in the body of a method of {@code classElt}
   * @param classElt a class
   * @return true if {@code tree} is {@code this} or {@code C.this}, where {@code C} is {@code
   *     classElt}
   */
  private static boolean isThisOf(ExpressionTree tree, TypeElement classElt) {
    ExpressionTree t = TreeUtils.withoutParens(tree);
    if (t instanceof IdentifierTree identifier) {
      return identifier.getName().contentEquals("this");
    }
    if (!(t instanceof MemberSelectTree memberSelect)
        || !memberSelect.getIdentifier().contentEquals("this")) {
      return false;
    }
    ExpressionTree qualifier = memberSelect.getExpression();
    Element qualifierElt = TreeUtils.elementFromTree(qualifier);
    if (qualifierElt != null) {
      return qualifierElt.equals(classElt);
    }
    // The method's class has not been attributed.
    return qualifier instanceof IdentifierTree id
        && id.getName().contentEquals(classElt.getSimpleName());
  }

  /**
   * Returns true if a formal parameter of the given method has the given name.
   *
   * @param name a simple name
   * @param method a method declaration
   * @return true if a formal parameter of {@code method} is named {@code name}
   */
  private static boolean isParameterName(Name name, MethodTree method) {
    for (VariableTree parameter : method.getParameters()) {
      if (parameter.getName().contentEquals(name)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the type that the given simple name denotes within the body of the given method of the
   * given class, where no local variable or formal parameter of the method has that name. The type
   * is that of a class or of a type parameter of the method, which shadows a class of the same
   * name. This does not require the body to have been attributed: javac enters the signature of
   * every method before it attributes any method body.
   *
   * <p>This returns null if the name might instead denote a field, which would obscure the type
   * (JLS 6.4.2): a field that the given class or a class that encloses it declares or inherits, or
   * one that a static import declaration imports.
   *
   * @param name a simple name
   * @param classElt the class that declares {@code method}
   * @param method the method whose body contains {@code name}
   * @return the type that {@code name} denotes, or null if it is not known
   */
  private @Nullable TypeMirror unattributedType(
      Name name, TypeElement classElt, MethodTree method) {
    if (mightBeVariableOfEnclosingScope(name, classElt)) {
      return null;
    }
    TreePath classPath = checker.getTreeUtils().getPath(classElt);
    if (classPath == null) {
      return null;
    }
    for (ImportTree importTree : classPath.getCompilationUnit().getImports()) {
      if (importTree.isStatic()
          && importTree.getQualifiedIdentifier() instanceof MemberSelectTree imported
          && (imported.getIdentifier().contentEquals("*")
              || imported.getIdentifier().contentEquals(name))) {
        return null;
      }
    }
    ExecutableElement methodElt = TreeUtils.elementFromDeclaration(method);
    if (methodElt == null) {
      return null;
    }
    for (TypeParameterElement typeParameter : methodElt.getTypeParameters()) {
      if (typeParameter.getSimpleName().contentEquals(name)) {
        return typeParameter.asType();
      }
    }
    // The result of `findClass` is not a TypeElement if the name is ambiguous or is not found.
    return new Resolver(checker.getProcessingEnvironment()).findClass(name.toString(), classPath)
            instanceof TypeElement result
        ? result.asType()
        : null;
  }

  /**
   * Returns the statically imported field that the given simple name denotes within the body of a
   * method of the given class, where no local variable or formal parameter of the method has that
   * name. This does not require the body to have been attributed.
   *
   * <p>This returns null if the name might instead denote a variable of an enclosing scope, which
   * would shadow the imported field, or if the imports make the name ambiguous.
   *
   * @param name a simple name
   * @param classElt the class whose method body contains {@code name}
   * @return the statically imported field that {@code name} denotes, or null if it is not known
   */
  private @Nullable VariableElement staticallyImportedField(Name name, TypeElement classElt) {
    if (mightBeVariableOfEnclosingScope(name, classElt)) {
      return null;
    }
    TreePath classPath = checker.getTreeUtils().getPath(classElt);
    return classPath == null
        ? null
        : new Resolver(checker.getProcessingEnvironment())
            .findFieldInScope(name.toString(), classPath);
  }

  /**
   * Returns true if the given simple name, within the given class, might denote a field that the
   * class or a class that encloses it declares or inherits, or a local variable of a method that
   * encloses the class. This does not consider static imports.
   *
   * @param name a simple name
   * @param classElt a class
   * @return true if {@code name} might denote a variable of {@code classElt} or of a scope that
   *     encloses it
   */
  private boolean mightBeVariableOfEnclosingScope(Name name, TypeElement classElt) {
    Elements elements = checker.getElementUtils();
    Element enclosing = classElt;
    while (enclosing instanceof TypeElement enclosingClass) {
      for (Element member : elements.getAllMembers(enclosingClass)) {
        if (member.getKind().isField() && member.getSimpleName().contentEquals(name)) {
          return true;
        }
      }
      enclosing = enclosing.getEnclosingElement();
    }
    // If the class is within a method, one of the method's local variables might have the name.
    return enclosing == null || enclosing.getKind() != ElementKind.PACKAGE;
  }

  /**
   * Returns the field that the given simple name denotes in a field access {@code e.name}, where
   * the type of {@code e} is the given type, or where {@code e} is the name of that type. This does
   * not require the field access to have been attributed; see {@link #unattributedField}.
   *
   * @param name a simple name
   * @param type a type that is not a type variable or a wildcard
   * @return the field that {@code name} denotes, or null if it is not known
   */
  private static @Nullable VariableElement unattributedFieldOfType(Name name, TypeMirror type) {
    if (type instanceof IntersectionType intersection) {
      // Only the first component can be a class; the others are interfaces.
      List<? extends TypeMirror> components = intersection.getBounds();
      Set<TypeElement> visitedInterfaces = new HashSet<>();
      for (TypeMirror iface : components.subList(1, components.size())) {
        TypeElement ifaceElt = TypesUtils.getTypeElement(iface);
        if (ifaceElt == null || mightDeclareField(name, ifaceElt, visitedInterfaces)) {
          // The name might be ambiguous.
          return null;
        }
      }
      return unattributedFieldOfType(name, components.get(0));
    }
    if (type.getKind() != TypeKind.DECLARED) {
      return null;
    }
    TypeElement classElt = TypesUtils.getTypeElement(type);
    return classElt == null ? null : unattributedField(name, classElt);
  }

  /**
   * Returns the field that the given simple name denotes within the body of a method of the given
   * class, where no local variable or formal parameter has that name; or that it denotes in a field
   * access {@code e.name}, where the type of {@code e} is the given class. This does not require
   * the body to have been attributed: javac enters the fields of every class before it attributes
   * any method body.
   *
   * <p>This returns a field that the class declares or inherits from a superclass. It returns null
   * if the name might denote a field that an interface declares, which might make the name
   * ambiguous, or a field of an enclosing class.
   *
   * @param name a simple name
   * @param classElt the class whose method body contains {@code name}, or the type of the receiver
   *     of a field access of {@code name}
   * @return the field that {@code name} denotes, or null if it is not known
   */
  private static @Nullable VariableElement unattributedField(Name name, TypeElement classElt) {
    // The interfaces that have been searched, so that each is searched only once even if it is
    // reached along several paths.
    Set<TypeElement> visitedInterfaces = new HashSet<>();
    for (TypeElement c = classElt; c != null; c = ElementUtils.getSuperClass(c)) {
      for (Element member : c.getEnclosedElements()) {
        if (member.getKind().isField() && member.getSimpleName().contentEquals(name)) {
          VariableElement field = (VariableElement) member;
          return LocalAssignmentScanner.isMemberField(field, classElt) ? field : null;
        }
      }
      for (TypeMirror iface : c.getInterfaces()) {
        TypeElement ifaceElt = TypesUtils.getTypeElement(iface);
        if (ifaceElt == null || mightDeclareField(name, ifaceElt, visitedInterfaces)) {
          return null;
        }
      }
    }
    return null;
  }

  /**
   * Returns true if the given interface or one of its superinterfaces might declare a field with
   * the given name. Does not search an interface in {@code visited}, which an earlier search found
   * to declare no such field, nor its superinterfaces.
   *
   * @param name a simple name
   * @param iface an interface
   * @param visited the interfaces that have already been searched; this method adds to it
   * @return true if {@code iface} or one of its superinterfaces might declare a field named {@code
   *     name}
   */
  private static boolean mightDeclareField(Name name, TypeElement iface, Set<TypeElement> visited) {
    if (!visited.add(iface)) {
      // A search that found a field, or an unresolved interface, would have returned true.
      return false;
    }
    for (Element member : iface.getEnclosedElements()) {
      if (member.getKind() == ElementKind.FIELD && member.getSimpleName().contentEquals(name)) {
        return true;
      }
    }
    for (TypeMirror superinterface : iface.getInterfaces()) {
      TypeElement superElt = TypesUtils.getTypeElement(superinterface);
      if (superElt == null || mightDeclareField(name, superElt, visited)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the code being checked might change the value of an array index within the
   * given expression. If so, the expression might denote a different array element than it denoted
   * when the method was called. For example, under {@code @SideEffectsOnly({"#1.index",
   * "#1.children[#1.index]"})}, after {@code p.index = 1;}, the expression {@code
   * p.children[p.index]} might denote an element that the annotation does not list.
   *
   * <p>The store at {@code singleExecutionSite} is not considered: it executes only after the
   * indexes of its own target are evaluated.
   *
   * @param expr an expression listed in the {@link SideEffectsOnly} annotation
   * @param singleExecutionSite the store being checked, if it executes at most once per execution
   *     of the code being checked; otherwise null
   * @return true if the code being checked might change the value of an array index within {@code
   *     expr}
   */
  private boolean mightChangeIndexWithin(JavaExpression expr, @Nullable Tree singleExecutionSite) {
    if (!expr.containsOfClass(ArrayAccess.class)) {
      return false;
    }
    // The subexpressions of `expr` that are within an index and whose value a store might change.
    List<JavaExpression> indexParts = new ArrayList<>(1);
    JavaExpressionScanner<Boolean> scanner =
        new JavaExpressionScanner<Boolean>() {
          @Override
          protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Boolean inIndex) {
            if (inIndex) {
              indexParts.add(arrayAccessExpr);
            }
            visit(arrayAccessExpr.getArray(), inIndex);
            visit(arrayAccessExpr.getIndex(), true);
            return null;
          }

          @Override
          protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Boolean inIndex) {
            if (inIndex) {
              indexParts.add(fieldAccessExpr);
            }
            return super.visitFieldAccess(fieldAccessExpr, inIndex);
          }

          @Override
          protected Void visitMethodCall(MethodCall methodCallExpr, Boolean inIndex) {
            JavaExpression returned = fieldsReturnedByCall(methodCallExpr);
            if (returned != null) {
              // The call denotes the same value as `returned`, in every state, so it depends only
              // on what `returned` depends on.  For example, a call that returns a literal or a
              // static field does so whatever its receiver denotes, but a call that returns
              // `this.slot` depends on its receiver.
              visit(returned, inIndex);
              return null;
            }
            if (inIndex) {
              indexParts.add(methodCallExpr);
            }
            return super.visitMethodCall(methodCallExpr, inIndex);
          }
        };
    scanner.scan(expr, false);
    for (JavaExpression indexPart : indexParts) {
      // Assigning `null`, as in `this.marker = null`, or updating a value, as in `this.index++`,
      // can change the value of an index too.
      // A plain field chain, such as `this.index`, is changed only by a store to one of its fields,
      // not by an array-element store; see `candidateStores`.
      for (Iterable<Store> stores :
          List.of(
              candidateStores(nonFreshStoreIndex, indexPart, false),
              candidateStores(newStoreIndex, indexPart, false),
              candidateStores(newPrimitiveArrayStoreIndex, indexPart, false),
              candidateStores(otherStoreIndex, indexPart, false))) {
        for (Store store : stores) {
          if (!store.site().equals(singleExecutionSite)
              && mightDenoteReceiverWithin(store.target(), indexPart, false)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Returns true if {@code access1} and {@code access2} might denote the same array slot.
   *
   * <p>Two array accesses whose indexes are different integral literals, such as {@code a[0]} and
   * {@code b[1]}, denote different slots, even if {@code a} and {@code b} are the same array. A
   * call to a method that always returns the same literal, in the sense of {@link
   * #fieldsReturnedByCall}, is treated as that literal.
   *
   * <p>Two array accesses denote different slots if no array can hold elements of both of their
   * types; see {@link #mightBeElementsOfSameArray}. For example, assigning to {@code a[0][0]}, for
   * {@code int[][] a}, does not change which array {@code a[0]} denotes.
   *
   * @param access1 an array access
   * @param access2 an array access
   * @return true if {@code access1} and {@code access2} might denote the same array slot
   */
  private boolean mightBeSameArraySlot(ArrayAccess access1, ArrayAccess access2) {
    Long index1 = integralLiteralValue(withCallsResolved(access1.getIndex()));
    Long index2 = integralLiteralValue(withCallsResolved(access2.getIndex()));
    if (index1 != null && index2 != null && !index1.equals(index2)) {
      return false;
    }
    return mightBeElementsOfSameArray(access1.getType(), access2.getType());
  }

  /**
   * Returns the value of the given expression, if it is an integral literal or an arithmetic,
   * bitwise, or shift operation on such expressions, such as {@code 1 + 1}. This method does not
   * look up the value of a constant variable.
   *
   * @param expr an expression
   * @return the value of {@code expr} if it is an integral literal or an operation on integral
   *     literals, otherwise null
   */
  private static @Nullable Long integralLiteralValue(JavaExpression expr) {
    if (expr instanceof UnaryOperation || expr instanceof BinaryOperation) {
      Long result =
          expr instanceof UnaryOperation unary
              ? unaryOperationValue(unary)
              : binaryOperationValue((BinaryOperation) expr);
      if (result == null) {
        return null;
      }
      return switch (expr.getType().getKind()) {
        // Arithmetic on `int`s wraps around.
        case INT -> (long) result.intValue();
        case LONG -> result;
        default -> null;
      };
    }
    if (!(expr instanceof ValueLiteral literal)) {
      return null;
    }
    Object value = literal.getValue();
    if (value instanceof Integer
        || value instanceof Long
        || value instanceof Short
        || value instanceof Byte) {
      return ((Number) value).longValue();
    } else if (value instanceof Character c) {
      return (long) c.charValue();
    } else {
      return null;
    }
  }

  /**
   * Returns the value of the given unary operation, if its operand has a value in the sense of
   * {@link #integralLiteralValue}. The result is not wrapped around to fit the operation's type.
   *
   * @param unary a unary operation
   * @return the value of {@code unary}, or null if it is not known
   */
  private static @Nullable Long unaryOperationValue(UnaryOperation unary) {
    Long operand = integralLiteralValue(unary.getOperand());
    if (operand == null) {
      return null;
    }
    return switch (unary.getOperationKind()) {
      case UNARY_PLUS -> operand;
      case UNARY_MINUS -> -operand;
      case BITWISE_COMPLEMENT -> ~operand;
      default -> null;
    };
  }

  /**
   * Returns the value of the given binary operation, if its operands have values in the sense of
   * {@link #integralLiteralValue}. The result is not wrapped around to fit the operation's type.
   *
   * @param binary a binary operation
   * @return the value of {@code binary}, or null if it is not known
   */
  private static @Nullable Long binaryOperationValue(BinaryOperation binary) {
    Long leftValue = integralLiteralValue(binary.getLeft());
    Long rightValue = integralLiteralValue(binary.getRight());
    if (leftValue == null || rightValue == null) {
      return null;
    }
    long left = leftValue;
    long right = rightValue;
    // Shifting an `int` differs from shifting a `long`:  it uses fewer bits of the shift distance,
    // and `>>>` shifts in zeros at a different position.
    boolean isInt = binary.getType().getKind() == TypeKind.INT;
    return switch (binary.getOperationKind()) {
      case PLUS -> left + right;
      case MINUS -> left - right;
      case MULTIPLY -> left * right;
      // Division by zero throws an exception rather than yielding a value.
      case DIVIDE -> right == 0 ? null : Long.valueOf(left / right);
      case REMAINDER -> right == 0 ? null : Long.valueOf(left % right);
      case AND -> left & right;
      case OR -> left | right;
      case XOR -> left ^ right;
      case LEFT_SHIFT -> isInt ? (int) left << right : left << right;
      case RIGHT_SHIFT -> isInt ? (int) left >> right : left >> right;
      case UNSIGNED_RIGHT_SHIFT -> isInt ? (int) left >>> right : left >>> right;
      default -> null;
    };
  }

  /**
   * Returns true if one array might hold both an element of static type {@code type1} and an
   * element of static type {@code type2}. That array's run-time component type is a subtype of both
   * types. Therefore, the result is false if no type is a subtype of both types:
   *
   * <ul>
   *   <li>A primitive type and a different type, such as {@code int} and {@code long}, or {@code
   *       int} and {@code Integer}.
   *   <li>Two classes, neither of which is a subclass of the other, such as {@code Integer} and
   *       {@code String}.
   *   <li>An interface and a final class that does not implement it, such as {@code List} and
   *       {@code String}.
   *   <li>An array type and a class or interface that is not a supertype of every array type, such
   *       as {@code int[]} and {@code Integer}.
   *   <li>Two array types whose component types satisfy this condition, such as {@code Integer[]}
   *       and {@code String[]}.
   * </ul>
   *
   * <p>The result is true for a type variable or any type other than a primitive, array, or
   * declared type. For example, an array of static type {@code T[]} might be an {@code Object[]},
   * if it was created as {@code (T[]) new Object[n]}.
   *
   * @param type1 the type of an array element
   * @param type2 the type of an array element
   * @return true if one array might hold elements of both types
   */
  private boolean mightBeElementsOfSameArray(TypeMirror type1, TypeMirror type2) {
    TypeKind kind1 = type1.getKind();
    TypeKind kind2 = type2.getKind();
    if (kind1.isPrimitive() || kind2.isPrimitive()) {
      return kind1 == kind2;
    }
    if (kind1 == TypeKind.ARRAY && kind2 == TypeKind.ARRAY) {
      return mightBeElementsOfSameArray(
          ((ArrayType) type1).getComponentType(), ((ArrayType) type2).getComponentType());
    }
    boolean isClassOrArray1 = kind1 == TypeKind.ARRAY || kind1 == TypeKind.DECLARED;
    boolean isClassOrArray2 = kind2 == TypeKind.ARRAY || kind2 == TypeKind.DECLARED;
    if (!isClassOrArray1 || !isClassOrArray2) {
      return true;
    }
    Types types = checker.getTypeFactory().getProcessingEnv().getTypeUtils();
    TypeMirror erased1 = types.erasure(type1);
    TypeMirror erased2 = types.erasure(type2);
    if (types.isSubtype(erased1, erased2) || types.isSubtype(erased2, erased1)) {
      return true;
    }
    // Neither type is a subtype of the other.  An array type has no subtype other than array
    // types, and a class has no subtype that is an array type.
    if (kind1 == TypeKind.ARRAY || kind2 == TypeKind.ARRAY) {
      return false;
    }
    TypeElement elt1 = (TypeElement) ((DeclaredType) type1).asElement();
    TypeElement elt2 = (TypeElement) ((DeclaredType) type2).asElement();
    boolean isInterface1 = elt1.getKind().isInterface();
    boolean isInterface2 = elt2.getKind().isInterface();
    if (isInterface1 && isInterface2) {
      return true;
    } else if (isInterface1) {
      return !ElementUtils.isFinal(elt2);
    } else if (isInterface2) {
      return !ElementUtils.isFinal(elt1);
    } else {
      // A class has only one superclass, so no class is a subclass of two unrelated classes.
      return false;
    }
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
   * Returns true if both given expressions are reached, in the sense of {@link #receiverOf},
   * through a {@code this} that is not reached through anything else, and those two {@code this}
   * cannot denote the same object, in the sense of {@link #mightBeSameReceiver}. An example is
   * {@code Outer.this.next} and {@code this.next} within a class {@code Inner} that is not a
   * subclass of {@code Outer}, nor {@code Outer} of it. {@link ThisReference#syntacticEquals} does
   * not distinguish them.
   *
   * @param expr1 an expression
   * @param expr2 an expression
   * @return true if {@code expr1} and {@code expr2} are reached through {@code this} references
   *     that cannot denote the same object
   */
  private boolean haveIncompatibleThisRoots(JavaExpression expr1, JavaExpression expr2) {
    JavaExpression root1 = rootOf(expr1);
    JavaExpression root2 = rootOf(expr2);
    return root1 instanceof ThisReference
        && root2 instanceof ThisReference
        && !mightBeSameReceiver(root1, root2);
  }

  /**
   * Returns the innermost expression that the given expression is reached through, in the sense of
   * {@link #receiverOf}; that is, the last expression in the chain of {@link #receiverOf} that
   * starts at {@code expr}.
   *
   * @param expr an expression
   * @return the innermost expression that {@code expr} is reached through, or {@code expr} itself
   */
  private static JavaExpression rootOf(JavaExpression expr) {
    JavaExpression result = expr;
    for (JavaExpression r = receiverOf(result); r != null; r = receiverOf(result)) {
      result = r;
    }
    return result;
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
            return new MethodCall(
                converted.getType(), representative, receiver, converted.getArguments());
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

  @Override
  public Void visitAssignment(AssignmentTree node, Void aVoid) {
    JavaExpression lhs = expressionFromTree(node.getVariable());
    if (isDisallowedAssignmentTarget(lhs, singleExecutionSite(node))) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitAssignment(node, aVoid);
  }

  @Override
  public Void visitUnary(UnaryTree node, Void aVoid) {
    switch (node.getKind()) {
      case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
        JavaExpression operand = expressionFromTree(node.getExpression());
        if (isDisallowedAssignmentTarget(operand, singleExecutionSite(node))) {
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
    if (isDisallowedAssignmentTarget(lhs, singleExecutionSite(node))) {
      disallowedSideEffects.add(IPair.of(node, lhs));
    }
    return super.visitCompoundAssignment(node, aVoid);
  }

  /**
   * Returns the given store, which is the leaf of the current path, if it executes at most once per
   * execution of the code being checked: that is, if no loop within the code being checked contains
   * it. Otherwise returns null.
   *
   * <p>A store within a loop might execute again after a previous execution changed what its
   * receiver or an index within its target denotes. The exceptions are a store within the
   * expression that an enhanced {@code for} loop iterates over and a store within the initializer
   * of a classic {@code for} loop, each of which is evaluated once per execution of the loop.
   *
   * @param store the store being visited
   * @return {@code store} if it executes at most once, otherwise null
   */
  @SuppressWarnings("interning:not.interned") // compares trees on one path by identity
  private @Nullable Tree singleExecutionSite(Tree store) {
    // The child of `leaf` on the path to `store`.
    Tree child = null;
    for (TreePath path = getCurrentPath();
        path != null;
        child = path.getLeaf(), path = path.getParentPath()) {
      Tree leaf = path.getLeaf();
      switch (leaf.getKind()) {
        case ENHANCED_FOR_LOOP -> {
          if (child != ((EnhancedForLoopTree) leaf).getExpression()) {
            return null;
          }
        }
        case FOR_LOOP -> {
          // The initializer of a classic `for` loop is executed once per execution of the loop.
          if (child == null || !((ForLoopTree) leaf).getInitializer().contains(child)) {
            return null;
          }
        }
        case DO_WHILE_LOOP, WHILE_LOOP -> {
          return null;
        }
        case METHOD, LAMBDA_EXPRESSION -> {
          // The boundary of the code being checked.
          return store;
        }
        default -> {
          if (TreeUtils.isClassTree(leaf)) {
            // The boundary of the code being checked, which is an instance initializer.
            return store;
          }
        }
      }
    }
    return store;
  }

  /**
   * Returns the local variables that always hold {@code null} or an object that the given code
   * created: those that are assigned only {@linkplain #isNewOrNull {@code new} expressions or
   * {@code null}}, and those in {@code nullOnlyLocals}. An example of the latter is {@code copy}
   * after {@code Node empty = null; Node copy = empty;}.
   *
   * <p>A local variable that holds an array is not in the result if the code assigns to an element
   * of the array a non-primitive value that is not {@linkplain #isFreshOrNull fresh or {@code
   * null}}, given the local variables in the result, as in {@code a[0] = p}. A callee that modifies
   * the array might also modify the object that the element holds, which might have existed before
   * the call.
   *
   * <p>Only a {@code new} expression is guaranteed to yield an object that did not exist before the
   * method being checked was called. Any other value might be an object that the caller can also
   * reach; for example, a string literal is interned, so {@code String s = "hello";} does not make
   * {@code s} fresh. (That is of no consequence for a String, which cannot be modified.)
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param nullOnlyLocals the local variables that always hold {@code null}
   * @return the local variables that always hold {@code null} or an object that the code being
   *     checked created
   */
  private static Set<VariableElement> freshLocals(
      LocalAssignmentScanner localAssignments, Set<VariableElement> nullOnlyLocals) {
    Set<VariableElement> result = new HashSet<>(nullOnlyLocals);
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
    // Compute a greatest fixed point.  Removing a local variable from the result can make an array
    // to whose element it is assigned no longer fresh.
    boolean changed = true;
    while (changed) {
      changed =
          result.removeIf(local -> {
            if (nullOnlyLocals.contains(local)) {
              return false;
            }
            for (ExpressionTree value :
                localAssignments.elementAssignedValues.getOrDefault(
                    local, Collections.emptyList())) {
              if (!isFreshOrNull(value, result)) {
                return true;
              }
            }
            return false;
          });
    }
    return result;
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the
   * expression itself creates. That is, the expression is a {@code new} expression or the {@code
   * null} literal, possibly within parentheses and reference casts, or it is a conditional
   * expression each of whose branches is such an expression, or it is an assignment expression
   * whose right-hand side is such an expression. Examples are {@code (b ? new Node() : null)} and
   * {@code (x = new Node())}.
   *
   * <p>This method does not look through a cast that involves a primitive type. For example, {@code
   * (int) new Integer(5)} unboxes the new object, and boxing the result might yield a cached {@code
   * Integer} that existed before the call. Likewise, this method does not look through a
   * conditional or assignment expression of primitive type.
   *
   * <p>This method returns false for an assignment expression whose value {@linkplain
   * #hasReferenceArrayBranch might be an array of references}, such as {@code (x = new Node[1])} or
   * {@code (x = b ? new Node[1] : null)}. The variable {@code x} is another name for the array, and
   * {@link #freshLocals(LocalAssignmentScanner, Set)} does not account for an assignment to an
   * element of the array through another name.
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
        // A conditional expression of primitive type, such as `b ? new Integer(1) : new Long(2)`,
        // unboxes its operands; boxing its result might yield a cached object.
        yield !TreeUtils.typeOf(conditional).getKind().isPrimitive()
            && isFreshOrNull(conditional.getTrueExpression(), freshLocals)
            && isFreshOrNull(conditional.getFalseExpression(), freshLocals);
      }
      case ASSIGNMENT -> {
        ExpressionTree value = ((AssignmentTree) t).getExpression();
        // As for a conditional expression, boxing the result of an assignment expression of
        // primitive type might yield a cached object.
        yield !TreeUtils.typeOf(t).getKind().isPrimitive()
            && !hasReferenceArrayBranch(value)
            && isFreshOrNull(value, freshLocals);
      }
      default -> false;
    };
  }

  /**
   * Returns true if the static type of the given expression, ignoring parentheses and reference
   * casts, is an array of references. For a conditional expression, returns true if this is true of
   * either branch, and for an assignment expression, returns true if this is true of its right-hand
   * side. The type of a conditional or assignment expression itself might be less specific: the
   * type of {@code (b ? (Object) new Node[1] : null)} is {@code Object}.
   *
   * @param tree an expression tree
   * @return true if the given expression, or a branch of it, has a type that is an array of
   *     references
   */
  private static boolean hasReferenceArrayBranch(ExpressionTree tree) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (t instanceof ConditionalExpressionTree conditional) {
      return hasReferenceArrayBranch(conditional.getTrueExpression())
          || hasReferenceArrayBranch(conditional.getFalseExpression());
    }
    if (t instanceof AssignmentTree assignment) {
      return hasReferenceArrayBranch(assignment.getExpression());
    }
    TypeMirror type = TreeUtils.typeOf(t);
    return type.getKind() == TypeKind.ARRAY && !isPrimitiveArray(type);
  }

  /**
   * Returns true if the given expression always evaluates to {@code null}: it is the {@code null}
   * literal or one of the given local variables, possibly within parentheses and reference casts,
   * or it is a conditional expression each of whose branches is such an expression, or an
   * assignment expression whose right-hand side is such an expression, as {@code (nil = null)} is.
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
      case ASSIGNMENT -> isNullOnly(((AssignmentTree) t).getExpression(), nullOnlyLocals);
      default -> false;
    };
  }

  /**
   * Returns the local variables that always hold {@code null}: those that are assigned only values
   * that are {@linkplain #isNullOnly always {@code null}}, given that the other local variables in
   * the result always hold {@code null}. For example, after {@code Node x = null; Node y = x;},
   * both {@code x} and {@code y} are in the result.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @return the local variables that always hold {@code null}
   */
  private static Set<VariableElement> nullOnlyLocals(LocalAssignmentScanner localAssignments) {
    return localsAssignedOnly(localAssignments, DisallowedSideEffects::isNullOnly);
  }

  /**
   * Returns true if the given expression always evaluates to {@code null} or to an array of
   * primitives, such as {@code int[]}, that the expression itself creates or that is held by one of
   * the given local variables. That is, the expression is a {@code new} expression for an array of
   * primitives, the {@code null} literal, or one of the given local variables, possibly within
   * parentheses and reference casts, or it is a conditional expression of reference type each of
   * whose branches is such an expression, or it is an assignment expression of reference type whose
   * right-hand side is such an expression.
   *
   * @param tree an expression tree
   * @param primitiveArrayLocals local variables that always hold {@code null} or an array of
   *     primitives that the code being checked created
   * @return true if the given expression always evaluates to {@code null} or to an array of
   *     primitives that the code being checked created
   */
  private static boolean isNewPrimitiveArrayOrNull(
      ExpressionTree tree, Set<VariableElement> primitiveArrayLocals) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    return switch (t.getKind()) {
      case NULL_LITERAL -> true;
      case NEW_ARRAY -> isPrimitiveArray(TreeUtils.typeOf(t));
      case IDENTIFIER -> {
        Element element = TreeUtils.elementFromUse((IdentifierTree) t);
        yield element instanceof VariableElement && primitiveArrayLocals.contains(element);
      }
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) t;
        yield !TreeUtils.typeOf(conditional).getKind().isPrimitive()
            && isNewPrimitiveArrayOrNull(conditional.getTrueExpression(), primitiveArrayLocals)
            && isNewPrimitiveArrayOrNull(conditional.getFalseExpression(), primitiveArrayLocals);
      }
      case ASSIGNMENT -> {
        AssignmentTree assignment = (AssignmentTree) t;
        yield !TreeUtils.typeOf(assignment).getKind().isPrimitive()
            && isNewPrimitiveArrayOrNull(assignment.getExpression(), primitiveArrayLocals);
      }
      default -> false;
    };
  }

  /**
   * Returns the local variables that are assigned only values that satisfy {@code isPermitted},
   * given that the other local variables in the result satisfy it. For example, if {@code
   * isPermitted} is {@link #isNullOnly}, then after {@code Node x = null; Node y = x;}, both {@code
   * x} and {@code y} are in the result. A local variable that is {@linkplain
   * LocalAssignmentScanner#otherwiseAssigned otherwise assigned} is not in the result.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param isPermitted tests an assigned value, given the local variables that are currently in the
   *     result
   * @return the local variables that are assigned only values that satisfy {@code isPermitted}
   */
  private static Set<VariableElement> localsAssignedOnly(
      LocalAssignmentScanner localAssignments,
      BiPredicate<ExpressionTree, Set<VariableElement>> isPermitted) {
    Set<VariableElement> result = new HashSet<>(2);
    for (VariableElement local : localAssignments.assignedValues.keySet()) {
      if (!localAssignments.otherwiseAssigned.contains(local)) {
        result.add(local);
      }
    }
    // Compute a greatest fixed point.  Removing a local variable from the result can make another
    // local variable that is assigned its value no longer satisfy `isPermitted`.  The result is
    // sound because Java's definite assignment rules ensure that every local variable that a value
    // mentions has already been assigned, so by induction over the execution it holds a value that
    // satisfies `isPermitted`.
    boolean changed = true;
    while (changed) {
      changed =
          result.removeIf(local -> {
            List<ExpressionTree> values = localAssignments.assignedValues.get(local);
            if (values == null) {
              return true;
            }
            for (ExpressionTree value : values) {
              if (!isPermitted.test(value, result)) {
                return true;
              }
            }
            return false;
          });
    }
    return result;
  }

  /**
   * Collects the assignments in the code being checked. For each assignment, this scanner records
   * the assigned expression: a tree, such as {@code new Node()} in {@code p.next = new Node();},
   * not a run-time value. It records the expressions assigned to each local variable and to each
   * other expression, such as a field or an array element.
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
     * The non-primitive values assigned to the elements of the array that each local variable
     * holds, as in {@code a[0] = v}. A local variable with no such assignment is absent.
     */
    final Map<VariableElement, List<ExpressionTree>> elementAssignedValues = new HashMap<>(2);

    /**
     * The local variables that are assigned a value that is not recorded in {@link
     * #assignedValues}: the target of a compound assignment, and the variable of an enhanced {@code
     * for} loop, which each iteration assigns.
     */
    final Set<VariableElement> otherwiseAssigned = new HashSet<>(2);

    /**
     * An assignment to an expression other than a local variable.
     *
     * @param target the expression that is assigned to, with {@code super} replaced by {@code
     *     this}, as in {@link DisallowedSideEffects#expressionFromTree}
     * @param value the assigned expression
     * @param site the assignment, or the declaration of a field with an initializer
     * @param unqualifiedThisIsOwn true if the assignment is not within a class declared in the code
     *     being checked. Then an unqualified {@code this} in {@code value} denotes the {@code this}
     *     of the code being checked, not an enclosing instance or an object of a nested class.
     */
    record NonLocalAssignment(
        JavaExpression target, ExpressionTree value, Tree site, boolean unqualifiedThisIsOwn) {}

    /**
     * The assignments to expressions other than local variables, such as fields and array elements.
     *
     * <p>An assignment to a field of an object of a class that is declared within the code being
     * checked is omitted; see {@link #isFieldOfNestedObject}.
     */
    final List<NonLocalAssignment> nonLocalAssignments = new ArrayList<>(2);

    /**
     * The updates of expressions other than local variables, such as fields and array elements, by
     * an increment, a decrement, or a compound assignment, as in {@code this.index++} or {@code
     * this.index += 1}. Each target has {@code super} replaced by {@code this}, as in {@link
     * DisallowedSideEffects#expressionFromTree}, but is not yet canonicalized. Like {@link
     * #nonLocalAssignments}, this omits a field of an object of a class that is declared within the
     * code being checked.
     */
    final List<Store> nonLocalUpdates = new ArrayList<>(2);

    /**
     * The classes, declared within the code being checked, whose bodies are being scanned. The
     * innermost is first.
     */
    private final ArrayDeque<TypeElement> nestedClasses = new ArrayDeque<>(1);

    /**
     * True if the code being checked might make its {@code this} reachable from other code, or from
     * an object other than {@code this} itself. False only if every use of {@code this} in the code
     * being checked, explicit or implicit, is as the receiver of a field access. A use of {@code
     * this} in any other way escapes it, as do a method call whose implicit receiver is an
     * instance, a constructor call other than to the constructor of {@code Object}, an object of a
     * class that has an enclosing instance, a lambda expression, and a method reference. This is
     * conservative: for example, it treats a qualified {@code this}, which might denote an
     * enclosing instance, and a {@code this} within a class declared in the code being checked as
     * escaping.
     *
     * <p>Within a constructor, if {@code this} does not escape, then no expression that is reached
     * through an object that existed before the call can denote the object under construction.
     */
    boolean thisMightEscape = false;

    /** Creates a LocalAssignmentScanner. */
    LocalAssignmentScanner() {}

    @Override
    public Void visitAnnotation(AnnotationTree node, Void aVoid) {
      // An annotation assigns nothing; see `DisallowedSideEffects.visitAnnotation`.
      return null;
    }

    @Override
    public Void visitIdentifier(IdentifierTree node, Void aVoid) {
      Name name = node.getName();
      if (name.contentEquals("this") || name.contentEquals("super")) {
        // A use of `this` other than as the receiver of a field access; see `visitMemberSelect`.
        // This includes a constructor call `this(...)` or `super(...)`.
        thisMightEscape = true;
      }
      return super.visitIdentifier(node, aVoid);
    }

    @Override
    public Void visitMemberSelect(MemberSelectTree node, Void aVoid) {
      ExpressionTree receiver = TreeUtils.withoutParensOrReferenceCasts(node.getExpression());
      if (isThisOrSuper(receiver)) {
        Element element = TreeUtils.elementFromUse(node);
        if (element.getKind() == ElementKind.FIELD) {
          // A field access does not pass `this` to any code.
          return null;
        }
      }
      if (isThisOrSuper(node)) {
        // `C.this` or `C.super`, other than as the receiver of a field access.
        thisMightEscape = true;
        return null;
      }
      return super.visitMemberSelect(node, aVoid);
    }

    /**
     * Returns true if the given expression is {@code this}, {@code super}, {@code C.this}, or
     * {@code C.super}.
     *
     * @param tree an expression tree
     * @return true if {@code tree} is a possibly-qualified {@code this} or {@code super}
     */
    private static boolean isThisOrSuper(ExpressionTree tree) {
      if (tree instanceof IdentifierTree identifier) {
        Name name = identifier.getName();
        return name.contentEquals("this") || name.contentEquals("super");
      }
      return tree instanceof MemberSelectTree memberSelect
          && (TreeUtils.isExplicitThisDereference(memberSelect)
              || memberSelect.getIdentifier().contentEquals("super"));
    }

    @Override
    public Void visitMethodInvocation(MethodInvocationTree node, Void aVoid) {
      if (TreeUtils.isSuperConstructorCall(node)) {
        ExecutableElement constructor = TreeUtils.elementFromUse(node);
        TypeElement constructorClass = ElementUtils.enclosingTypeElement(constructor);
        if (constructorClass != null
            && constructorClass.getQualifiedName().contentEquals("java.lang.Object")) {
          // The constructor of `Object` does nothing with `this`.
          return null;
        }
        if (node.getMethodSelect() instanceof MemberSelectTree select) {
          // `visitMemberSelect` does not scan the qualifier of `owner.super`, but evaluating the
          // qualifier might perform an assignment.
          scan(select.getExpression(), aVoid);
        }
      }
      if (TreeUtils.withoutParens(node.getMethodSelect()) instanceof IdentifierTree) {
        // A call with an implicit receiver passes `this` (or an enclosing instance) to an instance
        // method.  A constructor call `this(...)` or `super(...)` is handled by `visitIdentifier`.
        ExecutableElement method = TreeUtils.elementFromUse(node);
        if (!ElementUtils.isStatic(method)) {
          thisMightEscape = true;
        }
      }
      return super.visitMethodInvocation(node, aVoid);
    }

    @Override
    public Void visitNewClass(NewClassTree node, Void aVoid) {
      TypeElement classElt = TypesUtils.getTypeElement(TreeUtils.typeOf(node));
      if (node.getClassBody() != null
          || node.getEnclosingExpression() != null
          || classElt == null
          || (classElt.getNestingKind() != NestingKind.TOP_LEVEL
              && !ElementUtils.isStatic(classElt))) {
        // The new object might have an enclosing instance, which is `this` or is reached from it.
        thisMightEscape = true;
      }
      return super.visitNewClass(node, aVoid);
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
      // The lambda might capture `this`, for example by reading a field.
      thisMightEscape = true;
      return super.visitLambdaExpression(node, aVoid);
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree node, Void aVoid) {
      // The method reference might capture `this`, for example as the enclosing instance of an
      // object that `Inner::new` creates.
      thisMightEscape = true;
      return super.visitMemberReference(node, aVoid);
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
          recordNonLocalAssignment(JavaExpression.fromVariableTree(node), initializer, node);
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
      ExpressionTree target = node.getVariable();
      ExpressionTree value = node.getExpression();
      Element assigned = assignedVariable(target);
      record(assigned, value);
      // A primitive value is not an object, so storing it in an array does not make an existing
      // object reachable from the array.
      if (assigned == null && !TreeUtils.typeOf(target).getKind().isPrimitive()) {
        // For an array access such as `a[0]`, `elementFromTree` returns the element for `a`.
        VariableElement array = localVariable(TreeUtils.elementFromTree(target));
        if (array != null) {
          elementAssignedValues.computeIfAbsent(array, k -> new ArrayList<>(1)).add(value);
        }
      }
      if (!isFieldOfNestedObject(target)) {
        recordNonLocalAssignment(expressionFromTree(target), value, node);
      }
      return super.visitAssignment(node, aVoid);
    }

    /**
     * Returns true if the given assignment target is an instance field of the {@code this} of a
     * class that is declared within the code being checked, as in {@code this.next}, {@code next},
     * {@code ((Holder) this).next}, {@code Local.this.next}, or {@code Local.super.next}. Such a
     * {@code this} is an object of that class, not the {@code this} of the code being checked, even
     * though their {@link ThisReference}s are syntactically equal.
     *
     * <p>Returns false if the target is reached through a field or an array element of such a
     * {@code this}, as in {@code this.owner.next} or {@code this.items[0]}: the field or element
     * might hold an object that existed before the call, such as one that the class captured from
     * the code being checked. Returns false if the target is reached through some other expression,
     * such as {@code Outer.this} where {@code Outer} is a class that encloses the code being
     * checked. Also returns false in cases that this method does not recognize. Returning false is
     * conservative: it causes the assignment to be recorded.
     *
     * @param target the left-hand side of an assignment
     * @return true if {@code target} is an instance field of the {@code this} of a nested class
     */
    private boolean isFieldOfNestedObject(ExpressionTree target) {
      if (nestedClasses.isEmpty()) {
        return false;
      }
      ExpressionTree t = TreeUtils.withoutParens(target);
      if (t instanceof MemberSelectTree memberSelect) {
        Element element = TreeUtils.elementFromUse(memberSelect);
        if (element == null
            || element.getKind() != ElementKind.FIELD
            || ElementUtils.isStatic(element)) {
          return false;
        }
        // A reference cast does not change which object its operand denotes, so
        // `((Holder) this).node` is a field of the same object as `this.node`.
        ExpressionTree receiver =
            TreeUtils.withoutParensOrReferenceCasts(memberSelect.getExpression());
        if (receiver instanceof MemberSelectTree receiverSelect
            && TreeUtils.isExplicitThisDereference(receiverSelect)) {
          // `C.this`
          Element classElt = TypesUtils.getTypeElement(TreeUtils.typeOf(receiverSelect));
          return classElt != null && nestedClasses.contains(classElt);
        }
        if (receiver instanceof MemberSelectTree receiverSelect
            && receiverSelect.getIdentifier().contentEquals("super")) {
          // `C.super` denotes the same object as `C.this`.  Its type is the superclass of `C`, so
          // find `C` from the qualifier.
          Element classElt = TreeUtils.elementFromTree(receiverSelect.getExpression());
          return classElt != null && nestedClasses.contains(classElt);
        }
        if (receiver instanceof IdentifierTree receiverIdentifier) {
          Name name = receiverIdentifier.getName();
          // An unqualified `this` or `super` is the innermost class's.
          return name.contentEquals("this") || name.contentEquals("super");
        }
        return false;
      } else if (t instanceof IdentifierTree identifier) {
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

    /**
     * Returns true if the given instance field is a member of the given class: the class declares
     * it, or inherits it from a superclass.
     *
     * <p>A package-private field is inherited only by a class in the same package as the class that
     * declares it, so every class on the path from {@code classElt} up to the declaring class must
     * be in that package. For example, if {@code p.A} declares a package-private field, {@code q.B}
     * extends {@code A}, and {@code p.C} extends {@code B}, then the field is not a member of
     * {@code C}, because {@code B} does not inherit it.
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
      Element declaringPackage = ElementUtils.enclosingPackage(declaringClass);
      // The class that would inherit the field from `superclass`.
      TypeElement subclass = classElt;
      for (TypeElement superclass = ElementUtils.getSuperClass(classElt);
          superclass != null;
          subclass = superclass, superclass = ElementUtils.getSuperClass(superclass)) {
        if (samePackageRequired
            && !ElementUtils.enclosingPackage(subclass).equals(declaringPackage)) {
          return false;
        }
        if (superclass.equals(declaringClass)) {
          return true;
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
     * @param site the assignment, or the declaration of a field with an initializer
     */
    private void recordNonLocalAssignment(JavaExpression target, ExpressionTree value, Tree site) {
      if (!(target instanceof LocalVariable)) {
        nonLocalAssignments.add(
            new NonLocalAssignment(target, value, site, nestedClasses.isEmpty()));
      }
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
      // The only compound assignment that applies to a reference type is `+=` on a String.  Its
      // result is a fresh String, but a String cannot be modified, so nothing is gained by
      // treating the variable as fresh.
      VariableElement local = localVariable(assignedVariable(node.getVariable()));
      if (local != null) {
        otherwiseAssigned.add(local);
      }
      recordNonLocalUpdate(node.getVariable(), node);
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

    @Override
    public Void visitUnary(UnaryTree node, Void aVoid) {
      switch (node.getKind()) {
        case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT ->
            recordNonLocalUpdate(node.getExpression(), node);
        default -> {}
      }
      return super.visitUnary(node, aVoid);
    }

    /**
     * Records, in {@link #nonLocalUpdates}, the target of an increment, a decrement, or a compound
     * assignment. Does nothing if the target is a local variable or a field of an object of a class
     * that is declared within the code being checked.
     *
     * @param target the variable of an increment, a decrement, or a compound assignment
     * @param site the increment, decrement, or compound assignment
     */
    private void recordNonLocalUpdate(ExpressionTree target, Tree site) {
      if (isFieldOfNestedObject(target)) {
        return;
      }
      JavaExpression updated = expressionFromTree(target);
      if (!(updated instanceof LocalVariable)) {
        nonLocalUpdates.add(new Store(updated, site));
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
