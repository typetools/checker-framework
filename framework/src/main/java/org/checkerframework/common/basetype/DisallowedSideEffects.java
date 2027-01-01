package org.checkerframework.common.basetype;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.CaseTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DoWhileLoopTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ForLoopTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IfTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.InstanceOfTree;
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
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.ThrowTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.WhileLoopTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.SourcePositions;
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
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.UnaryOperator;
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
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import javax.tools.Diagnostic;
import org.checkerframework.checker.interning.qual.FindDistinct;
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
import org.checkerframework.dataflow.expression.ViewpointAdaptJavaExpression;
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
   * @param callAssignmentTarget the expression, written at the call site, that the call might
   *     assign, if the call might assign to {@code expr} itself, as for {@code this.f} in the
   *     callee's annotation, where {@code f} is not final; null if it cannot, as for {@code this},
   *     one of the callee's formal parameters, a final field, a method call, or an element of an
   *     array that the call site creates, or if {@code call} is -1. This is usually {@code expr}.
   *     It differs if {@code expr} overapproximates what the call modifies, as the receiver of a
   *     call overapproximates a field of the receiver's enclosing instance (see {@link
   *     #atCallSite}): then this is the assigned field or element, with an unknown receiver or
   *     array.
   * @param singleExecutionSite the tree that performs the side effect, provided that it executes at
   *     most once per execution of the code being checked; otherwise null. For an assignment, see
   *     {@link #sideEffectsOnlyPermitsModification}. For a call, the side effects of the call
   *     itself are not considered to change what {@code expr} denotes only if this is non-null:
   *     otherwise, a previous execution of the call might have changed it.
   */
  protected record SideEffect(
      Tree tree,
      JavaExpression expr,
      boolean isAssignmentTarget,
      int call,
      @Nullable JavaExpression callAssignmentTarget,
      @Nullable Tree singleExecutionSite) {

    /**
     * Returns the integer that identifies the call that performs this side effect, if the call
     * executes at most once per execution of the code being checked; otherwise -1. The assignments
     * that such a call might perform are not considered to change what this side effect's
     * expression denotes: before the call, it has not yet assigned anything. A call that might
     * execute more than once gets no such exemption, because a previous execution of the call might
     * have assigned what this side effect is reached through.
     *
     * @return the integer that identifies the call, as in {@link #call}, or -1 if the call might
     *     execute more than once or if no call performs this side effect
     */
    int callIfSingleExecution() {
      return singleExecutionSite == null ? -1 : call;
    }
  }

  /**
   * The side effects of the code being checked. Whether one is permitted depends on every
   * assignment in the code being checked, including those that callees might perform, so {@link
   * #report} decides only after the whole code has been scanned.
   */
  protected final List<SideEffect> sideEffects = new ArrayList<>(2);

  /**
   * The side effects in {@link #sideEffects} whose {@link SideEffect#callAssignmentTarget} is
   * non-null. Only they can change what an expression denotes on behalf of a callee, so the checks
   * of whether an expression is redirected scan only them. {@link #report} fills in this list after
   * the scan.
   */
  private final List<SideEffect> callAssignments = new ArrayList<>(2);

  /**
   * The side effects in {@link #sideEffects} whose expression is an argument of a call, each mapped
   * to a test of whether that argument is an array that the call site creates and whose elements
   * are all fresh or permitted, in the sense of {@link #isCleanArrayArgument}; such a side effect
   * is permitted. {@link #report} makes the tests after the scan, because they depend on {@link
   * #localsWithNonFreshContents} and on the assignments that callees might perform.
   */
  private final IdentityHashMap<SideEffect, BooleanSupplier> cleanArrayArgumentTests =
      new IdentityHashMap<>(2);

  /**
   * A call that may modify a new enclosing instance, as {@code (new Outer(n)).new Inner().edit()}
   * may if {@code edit} is annotated {@code @SideEffectsOnly("Outer.this")}. The call is permitted
   * only if {@link #newEnclosingInstanceContentsArePermitted} returns true.
   *
   * @param creation the {@code new} expression whose enclosing instance is new
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @param singleExecutionSite {@code node}, if the call executes at most once per execution of the
   *     code being checked; otherwise null
   */
  private record NewEnclosingInstanceCall(
      NewClassTree creation,
      Tree node,
      ExecutableElement invokedElem,
      int call,
      @Nullable Tree singleExecutionSite) {}

  /**
   * The calls that may modify a new enclosing instance. {@link #report} checks them after the scan,
   * because whether they are permitted depends on {@link #localsWithNonFreshContents} and on the
   * assignments that callees might perform.
   */
  private final List<NewEnclosingInstanceCall> newEnclosingInstanceCalls = new ArrayList<>(0);

  /**
   * The side effects in {@link #sideEffects} that stand for the modification of the values that a
   * new object might hold, as for {@code n} at the call {@code touch(new Holder(n))}, each mapped
   * to the {@code new} expression that creates the object. The expression of such a side effect is
   * an {@link Unknown}. {@link #report} determines the values after the scan, because whether they
   * are permitted depends on {@link #localsWithNonFreshContents} and on the assignments that
   * callees might perform; see {@link #addUnpermittedContents}.
   */
  private final IdentityHashMap<SideEffect, NewClassTree> newObjectContents =
      new IdentityHashMap<>(2);

  /** The number of calls in the code being checked that have been scanned so far. */
  private int numCalls = 0;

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
   * described in {@link #newAssignmentTargets}. Each is normalized as by {@link #locationFromTree}
   * and is {@link #canonicalize canonicalized}.
   *
   * <p>This list contains no local variable and no formal parameter.
   */
  protected final List<Store> nonFreshAssignmentTargets;

  /**
   * The expressions, such as fields and array elements, that the code being checked assigns an
   * object that it created: a value that is {@linkplain #isFreshOrNull fresh or {@code null}}, but
   * that is not {@linkplain #isNullOnly always {@code null}}, or, within a constructor, the object
   * under construction, written as an unqualified {@code this}. Each is normalized as by {@link
   * #locationFromTree} and is {@link #canonicalize canonicalized}.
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
   * compound assignment such as {@code +=}. Each is normalized as by {@link #locationFromTree} and
   * is {@link #canonicalize canonicalized}.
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
   * The values that each store in {@link #nonFreshAssignmentTargets} might assign, as computed by
   * {@link #addPossibleValues} and {@linkplain #canonicalize canonicalized}. A store that might
   * assign an object that a {@code new} expression creates, as {@code p.next = flag ? q : new
   * Node(r)} does, is absent: a field of that object might be an object that existed before the
   * call. See {@link #isPermittedStoredValue}.
   */
  private final Map<Store, List<JavaExpression>> nonFreshStoreValues = new HashMap<>(2);

  /**
   * An assignment, an increment, a decrement, or a compound assignment in the code being checked,
   * to an expression other than a local variable.
   *
   * @param target the expression that is assigned to, normalized as by {@link #locationFromTree}
   *     and {@link #canonicalize canonicalized}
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
   * True if a permitted {@code this} also permits modification of each enclosing instance, such as
   * {@code Outer.this}, and of everything reached through it. This is false while checking a
   * constructor: a caller of the constructor disregards the constructor's modifications of {@code
   * this}, which is a new object, but an enclosing instance existed before the call.
   */
  protected final boolean thisCoversEnclosingInstances;

  /**
   * The explicit {@code this(...)} or {@code super(...)} call of the constructor being checked, or
   * null if there is none or if the code being checked is not a constructor. See {@link
   * #superclassPartEnclosingInstances}.
   */
  private final @Nullable MethodInvocationTree explicitConstructorCall;

  /**
   * The integer that identifies, as in {@link SideEffect#call}, the call to another constructor
   * before which the constructor being checked performs no assignment, or -1 if there is none. When
   * that call runs, every expression denotes what it denoted on entry to the constructor.
   */
  private int initialConstructorCall = -1;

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
   * variable that holds an array to whose elements the method assigns other objects is present; see
   * {@link #localsWithNonFreshContents}.
   */
  protected final Set<VariableElement> freshLocals;

  /**
   * The local variables that always hold {@code null}, an object that the method being checked
   * created, or a value of primitive type or of an immutable JDK type. A superset of {@link
   * #freshLocals}. Storing such a variable's value into the contents of a fresh object, as in
   * {@code Object boxed = 1; Object[] a = {boxed};}, does not make the object hold a pre-existing
   * object that can be modified, even though {@code boxed} might hold a cached {@code Integer} that
   * existed before the call.
   */
  private final Set<VariableElement> freshOrImmutableLocals;

  /**
   * The local variables whose every possible value is one that a variable in {@link
   * #freshOrImmutableLocals} might hold, or is an object that the {@link SideEffectsOnly}
   * annotation permits to be modified, as {@code chosen} is after {@code Cell chosen = flag ? new
   * Cell() : this.cell;} when the annotation lists {@code this}. A superset of {@link
   * #freshOrImmutableLocals}. Storing such a variable's value into the contents of a fresh object
   * does not make the object hold a pre-existing object whose modification is not permitted, unless
   * the variable is in {@link #localsWithNonFreshContents}.
   *
   * <p>{@link #report} fills in this set after the scan and after {@link #sideEffectsOnlyLocals},
   * because whether the annotation permits modifying a value depends on them and on the assignments
   * that callees might perform.
   */
  private final Set<VariableElement> freshOrPermittedLocals = new HashSet<>(2);

  /**
   * The local variables that hold an object, typically an array, that might hold or reach an object
   * that existed before the call and that the {@link SideEffectsOnly} annotation does not permit to
   * be modified, because the method being checked stores such an object into it, lets it escape, or
   * passes it to calls along with such an object. Even if such a variable is in {@link
   * #freshLocals}, so that assigning to its elements or fields is not visible to the caller, a
   * callee that modifies the object might also modify that pre-existing object, which is visible to
   * the caller.
   *
   * <p>{@link #report} fills in this set after the scan and after {@link #sideEffectsOnlyLocals},
   * because whether the annotation permits modifying a stored element depends on them and on the
   * assignments that callees might perform.
   */
  protected final Set<VariableElement> localsWithNonFreshContents = new HashSet<>(2);

  /**
   * True if the code being checked might store a pre-existing object, whose modification the {@link
   * SideEffectsOnly} annotation does not permit, into an object that the code has itself stored
   * into pre-existing state. An example is {@code this.saved[0] = n}, after {@code this.saved = new
   * Node[1]}. {@link #localsWithNonFreshContents(LocalAssignmentScanner, Set, Set, Set)} sets this
   * field.
   */
  private boolean publishedContentsUnknown = false;

  /**
   * The values that each {@code new} expression for an object of a local or anonymous class
   * captures; see {@link LocalAssignmentScanner#capturedValues}.
   */
  private final Map<NewClassTree, CapturedValues> capturedValues;

  /**
   * The local variables that always hold {@code null}, an object that the {@link SideEffectsOnly}
   * annotation permits modifying, in the sense of {@link #permitsModifyingObject}, or an object
   * that a {@code new} expression assigned to them created, such as {@code List<T> list =
   * this.list;} when the annotation lists {@code this}. Assignments are the only aliasing that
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
   * p.next;}, nor for {@code Node alias = flag ? p : new Node();}. Then {@code alias.value++} is
   * permitted, but neither {@code alias.next.value++} nor a call that modifies {@code alias} is,
   * because a field of the new object might be an object that existed before the call.
   */
  protected final List<LocalVariable> sideEffectsOnlyReceiverLocals = new ArrayList<>(2);

  /**
   * Maps each local variable that is assigned only by simple assignments and initializers to the
   * values, in the sense of {@link #addPossibleValues}, that are assigned to it. The map omits a
   * value that is {@code null} or a {@code new} expression. A local variable in {@link
   * #incrementedLocals} might also hold a value that is not in the map. The local variables in the
   * map are the ones that might be in {@link #sideEffectsOnlyLocals}; see {@link
   * #sideEffectsOnlyLocalCandidates(LocalAssignmentScanner, Set, Set, TypeMirror)}.
   */
  private final Map<LocalVariable, List<JavaExpression>> aliasValues;

  /**
   * The local variables that the code being checked increments or decrements; see {@link
   * LocalAssignmentScanner#incrementedLocals}.
   */
  private final Set<VariableElement> incrementedLocals;

  /**
   * The local variables in {@link #aliasValues} that might hold an object that a {@code new}
   * expression assigned to them created. They are not in {@link #sideEffectsOnlyReceiverLocals}.
   */
  private final Set<LocalVariable> localsMightHoldNewObject;

  /**
   * The assignments to local variables in the code being checked. {@link #report} uses them to
   * compute {@link #localsWithNonFreshContents}.
   */
  private final LocalAssignmentScanner localAssignments;

  /**
   * The local variables in {@link #aliasValues} that some assignment might set to the {@code null}
   * literal, which {@link #aliasValues} omits.
   */
  private final Set<LocalVariable> localsMightBeAssignedNull;

  /**
   * True if the code being checked is a constructor whose object under construction does not
   * escape: no expression that is reached through an object that existed before the call can denote
   * it. See {@link LocalAssignmentScanner#thisMightEscape}. A constructor of a class whose
   * superclass is not {@code Object} is treated as letting {@code this} escape, because the
   * superclass constructor, which might be implicit, is passed {@code this}.
   */
  private final boolean isConstructorOfUnescapedObject;

  /**
   * While a constructor is checked, the local variables that might hold the object under
   * construction, because they are assigned {@code this}, another such local variable, or a method
   * call that {@linkplain #mightBeObjectUnderConstruction might return it}, as {@code alias} is in
   * {@code Inner alias = this;} and in {@code Inner alias = self();}; or because an enhanced {@code
   * for} loop might assign it that object, as in {@code for (Inner alias : new Inner[] {this})}.
   * Each is mapped to true if it is known to always hold that object (or {@code null}), and to
   * false if it might also hold another object.
   *
   * <p>Also contains, mapped to false, each other variable in which the constructor might store the
   * object under construction: a field, as in {@code self = this;}, a formal parameter, and a
   * variable that might hold the array, as in {@code cells[0] = this;}. A field is treated the same
   * no matter which object it is a field of.
   *
   * <p>Empty if the code being checked is not a constructor. See {@link
   * #resolveObjectUnderConstruction}.
   */
  private final Map<VariableElement, Boolean> objectUnderConstructionAliases;

  /**
   * The keys of {@link #objectUnderConstructionAliases}, and the enclosing instances of the
   * superclass parts of the object under construction.
   */
  private final ConstructionAliases constructionAliases;

  /**
   * Information about the object under construction, while a constructor is checked.
   *
   * @param variables the variables that might hold the object under construction, or an array that
   *     holds it; empty if the code being checked is not a constructor
   * @param superclassEnclosingInstances the enclosing instances of the superclass parts of the
   *     object under construction, or null if one of them cannot be written in the constructor; see
   *     {@link #superclassPartEnclosingInstances}
   */
  private record ConstructionAliases(
      Set<VariableElement> variables,
      @Nullable List<JavaExpression> superclassEnclosingInstances) {}

  /**
   * The {@code new} expressions for objects, as opposed to arrays, whose values each local variable
   * in {@link #freshLocals} might hold. A local variable that holds the value of no such expression
   * is absent. See {@link #enclosingInstancesOfFreshValue}.
   */
  private final Map<VariableElement, FreshLocalCreations> freshLocalCreations;

  /**
   * The {@code new} expressions for objects whose values a local variable might hold.
   *
   * @param creations the {@code new} expressions
   * @param sources the local variable itself and, transitively, the local variables whose values it
   *     is assigned; each of {@code creations} is assigned to one of them
   */
  private record FreshLocalCreations(List<NewClassTree> creations, Set<VariableElement> sources) {}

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
   *
   * <p>The constructor sets this field before it classifies the local variables and the
   * assignments, which depend on it.
   */
  private final @Nullable TypeElement thisClass;

  /**
   * Creates a new DisallowedSideEffects.
   *
   * @param sideEffectsOnlyExpressions the arguments/values of the {@link SideEffectsOnly}
   *     annotation of the method being checked
   * @param checkedCode the code being checked: the body of the method, plus the instance
   *     initializers if the method is a constructor
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance; false if the code being checked is a constructor
   * @param explicitConstructorCall the explicit {@code this(...)} or {@code super(...)} call of the
   *     constructor being checked, or null if there is none or if the code being checked is not a
   *     constructor
   * @param checker the checker to use
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   */
  protected DisallowedSideEffects(
      List<JavaExpression> sideEffectsOnlyExpressions,
      List<? extends Tree> checkedCode,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances,
      @Nullable MethodInvocationTree explicitConstructorCall,
      BaseTypeChecker checker,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    this(
        sideEffectsOnlyExpressions,
        checkedCode,
        thisType,
        thisCoversEnclosingInstances,
        explicitConstructorCall,
        checker,
        assumeSideEffectFree,
        assumePureGetters,
        null,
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
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance; false if the code being checked is a constructor
   * @param explicitConstructorCall the explicit {@code this(...)} or {@code super(...)} call of the
   *     constructor being checked, or null if there is none or if the code being checked is not a
   *     constructor
   * @param checker the checker to use
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   * @param constructorBeingChecked the constructor being checked, or null if the code being checked
   *     is not a constructor
   * @param thisClass the class of the object that {@code this} denotes in the code being checked,
   *     or null if it is not known; see {@link #thisClass}
   */
  @SuppressWarnings(
      "nullness:method.invocation" // the callee reads no field that is unset when it is called
  )
  protected DisallowedSideEffects(
      List<JavaExpression> sideEffectsOnlyExpressions,
      List<? extends Tree> checkedCode,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances,
      @Nullable MethodInvocationTree explicitConstructorCall,
      BaseTypeChecker checker,
      boolean assumeSideEffectFree,
      boolean assumePureGetters,
      @Nullable ExecutableElement constructorBeingChecked,
      @Nullable TypeElement thisClass) {
    this.constructorBeingChecked = constructorBeingChecked;
    this.thisClass = thisClass;
    this.sideEffectsOnlyExpressionsFromAnnotation =
        CollectionsP.mapList(
            seOnlyExpression ->
                canonicalize(
                    superToThisExceptCallReceivers(seOnlyExpression, thisType),
                    thisType,
                    checker.getTypeFactory(),
                    representatives),
            sideEffectsOnlyExpressions);
    this.thisType = thisType;
    this.thisCoversEnclosingInstances = thisCoversEnclosingInstances;
    this.explicitConstructorCall = explicitConstructorCall;
    this.checker = checker;
    this.assumeSideEffectFree = assumeSideEffectFree;
    this.assumePureGetters = assumePureGetters;
    LocalAssignmentScanner localAssignments =
        new LocalAssignmentScanner(thisType, checker.getTypeFactory());
    for (Tree tree : checkedCode) {
      localAssignments.scan(tree, null);
    }
    this.capturedValues = localAssignments.capturedValues;
    this.incrementedLocals = localAssignments.incrementedLocals;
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
    // A local variable that always holds `null` also always holds `null` or an object that the code
    // being checked created.  `freshLocals` does not find it if it is assigned a copy of another
    // such local variable, as in `Node empty = null; Node copy = empty;`.
    Set<VariableElement> freshOrNullLocals = freshLocals(localAssignments, false);
    freshOrNullLocals.addAll(nullOnlyLocals);
    this.freshLocals = freshOrNullLocals;
    Set<VariableElement> freshOrImmutableOrNullLocals = freshLocals(localAssignments, true);
    freshOrImmutableOrNullLocals.addAll(nullOnlyLocals);
    this.freshOrImmutableLocals = freshOrImmutableOrNullLocals;
    this.freshLocalCreations = freshLocalCreations(localAssignments, freshLocals);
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
    // The stores that surely do not run during the code being checked, so they are ignored.
    Set<Tree> storesThatDoNotRun =
        mightRunDeferredBody(
                localAssignments, checker.getTypeFactory(), assumeSideEffectFree, assumePureGetters)
            ? Collections.emptySet()
            : localAssignments.deferredStoreSites;
    for (LocalAssignmentScanner.NonLocalAssignment assignment :
        localAssignments.nonLocalAssignments) {
      if (storesThatDoNotRun.contains(assignment.site())) {
        continue;
      }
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
        List<JavaExpression> values = new ArrayList<>(1);
        if (!addPossibleValues(value, values, thisType)) {
          List<JavaExpression> canonicalValues = new ArrayList<>(values.size());
          for (JavaExpression v : values) {
            canonicalValues.add(
                canonicalize(v, thisType, checker.getTypeFactory(), representatives));
          }
          nonFreshStoreValues.put(store, canonicalValues);
        }
      }
    }
    for (Store updated : localAssignments.nonLocalUpdates) {
      if (storesThatDoNotRun.contains(updated.site())) {
        continue;
      }
      otherAssignmentTargets.add(
          new Store(
              canonicalize(updated.target(), thisType, checker.getTypeFactory(), representatives),
              updated.site()));
    }
    this.nonFreshStoreIndex = StoreIndex.of(nonFreshAssignmentTargets);
    this.newStoreIndex = StoreIndex.of(newAssignmentTargets);
    this.otherStoreIndex = StoreIndex.of(otherAssignmentTargets);
    this.newPrimitiveArrayStoreIndex = StoreIndex.of(newPrimitiveArrayAssignmentTargets);
    Set<LocalVariable> mightHoldNewObject = new HashSet<>(2);
    Set<LocalVariable> mightBeAssignedNull = new HashSet<>(2);
    this.aliasValues =
        sideEffectsOnlyLocalCandidates(
            localAssignments, mightHoldNewObject, mightBeAssignedNull, thisType);
    this.localsMightHoldNewObject = mightHoldNewObject;
    this.localsMightBeAssignedNull = mightBeAssignedNull;
    this.localAssignments = localAssignments;
    this.objectUnderConstructionAliases =
        thisCoversEnclosingInstances
            ? Collections.emptyMap()
            : objectUnderConstructionAliases(localAssignments, thisType, checker.getTypeUtils());
    // `superclassPartEnclosingInstances` depends on `explicitConstructorCall`.
    List<JavaExpression> superclassEnclosingInstances =
        thisCoversEnclosingInstances ? Collections.emptyList() : superclassPartEnclosingInstances();
    this.constructionAliases =
        new ConstructionAliases(
            new HashSet<>(objectUnderConstructionAliases.keySet()), superclassEnclosingInstances);
  }

  /**
   * Returns true if the code being checked might run the body of a lambda or class that is declared
   * within it. Returns false only if every method and constructor that the code calls promises to
   * modify nothing. A body that stores into an object that existed before the call does not run
   * during a call to such a method, because the method would not satisfy its promise.
   *
   * @param localAssignments the result of scanning the code being checked
   * @param atypeFactory the type factory, for determining which methods are side-effect-free
   * @param assumeSideEffectFree true if every method should be assumed to be side-effect-free
   * @param assumePureGetters true if every getter should be assumed to be side-effect-free
   * @return true if the code being checked might run a lambda body or class body within it
   */
  private static boolean mightRunDeferredBody(
      LocalAssignmentScanner localAssignments,
      AnnotatedTypeFactory atypeFactory,
      boolean assumeSideEffectFree,
      boolean assumePureGetters) {
    if (localAssignments.mightRunDeferredBodyImplicitly) {
      return true;
    }
    for (ExecutableElement callee : localAssignments.callees) {
      if (!modifiesNothing(callee, atypeFactory, assumeSideEffectFree, assumePureGetters)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the variables that might hold the object under construction, as described for {@link
   * #objectUnderConstructionAliases}.
   *
   * @param localAssignments the assignments in the constructor being checked
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param types the type utilities
   * @return each variable that might hold the object under construction, or an array that holds it,
   *     mapped to true if it is a local variable that is known to always hold that object or {@code
   *     null}
   */
  private static Map<VariableElement, Boolean> objectUnderConstructionAliases(
      LocalAssignmentScanner localAssignments, TypeMirror thisType, Types types) {
    // The values that each local variable is assigned, including those that an enhanced `for` loop
    // assigns to its variable.  A call on a loop variable is not permitted anyway, because the
    // variable is not in `sideEffectsOnlyLocals`, but the loop's body might copy the variable's
    // value to another variable.
    Map<VariableElement, List<JavaExpression>> values =
        possibleValues(localAssignments.assignedValues, thisType);
    for (Map.Entry<VariableElement, ExpressionTree> entry :
        localAssignments.iteratedExpressions.entrySet()) {
      VariableElement loopVariable = entry.getKey();
      addIteratedValues(
          entry.getValue(),
          loopVariable.asType(),
          values.computeIfAbsent(loopVariable, k -> new ArrayList<>(1)),
          thisType,
          types);
    }
    // The values that are stored in each field, formal parameter, and array.
    Map<VariableElement, List<JavaExpression>> storedValues =
        possibleValues(localAssignments.storedValues, thisType);
    // The subset of `storedValues` that are stored in arrays.
    Map<VariableElement, List<JavaExpression>> storedElementValues =
        possibleValues(localAssignments.storedElementValues, thisType);
    // The subset of `storedElementValues` that are stored in arrays that are elements of arrays.
    Map<VariableElement, List<JavaExpression>> storedNestedElementValues =
        possibleValues(localAssignments.storedNestedElementValues, thisType);
    // The rest of `storedValues`: the values that are assigned to the variable itself.
    Map<VariableElement, List<ExpressionTree>> directlyStoredTrees = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.storedValues.entrySet()) {
      List<ExpressionTree> trees = new ArrayList<>(entry.getValue());
      List<ExpressionTree> elementTrees = localAssignments.storedElementValues.get(entry.getKey());
      if (elementTrees != null) {
        // Two occurrences of the same expression in the source code are different trees.
        trees.removeAll(elementTrees);
      }
      directlyStoredTrees.put(entry.getKey(), trees);
    }
    Map<VariableElement, List<JavaExpression>> directlyStoredValues =
        possibleValues(directlyStoredTrees, thisType);
    // A least fixed point: the variables that might hold the object under construction.
    Set<VariableElement> mightHold = new HashSet<>(1);
    // The subset of `mightHold` through which the constructor might store the object into an array.
    // Such a store affects every array that the variable might refer to.  By contrast, a variable
    // that might hold the object only because of a value that is assigned to it, as `c` does after
    // `Inner[] c = flag ? a : b;` where only `b` holds the object, implies nothing about `a`.
    // That is so whether `c` is a local variable, a field, or a formal parameter.
    Set<VariableElement> storedThrough = new HashSet<>(1);
    // The subset of `storedThrough` through which the constructor might store the object into an
    // array that is an element of another array, as in `rows[0][0] = this`.  Only such a store
    // affects an array that is itself an element.  By contrast, `a[0] = this` implies nothing about
    // `p` after `a[1] = p`, even if the type of `p` is Object.
    Set<VariableElement> storedInNestedArray = new HashSet<>(1);
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Map<VariableElement, List<JavaExpression>> assignments : List.of(values, storedValues)) {
        for (Map.Entry<VariableElement, List<JavaExpression>> entry : assignments.entrySet()) {
          if (!mightHold.contains(entry.getKey())
              && anyMightBeObjectUnderConstruction(entry.getValue(), thisType, mightHold, types)) {
            mightHold.add(entry.getKey());
            changed = true;
          }
        }
      }
      for (Map.Entry<VariableElement, List<JavaExpression>> entry :
          storedElementValues.entrySet()) {
        if (!storedThrough.contains(entry.getKey())
            && anyMightBeObjectUnderConstruction(entry.getValue(), thisType, mightHold, types)) {
          storedThrough.add(entry.getKey());
          changed = true;
        }
      }
      for (Map.Entry<VariableElement, List<JavaExpression>> entry :
          storedNestedElementValues.entrySet()) {
        if (!storedInNestedArray.contains(entry.getKey())
            && anyMightBeObjectUnderConstruction(entry.getValue(), thisType, mightHold, types)) {
          storedInNestedArray.add(entry.getKey());
          changed = true;
        }
      }
      for (Map<VariableElement, List<JavaExpression>> assignments :
          List.of(values, directlyStoredValues)) {
        for (Map.Entry<VariableElement, List<JavaExpression>> entry : assignments.entrySet()) {
          if (storedThrough.contains(entry.getKey())) {
            // The object might have been stored into any array that is assigned to the variable, so
            // every other variable that refers to the array might hold the object too.
            boolean inNestedArray = storedInNestedArray.contains(entry.getKey());
            for (JavaExpression value : entry.getValue()) {
              changed |=
                  addArrayVariables(
                      value, inNestedArray, storedThrough, storedInNestedArray, types);
            }
          }
        }
      }
      for (Map.Entry<VariableElement, List<JavaExpression>> entry :
          storedElementValues.entrySet()) {
        if (storedInNestedArray.contains(entry.getKey())) {
          // The object might have been stored into any array that is an element of the variable's
          // array.  The analysis does not distinguish the elements, nor how deeply the arrays are
          // nested.
          for (JavaExpression value : entry.getValue()) {
            changed |= addArrayVariables(value, true, storedThrough, storedInNestedArray, types);
          }
        }
      }
      changed |= mightHold.addAll(storedThrough);
    }
    // A greatest fixed point: the local variables that hold nothing else.  A method call might
    // return another object, so a local variable that is assigned one is not in the result.  Nor is
    // a variable in `otherwiseAssigned`, such as the variable of an enhanced `for` loop:  it might
    // hold any object.  Nor is a variable in `storedValues`:  a field or formal parameter might
    // hold another object at other times, and an array is not itself the object under construction.
    Set<VariableElement> alwaysHold = new HashSet<>(mightHold);
    alwaysHold.retainAll(values.keySet());
    alwaysHold.removeAll(localAssignments.otherwiseAssigned);
    alwaysHold.removeAll(storedValues.keySet());
    alwaysHold.removeIf(variable -> variable.asType().getKind() == TypeKind.ARRAY);
    changed = true;
    while (changed) {
      changed = false;
      for (Iterator<VariableElement> iter = alwaysHold.iterator(); iter.hasNext(); ) {
        List<JavaExpression> localValues = values.get(iter.next());
        assert localValues != null : "@AssumeAssertion(nullness): alwaysHold is a subset of keys";
        for (JavaExpression value : localValues) {
          if (!isObjectUnderConstruction(value, thisType, alwaysHold)) {
            iter.remove();
            changed = true;
            break;
          }
        }
      }
    }
    Map<VariableElement, Boolean> result = new HashMap<>(mightHold.size());
    for (VariableElement variable : mightHold) {
      result.put(variable, alwaysHold.contains(variable));
    }
    return result;
  }

  /**
   * Returns the expressions that the values assigned to each variable might evaluate to; see {@link
   * #addPossibleValuesAndNewObjects}.
   *
   * @param assignedTrees maps each variable to the values that are assigned to it
   * @param thisType the type of {@code this} in the code that contains the values
   * @return a map from each variable to the expressions that its values might evaluate to
   */
  private static Map<VariableElement, List<JavaExpression>> possibleValues(
      Map<VariableElement, List<ExpressionTree>> assignedTrees, TypeMirror thisType) {
    Map<VariableElement, List<JavaExpression>> result = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry : assignedTrees.entrySet()) {
      List<JavaExpression> variableValues = new ArrayList<>(entry.getValue().size());
      for (ExpressionTree value : entry.getValue()) {
        addPossibleValuesAndNewObjects(value, variableValues, thisType);
      }
      result.put(entry.getKey(), variableValues);
    }
    return result;
  }

  /**
   * Adds to {@code values} the expressions that the given tree might evaluate to, as {@link
   * #addPossibleValues} does, and also an expression for each {@code new} expression that the tree
   * might evaluate to, which {@link #addPossibleValues} omits. A new array might hold the object
   * under construction, as in {@code new Inner[] {this}}. A new object is not the object under
   * construction, so a variable that is assigned one does not always hold that object.
   *
   * @param tree an expression tree
   * @param values the list to which to add the expressions; is side-effected by this method
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   */
  private static void addPossibleValuesAndNewObjects(
      ExpressionTree tree, List<JavaExpression> values, TypeMirror thisType) {
    if (addPossibleValues(tree, values, thisType)) {
      addNewObjects(tree, values, thisType);
    }
  }

  /**
   * Adds to {@code values} an expression for each {@code new} expression that the given tree might
   * evaluate to: the tree itself, or one within a branch of a conditional expression, a {@linkplain
   * #switchResults result} of a {@code switch} expression, or the right-hand side of an assignment
   * expression.
   *
   * @param tree an expression tree
   * @param values the list to which to add the expressions; is side-effected by this method
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   */
  private static void addNewObjects(
      ExpressionTree tree, List<JavaExpression> values, TypeMirror thisType) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (stripped instanceof NewClassTree || stripped instanceof NewArrayTree) {
      values.add(locationFromTree(stripped, thisType));
    } else if (stripped instanceof ConditionalExpressionTree conditional) {
      addNewObjects(conditional.getTrueExpression(), values, thisType);
      addNewObjects(conditional.getFalseExpression(), values, thisType);
    } else if (stripped instanceof AssignmentTree assignment) {
      addNewObjects(assignment.getExpression(), values, thisType);
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        addNewObjects(result, values, thisType);
      }
    }
  }

  /**
   * Adds to {@code values} expressions that stand for the elements that an enhanced {@code for}
   * loop assigns to its variable. They are suitable only for {@link
   * #mightBeObjectUnderConstruction} and {@link #addArrayVariables}.
   *
   * <p>For a loop over an array, they are accesses to elements of the array, at an unknown index.
   *
   * <p>For a loop over an {@code Iterable}, no expression denotes an element. The elements are
   * treated like the result of a method call on the {@code Iterable}: if the type of the loop
   * variable is a supertype or a subtype of the class being constructed, an element might be the
   * {@code Iterable} itself or, if the {@code Iterable} is the result of a method call such as
   * {@code List.of(this)}, the receiver or an argument of that call. The contents of a collection
   * that a variable holds are not tracked, so a loop over {@code list} is not known to yield the
   * object under construction after {@code list.add(this)} or {@code List<Inner> list =
   * List.of(this)}.
   *
   * @param iterated the expression that the loop iterates over
   * @param variableType the type of the loop variable
   * @param values the list to which to add the expressions; is side-effected by this method
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param types the type utilities
   */
  private static void addIteratedValues(
      ExpressionTree iterated,
      TypeMirror variableType,
      List<JavaExpression> values,
      TypeMirror thisType,
      Types types) {
    List<JavaExpression> iteratedValues = new ArrayList<>(1);
    addPossibleValuesAndNewObjects(iterated, iteratedValues, thisType);
    if (TreeUtils.typeOf(iterated) instanceof ArrayType arrayType) {
      JavaExpression index = new Unknown(types.getPrimitiveType(TypeKind.INT));
      for (JavaExpression array : iteratedValues) {
        values.add(new ArrayAccess(arrayType.getComponentType(), array, index));
      }
    } else if (mightHoldInstanceOf(variableType, thisType, types)) {
      for (JavaExpression iterable : iteratedValues) {
        values.add(iterable);
        if (iterable instanceof MethodCall methodCall) {
          JavaExpression receiver = methodCall.getReceiver();
          values.add(receiver instanceof SuperReference ? new ThisReference(thisType) : receiver);
          values.addAll(methodCall.getArguments());
        }
      }
    }
  }

  /**
   * Returns true if the given type (or, for an array, its innermost component type) is a supertype
   * or a subtype of the given class, disregarding type arguments.
   *
   * @param type a type
   * @param classType the type of a class
   * @param types the type utilities
   * @return true if {@code type}, or its innermost component type, is a supertype or a subtype of
   *     {@code classType}
   */
  private static boolean mightHoldInstanceOf(TypeMirror type, TypeMirror classType, Types types) {
    TypeMirror innermostType =
        type instanceof ArrayType arrayType
            ? TypesUtils.getInnermostComponentType(arrayType)
            : type;
    TypeMirror erasedType = types.erasure(innermostType);
    TypeMirror erasedClassType = types.erasure(classType);
    return types.isSubtype(erasedClassType, erasedType)
        || types.isSubtype(erasedType, erasedClassType);
  }

  /**
   * Returns true if a variable of the given type might hold an array. That is so for an array type;
   * for {@code Object}, {@code Cloneable}, and {@code Serializable}, which are the supertypes of
   * every array type (JLS 4.10.3); and for a type variable, wildcard, or intersection type whose
   * erasure is one of those.
   *
   * @param type a type
   * @param types the type utilities
   * @return true if a variable of type {@code type} might hold an array
   */
  private static boolean mightHoldArray(TypeMirror type, Types types) {
    return switch (type.getKind()) {
      case ARRAY -> true;
      case DECLARED, TYPEVAR, WILDCARD, INTERSECTION ->
          // The component type is irrelevant.
          types.isSubtype(
              types.getArrayType(types.getPrimitiveType(TypeKind.INT)), types.erasure(type));
      default -> false;
    };
  }

  /**
   * Given an expression whose value might be an array into which the constructor stores the object
   * under construction, adds to {@code storedThrough} each local variable, formal parameter, and
   * field through which the expression obtains that array. Does nothing if the expression's value
   * {@linkplain #mightHoldArray cannot be} an array. For example, adds {@code a} for {@code a} and
   * for {@code a[0]}, and adds {@code f} for {@code x.f}. If {@code inNestedArray} is true, also
   * adds {@code a} for {@code new Inner[][] {a}}. Adds nothing for a method call.
   *
   * <p>Also adds a variable to {@code storedInNestedArray} if the object might be stored into an
   * array that is an element of the variable's array, as for {@code a[0]}.
   *
   * @param expr an expression
   * @param inNestedArray true if the object might be stored into an array that is an element of the
   *     value of {@code expr}; false if it is stored only into the value of {@code expr} itself
   * @param storedThrough the variables through which the constructor might store the object into an
   *     array; is side-effected by this method
   * @param storedInNestedArray the subset of {@code storedThrough} through which the constructor
   *     might store the object into an array that is an element of another array; is side-effected
   *     by this method
   * @param types the type utilities
   * @return true if {@code storedThrough} or {@code storedInNestedArray} changed
   */
  private static boolean addArrayVariables(
      JavaExpression expr,
      boolean inNestedArray,
      Set<VariableElement> storedThrough,
      Set<VariableElement> storedInNestedArray,
      Types types) {
    if (!mightHoldArray(expr.getType(), types)) {
      return false;
    }
    VariableElement variable = null;
    if (expr instanceof LocalVariable localVariable) {
      variable = localVariable.getElement();
    } else if (expr instanceof FieldAccess fieldAccess) {
      variable = fieldAccess.getField();
    }
    if (variable != null) {
      boolean variableChanged = storedThrough.add(variable);
      if (inNestedArray) {
        variableChanged |= storedInNestedArray.add(variable);
      }
      return variableChanged;
    }
    if (expr instanceof ArrayAccess arrayAccess) {
      // The value of `expr` is an element of the array.
      return addArrayVariables(
          arrayAccess.getArray(), true, storedThrough, storedInNestedArray, types);
    }
    List<JavaExpression> parts;
    if (expr instanceof ArrayCreation arrayCreation) {
      if (!inNestedArray) {
        // The object is stored into the new array, not into an array that is an element of it.
        return false;
      }
      parts = arrayCreation.getInitializers();
    } else if (expr instanceof UnknownAlternatives unknown) {
      parts = unknown.possibleValues;
    } else {
      return false;
    }
    boolean changed = false;
    for (JavaExpression part : parts) {
      changed |= addArrayVariables(part, inNestedArray, storedThrough, storedInNestedArray, types);
    }
    return changed;
  }

  /**
   * Returns true if the given expression is {@code this}, which in a constructor is the object
   * under construction, or one of the given local variables. The {@code this} of a local or
   * anonymous class that the constructor declares is a different object.
   *
   * @param expr an expression
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param aliases local variables that hold the object under construction
   * @return true if {@code expr} is {@code this} or one of {@code aliases}
   */
  private static boolean isObjectUnderConstruction(
      JavaExpression expr, TypeMirror thisType, Set<VariableElement> aliases) {
    if (expr instanceof ThisReference thisReference) {
      // This is false for the `this` of a local or anonymous class that the constructor declares,
      // whose type is that class.
      return denotesThis(thisReference, thisType);
    }
    return expr instanceof LocalVariable localVariable
        && aliases.contains(localVariable.getElement());
  }

  /**
   * Returns true if the given expression {@linkplain #isObjectUnderConstruction is the object under
   * construction}, is a method call that might return it, as {@code self()} does if its body is
   * {@code return this;}, is an expression such as {@code flag ? this : p} one of whose {@linkplain
   * UnknownAlternatives possible values} might be it, is a field in {@code aliases}, is a new array
   * that might hold it, as in {@code new Inner[] {this}}, or is an element of an array that might
   * hold it.
   *
   * <p>A method call might return the object under construction, or an array that holds it, if its
   * receiver or an argument might be that object and if its type (or, for an array, its innermost
   * component type) is a supertype or a subtype of the class being constructed. This is a
   * heuristic. It does not consider an object that the call reaches through a field, nor a call
   * whose type is an interface that only a subclass of the class being constructed implements.
   *
   * <p>An array is known to hold the object only through the variable that the constructor uses to
   * store it there, and through variables that are related to that variable by assignments. For
   * example, after {@code Inner[] b = a; b[0] = this;}, this method returns true for both {@code a}
   * and {@code b}. It does not relate {@code b} to an array that a method call returns, as in
   * {@code Inner[] b = getInners();}.
   *
   * @param expr an expression
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param aliases variables that might hold the object under construction or an array that holds
   *     it
   * @param types the type utilities
   * @return true if {@code expr} might evaluate to the object under construction or to an array
   *     that holds it
   */
  private static boolean mightBeObjectUnderConstruction(
      JavaExpression expr, TypeMirror thisType, Set<VariableElement> aliases, Types types) {
    if (expr instanceof UnknownAlternatives unknown) {
      return anyMightBeObjectUnderConstruction(unknown.possibleValues, thisType, aliases, types);
    }
    if (expr instanceof ArrayCreation arrayCreation) {
      return anyMightBeObjectUnderConstruction(
          arrayCreation.getInitializers(), thisType, aliases, types);
    }
    if (expr instanceof ArrayAccess arrayAccess) {
      return mightBeObjectUnderConstruction(arrayAccess.getArray(), thisType, aliases, types);
    }
    if (expr instanceof FieldAccess fieldAccess) {
      return aliases.contains(fieldAccess.getField());
    }
    if (!(expr instanceof MethodCall methodCall)) {
      return isObjectUnderConstruction(expr, thisType, aliases);
    }
    if (!mightHoldInstanceOf(methodCall.getType(), thisType, types)) {
      return false;
    }
    if (methodCall.getReceiver() instanceof SuperReference
        || mightBeObjectUnderConstruction(methodCall.getReceiver(), thisType, aliases, types)) {
      return true;
    }
    return anyMightBeObjectUnderConstruction(methodCall.getArguments(), thisType, aliases, types);
  }

  /**
   * Returns true if {@link #mightBeObjectUnderConstruction} returns true for any of the given
   * expressions.
   *
   * @param exprs expressions
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param aliases variables that might hold the object under construction or an array that holds
   *     it
   * @param types the type utilities
   * @return true if any of {@code exprs} might evaluate to the object under construction or to an
   *     array that holds it
   */
  private static boolean anyMightBeObjectUnderConstruction(
      List<JavaExpression> exprs, TypeMirror thisType, Set<VariableElement> aliases, Types types) {
    for (JavaExpression expr : exprs) {
      if (mightBeObjectUnderConstruction(expr, thisType, aliases, types)) {
        return true;
      }
    }
    return false;
  }

  /**
   * An unknown expression that evaluates to one of several known values, such as {@code flag ? this
   * : p}. No single {@link JavaExpression} denotes its value, so it is treated like any other
   * {@link Unknown}, except by {@link #mightBeObjectUnderConstruction}.
   */
  private static final class UnknownAlternatives extends Unknown {

    /**
     * The values that the expression might evaluate to, other than {@code null}; see {@link
     * #addPossibleValues}.
     */
    final List<JavaExpression> possibleValues;

    /**
     * Creates an UnknownAlternatives.
     *
     * @param tree the expression
     * @param possibleValues the values that the expression might evaluate to, other than {@code
     *     null}
     */
    UnknownAlternatives(ExpressionTree tree, List<JavaExpression> possibleValues) {
      super(tree);
      this.possibleValues = possibleValues;
    }

    @SuppressWarnings("unchecked") // generic cast
    @Override
    public <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz) {
      // `containsUnknown()` must return true for this, but `Unknown` compares classes exactly.
      return clazz == Unknown.class ? (T) this : super.containedOfClass(clazz);
    }
  }

  /**
   * Returns the given receiver of a call, with a local variable that always holds the object under
   * construction replaced by {@code this}, as {@code alias} is after {@code Inner alias = this;}.
   *
   * <p>A call on the object under construction may modify its enclosing instances, which existed
   * before the call and which a constructor's implicit permission to modify {@code this} does not
   * cover. The checking of a call distinguishes such a receiver only if it is written as {@code
   * this}; see {@link #atCallSite}. So the alias is replaced. A local variable or a method call
   * that might evaluate to either the object under construction or another object is replaced by an
   * unknown expression if that object might have an enclosing instance: no single expression stands
   * for both objects, and the alias's permission to be modified does not extend to the enclosing
   * instance. {@link #receiverForEffect} uses the original receiver anyway for an effect that
   * reaches no enclosing instance.
   *
   * @param receiver the receiver of a call
   * @return the receiver, with an alias of the object under construction resolved
   */
  private JavaExpression resolveObjectUnderConstruction(JavaExpression receiver) {
    if (thisCoversEnclosingInstances
        || receiver instanceof ThisReference
        || !mightBeObjectUnderConstruction(
            receiver, thisType, constructionAliases.variables(), checker.getTypeUtils())) {
      return receiver;
    }
    if (receiver instanceof LocalVariable localVariable
        && objectUnderConstructionAliases.getOrDefault(localVariable.getElement(), false)) {
      return new ThisReference(thisType);
    }
    for (TypeElement c = TypesUtils.getTypeElement(thisType);
        c != null;
        c = TypesUtils.getTypeElement(c.getSuperclass())) {
      if (c.getNestingKind() != NestingKind.TOP_LEVEL && !ElementUtils.isStatic(c)) {
        // The object under construction might have an enclosing instance.
        return new Unknown(receiver.getType(), receiver.toString());
      }
    }
    return receiver;
  }

  /**
   * Returns the receiver with which to viewpoint-adapt the given expression from a callee's {@link
   * SideEffectsOnly} annotation.
   *
   * <p>This is usually {@code resolvedReceiver}. But if {@link #resolveObjectUnderConstruction}
   * replaced a local variable or a method call that might evaluate to either the object under
   * construction or another object by an unknown expression, the original receiver is used for an
   * expression that reaches no enclosing instance, such as {@code this.count}: it denotes the
   * receiver, whichever object that is. The unknown expression is used for the callee's own {@code
   * this}, which covers the callee's enclosing instances, and for an expression that mentions an
   * enclosing instance, such as {@code Outer.this}.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of the call
   * @param resolvedReceiver the result of {@link #resolveObjectUnderConstruction} for {@code
   *     receiver}
   * @return the receiver with which to viewpoint-adapt {@code atDeclaration}
   */
  private static JavaExpression receiverForEffect(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      JavaExpression receiver,
      JavaExpression resolvedReceiver) {
    if (resolvedReceiver instanceof Unknown
        && !(atDeclaration instanceof ThisReference)
        && !mentionsEnclosingInstance(atDeclaration, calleeThisType)) {
      return receiver;
    }
    return resolvedReceiver;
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
            false,
            explicitCall,
            checker,
            assumeSideEffectFree,
            assumePureGetters,
            constructorElt,
            thisClassOf(statement));
    if (explicitCall == null) {
      // The call runs before the instance initializers and the constructor's body.
      int call = scanner.numCalls;
      scanner.checkImplicitSuperCall(methodTree, constructorElt);
      if (scanner.numCalls > call) {
        scanner.initialConstructorCall = call;
      }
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
            true,
            null,
            checker,
            assumeSideEffectFree,
            assumePureGetters,
            null,
            thisClassOf(statement));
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
    for (SideEffect sideEffect : sideEffects) {
      if (sideEffect.callAssignmentTarget() != null) {
        callAssignments.add(sideEffect);
      }
    }
    initSideEffectsOnlyLocals();
    // This and `localsWithNonFreshContents` are computed after `sideEffectsOnlyLocals`,
    // `constructionAliases`, and the assignments, including those that callees might perform, which
    // determine whether the annotation permits modifying a value.
    freshOrPermittedLocals.addAll(freshOrPermittedLocals(localAssignments, freshOrImmutableLocals));
    // A local variable that might hold a value that cannot be modified is as good as a fresh one
    // for
    // determining what the contents of an object might hold: such a value has no contents, and it
    // cannot be modified.
    localsWithNonFreshContents.addAll(
        localsWithNonFreshContents(
            localAssignments, freshOrImmutableLocals, freshOrPermittedLocals));
    // The calls for which `purity.unknown.sideeffectsonly` is reported here.  Their side effects
    // are not checked, just as for a call for which that error is reported during the scan.
    Set<Integer> unknownCalls = new HashSet<>(0);
    for (NewEnclosingInstanceCall c : newEnclosingInstanceCalls) {
      int callIfSingleExecution = c.singleExecutionSite() == null ? -1 : c.call();
      if (!newEnclosingInstanceContentsArePermitted(c.creation(), callIfSingleExecution)) {
        checker.reportErrorOnce(
            c.node(),
            "purity.unknown.sideeffectsonly",
            ElementUtils.getSimpleDescription(c.invokedElem()));
        unknownCalls.add(c.call());
      }
    }
    for (SideEffect sideEffect : sideEffects) {
      if (unknownCalls.contains(sideEffect.call())) {
        continue;
      }
      NewClassTree creation = newObjectContents.get(sideEffect);
      if (creation != null) {
        List<JavaExpression> contents = new ArrayList<>(0);
        addUnpermittedContents(creation, sideEffect, contents);
        for (JavaExpression content : contents) {
          checker.reportErrorOnce(
              sideEffect.tree(), "purity.incorrect.sideeffectsonly", methodName, content);
        }
        continue;
      }
      BooleanSupplier cleanArrayArgumentTest = cleanArrayArgumentTests.get(sideEffect);
      if (cleanArrayArgumentTest != null && cleanArrayArgumentTest.getAsBoolean()) {
        // The call modifies only an array that the call site creates and whose elements are all
        // fresh or permitted.
        continue;
      }
      boolean disallowed =
          sideEffect.isAssignmentTarget()
              ? isDisallowedAssignmentTarget(sideEffect)
              : isDisallowedSideEffectedExpression(sideEffect);
      if (disallowed) {
        checker.reportErrorOnce(
            sideEffect.tree(), "purity.incorrect.sideeffectsonly", methodName, sideEffect.expr());
      }
    }
  }

  /**
   * Returns the JavaExpression for {@code tree}, rewritten by {@link
   * #superToThisExceptCallReceivers(JavaExpression, TypeMirror)}. The constructor rewrites the
   * expressions of the {@link SideEffectsOnly} annotation of the method being checked in the same
   * way, so that this class can compare them with the result.
   *
   * <p>The implicit receiver of an unqualified instance field, as in {@code counter}, or of an
   * unqualified call to an instance method is the innermost lexically enclosing instance of whose
   * class the field or method is a member (see {@link
   * LocalAssignmentScanner#implicitReceiverType}). For example, if a non-static class {@code Inner}
   * is nested in {@code Outer} and extends it, then within {@code Inner}, the result for {@code
   * counter}, where {@code Inner} inherits {@code counter} from {@code Outer}, is {@code
   * this.counter}; it is not {@code Outer.this.counter}. By contrast, {@link
   * JavaExpression#fromTree} gives the field a {@link ThisReference} whose type is the class that
   * declares the field, which cannot be distinguished from {@code Outer.this}. This method
   * determines the receiver for each field and call that is {@code tree} itself or is an array, an
   * index, a receiver, an argument, an operand of a unary or binary operator such as {@code +}, or
   * a dimension or element of a {@code new} expression for an array within it. For example, the
   * result for {@code pick(index + 1)} differs from the result for {@code pick(Outer.this.index +
   * 1)}.
   *
   * <p>A reference cast is removed from {@code tree} and from each such array, index, receiver,
   * argument, and operand, as in {@code (Node) o} or {@code ((Node) o).next}. A cast between
   * reference types does not change which object its operand denotes, so the result denotes the
   * same value as {@code tree} does if {@code tree} evaluates normally. ({@link
   * JavaExpression#fromTree} would make the cast an unknown expression.)
   *
   * <p>The result for a conditional expression, a {@code switch} expression, or an assignment
   * expression is an {@link UnknownAlternatives}, which records the values that the expression
   * might evaluate to. But if the expression is of primitive type, the result is an ordinary {@link
   * Unknown}.
   *
   * @param tree an expression tree
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   * @return the JavaExpression for the tree, written in terms of {@code this} rather than {@code
   *     super} except where {@code super} is the receiver of a method call
   */
  protected static JavaExpression expressionFromTree(ExpressionTree tree, TypeMirror thisType) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (t instanceof ArrayAccessTree arrayAccess) {
      return new ArrayAccess(
          TreeUtils.typeOf(arrayAccess),
          expressionFromTree(arrayAccess.getExpression(), thisType),
          expressionFromTree(arrayAccess.getIndex(), thisType));
    }
    if (t instanceof MemberSelectTree memberSelect && isInstanceFieldAccess(memberSelect)) {
      ThisReference qualifiedSuper = qualifiedSuperAsThis(memberSelect.getExpression());
      return new FieldAccess(
          qualifiedSuper != null
              ? qualifiedSuper
              : expressionFromTree(memberSelect.getExpression(), thisType),
          TreeUtils.typeOf(memberSelect),
          (VariableElement) TreeUtils.elementFromUse(memberSelect));
    }
    if (t instanceof IdentifierTree identifier
        && !identifier.getName().contentEquals("this")
        && !identifier.getName().contentEquals("super")
        && TreeUtils.elementFromUse(identifier) instanceof VariableElement field
        && field.getKind() == ElementKind.FIELD
        && !ElementUtils.isStatic(field)) {
      TypeMirror receiverType = LocalAssignmentScanner.implicitReceiverType(field, thisType);
      if (receiverType != null) {
        return new FieldAccess(
            new ThisReference(receiverType), TreeUtils.typeOf(identifier), field);
      }
    }
    if (t instanceof MethodInvocationTree invocation) {
      // The call is built here, rather than by `JavaExpression.fromTree`, which would convert the
      // receiver and the arguments only for them to be converted again by this method.  For nested
      // calls, that would take time quadratic in the nesting depth.
      ExecutableElement method = TreeUtils.elementFromUse(invocation);
      ExpressionTree receiverTree = TreeUtils.getReceiverTree(invocation);
      JavaExpression receiver;
      if (ElementUtils.isStatic(method)) {
        // As in `JavaExpression.fromTree`, the receiver is the class that declares the method.
        TypeElement declaringClass = ElementUtils.enclosingTypeElement(method);
        assert declaringClass != null : "@AssumeAssertion(nullness): a method is in a class";
        receiver = new ClassName(declaringClass.asType());
      } else if (receiverTree instanceof IdentifierTree identifier
          && identifier.getName().contentEquals("super")) {
        // A `super` receiver is retained, because the call does not dispatch virtually.
        receiver = new SuperReference(thisType);
      } else if (receiverTree != null) {
        ThisReference qualifiedSuper = qualifiedSuperAsThis(receiverTree);
        receiver =
            qualifiedSuper == null
                ? expressionFromTree(receiverTree, thisType)
                : qualifiedSuperReceiver(receiverTree, qualifiedSuper, method, thisType);
      } else {
        receiver = callSiteReceiver(invocation, method, thisType);
      }
      List<JavaExpression> arguments =
          CollectionsP.mapList(arg -> expressionFromTree(arg, thisType), invocation.getArguments());
      return new MethodCall(TreeUtils.typeOf(invocation), method, receiver, arguments);
    }
    if (t instanceof ConditionalExpressionTree
        || t instanceof SwitchExpressionTree
        || t instanceof AssignmentTree) {
      if (TreeUtils.typeOf(t).getKind().isPrimitive()) {
        // The value is not an object, so its alternatives are irrelevant.
        return new Unknown(t);
      }
      List<JavaExpression> possibleValues = new ArrayList<>(2);
      addPossibleValues(t, possibleValues, thisType);
      return new UnknownAlternatives(t, possibleValues);
    }
    // The operands of an operator are converted by this method, so that an implicit receiver in an
    // operand, as in `index + 1`, is determined as it is elsewhere.
    if (t instanceof BinaryTree binary) {
      return new BinaryOperation(
          TreeUtils.typeOf(binary),
          binary.getKind(),
          expressionFromTree(binary.getLeftOperand(), thisType),
          expressionFromTree(binary.getRightOperand(), thisType));
    }
    if (t instanceof UnaryTree unary) {
      JavaExpression operand = expressionFromTree(unary.getExpression(), thisType);
      TypeMirror type = TreeUtils.typeOf(unary);
      // As in `JavaExpression.fromTree`, a unary plus that does not change the type is omitted.
      if (unary.getKind() == Tree.Kind.UNARY_PLUS
          && type.getKind() == operand.getType().getKind()) {
        return operand;
      }
      return new UnaryOperation(type, unary.getKind(), operand);
    }
    // The dimensions and the elements are converted by this method, so that an implicit receiver in
    // one of them, as in `new Node[] {node}`, is determined as it is elsewhere.
    if (t instanceof NewArrayTree newArray) {
      List<@Nullable JavaExpression> dimensions = new ArrayList<>(1);
      if (newArray.getDimensions() != null) {
        for (ExpressionTree dimension : newArray.getDimensions()) {
          dimensions.add(expressionFromTree(dimension, thisType));
        }
      }
      List<JavaExpression> initializers = new ArrayList<>(1);
      if (newArray.getInitializers() != null) {
        for (ExpressionTree initializer : newArray.getInitializers()) {
          initializers.add(expressionFromTree(initializer, thisType));
        }
      }
      return new ArrayCreation(TreeUtils.typeOf(newArray), dimensions, initializers);
    }
    return superToThisExceptCallReceivers(JavaExpression.fromTree(t), thisType);
  }

  /**
   * If the given tree is a qualified {@code super}, as in {@code Outer.super}, and it is the
   * receiver of a field access or a method call, returns the object that it denotes: {@code
   * Outer.this}. If the qualifier is an interface, as in {@code Iface.super}, that object is {@code
   * this}. Otherwise, returns null.
   *
   * <p>{@code Outer.super.f} is the field {@code f} of the lexically enclosing instance {@code
   * Outer.this}, accessed as a member of the superclass of {@code Outer} (JLS 15.11.2). Do not use
   * this to represent the value of a method call: {@code Outer.super.m()} does not dispatch
   * virtually, so its value might differ from that of {@code Outer.this.m()}. {@link
   * #callSiteReceiver} uses this to determine which object a method call might modify.
   *
   * @param receiverTree the receiver of a field access or a method call
   * @return {@code Outer.this} if {@code receiverTree} is {@code Outer.super}, or null
   */
  private static @Nullable ThisReference qualifiedSuperAsThis(ExpressionTree receiverTree) {
    if (TreeUtils.withoutParens(receiverTree) instanceof MemberSelectTree qualifiedSuper
        && qualifiedSuper.getIdentifier().contentEquals("super")) {
      return new ThisReference(TreeUtils.typeOf(qualifiedSuper.getExpression()));
    }
    return null;
  }

  /**
   * Returns an expression for the receiver of a method call whose receiver is a qualified {@code
   * super}, for use in an expression that represents the value of the call. Such a call does not
   * dispatch virtually, so its value might differ from that of a call on the same object.
   *
   * <ul>
   *   <li>If the qualifier is an interface or the class of {@code this}, then the receiver is the
   *       current instance, and the result is an unqualified {@code super}.
   *   <li>Otherwise, the receiver is an enclosing instance. If no method can override the invoked
   *       one, then dispatch does not matter, and the result is the enclosing instance, such as
   *       {@code Outer.this}.
   *   <li>Otherwise, no {@link JavaExpression} represents the receiver, and the result is an {@link
   *       Unknown}.
   * </ul>
   *
   * @param receiverTree the receiver of the call, such as {@code Outer.super}
   * @param qualifiedSuper the result of {@link #qualifiedSuperAsThis} for {@code receiverTree}
   * @param method the invoked method
   * @param thisType the type of {@code this} in the code that contains the call
   * @return an expression for the receiver of the call
   */
  private static JavaExpression qualifiedSuperReceiver(
      ExpressionTree receiverTree,
      ThisReference qualifiedSuper,
      ExecutableElement method,
      TypeMirror thisType) {
    TypeElement qualifier = TypesUtils.getTypeElement(qualifiedSuper.getType());
    if ((qualifier != null && qualifier.getKind().isInterface())
        || isSameClass(qualifiedSuper.getType(), thisType)) {
      return new SuperReference(thisType);
    }
    Set<Modifier> modifiers = method.getModifiers();
    if (modifiers.contains(Modifier.FINAL) || modifiers.contains(Modifier.PRIVATE)) {
      return qualifiedSuper;
    }
    return new Unknown(receiverTree);
  }

  /**
   * Returns {@code expr} rewritten by {@link JavaExpression#superToThisExceptCallReceivers}, with
   * each {@link ThisReference} that replaces an unqualified {@code super} given the type {@code
   * thisType}.
   *
   * <p>An unqualified {@code super} denotes the current instance, but its type is the superclass.
   * {@link JavaExpression#superToThisExceptCallReceivers} gives the resulting {@link ThisReference}
   * that type, so if a non-static class {@code Inner} is nested in {@code Outer} and extends it,
   * then {@link #sameInstance} cannot distinguish the result for {@code super} from {@code
   * Outer.this}. For example, the result for {@code super.counter} is {@code this.counter}, where
   * {@code this} has type {@code Inner}, and it does not denote the same location as {@code
   * Outer.this.counter}.
   *
   * @param expr an expression
   * @param thisType the type of {@code this} in the code that contains {@code expr}
   * @return the expression, with every use of {@code super} other than as the receiver of a method
   *     call replaced by {@code this} of type {@code thisType}
   */
  public static JavaExpression superToThisExceptCallReceivers(
      JavaExpression expr, TypeMirror thisType) {
    if (!expr.containsOfClass(SuperReference.class)) {
      return expr;
    }
    JavaExpression retyped =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitSuperReference(SuperReference superExpr, Void unused) {
            return new SuperReference(thisType);
          }
        }.convert(expr);
    return JavaExpression.superToThisExceptCallReceivers(retyped);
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
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}: the class that
   *     declares the annotated method
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the rewritten expression, or null if it cannot be viewpoint-adapted
   */
  protected @Nullable JavaExpression normalizeCalleeSideEffectsOnlyExpression(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      Tree node,
      ExecutableElement invokedElem) {
    JavaExpression result = superToThisExceptCallReceivers(atDeclaration, calleeThisType);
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
   * Returns true if the given call is a {@code this()} or {@code super()} call, without arguments,
   * that is the first statement of the constructor being checked. Such a call runs before every
   * assignment in the constructor and in the instance initializers. If the call has a qualifier, as
   * in {@code owner.super()}, then the qualifier must be a variable or a chain of field accesses,
   * possibly with reference casts, because evaluating any other qualifier might perform an
   * assignment before the call.
   *
   * @param node a method call
   * @return true if {@code node} is a constructor call before which the constructor being checked
   *     runs no other code
   */
  private boolean isInitialConstructorCall(MethodInvocationTree node) {
    if (constructorBeingChecked == null
        || !node.equals(explicitConstructorCall)
        || !node.getArguments().isEmpty()) {
      return false;
    }
    if (node.getMethodSelect() instanceof MemberSelectTree select) {
      ExpressionTree qualifier = TreeUtils.withoutParensOrReferenceCasts(select.getExpression());
      while (qualifier instanceof MemberSelectTree qualifierSelect) {
        qualifier = TreeUtils.withoutParensOrReferenceCasts(qualifierSelect.getExpression());
      }
      if (!(qualifier instanceof IdentifierTree)) {
        return false;
      }
    }
    return checker.getTypeFactory().declarationFromElement(constructorBeingChecked)
            instanceof MethodTree constructorTree
        && constructorTree.getBody().getStatements().get(0)
            instanceof ExpressionStatementTree firstStatement
        && node.equals(firstStatement.getExpression());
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
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return;
    }

    // The callee modifies at most the expressions listed in its own `@SideEffectsOnly` annotation.
    int call = numCalls++;
    if (isInitialConstructorCall(node)) {
      initialConstructorCall = call;
    }
    sideEffects.addAll(
        calleeSideEffectedExpressions(node, invokedElem, seOnlyExpressionStrings, call));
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
   * Returns the side effects that the invoked method is permitted to perform: one for each
   * argument/element of its {@link SideEffectsOnly} annotation, viewpoint-adapted to the given call
   * site.
   *
   * <p>An expression that denotes an object that {@linkplain #isNewObjectTree the call site
   * allocates} is omitted from the result, but the enclosing instances of such an object, or of an
   * object that a local variable in {@link #freshLocals} holds, are included; see {@link
   * #enclosingInstancesOfFreshValue}. If the receiver is such an object, an expression that names
   * an enclosing instance of the callee's class, such as {@code Outer.this}, is written in terms of
   * the enclosing instance that the object's creation determined; see {@link #atFreshReceiver}.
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
    // The receiver and arguments are normalized as `expressionFromTree` normalizes the caller's own
    // expressions.  At a call of the form `super.m()`, the receiver `super` becomes `this`, which
    // denotes the same object; every call on the callee's `this` dispatches virtually, and so does
    // the corresponding call on the caller's `this`.  A call such as `super.pick()` that the caller
    // writes in an argument keeps its `super`, because it dispatches directly.
    // (`normalizeCalleeSideEffectsOnlyExpression` rejects any `super` that the callee's annotation
    // itself contains.)
    //
    // The receiver and arguments are converted on first use, so that a call none of whose
    // expressions survives the new-object check below does no conversion.  Converting them
    // recurses into nested calls, and this method is called for each of those calls too.
    JavaExpression unresolvedReceiver = null;
    JavaExpression receiver = null;
    List<JavaExpression> arguments = null;
    // At a `this(...)` or `super(...)` call, the callee's own `this` is the object under
    // construction, not the qualifier of a qualified superclass constructor invocation such as
    // `(host.new Owner()).super()`.  The qualifier is the enclosing instance of the superclass
    // part, which `atCallSite` handles.
    ExpressionTree receiverTree =
        invokedElem.getKind() == ElementKind.CONSTRUCTOR ? null : TreeUtils.getReceiverTree(node);
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      // The method whose `@SideEffectsOnly` annotation contains the expressions.  It is the
      // invoked method, unless the invoked method inherits the annotation.
      ExecutableElement declaringMethod = entry.getKey();
      TypeMirror calleeThisType = declaringMethod.getEnclosingElement().asType();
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
        atDeclaration =
            normalizeCalleeSideEffectsOnlyExpression(
                atDeclaration, calleeThisType, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        NewClassTree newQualifier = newQualifierOfSuperCall(atDeclaration, node, invokedElem);
        if (newQualifier != null) {
          // The expression is the enclosing instance of the superclass part, which the call site
          // creates, as in `(new Owner()).super()`.  No caller can observe a modification of it.
          // An expression that is reached through it, such as `Owner.this.f`, gets no such
          // exemption, nor do the enclosing instances of the new object, nor the pre-existing
          // values
          // that its constructor might have stored in it, as in `(new Owner(n)).super()`; `report`
          // checks the latter.
          List<JavaExpression> reachedThroughQualifier =
              enclosingInstancesOfFreshValue(newQualifier, null, node, invokedElem);
          if (reachedThroughQualifier == null) {
            // The error has been reported.
            return Collections.emptyList();
          }
          result.addAll(enclosingInstanceSideEffects(reachedThroughQualifier, node, call));
          result.addAll(
              newObjectContentsSideEffects(newQualifier, node, call, singleExecutionSite(node)));
          continue;
        }
        ExpressionTree denotedTree =
            callSiteTree(
                atDeclaration, calleeThisType, invokedElem, receiverTree, node.getArguments());
        if (denotedTree != null && isNewObjectTree(denotedTree)) {
          // The expression denotes an object that this call site allocates, so no caller can
          // observe a modification of it.  The callee may still modify the object's enclosing
          // instances and the values that the object holds.
          List<JavaExpression> enclosing =
              enclosingInstancesOfFreshValue(denotedTree, null, node, invokedElem);
          if (enclosing == null) {
            // The error has been reported.
            return Collections.emptyList();
          }
          result.addAll(enclosingInstanceSideEffects(enclosing, node, call));
          result.addAll(
              newObjectContentsSideEffects(denotedTree, node, call, singleExecutionSite(node)));
          continue;
        }
        if (unresolvedReceiver == null || receiver == null || arguments == null) {
          unresolvedReceiver = callSiteReceiver(node, invokedElem, thisType);
          receiver = resolveObjectUnderConstruction(unresolvedReceiver);
          arguments = argumentsFromTrees(invokedElem, node, node.getArguments());
        }
        if (mentionsEnclosingInstance(atDeclaration, calleeThisType)) {
          // The receiver might be an object that the code being checked created, as in
          // `new Inner().bumpOuter()`.  Its enclosing instance is determined by its creation.
          List<NewClassTree> creations = freshReceiverCreations(receiverTree, receiver, node);
          if (creations != null) {
            List<SideEffect> atFreshReceiver =
                atFreshReceiver(
                    atDeclaration,
                    calleeThisType,
                    creations,
                    !(receiverTree != null && isNewObjectTree(receiverTree)),
                    arguments,
                    node,
                    invokedElem,
                    call,
                    singleExecutionSite(node));
            if (atFreshReceiver == null) {
              // The error has been reported.
              return Collections.emptyList();
            }
            result.addAll(atFreshReceiver);
            continue;
          }
        }
        JavaExpression atCallSite =
            atCallSite(
                atDeclaration,
                calleeThisType,
                receiverForEffect(atDeclaration, calleeThisType, unresolvedReceiver, receiver),
                arguments,
                node,
                invokedElem);
        if (atCallSite == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        SideEffect sideEffect =
            new SideEffect(
                node,
                atCallSite,
                false,
                call,
                callAssignmentTarget(atDeclaration, atCallSite, receiver, arguments),
                singleExecutionSite(node));
        result.add(sideEffect);
        recordCleanArrayArgumentTest(
            sideEffect,
            atDeclaration,
            invokedElem,
            node.getArguments(),
            TreeUtils.isVarargsCall(node));
        List<JavaExpression> enclosing =
            enclosingInstancesAtObjectUnderConstruction(
                atDeclaration, calleeThisType, receiver, arguments, node, invokedElem);
        if (enclosing == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(enclosingInstanceSideEffects(enclosing, node, call));
        enclosing = enclosingInstancesOfFreshValue(denotedTree, atCallSite, node, invokedElem);
        if (enclosing == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(enclosingInstanceSideEffects(enclosing, node, call));
      }
    }
    return result;
  }

  /**
   * Returns the side effects of a call that modifies the given enclosing instances, which the
   * callee's {@link SideEffectsOnly} annotation implicitly permits it to modify. A callee cannot
   * assign an enclosing instance, so no such side effect has a {@link
   * SideEffect#callAssignmentTarget}.
   *
   * @param enclosingInstances enclosing instances, written at the call site
   * @param node the call site, which is the leaf of the current path
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @return the side effects of the call that modify {@code enclosingInstances}
   */
  private List<SideEffect> enclosingInstanceSideEffects(
      List<JavaExpression> enclosingInstances, Tree node, int call) {
    return enclosingInstanceSideEffects(enclosingInstances, node, call, singleExecutionSite(node));
  }

  /**
   * Returns the side effects of a call that modifies the given enclosing instances, which the
   * callee's {@link SideEffectsOnly} annotation implicitly permits it to modify. A callee cannot
   * assign an enclosing instance, so no such side effect has a {@link
   * SideEffect#callAssignmentTarget}.
   *
   * @param enclosingInstances enclosing instances, written at the call site
   * @param node the call site
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @param singleExecutionSite {@code node}, if the call executes at most once per execution of the
   *     code being checked; otherwise null
   * @return the side effects of the call that modify {@code enclosingInstances}
   */
  private static List<SideEffect> enclosingInstanceSideEffects(
      List<JavaExpression> enclosingInstances,
      Tree node,
      int call,
      @Nullable Tree singleExecutionSite) {
    List<SideEffect> result = new ArrayList<>(enclosingInstances.size());
    for (JavaExpression enclosingInstance : enclosingInstances) {
      result.add(new SideEffect(node, enclosingInstance, false, call, null, singleExecutionSite));
    }
    return result;
  }

  /**
   * Returns the side effect of a call that modifies the values that a new object might hold, if the
   * given tree is a {@code new} expression for an object, possibly within parentheses and reference
   * casts. Otherwise, returns an empty list.
   *
   * <p>The result stands for all the values. {@link #report} determines them after the scan; see
   * {@link #newObjectContents}.
   *
   * @param valueTree the tree at the call site for the object that the callee may modify, or null
   * @param node the call site
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @param singleExecutionSite {@code node}, if the call executes at most once per execution of the
   *     code being checked; otherwise null
   * @return a list that contains at most one side effect, which is a key of {@link
   *     #newObjectContents}
   */
  private List<SideEffect> newObjectContentsSideEffects(
      @Nullable ExpressionTree valueTree, Tree node, int call, @Nullable Tree singleExecutionSite) {
    if (valueTree == null
        || !(TreeUtils.withoutParensOrReferenceCasts(valueTree) instanceof NewClassTree creation)) {
      return Collections.emptyList();
    }
    SideEffect sideEffect =
        new SideEffect(node, new Unknown(creation), false, call, null, singleExecutionSite);
    newObjectContents.put(sideEffect, creation);
    return Collections.singletonList(sideEffect);
  }

  /**
   * Returns the {@code new} expression that is the qualifier of the given superclass constructor
   * invocation, as in {@code (new Owner()).super()}, if the given expression denotes the qualifier:
   * the immediately enclosing instance, such as {@code Owner.this}, of the superclass. Otherwise,
   * returns null.
   *
   * @param atDeclaration an expression written at the declaration of the callee
   * @param node a method invocation, or a {@code this(...)} or {@code super(...)} call
   * @param invokedElem the invoked method or constructor
   * @return the {@code new} expression whose value {@code atDeclaration} denotes, or null
   */
  private static @Nullable NewClassTree newQualifierOfSuperCall(
      JavaExpression atDeclaration, MethodInvocationTree node, ExecutableElement invokedElem) {
    if (atDeclaration instanceof ThisReference enclosing
        && invokedElem.getKind() == ElementKind.CONSTRUCTOR
        && node.getMethodSelect() instanceof MemberSelectTree methodSelect
        && TreeUtils.withoutParensOrReferenceCasts(methodSelect.getExpression())
            instanceof NewClassTree qualifier
        && invokedElem.getEnclosingElement() instanceof TypeElement superclass
        && superclass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass
        && isSameClass(enclosing.getType(), immediatelyEnclosingClass.asType())) {
      return qualifier;
    }
    return null;
  }

  /**
   * Returns the enclosing instances, such as {@code Outer.this}, that a callee's {@link
   * SideEffectsOnly} expression implicitly permits the callee to modify, written at the call site,
   * if the expression denotes the object under construction at the call site; otherwise, returns an
   * empty list. Returns null, after reporting {@code purity.unknown.sideeffectsonly}, if one of
   * them cannot be written at the call site.
   *
   * <p>A method whose annotation lists {@code this} may modify each enclosing instance of its
   * class, because an enclosing instance is reached through {@code this}; see {@link
   * #containsAsReceiverSameInstances}. When a constructor calls such a method on the object under
   * construction, as in {@code bump()} or {@code this.bump()}, the receiver is permitted to be
   * modified, but its enclosing instances are not: they existed before the call. So each enclosing
   * instance must be checked separately. Likewise, a method whose annotation lists a formal
   * parameter may modify the enclosing instances of the object that the parameter denotes, so they
   * are checked if the corresponding argument is the object under construction, as in {@code
   * edit(this)} or {@code new Editor(this)}, or is a local variable that might hold it.
   *
   * <p>The callee's annotation might be declared in a supertype, such as a top-level interface,
   * whose {@code this} has no enclosing instance. The method that runs is that of the object under
   * construction, whose {@code this} covers the enclosing instances of the class being constructed.
   * Those are written in the constructor as they are in the callee's class. So are the enclosing
   * instances of the superclass parts of the object under construction, if they can be written in
   * the constructor; see {@link #superclassPartEnclosingInstances}. Those include the enclosing
   * instances of the class that declares the callee or that is the type of the formal parameter,
   * unless the call site casts {@code this} to a class that is not a supertype of the class being
   * constructed.
   *
   * <p>A call such as {@code super.bump()} is not an exception, even if the superclass has no
   * enclosing instance. The superclass's {@code bump} may call a method on {@code this} that the
   * class being constructed overrides, and the override may modify an enclosing instance.
   *
   * <p>The callee's class might be a member, local, or anonymous class; a class that is declared in
   * a static context has no enclosing instance. The result is empty if the code being checked is
   * not a constructor, if {@code atDeclaration} is none of the callee's own {@code this}, a formal
   * parameter, and an element of an array that the call site creates for a varargs formal
   * parameter, if {@code atDeclaration} is the callee's own {@code this} and the callee is a
   * constructor, or if the receiver or the argument that it denotes is neither the object under
   * construction nor an array that the call site creates to hold it. The result is also empty if
   * {@code atDeclaration} is a formal parameter and the call site creates an array for it, because
   * {@link #report} checks the elements of such an array.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of the call
   * @param arguments the arguments of the call
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor
   * @return the enclosing instances that the callee might modify and that must be checked
   *     separately, or null if one of them cannot be written at the call site
   */
  private @Nullable List<JavaExpression> enclosingInstancesAtObjectUnderConstruction(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      JavaExpression receiver,
      List<JavaExpression> arguments,
      Tree node,
      ExecutableElement invokedElem) {
    if (thisCoversEnclosingInstances) {
      return Collections.emptyList();
    }
    // The object at the call site that `atDeclaration` denotes in its entirety, and the declared
    // type of `atDeclaration` in the callee.
    JavaExpression denoted;
    TypeMirror declaredType;
    boolean isReceiver;
    if (atDeclaration instanceof ThisReference calleeThis
        && !isPossiblyEnclosingInstance(calleeThis.getType(), calleeThisType)) {
      if (invokedElem.getKind() == ElementKind.CONSTRUCTOR) {
        // The callee's own `this` is the object that the callee constructs.  At a `this(...)` or
        // `super(...)` call, that is the object under construction, whose enclosing instances are
        // handled by `atCallSite`; at a `new` expression, it is a new object.
        return Collections.emptyList();
      }
      denoted = receiver;
      declaredType = calleeThisType;
      isReceiver = true;
    } else if (atDeclaration instanceof FormalParameter formalParameter
        // `FormalParameter.getIndex` is 1-based.
        && formalParameter.getIndex() <= arguments.size()) {
      // A callee may modify the enclosing instances of an object that a formal parameter denotes,
      // as a callee may modify those of its receiver.  For example, `edit(this)`, where `edit` is
      // annotated `@SideEffectsOnly("#1")`, may modify `Outer.this`.
      denoted = arguments.get(formalParameter.getIndex() - 1);
      if (denoted instanceof ArrayCreation) {
        // The call site creates the array.  `report` checks the array's elements, including the
        // enclosing instances of an element that might be the object under construction; see
        // `isCleanArrayArgument`, `mightHoldNonFreshContents`, and `permitsModificationAsContent`.
        // If they are permitted, no error should be reported here.
        return Collections.emptyList();
      }
      declaredType = formalParameter.getType();
      isReceiver = false;
    } else if (atDeclaration instanceof ArrayAccess) {
      // The expression might denote an argument that the call site puts in a new array, as `#1[0]`
      // does at the call `editFirst(this)`, where `editFirst` has a varargs formal parameter.
      denoted =
          replaceThisAndParameters(
              atDeclaration, calleeThisType, receiver, UnaryOperator.identity(), arguments);
      declaredType = atDeclaration.getType();
      isReceiver = false;
    } else {
      return Collections.emptyList();
    }
    // A callee that may modify an array may also modify the objects in it, as a callee that is
    // annotated `@SideEffectsOnly("#1[0]")` may at the call `editRow(new Inner[][] {{this}})`.
    if (declaredType instanceof ArrayType declaredArrayType) {
      declaredType = TypesUtils.getInnermostComponentType(declaredArrayType);
    }
    if (!isReceiver
        && mightBeObjectUnderConstruction(
            denoted, thisType, constructionAliases.variables(), checker.getTypeUtils())) {
      // The argument might be the object under construction, as in `Inner alias = this;
      // edit(alias);` or `edit(self())`, or might be an array that holds it.  If the argument might
      // also be another object, the enclosing instances of that object need no separate check:
      // they
      // are reached through the expression that permits modification of that object.
      denoted = new ThisReference(thisType);
    }
    if (!(denoted instanceof ThisReference denotedThis)
        || isPossiblyEnclosingInstance(denotedThis.getType(), thisType)) {
      return Collections.emptyList();
    }
    List<JavaExpression> result = new ArrayList<>(1);
    List<TypeMirror> ownEnclosingTypes = new ArrayList<>(1);
    addEnclosingInstanceTypes(thisType, ownEnclosingTypes);
    for (TypeMirror enclosingType : ownEnclosingTypes) {
      result.add(new ThisReference(enclosingType));
    }
    // The object under construction also has the enclosing instances of its superclass parts,
    // which `this` covers too.
    List<JavaExpression> superclassEnclosing = superclassPartEnclosingInstances();
    if (superclassEnclosing == null) {
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return null;
    }
    result.addAll(superclassEnclosing);
    TypeElement declaredClass = TypesUtils.getTypeElement(declaredType);
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (declaredClass != null
        && thisClass != null
        && isSubclassOrSame(thisClass, declaredClass, new HashSet<>(4))) {
      // `result` already contains the enclosing instances of the `declaredClass` part of the object
      // under construction.
      return result;
    }
    // The declared type is not a supertype of the class being constructed, as when the call site
    // casts `this`, in `edit((Sub) this)` or `((Sub) this).m()`.
    if (!isReceiver) {
      // If the formal parameter's class has enclosing instances, they cannot be written here.
      List<TypeMirror> parameterEnclosingTypes = new ArrayList<>(0);
      addEnclosingInstanceTypes(declaredType, parameterEnclosingTypes);
      if (!parameterEnclosingTypes.isEmpty()) {
        checker.reportErrorOnce(
            node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
        return null;
      }
    } else {
      List<TypeMirror> calleeEnclosingTypes = new ArrayList<>(1);
      addEnclosingInstanceTypes(calleeThisType, calleeEnclosingTypes);
      for (TypeMirror enclosingType : calleeEnclosingTypes) {
        JavaExpression enclosingAtCallSite =
            atCallSite(
                new ThisReference(enclosingType),
                calleeThisType,
                receiver,
                arguments,
                node,
                invokedElem);
        if (enclosingAtCallSite == null) {
          // The error has been reported.
          return null;
        }
        result.add(enclosingAtCallSite);
      }
    }
    return result;
  }

  /**
   * Returns the enclosing instances of the superclass parts of the object under construction,
   * written in the constructor being checked, or null if one of them cannot be written there.
   *
   * <p>For example, if a top-level class {@code Child} extends {@code Owner.Parent}, which is an
   * inner class, then the constructor {@code Child(Owner owner) { owner.super(); ... }} gives the
   * {@code Parent} part of the object under construction the enclosing instance {@code owner}. A
   * method of {@code Child} that is annotated {@code @SideEffectsOnly("this")} may modify it.
   *
   * <p>The enclosing instances of the direct superclass are determined by the superclass
   * constructor invocation of the constructor being checked; see {@link
   * #enclosingInstanceAtSuperCall}. Each must denote the same object throughout the constructor. If
   * the constructor instead delegates to another constructor by {@code this(...)}, or if a farther
   * superclass has an enclosing instance, then they cannot be written in the constructor.
   *
   * @return the enclosing instances of the superclass parts of the object under construction, or
   *     null if one cannot be written in the constructor being checked
   */
  private @Nullable List<JavaExpression> superclassPartEnclosingInstances() {
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (thisClass == null || !(thisClass.getSuperclass() instanceof DeclaredType superclass)) {
      return Collections.emptyList();
    }
    TypeMirror fartherSuperclass = ((TypeElement) superclass.asElement()).getSuperclass();
    if (hasEnclosingInstance(fartherSuperclass)) {
      return null;
    }
    List<TypeMirror> superclassEnclosingTypes = new ArrayList<>(0);
    addEnclosingInstanceTypes(superclass, superclassEnclosingTypes);
    if (superclassEnclosingTypes.isEmpty()) {
      return Collections.emptyList();
    }
    if (explicitConstructorCall != null
        && TreeUtils.isThisConstructorCall(explicitConstructorCall)) {
      return null;
    }
    List<JavaExpression> result = new ArrayList<>(superclassEnclosingTypes.size());
    for (TypeMirror enclosingType : superclassEnclosingTypes) {
      ThisReference enclosing = new ThisReference(enclosingType);
      UnaryOperator<JavaExpression> enclosingInstance =
          enclosingInstanceAtSuperCall(enclosing, explicitConstructorCall, superclass);
      JavaExpression inConstructor =
          enclosingInstance == null ? null : enclosingInstance.apply(enclosing);
      if (inConstructor == null || !denotesSameObjectThroughout(inConstructor)) {
        return null;
      }
      result.add(inConstructor);
    }
    return result;
  }

  /**
   * Adds to {@code result} the types of the enclosing instances of an object of the given class,
   * innermost first, other than those that {@code result} already contains.
   *
   * @param classType the type of a class
   * @param result the list to add to
   */
  private void addEnclosingInstanceTypes(TypeMirror classType, List<TypeMirror> result) {
    Types types = checker.getTypeUtils();
    // A local or anonymous class is enclosed by a method, constructor, or initializer, which is
    // in turn enclosed by a class.  A static declaration has no enclosing instance, so neither does
    // anything declared within it; see `TypesUtils.hasEnclosingInstanceOfType`.
    for (Element e = TypesUtils.getTypeElement(classType);
        e != null && !ElementUtils.isStatic(e); ) {
      Element enclosing = e.getEnclosingElement();
      if (enclosing == null || enclosing.getKind() == ElementKind.PACKAGE) {
        break;
      }
      if (enclosing instanceof TypeElement enclosingClass) {
        TypeMirror enclosingType = enclosingClass.asType();
        boolean present = false;
        for (TypeMirror t : result) {
          if (types.isSameType(types.erasure(t), types.erasure(enclosingType))) {
            present = true;
            break;
          }
        }
        if (!present) {
          result.add(enclosingType);
        }
      }
      e = enclosing;
    }
  }

  /**
   * Returns true if an object of the given class has an enclosing instance, either for the class
   * itself or for one of its superclasses.
   *
   * @param classType the type of a class or interface
   * @return true if an object of the given class has an enclosing instance
   */
  private boolean hasEnclosingInstance(TypeMirror classType) {
    List<TypeMirror> enclosingTypes = new ArrayList<>(1);
    for (TypeMirror t = classType;
        t instanceof DeclaredType declaredType;
        t = ((TypeElement) declaredType.asElement()).getSuperclass()) {
      addEnclosingInstanceTypes(t, enclosingTypes);
      if (!enclosingTypes.isEmpty()) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the receiver of the given method or constructor invocation, as {@link
   * #expressionFromTree} represents it, but with {@code super} replaced by {@code this}. For
   * example, the receiver of {@code super.m()} is {@code this}, and so is that of {@code
   * super(...)}. The receiver of {@code Outer.super.m()} is {@code Outer.this}. The receiver of
   * {@code Iface.super.m()}, where {@code Iface} is a superinterface of the current class, is
   * {@code this}, represented as a {@link ThisReference} of type {@code Iface}.
   *
   * @param node a method invocation, or a {@code this(...)} or {@code super(...)} call
   * @param invokedElem the invoked method or constructor
   * @param thisType the type of {@code this} in the code that contains {@code node}
   * @return the receiver of {@code node}
   */
  private static JavaExpression callSiteReceiver(
      MethodInvocationTree node, ExecutableElement invokedElem, TypeMirror thisType) {
    if (invokedElem.getKind() == ElementKind.CONSTRUCTOR) {
      return new ThisReference(thisType);
    }
    ExpressionTree receiverTree = TreeUtils.getReceiverTree(node);
    if (receiverTree != null && !ElementUtils.isStatic(invokedElem)) {
      ThisReference qualifiedSuper = qualifiedSuperAsThis(receiverTree);
      return qualifiedSuper != null ? qualifiedSuper : expressionFromTree(receiverTree, thisType);
    }
    if (receiverTree == null && !ElementUtils.isStatic(invokedElem)) {
      TypeMirror receiverType = LocalAssignmentScanner.implicitReceiverType(invokedElem, thisType);
      if (receiverType != null) {
        return new ThisReference(receiverType);
      }
    }
    return superToThisExceptCallReceivers(JavaExpression.getReceiver(node), thisType);
  }

  /**
   * Returns the tree at the given call site that the given expression denotes in its entirety: the
   * receiver if the expression is the callee's own {@code this}, or the corresponding argument if
   * the expression is a formal parameter. Returns null if the expression is neither, or if there is
   * no such tree.
   *
   * <p>A larger expression that merely <em>contains</em> {@code this} or a formal parameter, such
   * as {@code this.f}, has no such tree: {@code this.f} denotes a different object than {@code
   * this} does, and that object might have existed before the call.
   *
   * @param atDeclaration an expression written at the declaration of the invoked method
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param invokedElem the invoked method or constructor
   * @param receiverTree the receiver at the call site, or null if there is none
   * @param argTrees the arguments at the call site
   * @return the tree that {@code atDeclaration} denotes at the call site, or null if there is none
   */
  protected static @Nullable ExpressionTree callSiteTree(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      ExecutableElement invokedElem,
      @Nullable ExpressionTree receiverTree,
      List<? extends ExpressionTree> argTrees) {
    if (atDeclaration instanceof ThisReference thisReference) {
      return isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)
          ? null
          : receiverTree;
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
   * Returns true if the given tree is a {@code new} expression for an object, possibly within
   * parentheses and reference casts, so its value is an object that the code being checked just
   * created. Modifying such an object is not a side effect that is visible to the caller.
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
    return TreeUtils.withoutParensOrReferenceCasts(tree) instanceof NewClassTree;
  }

  /**
   * Returns true if the given expression denotes, at the given call site, an array that the call
   * site creates and whose elements are all fresh or permitted: either an argument that is a {@code
   * new} expression for an array, as in {@code m(new Node[] {new Node()})}, or the array that a
   * varargs call builds out of its trailing arguments, as in {@code m(new Node())}. A callee that
   * modifies that array, or the objects in it, modifies nothing that the caller can observe and
   * that the {@link SideEffectsOnly} annotation does not permit.
   *
   * <p>If {@code atDeclaration} is an element of a varargs formal parameter, such as {@code #1[0]},
   * then the argument is the one that supplies that element, as in {@code m(new Node[] {new
   * Node()})} for a method that is declared as {@code m(Node[]... a)}.
   *
   * <p>This test is made on the trees, rather than on the {@link ArrayCreation} that viewpoint
   * adaptation produces, because {@link JavaExpression#fromTree} maps a {@code new} expression for
   * an object, and a cast, to {@link org.checkerframework.dataflow.expression.Unknown}.
   *
   * <p>The elements of the array are evaluated before the call, so the assignments that the call
   * itself might perform do not change them, provided that the call executes at most once.
   *
   * @param atDeclaration an expression written at the declaration of the invoked method
   * @param invokedElem the invoked method or constructor
   * @param argTrees the arguments at the call site
   * @param isVarargsCall true if the call passes its trailing arguments to a varargs formal
   *     parameter as separate arguments
   * @param call the integer that identifies the call, as in {@link SideEffect#call}, if the call
   *     executes at most once per execution of the code being checked; otherwise -1. See {@link
   *     #permitsModifyingObject}.
   * @return true if {@code atDeclaration} denotes an array that the call site creates and whose
   *     elements are all fresh or permitted
   */
  protected boolean isCleanArrayArgument(
      JavaExpression atDeclaration,
      ExecutableElement invokedElem,
      List<? extends ExpressionTree> argTrees,
      boolean isVarargsCall,
      int call) {
    int numParams = invokedElem.getParameters().size();
    if (isVarargsCall
        && atDeclaration instanceof ArrayAccess arrayAccess
        && arrayAccess.getArray() instanceof FormalParameter arrayParameter
        && arrayParameter.getIndex() == numParams
        && arrayAccess.getIndex() instanceof ValueLiteral literal
        && literal.getValue() instanceof Integer elementIndex
        && elementIndex >= 0
        && elementIndex < argTrees.size() - (numParams - 1)) {
      // The expression is an element of the array that the call site creates, so it denotes the
      // corresponding argument.
      ExpressionTree element =
          TreeUtils.withoutParensOrReferenceCasts(argTrees.get(numParams - 1 + elementIndex));
      return element instanceof NewArrayTree && isFreshOrPermittedContent(element, call);
    }
    if (!(atDeclaration instanceof FormalParameter formalParameter)) {
      return false;
    }
    // `FormalParameter.getIndex` is 1-based.
    int index = formalParameter.getIndex();
    if (isVarargsCall && index == numParams) {
      for (int i = numParams - 1; i < argTrees.size(); i++) {
        if (!isFreshOrPermittedContent(argTrees.get(i), call)) {
          return false;
        }
      }
      return true;
    }
    if (index > argTrees.size()) {
      return false;
    }
    ExpressionTree arg = TreeUtils.withoutParensOrReferenceCasts(argTrees.get(index - 1));
    return arg instanceof NewArrayTree && isFreshOrPermittedContent(arg, call);
  }

  /**
   * Records, in {@link #cleanArrayArgumentTests}, a test of whether the given side effect of a call
   * modifies only an array that the call site creates and whose elements are all fresh or
   * permitted, in the sense of {@link #isCleanArrayArgument}. Does nothing if {@code atDeclaration}
   * is neither a formal parameter nor an array access, because then the test cannot succeed.
   *
   * @param sideEffect a side effect of a call, which is in {@link #sideEffects}
   * @param atDeclaration the expression of {@code sideEffect}, as written at the declaration of the
   *     invoked method
   * @param invokedElem the invoked method or constructor
   * @param argTrees the arguments at the call site
   * @param isVarargsCall true if the call passes its trailing arguments to a varargs formal
   *     parameter as separate arguments
   */
  private void recordCleanArrayArgumentTest(
      SideEffect sideEffect,
      JavaExpression atDeclaration,
      ExecutableElement invokedElem,
      List<? extends ExpressionTree> argTrees,
      boolean isVarargsCall) {
    if (atDeclaration instanceof FormalParameter || atDeclaration instanceof ArrayAccess) {
      int call = sideEffect.callIfSingleExecution();
      cleanArrayArgumentTests.put(
          sideEffect,
          () -> isCleanArrayArgument(atDeclaration, invokedElem, argTrees, isVarargsCall, call));
    }
  }

  /**
   * Returns true if storing the given value into an element of a fresh array does not make the
   * array hold a pre-existing object whose modification the {@link SideEffectsOnly} annotation does
   * not permit.
   *
   * @param value an expression tree
   * @param call the integer that identifies the call that is passed the array, or -1; see {@link
   *     #isCleanArrayArgument}
   * @return true if {@code value} is fresh or permitted
   * @see #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int)
   */
  private boolean isFreshOrPermittedContent(ExpressionTree value, int call) {
    return isFreshOrPermittedContent(
        value, freshOrPermittedLocals, localsWithNonFreshContents, false, call);
  }

  /**
   * Returns true if an object that captures the given local variables does not thereby hold a
   * pre-existing object whose modification the {@link SideEffectsOnly} annotation does not permit.
   *
   * @param locals local variables that an object of a local or anonymous class captures
   * @param call the integer that identifies the call that is passed the object, or -1; see {@link
   *     #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int)}
   * @return true if the value of each of {@code locals} is fresh or permitted
   * @see #areFreshOrPermitted(CapturedValues, Set, Set, boolean, int)
   */
  private boolean areCapturedLocalsFreshOrPermitted(Set<VariableElement> locals, int call) {
    return areFreshOrPermitted(
        new CapturedValues(locals, false),
        freshOrPermittedLocals,
        localsWithNonFreshContents,
        false,
        call);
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
      // one that no caller can refer to, which is what a null receiver denotes.  Its enclosing
      // instances, if any, are checked.
      if (TreeUtils.withoutParensOrReferenceCasts(iterableExpr)
          instanceof NewClassTree newIterable) {
        checkImplicitCall(node, iteratorMethod, null, newIterable, false);
      } else {
        checkImplicitCall(node, iteratorMethod, expressionFromTree(iterableExpr, thisType));
      }
      // The receiver of `hasNext()` and `next()` is the iterator.  Only the compiler-generated
      // variable `i` refers to the iterator, and `iterator()` is assumed to return a new object, so
      // no caller can observe a modification of the iterator itself, such as advancing it.  A null
      // receiver denotes such an object.  Anything else that `hasNext()` or `next()` modifies is
      // still checked.
      //
      // The iterator's `this` covers its enclosing instances, which existed before the call.  If
      // the declared return type of `iterator()` is a class that has an enclosing instance, as an
      // inner class `Itr` of the iterable does, then a callee that may modify the iterator may
      // modify that enclosing instance, which cannot be written here; that is reported as unknown.
      // Otherwise, as for the common return type `Iterator`, the class of the iterator is not
      // known, so neither are its enclosing instances.  They are not checked.  Reporting them as
      // unknown would reject nearly every loop, because `Iterator.next()` is annotated
      // `@SideEffectsOnly("this")`.
      TypeMirror iteratorType = iteratorMethod.getReturnType();
      boolean iteratorHasEnclosingInstance = hasEnclosingInstance(iteratorType);
      for (String iteratorMethodName : new String[] {"hasNext", "next"}) {
        ExecutableElement iteratorElem =
            ElementUtils.resolveNoArgumentCall(
                iteratorType, iteratorMethodName, checker.getProcessingEnvironment());
        if (iteratorElem == null) {
          checker.reportErrorOnce(node, "purity.unknown.sideeffectsonly", iteratorMethodName);
        } else {
          checkImplicitCall(node, iteratorElem, null, null, iteratorHasEnclosingInstance);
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
        resourceExpr = expressionFromTree((ExpressionTree) resource, thisType);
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
    checkImplicitCall(node, invokedElem, receiver, null, false);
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
   * @param newReceiver the {@code new} expression whose value is the receiver, if {@code receiver}
   *     is null because of such an expression; otherwise null. The callee may modify the enclosing
   *     instances of the object that it creates.
   * @param receiverEnclosingInstancesUnknown true if {@code receiver} and {@code newReceiver} are
   *     null and the receiver might have an enclosing instance that cannot be written in the code
   *     being checked. A callee that may modify its receiver may then modify that enclosing
   *     instance, which might have existed before the call.
   */
  private void checkImplicitCall(
      Tree node,
      ExecutableElement invokedElem,
      @Nullable JavaExpression receiver,
      @Nullable NewClassTree newReceiver,
      boolean receiverEnclosingInstancesUnknown) {
    if (modifiesNothing(invokedElem)) {
      return;
    }
    int call = numCalls++;
    // `node`, if the call executes at most once per execution of the code being checked.
    Tree callSite;
    TreePath path = getCurrentPath();
    if (path != null
        && path.getLeaf() instanceof EnhancedForLoopTree
        && invokedElem.getSimpleName().contentEquals("iterator")) {
      // An enhanced `for` loop calls `iterator()` once per execution of the loop, but it calls
      // `hasNext()` and `next()` once per iteration.
      callSite = singleExecutionSite(node, path.getParentPath());
    } else {
      callSite = singleExecutionSite(node, path);
    }
    JavaExpression unresolvedReceiver = receiver;
    if (receiver != null) {
      // As at an explicit call, as in `Inner alias = this; try (alias) {}` in a constructor.
      receiver = resolveObjectUnderConstruction(receiver);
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
      TypeMirror calleeThisType = declaringMethod.getEnclosingElement().asType();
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
        atDeclaration =
            normalizeCalleeSideEffectsOnlyExpression(
                atDeclaration, calleeThisType, node, invokedElem);
        if (atDeclaration == null) {
          // The error has been reported.
          return;
        }
        JavaExpression atCallSite;
        if (receiver == null) {
          if (atDeclaration instanceof ThisReference thisReference
              && !isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)) {
            // The expression is the object that no caller can refer to, so modifying it is not a
            // side effect that is visible to the caller.  The callee may still modify the enclosing
            // instances of an object that a `new` expression created, and the values that it holds.
            if (receiverEnclosingInstancesUnknown) {
              checker.reportErrorOnce(
                  node,
                  "purity.unknown.sideeffectsonly",
                  ElementUtils.getSimpleDescription(invokedElem));
              return;
            }
            List<JavaExpression> enclosing =
                enclosingInstancesOfFreshValue(newReceiver, null, node, invokedElem);
            if (enclosing == null) {
              // The error has been reported.
              return;
            }
            sideEffects.addAll(enclosingInstanceSideEffects(enclosing, node, call, callSite));
            sideEffects.addAll(newObjectContentsSideEffects(newReceiver, node, call, callSite));
            continue;
          }
          if (newReceiver != null && mentionsEnclosingInstance(atDeclaration, calleeThisType)) {
            // As at an explicit call such as `new Inner().bumpOuter()`.
            List<SideEffect> atFreshReceiver =
                atFreshReceiver(
                    atDeclaration,
                    calleeThisType,
                    Collections.singletonList(newReceiver),
                    false,
                    Collections.emptyList(),
                    node,
                    invokedElem,
                    call,
                    callSite);
            if (atFreshReceiver == null) {
              // The error has been reported.
              return;
            }
            sideEffects.addAll(atFreshReceiver);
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
          List<NewClassTree> creations =
              mentionsEnclosingInstance(atDeclaration, calleeThisType)
                  ? freshReceiverCreations(null, receiver, node)
                  : null;
          if (creations != null) {
            // As at an explicit call on a local variable that holds a new object.
            List<SideEffect> atFreshReceiver =
                atFreshReceiver(
                    atDeclaration,
                    calleeThisType,
                    creations,
                    true,
                    Collections.emptyList(),
                    node,
                    invokedElem,
                    call,
                    callSite);
            if (atFreshReceiver == null) {
              // The error has been reported.
              return;
            }
            sideEffects.addAll(atFreshReceiver);
            continue;
          }
          assert unresolvedReceiver != null
              : "@AssumeAssertion(nullness): unresolvedReceiver is null only if receiver is";
          atCallSite =
              atCallSite(
                  atDeclaration,
                  calleeThisType,
                  receiverForEffect(atDeclaration, calleeThisType, unresolvedReceiver, receiver),
                  Collections.emptyList(),
                  node,
                  invokedElem);
          if (atCallSite == null) {
            // The error has been reported.
            return;
          }
          // As at an explicit call, such as `for (Object o : this)` in a constructor, or a loop
          // over a local variable that holds a new object.
          List<JavaExpression> enclosing =
              enclosingInstancesAtObjectUnderConstruction(
                  atDeclaration,
                  calleeThisType,
                  receiver,
                  Collections.emptyList(),
                  node,
                  invokedElem);
          if (enclosing == null) {
            // The error has been reported.
            return;
          }
          List<JavaExpression> freshEnclosing =
              enclosingInstancesOfFreshValue(null, atCallSite, node, invokedElem);
          if (freshEnclosing == null) {
            // The error has been reported.
            return;
          }
          sideEffects.addAll(enclosingInstanceSideEffects(enclosing, node, call, callSite));
          sideEffects.addAll(enclosingInstanceSideEffects(freshEnclosing, node, call, callSite));
        }
        sideEffects.add(
            new SideEffect(
                node,
                atCallSite,
                false,
                call,
                callAssignmentTarget(atDeclaration, atCallSite, receiver, Collections.emptyList()),
                callSite));
      }
    }
  }

  /**
   * Returns the given arguments of a method or constructor invocation, each converted by {@link
   * #expressionFromTree}. If the invocation passes several arguments to a varargs formal parameter,
   * they are combined into one {@link ArrayCreation}.
   *
   * @param invokedElem the invoked method or constructor
   * @param invocation the invocation
   * @param argTrees the arguments of {@code invocation}
   * @return the arguments, one per formal parameter of {@code invokedElem}
   */
  private List<JavaExpression> argumentsFromTrees(
      ExecutableElement invokedElem,
      ExpressionTree invocation,
      List<? extends ExpressionTree> argTrees) {
    return JavaExpression.argumentTreesToJavaExpressions(
        invokedElem, invocation, argTrees, arg -> expressionFromTree(arg, thisType));
  }

  /**
   * Returns {@code atDeclaration} viewpoint-adapted to a call: each formal parameter is replaced by
   * the corresponding argument, the callee's own {@code this} is replaced by the receiver, and each
   * enclosing instance, such as {@code Outer.this}, is replaced by the corresponding enclosing
   * instance of the receiver. Returns null, after reporting {@code purity.unknown.sideeffectsonly},
   * if no expression at the call site stands for an enclosing instance.
   *
   * <p>An enclosing instance of the receiver can be written at the call site only if the receiver
   * is {@code this} or an enclosing instance, and its class is the one that declares the callee.
   * Then the expression for the enclosing instance is the same at the declaration and at the call
   * site. (The receiver's class might instead inherit the callee from a superclass that is also an
   * inner class, as {@code Sub} does in {@code class Outer { class Super {} class Sub extends Super
   * {} }}. An object of class {@code Sub} has two enclosing instances of class {@code Outer}, which
   * can differ. If the receiver is {@code this} and the code being checked is not a constructor,
   * then the result distinguishes them as {@link #inheritedExpression} does, so that it is
   * comparable to an inherited annotation.) At a superclass constructor invocation, such as {@code
   * owner.super()} or {@code super()}, the enclosing instance of the superclass is determined by
   * {@link #enclosingInstanceAtSuperCall}.
   *
   * <p>For any other receiver, the result is an overapproximation: the receiver itself. An
   * enclosing instance is reached through the object that it encloses, as {@link
   * #containsAsReceiverSameInstances} explains, so an annotation that covers the receiver also
   * covers what the callee modifies. This does not hold if the receiver is an object that the code
   * being checked created, including {@code this} in a constructor: modifying such an object is
   * permitted, but its enclosing instance existed before the call.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of the call
   * @param arguments the arguments of the call
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the expression, written at the call site, or null if it cannot be
   */
  private @Nullable JavaExpression atCallSite(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      JavaExpression receiver,
      List<JavaExpression> arguments,
      Tree node,
      ExecutableElement invokedElem) {
    if (mentionsEnclosingInstance(atDeclaration, calleeThisType)
        && !(receiver instanceof ThisReference
            && isSameClass(receiver.getType(), calleeThisType))) {
      if (invokedElem.getKind() == ElementKind.CONSTRUCTOR) {
        // The call is a superclass constructor invocation: explicit, as in `super(...)` or
        // `owner.super(...)`, or inserted by the compiler, in which case `node` is the constructor
        // being checked.  (At a `this(...)` call, the callee's class is that of the receiver.)
        UnaryOperator<JavaExpression> enclosingInstance =
            enclosingInstanceAtSuperCall(
                atDeclaration,
                node instanceof MethodInvocationTree superCall ? superCall : null,
                calleeThisType);
        if (enclosingInstance != null) {
          return replaceThisAndParameters(
              atDeclaration, calleeThisType, receiver, enclosingInstance, arguments);
        }
      }
      TypeElement calleeClass = TypesUtils.getTypeElement(calleeThisType);
      TypeElement thisClass = TypesUtils.getTypeElement(thisType);
      // In a constructor, the enclosing instance of a superclass part is a pre-existing object that
      // `this` does not cover, so it is handled below.  The callee's class is not a superclass of
      // the class of `this` if the receiver is a cast, as in `((Sub) this).m()`.
      if (thisCoversEnclosingInstances
          && receiver instanceof ThisReference receiverThis
          && denotesThis(receiverThis, thisType)
          && calleeClass != null
          && thisClass != null
          && isSubclassOrSame(thisClass, calleeClass, new HashSet<>(4))) {
        return replaceThisAndParameters(
            atDeclaration,
            calleeThisType,
            receiver,
            enclosing ->
                superclassPartEnclosingInstance(
                    enclosing, calleeClass, thisClass, checker.getTypeFactory()),
            arguments);
      }
      boolean receiverIsNew =
          isFreshlyAllocated(receiver)
              || isReachedThroughUnknown(receiver)
              || (!thisCoversEnclosingInstances
                  && receiver instanceof ThisReference
                  && !isPossiblyEnclosingInstance(receiver.getType(), thisType));
      if (!receiverIsNew && isReachedThroughThis(atDeclaration)) {
        return receiver;
      }
      checker.reportErrorOnce(
          node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
      return null;
    }
    return replaceThisAndParameters(
        atDeclaration, calleeThisType, receiver, UnaryOperator.identity(), arguments);
  }

  /**
   * Returns a function that maps each enclosing instance, such as {@code Outer.this}, in {@code
   * atDeclaration} to the expression for it at a superclass constructor invocation in the
   * constructor being checked. Returns null if no expression in the constructor being checked
   * stands for one of them; for example, if {@code atDeclaration} mentions an enclosing instance of
   * a member superclass other than its immediately enclosing instance, and the immediately
   * enclosing instance is given by a qualifier such as {@code owner} in {@code owner.super()}. If
   * instead the immediately enclosing instance is the lexically enclosing instance of its class,
   * such as {@code Outer.this}, then so is each farther enclosing instance, such as {@code
   * Grand.this}.
   *
   * <p>The immediately enclosing instance of the object under construction with respect to the
   * superclass is determined as follows (JLS 8.8.7.1):
   *
   * <ul>
   *   <li>At a qualified invocation, such as {@code owner.super(...)}, it is the qualifier. For
   *       example, if {@code Parent} is an inner member class of {@code Outer}, then in {@code
   *       owner.super()}, which invokes a constructor of {@code Parent}, the constructor's {@code
   *       Outer.this} is {@code owner}.
   *   <li>At an unqualified invocation of a constructor of an inner member class, whether written
   *       as {@code super(...)} or inserted by the compiler, it is {@code O.this}, where {@code O}
   *       is the innermost lexically enclosing class of the class being constructed of which the
   *       superclass is a member.
   *   <li>For a local superclass, it is the same object as the one that its enclosing instance
   *       denotes in the constructor being checked, which is within the scope of the local class.
   * </ul>
   *
   * The constructor's own {@code this} is still the object under construction.
   *
   * @param atDeclaration an expression written at the declaration of the invoked constructor
   * @param node the superclass constructor invocation, or null if the compiler inserts it
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}: the superclass
   * @return a function from enclosing instances to their expressions in the constructor being
   *     checked, or null
   */
  private @Nullable UnaryOperator<JavaExpression> enclosingInstanceAtSuperCall(
      JavaExpression atDeclaration,
      @Nullable MethodInvocationTree node,
      TypeMirror calleeThisType) {
    TypeElement superclass = TypesUtils.getTypeElement(calleeThisType);
    if (superclass == null || ElementUtils.isStatic(superclass)) {
      return null;
    }
    if (superclass.getNestingKind() == NestingKind.LOCAL) {
      return UnaryOperator.identity();
    }
    if (superclass.getNestingKind() != NestingKind.MEMBER
        || !(superclass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass)) {
      return null;
    }
    JavaExpression immediatelyEnclosingInstance;
    if (node != null && node.getMethodSelect() instanceof MemberSelectTree methodSelect) {
      immediatelyEnclosingInstance = expressionFromTree(methodSelect.getExpression(), thisType);
    } else {
      TypeElement thisClass = TypesUtils.getTypeElement(thisType);
      TypeElement memberOf =
          thisClass == null ? null : unqualifiedSuperEnclosingClass(superclass, thisClass);
      if (memberOf == null) {
        return null;
      }
      immediatelyEnclosingInstance = new ThisReference(memberOf.asType());
    }
    TypeMirror immediatelyEnclosingType = immediatelyEnclosingClass.asType();
    if (immediatelyEnclosingInstance instanceof ThisReference
        && isSameClass(immediatelyEnclosingInstance.getType(), immediatelyEnclosingType)) {
      // The immediately enclosing instance is the lexically enclosing instance of the superclass's
      // immediately enclosing class, so each farther enclosing instance, such as `Grand.this`, is
      // also the lexically enclosing instance of its class.
      return UnaryOperator.identity();
    }
    for (ThisReference thisReference : thisReferences(atDeclaration)) {
      if (isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)
          && !isSameClass(thisReference.getType(), immediatelyEnclosingType)) {
        return null;
      }
    }
    return enclosing -> immediatelyEnclosingInstance;
  }

  /**
   * Returns {@code expr} with the callee's {@code this}, its enclosing instances, and its formal
   * parameters replaced. If the call site creates an array for a formal parameter, as when it
   * passes several arguments to a varargs formal parameter, then an access to a known element of
   * that array, such as {@code #1[0]}, is replaced by the element. So is such an array access
   * within a replacement, such as the argument {@code (new Object[] {x, y})[0]}. See {@link
   * ArrayAccess#resolveInitializers}.
   *
   * @param expr an expression written at the declaration of a method or constructor
   * @param calleeThisType the type of {@code this} in {@code expr}
   * @param ownThis the replacement for the callee's own {@code this}
   * @param enclosingInstance maps an enclosing instance, such as {@code Outer.this}, to its
   *     replacement
   * @param arguments the replacements for the formal parameters
   * @return the expression, with {@code this}, enclosing instances, and formal parameters replaced
   */
  public static JavaExpression replaceThisAndParameters(
      JavaExpression expr,
      TypeMirror calleeThisType,
      JavaExpression ownThis,
      UnaryOperator<JavaExpression> enclosingInstance,
      List<JavaExpression> arguments) {
    // Do this after the replacement, to also resolve array accesses within the replacements.
    return ArrayAccess.resolveInitializers(
        replaceThisAndParametersUnresolved(
            expr, calleeThisType, ownThis, enclosingInstance, arguments));
  }

  /**
   * Returns {@code expr} with the callee's {@code this}, its enclosing instances, and its formal
   * parameters replaced. Unlike {@link #replaceThisAndParameters}, this method does not replace an
   * access to an element of an array that the call site creates by the element.
   *
   * @param expr an expression written at the declaration of a method or constructor
   * @param calleeThisType the type of {@code this} in {@code expr}
   * @param ownThis the replacement for the callee's own {@code this}
   * @param enclosingInstance maps an enclosing instance, such as {@code Outer.this}, to its
   *     replacement
   * @param arguments the replacements for the formal parameters
   * @return the expression, with {@code this}, enclosing instances, and formal parameters replaced
   */
  public static JavaExpression replaceThisAndParametersUnresolved(
      JavaExpression expr,
      TypeMirror calleeThisType,
      JavaExpression ownThis,
      UnaryOperator<JavaExpression> enclosingInstance,
      List<JavaExpression> arguments) {
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
        return isPossiblyEnclosingInstance(thisExpr.getType(), calleeThisType)
            ? enclosingInstance.apply(thisExpr)
            : ownThis;
      }

      @Override
      protected JavaExpression visitFormalParameter(FormalParameter parameterExpr, Void unused) {
        // `FormalParameter.getIndex` is 1-based.
        int index = parameterExpr.getIndex() - 1;
        return index < arguments.size() ? arguments.get(index) : parameterExpr;
      }
    }.convert(expr);
  }

  /**
   * Returns true if the given expression contains a reference to an enclosing instance, such as
   * {@code Outer.this}.
   *
   * @param expr an expression
   * @param exprThisType the type of {@code this} in {@code expr}
   * @return true if {@code expr} contains a reference to an enclosing instance
   */
  public static boolean mentionsEnclosingInstance(JavaExpression expr, TypeMirror exprThisType) {
    for (ThisReference thisReference : thisReferences(expr)) {
      if (isPossiblyEnclosingInstance(thisReference.getType(), exprThisType)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression, which is written at the declaration of a method, mentions
   * an enclosing instance, such as {@code Outer.this}, that is not known to be {@code this} or an
   * enclosing instance at a call whose receiver is {@code receiver}.
   *
   * <p>For example, at the call {@code inner.m()}, no expression is known to denote the {@code
   * Outer.this} of {@code m}. At the call {@code this.m()}, it is {@code Outer.this}, unless {@code
   * m} is inherited from a superclass whose part of {@code this} might have a different enclosing
   * instance.
   *
   * @param atDeclaration an expression written at the declaration of a method or constructor
   * @param declaringThisType the type of {@code this} in {@code atDeclaration}
   * @param receiver the receiver of a call to the method or constructor
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return true if {@code atDeclaration} mentions an enclosing instance that is not known to be
   *     {@code this} or an enclosing instance at the call
   */
  public static boolean mentionsUnknownEnclosingInstance(
      JavaExpression atDeclaration,
      TypeMirror declaringThisType,
      JavaExpression receiver,
      AnnotatedTypeFactory atypeFactory) {
    if (!mentionsEnclosingInstance(atDeclaration, declaringThisType)) {
      return false;
    }
    // The type of a `super` receiver is the superclass, so it does not indicate whether the
    // superclass's part of `this` has the same enclosing instances as `this`.
    if (!(receiver instanceof ThisReference)) {
      return true;
    }
    TypeElement declaringClass = TypesUtils.getTypeElement(declaringThisType);
    TypeElement receiverClass = TypesUtils.getTypeElement(receiver.getType());
    return declaringClass == null
        || receiverClass == null
        || !isSubclassOrSame(receiverClass, declaringClass, new HashSet<>(4))
        || !mostDerivedClassWithSameEnclosingInstances(declaringClass, receiverClass, atypeFactory)
            .equals(receiverClass);
  }

  /**
   * Returns true if a callee that may modify the given expression may also modify an enclosing
   * instance that no expression at the call site is known to denote.
   *
   * <p>A method whose {@link SideEffectsOnly} annotation lists an expression that denotes an
   * object, such as {@code this}, {@code #1}, {@code #1[0]}, or {@code #1.f}, may modify the
   * enclosing instances of that object, which are reached through it; see {@link
   * #containsAsReceiverSameInstances}. For example, if {@code Inner.clear()} is annotated
   * {@code @SideEffectsOnly("this")}, then the call {@code inner.clear()} may modify the {@code
   * Outer} that encloses {@code inner}. If instead the object is {@code this} at the call site,
   * then the enclosing instance is {@code Outer.this}, so the result is false; see {@link
   * #enclosingInstances}.
   *
   * <p>This method examines only the declared type of the object. If that type {@linkplain
   * #typeHasEnclosingInstance has no enclosing instance}, as is the case for {@code Iterator}, then
   * the result is false, even though the object's run-time class might be an inner class.
   *
   * @param atDeclaration an expression from a {@link SideEffectsOnly} annotation, written at the
   *     declaration of a method
   * @param declaringThisType the type of {@code this} in {@code atDeclaration}
   * @param method the invoked method, which might inherit the annotation
   * @param atCallSite {@code atDeclaration}, viewpoint-adapted to the call site
   * @return true if a method that may modify {@code atDeclaration} may also modify an enclosing
   *     instance that no expression at the call site is known to denote
   */
  public static boolean coversUnknownEnclosingInstance(
      JavaExpression atDeclaration,
      TypeMirror declaringThisType,
      ExecutableElement method,
      JavaExpression atCallSite) {
    if (atCallSite instanceof ThisReference || atCallSite instanceof SuperReference) {
      return false;
    }
    if (atDeclaration instanceof ThisReference thisReference) {
      return !isPossiblyEnclosingInstance(thisReference.getType(), declaringThisType)
          && typeHasEnclosingInstance(method.getEnclosingElement().asType());
    }
    return (atDeclaration instanceof FormalParameter
            || atDeclaration instanceof ArrayAccess
            || atDeclaration instanceof FieldAccess
            || atDeclaration instanceof MethodCall)
        && typeHasEnclosingInstance(atDeclaration.getType());
  }

  /**
   * Returns an expression, such as {@code Outer.this}, for each enclosing instance that is reached
   * through the given {@code this} or enclosing instance: those of its class and of its
   * superclasses, and their enclosing instances in turn. A callee that may modify {@code
   * thisReference} may also modify them.
   *
   * <p>An enclosing instance of a superclass might be an object that no expression denotes. The
   * result represents it by a {@link ThisReference} of its type, which is adequate for determining
   * what it might alias, but not for determining which object it is.
   *
   * @param thisReference {@code this} or an enclosing instance
   * @return an expression for each enclosing instance that is reached through {@code thisReference}
   */
  public static List<JavaExpression> enclosingInstances(ThisReference thisReference) {
    Set<TypeElement> enclosingClasses = new LinkedHashSet<>(2);
    addEnclosingInstanceClasses(
        TypesUtils.getTypeElement(thisReference.getType()), enclosingClasses);
    List<JavaExpression> result = new ArrayList<>(enclosingClasses.size());
    for (TypeElement enclosingClass : enclosingClasses) {
      result.add(new ThisReference(enclosingClass.asType()));
    }
    return result;
  }

  /**
   * Adds to {@code result} the class of each enclosing instance that is reached through an object
   * of the given class; see {@link #enclosingInstances}.
   *
   * @param classElt a class, or null to add nothing
   * @param result the set to add to
   */
  private static void addEnclosingInstanceClasses(
      @Nullable TypeElement classElt, Set<TypeElement> result) {
    for (TypeElement c = classElt; c != null; c = ElementUtils.getSuperClass(c)) {
      TypeElement enclosingClass = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c);
      if (enclosingClass != null && result.add(enclosingClass)) {
        addEnclosingInstanceClasses(enclosingClass, result);
      }
    }
  }

  /**
   * Returns true if a value of the given type is known to have an enclosing instance, or is an
   * array whose elements (or nested elements) are known to have one. A callee that may modify an
   * array may also modify the objects in it.
   *
   * <p>A class has an enclosing instance if the class itself or one of its superclasses is an inner
   * class. A type variable has one if its upper bound does, a wildcard has one if its extends bound
   * or the type parameter that it is a type argument for does, and an intersection type has one if
   * any of its bounds does.
   *
   * @param valueType a type
   * @return true if a value of type {@code valueType} is known to have an enclosing instance, or is
   *     an array whose elements are known to have one
   */
  private static boolean typeHasEnclosingInstance(TypeMirror valueType) {
    if (valueType instanceof ArrayType arrayType) {
      return typeHasEnclosingInstance(arrayType.getComponentType());
    }
    if (valueType instanceof TypeVariable typeVariable) {
      return typeHasEnclosingInstance(typeVariable.getUpperBound());
    }
    // An expression in an annotation can have a wildcard type, because its type is not captured.
    // For example, if `#1` has type `Box<? extends Inner>`, then `#1.get()` has type `? extends
    // Inner`.
    if (valueType instanceof WildcardType wildcardType) {
      TypeMirror extendsBound = wildcardType.getExtendsBound();
      if (extendsBound != null && typeHasEnclosingInstance(extendsBound)) {
        return true;
      }
      TypeParameterElement typeParameter = TypesUtils.wildcardToTypeParam(wildcardType);
      return typeParameter != null && typeHasEnclosingInstance(typeParameter.asType());
    }
    // In javac, an intersection type is also a `DeclaredType`, so test for it first.
    if (valueType instanceof IntersectionType intersectionType) {
      for (TypeMirror bound : intersectionType.getBounds()) {
        if (typeHasEnclosingInstance(bound)) {
          return true;
        }
      }
      return false;
    }
    TypeMirror type = valueType;
    while (type instanceof DeclaredType declaredType
        && declaredType.asElement() instanceof TypeElement c) {
      if (LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c) != null) {
        return true;
      }
      type = c.getSuperclass();
    }
    return false;
  }

  /**
   * Returns true if the given expression is {@code this} or an enclosing instance, or is reached
   * through one of them by field accesses, array accesses, and method calls.
   *
   * @param expr an expression
   * @return true if {@code expr} is reached through {@code this} or an enclosing instance
   */
  private static boolean isReachedThroughThis(JavaExpression expr) {
    JavaExpression e = expr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else if (e instanceof MethodCall methodCall) {
        e = methodCall.getReceiver();
      } else {
        return e instanceof ThisReference;
      }
    }
  }

  /**
   * Returns true if the given expression is unknown, or is reached through an unknown expression by
   * field accesses, array accesses, and method calls. Such an expression might denote an object
   * that the code being checked created, as {@code new Inner()} or {@code new Inner().next} might.
   *
   * <p>An unknown expression elsewhere, such as in the index of {@code a[(int) l]} or in an
   * argument of {@code a.get((int) l)}, does not make the result true: the value is still reached
   * through {@code a}.
   *
   * @param expr an expression
   * @return true if {@code expr} is reached through an unknown expression
   */
  private static boolean isReachedThroughUnknown(JavaExpression expr) {
    JavaExpression e = expr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else if (e instanceof MethodCall methodCall) {
        e = methodCall.getReceiver();
      } else {
        return e.containsUnknown();
      }
    }
  }

  /**
   * Returns true if the given types are declared types of the same class or interface.
   *
   * @param type1 a type
   * @param type2 a type
   * @return true if {@code type1} and {@code type2} are types of the same class or interface
   */
  private static boolean isSameClass(TypeMirror type1, TypeMirror type2) {
    TypeElement class1 = TypesUtils.getTypeElement(type1);
    TypeElement class2 = TypesUtils.getTypeElement(type2);
    return class1 != null && class2 != null && class1.equals(class2);
  }

  /**
   * Returns the given expression, from a {@link SideEffectsOnly} annotation that a method inherits,
   * with the {@code this} of the method that declares the annotation replaced by the {@code this}
   * of the inheriting method.
   *
   * <p>The expression is parsed in the scope of the declaring method, so its {@code this} has the
   * type of the declaring class. In the inheriting method, the annotation applies to that method's
   * own receiver, whose type is the inheriting class. Without the replacement, if the inheriting
   * class is nested in the declaring class, as {@code Inner} is in {@code class Outer { void edit()
   * {} class Inner extends Outer { void edit() {} } }}, then the declaring method's {@code this}
   * would be mistaken for the enclosing instance {@code Outer.this}. A {@code this} of any other
   * type, such as an enclosing instance of the declaring class, is not replaced by the inheriting
   * method's {@code this}.
   *
   * <p>An enclosing instance of the declaring class is not necessarily the same object as the
   * enclosing instance of the same class in the inheriting class. If inner classes {@code Child}
   * and {@code Parent} of {@code Outer} satisfy {@code Child extends Parent}, then a constructor of
   * {@code Child} that calls {@code owner.super()} gives the {@code Parent} part of the object a
   * different {@code Outer.this} than {@code Child}'s own. Unless every constructor between the two
   * classes is known to pass on the same enclosing instance, the result contains a {@link
   * SuperclassPartEnclosingInstance}, which does not denote the same object as {@code Outer.this}
   * in the inheriting class.
   *
   * @param expr an expression, parsed in the scope of the declaring method
   * @param declaringThisType the type of {@code this} in the declaring method
   * @param inheritingThisType the type of {@code this} in the inheriting method
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return the expression, written in terms of the inheriting method's {@code this}
   */
  static JavaExpression inheritedExpression(
      JavaExpression expr,
      TypeMirror declaringThisType,
      TypeMirror inheritingThisType,
      AnnotatedTypeFactory atypeFactory) {
    TypeElement declaringClass = TypesUtils.getTypeElement(declaringThisType);
    TypeElement inheritingClass = TypesUtils.getTypeElement(inheritingThisType);
    if (declaringClass == null
        || inheritingClass == null
        || declaringClass.equals(inheritingClass)) {
      return expr;
    }
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
        if (isSameClass(thisExpr.getType(), declaringThisType)) {
          return new ThisReference(inheritingThisType);
        }
        if (!isPossiblyEnclosingInstance(thisExpr.getType(), declaringThisType)) {
          return thisExpr;
        }
        return superclassPartEnclosingInstance(
            thisExpr, declaringClass, inheritingClass, atypeFactory);
      }
    }.convert(expr);
  }

  /**
   * Returns the given enclosing instance of the {@code superclass} part of {@code this}, written in
   * the code of {@code subclass}. The result is {@code enclosing} itself if the two classes are
   * known to have the same enclosing instances.
   *
   * <p>Otherwise, the immediately enclosing instance of the {@code superclass} part might be that
   * of {@code this}, but under a different name. In {@code class Owner { class Parent {} }} and
   * {@code class Derived extends Owner { class Child extends Parent {} }}, the code of {@code
   * Child} calls {@code Derived.this} what the code of {@code Parent} calls {@code Owner.this}.
   * Then the result is {@code Derived.this}.
   *
   * <p>In all other cases, the result is a {@link SuperclassPartEnclosingInstance}.
   *
   * @param enclosing an enclosing instance, such as {@code Outer.this}, written in the code of
   *     {@code superclass}
   * @param superclass a superclass of {@code subclass}
   * @param subclass the class of {@code this}
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return the enclosing instance, written in the code of {@code subclass}
   */
  private static JavaExpression superclassPartEnclosingInstance(
      JavaExpression enclosing,
      TypeElement superclass,
      TypeElement subclass,
      AnnotatedTypeFactory atypeFactory) {
    TypeElement partClass =
        mostDerivedClassWithSameEnclosingInstances(superclass, subclass, atypeFactory);
    if (partClass.equals(subclass)) {
      return enclosing;
    }
    TypeElement subclassEnclosingClass =
        LocalAssignmentScanner.immediatelyEnclosingInstanceClass(subclass);
    if (subclassEnclosingClass != null
        && superclass.getEnclosingElement() instanceof TypeElement superclassEnclosingClass
        && isSameClass(enclosing.getType(), superclassEnclosingClass.asType())
        && partHasSameImmediatelyEnclosingInstance(subclass, superclass, atypeFactory)) {
      return new ThisReference(subclassEnclosingClass.asType());
    }
    return new SuperclassPartEnclosingInstance(enclosing.getType(), partClass);
  }

  /**
   * An enclosing instance of the superclass part of {@code this}, where that enclosing instance is
   * not known to be the same object as the enclosing instance of {@code this} itself. For example,
   * if {@code Child} and {@code Parent} are inner classes of {@code Outer}, and a constructor of
   * {@code Child} calls {@code owner.super()}, then {@code Outer.this} in code of {@code Parent}
   * denotes {@code owner}. No expression in the code of {@code Child} denotes it.
   *
   * <p>It is syntactically equal to every {@link ThisReference}, as every {@link ThisReference} is.
   * Use {@link #sameInstance} to determine whether two of them denote the same object.
   */
  private static final class SuperclassPartEnclosingInstance extends ThisReference {

    /**
     * The most derived class for which the enclosing instance is known to be this one. Two such
     * references with the same type and the same {@code partClass} denote the same object.
     */
    final TypeElement partClass;

    /**
     * Creates a SuperclassPartEnclosingInstance.
     *
     * @param type the type of the enclosing instance
     * @param partClass the most derived class for which the enclosing instance is known to be this
     *     one
     */
    SuperclassPartEnclosingInstance(TypeMirror type, TypeElement partClass) {
      super(type);
      this.partClass = partClass;
    }
  }

  /**
   * Returns the most derived class, among {@code superclass}, {@code subclass}, and the classes
   * between them, whose enclosing instances are known to be those of {@code superclass}, within one
   * object of class {@code subclass}.
   *
   * @param superclass a class
   * @param subclass a class; if it is not a subclass of {@code superclass}, then it is returned
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return the most derived class whose enclosing instances are known to be those of {@code
   *     superclass}
   */
  private static TypeElement mostDerivedClassWithSameEnclosingInstances(
      TypeElement superclass, TypeElement subclass, AnnotatedTypeFactory atypeFactory) {
    // The classes from `subclass` up to but not including `superclass`.
    List<TypeElement> subclasses = new ArrayList<>(1);
    for (TypeElement c = subclass; !c.equals(superclass); ) {
      subclasses.add(c);
      if (!(c.getSuperclass() instanceof DeclaredType declaredSuperclass)) {
        // `superclass` is an interface, which is static and so has no enclosing instance.
        return subclass;
      }
      c = (TypeElement) declaredSuperclass.asElement();
    }
    TypeElement result = superclass;
    for (int i = subclasses.size() - 1; i >= 0; i--) {
      TypeElement c = subclasses.get(i);
      if (!passesOwnEnclosingInstance(c, result, atypeFactory)) {
        break;
      }
      result = c;
    }
    return result;
  }

  /**
   * Returns true if every constructor of the given class is known to give the superclass part of
   * the new object the same enclosing instances that the new object itself has. This is false if a
   * constructor contains a call such as {@code owner.super()}, or if the source code of the class
   * is not available.
   *
   * @param c a class
   * @param superclass the direct superclass of {@code c}
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return true if {@code superclass}'s part of an object of class {@code c} is known to have the
   *     same enclosing instances as the object itself
   */
  private static boolean passesOwnEnclosingInstance(
      TypeElement c, TypeElement superclass, AnnotatedTypeFactory atypeFactory) {
    if (superclass.getNestingKind() == NestingKind.LOCAL) {
      // `c` is within the scope of the local class, so both have the same enclosing instances.
      return true;
    }
    if (superclass.getNestingKind() != NestingKind.MEMBER
        || ElementUtils.isStatic(superclass)
        || !(superclass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass)
        || !(atypeFactory.declarationFromElement(c) instanceof ClassTree classTree)) {
      return false;
    }
    return everyConstructorPasses(classTree, c, superclass, immediatelyEnclosingClass);
  }

  /**
   * Returns true if every constructor of the given class is known to pass {@code O.this}, where
   * {@code O} is the given enclosing class, as the immediately enclosing instance of the superclass
   * part of the new object.
   *
   * @param classTree the declaration of {@code c}
   * @param c a class
   * @param superclass the direct superclass of {@code c}, which is an inner member class
   * @param enclosingClass a class that lexically encloses {@code c}
   * @return true if every constructor of {@code c} is known to pass {@code enclosingClass}'s {@code
   *     this} as the immediately enclosing instance of the {@code superclass} part
   */
  private static boolean everyConstructorPasses(
      ClassTree classTree, TypeElement c, TypeElement superclass, TypeElement enclosingClass) {
    // True if an unqualified superclass constructor invocation passes `enclosingClass`'s `this`.
    boolean unqualifiedPasses =
        Objects.equals(enclosingClass, unqualifiedSuperEnclosingClass(superclass, c));
    boolean hasConstructor = false;
    for (Tree member : classTree.getMembers()) {
      if (!(member instanceof MethodTree constructor) || !TreeUtils.isConstructor(constructor)) {
        continue;
      }
      hasConstructor = true;
      MethodInvocationTree call = TreeUtils.getExplicitConstructorCall(constructor);
      if (call != null && TreeUtils.isThisConstructorCall(call)) {
        // The constructor to which this one delegates is examined too.
        continue;
      }
      if (call != null && call.getMethodSelect() instanceof MemberSelectTree methodSelect) {
        // The qualifier must be `Outer.this`, where `Outer` is `enclosingClass`.  A cast in the
        // qualifier is a reference cast, which preserves the object's identity.  Do not call
        // `withoutParensOrReferenceCasts`, because class `c` might not have been attributed.
        if (!(TreeUtils.withoutParensOrCasts(methodSelect.getExpression())
                instanceof MemberSelectTree qualifier)
            || !qualifier.getIdentifier().contentEquals("this")) {
          return false;
        }
        // The type is null if the compiler has not yet attributed class `c`.
        TypeMirror qualifierType = TreeUtils.typeOf(qualifier);
        if (qualifierType == null || !isSameClass(qualifierType, enclosingClass.asType())) {
          return false;
        }
      } else if (!unqualifiedPasses) {
        return false;
      }
    }
    // If no constructor is written, the default constructor calls `super()`.
    return hasConstructor || unqualifiedPasses;
  }

  /**
   * Returns the class {@code O} such that an unqualified superclass constructor invocation in the
   * given class passes {@code O.this} as the immediately enclosing instance of the superclass part:
   * the innermost lexically enclosing class of which the superclass is a member (JLS 8.8.7.1).
   *
   * @param superclass an inner member class
   * @param c the class that contains the superclass constructor invocation
   * @return the class of the immediately enclosing instance that an unqualified superclass
   *     constructor invocation passes, or null if there is none
   */
  private static @Nullable TypeElement unqualifiedSuperEnclosingClass(
      TypeElement superclass, TypeElement c) {
    for (TypeElement enclosing = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c);
        enclosing != null;
        enclosing = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(enclosing)) {
      if (isMemberOf(superclass, enclosing)) {
        return enclosing;
      }
    }
    return null;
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
   * <p>An expression that denotes an object that {@linkplain #isNewObjectTree the call site
   * allocates} is also omitted, but the enclosing instances of such an object, or of an object that
   * a local variable in {@link #freshLocals} holds, are included; see {@link
   * #enclosingInstancesOfFreshValue}. The immediately enclosing instance of the object under
   * construction is omitted too, if the call site {@linkplain #isEnclosingInstanceCreatedAt creates
   * it}, but its own enclosing instances are included. If {@linkplain
   * #newEnclosingInstanceContentsArePermitted it might hold} a pre-existing object whose
   * modification is not permitted, then {@link #report} reports {@code
   * purity.unknown.sideeffectsonly} and disregards the result; see {@link
   * #newEnclosingInstanceCalls}.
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
    TypeMirror calleeThisType = constructorElt.getEnclosingElement().asType();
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
      atDeclaration =
          normalizeCalleeSideEffectsOnlyExpression(
              atDeclaration, calleeThisType, node, constructorElt);
      if (atDeclaration == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      if (atDeclaration instanceof ThisReference thisReference
          && !isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)) {
        // The expression is the object under construction, which no caller can refer to, so
        // modifying it is not a side effect that is visible to the caller.
        continue;
      }
      if (atDeclaration instanceof ThisReference thisReference
          && isEnclosingInstanceCreatedAt(thisReference, node, calleeThisType)) {
        // The expression is the enclosing instance, which a `new` expression at the call site
        // creates, as in `(new Outer()).new Inner()`.  No caller can observe a modification of it.
        // An expression that is reached through it, such as `Outer.this.f`, gets no such
        // exemption: a field of the new object might be an object that existed before the call.
        // Nor do the enclosing instances of the new object, nor the values that its constructor
        // might have stored in it; `report` checks the latter.
        List<JavaExpression> farther =
            enclosingInstancesOfNewEnclosingInstance(node, false, node, constructorElt);
        if (farther == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        newEnclosingInstanceCalls.add(
            new NewEnclosingInstanceCall(
                node, node, constructorElt, call, singleExecutionSite(node)));
        result.addAll(enclosingInstanceSideEffects(farther, node, call));
        continue;
      }
      UnaryOperator<JavaExpression> enclosingInstance =
          enclosingInstanceAtCreation(atDeclaration, node, calleeThisType);
      if (enclosingInstance == null) {
        // The expression is reached through the object under construction, or through an enclosing
        // instance of it that is not nameable at the call site.  The object under construction is
        // not nameable either, so the expression cannot be viewpoint-adapted; and its value may be
        // an object that existed before the call, so it cannot be dismissed as unobservable.
        checker.reportErrorOnce(
            node,
            "purity.unknown.sideeffectsonly",
            ElementUtils.getSimpleDescription(constructorElt));
        return Collections.emptyList();
      }
      // The receiver is null because the code above has already handled every expression that
      // mentions the constructor's `this`.
      ExpressionTree denotedTree =
          callSiteTree(atDeclaration, calleeThisType, constructorElt, null, node.getArguments());
      if (denotedTree != null && isNewObjectTree(denotedTree)) {
        // The expression denotes an object that this call site allocates, so no caller can observe
        // a modification of it.  The constructor may still modify the object's enclosing
        // instances and the values that the object holds.
        List<JavaExpression> enclosing =
            enclosingInstancesOfFreshValue(denotedTree, null, node, constructorElt);
        if (enclosing == null) {
          // The error has been reported.
          return Collections.emptyList();
        }
        result.addAll(enclosingInstanceSideEffects(enclosing, node, call));
        result.addAll(
            newObjectContentsSideEffects(denotedTree, node, call, singleExecutionSite(node)));
        continue;
      }
      // `atDeclaration` does not mention the object under construction.
      JavaExpression calleeThis = new ThisReference(calleeThisType);
      List<JavaExpression> arguments =
          argumentsFromTrees(constructorElt, node, node.getArguments());
      JavaExpression atCallSite =
          replaceThisAndParameters(
              atDeclaration, calleeThisType, calleeThis, enclosingInstance, arguments);
      SideEffect sideEffect =
          new SideEffect(
              node,
              atCallSite,
              false,
              call,
              callAssignmentTarget(atDeclaration, atCallSite, null, arguments),
              singleExecutionSite(node));
      result.add(sideEffect);
      recordCleanArrayArgumentTest(
          sideEffect,
          atDeclaration,
          constructorElt,
          node.getArguments(),
          TreeUtils.isVarargsCall(node));
      // The exemption of the new object does not extend to the enclosing instances of an argument,
      // as in `new Editor(this)` in a constructor, where `Editor`'s constructor may modify its
      // argument.
      List<JavaExpression> enclosing =
          enclosingInstancesAtObjectUnderConstruction(
              atDeclaration, calleeThisType, calleeThis, arguments, node, constructorElt);
      if (enclosing == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      result.addAll(enclosingInstanceSideEffects(enclosing, node, call));
      enclosing = enclosingInstancesOfFreshValue(denotedTree, atCallSite, node, constructorElt);
      if (enclosing == null) {
        // The error has been reported.
        return Collections.emptyList();
      }
      result.addAll(enclosingInstanceSideEffects(enclosing, node, call));
    }
    return result;
  }

  /**
   * Returns the expression, written at the call site, that a callee whose {@link SideEffectsOnly}
   * annotation lists the given expression might assign, in the sense of {@link
   * SideEffect#callAssignmentTarget}; or null if the callee cannot assign to that expression
   * itself.
   *
   * <p>If {@link #atCallSite} overapproximated {@code atDeclaration} by the receiver of the call,
   * as it does for {@code Outer.this.node} at a call {@code i.reset(q)}, the result is not that
   * receiver, which a callee cannot assign. It is the assigned field or element with an unknown
   * receiver or array, such as {@code ?.node}, which might be any object's {@code node} field.
   *
   * <p>If {@code atDeclaration} is an element of an array that the call site creates, as {@code
   * #1[0]} is at the call {@code editFirst(p.next)} to a method with a varargs formal parameter,
   * the result is null. In that case, {@code atCallSite} is the argument {@code p.next}, but the
   * callee can assign only the element of the new array, not {@code p.next}.
   *
   * @param atDeclaration an expression in the callee's annotation, as written at the declaration of
   *     the callee
   * @param atCallSite {@code atDeclaration}, viewpoint-adapted to the call site
   * @param receiver the receiver of the call, or null if there is none
   * @param arguments the arguments of the call
   * @return the expression that the callee might assign, or null if it cannot assign {@code
   *     atDeclaration} or if assigning it is not visible at the call site
   */
  @SuppressWarnings("interning:not.interned") // `atCallSite` is `receiver` only if overapproximated
  private static @Nullable JavaExpression callAssignmentTarget(
      JavaExpression atDeclaration,
      JavaExpression atCallSite,
      @Nullable JavaExpression receiver,
      List<JavaExpression> arguments) {
    if (!calleeMightAssign(atDeclaration)) {
      return null;
    }
    // The array might itself be an element of an array that the call site creates, as `#1[0]` is in
    // `#1[0][1]`.
    if (atDeclaration instanceof ArrayAccess arrayAccess
        && ArrayAccess.resolveInitializers(
                ViewpointAdaptJavaExpression.viewpointAdapt(arrayAccess.getArray(), arguments))
            instanceof ArrayCreation) {
      return null;
    }
    if (receiver == null || atCallSite != receiver) {
      return atCallSite;
    }
    // `atCallSite` overapproximates `atDeclaration`, which is a field or element that is reached
    // through an enclosing instance of the callee's receiver.  That enclosing instance is not
    // nameable at the call site.
    if (atDeclaration instanceof FieldAccess fieldAccess) {
      JavaExpression fieldReceiver = fieldAccess.getReceiver();
      return new FieldAccess(
          new Unknown(fieldReceiver.getType(), fieldReceiver.toString()),
          fieldAccess.getType(),
          fieldAccess.getField());
    }
    if (atDeclaration instanceof ArrayAccess arrayAccess) {
      JavaExpression array = arrayAccess.getArray();
      JavaExpression index = arrayAccess.getIndex();
      // A literal index denotes the same slot at the call site.  Any other index is written in
      // terms of the callee, so it is not known at the call site.
      return new ArrayAccess(
          arrayAccess.getType(),
          new Unknown(array.getType(), array.toString()),
          index instanceof ValueLiteral ? index : new Unknown(index.getType(), index.toString()));
    }
    return atCallSite;
  }

  /**
   * Returns true if a callee whose {@link SideEffectsOnly} annotation lists the given expression
   * might assign to that expression itself, in the sense of {@link
   * SideEffect#callAssignmentTarget}.
   *
   * <p>A callee cannot assign a final field, even if its receiver might be assigned: the annotation
   * does not permit the callee to assign the receiver. For example, if a callee's annotation lists
   * {@code "#1.next.fixed"}, where {@code next} is not final and {@code fixed} is final, the callee
   * can assign neither {@code p.next} nor {@code p.next.fixed}.
   *
   * <p>Nor can a callee assign a method call, such as {@code p.getCell()}, even if it might modify
   * the object that the call returns. Only a non-final field and an array element can be assigned.
   *
   * @param atDeclaration an expression in the callee's annotation, as written at the declaration of
   *     the callee
   * @return true if the callee might assign to {@code atDeclaration}
   */
  private static boolean calleeMightAssign(JavaExpression atDeclaration) {
    if (atDeclaration instanceof FieldAccess fieldAccess) {
      return !fieldAccess.isFinal();
    }
    return atDeclaration instanceof ArrayAccess;
  }

  /**
   * Returns a function that maps each enclosing instance, such as {@code Outer.this}, in {@code
   * atDeclaration} to the expression for it at the given {@code new} expression. Returns null if
   * there is no such expression for one of them, or if {@code atDeclaration} mentions the object
   * under construction.
   *
   * <p>For example, for {@code outer.new Inner()}, the function maps {@code Outer.this} to {@code
   * outer}. For {@code new Inner()}, which passes an enclosing instance that the call site does not
   * write (JLS 15.9.2), it maps {@code Outer.this} to {@code this} in the code of {@code Outer},
   * and to {@code Outer.this} in the code of another inner class of {@code Outer}.
   *
   * @param atDeclaration an expression written at the declaration of the constructor
   * @param node a call to the constructor
   * @param calleeThisType the type of the object under construction
   * @return a function from enclosing instances to their expressions at {@code node}, or null
   */
  private @Nullable UnaryOperator<JavaExpression> enclosingInstanceAtCreation(
      JavaExpression atDeclaration, NewClassTree node, TypeMirror calleeThisType) {
    List<ThisReference> thisReferences = thisReferences(atDeclaration);
    if (thisReferences.isEmpty()) {
      return UnaryOperator.identity();
    }
    for (ThisReference thisReference : thisReferences) {
      if (!isPossiblyEnclosingInstance(thisReference.getType(), calleeThisType)) {
        // `atDeclaration` mentions the object under construction.
        return null;
      }
    }
    TypeElement createdClass = TypesUtils.getTypeElement(calleeThisType);
    if (createdClass == null) {
      return null;
    }
    if (createdClass.getNestingKind() == NestingKind.LOCAL
        || createdClass.getNestingKind() == NestingKind.ANONYMOUS) {
      // The call site is within the scope of the local or anonymous class, so an enclosing instance
      // of the class is also `this` or an enclosing instance at the call site.
      return UnaryOperator.identity();
    }
    if (!(createdClass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass)) {
      return null;
    }
    ExpressionTree enclosingTree = node.getEnclosingExpression();
    JavaExpression immediatelyEnclosingInstance;
    if (enclosingTree != null) {
      immediatelyEnclosingInstance = expressionFromTree(enclosingTree, thisType);
    } else {
      TypeMirror enclosingType =
          LocalAssignmentScanner.implicitReceiverType(createdClass, thisType);
      if (enclosingType == null) {
        return null;
      }
      immediatelyEnclosingInstance = new ThisReference(enclosingType);
    }
    TypeMirror immediatelyEnclosingType = immediatelyEnclosingClass.asType();
    if (immediatelyEnclosingInstance instanceof ThisReference
        && isSameClass(immediatelyEnclosingInstance.getType(), immediatelyEnclosingType)) {
      // The call site is within the immediately enclosing class, so each enclosing instance is
      // written in the same way there.
      return UnaryOperator.identity();
    }
    for (ThisReference thisReference : thisReferences) {
      if (!isSameClass(thisReference.getType(), immediatelyEnclosingType)) {
        return null;
      }
    }
    return enclosing -> immediatelyEnclosingInstance;
  }

  /**
   * Returns true if the given reference to an enclosing instance of an object that the given {@code
   * new} expression creates denotes an object that the call site also creates: the immediately
   * enclosing instance, given by an enclosing expression that is itself a {@code new} expression,
   * as in {@code (new Outer()).new Inner()}.
   *
   * @param enclosing a reference to an enclosing instance, such as {@code Outer.this}, written at
   *     the declaration of the created class or of one of its constructors
   * @param node a {@code new} expression
   * @param createdType the type of the object that {@code node} creates
   * @return true if {@code enclosing} denotes an object that the call site creates
   */
  private static boolean isEnclosingInstanceCreatedAt(
      ThisReference enclosing, NewClassTree node, TypeMirror createdType) {
    ExpressionTree enclosingTree = node.getEnclosingExpression();
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    return enclosingTree != null
        && isNewObjectTree(enclosingTree)
        && createdClass != null
        && createdClass.getNestingKind() == NestingKind.MEMBER
        && createdClass.getEnclosingElement() instanceof TypeElement immediatelyEnclosingClass
        && isSameClass(enclosing.getType(), immediatelyEnclosingClass.asType());
  }

  /**
   * Returns the enclosing instances of the object that the given value denotes, written at the call
   * site, if the value is an object that the code being checked created: a {@code new} expression,
   * or a local variable that {@linkplain #freshLocals always holds} {@code null} or such an object.
   * Returns an empty list otherwise. Returns null, after reporting {@code
   * purity.unknown.sideeffectsonly}, if an enclosing instance cannot be written at the call site.
   *
   * <p>Modifying the object itself is not a side effect that is visible to the caller, but a callee
   * that may modify the object may also modify its enclosing instances, which are reached through
   * it (see {@link #containsAsReceiverSameInstances}) and which might have existed before the call.
   * For example, if {@code Inner.bump()} is annotated {@code @SideEffectsOnly("this")}, then {@code
   * new Inner().bump()} may modify {@code Outer.this}.
   *
   * <p>If the value is a {@code new} expression, then the result omits the values that the new
   * object might hold: an argument of the constructor, or a local variable that a local or
   * anonymous class captures. A callee that may modify the object may modify those values too. The
   * caller of this method accounts for them by calling {@link #newObjectContentsSideEffects}.
   *
   * <p>If the value is a local variable, then the result omits the values that the object might
   * hold, and also the enclosing instances of an object of a local or anonymous class whose
   * {@linkplain #capturedValues captured values} are known: {@link #localsWithNonFreshContents}
   * already accounts for them when the local variable itself is checked.
   *
   * @param valueTree the tree at the call site that the callee's expression denotes in its
   *     entirety, or null if there is none; see {@link #callSiteTree}
   * @param value the callee's expression, viewpoint-adapted to the call site; it may be null if
   *     {@code valueTree} is a {@code new} expression
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the enclosing instances of the object that {@code value} denotes, if the code being
   *     checked created it; or null if one cannot be written at the call site
   */
  private @Nullable List<JavaExpression> enclosingInstancesOfFreshValue(
      @Nullable ExpressionTree valueTree,
      @Nullable JavaExpression value,
      Tree node,
      ExecutableElement invokedElem) {
    if (valueTree != null
        && TreeUtils.withoutParensOrReferenceCasts(valueTree) instanceof NewClassTree creation) {
      return enclosingInstancesOfCreatedObject(creation, false, node, invokedElem);
    }
    if (!(value instanceof LocalVariable localVariable)
        || !freshLocals.contains(localVariable.getElement())) {
      return Collections.emptyList();
    }
    // `freshLocalCreationsReaching` scans the statements that precede the call, so avoid calling it
    // for an object that has no enclosing instance, which is the usual case.
    FreshLocalCreations localCreations = freshLocalCreations.get(localVariable.getElement());
    if (localCreations == null) {
      return Collections.emptyList();
    }
    boolean mightHaveEnclosingInstance = false;
    for (NewClassTree creation : localCreations.creations()) {
      if (hasEnclosingInstance(TreeUtils.typeOf(creation))) {
        mightHaveEnclosingInstance = true;
        break;
      }
    }
    if (!mightHaveEnclosingInstance) {
      return Collections.emptyList();
    }
    List<JavaExpression> result = new ArrayList<>(1);
    for (NewClassTree creation :
        freshLocalCreationsReaching(localVariable.getElement(), valueTree, node)) {
      if (capturedValues.containsKey(creation)) {
        // The caller of this method also checks `value` itself, and `localsWithNonFreshContents`
        // accounts for the captured values and the enclosing instances of the object that it holds.
        continue;
      }
      // An enclosing instance that is written in terms of something other than `this` or an
      // effectively final local variable, such as a field or a reassigned local variable, might
      // denote a different object at the call than at the creation.
      List<JavaExpression> enclosing =
          enclosingInstancesOfCreatedObject(creation, true, node, invokedElem);
      if (enclosing == null) {
        return null;
      }
      result.addAll(enclosing);
    }
    return result;
  }

  /**
   * Adds to {@code result} each value that the object that the given {@code new} expression creates
   * might hold, if the value might be a pre-existing object whose modification the {@link
   * SideEffectsOnly} annotation does not permit. The constructor might store its arguments, or the
   * local variables that a local or anonymous class captures, in the new object. The same holds for
   * an enclosing instance that is itself given by a {@code new} expression, as in {@code (new
   * Outer(n)).new Inner()}, which is reached through the new object.
   *
   * <p>{@link #isDisallowedSideEffectedExpression} returns true for each added expression. A value
   * that has no such {@link JavaExpression} is represented by an {@link Unknown}.
   *
   * <p>This method disregards the enclosing instances that are not new, which {@link
   * #enclosingInstancesOfCreatedObject} returns.
   *
   * <p>Only {@link #report} may call this method, because the result depends on {@link
   * #localsWithNonFreshContents} and on the assignments that callees might perform.
   *
   * @param creation a {@code new} expression
   * @param sideEffect the side effect of the call that may modify the new object; see {@link
   *     #newObjectContents}
   * @param result the list to which to add the values
   */
  private void addUnpermittedContents(
      NewClassTree creation, SideEffect sideEffect, List<JavaExpression> result) {
    int call = sideEffect.callIfSingleExecution();
    if (LocalAssignmentScanner.mightRetainCapturedValues(creation)) {
      CapturedValues captured = capturedValues.get(creation);
      if (captured == null) {
        // What the object captures is not known.
        result.add(new Unknown(creation));
      } else {
        for (VariableElement local : captured.locals()) {
          if (!areCapturedLocalsFreshOrPermitted(Collections.singleton(local), call)) {
            JavaExpression content = new LocalVariable(local);
            result.add(
                isDisallowedContent(content, sideEffect)
                    ? content
                    : new Unknown(local.asType(), local.toString()));
          }
        }
      }
    }
    if (!LocalAssignmentScanner.copiesArguments(creation)) {
      for (ExpressionTree argument : creation.getArguments()) {
        if (!isFreshOrPermittedContent(argument, call)) {
          JavaExpression content = expressionFromTree(argument, thisType);
          result.add(isDisallowedContent(content, sideEffect) ? content : new Unknown(argument));
        }
      }
    }
    ExpressionTree enclosingTree = creation.getEnclosingExpression();
    if (enclosingTree != null
        && TreeUtils.withoutParensOrReferenceCasts(enclosingTree)
            instanceof NewClassTree enclosingCreation) {
      addUnpermittedContents(enclosingCreation, sideEffect, result);
    }
  }

  /**
   * Returns true if {@link #isDisallowedSideEffectedExpression} returns true for the modification
   * of the given value by the call that performs the given side effect.
   *
   * @param content the value of an expression that a new object might hold
   * @param sideEffect the side effect of the call that may modify the new object
   * @return true if the call's modification of {@code content} is not permitted
   */
  private boolean isDisallowedContent(JavaExpression content, SideEffect sideEffect) {
    return isDisallowedSideEffectedExpression(
        new SideEffect(
            sideEffect.tree(),
            content,
            false,
            sideEffect.call(),
            null,
            sideEffect.singleExecutionSite()));
  }

  /**
   * Returns the enclosing instances of the object that the given {@code new} expression creates,
   * written in the code being checked, other than an enclosing instance that the {@code new}
   * expression also {@linkplain #isEnclosingInstanceCreatedAt creates}. Returns null, after
   * reporting {@code purity.unknown.sideeffectsonly}, if one of them cannot be written there.
   *
   * <p>An enclosing instance of a superclass part of the object, such as that of {@code Base} in an
   * object of class {@code Sub extends Base}, is chosen by the constructor of {@code Sub}. If it is
   * {@linkplain #inTermsOfCreatedClass known to be an enclosing instance of the object itself},
   * then the result already contains it. Otherwise, it cannot be written in the code being checked.
   *
   * <p>If the object is of a local or anonymous class whose {@linkplain #capturedValues captured
   * values} are known, then the result omits each enclosing instance that the object does not use.
   *
   * @param creation a {@code new} expression
   * @param onlyThis true if each enclosing instance must be written as an expression that
   *     {@linkplain #denotesSameObjectThroughout denotes the same object throughout} the code being
   *     checked, such as {@code Outer.this} or an effectively final local variable
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the enclosing instances of the object that {@code creation} creates, or null
   */
  private @Nullable List<JavaExpression> enclosingInstancesOfCreatedObject(
      NewClassTree creation, boolean onlyThis, Tree node, ExecutableElement invokedElem) {
    TypeMirror createdType = TreeUtils.typeOf(creation);
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    if (createdClass == null) {
      return Collections.emptyList();
    }
    CapturedValues captured = capturedValues.get(creation);
    // If `captured` is non-null, then no constructor of the class or of a superclass chooses an
    // arbitrary enclosing instance, as `owner.super()` does, so the enclosing instance of a
    // superclass part is that of a class that lexically encloses the class being constructed, and
    // therefore also an enclosing instance of the object's own class (JLS 8.8.7.1).
    if (captured == null) {
      for (TypeMirror superclass = createdClass.getSuperclass();
          superclass instanceof DeclaredType declaredSuperclass;
          superclass = ((TypeElement) declaredSuperclass.asElement()).getSuperclass()) {
        List<TypeMirror> superclassEnclosingTypes = new ArrayList<>(0);
        addEnclosingInstanceTypes(superclass, superclassEnclosingTypes);
        for (TypeMirror enclosingType : superclassEnclosingTypes) {
          if (inTermsOfCreatedClass(new ThisReference(enclosingType), superclass, createdType)
              == null) {
            checker.reportErrorOnce(
                node,
                "purity.unknown.sideeffectsonly",
                ElementUtils.getSimpleDescription(invokedElem));
            return null;
          }
        }
      }
    }
    // The instances that enclose the code being checked, which the object reaches only if
    // `captured` says that it uses one.
    List<TypeMirror> unusedEnclosingTypes = new ArrayList<>(1);
    if (captured != null && !captured.enclosingInstance()) {
      unusedEnclosingTypes.add(thisType);
      addEnclosingInstanceTypes(thisType, unusedEnclosingTypes);
    }
    List<TypeMirror> enclosingTypes = new ArrayList<>(1);
    addEnclosingInstanceTypes(createdType, enclosingTypes);
    List<JavaExpression> result = new ArrayList<>(enclosingTypes.size());
    for (TypeMirror enclosingType : enclosingTypes) {
      if (unusedEnclosingTypes.stream().anyMatch(t -> isSameClass(t, enclosingType))) {
        continue;
      }
      ThisReference enclosing = new ThisReference(enclosingType);
      if (isEnclosingInstanceCreatedAt(enclosing, creation, createdType)) {
        // This is the immediately enclosing instance, so `result` is empty, and each farther
        // enclosing instance is an enclosing instance of the new enclosing instance.
        return enclosingInstancesOfNewEnclosingInstance(creation, onlyThis, node, invokedElem);
      }
      UnaryOperator<JavaExpression> enclosingInstance =
          enclosingInstanceAtCreation(enclosing, creation, createdType);
      JavaExpression atCallSite =
          enclosingInstance == null ? null : enclosingInstance.apply(enclosing);
      if (atCallSite == null || (onlyThis && !denotesSameObjectThroughout(atCallSite))) {
        checker.reportErrorOnce(
            node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
        return null;
      }
      result.add(atCallSite);
    }
    return result;
  }

  /**
   * Returns the enclosing instances of the immediately enclosing instance of the object that the
   * given {@code new} expression creates, where the immediately enclosing instance is itself given
   * by a {@code new} expression. Returns null, after reporting {@code
   * purity.unknown.sideeffectsonly}, if one of them cannot be written in the code being checked.
   *
   * <p>For example, for {@code (new Middle()).new Inner()}, the result is the enclosing instances
   * of the new {@code Middle}. No caller can observe a modification of the new {@code Middle}, but
   * a callee that may modify it may also modify its enclosing instances, which might have existed
   * before the call.
   *
   * @param creation a {@code new} expression for which {@link #isEnclosingInstanceCreatedAt}
   *     returns true
   * @param onlyThis true if each enclosing instance must be written as an expression that
   *     {@linkplain #denotesSameObjectThroughout denotes the same object throughout} the code being
   *     checked
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method or constructor; used for diagnostics
   * @return the enclosing instances of the new immediately enclosing instance, or null
   */
  private @Nullable List<JavaExpression> enclosingInstancesOfNewEnclosingInstance(
      NewClassTree creation, boolean onlyThis, Tree node, ExecutableElement invokedElem) {
    ExpressionTree enclosingTree = creation.getEnclosingExpression();
    if (enclosingTree != null
        && TreeUtils.withoutParensOrReferenceCasts(enclosingTree)
            instanceof NewClassTree enclosingCreation) {
      return enclosingInstancesOfCreatedObject(enclosingCreation, onlyThis, node, invokedElem);
    }
    return Collections.emptyList();
  }

  /**
   * Returns true if the new enclosing instances of the object that the given {@code new} expression
   * creates hold no pre-existing object whose modification the {@link SideEffectsOnly} annotation
   * does not permit. An enclosing instance is new if it is given by a {@code new} expression, as in
   * {@code (new Outer(n)).new Inner()}, and likewise for its own enclosing instance. Its
   * constructor might store its arguments, or the variables that a local or anonymous class
   * captures, in the new object. A callee that may modify {@code Outer.this} may then modify them.
   *
   * <p>This method disregards the enclosing instances that are not new, which {@link
   * #enclosingInstancesOfNewEnclosingInstance} returns.
   *
   * <p>Only {@link #report} may call this method, because the result depends on {@link
   * #localsWithNonFreshContents} and on the assignments that callees might perform.
   *
   * @param creation a {@code new} expression
   * @param call the integer that identifies the call that may modify the new enclosing instances,
   *     as in {@link SideEffect#call}, if the call executes at most once per execution of the code
   *     being checked; otherwise -1. See {@link #permitsModifyingObject}.
   * @return true if every value that the new enclosing instances of the created object might hold
   *     is fresh or permitted
   */
  private boolean newEnclosingInstanceContentsArePermitted(NewClassTree creation, int call) {
    ExpressionTree enclosingTree = creation.getEnclosingExpression();
    while (enclosingTree != null
        && TreeUtils.withoutParensOrReferenceCasts(enclosingTree)
            instanceof NewClassTree enclosingCreation) {
      if (LocalAssignmentScanner.mightRetainCapturedValues(enclosingCreation)) {
        CapturedValues captured = capturedValues.get(enclosingCreation);
        if (captured == null || !areCapturedLocalsFreshOrPermitted(captured.locals(), call)) {
          return false;
        }
      }
      if (!LocalAssignmentScanner.copiesArguments(enclosingCreation)) {
        for (ExpressionTree argument : enclosingCreation.getArguments()) {
          if (!isFreshOrPermittedContent(argument, call)) {
            return false;
          }
        }
      }
      enclosingTree = enclosingCreation.getEnclosingExpression();
    }
    return true;
  }

  /**
   * Returns true if the given expression denotes the same object everywhere in the code being
   * checked: {@code this}, a qualified {@code this} such as {@code Outer.this}, or an effectively
   * final local variable or formal parameter, as {@code owner} is in {@code Inner i = owner.new
   * Inner(); i.bump();}.
   *
   * @param expr an expression
   * @return true if {@code expr} denotes the same object everywhere in the code being checked
   */
  private static boolean denotesSameObjectThroughout(JavaExpression expr) {
    return expr instanceof ThisReference
        || (expr instanceof LocalVariable localVariable
            && ElementUtils.isEffectivelyFinal(localVariable.getElement()));
  }

  /**
   * Returns the {@code new} expressions, one of which created the receiver of a call, if the
   * receiver is an object that the code being checked created: a {@code new} expression, or a local
   * variable that {@linkplain #freshLocals always holds} {@code null} or such an object. Returns
   * null otherwise.
   *
   * @param receiverTree the receiver at the call site, or null if there is none
   * @param receiver the receiver of the call, or null if it is an object that no caller can refer
   *     to
   * @param node the call site
   * @return the {@code new} expressions that might have created the receiver, or null if the
   *     receiver is not an object that the code being checked created
   */
  private @Nullable List<NewClassTree> freshReceiverCreations(
      @Nullable ExpressionTree receiverTree, @Nullable JavaExpression receiver, Tree node) {
    if (receiverTree != null
        && TreeUtils.withoutParensOrReferenceCasts(receiverTree) instanceof NewClassTree nct) {
      return Collections.singletonList(nct);
    }
    if (receiver instanceof LocalVariable localVariable
        && freshLocals.contains(localVariable.getElement())) {
      return freshLocalCreationsReaching(localVariable.getElement(), receiverTree, node);
    }
    return null;
  }

  /**
   * Returns the {@code new} expressions for objects whose values the given local variable might
   * hold at the given call.
   *
   * <p>An assignment that appears after the call in the source code cannot affect the call, unless
   * a loop contains both, because only a loop transfers control backward. An assignment cannot
   * affect the call either if a later assignment always overwrites it before the call: that is, if
   * the later assignment is a statement of a block, and a subsequent statement of the same block
   * contains the call. The result is an overapproximation: it includes every other assignment to
   * the variable, even one that is overwritten in both branches of an {@code if} statement.
   *
   * <p>The same is true of an assignment to another local variable whose value {@code local} is
   * assigned, as {@code b} is in {@code Node c = b;}. If there is such a variable, then overwriting
   * is disregarded, because {@code c = b} does not overwrite the value that was assigned to {@code
   * b}.
   *
   * <p>Java evaluates the receiver and the arguments of a call from left to right. So an assignment
   * in a later argument does not affect the value of the receiver or of an earlier argument, unless
   * a loop contains the call. For example, the receiver of {@code v.m(v = new C())} is the value
   * that {@code v} held before the assignment.
   *
   * <p>An enhanced {@code for} loop evaluates its expression, and calls {@code iterator()} on the
   * result, once, before its first iteration. So an assignment in the body of the loop does not
   * affect those calls, unless an enclosing loop executes the whole statement again.
   *
   * @param local a local variable in {@link #freshLocals}
   * @param use the receiver or argument of the call whose value is that of {@code local}, or null
   *     if it is not known, in which case every assignment within {@code node} is included
   * @param node the call site, which is the leaf of the current path or a child of that leaf. If it
   *     is an enhanced {@code for} loop, the call is the implicit call to {@code iterator()}.
   * @return the {@code new} expressions whose values {@code local} might hold at {@code node}
   */
  private List<NewClassTree> freshLocalCreationsReaching(
      VariableElement local, @Nullable ExpressionTree use, Tree node) {
    FreshLocalCreations localCreations = freshLocalCreations.get(local);
    if (localCreations == null) {
      return Collections.emptyList();
    }
    List<NewClassTree> creations = localCreations.creations();
    TreePath path = getCurrentPath();
    if (path == null || creations.isEmpty()) {
      return creations;
    }
    CompilationUnitTree root = path.getCompilationUnit();
    SourcePositions positions = checker.getTypeFactory().getTreeUtils().getSourcePositions();
    // The tree after whose evaluation the call occurs.
    Tree evaluated = node instanceof EnhancedForLoopTree loop ? loop.getExpression() : node;
    // The position after which an assignment does not affect the value that the call uses, unless a
    // loop contains the call.
    long useEnd = positions.getEndPosition(root, use == null ? evaluated : use);
    if (useEnd == Diagnostic.NOPOS) {
      return creations;
    }
    // The start of the last assignment to `local` that is always executed before `node`, or
    // `Diagnostic.NOPOS` if none is found.  An assignment before that position cannot reach `node`.
    long reachingStart = Diagnostic.NOPOS;
    // The end of the outermost loop that contains `node` and that might execute again without
    // executing the declarations of `local` and of every local variable whose value it is assigned,
    // or the assignment at `reachingStart`, again; or `useEnd` if there is no such loop.  An
    // assignment before that position might reach `node`.
    long reachingEnd = useEnd;
    // The local variables whose declarations have not yet been found.
    Set<VariableElement> undeclared = new HashSet<>(localCreations.sources());
    // True if `local` is assigned the value of no other local variable, so each of `creations` is
    // assigned directly to `local`.
    boolean noOtherSources = localCreations.sources().size() == 1;
    // The child of `p` that is or contains `evaluated`.
    Tree child = evaluated;
    for (TreePath p = path; p != null; p = p.getParentPath()) {
      Tree tree = p.getLeaf();
      if (tree instanceof MethodTree
          || tree instanceof ClassTree
          || tree instanceof LambdaExpressionTree) {
        break;
      }
      if (tree instanceof BlockTree block) {
        StatementTree overwriting =
            noOtherSources ? lastAssignmentBefore(block, child, local) : null;
        if (overwriting != null) {
          reachingStart = positions.getStartPosition(root, overwriting);
          break;
        }
        undeclared.removeIf(source -> declaresLocal(block, source));
        if (undeclared.isEmpty()) {
          break;
        }
      }
      // An enhanced `for` loop evaluates its expression only once.
      @SuppressWarnings("interning:not.interned") // is `child` this occurrence of the expression?
      boolean isLoopExpression =
          tree instanceof EnhancedForLoopTree enhancedFor && enhancedFor.getExpression() == child;
      child = tree;
      if (tree instanceof ForLoopTree
          || (tree instanceof EnhancedForLoopTree && !isLoopExpression)
          || tree instanceof WhileLoopTree
          || tree instanceof DoWhileLoopTree) {
        long loopEnd = positions.getEndPosition(root, tree);
        if (loopEnd == Diagnostic.NOPOS) {
          return creations;
        }
        reachingEnd = Math.max(reachingEnd, loopEnd);
      }
    }
    List<NewClassTree> result = new ArrayList<>(creations.size());
    for (NewClassTree creation : creations) {
      long creationStart = positions.getStartPosition(root, creation);
      if (creationStart == Diagnostic.NOPOS
          || ((reachingStart == Diagnostic.NOPOS || creationStart >= reachingStart)
              && creationStart < reachingEnd)) {
        result.add(creation);
      }
    }
    return result;
  }

  /**
   * Returns the last statement of the given block that precedes the given statement and that is an
   * assignment to the given local variable, or null if there is none. An assignment that is nested
   * within another statement, such as an {@code if} statement, is disregarded because it might not
   * be executed. An assignment that might retain the local variable's value, such as {@code b =
   * flag ? b : new Node()}, is also disregarded. A declaration of the local variable is not an
   * assignment.
   *
   * @param block a block
   * @param statement a statement of {@code block}
   * @param local a local variable
   * @return the last assignment to {@code local} in {@code block} before {@code statement}, or null
   */
  private static @Nullable StatementTree lastAssignmentBefore(
      BlockTree block, @FindDistinct Tree statement, VariableElement local) {
    StatementTree result = null;
    for (StatementTree s : block.getStatements()) {
      if (s == statement) {
        return result;
      }
      if (s instanceof ExpressionStatementTree expressionStatement
          && TreeUtils.withoutParens(expressionStatement.getExpression())
              instanceof AssignmentTree assignment
          && Objects.equals(local, TreeUtils.elementFromTree(assignment.getVariable()))) {
        Set<VariableElement> valueLocals = new HashSet<>(1);
        addPossibleLocals(assignment.getExpression(), valueLocals);
        if (!valueLocals.contains(local)) {
          result = s;
        }
      }
    }
    // `statement` is not a statement of `block`.
    return null;
  }

  /**
   * Returns true if a statement of the given block, other than one nested within another statement,
   * declares the given local variable.
   *
   * @param block a block
   * @param local a local variable
   * @return true if a statement of {@code block} declares {@code local}
   */
  private static boolean declaresLocal(BlockTree block, VariableElement local) {
    for (StatementTree statement : block.getStatements()) {
      if (statement instanceof VariableTree variable
          && Objects.equals(local, TreeUtils.elementFromDeclaration(variable))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the side effects that a callee performs because its annotation lists {@code
   * atDeclaration}, which mentions an enclosing instance of the callee's class, such as {@code
   * Outer.this}. The side effects are viewpoint-adapted to a call whose receiver is an object that
   * one of the given {@code new} expressions created. Returns null, after reporting {@code
   * purity.unknown.sideeffectsonly}, if {@code atDeclaration} cannot be written at the call site.
   *
   * <p>No expression at the call site denotes the receiver, but one may denote its enclosing
   * instance, which the {@code new} expression determines; see {@link
   * #enclosingInstanceAtCreation}. For example, if {@code Inner.bumpOuter()} is annotated
   * {@code @SideEffectsOnly("Outer.this")}, then in the code of {@code Outer}, {@code new
   * Inner().bumpOuter()} may modify {@code this}. If the new object's class is a subclass of the
   * callee's class, then a constructor chose the enclosing instance of the callee's part of the
   * object. If it cannot be {@linkplain #inTermsOfCreatedClass written in terms of the enclosing
   * instances of the object itself}, then the result is null. The result is null as well if {@code
   * atDeclaration} also mentions the receiver itself, as {@code this.pick(Outer.this)} does.
   *
   * <p>An enclosing instance that the {@code new} expression also {@linkplain
   * #isEnclosingInstanceCreatedAt creates} is omitted from the result, but its own enclosing
   * instances are included. If {@linkplain #newEnclosingInstanceContentsArePermitted it might hold}
   * a pre-existing object whose modification is not permitted, then {@link #report} reports {@code
   * purity.unknown.sideeffectsonly} and disregards the result; see {@link
   * #newEnclosingInstanceCalls}.
   *
   * @param atDeclaration an expression written at the declaration of the callee, normalized by
   *     {@link #normalizeCalleeSideEffectsOnlyExpression}
   * @param calleeThisType the type of {@code this} in {@code atDeclaration}
   * @param creations the {@code new} expressions, one of which created the receiver
   * @param onlyThis true if each enclosing instance must be written as an expression that
   *     {@linkplain #denotesSameObjectThroughout denotes the same object throughout} the code being
   *     checked, because a {@code new} expression might have been evaluated earlier than the call
   * @param arguments the arguments of the call
   * @param node the call site; used for diagnostics
   * @param invokedElem the invoked method; used for diagnostics
   * @param call the integer that identifies the call, as in {@link SideEffect#call}
   * @param singleExecutionSite {@code node}, if the call executes at most once per execution of the
   *     code being checked; otherwise null
   * @return the side effects of the call, written at the call site, for each of {@code creations};
   *     or null
   */
  private @Nullable List<SideEffect> atFreshReceiver(
      JavaExpression atDeclaration,
      TypeMirror calleeThisType,
      List<NewClassTree> creations,
      boolean onlyThis,
      List<JavaExpression> arguments,
      Tree node,
      ExecutableElement invokedElem,
      int call,
      @Nullable Tree singleExecutionSite) {
    List<SideEffect> result = new ArrayList<>(creations.size());
    for (NewClassTree creation : creations) {
      TypeMirror createdType = TreeUtils.typeOf(creation);
      UnaryOperator<JavaExpression> enclosingInstance = null;
      JavaExpression atCreatedClass =
          inTermsOfCreatedClass(atDeclaration, calleeThisType, createdType);
      if (atCreatedClass != null) {
        if (atCreatedClass instanceof ThisReference thisReference
            && isEnclosingInstanceCreatedAt(thisReference, creation, createdType)) {
          // The enclosing instance is new too, as in `(new Outer()).new Inner()`.  Its own
          // enclosing instances might not be, nor might the values that its constructor stored in
          // it, as in `(new Outer(n)).new Inner()`; `report` checks the latter.
          List<JavaExpression> farther =
              enclosingInstancesOfNewEnclosingInstance(creation, onlyThis, node, invokedElem);
          if (farther == null) {
            // The error has been reported.
            return null;
          }
          newEnclosingInstanceCalls.add(
              new NewEnclosingInstanceCall(creation, node, invokedElem, call, singleExecutionSite));
          result.addAll(enclosingInstanceSideEffects(farther, node, call, singleExecutionSite));
          continue;
        }
        enclosingInstance = enclosingInstanceAtCreation(atCreatedClass, creation, createdType);
      }
      boolean stable = true;
      if (atCreatedClass != null && enclosingInstance != null && onlyThis) {
        for (ThisReference thisReference : thisReferences(atCreatedClass)) {
          if (!denotesSameObjectThroughout(enclosingInstance.apply(thisReference))) {
            stable = false;
            break;
          }
        }
      }
      if (atCreatedClass == null || enclosingInstance == null || !stable) {
        checker.reportErrorOnce(
            node, "purity.unknown.sideeffectsonly", ElementUtils.getSimpleDescription(invokedElem));
        return null;
      }
      // `atCreatedClass` does not mention the receiver, so the replacement for it is not used.
      JavaExpression atCallSite =
          replaceThisAndParameters(
              atCreatedClass,
              createdType,
              new ThisReference(createdType),
              enclosingInstance,
              arguments);
      result.add(
          new SideEffect(
              node,
              atCallSite,
              false,
              call,
              callAssignmentTarget(atDeclaration, atCallSite, null, arguments),
              singleExecutionSite));
      List<JavaExpression> enclosing =
          enclosingInstancesOfFreshValue(null, atCallSite, node, invokedElem);
      if (enclosing == null) {
        // The error has been reported.
        return null;
      }
      result.addAll(enclosingInstanceSideEffects(enclosing, node, call, singleExecutionSite));
    }
    return result;
  }

  /**
   * Returns {@code atDeclaration}, which mentions an enclosing instance of the class {@code
   * partType}, written in the code of {@code createdType}, for an object of class {@code
   * createdType}. Returns null if it cannot be written there, or if {@code atDeclaration} mentions
   * {@code this} itself.
   *
   * <p>If the {@code partType} part of the object {@linkplain #partHasSameEnclosingInstances has
   * the same enclosing instances} as the object itself, then the result is {@code atDeclaration}.
   * Otherwise, the immediately enclosing instance of the part might be that of the object, but
   * under a different name. In {@code class Owner { class Parent {} }} and {@code class Derived
   * extends Owner { class Child extends Parent {} }}, the {@code Parent} part of a {@code Child}
   * has the enclosing instance {@code Derived.this}, which the code of {@code Parent} calls {@code
   * Owner.this}. Then the result mentions {@code Derived.this}.
   *
   * @param atDeclaration an expression written in the code of {@code partType}
   * @param partType the type of a superclass of {@code createdType}, or {@code createdType} itself
   * @param createdType the type of an object
   * @return the expression, written in the code of {@code createdType}, or null
   */
  private @Nullable JavaExpression inTermsOfCreatedClass(
      JavaExpression atDeclaration, TypeMirror partType, TypeMirror createdType) {
    if (mentionsOwnThis(atDeclaration, partType)) {
      return null;
    }
    if (partHasSameEnclosingInstances(createdType, partType)) {
      return atDeclaration;
    }
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    TypeElement partClass = TypesUtils.getTypeElement(partType);
    if (createdClass == null
        || partClass == null
        || !(partClass.getEnclosingElement() instanceof TypeElement partEnclosingClass)
        || !partHasSameImmediatelyEnclosingInstance(
            createdClass, partClass, checker.getTypeFactory())) {
      return null;
    }
    TypeElement createdEnclosingClass =
        LocalAssignmentScanner.immediatelyEnclosingInstanceClass(createdClass);
    if (createdEnclosingClass == null) {
      return null;
    }
    for (ThisReference thisReference : thisReferences(atDeclaration)) {
      if (!isSameClass(thisReference.getType(), partEnclosingClass.asType())) {
        // A farther enclosing instance of the part.
        return null;
      }
    }
    // `atDeclaration` mentions no `this` other than the immediately enclosing instance.
    JavaExpression createdEnclosingInstance = new ThisReference(createdEnclosingClass.asType());
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitThisReference(ThisReference thisExpr, Void unused) {
        return createdEnclosingInstance;
      }
    }.convert(atDeclaration);
  }

  /**
   * Returns true if the {@code partClass} part of an object of class {@code createdClass} is known
   * to have the same immediately enclosing instance as the object itself, even if the two classes
   * have different immediately enclosing classes.
   *
   * @param createdClass the class of an object
   * @param partClass a class
   * @param atypeFactory the type factory, used to find the declarations of constructors
   * @return true if {@code partClass} is a superclass of {@code createdClass}, and its part of the
   *     object is known to have the same immediately enclosing instance as the object itself
   */
  private static boolean partHasSameImmediatelyEnclosingInstance(
      TypeElement createdClass, TypeElement partClass, AnnotatedTypeFactory atypeFactory) {
    for (TypeElement c = createdClass; !c.equals(partClass); ) {
      TypeElement enclosingClass = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c);
      if (enclosingClass == null
          || !(c.getSuperclass() instanceof DeclaredType declaredSuperclass)
          || !(declaredSuperclass.asElement() instanceof TypeElement superclass)
          || superclass.getNestingKind() != NestingKind.MEMBER
          || ElementUtils.isStatic(superclass)
          || !(atypeFactory.declarationFromElement(c) instanceof ClassTree classTree)
          || !everyConstructorPasses(classTree, c, superclass, enclosingClass)) {
        return false;
      }
      c = superclass;
    }
    return true;
  }

  /**
   * Returns true if the {@code partType} part of an object of class {@code createdType} is known to
   * have the same enclosing instances as the object itself: the classes are the same, or every
   * constructor of {@code createdType}, and of each class between the two, {@linkplain
   * #passesOwnEnclosingInstance passes on} the enclosing instance.
   *
   * @param createdType the type of an object
   * @param partType the type of a superclass of {@code createdType}, or {@code createdType} itself
   * @return true if the {@code partType} part of the object is known to have the same enclosing
   *     instances as the object itself
   */
  private boolean partHasSameEnclosingInstances(TypeMirror createdType, TypeMirror partType) {
    TypeElement createdClass = TypesUtils.getTypeElement(createdType);
    TypeElement partClass = TypesUtils.getTypeElement(partType);
    return createdClass != null
        && partClass != null
        && mostDerivedClassWithSameEnclosingInstances(
                partClass, createdClass, checker.getTypeFactory())
            .equals(createdClass);
  }

  /**
   * Returns true if the given expression contains a reference to {@code this} itself, as opposed to
   * an enclosing instance such as {@code Outer.this}.
   *
   * @param expr an expression
   * @param exprThisType the type of {@code this} in {@code expr}
   * @return true if {@code expr} contains a reference to {@code this} itself
   */
  private static boolean mentionsOwnThis(JavaExpression expr, TypeMirror exprThisType) {
    for (ThisReference thisReference : thisReferences(expr)) {
      if (!isPossiblyEnclosingInstance(thisReference.getType(), exprThisType)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given side effect, which mutates the value of an expression, is beyond what
   * is listed in the {@link SideEffectsOnly} annotation. That is, all of the following hold:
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
   * @param sideEffect a side effect that mutates the value of an expression
   * @return true if the given side effect is beyond what is listed in the {@link SideEffectsOnly}
   *     annotation
   */
  protected boolean isDisallowedSideEffectedExpression(SideEffect sideEffect) {
    JavaExpression expr = sideEffect.expr();
    if (expr instanceof ArrayAccess arrayAccess
        && arrayAccess.getArray() instanceof ArrayCreation
        && TypesUtils.isImmutableTypeInJdk(expr.getType())) {
      // The expression is an element of an array that the call site creates, such as `#1[0]` at a
      // call `m(i)` to a method `m(float...)`.  Changing the element changes only that array, and
      // the element's value cannot be modified.
      return false;
    }
    return expr.isModifiableByOtherCode()
        && !(isFreshlyAllocated(expr)
            && !mightHoldNonFreshContents(expr, sideEffect.callIfSingleExecution()))
        && !sideEffectsOnlyPermitsModification(sideEffect);
  }

  /**
   * Returns true if the given expression might evaluate to an array or object that holds or
   * reaches, in an element or field, an object that existed before the call and that the {@link
   * SideEffectsOnly} annotation does not permit to be modified. Modifying the value of such an
   * expression might modify that object, even if the array or object itself is freshly allocated.
   * That is, the expression is one of these:
   *
   * <ul>
   *   <li>a local variable in {@link #localsWithNonFreshContents}, other than one that {@linkplain
   *       #holdsNoObjects cannot hold an object}, as an {@code int[]} cannot, or
   *   <li>an array creation expression, such as {@code new Node[] {n}} or the array that a call
   *       site builds out of the arguments to a varargs formal parameter, some element of which
   *       might be a pre-existing modifiable object whose modification the annotation does not
   *       permit.
   * </ul>
   *
   * <p>For example, given {@code @SideEffectsOnly("this")}, this returns false for {@code new
   * Node[] {this.head}}: a callee that modifies the array may modify {@code this.head}.
   *
   * <p>If {@code expr} is passed to a call, then the elements of an array creation expression are
   * evaluated before the call, so the assignments that the call itself might perform do not change
   * them.
   *
   * @param expr an expression
   * @param call the integer that identifies the call that is passed {@code expr}, as in {@link
   *     SideEffect#call}, if the call executes at most once per execution of the code being
   *     checked; otherwise -1. See {@link #permitsModifyingObject}.
   * @return true if the given expression might evaluate to an array or object that holds a
   *     pre-existing object whose modification the {@link SideEffectsOnly} annotation does not
   *     permit
   */
  protected boolean mightHoldNonFreshContents(JavaExpression expr, int call) {
    if (expr instanceof ArrayCreation arrayCreation) {
      for (JavaExpression element : arrayCreation.getInitializers()) {
        if (!isUnmodifiableOrFresh(element, call) && !permitsModificationAsContent(element, call)) {
          return true;
        }
      }
      return false;
    }
    return expr instanceof LocalVariable localVariable
        && localsWithNonFreshContents.contains(localVariable.getElement())
        && !holdsNoObjects(localVariable.getElement());
  }

  /**
   * Returns true if the given variable's value cannot hold or reach a modifiable object, because it
   * is an array whose elements are of primitive type or of an immutable JDK type, as for {@code
   * int[]}. An array such as {@code int[][]} does not qualify: its elements are arrays, which might
   * have existed before the call.
   *
   * @param local a variable
   * @return true if the variable's value is an array that cannot hold a modifiable object
   */
  private static boolean holdsNoObjects(VariableElement local) {
    TypeMirror type = local.asType();
    return type.getKind() == TypeKind.ARRAY
        && TypesUtils.isImmutableTypeInJdk(((ArrayType) type).getComponentType());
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
   * @param call the integer that identifies the call that is passed the array, or -1; see {@link
   *     #mightHoldNonFreshContents}
   * @return true if the value of {@code element} is unmodifiable or fresh
   */
  private boolean isUnmodifiableOrFresh(JavaExpression element, int call) {
    return element instanceof ValueLiteral
        || TypesUtils.isImmutableTypeInJdk(element.getType())
        || (isFreshlyAllocated(element) && !mightHoldNonFreshContents(element, call));
  }

  /**
   * Returns true if the given side effect, which assigns to an expression, is beyond what is listed
   * in the {@link SideEffectsOnly} annotation. That is, all of the following hold:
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
   * <p>The store at {@link SideEffect#singleExecutionSite}, if any, is not considered to change
   * what the receiver or an index of the expression denotes: the store executes only after they are
   * evaluated.
   *
   * <p>This method replaces the former {@code isDisallowedAssignmentTarget(JavaExpression)} and
   * {@code isDisallowedAssignmentTarget(JavaExpression, Tree)}. A subclass that overrode either of
   * those methods must override this one instead.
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
   *       q}. It can also assign {@code a.next = q} after {@code Node a = p;}; see {@link
   *       #isPermittedListedTarget}.
   *   <li>The side effect changes the state of an object {@linkplain #permitsModifyingObject that
   *       the annotation permits modifying}. That object is:
   *       <ul>
   *         <li>the expression itself, if the expression's value is mutated. For example, under
   *             {@code @SideEffectsOnly("#1")}, a method can call {@code reset(p.next)}, where
   *             {@code reset} is annotated as {@code @SideEffectsOnly("#1")}: the call modifies the
   *             object that {@code p.next} denotes, which is reached through {@code p}. The callee
   *             might also modify the objects that are reached through the expression, so the
   *             annotation must permit modifying them too. For example, after {@code p.next = new
   *             Node(q);}, the call {@code reset(p.next)} is not permitted, because {@code reset}
   *             might modify {@code q}.
   *         <li>the expression's receiver, if the expression is a field or array element that is
   *             assigned to. For example, under {@code @SideEffectsOnly("#1")}, a method can assign
   *             {@code p.next.value = 0}, which modifies the object that {@code p.next} denotes.
   *             But if the method first assigns {@code p.next = q}, then {@code p.next.value = 0}
   *             is not permitted: it modifies {@code q}, which the annotation does not permit
   *             modifying.
   *       </ul>
   * </ul>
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
   * <p>The store that assigns to the side effect's expression, if it executes at most once (see
   * {@link SideEffect#singleExecutionSite}), is not considered to change which object the
   * expression's receiver denotes or the value of an index within the expression: Java evaluates
   * them before it performs the store. For example, under the annotation
   * {@code @SideEffectsOnly("#1.getNext()")}, a method can assign {@code p.getNext().value = 1}. A
   * store within a loop gets no such exemption, because a previous iteration might have changed
   * what {@code p.getNext()} returns.
   *
   * <p>Likewise, the assignments that a call might perform are not considered to change what the
   * call's own side effect denotes, if the call executes at most once: before the call, it has not
   * yet assigned anything. A call within a loop gets no such exemption, because a previous
   * execution of the call might have assigned what its side effect is reached through.
   *
   * @param sideEffect a side effect
   * @return true if the {@link SideEffectsOnly} annotation of the method being checked permits the
   *     given side effect
   */
  protected boolean sideEffectsOnlyPermitsModification(SideEffect sideEffect) {
    // If the call might execute more than once, a previous execution of it might have changed what
    // its side effect denotes.
    return sideEffectsOnlyPermitsModificationImpl(
        sideEffect.expr(),
        sideEffect.isAssignmentTarget(),
        sideEffect.callIfSingleExecution(),
        sideEffect.singleExecutionSite());
  }

  /**
   * Implements {@link #sideEffectsOnlyPermitsModification}. This method is not overridable, and it
   * takes an expression rather than a {@link SideEffect}, so that {@link
   * #mightHoldNonFreshContents} and {@link #localsWithNonFreshContents} can call it for an
   * expression that is not the expression of any side effect.
   *
   * @param expr an expression to look for
   * @param isAssignmentTarget true if {@code expr} is assigned to, and false if its value is
   *     mutated
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @param singleExecutionSite if {@code expr} is assigned to, the store that assigns to it,
   *     provided that the store executes at most once per execution of the code being checked;
   *     otherwise null
   * @return true if the {@link SideEffectsOnly} annotation of the method being checked permits the
   *     given side effect
   */
  private boolean sideEffectsOnlyPermitsModificationImpl(
      JavaExpression expr,
      boolean isAssignmentTarget,
      int call,
      @Nullable Tree singleExecutionSite) {
    JavaExpression canonicalExpr =
        canonicalize(expr, thisType, checker.getTypeFactory(), representatives);
    if (!isAssignmentTarget) {
      // The side effect is made by a callee, which might also modify the objects that are reached
      // through `expr`.  If `expr` is reached from an alias, as `a.next` is after `Node a = p;`,
      // the side effect is permitted if it is permitted through each value of the alias.
      return permitsModifyingObject(canonicalExpr, false, call, null)
          || permitsModifyingThroughRootAlias(
              canonicalExpr, false, call, null, new HashSet<>(1), new HashSet<>(1))
          || (canonicalExpr instanceof LocalVariable local
              && call != -1
              && isPermittedAliasForCall(local, call));
    }
    if (isPermittedListedTarget(
        canonicalExpr, call, singleExecutionSite, new HashSet<>(1), new HashSet<>(1))) {
      return true;
    }
    // The object whose state the side effect changes.  A static field is not part of any object,
    // even if it is accessed through an expression such as `p.next.staticField`:  `canonicalize`
    // makes its declaring class its receiver, and assigning to it changes the state of that class.
    JavaExpression modified = receiverOfTarget(canonicalExpr);
    if (modified == null) {
      return false;
    }
    if (permitsModifyingObject(modified, true, call, singleExecutionSite)) {
      return true;
    }
    if (modified instanceof LocalVariable local) {
      return singleExecutionSite != null
          && isPermittedAliasAtSite(local, call, singleExecutionSite, new HashSet<>(1));
    }
    return permitsModifyingThroughRootAlias(
        modified, true, call, singleExecutionSite, new HashSet<>(1), new HashSet<>(1));
  }

  /**
   * Returns true if a store through the given local variable, at the given site, modifies only an
   * object that the {@link SideEffectsOnly} annotation permits modifying: each value that is
   * assigned to the local variable satisfies {@link #permitsModifyingObject} for the store.
   *
   * <p>This is like testing whether the local variable is in {@link #sideEffectsOnlyLocals}, except
   * that the store itself is not considered to change which object a value denotes. The store
   * executes at most once, and it reads the local variable before it executes, so it cannot have
   * changed the object that the local variable holds. For example, under
   * {@code @SideEffectsOnly("this.pick(Outer.this)")}, the store {@code a.val++} is permitted after
   * {@code Cell a = this.pick(Outer.this);}, as {@code this.pick(Outer.this).val++} is. The same
   * holds for {@code b.val++} after {@code Cell b = a;}, because a value that is a local variable
   * is permitted if it satisfies this predicate.
   *
   * @param local a local variable that is the receiver or array of an assignment target, or whose
   *     value is copied, directly or indirectly, to one that is
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @param singleExecutionSite the store, which executes at most once per execution of the code
   *     being checked
   * @param visited the local variables that this check has already examined; this method adds to
   *     it. Every local variable must be permitted for the check to succeed, so examining one twice
   *     would be redundant.
   * @return true if the {@link SideEffectsOnly} annotation permits the store
   */
  private boolean isPermittedAliasAtSite(
      LocalVariable local, int call, Tree singleExecutionSite, Set<LocalVariable> visited) {
    if (!visited.add(local)) {
      return true;
    }
    List<JavaExpression> values = aliasValues.get(local);
    if (values == null) {
      return false;
    }
    for (JavaExpression value : values) {
      if (!permitsModifyingObject(value, true, call, singleExecutionSite)
          && !permitsModifyingThroughRootAlias(
              value, true, call, singleExecutionSite, new HashSet<>(1), new HashSet<>(1))
          && !(value instanceof LocalVariable copied
              && isPermittedAliasAtSite(copied, call, singleExecutionSite, visited))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the {@link SideEffectsOnly} annotation permits the given call to modify the
   * object that the given local variable holds and the objects that are reached through it: each
   * value that is assigned to the local variable satisfies {@link #permitsModifyingObject} for the
   * call.
   *
   * <p>This is like testing whether the local variable is in {@link
   * #sideEffectsOnlyReceiverLocals}, except that the assignments that the call itself might perform
   * are not considered to change which object a value denotes. The call executes at most once, and
   * the local variable is read before it, so the call cannot have changed the object that the local
   * variable holds. For example, under {@code @SideEffectsOnly("#1")}, after {@code Node saved =
   * p.next;}, a call {@code reassignAndClear(new Node[] {saved}, p)} is permitted, as {@code
   * reassignAndClear(new Node[] {p.next}, p)} is, even though {@code reassignAndClear} might assign
   * {@code p.next}. Other calls, and other executions of the call, still count.
   *
   * @param local a local variable that is read before the call
   * @param call the integer that identifies the call, as in {@link SideEffect#call}; the call
   *     executes at most once per execution of the code being checked
   * @return true if the {@link SideEffectsOnly} annotation permits the call to modify the objects
   *     that are reached through {@code local}
   */
  private boolean isPermittedAliasForCall(LocalVariable local, int call) {
    if (localsMightHoldNewObject.contains(local)) {
      // A field of a new object might be an object that existed before the call.
      return false;
    }
    List<JavaExpression> values = aliasValues.get(local);
    if (values == null) {
      return false;
    }
    for (JavaExpression value : values) {
      if (!permitsModifyingObject(value, false, call, null)
          && !permitsModifyingThroughRootAlias(
              value, false, call, null, new HashSet<>(1), new HashSet<>(1))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given expression is reached, through fields and array elements, from a
   * local variable that is assigned only by simple assignments and initializers and that does not
   * hold an object that a {@code new} expression created, and for each value that is assigned to
   * the local variable, the expression with that value in place of the local variable satisfies
   * {@link #permitsModifyingObject} or this predicate.
   *
   * <p>For example, under {@code @SideEffectsOnly("#1.next")}, after {@code Node alias = p;}, the
   * annotation permits modifying the object that {@code alias.next} denotes, as it does for {@code
   * p.next}. {@link #permitsModifyingObject} checks each substituted expression for redirection, so
   * after a store of a pre-existing object into {@code p.next}, the annotation does not permit it.
   *
   * <p>The local variable must not hold a new object, because a field of a new object might be an
   * object that existed before the call.
   *
   * <p>The recursion tracks the expressions that it is checking. An expression that is already
   * being checked, such as {@code a.next} after {@code a = p; if (flag) a = a;}, adds nothing to
   * the check: Java's definite assignment rules ensure that a cycle of copies starts from a value
   * that is checked. A different expression that starts from a local variable that is already being
   * substituted, such as {@code a.next.next} after {@code a = a.next;}, is rejected, because
   * substitution could make the expression grow without bound. An expression that a completed check
   * of another alternative examined, such as {@code p.next} after {@code a = p; b = p; c = flag ? a
   * : b;}, is not checked again: a check that fails makes the whole check fail, so every completed
   * check succeeded.
   *
   * @param objectExpr an expression for an object whose state a side effect changes, or through
   *     which the side effect reaches the object whose state it changes
   * @param isModifiedObject true if the side effect changes the state of the object that {@code
   *     objectExpr} denotes, and false if it changes the state of an object that is reached through
   *     {@code objectExpr}; see {@link #permitsModifyingObject}
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @param singleExecutionSite the store that the side effect performs, if it executes at most once
   *     per execution of the code being checked; otherwise null. See {@link #isNotRedirected}.
   * @param active the expressions that enclosing calls of this method are checking; used to stop
   *     the recursion
   * @param completed expressions that completed calls of this method, within the same outermost
   *     call, found to be permitted; this method adds to it
   * @return true if the {@link SideEffectsOnly} annotation permits modifying the object that {@code
   *     objectExpr} denotes, because of the values of the local variable that it is reached from
   */
  private boolean permitsModifyingThroughRootAlias(
      JavaExpression objectExpr,
      boolean isModifiedObject,
      int call,
      @Nullable Tree singleExecutionSite,
      Set<JavaExpression> active,
      Set<JavaExpression> completed) {
    if (!(objectExpr instanceof FieldAccess || objectExpr instanceof ArrayAccess)) {
      return false;
    }
    JavaExpression root = chainRoot(objectExpr);
    if (!(root instanceof LocalVariable local) || localsMightHoldNewObject.contains(local)) {
      return false;
    }
    if (active.contains(objectExpr) || completed.contains(objectExpr)) {
      // This expression is being checked by an enclosing call, or was found to be permitted.
      return true;
    }
    for (JavaExpression activeExpr : active) {
      if (chainRoot(activeExpr).equals(local)) {
        // The substitution grows the expression.
        return false;
      }
    }
    List<JavaExpression> values = aliasValues.get(local);
    if (values == null) {
      return false;
    }
    active.add(objectExpr);
    try {
      for (JavaExpression value : withoutDuplicateLocals(values)) {
        JavaExpression substituted =
            canonicalize(
                withRoot(objectExpr, value), thisType, checker.getTypeFactory(), representatives);
        if (!permitsModifyingObject(substituted, isModifiedObject, call, singleExecutionSite)
            && !permitsModifyingThroughRootAlias(
                substituted, isModifiedObject, call, singleExecutionSite, active, completed)) {
          return false;
        }
      }
      addCompleted(objectExpr, completed);
      return true;
    } finally {
      active.remove(objectExpr);
    }
  }

  /**
   * Adds {@code expr} to {@code completed}, unless {@code expr} contains {@code this}. {@link
   * JavaExpression#equals} does not distinguish {@code this} from an enclosing instance, so a later
   * lookup of a different expression might find such an expression.
   *
   * @param expr an expression that was found to be permitted
   * @param completed the set to add to
   */
  private static void addCompleted(JavaExpression expr, Set<JavaExpression> completed) {
    if (thisReferences(expr).isEmpty()) {
      completed.add(expr);
    }
  }

  /**
   * Returns the expression that the given chain of non-static field accesses and array accesses
   * starts from. For example, for {@code alias.next.items[i]}, this returns {@code alias}. Returns
   * {@code expr} itself if it is neither a non-static field access nor an array access.
   *
   * @param expr an expression
   * @return the expression that {@code expr} starts from
   */
  private static JavaExpression chainRoot(JavaExpression expr) {
    JavaExpression e = expr;
    while (true) {
      if (e instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else {
        return e;
      }
    }
  }

  /**
   * Returns the given chain of non-static field accesses and array accesses, with the given
   * expression in place of the local variable that the chain starts from, both in the chain and in
   * each array index. For example, for {@code alias.next.items[alias.index]} and {@code p}, this
   * returns {@code p.next.items[p.index]}.
   *
   * <p>If {@code root} contains an array access, then the array indexes are left unchanged; {@link
   * #withIndexAliasesResolved} resolves the local variables in them. Otherwise, repeated
   * substitution could yield an expression of exponential size, as after {@code a1 =
   * a0.children[a0.index]; a2 = a1.children[a1.index];} and so on, because each replacement of a
   * local variable would double the number of occurrences of the next one.
   *
   * @param expr a chain of non-static field accesses and array accesses that starts from a local
   *     variable
   * @param root the expression to start the result from
   * @return {@code expr}, starting from {@code root}
   */
  private static JavaExpression withRoot(JavaExpression expr, JavaExpression root) {
    JavaExpression oldRoot = chainRoot(expr);
    boolean convertIndexes = !root.containsOfClass(ArrayAccess.class);
    JavaExpressionConverter indexConverter =
        new JavaExpressionConverter() {
          @Override
          protected JavaExpression visitLocalVariable(LocalVariable localVarExpr, Void unused) {
            return convertIndexes && localVarExpr.equals(oldRoot) ? root : localVarExpr;
          }
        };
    return withRoot(expr, root, indexConverter);
  }

  /**
   * Returns the given chain of non-static field accesses and array accesses, with the given
   * expression in place of the expression that the chain starts from, and with each array index
   * converted by the given converter.
   *
   * @param expr a chain of non-static field accesses and array accesses
   * @param root the expression to start the result from
   * @param indexConverter converts each array index
   * @return {@code expr}, starting from {@code root}
   */
  private static JavaExpression withRoot(
      JavaExpression expr, JavaExpression root, JavaExpressionConverter indexConverter) {
    if (expr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      return new FieldAccess(
          withRoot(fieldAccess.getReceiver(), root, indexConverter),
          fieldAccess.getType(),
          fieldAccess.getField());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return new ArrayAccess(
          arrayAccess.getType(),
          withRoot(arrayAccess.getArray(), root, indexConverter),
          indexConverter.convert(arrayAccess.getIndex()));
    } else {
      return root;
    }
  }

  /**
   * Returns the given expression, with each array index in it written as in the {@link
   * SideEffectsOnly} annotation if the two surely have the same value. If the expression or one of
   * its receivers equals a listed expression except that local variables in its array indexes are
   * aliases of what the annotation lists, then that listed expression replaces it. For example,
   * under {@code @SideEffectsOnly("#1.children[#1.index]")}, after {@code Indexed b = p;}, the
   * result for {@code p.children[b.index]} is {@code p.children[p.index]}.
   *
   * <p>The result assumes that the value of the listed index does not change. A client must test
   * that; see {@link #mightChangeIndexWithin}.
   *
   * @param expr a canonicalized expression
   * @return {@code expr}, with aliases in its array indexes resolved
   */
  private JavaExpression withIndexAliasesResolved(JavaExpression expr) {
    if (!expr.containsOfClass(ArrayAccess.class)) {
      return expr;
    }
    for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
      if (seOnlyExpression.containsOfClass(ArrayAccess.class)
          && isListedUpToIndexAliases(expr, seOnlyExpression)) {
        return seOnlyExpression;
      }
    }
    if (expr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      return new FieldAccess(
          withIndexAliasesResolved(fieldAccess.getReceiver()),
          fieldAccess.getType(),
          fieldAccess.getField());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return new ArrayAccess(
          arrayAccess.getType(),
          withIndexAliasesResolved(arrayAccess.getArray()),
          arrayAccess.getIndex());
    } else {
      return expr;
    }
  }

  /**
   * Returns true if the given expressions are the same chain of non-static field accesses and array
   * accesses, starting from the same expression, and each array index in {@code expr} {@linkplain
   * #hasListedValue surely has the value} of the corresponding one in {@code listed}.
   *
   * @param expr a canonicalized expression
   * @param listed an expression in the {@link SideEffectsOnly} annotation, or a receiver of one
   * @return true if {@code expr} is {@code listed}, except for aliases in its array indexes
   */
  private boolean isListedUpToIndexAliases(JavaExpression expr, JavaExpression listed) {
    if (expr instanceof ArrayAccess access && listed instanceof ArrayAccess listedAccess) {
      return isListedUpToIndexAliases(access.getArray(), listedAccess.getArray())
          && hasListedValue(
              access.getIndex(), listedAccess.getIndex(), false, new IdentityHashMap<>(2));
    }
    if (expr instanceof FieldAccess access
        && listed instanceof FieldAccess listedAccess
        && !access.isStatic()
        && access.getField().equals(listedAccess.getField())) {
      return isListedUpToIndexAliases(access.getReceiver(), listedAccess.getReceiver());
    }
    return expr.syntacticEquals(listed)
        && sameInstances(thisReferences(expr), thisReferences(listed), thisType);
  }

  /**
   * Returns true if {@code expr} surely has the same value as {@code listed}, assuming that no
   * assignment changes the value of {@code listed}: the two are equal, except that {@code expr} may
   * contain a local variable in place of a part of {@code listed} if every value that is assigned
   * to the local variable satisfies this predicate for that part.
   *
   * @param expr an expression within an array index, or a value that is assigned to a local
   *     variable in it
   * @param listed an expression within an array index of the {@link SideEffectsOnly} annotation
   * @param isDereferenced true if evaluating the expression that contains {@code expr} throws an
   *     exception if {@code expr} is {@code null}
   * @param visited for each part of the annotation, the local variables that have been compared
   *     with it, each paired with the value of {@code isDereferenced} for the comparison; this
   *     method adds to it. Every comparison must succeed for the whole comparison to succeed, so
   *     making one twice would be redundant. A comparison with {@code isDereferenced} true does not
   *     make one with it false redundant, because only the latter fails if a local variable might
   *     be {@code null}. Java's definite assignment rules ensure that a cycle of copies starts from
   *     a value that is compared.
   * @return true if {@code expr} surely has the same value as {@code listed}
   */
  private boolean hasListedValue(
      JavaExpression expr,
      JavaExpression listed,
      boolean isDereferenced,
      IdentityHashMap<JavaExpression, Set<IPair<LocalVariable, Boolean>>> visited) {
    if (expr.syntacticEquals(listed)
        && sameInstances(thisReferences(expr), thisReferences(listed), thisType)) {
      return true;
    }
    if (expr instanceof LocalVariable local) {
      List<JavaExpression> values = aliasValues.get(local);
      if (values == null
          || values.isEmpty()
          || incrementedLocals.contains(local.getElement())
          || localsMightHoldNewObject.contains(local)
          || (!isDereferenced && localsMightBeAssignedNull.contains(local))) {
        return false;
      }
      if (!visited
          .computeIfAbsent(listed, k -> new HashSet<>(2))
          .add(IPair.of(local, isDereferenced))) {
        return true;
      }
      TypeKind localKind = local.getType().getKind();
      for (JavaExpression value : values) {
        TypeKind valueKind = value.getType().getKind();
        if ((localKind.isPrimitive() || valueKind.isPrimitive()) && localKind != valueKind) {
          // The assignment converts the value, which might change it.
          return false;
        }
        if (!hasListedValue(
            canonicalize(value, thisType, checker.getTypeFactory(), representatives),
            listed,
            isDereferenced,
            visited)) {
          return false;
        }
      }
      return true;
    }
    if (expr instanceof FieldAccess access && listed instanceof FieldAccess listedAccess) {
      return !access.isStatic()
          && access.getField().equals(listedAccess.getField())
          && hasListedValue(access.getReceiver(), listedAccess.getReceiver(), true, visited);
    } else if (expr instanceof ArrayAccess access && listed instanceof ArrayAccess listedAccess) {
      return hasListedValue(access.getArray(), listedAccess.getArray(), true, visited)
          && hasListedValue(access.getIndex(), listedAccess.getIndex(), false, visited);
    } else if (expr instanceof MethodCall call && listed instanceof MethodCall listedCall) {
      List<JavaExpression> arguments = call.getArguments();
      List<JavaExpression> listedArguments = listedCall.getArguments();
      if (!call.getElement().equals(listedCall.getElement())
          || arguments.size() != listedArguments.size()
          || !hasListedValue(call.getReceiver(), listedCall.getReceiver(), true, visited)) {
        return false;
      }
      for (int i = 0; i < arguments.size(); i++) {
        if (!hasListedValue(arguments.get(i), listedArguments.get(i), false, visited)) {
          return false;
        }
      }
      return true;
    } else if (expr instanceof UnaryOperation unary
        && listed instanceof UnaryOperation listedUnary) {
      return unary.getOperationKind() == listedUnary.getOperationKind()
          && hasListedValue(unary.getOperand(), listedUnary.getOperand(), false, visited);
    } else if (expr instanceof BinaryOperation binary
        && listed instanceof BinaryOperation listedBinary) {
      return binary.getOperationKind() == listedBinary.getOperationKind()
          && hasListedValue(binary.getLeft(), listedBinary.getLeft(), false, visited)
          && hasListedValue(binary.getRight(), listedBinary.getRight(), false, visited);
    } else {
      return false;
    }
  }

  /**
   * Returns the given values of a local variable, without duplicate local variables. A conditional
   * expression whose branches are the same local variable, as in {@code flag ? a : a}, yields that
   * local variable twice; checking it once suffices. Other values are retained even if they are
   * equal, because {@link JavaExpression#equals} does not distinguish {@code this} from an
   * enclosing instance.
   *
   * @param values the values that are assigned to a local variable
   * @return {@code values}, without duplicate local variables
   */
  private static List<JavaExpression> withoutDuplicateLocals(List<JavaExpression> values) {
    if (values.size() < 2) {
      return values;
    }
    List<JavaExpression> result = new ArrayList<>(values.size());
    Set<JavaExpression> seenLocals = new HashSet<>(values.size());
    for (JavaExpression value : values) {
      if (!(value instanceof LocalVariable) || seenLocals.add(value)) {
        result.add(value);
      }
    }
    return result;
  }

  /**
   * Returns the receiver of the given assignment target, if it is a field access, or the array, if
   * it is an array access. Returns null otherwise.
   *
   * @param target an expression that is assigned to
   * @return the receiver or array of {@code target}, or null if it has none
   */
  private static @Nullable JavaExpression receiverOfTarget(JavaExpression target) {
    if (target instanceof FieldAccess fieldAccess) {
      return fieldAccess.getReceiver();
    } else if (target instanceof ArrayAccess arrayAccess) {
      return arrayAccess.getArray();
    } else {
      return null;
    }
  }

  /**
   * Returns true if the given assignment target is listed in the {@link SideEffectsOnly}
   * annotation, as described in {@link #sideEffectsOnlyPermitsModification}, and its receiver (if
   * any) is not redirected. Or, the target is a chain of non-static field accesses and array
   * accesses that starts from a local variable that is assigned only by simple assignments and
   * initializers, and for each value that is assigned to the local variable, the target with that
   * value in place of the local variable satisfies this predicate. For example, if the annotation
   * lists {@code #1.next} and {@code #1.next.value}, then after {@code Node a = p;}, the targets
   * {@code a.next} and {@code a.next.value} satisfy this predicate, but {@code a.other} and {@code
   * a.next.other} do not.
   *
   * <p>Assigning {@code null} or a {@code new} expression to the local variable does not prevent a
   * field or element of the local variable from satisfying this predicate: a field or element of
   * {@code null} cannot be assigned, and assigning a field or element of a new object is not
   * visible to the caller. But assigning a {@code new} expression prevents a deeper target, such as
   * {@code a.next.value}, from satisfying it, because a field of the new object might be an object
   * that existed before the call.
   *
   * @param target a canonicalized expression that is assigned to
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @param singleExecutionSite the store being checked, if it executes at most once per execution
   *     of the code being checked; otherwise null. See {@link #isNotRedirected}.
   * @param active the targets that enclosing calls of this method are checking; used to stop the
   *     recursion
   * @param completed targets that completed calls of this method, within the same outermost call,
   *     found to be permitted; this method adds to it
   * @return true if the {@link SideEffectsOnly} annotation permits assigning to {@code target}
   *     because it lists {@code target}
   */
  private boolean isPermittedListedTarget(
      JavaExpression target,
      int call,
      @Nullable Tree singleExecutionSite,
      Set<JavaExpression> active,
      Set<JavaExpression> completed) {
    target = withIndexAliasesResolved(target);
    JavaExpression receiver = receiverOfTarget(target);
    for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
      // `syntacticEquals` does not distinguish `this` from an enclosing instance such as
      // `Outer.this`; see `containsAsReceiverSameInstances`.
      if (target.syntacticEquals(seOnlyExpression)
          && sameInstances(thisReferences(target), thisReferences(seOnlyExpression), thisType)
          && !mightChangeIndexWithin(seOnlyExpression, call, singleExecutionSite)) {
        // Even a listed target is not permitted if its receiver might denote a different object
        // than on entry.  For example, under `@SideEffectsOnly({"#1.next", "#1.next.value"})`,
        // after `p.next = q;` the target `p.next.value` is `q.value`.
        return receiver == null || isNotRedirected(receiver, true, call, singleExecutionSite);
      }
    }
    if (receiver == null
        || (target instanceof FieldAccess fieldAccess && fieldAccess.isStatic())
        || !(chainRoot(receiver) instanceof LocalVariable local)) {
      return false;
    }
    if (!(receiver instanceof LocalVariable) && localsMightHoldNewObject.contains(local)) {
      // A field of a new object might be an object that existed before the call.
      return false;
    }
    if (active.contains(target)) {
      // The target is being checked by an enclosing call.  If that check fails, then so does the
      // whole check, so this alternative adds nothing to it.  For example, under
      // `@SideEffectsOnly("#1.next")`, after `Node a = p; if (flag) a = a;`, the target `a.next`
      // is permitted.  Java's definite assignment rules ensure that a cycle of copies starts from
      // a value that is checked.
      return true;
    }
    if (completed.contains(target)) {
      // The check of another alternative found the target to be permitted.
      return true;
    }
    for (JavaExpression activeTarget : active) {
      if (chainRoot(activeTarget).equals(local)) {
        // The substitution grows the target, as for `a.next.f` after `a = a.next;`.
        return false;
      }
    }
    List<JavaExpression> values = aliasValues.get(local);
    if (values == null) {
      return false;
    }
    active.add(target);
    try {
      for (JavaExpression value : withoutDuplicateLocals(values)) {
        if (!isPermittedListedTarget(
            canonicalize(
                withRoot(target, value), thisType, checker.getTypeFactory(), representatives),
            call,
            singleExecutionSite,
            active,
            completed)) {
          return false;
        }
      }
      addCompleted(target, completed);
      return true;
    } finally {
      active.remove(target);
    }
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
   *       denotes, in the sense of {@link #mightDenoteReceiverWithin} and {@link
   *       #mightChangeCallResultWithin}. If {@code isModifiedObject} is true, the code being
   *       checked can assign a {@code new} object to {@code objectExpr} itself. The assignments
   *       include those that a call in the code being checked, other than {@code call}, might
   *       perform, in the sense of {@link SideEffect#callAssignmentTarget}. If {@code
   *       isModifiedObject} is false, the code being checked, including a call other than {@code
   *       call}, also does not store an object whose modification the annotation does not permit
   *       into an object that is reached through {@code objectExpr}, in the sense of {@link
   *       #mightStoreUnpermittedBelow}.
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
   * <p>Assigning a formal parameter does not matter if the annotation permits modifying it and the
   * objects that are reached through it. For example, under {@code @SideEffectsOnly({"#1.next",
   * "#2"})}, after {@code p.next = q}, {@code p.next.value++} is permitted. See {@link
   * #storesPermittedParameter}.
   *
   * <p>If the value of {@code objectExpr} is immutable, in the sense of {@link #hasImmutableValue},
   * then an assignment to {@code objectExpr} itself does not matter, only an assignment to a
   * receiver strictly within it. A callee cannot modify such a value; at most, it assigns to the
   * field or array element that {@code objectExpr} denotes. For example, after {@code p.value = 1},
   * {@code p.value} still denotes a field of the same object. But after {@code p.next = q}, {@code
   * p.next.value} denotes a field of {@code q}.
   *
   * <p>Assigning {@code null} or updating a value, as in {@code p.next = null} or {@code
   * p.index++}, does not redirect a field or array access, but it can change what a method call
   * within {@code objectExpr} returns. For example, a pure method {@code pick()} might return
   * {@code next == null ? SHARED : next}, so after {@code p.next = null;}, {@code p.pick()} denotes
   * {@code SHARED}.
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
   * @param singleExecutionSite the store that the side effect performs, if it is an assignment that
   *     executes at most once per execution of the code being checked; otherwise null. See {@link
   *     #isNotRedirected}.
   * @return true if the {@link SideEffectsOnly} annotation permits the side effect
   */
  private boolean permitsModifyingObject(
      JavaExpression objectExpr,
      boolean isModifiedObject,
      int call,
      @Nullable Tree singleExecutionSite) {
    return isReachedThroughPermitted(objectExpr, isModifiedObject, call, singleExecutionSite)
        && isNotRedirected(objectExpr, isModifiedObject, call, singleExecutionSite);
  }

  /**
   * Returns true if {@code objectExpr} satisfies the second condition of {@link
   * #permitsModifyingObject}: no assignment in the code being checked might change which object
   * {@code objectExpr} denotes, in the sense of {@link #mightDenoteReceiverWithin} and {@link
   * #mightChangeCallResultWithin}. If {@code isModifiedObject} is true, the code being checked can
   * assign a {@code new} object to {@code objectExpr} itself. The assignments include those that a
   * call in the code being checked, other than {@code call}, might perform, in the sense of {@link
   * SideEffect#callAssignmentTarget}. The store at {@code singleExecutionSite} does not count as a
   * store that might change which object {@code objectExpr} denotes: that store evaluates {@code
   * objectExpr} before it assigns, as {@code p.pick().value++} does. If {@code isModifiedObject} is
   * false, then also no assignment in the code being checked, including one that a call other than
   * {@code call} might perform, stores an object whose modification the annotation does not permit
   * into an object that is reached through {@code objectExpr}, in the sense of {@link
   * #mightStoreUnpermittedBelow}. If {@code call} is {@link #initialConstructorCall}, no assignment
   * matters, because each one runs only after the call.
   *
   * @param objectExpr an expression for an object
   * @param isModifiedObject true if a side effect changes the state of the object that {@code
   *     objectExpr} denotes, and false if it changes the state of an object that is reached through
   *     {@code objectExpr}
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @param singleExecutionSite the store that the side effect being checked performs, if it is an
   *     assignment that executes at most once per execution of the code being checked; otherwise
   *     null
   * @return true if no assignment in the code being checked might change which object {@code
   *     objectExpr} denotes, or (if {@code isModifiedObject} is false) which objects are reached
   *     through it
   */
  private boolean isNotRedirected(
      JavaExpression objectExpr,
      boolean isModifiedObject,
      int call,
      @Nullable Tree singleExecutionSite) {
    if (call != -1 && call == initialConstructorCall) {
      return true;
    }
    if (!isModifiedObject && mightStoreUnpermittedBelow(objectExpr, call)) {
      return false;
    }
    return isNotRedirectedItself(objectExpr, isModifiedObject, call, singleExecutionSite);
  }

  /**
   * Returns true if no assignment in the code being checked might change which object {@code
   * objectExpr} denotes, as described in {@link #isNotRedirected}, ignoring assignments to fields
   * and elements of objects that are reached through {@code objectExpr}.
   *
   * @param objectExpr an expression for an object
   * @param isModifiedObject true if a side effect changes the state of the object that {@code
   *     objectExpr} denotes, and false if it changes the state of an object that is reached through
   *     {@code objectExpr}
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @param singleExecutionSite the store that the side effect being checked performs, if it is an
   *     assignment that executes at most once per execution of the code being checked; otherwise
   *     null
   * @return true if no assignment in the code being checked might change which object {@code
   *     objectExpr} denotes
   */
  private boolean isNotRedirectedItself(
      JavaExpression objectExpr,
      boolean isModifiedObject,
      int call,
      @Nullable Tree singleExecutionSite) {
    if (objectExpr instanceof LocalVariable
        || objectExpr instanceof ThisReference
        || objectExpr instanceof ClassName) {
      // No store in the code being checked changes which object or class such an expression
      // denotes:  the stores are to expressions other than local variables, and `this` and a class
      // name cannot be assigned.  Nor does a callee:  it cannot assign the caller's local
      // variables.
      return true;
    }
    // If the value of `objectExpr` is immutable, then a callee can only assign to the location that
    // `objectExpr` denotes, so an assignment to `objectExpr` itself is irrelevant.  For example,
    // `p.count = 2;` and a call that assigns a listed `p.count` of type `int` do not interfere, nor
    // do two such calls.  An assignment to a receiver within `objectExpr` still does.
    boolean isImmutable = hasImmutableValue(objectExpr);
    // A store of a permitted object can lead a method to return an object that is not permitted, as
    // for a method that returns `next == null ? this : SHARED`.  So if `objectExpr` contains a call
    // whose result is not known, every store matters.
    boolean dependsOnCall = receiverChainContainsCall(withCallsResolved(objectExpr));
    for (Store store : candidateStores(nonFreshStoreIndex, objectExpr, isImmutable)) {
      // The object under construction is a new object, so a write to one of its own fields is
      // permitted; see the comment about new objects below.
      boolean strictlyWithin =
          isImmutable || (isModifiedObject && storesObjectUnderConstruction(store));
      if (!store.site().equals(singleExecutionSite)
          && mightDenoteReceiverWithin(store.target(), objectExpr, strictlyWithin)
          && (dependsOnCall || !storesPermittedParameter(store))) {
        return false;
      }
    }
    // A new object that is assigned to `objectExpr` itself is not visible to the caller, so a write
    // to one of its own fields is permitted.  But a callee that is passed `objectExpr` might also
    // modify the objects that are reached through it, and a field of the new object might be an
    // object that existed before the call.  A new array of primitives has no such field.
    boolean ignoreObjectExpr = isModifiedObject || isImmutable;
    for (Store store : candidateStores(newStoreIndex, objectExpr, ignoreObjectExpr)) {
      if (!store.site().equals(singleExecutionSite)
          && mightDenoteReceiverWithin(store.target(), objectExpr, ignoreObjectExpr)) {
        return false;
      }
    }
    for (Store store : candidateStores(newPrimitiveArrayStoreIndex, objectExpr, true)) {
      if (!store.site().equals(singleExecutionSite)
          && mightDenoteReceiverWithin(store.target(), objectExpr, true)) {
        return false;
      }
    }
    // Assigning `null` or updating a value does not redirect a field or array access, but it can
    // change what a method call returns.  For example, a pure `pick()` might return
    // `next == null ? SHARED : next`, so after `p.next = null;`, `p.pick()` is `SHARED`.  If
    // `objectExpr` is not reached through a method call, no such store can change it.
    if (receiverChainContainsCall(objectExpr)) {
      for (Store store : otherAssignmentTargets) {
        if (!store.site().equals(singleExecutionSite)
            && mightChangeCallResultWithin(store.target(), objectExpr)) {
          return false;
        }
      }
    }
    for (SideEffect callSideEffect : callAssignments) {
      JavaExpression assigned = callSideEffect.callAssignmentTarget();
      if (assigned != null
          && callSideEffect.call() != call
          && mightDenoteReceiverWithin(
              canonicalize(assigned, thisType, checker.getTypeFactory(), representatives),
              objectExpr,
              isImmutable)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given store in {@link #nonFreshAssignmentTargets} assigns only local
   * variables that always hold the object under construction or {@code null}, as {@code next =
   * self} does after {@code Link self = this;}. A store of an unqualified {@code this} itself is in
   * {@link #newAssignmentTargets} instead.
   *
   * @param store a store in {@link #nonFreshAssignmentTargets}
   * @return true if {@code store} assigns only the object under construction or {@code null},
   *     through local variables
   */
  private boolean storesObjectUnderConstruction(Store store) {
    List<JavaExpression> values = nonFreshStoreValues.get(store);
    if (values == null || values.isEmpty()) {
      return false;
    }
    for (JavaExpression value : values) {
      if (!(value instanceof LocalVariable local)
          || !objectUnderConstructionAliases.getOrDefault(local.getElement(), false)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if every value that the given store in {@link #nonFreshAssignmentTargets} might
   * assign is {@code null}, is immutable, or is a formal parameter that the code being checked does
   * not reassign and whose modification the {@link SideEffectsOnly} annotation permits. An example
   * is {@code p.next = q} under {@code @SideEffectsOnly({"#1", "#2"})}. Such a parameter always
   * denotes the object that it denoted when the method was called.
   *
   * <p>This is stricter than {@link #isPermittedStoredValue}, which also permits a value such as
   * {@code p.prev}. A store might redirect such a value, and {@link #isNotRedirectedItself}, which
   * determines that, calls this method.
   *
   * @param store a store in {@link #nonFreshAssignmentTargets}
   * @return true if {@code store} assigns only formal parameters whose modification is permitted,
   *     immutable values, and {@code null}
   */
  private boolean storesPermittedParameter(Store store) {
    List<JavaExpression> values = nonFreshStoreValues.get(store);
    if (values == null) {
      return false;
    }
    for (JavaExpression value : values) {
      if (value instanceof ValueLiteral || TypesUtils.isImmutableTypeInJdk(value.getType())) {
        continue;
      }
      if (!(value instanceof LocalVariable local)
          || local.getElement().getKind() != ElementKind.PARAMETER
          || !ElementUtils.isEffectivelyFinal(local.getElement())
          || !isReachedThroughPermitted(local, false, -1, null)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the code being checked might store, into a field or an array element of an
   * object that is reached through {@code objectExpr}, an object whose modification the {@link
   * SideEffectsOnly} annotation does not permit. A side effect that might modify any object that is
   * reached through {@code objectExpr}, such as a call to a callee that is annotated
   * {@code @SideEffectsOnly("#1")} and is passed {@code objectExpr}, might then modify the stored
   * object.
   *
   * <p>For example, under {@code @SideEffectsOnly("#1")}, after {@code p.next = q;}, the call
   * {@code touch(p)} is not permitted: {@code touch} might modify {@code p.next.value}, which is
   * {@code q.value}.
   *
   * <p>Any field or element might be reached through {@code objectExpr}, because the checking does
   * not know which objects are reached through it. The exceptions are a field or element of an
   * object that the code being checked created, which is reached through {@code objectExpr} only if
   * the code stores that object somewhere (and that store is itself checked), likewise a field of
   * the object that the constructor being checked creates, and a static field, which is reached
   * only through its declaring class. A store does not count if the stored value cannot be a
   * modifiable object, as for a field of type {@code int} or {@code String}, or if the annotation
   * permits modifying the stored object and the objects that are reached through it, as for {@code
   * p.next = p.prev}. A store of an object that the code being checked created counts, unless the
   * object is an array of primitives: a field of the new object might be an object that existed
   * before the call, as for {@code p.next = new Node(q)}. No modifiable object is reached through
   * an array of primitives or of immutable objects, such as an {@code int[]} or a {@code String[]},
   * so this returns false for one. Likewise, this returns false if the value of {@code objectExpr}
   * is itself immutable, in the sense of {@link #hasImmutableValue}.
   *
   * <p>The stores include the assignments that a call in the code being checked, other than {@code
   * call}, might perform, in the sense of {@link SideEffect#callAssignmentTarget}. The value that
   * such a call stores is not known, so any such store counts unless the assigned field or element
   * cannot hold a modifiable object. For example, under {@code @SideEffectsOnly("#1")}, after
   * {@code setNext(p, SHARED);}, where {@code setNext} is annotated
   * {@code @SideEffectsOnly("#1.next")}, the call {@code touch(p)} is not permitted.
   *
   * @param objectExpr an expression for an object through which a side effect reaches the object
   *     whose state it changes
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it; see {@link #permitsModifyingObject}
   * @return true if the code being checked might store an object whose modification is not
   *     permitted into a field or element of an object that is reached through {@code objectExpr}
   */
  private boolean mightStoreUnpermittedBelow(JavaExpression objectExpr, int call) {
    if (hasImmutableValue(objectExpr)) {
      // No modifiable object is reached through an immutable value.  A callee can at most assign to
      // the field or array element that `objectExpr` denotes.
      return false;
    }
    TypeMirror objectType = objectExpr.getType();
    if (objectType.getKind() == TypeKind.ARRAY
        && TypesUtils.isImmutableTypeInJdk(((ArrayType) objectType).getComponentType())) {
      // No modifiable object is reached through an array of primitives or of immutable objects,
      // such as an `int[]` or a `String[]`.
      return false;
    }
    for (SideEffect callSideEffect : callAssignments) {
      JavaExpression assigned = callSideEffect.callAssignmentTarget();
      if (assigned == null || callSideEffect.call() == call) {
        continue;
      }
      JavaExpression target =
          canonicalize(assigned, thisType, checker.getTypeFactory(), representatives);
      if (mightBeReachedThrough(target, objectExpr)
          && !TypesUtils.isImmutableTypeInJdk(target.getType())) {
        return true;
      }
    }
    for (Store store : nonFreshAssignmentTargets) {
      JavaExpression target = store.target();
      if (mightBeReachedThrough(target, objectExpr)
          && !TypesUtils.isImmutableTypeInJdk(target.getType())
          && !isPermittedStoredValue(store)) {
        return true;
      }
    }
    for (Store store : newAssignmentTargets) {
      JavaExpression target = store.target();
      if (mightBeReachedThrough(target, objectExpr)
          && !TypesUtils.isImmutableTypeInJdk(target.getType())
          && !isPrimitiveArray(target.getType())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the field or array element {@code target} might be part of an object that is
   * reached through {@code objectExpr}, as described in {@link #mightStoreUnpermittedBelow}.
   *
   * @param target a canonicalized expression that the code being checked assigns to
   * @param objectExpr an expression for an object
   * @return true if {@code target} might be part of an object that is reached through {@code
   *     objectExpr}
   */
  private boolean mightBeReachedThrough(JavaExpression target, JavaExpression objectExpr) {
    if (target instanceof FieldAccess fieldAccess) {
      if (fieldAccess.isStatic()) {
        return objectExpr instanceof ClassName
            && fieldAccess.getReceiver().syntacticEquals(objectExpr);
      }
      if (isObjectUnderConstruction(fieldAccess.getReceiver())) {
        // The object under construction did not exist before the call, so it is reached through
        // another object only if the code being checked stores it there, and that store is itself
        // checked.
        return isObjectUnderConstruction(objectExpr);
      }
    }
    return !isPartOfFreshlyAllocated(target);
  }

  /**
   * Returns true if the {@link SideEffectsOnly} annotation permits modifying each object that the
   * given store in {@link #nonFreshAssignmentTargets} might assign, and each object that is reached
   * through it. Each such object satisfies the first condition of {@link #permitsModifyingObject}
   * and is not redirected in the sense of {@link #isNotRedirectedItself}, or it is not modifiable.
   *
   * <p>This does not check stores into objects that are reached through the stored value. That
   * would be redundant: {@link #mightStoreUnpermittedBelow} examines every such store itself.
   *
   * @param store a store in {@link #nonFreshAssignmentTargets}
   * @return true if the annotation permits modifying each object that {@code store} might assign
   */
  private boolean isPermittedStoredValue(Store store) {
    List<JavaExpression> values = nonFreshStoreValues.get(store);
    if (values == null) {
      return false;
    }
    for (JavaExpression value : values) {
      if (value instanceof ValueLiteral || TypesUtils.isImmutableTypeInJdk(value.getType())) {
        continue;
      }
      if (!isReachedThroughPermitted(value, false, -1, null)
          || !isNotRedirectedItself(value, false, -1, null)) {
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
   * @param call the integer that identifies the call that performs the side effect, as in {@link
   *     SideEffect#call}, or -1 if no call performs it. See {@link #mightChangeIndexWithin}.
   * @param singleExecutionSite the store that the side effect performs, if it is an assignment that
   *     executes at most once per execution of the code being checked; otherwise null. See {@link
   *     #mightChangeIndexWithin}.
   * @return true if {@code objectExpr} is listed or is reached through a listed expression or an
   *     alias of one
   */
  @SuppressWarnings("interning:not.interned") // tests whether a recursive call changed its input
  private boolean isReachedThroughPermitted(
      JavaExpression objectExpr,
      boolean isModifiedObject,
      int call,
      @Nullable Tree singleExecutionSite) {
    if (isModifiedObject && sideEffectsOnlyLocals.contains(objectExpr)) {
      return true;
    }
    JavaExpression canonicalExpr =
        withIndexAliasesResolved(
            canonicalize(objectExpr, thisType, checker.getTypeFactory(), representatives));
    // `containsAsReceiver` assumes that a side-effect-free method returns a part of its receiver.
    // If a call's method is known to return some other expression, such as a static field, then
    // the result is reached through that expression instead.
    JavaExpression resolvedExpr = withReturnedFieldsResolved(canonicalExpr);
    AnnotationProvider provider = checker.getTypeFactory();
    for (JavaExpression seOnlyExpression : sideEffectsOnlyExpressionsFromAnnotation) {
      // If a call in `canonicalExpr` was resolved, then compare the resolved expressions.  That
      // permits `p.shared().value` if the annotation lists the static field that `shared()`
      // returns, even though `p.shared()` does not mention that field.
      JavaExpression permittedExpr =
          resolvedExpr == canonicalExpr
              ? seOnlyExpression
              : withReturnedFieldsResolved(seOnlyExpression);
      if (resolvedExpr.containsAsReceiver(provider, permittedExpr)
          && containsAsReceiverSameInstances(
              resolvedExpr, permittedExpr, thisType, thisCoversEnclosingInstances)
          && !mightChangeIndexWithin(seOnlyExpression, call, singleExecutionSite)) {
        return true;
      }
    }
    for (LocalVariable local : sideEffectsOnlyReceiverLocals) {
      if (canonicalExpr.containsAsReceiver(provider, local)
          && resolvedExpr.containsAsReceiver(provider, local)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the given expression, with each method call in it, or in its chain of receivers and
   * arrays, replaced by the {@linkplain #fieldsReturnedByCall chain of fields} that the call is
   * known to return. A call whose result is not known, or whose method returns a literal, is
   * retained. Returns {@code expr} itself if nothing is replaced.
   *
   * <p>For example, if a final method {@code shared()} has the body {@code return GLOBAL;}, then
   * this returns {@code C.GLOBAL.value} for {@code p.shared().value}, which is not reached through
   * {@code p}.
   *
   * @param expr a canonicalized expression
   * @return {@code expr}, with each known method call result in its receiver chain resolved
   */
  @SuppressWarnings("interning:not.interned") // tests whether a recursive call changed its input
  private JavaExpression withReturnedFieldsResolved(JavaExpression expr) {
    if (expr instanceof FieldAccess fieldAccess && !fieldAccess.isStatic()) {
      JavaExpression receiver = withReturnedFieldsResolved(fieldAccess.getReceiver());
      return receiver == fieldAccess.getReceiver()
          ? expr
          : new FieldAccess(receiver, fieldAccess.getType(), fieldAccess.getField());
    } else if (expr instanceof ArrayAccess arrayAccess) {
      JavaExpression array = withReturnedFieldsResolved(arrayAccess.getArray());
      return array == arrayAccess.getArray()
          ? expr
          : new ArrayAccess(arrayAccess.getType(), array, arrayAccess.getIndex());
    } else if (expr instanceof MethodCall methodCall) {
      JavaExpression receiver = withReturnedFieldsResolved(methodCall.getReceiver());
      MethodCall call =
          receiver == methodCall.getReceiver()
              ? methodCall
              : new MethodCall(
                  methodCall.getType(),
                  methodCall.getElement(),
                  receiver,
                  methodCall.getArguments());
      JavaExpression returned = fieldsReturnedByCall(call);
      if (returned != null && !(returned instanceof ValueLiteral)) {
        return returned;
      }
      return call;
    } else {
      return expr;
    }
  }

  /**
   * Returns true if a callee may modify an array or object that holds the value of the given
   * expression, without modifying anything that the {@link SideEffectsOnly} annotation does not
   * permit.
   *
   * <p>This is like {@link #sideEffectsOnlyPermitsModification} for an expression whose value is
   * mutated, but it also considers the enclosing instances of the object under construction. A
   * callee that may modify an array may modify the enclosing instances of the array's elements,
   * which are reached through the elements; see {@link #containsAsReceiverSameInstances}. A
   * constructor's permission to modify {@code this} does not extend to the enclosing instances,
   * which existed before the call. So for {@code this}, or a local variable or method call that
   * {@linkplain #mightBeObjectUnderConstruction might evaluate to the object under construction},
   * the enclosing instances must be permitted too.
   *
   * @param expr an expression whose value is stored in an array or object
   * @param call the integer that identifies the call that is passed the array or object, as in
   *     {@link SideEffect#call}, if the call executes at most once per execution of the code being
   *     checked and {@code expr} is evaluated before it; otherwise -1. See {@link
   *     #permitsModifyingObject}.
   * @return true if the {@link SideEffectsOnly} annotation permits modification of the given
   *     expression and, if it might be the object under construction, of its enclosing instances
   */
  private boolean permitsModificationAsContent(JavaExpression expr, int call) {
    if (!sideEffectsOnlyPermitsModificationImpl(expr, false, call, null)) {
      return false;
    }
    if (thisCoversEnclosingInstances
        || !mightBeObjectUnderConstruction(
            expr, thisType, constructionAliases.variables(), checker.getTypeUtils())) {
      return true;
    }
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    if (thisClass == null) {
      return false;
    }
    for (TypeElement c = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(thisClass);
        c != null;
        c = LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c)) {
      if (!sideEffectsOnlyPermitsModificationImpl(
          new ThisReference(c.asType()), false, call, null)) {
        return false;
      }
    }
    // If the enclosing instance of each superclass part of the object is known to be an enclosing
    // instance of the object itself, then the loop above found it to be permitted.
    boolean superclassPartsShareEnclosingInstances = true;
    for (TypeElement c = TypesUtils.getTypeElement(thisClass.getSuperclass());
        c != null;
        c = TypesUtils.getTypeElement(c.getSuperclass())) {
      if (LocalAssignmentScanner.immediatelyEnclosingInstanceClass(c) != null
          && !mostDerivedClassWithSameEnclosingInstances(c, thisClass, checker.getTypeFactory())
              .equals(thisClass)) {
        superclassPartsShareEnclosingInstances = false;
        break;
      }
    }
    if (superclassPartsShareEnclosingInstances) {
      return true;
    }
    // Otherwise, the enclosing instances of the superclass parts, such as `outer` after
    // `outer.super();`, must be known and must be permitted too.
    List<JavaExpression> superclassEnclosingInstances =
        constructionAliases.superclassEnclosingInstances();
    if (superclassEnclosingInstances == null) {
      return false;
    }
    // The list contains the enclosing instances of every superclass part.
    for (JavaExpression enclosingInstance : superclassEnclosingInstances) {
      if (!sideEffectsOnlyPermitsModificationImpl(enclosingInstance, false, call, null)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if {@code expr} or one of its receivers, in the sense of {@link
   * JavaExpression#containsAsReceiver}, is syntactically equal to {@code seOnlyExpression} and
   * every {@code this} reference in it denotes the same object as the corresponding one in {@code
   * seOnlyExpression}. {@link ThisReference#syntacticEquals} does not distinguish {@code this} from
   * an enclosing instance such as {@code Outer.this}, so {@link JavaExpression#containsAsReceiver}
   * treats {@code Outer.this.f} as reached through {@code this}, and treats {@code this.pick(this)}
   * as reached through {@code this.pick(Outer.this)}. This method distinguishes them by the types
   * of the {@link ThisReference}s, including those in the receivers, indices, and arguments of the
   * matched expression.
   *
   * <p>An enclosing instance is reached through {@code this}: the compiler stores it in a field of
   * {@code this}, so {@code Outer.this.f} is {@code this.this$0.f}. Therefore, if {@code
   * seOnlyExpression} is {@code this} and {@code thisCoversEnclosingInstances} is true, then this
   * method returns true for {@code Outer.this} and for every expression reached through it. For
   * example, {@code @SideEffectsOnly("this")} on {@code remove()} of an iterator that is an inner
   * class of a collection permits {@code remove()} to modify the collection. The converse does not
   * hold: {@code this} is not reached through {@code Outer.this}, and {@code Outer.this.f} is not
   * reached through {@code this.f}.
   *
   * <p>Likewise, a farther enclosing instance is reached through a nearer one: if {@code
   * seOnlyExpression} is {@code Middle.this}, and {@code Middle} is an inner class of {@code
   * Outer}, then this method returns true for {@code Outer.this}. This does not depend on {@code
   * thisCoversEnclosingInstances}, because {@code Middle.this} is not the object under
   * construction.
   *
   * @param expr an expression
   * @param seOnlyExpression an expression that {@code expr} contains as a receiver
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @param thisCoversEnclosingInstances true if a permitted {@code this} also permits modification
   *     of each enclosing instance
   * @return true if {@code expr} contains {@code seOnlyExpression} as a receiver, with every {@code
   *     this} reference denoting the same object
   */
  static boolean containsAsReceiverSameInstances(
      JavaExpression expr,
      JavaExpression seOnlyExpression,
      TypeMirror thisType,
      boolean thisCoversEnclosingInstances) {
    List<ThisReference> seOnlyThisReferences = thisReferences(seOnlyExpression);
    // True if `seOnlyExpression` is `this`.
    boolean seOnlyIsThis =
        seOnlyExpression instanceof ThisReference seOnlyThis && denotesThis(seOnlyThis, thisType);
    JavaExpression e = expr;
    while (true) {
      if (seOnlyIsThis && thisCoversEnclosingInstances && e instanceof ThisReference) {
        // `e` is `this` or an enclosing instance, which is reached through `this`.
        return true;
      }
      if (!seOnlyIsThis
          && seOnlyExpression instanceof ThisReference seOnlyEnclosing
          && e instanceof ThisReference eThis
          && !denotesThis(eThis, thisType)
          && isEnclosingInstanceOf(eThis, seOnlyEnclosing)) {
        // `e` is a farther enclosing instance, which is reached through the permitted one.
        return true;
      }
      if (e.syntacticEquals(seOnlyExpression)
          && sameInstances(thisReferences(e), seOnlyThisReferences, thisType)) {
        return true;
      }
      if (e instanceof FieldAccess fieldAccess) {
        e = fieldAccess.getReceiver();
      } else if (e instanceof ArrayAccess arrayAccess) {
        e = arrayAccess.getArray();
      } else if (e instanceof MethodCall methodCall) {
        e = methodCall.getReceiver();
      } else if (e instanceof SuperReference) {
        // A `super` that remains is the receiver of a call such as `super.m()`.  It denotes the
        // current instance.
        return seOnlyIsThis || seOnlyExpression instanceof SuperReference;
      } else {
        return false;
      }
    }
  }

  /**
   * Returns the {@link ThisReference}s in the given expression, in a fixed traversal order. Two
   * syntactically equal expressions yield lists of the same length, whose corresponding elements
   * are at corresponding positions.
   *
   * @param expr an expression
   * @return the {@link ThisReference}s in {@code expr}
   */
  private static List<ThisReference> thisReferences(JavaExpression expr) {
    List<ThisReference> result = new ArrayList<>(1);
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void unused) {
        result.add(thisExpr);
        return null;
      }
    }.scan(expr, null);
    return result;
  }

  /**
   * Returns true if each {@link ThisReference} in the first list denotes the same object as the
   * corresponding one in the second list.
   *
   * @param thisReferences1 {@link ThisReference}s
   * @param thisReferences2 {@link ThisReference}s
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @return true if the corresponding {@link ThisReference}s denote the same objects
   */
  private static boolean sameInstances(
      List<ThisReference> thisReferences1,
      List<ThisReference> thisReferences2,
      TypeMirror thisType) {
    if (thisReferences1.size() != thisReferences2.size()) {
      return false;
    }
    for (int i = 0; i < thisReferences1.size(); i++) {
      if (!sameInstance(thisReferences1.get(i), thisReferences2.get(i), thisType)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given {@code this} references denote the same object: both denote {@code
   * this}, or both denote the enclosing instance of the same class, for the same part of {@code
   * this}; see {@link SuperclassPartEnclosingInstance}.
   *
   * @param thisReference1 a {@link ThisReference}
   * @param thisReference2 a {@link ThisReference}
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @return true if the given {@code this} references denote the same object
   */
  private static boolean sameInstance(
      ThisReference thisReference1, ThisReference thisReference2, TypeMirror thisType) {
    boolean isThis1 = denotesThis(thisReference1, thisType);
    boolean isThis2 = denotesThis(thisReference2, thisType);
    if (isThis1 || isThis2) {
      return isThis1 && isThis2;
    }
    // Neither denotes `this`.  They denote the same enclosing instance if their classes are the
    // same and they are enclosing instances of the same part of `this`.
    return isForSamePart(thisReference1, thisReference2)
        && isSameClass(thisReference1.getType(), thisReference2.getType());
  }

  /**
   * Returns true if the type of the given expression, or its type in the sense of {@link
   * #instantiatedType}, is immutable, such as {@code int} or {@code String}. If the latter is a
   * type variable or a wildcard, then its upper bound is used. No side effect can modify the
   * expression's value, and no modifiable object is reached through it.
   *
   * @param expr an expression
   * @return true if the value of {@code expr} is immutable
   */
  private boolean hasImmutableValue(JavaExpression expr) {
    return TypesUtils.isImmutableTypeInJdk(expr.getType())
        || TypesUtils.isImmutableTypeInJdk(TypesUtils.upperBound(instantiatedType(expr)));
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
   * expression of reference type each of whose branches is such an expression, or it is a {@code
   * switch} expression of reference type each of whose {@linkplain #switchResults results} is such
   * an expression, or it is an assignment expression of reference type whose right-hand side is
   * such an expression. Examples are {@code (b ? this : null)} within a constructor, and {@code (x
   * = new Node())}.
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
    if (t instanceof SwitchExpressionTree switchExpression
        && !TreeUtils.typeOf(switchExpression).getKind().isPrimitive()) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        if (!isFreshOrNullOrUnderConstruction(
            result, unqualifiedThisIsOwn, constructedClass, freshLocals)) {
          return false;
        }
      }
      return true;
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
   * Returns the final class of which every object of the given type is an instance: the class of
   * the type, or of its upper bound if it is a type variable or a wildcard. If the upper bound is
   * an intersection type, returns the class of its component that is a final class. For example, if
   * the upper bound is {@code String & Comparable<String>}, then the result is {@code String}.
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
   * <p>The assignments include those that a call in the code being checked, other than {@code
   * call}, might perform, in the sense of {@link SideEffect#callAssignmentTarget}. For example,
   * after a call to a method annotated {@code @SideEffectsOnly("#1.index")}, {@code
   * p.children[p.index]} might denote a different element.
   *
   * <p>The store at {@code singleExecutionSite} is not considered: it executes only after the
   * indexes of its own target are evaluated.
   *
   * @param expr an expression listed in the {@link SideEffectsOnly} annotation
   * @param call the integer that identifies the call that performs the side effect being checked,
   *     as in {@link SideEffect#call}, or -1 if no call performs it; see {@link
   *     #permitsModifyingObject}
   * @param singleExecutionSite the store being checked, if it executes at most once per execution
   *     of the code being checked; otherwise null
   * @return true if the code being checked might change the value of an array index within {@code
   *     expr}
   */
  private boolean mightChangeIndexWithin(
      JavaExpression expr, int call, @Nullable Tree singleExecutionSite) {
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
      for (SideEffect callSideEffect : callAssignments) {
        JavaExpression assigned = callSideEffect.callAssignmentTarget();
        if (assigned != null
            && callSideEffect.call() != call
            && mightDenoteReceiverWithin(
                canonicalize(assigned, thisType, checker.getTypeFactory(), representatives),
                indexPart,
                false)) {
          return true;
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
   * Returns the local variables that might be in {@link #sideEffectsOnlyLocals}, each mapped to the
   * values that the code being checked assigns to it. Such a local variable is one whose every
   * assignment is a simple assignment or initializer, as opposed to a compound assignment such as
   * {@code x += 1} or the variable of an enhanced {@code for} loop.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param mightHoldNewObject the set to which to add the returned local variables that might hold
   *     an object that a {@code new} expression assigned to them created. Such an object is not
   *     visible to the caller, so modifying it is permitted, but a field of it might be an object
   *     that existed before the call.
   * @param mightBeAssignedNull the set to which to add the returned local variables that some
   *     assignment might set to the {@code null} literal, which the returned map omits
   * @param thisType the type of {@code this} in the code being checked: the class that contains it
   * @return the local variables that might be in {@link #sideEffectsOnlyLocals}, with their values
   */
  private static Map<LocalVariable, List<JavaExpression>> sideEffectsOnlyLocalCandidates(
      LocalAssignmentScanner localAssignments,
      Set<LocalVariable> mightHoldNewObject,
      Set<LocalVariable> mightBeAssignedNull,
      TypeMirror thisType) {
    Map<LocalVariable, List<JavaExpression>> candidates = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (localAssignments.otherwiseAssigned.contains(local)) {
        continue;
      }
      LocalVariable localVariable = new LocalVariable(local);
      List<JavaExpression> values = new ArrayList<>(entry.getValue().size());
      for (ExpressionTree value : entry.getValue()) {
        if (addPossibleValues(value, values, thisType)) {
          mightHoldNewObject.add(localVariable);
        }
        if (mightBeNullLiteral(value)) {
          mightBeAssignedNull.add(localVariable);
        }
      }
      candidates.put(localVariable, values);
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
   *
   * <p>A write through such a local variable is treated like a write through the expression that is
   * assigned to it. In particular, if the annotation lists {@code items[index]} and the method
   * reassigns {@code index}, then both {@code items[index].n++} and {@code Item item =
   * items[index]; item.n++;} are reported, because each might modify a different element than the
   * annotation denotes; see {@link #mightChangeIndexWithin}.
   */
  private void initSideEffectsOnlyLocals() {
    Map<LocalVariable, List<JavaExpression>> candidates = aliasValues;
    // Start with every candidate in both lists, and repeatedly remove any local variable that is
    // assigned a value that the current lists do not permit.  The result is sound because Java's
    // definite assignment rules ensure that every local variable that a value mentions has already
    // been assigned, so by induction over the execution it holds a permitted value.
    sideEffectsOnlyLocals.addAll(candidates.keySet());
    sideEffectsOnlyReceiverLocals.addAll(candidates.keySet());
    sideEffectsOnlyReceiverLocals.removeAll(localsMightHoldNewObject);
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Map.Entry<LocalVariable, List<JavaExpression>> entry : candidates.entrySet()) {
        LocalVariable local = entry.getKey();
        for (JavaExpression value : entry.getValue()) {
          // A value that is reached from another alias, such as `a.next` after `Node a = p;`, is
          // checked with each value of that alias in its place.
          if (sideEffectsOnlyReceiverLocals.contains(local)
              && !permitsModifyingObject(value, false, -1, null)
              && !permitsModifyingThroughRootAlias(
                  value, false, -1, null, new HashSet<>(1), new HashSet<>(1))) {
            sideEffectsOnlyReceiverLocals.remove(local);
            changed = true;
          }
          if (sideEffectsOnlyLocals.contains(local)
              && !permitsModifyingObject(value, true, -1, null)
              && !permitsModifyingThroughRootAlias(
                  value, true, -1, null, new HashSet<>(1), new HashSet<>(1))) {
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
   * for a {@code switch} expression, those of its {@linkplain #switchResults results}; for an
   * access to an instance field, the field of each value that the receiver might evaluate to, as
   * {@code this.left.f} and {@code this.right.f} are for {@code (flag ? this.left : this.right).f};
   * likewise for an array access, the element of each value that the array might evaluate to; for
   * the {@code null} literal and for a {@code new} expression, nothing; and otherwise the tree
   * itself, without enclosing parentheses and reference casts, and without reference casts on the
   * arrays and receivers that it accesses (see {@link #locationFromTree}).
   *
   * <p>The {@code null} literal is omitted because {@code null} has no state to modify: a write
   * through a variable that holds {@code null} throws an exception before it modifies anything. So
   * a local variable that is assigned {@code null} as well as permitted expressions is still in
   * {@link #sideEffectsOnlyLocals}.
   *
   * <p>A {@code new} expression is omitted because the object that it creates is not visible to the
   * caller, so modifying that object is permitted. But a field of the object might be an object
   * that existed before the call, so the result is true if the tree might evaluate to such an
   * object; then a local variable that it is assigned to is not in {@link
   * #sideEffectsOnlyReceiverLocals}.
   *
   * @param tree an expression tree
   * @param values the list to which to add the expressions
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   * @return true if the tree might evaluate to an object that a {@code new} expression in it
   *     creates
   */
  private static boolean addPossibleValues(
      ExpressionTree tree, List<JavaExpression> values, TypeMirror thisType) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if ((stripped instanceof ConditionalExpressionTree || stripped instanceof AssignmentTree)
        && TreeUtils.typeOf(stripped).getKind().isPrimitive()) {
      // Boxing the value, as in `Object o = b ? new Integer(1) : new Short((short) 1);`, might
      // yield an object that existed before the call; see `isFreshOrNull`.  The value is unknown.
      values.add(new Unknown(stripped));
      return false;
    }
    if (stripped instanceof ConditionalExpressionTree conditional) {
      boolean trueNew = addPossibleValues(conditional.getTrueExpression(), values, thisType);
      boolean falseNew = addPossibleValues(conditional.getFalseExpression(), values, thisType);
      return trueNew || falseNew;
    } else if (stripped instanceof AssignmentTree assignment) {
      // The value of `x = e` is the value of `e`.  `LocalAssignmentScanner` records the assignment
      // to `x` separately.
      return addPossibleValues(assignment.getExpression(), values, thisType);
    } else if (stripped instanceof NewClassTree || stripped instanceof NewArrayTree) {
      return true;
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      boolean resultNew = false;
      for (ExpressionTree result : switchResults(switchExpression)) {
        if (addPossibleValues(result, values, thisType)) {
          resultNew = true;
        }
      }
      return resultNew;
    } else if (stripped instanceof MemberSelectTree memberSelect
        && isInstanceFieldAccess(memberSelect)
        && !(TreeUtils.withoutParens(memberSelect.getExpression())
                instanceof MemberSelectTree receiverSelect
            && receiverSelect.getIdentifier().contentEquals("super"))) {
      // A receiver that is a qualified `super`, as in `Outer.super.f`, is handled by
      // `expressionFromTree` in the last case below.
      // The receiver might be a conditional expression, as in `(flag ? this.left : this.right).f`.
      // The field is read from each value that the receiver might evaluate to.
      List<JavaExpression> receivers = new ArrayList<>(1);
      boolean receiverNew = addPossibleValues(memberSelect.getExpression(), receivers, thisType);
      TypeMirror fieldType = TreeUtils.typeOf(memberSelect);
      VariableElement field = (VariableElement) TreeUtils.elementFromUse(memberSelect);
      for (JavaExpression receiver : receivers) {
        values.add(new FieldAccess(receiver, fieldType, field));
      }
      if (receiverNew) {
        // The receiver might be an object that a `new` expression creates, which `receivers`
        // omits.  A field of that object might hold an object that existed before the call.
        values.add(locationFromTree(stripped, thisType));
      }
    } else if (stripped instanceof ArrayAccessTree arrayAccess) {
      // Likewise, the array might be a conditional expression, as in
      // `(flag ? this.left : this.right)[0]`.  The element is read from each value that the array
      // might evaluate to, at the same index.
      List<JavaExpression> arrays = new ArrayList<>(1);
      boolean arrayNew = addPossibleValues(arrayAccess.getExpression(), arrays, thisType);
      TypeMirror elementType = TreeUtils.typeOf(arrayAccess);
      JavaExpression index = expressionFromTree(arrayAccess.getIndex(), thisType);
      for (JavaExpression array : arrays) {
        values.add(new ArrayAccess(elementType, array, index));
      }
      if (arrayNew) {
        // The array might be one that a `new` expression creates, which `arrays` omits.  An
        // element of that array might hold an object that existed before the call.
        values.add(locationFromTree(stripped, thisType));
      }
    } else if (stripped.getKind() != Tree.Kind.NULL_LITERAL) {
      values.add(locationFromTree(stripped, thisType));
    }
    return false;
  }

  /**
   * Returns true if the given tree might evaluate to a {@code null} literal within it: the tree is
   * the {@code null} literal, or it is a conditional expression, a {@code switch} expression, or an
   * assignment expression one of whose alternatives satisfies this predicate.
   *
   * @param tree an expression tree
   * @return true if {@code tree} might evaluate to a {@code null} literal within it
   */
  private static boolean mightBeNullLiteral(ExpressionTree tree) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (stripped instanceof ConditionalExpressionTree conditional) {
      return mightBeNullLiteral(conditional.getTrueExpression())
          || mightBeNullLiteral(conditional.getFalseExpression());
    } else if (stripped instanceof AssignmentTree assignment) {
      return mightBeNullLiteral(assignment.getExpression());
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        if (mightBeNullLiteral(result)) {
          return true;
        }
      }
      return false;
    } else {
      return stripped.getKind() == Tree.Kind.NULL_LITERAL;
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
   * Returns true if the given references to enclosing instances are for the same part of {@code
   * this}; see {@link SuperclassPartEnclosingInstance}.
   *
   * @param enclosing1 a reference to an enclosing instance
   * @param enclosing2 a reference to an enclosing instance
   * @return true if the given references are for the same part of {@code this}
   */
  private static boolean isForSamePart(ThisReference enclosing1, ThisReference enclosing2) {
    TypeElement partClass1 =
        enclosing1 instanceof SuperclassPartEnclosingInstance part1 ? part1.partClass : null;
    TypeElement partClass2 =
        enclosing2 instanceof SuperclassPartEnclosingInstance part2 ? part2.partClass : null;
    return Objects.equals(partClass1, partClass2);
  }

  /**
   * Returns true if {@code farther} denotes an enclosing instance of the object that {@code nearer}
   * denotes, as {@code Outer.this} does for {@code Middle.this} if {@code Middle} is an inner class
   * of {@code Outer}.
   *
   * @param farther a reference to an enclosing instance of {@code this}
   * @param nearer a reference to an enclosing instance of {@code this}
   * @return true if {@code farther} denotes an enclosing instance of {@code nearer}
   */
  private static boolean isEnclosingInstanceOf(ThisReference farther, ThisReference nearer) {
    TypeElement fartherClass = TypesUtils.getTypeElement(farther.getType());
    TypeElement nearerClass = TypesUtils.getTypeElement(nearer.getType());
    return fartherClass != null
        && nearerClass != null
        && !fartherClass.equals(nearerClass)
        && TypesUtils.hasEnclosingInstanceOfType(nearerClass, fartherClass)
        && isForSamePart(farther, nearer);
  }

  /**
   * Returns true if the given {@link ThisReference} denotes {@code this} in code where {@code this}
   * has type {@code thisType}: its class is the class of {@code this} or a supertype of it, and it
   * does not {@linkplain #isPossiblyEnclosingInstance possibly denote an enclosing instance}.
   *
   * <p>A {@link ThisReference} whose class is neither a supertype of {@code thisType} nor the class
   * of an enclosing instance can come from a {@link SideEffectsOnly} annotation that the code being
   * checked inherits. For example, if {@code Parent} is an inner class of {@code Outer}, and a
   * top-level class {@code Child} extends {@code Parent}, then {@code Outer.this} in an annotation
   * that a method of {@code Child} inherits from {@code Parent} denotes the enclosing instance of
   * the {@code Parent} part of the receiver. That is not {@code this}, and code in {@code Child}
   * cannot name it.
   *
   * @param thisReference a {@link ThisReference}
   * @param thisType the type of {@code this} in the code that contains the {@link ThisReference}
   * @return true if the {@link ThisReference} denotes {@code this}
   */
  private static boolean denotesThis(ThisReference thisReference, TypeMirror thisType) {
    if (thisReference instanceof SuperclassPartEnclosingInstance) {
      return false;
    }
    TypeMirror thisReferenceType = thisReference.getType();
    TypeElement thisReferenceClass = TypesUtils.getTypeElement(thisReferenceType);
    TypeElement thisClass = TypesUtils.getTypeElement(thisType);
    return thisReferenceClass != null
        && thisClass != null
        && isSubclassOrSame(thisClass, thisReferenceClass, new HashSet<>(4))
        && !isPossiblyEnclosingInstance(thisReferenceType, thisType);
  }

  /**
   * Returns true if {@code c} is {@code sup} or a subtype of it.
   *
   * @param c a class or interface
   * @param sup a class or interface
   * @param visited the classes and interfaces that this search has already examined; this method
   *     adds {@code c} to it
   * @return true if {@code c} is {@code sup} or a subtype of it, or false if {@code c} is in {@code
   *     visited}
   */
  private static boolean isSubclassOrSame(
      TypeElement c, TypeElement sup, Set<TypeElement> visited) {
    if (c.equals(sup)) {
      return true;
    }
    if (!visited.add(c)) {
      return false;
    }
    List<TypeMirror> supertypes = new ArrayList<>(c.getInterfaces().size() + 1);
    supertypes.add(c.getSuperclass());
    supertypes.addAll(c.getInterfaces());
    for (TypeMirror supertype : supertypes) {
      if (supertype instanceof DeclaredType declaredSupertype
          && isSubclassOrSame((TypeElement) declaredSupertype.asElement(), sup, visited)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if the given tree is an access to an instance field, other than a qualified {@code
   * this} or {@code super}, as {@code p.f} is. {@link #expressionFromTree} represents such an
   * access as a {@link FieldAccess}.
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
                && !(receiver instanceof SuperclassPartEnclosingInstance)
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

  /**
   * Returns the expression for the given tree, after removing reference casts from the array of
   * each array access and from the receiver of each instance field access in it, as in {@code
   * ((Node[]) a)[0]} or {@code ((Node) o).next}. A reference cast does not change which array or
   * object is accessed, so the result denotes the same location as {@code tree} does. By contrast,
   * {@link #expressionFromTree} makes a cast an unknown expression, so that the array or object
   * that its result accesses is unknown.
   *
   * @param tree an expression tree, such as the left-hand side of an assignment
   * @param thisType the type of {@code this} in the code that contains {@code tree}
   * @return the expression for {@code tree}, without reference casts on the arrays and receivers
   *     that it accesses
   */
  protected static JavaExpression locationFromTree(ExpressionTree tree, TypeMirror thisType) {
    ExpressionTree t = TreeUtils.withoutParens(tree);
    if (t instanceof ArrayAccessTree arrayAccess) {
      JavaExpression array =
          locationFromTree(
              TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression()), thisType);
      return new ArrayAccess(
          TreeUtils.typeOf(arrayAccess),
          array,
          expressionFromTree(arrayAccess.getIndex(), thisType));
    }
    // `expressionFromTree` converts a qualified `this`, as in `Outer.this`, to a `ThisReference`,
    // and `qualifiedSuperAsThis` converts a qualified `super` that is the receiver of a field
    // access, as in `Outer.super.f`.
    if (t instanceof MemberSelectTree memberSelect && isInstanceFieldAccess(memberSelect)) {
      ThisReference qualifiedSuper = qualifiedSuperAsThis(memberSelect.getExpression());
      JavaExpression receiver =
          qualifiedSuper != null
              ? qualifiedSuper
              : locationFromTree(
                  TreeUtils.withoutParensOrReferenceCasts(memberSelect.getExpression()), thisType);
      return new FieldAccess(
          receiver,
          TreeUtils.typeOf(memberSelect),
          (VariableElement) TreeUtils.elementFromUse(memberSelect));
    }
    return expressionFromTree(t, thisType);
  }

  /**
   * Returns true if the given field, method, or member class is a member of the given class: the
   * class declares it or inherits it (JLS 8.2). A private member is not inherited. A
   * package-private member is inherited only through a chain of supertypes each of which is in the
   * member's package: if {@code p.A} declares a package-private member, {@code q.B} extends {@code
   * p.A}, and {@code p.C} extends {@code q.B}, then neither {@code q.B} nor {@code p.C} inherits
   * it.
   *
   * <p>This does not consider hiding or overriding: the caller passes the member to which a use
   * resolves.
   *
   * @param member a field, method, or member class
   * @param c a class or interface
   * @return true if {@code member} is a member of {@code c}
   */
  private static boolean isMemberOf(Element member, TypeElement c) {
    if (!(member.getEnclosingElement() instanceof TypeElement declaringClass)) {
      return false;
    }
    return isMemberOf(member, declaringClass, c, new HashSet<>(4));
  }

  /**
   * Returns true if the given member of {@code declaringClass} is a member of {@code c}. See {@link
   * #isMemberOf(Element, TypeElement)}.
   *
   * @param member a field, method, or member class
   * @param declaringClass the class or interface that declares {@code member}
   * @param c a class or interface
   * @param visited the classes and interfaces that this lookup has already examined, such as an
   *     interface that two supertypes of {@code c} both extend. This method adds {@code c} to it.
   * @return true if {@code member} is a member of {@code c}, or false if {@code c} is in {@code
   *     visited}
   */
  private static boolean isMemberOf(
      Element member, TypeElement declaringClass, TypeElement c, Set<TypeElement> visited) {
    if (c.equals(declaringClass)) {
      return true;
    }
    if (!visited.add(c)) {
      // The result for `c` does not depend on the path by which the lookup reached it, so the
      // earlier examination of `c` already determined it.
      return false;
    }
    Set<Modifier> modifiers = member.getModifiers();
    if (modifiers.contains(Modifier.PRIVATE)) {
      return false;
    }
    // A member of an interface that is not private is public.
    boolean packagePrivate =
        !modifiers.contains(Modifier.PUBLIC)
            && !modifiers.contains(Modifier.PROTECTED)
            && !declaringClass.getKind().isInterface();
    if (packagePrivate
        && !ElementUtils.enclosingPackage(c)
            .equals(ElementUtils.enclosingPackage(declaringClass))) {
      return false;
    }
    // `c` inherits the member if one of its direct supertypes has it as a member.
    List<TypeMirror> supertypes = new ArrayList<>(c.getInterfaces().size() + 1);
    supertypes.add(c.getSuperclass());
    supertypes.addAll(c.getInterfaces());
    for (TypeMirror supertype : supertypes) {
      if (supertype instanceof DeclaredType declaredSupertype
          && isMemberOf(
              member, declaringClass, (TypeElement) declaredSupertype.asElement(), visited)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public Void visitAssignment(AssignmentTree node, Void aVoid) {
    JavaExpression lhs = locationFromTree(node.getVariable(), thisType);
    sideEffects.add(new SideEffect(node, lhs, true, -1, null, singleExecutionSite(node)));
    return super.visitAssignment(node, aVoid);
  }

  @Override
  public Void visitUnary(UnaryTree node, Void aVoid) {
    switch (node.getKind()) {
      case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
        JavaExpression operand = locationFromTree(node.getExpression(), thisType);
        sideEffects.add(new SideEffect(node, operand, true, -1, null, singleExecutionSite(node)));
      }
      default -> {}
    }
    return super.visitUnary(node, aVoid);
  }

  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
    JavaExpression lhs = locationFromTree(node.getVariable(), thisType);
    sideEffects.add(new SideEffect(node, lhs, true, -1, null, singleExecutionSite(node)));
    return super.visitCompoundAssignment(node, aVoid);
  }

  /**
   * Returns the given store or call, which is the leaf of the current path, if it executes at most
   * once per execution of the code being checked: that is, if no loop within the code being checked
   * contains it. Otherwise returns null.
   *
   * <p>A store within a loop might execute again after a previous execution changed what its
   * receiver or an index within its target denotes. The exceptions are a store within the
   * expression that an enhanced {@code for} loop iterates over and a store within the initializer
   * of a classic {@code for} loop, each of which is evaluated once per execution of the loop. The
   * same holds for a call.
   *
   * @param store the store or call being visited
   * @return {@code store} if it executes at most once, otherwise null
   */
  private @Nullable Tree singleExecutionSite(Tree store) {
    return singleExecutionSite(store, getCurrentPath());
  }

  /**
   * Returns the given tree if it executes at most once per execution of the code being checked:
   * that is, if no loop on the given path, other than one that evaluates the tree only once per
   * execution of the loop, contains it. Otherwise returns null. See {@link
   * #singleExecutionSite(Tree)}.
   *
   * @param store a store or call
   * @param startPath the path to {@code store}, or to a tree that contains {@code store} and that
   *     executes {@code store} exactly once each time it executes; or null, if the path is not
   *     known, in which case {@code store} is returned
   * @return {@code store} if it executes at most once, otherwise null
   */
  @SuppressWarnings("interning:not.interned") // compares trees on one path by identity
  private static @Nullable Tree singleExecutionSite(Tree store, @Nullable TreePath startPath) {
    // The child of `leaf` on the path to `store`.
    Tree child = null;
    for (TreePath path = startPath;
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
   * created: those that are assigned only {@linkplain #isFreshOrNull {@code new} expressions,
   * {@code null}, and other such local variables}. For example, after {@code Node[] a = new
   * Node[1]; Node[] b = flag ? a : null;}, both {@code a} and {@code b} are in the result.
   *
   * <p>Only a {@code new} expression is guaranteed to yield an object that did not exist before the
   * method being checked was called. Any other value might be an object that the caller can also
   * reach; for example, a string literal is interned, so {@code String s = "hello";} does not make
   * {@code s} fresh. (That is of no consequence for a String, which cannot be modified.)
   *
   * <p>If {@code allowImmutable} is true, then the result also includes the local variables that
   * might hold a value of primitive type or of an immutable JDK type, as {@code boxed} does after
   * {@code Object boxed = 1;}. Such a value might have existed before the call, because boxing
   * might yield a cached {@code Integer}, but it cannot be modified. So storing it into the
   * contents of a fresh object does not make the object hold a pre-existing object that can be
   * modified; see {@link #freshOrImmutableLocals}.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param allowImmutable if true, also include the local variables that might hold a value of
   *     primitive type or of an immutable JDK type
   * @return the local variables that always hold {@code null} or an object that the code being
   *     checked created, or, if {@code allowImmutable} is true, a value that cannot be modified
   */
  private static Set<VariableElement> freshLocals(
      LocalAssignmentScanner localAssignments, boolean allowImmutable) {
    Set<VariableElement> result = new HashSet<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (!localAssignments.otherwiseAssigned.contains(local)) {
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
        for (ExpressionTree value : values) {
          // If `allowImmutable` is true, a value of primitive type or of an immutable JDK type,
          // such as `p` in `Object boxed = p;` where `p` is an `int` formal parameter, is
          // permitted: the value cannot be modified, whether or not it is fresh.
          if (!isFreshOrNull(value, result, allowImmutable)) {
            iter.remove();
            changed = true;
            break;
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns the local variables whose every possible value is {@code null}, an object that the
   * given code created, a value of primitive type or of an immutable JDK type, or an object whose
   * modification the {@link SideEffectsOnly} annotation permits. For example, given
   * {@code @SideEffectsOnly("this")}, the result contains {@code chosen} for {@code Cell fresh =
   * new Cell(); Cell chosen = flag ? fresh : this.cell;}, though {@code chosen} is neither fresh
   * nor in {@link #sideEffectsOnlyLocals}.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param freshOrImmutableLocals the local variables that always hold {@code null}, an object that
   *     the code being checked created, or a value that cannot be modified
   * @return the local variables whose every possible value is fresh, immutable, or permitted
   */
  private Set<VariableElement> freshOrPermittedLocals(
      LocalAssignmentScanner localAssignments, Set<VariableElement> freshOrImmutableLocals) {
    Set<VariableElement> result = new HashSet<>(localAssignments.assignedValues.keySet());
    result.removeAll(localAssignments.otherwiseAssigned);
    // Compute a greatest fixed point.  Removing a local variable from the result can make another
    // local variable that is assigned its value not fresh or permitted.  A local variable in
    // `freshOrImmutableLocals` is never removed.
    boolean changed = true;
    while (changed) {
      changed = false;
      for (Iterator<VariableElement> iter = result.iterator(); iter.hasNext(); ) {
        VariableElement local = iter.next();
        if (freshOrImmutableLocals.contains(local)) {
          continue;
        }
        List<ExpressionTree> values = localAssignments.assignedValues.get(local);
        assert values != null
            : "@AssumeAssertion(nullness): result contains only keys of assignedValues";
        for (ExpressionTree value : values) {
          if (!isFreshOrPermittedValue(value, result)) {
            iter.remove();
            changed = true;
            break;
          }
        }
      }
    }
    return result;
  }

  /**
   * Returns true if every value that the given expression might evaluate to is a {@code new}
   * expression, {@code null}, a value of primitive type or of an immutable JDK type, one of the
   * given local variables, or an object whose modification is permitted. Unlike {@link
   * #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int)}, this method does not
   * consider what a new object holds; {@link #localsWithNonFreshContents} accounts for that.
   *
   * @param tree an expression tree
   * @param locals the local variables currently believed to hold only fresh, immutable, or
   *     permitted values
   * @return true if every value of {@code tree} is fresh, immutable, or permitted
   */
  private boolean isFreshOrPermittedValue(ExpressionTree tree, Set<VariableElement> locals) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))
        || stripped instanceof NewClassTree
        || stripped instanceof NewArrayTree
        || stripped.getKind() == Tree.Kind.NULL_LITERAL) {
      return true;
    }
    // The subexpressions, every one of which must satisfy this predicate.
    List<ExpressionTree> parts;
    if (stripped instanceof ConditionalExpressionTree conditional) {
      parts = List.of(conditional.getTrueExpression(), conditional.getFalseExpression());
    } else if (stripped instanceof AssignmentTree assignment) {
      parts = List.of(assignment.getExpression());
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      parts = switchResults(switchExpression);
    } else {
      VariableElement local = possibleLocal(stripped);
      if (local != null && locals.contains(local)) {
        return true;
      }
      List<JavaExpression> alternatives = new ArrayList<>(1);
      addPossibleValues(stripped, alternatives, thisType);
      for (JavaExpression alternative : alternatives) {
        if (!permitsModificationAsContent(alternative, -1)) {
          return false;
        }
      }
      return true;
    }
    for (ExpressionTree part : parts) {
      if (!isFreshOrPermittedValue(part, locals)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the {@code new} expressions for objects whose values each of the given local variables
   * might hold, according to the assignments to it and, transitively, to the local variables whose
   * values it is assigned.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param freshLocals the local variables that always hold {@code null} or an object that the code
   *     being checked created; see {@link #freshLocals(LocalAssignmentScanner, boolean)}
   * @return the {@code new} expressions for objects whose values each of {@code freshLocals} might
   *     hold; a local variable that holds the value of no such expression is absent
   */
  private static Map<VariableElement, FreshLocalCreations> freshLocalCreations(
      LocalAssignmentScanner localAssignments, Set<VariableElement> freshLocals) {
    Map<VariableElement, FreshLocalCreations> result = new HashMap<>(freshLocals.size());
    for (VariableElement local : freshLocals) {
      List<NewClassTree> creations = new ArrayList<>(1);
      Set<VariableElement> visited = new HashSet<>(2);
      visited.add(local);
      for (ExpressionTree value :
          localAssignments.assignedValues.getOrDefault(local, Collections.emptyList())) {
        addNewClassTrees(value, localAssignments, creations, visited);
      }
      // `visited` might be large, so do not retain it if it will not be used.
      if (!creations.isEmpty()) {
        result.put(local, new FreshLocalCreations(creations, visited));
      }
    }
    return result;
  }

  /**
   * Adds to {@code creations} the {@code new} expressions for objects that the given expression
   * might evaluate to, where the expression is one for which {@link #isFreshOrNull(ExpressionTree,
   * Set)} returns true. For a local variable, the values assigned to it are examined.
   *
   * @param tree an expression tree
   * @param localAssignments the assignments to local variables in the code being checked
   * @param creations the list to which to add the {@code new} expressions
   * @param visited the local variables whose values have already been examined; this method adds to
   *     it
   */
  private static void addNewClassTrees(
      ExpressionTree tree,
      LocalAssignmentScanner localAssignments,
      List<NewClassTree> creations,
      Set<VariableElement> visited) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (t instanceof NewClassTree newClass) {
      if (!creations.contains(newClass)) {
        creations.add(newClass);
      }
    } else if (t instanceof ConditionalExpressionTree conditional) {
      addNewClassTrees(conditional.getTrueExpression(), localAssignments, creations, visited);
      addNewClassTrees(conditional.getFalseExpression(), localAssignments, creations, visited);
    } else if (t instanceof AssignmentTree assignment) {
      addNewClassTrees(assignment.getExpression(), localAssignments, creations, visited);
    } else if (t instanceof SwitchExpressionTree switchExpression) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        addNewClassTrees(result, localAssignments, creations, visited);
      }
    } else {
      VariableElement local = possibleLocal(t);
      if (local != null && visited.add(local)) {
        for (ExpressionTree value :
            localAssignments.assignedValues.getOrDefault(local, Collections.emptyList())) {
          addNewClassTrees(value, localAssignments, creations, visited);
        }
      }
    }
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
   *       permitted}. (A {@code new} expression or {@code null} is fresh.)
   *   <li>Its value {@linkplain LocalAssignmentScanner#escaped escapes}, and the code stores a
   *       value that is not fresh or permitted into an object that might be the escaped one or be
   *       reached from it. The value escapes if the code stores it somewhere other than in a local
   *       variable or in the contents of another local variable's object, as in {@code this.saved =
   *       a}. Code can then modify its contents through that other location, as in {@code
   *       this.saved[0] = n}, without mentioning the local variable. The analysis does not
   *       determine which object such a store changes: if a method contains both {@code this.saved
   *       = a} and {@code this.other[0] = n}, then {@code a} is in the result. See {@link
   *       LocalAssignmentScanner#untrackedStores}. An escape alone does not put the local variable
   *       in the result, so after {@code this.list = list}, the code can call {@code
   *       list.add("x")}, just as it can call {@code this.list.add("x")}. A store into the contents
   *       of the object that another local variable holds, as in {@code h.saved = a}, is an escape
   *       too if {@code h} is not {@linkplain #freshLocals fresh}, because {@code h} might hold a
   *       pre-existing object. So is a store into an object that is reached from {@code h}'s
   *       object, as in {@code h[0].saved = a}, if {@code h}'s object might reach any pre-existing
   *       object, even one whose modification the annotation permits. (A store into a fresh local
   *       variable's object, as in {@code b[0] = a}, makes {@code b}'s object contain {@code a}'s
   *       object, in the sense of the next paragraph.) If a lambda body or class body within the
   *       code stores a modifiable object anywhere other than in a local variable, then every local
   *       variable whose value escapes is in the result; see {@link
   *       LocalAssignmentScanner#storesInDeferredBody}.
   *   <li>The code that the local variable is assigned, such as {@code new Holder(n)}, might put a
   *       value that is not fresh or permitted into the object: the constructor might store its
   *       arguments, its enclosing instance, or the variables that a local or anonymous class
   *       captures.
   * </ul>
   *
   * <p>Passing a local variable's value to a method, as the receiver or as an argument, does not
   * put the local variable in the result, even if the method also receives a pre-existing object
   * that it might store into the local variable's object, as {@code r.add(p)} might. As the
   * documentation of {@link SideEffectsOnly} states, the checking treats two expressions as
   * possibly aliased only when an assignment in the method body relates them. A constructor
   * differs, as the last item above states: storing its arguments into the object that it
   * initializes is a constructor's usual job, and that object is the value that the local variable
   * is assigned.
   *
   * <p>The stores are recorded per variable, not per object, so a store through one local variable
   * must affect every local variable that might hold the same object. For example, after {@code
   * Node[] a = new Node[1]; Node[] b = a; b[0] = n;}, the array that {@code a} holds contains the
   * pre-existing {@code n}. So if one local variable is assigned the value of another, then the
   * first is in the result if the second is. The second is in the result if the first is, unless
   * the first is in the result only because of another value that it is assigned. For example,
   * after {@code Node[] b = {n}; Node[] c = flag ? a : b;}, {@code c} is in the result because
   * {@code b} is, but that implies nothing about {@code a}. By contrast, a store such as {@code
   * c[0] = n} puts both {@code a} and {@code b} in the result. If one local variable is assigned a
   * value, such as a method call as in {@code Node[] view = identity(a);}, that might yield an
   * object that another local variable that the value mentions holds or reaches, then either both
   * are in the result or neither is. The same holds for a pattern binding and the local variables
   * that the tested expression mentions; see {@link LocalAssignmentScanner#opaqueAliasPairs}. If a
   * local variable that is read from another's object, as in {@code Node[] row = box[0];}, is in
   * the result, then so is every local variable whose object it might hold. If one local variable's
   * object might contain another's, as after {@code b[0] = a} or {@code Node[] a = b[0];} (see
   * {@link LocalAssignmentScanner#contentAliasPairs}), then the container is in the result if the
   * contained one is. The contained one is in the result if the container's deeper contents might
   * change: if the container escapes, or if the code stores a value that is not fresh or permitted
   * into an object that is reached from the container, as in {@code b[0][0] = n}. A store into the
   * container's own elements or fields, as in {@code b[1] = n}, does not change the contained
   * object.
   *
   * <p>This analysis is flow-insensitive: a store that can execute only after a call still affects
   * the checking of that call. That is conservative.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created
   * @param freshOrPermittedLocals the local variables whose every possible value is fresh,
   *     immutable, or permitted; see {@link #freshOrPermittedLocals}
   * @return the local variables whose value might hold or reach a pre-existing object whose
   *     modification is not permitted
   */
  private Set<VariableElement> localsWithNonFreshContents(
      LocalAssignmentScanner localAssignments,
      Set<VariableElement> freshLocals,
      Set<VariableElement> freshOrPermittedLocals) {
    // A store into an object that is reached from a fresh local variable's object, as in
    // `wrapper[0].saved = a`, stays local only if that object is fresh too.  It might not be, even
    // if the annotation permits its modification, as after `Holder[] wrapper = {this.holder};`.
    // So determine which local variables might reach any pre-existing object, by computing the
    // result as if the annotation permitted nothing.
    Set<VariableElement> mightReachPreexisting =
        localAssignments.deepStoreAliasPairs.isEmpty()
            ? Collections.emptySet()
            // Nothing is permitted, so only a fresh local variable qualifies.
            : localsWithNonFreshContents(localAssignments, freshLocals, freshLocals, null);
    return localsWithNonFreshContents(
        localAssignments, freshLocals, freshOrPermittedLocals, mightReachPreexisting);
  }

  /**
   * Returns the local variables whose value might hold or reach a pre-existing object whose
   * modification is not permitted, as described for {@link
   * #localsWithNonFreshContents(LocalAssignmentScanner, Set, Set)}.
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created
   * @param freshOrPermittedLocals the local variables whose every possible value is fresh,
   *     immutable, or permitted; the same as {@code freshLocals} if {@code mightReachPreexisting}
   *     is null
   * @param mightReachPreexisting the local variables whose value might hold or reach any object
   *     that existed before the call, whether or not its modification is permitted; or null to
   *     compute that set itself, as if the {@link SideEffectsOnly} annotation permitted nothing. A
   *     store into an object that is reached from such a local variable's object, as in {@code
   *     a[0].f = b}, is an escape of {@code b}.
   * @return the local variables whose value might hold or reach a pre-existing object whose
   *     modification is not permitted
   */
  private Set<VariableElement> localsWithNonFreshContents(
      LocalAssignmentScanner localAssignments,
      Set<VariableElement> freshLocals,
      Set<VariableElement> freshOrPermittedLocals,
      @Nullable Set<VariableElement> mightReachPreexisting) {
    // If true, compute the result as if the annotation permitted nothing.
    boolean permitsNothing = mightReachPreexisting == null;
    // A store in a lambda body or class body might store such a value, because its value is not
    // analyzed.
    publishedContentsUnknown = localAssignments.storesInDeferredBody;
    NonFreshContents sets = new NonFreshContents();
    // The local variables whose objects the code stores into pre-existing state.
    Set<VariableElement> published = new HashSet<>(localAssignments.escaped);
    for (IPair<VariableElement, VariableElement> pair : localAssignments.storeAliasPairs) {
      if (!freshLocals.contains(pair.first)) {
        // The store, such as `h.saved = a`, might put the object that `a` holds into an object
        // that existed before the call.  That is an escape.
        published.add(pair.second);
      }
    }
    if (mightReachPreexisting != null) {
      for (IPair<VariableElement, VariableElement> pair : localAssignments.deepStoreAliasPairs) {
        if (mightReachPreexisting.contains(pair.first)) {
          // The store, such as `wrapper[0].saved = a`, might put the object that `a` holds into
          // an object that existed before the call.  That is an escape.
          published.add(pair.second);
        }
      }
    }
    for (VariableElement local : localAssignments.unknownContents) {
      sets.addUnpermitted(local);
    }
    for (IPair<VariableElement, CapturedValues> pair : localAssignments.capturedContents) {
      // At this point, no local variable is known to hold non-fresh contents.  If one that the
      // object captures turns out to, then `contentAliasPairs` makes the fixed point below add
      // `pair.first`.
      if (!areFreshOrPermitted(
          pair.second, freshOrPermittedLocals, Collections.emptySet(), permitsNothing, -1)) {
        sets.addUnpermitted(pair.first);
      }
    }
    for (IPair<VariableElement, TypeMirror> pair : localAssignments.enclosingInstanceContents) {
      if (permitsNothing || !permitsModificationAsContent(new ThisReference(pair.second), -1)) {
        // The new object might hold its implicit enclosing instance, which is not permitted.
        sets.addUnpermitted(pair.first);
      }
    }
    // The values that the code stores into objects that might be published objects.  If one of them
    // is not fresh or permitted, then each published object might hold it.
    List<ExpressionTree> untrackedStoreValues = new ArrayList<>(2);
    for (UntrackedStore store : localAssignments.untrackedStores) {
      VariableElement container = store.container();
      if (container == null
          || !(freshLocals.contains(container)
              || (container.getKind() == ElementKind.PARAMETER
                  && !localAssignments.assignedValues.containsKey(container)))) {
        untrackedStoreValues.add(store.value());
      }
    }
    if (localAssignments.contentAssignedValues.isEmpty()
        && localAssignments.deepContentAssignedValues.isEmpty()
        && untrackedStoreValues.isEmpty()
        && !localAssignments.storesInDeferredBody
        && localAssignments.ownFieldStoreClasses.isEmpty()
        && sets.unpermitted.isEmpty()) {
      // Nothing can put a local variable in the result.
      return sets.unpermitted;
    }

    // Pairs of local variables that might hold the same object, because the first is assigned the
    // value of the second.
    List<IPair<VariableElement, VariableElement>> assignedPairs = new ArrayList<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      Set<VariableElement> aliased = new HashSet<>(1);
      for (ExpressionTree value : entry.getValue()) {
        addPossibleLocals(value, aliased);
      }
      for (VariableElement other : aliased) {
        assignedPairs.add(IPair.of(entry.getKey(), other));
      }
    }
    // A local variable that might hold the result of a method call, a pattern binding, and so on,
    // is treated as if it were assigned each local variable that the value mentions.
    List<IPair<VariableElement, VariableElement>> identityPairs = new ArrayList<>(assignedPairs);
    identityPairs.addAll(localAssignments.opaqueAliasPairs);

    // Pairs of a local variable and an abstract object that the object that the local variable
    // holds might contain, in addition to those in `localAssignments.contentAliasPairs`.
    Set<IPair<VariableElement, VariableElement>> containmentPairs = new HashSet<>(2);
    Map<VariableElement, Set<VariableElement>> pointsTo =
        computePointsTo(
            localAssignments, identityPairs, containmentPairs, checker.getProcessingEnvironment());

    // Compute a least fixed point.  Adding a local variable to a set can make a stored value or an
    // operand that is that local variable no longer fresh, and can affect the local variable's
    // aliases and the objects that its object contains or is contained in.
    boolean changed = true;
    while (changed) {
      changed = false;
      for (ExpressionTree value : untrackedStoreValues) {
        if (publishedContentsUnknown) {
          break;
        }
        publishedContentsUnknown =
            !isFreshOrPermittedContent(
                value, freshOrPermittedLocals, sets.unpermitted, permitsNothing, -1);
      }
      if (publishedContentsUnknown) {
        for (VariableElement local : published) {
          changed |= sets.addDeepUnpermitted(local);
        }
      } else if (!localAssignments.ownFieldStoreClasses.isEmpty()) {
        // A store into a field of an object of a nested class changes only such an object.
        for (VariableElement local : published) {
          if (mightReachObjectOf(
              local,
              localAssignments.ownFieldStoreClasses,
              identityPairs,
              localAssignments.contentAliasPairs,
              containmentPairs)) {
            changed |= sets.addDeepUnpermitted(local);
          }
        }
      }
      for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
          localAssignments.contentAssignedValues.entrySet()) {
        VariableElement local = entry.getKey();
        for (ExpressionTree value : entry.getValue()) {
          if (!sets.everyObjectUnpermitted.contains(local)
              && !isFreshOrPermittedContent(
                  value, freshOrPermittedLocals, sets.unpermitted, permitsNothing, -1)) {
            changed |= sets.addUnpermitted(local);
          }
        }
      }
      for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
          localAssignments.deepContentAssignedValues.entrySet()) {
        VariableElement local = entry.getKey();
        for (ExpressionTree value : entry.getValue()) {
          if (!sets.deepUnpermitted.contains(local)
              && !isFreshOrPermittedContent(
                  value, freshOrPermittedLocals, sets.unpermitted, permitsNothing, -1)) {
            changed |= sets.addDeepUnpermitted(local);
          }
        }
      }
      if (permitsNothing) {
        // Nothing is permitted, so the result is the set of local variables that might reach a
        // pre-existing object.
        for (IPair<VariableElement, VariableElement> pair : localAssignments.deepStoreAliasPairs) {
          if (sets.unpermitted.contains(pair.first)) {
            published.add(pair.second);
            if (publishedContentsUnknown) {
              changed |= sets.addDeepUnpermitted(pair.second);
            }
          }
        }
      }
      for (IPair<VariableElement, VariableElement> pair : assignedPairs) {
        changed |= sets.addAssignment(pair.first, pair.second);
      }
      for (IPair<VariableElement, VariableElement> pair : localAssignments.opaqueAliasPairs) {
        changed |= sets.addLike(pair.first, pair.second);
        changed |= sets.addLike(pair.second, pair.first);
      }
      for (IPair<VariableElement, VariableElement> pair : localAssignments.contentAliasPairs) {
        changed |= sets.addContainment(pair.first, pair.second);
      }
      for (IPair<VariableElement, VariableElement> pair : containmentPairs) {
        changed |= sets.addContainment(pair.first, pair.second);
      }
      // A local variable that is read from another's object, as `row` is in `Node[] row = box[0];`,
      // might hold any object in that object's contents, such as the object that `a` holds after
      // `Node[][] box = {a};`.  If `row`'s object escapes, so does `a`'s object.  (The analysis
      // does not distinguish the elements or fields of an object, so if `box` also contains `c`'s
      // object, then `c`'s object is treated as escaping too.)
      for (Map.Entry<VariableElement, Set<VariableElement>> entry : pointsTo.entrySet()) {
        VariableElement local = entry.getKey();
        for (VariableElement object : entry.getValue()) {
          if (!object.equals(local)) {
            changed |= sets.addHeldObject(object, local);
          }
        }
      }
    }
    return sets.unpermitted;
  }

  /**
   * A store into an element or field of an object, as in {@code a[0] = v} or {@code this.saved.f =
   * v}.
   *
   * @param container the local variable that holds the object whose element or field is assigned,
   *     such as {@code a} in {@code a[0] = v}; or null if that object is the value of some other
   *     expression, such as {@code this.saved} in {@code this.saved.f = v}
   * @param value the stored value
   */
  private record UntrackedStore(@Nullable VariableElement container, ExpressionTree value) {}

  /**
   * Returns true if the object that the given local variable holds might be or reach an object of
   * one of the given classes. That is so if the local variable's type permits it, in the sense of
   * {@link #mightHoldObjectOf}, or if the object might contain, directly or indirectly, the object
   * that another local variable holds and that might be of one of the classes. An example of the
   * latter is {@code a} after {@code Wrapper[] a = {new Wrapper(l)};}, where {@code l} is of one of
   * the classes: a {@code Wrapper} cannot be of that class, but it might hold {@code l}'s object.
   *
   * @param local a local variable
   * @param classes classes declared within the code being checked
   * @param identityPairs pairs of local variables that might hold the same object
   * @param contentAliasPairs pairs of local variables such that the object that the first holds
   *     might contain the object that the second holds
   * @param containmentPairs more such pairs
   * @return true if the object that {@code local} holds might be or reach an object of one of
   *     {@code classes}
   */
  private boolean mightReachObjectOf(
      VariableElement local,
      Set<TypeElement> classes,
      List<IPair<VariableElement, VariableElement>> identityPairs,
      List<IPair<VariableElement, VariableElement>> contentAliasPairs,
      Set<IPair<VariableElement, VariableElement>> containmentPairs) {
    if (mightHoldObjectOf(local.asType(), classes)) {
      return true;
    }
    // The local variables whose object might be, or might be reached from, `local`'s object.
    Set<VariableElement> reached = new HashSet<>(2);
    reached.add(local);
    boolean changed = true;
    while (changed) {
      changed = false;
      for (IPair<VariableElement, VariableElement> pair : identityPairs) {
        if (reached.contains(pair.first)) {
          changed |= reached.add(pair.second);
        }
        if (reached.contains(pair.second)) {
          changed |= reached.add(pair.first);
        }
      }
      for (IPair<VariableElement, VariableElement> pair : contentAliasPairs) {
        if (reached.contains(pair.first)) {
          changed |= reached.add(pair.second);
        }
      }
      for (IPair<VariableElement, VariableElement> pair : containmentPairs) {
        if (reached.contains(pair.first)) {
          changed |= reached.add(pair.second);
        }
      }
    }
    for (VariableElement other : reached) {
      TypeMirror type = other.asType();
      if (type.getKind() == TypeKind.ARRAY) {
        if (mightHoldObjectOf(type, classes)) {
          return true;
        }
      } else if (!type.getKind().isPrimitive()) {
        for (TypeElement c : classes) {
          if (mightBeSameObject(c.asType(), type)) {
            return true;
          }
        }
      }
    }
    return false;
  }

  /**
   * Returns true if a value of the given type might be, or might be an array whose elements
   * (possibly nested) might be, an object of one of the given classes. Returns true for any type
   * other than an array type, because an object of such a type might reach an object of the classes
   * through its fields.
   *
   * @param type the type of a local variable
   * @param classes classes declared within the code being checked
   * @return true if a value of {@code type} might be or contain an object of one of {@code classes}
   */
  private boolean mightHoldObjectOf(TypeMirror type, Set<TypeElement> classes) {
    if (type.getKind() != TypeKind.ARRAY) {
      return true;
    }
    TypeMirror component = type;
    while (component.getKind() == TypeKind.ARRAY) {
      component = ((ArrayType) component).getComponentType();
    }
    if (component.getKind().isPrimitive()) {
      return false;
    }
    for (TypeElement c : classes) {
      if (mightBeSameObject(c.asType(), component)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The sets of local variables that {@link DisallowedSideEffects#localsWithNonFreshContents}
   * computes. The add methods maintain these subset relations: {@link #deepUnpermitted} is a subset
   * of {@link #everyObjectUnpermitted}, which is a subset of {@link #unpermitted}.
   */
  private static class NonFreshContents {

    /**
     * The local variables whose object might hold or reach an object that existed before the call
     * and whose modification the {@link SideEffectsOnly} annotation does not permit. This is the
     * result of {@link DisallowedSideEffects#localsWithNonFreshContents}.
     */
    final Set<VariableElement> unpermitted = new HashSet<>(2);

    /**
     * The local variables in {@link #unpermitted} such that every object that the local variable
     * might hold, rather than only some of them, might hold or reach an object whose modification
     * is not permitted. For example, a store such as {@code c[0] = n} affects every array that
     * {@code c} might hold. By contrast, after {@code Node[] a = new Node[1]; Node[] b = {n};
     * Node[] c = flag ? a : b;}, {@code c} is in {@link #unpermitted} but not in this set, because
     * the array that {@code a} holds does not contain {@code n}.
     */
    final Set<VariableElement> everyObjectUnpermitted = new HashSet<>(2);

    /**
     * The local variables in {@link #unpermitted} such that every object that is reached from their
     * object, at any depth, might have changed: their object has escaped, or the code stores a
     * value that is not fresh or permitted into an object that is reached from it. The objects that
     * their object contains are in {@link #unpermitted} too.
     */
    final Set<VariableElement> deepUnpermitted = new HashSet<>(2);

    /** Creates a new NonFreshContents, all of whose sets are empty. */
    NonFreshContents() {}

    /**
     * Adds the given local variable to {@link #unpermitted} and {@link #everyObjectUnpermitted}.
     *
     * @param local a local variable
     * @return true if a set changed
     */
    boolean addUnpermitted(VariableElement local) {
      boolean changed = everyObjectUnpermitted.add(local);
      changed |= unpermitted.add(local);
      return changed;
    }

    /**
     * Adds the given local variable to every set.
     *
     * @param local a local variable
     * @return true if a set changed
     */
    boolean addDeepUnpermitted(VariableElement local) {
      boolean changed = deepUnpermitted.add(local);
      changed |= addUnpermitted(local);
      return changed;
    }

    /**
     * Updates the sets for a local variable that is assigned the value of another, and possibly
     * other values too, as {@code target} is in {@code target = flag ? source : other}. Whatever
     * {@code source}'s object reaches, {@code target}'s object might reach. But {@code target}
     * affects {@code source} only if every object that {@code target} might hold is affected.
     *
     * @param target a local variable
     * @param source a local variable whose value is assigned to {@code target}
     * @return true if a set changed
     */
    boolean addAssignment(VariableElement target, VariableElement source) {
      boolean changed = false;
      if (deepUnpermitted.contains(source)) {
        changed |= addDeepUnpermitted(target);
      }
      if (unpermitted.contains(source)) {
        // Do not add `target` to `everyObjectUnpermitted`, because it might hold other objects.
        changed |= unpermitted.add(target);
      }
      changed |= addHeldObject(source, target);
      return changed;
    }

    /**
     * Updates the sets for a local variable whose object {@code holder} might hold. If every object
     * that {@code holder} might hold is affected, then so is {@code object}'s.
     *
     * @param object a local variable whose object {@code holder} might hold
     * @param holder a local variable
     * @return true if a set changed
     */
    boolean addHeldObject(VariableElement object, VariableElement holder) {
      boolean changed = false;
      if (deepUnpermitted.contains(holder)) {
        changed |= addDeepUnpermitted(object);
      }
      if (everyObjectUnpermitted.contains(holder)) {
        changed |= addUnpermitted(object);
      }
      return changed;
    }

    /**
     * Adds {@code to} to {@link #deepUnpermitted} if that set contains {@code from}, and to {@link
     * #unpermitted} and {@link #everyObjectUnpermitted} if {@link #unpermitted} contains {@code
     * from}, because they might hold the same object or one might reach the other's.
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
      if (deepUnpermitted.contains(container)) {
        changed |= addDeepUnpermitted(contained);
      }
      return changed;
    }
  }

  /**
   * Returns the abstract objects that each local variable might hold.
   *
   * <p>Each local variable stands for an abstract object: the objects that it is assigned other
   * than by copying another local variable's value. A local variable might hold the abstract object
   * that it stands for, those that the local variables whose values it is assigned might hold, and,
   * if it is assigned a value that is read from another local variable's object, as in {@code
   * Node[] row = a[0];}, or that a call might read from it, as in {@code Node[] row = h.getRow();},
   * those that are reached from that object and whose type is compatible with the local variable's.
   * So after {@code Node[] b = a;}, {@code b} might hold the abstract object that {@code a} stands
   * for, and after {@code Node[][] box = {a}; Node[] row = box[0];}, so might {@code row}; but
   * after {@code Node n = box[0][0];}, {@code n} does not, because a {@code Node} cannot be a
   * {@code Node[]}.
   *
   * <p>A local variable that is assigned only copies of other local variables' values (and {@code
   * null}), as {@code b} is in {@code Node[] b = a;}, stands for no abstract object of its own (see
   * {@link #isCopyOnly}): every object that it holds is one that another local variable holds.
   *
   * <p>A read from an object, as in {@code Node[] row = box[0];}, does not add to the contents of
   * {@code box}'s abstract objects: what it reads is already in them. But a read whose value might
   * be an array that contains an abstract object, as {@code rows} might after {@code Cell[][][] box
   * = {{a}}; Cell[][] rows = box[0];} (see {@link #mightContain}), puts that abstract object in the
   * contents of the abstract object that the reader stands for, and is recorded in {@code
   * containmentPairs}. So does a read from an object into whose contents the code stores a value
   * that is not a copy of a local variable's value, as {@code h} does after {@code Holder[] box =
   * {new Holder(a)}; Holder h = box[0];}: the value read might be an object that no local variable
   * holds, such as the new {@code Holder}, which reaches the abstract object that {@code a} stands
   * for whatever the types (see {@link LocalAssignmentScanner#indirectStorePairs}).
   *
   * @param localAssignments the assignments to local variables in the code being checked
   * @param identityPairs pairs of local variables such that the first might hold the objects that
   *     the second holds
   * @param containmentPairs a set to which this method adds pairs of a local variable and an
   *     abstract object such that the object that the local variable holds might contain the
   *     abstract object, but that are not recorded in {@link
   *     LocalAssignmentScanner#contentAliasPairs}
   * @param env the processing environment
   * @return a map from each local variable to the abstract objects that it might hold; a local
   *     variable that is absent might hold only the abstract object that it stands for
   */
  private static Map<VariableElement, Set<VariableElement>> computePointsTo(
      LocalAssignmentScanner localAssignments,
      List<IPair<VariableElement, VariableElement>> identityPairs,
      Set<IPair<VariableElement, VariableElement>> containmentPairs,
      ProcessingEnvironment env) {
    Types types = env.getTypeUtils();
    Map<VariableElement, Set<VariableElement>> pointsTo = new HashMap<>(2);
    for (Map.Entry<VariableElement, List<ExpressionTree>> entry :
        localAssignments.assignedValues.entrySet()) {
      VariableElement local = entry.getKey();
      if (!localAssignments.otherwiseAssigned.contains(local) && allCopyOnly(entry.getValue())) {
        pointsTo.put(local, new HashSet<>(2));
      }
    }
    // The pairs in `contentAliasPairs` that record a store or an initialization, rather than a
    // read.  The pairs are compared by identity, because a store such as `box[0] = row` and a read
    // such as `row = box[0]` yield equal pairs.
    Set<IPair<VariableElement, VariableElement>> projectionPairs =
        Collections.newSetFromMap(new IdentityHashMap<>());
    projectionPairs.addAll(localAssignments.projectionPairs);
    List<IPair<VariableElement, VariableElement>> storePairs = new ArrayList<>(2);
    for (IPair<VariableElement, VariableElement> pair : localAssignments.contentAliasPairs) {
      if (!projectionPairs.contains(pair)) {
        storePairs.add(pair);
      }
    }
    // The pairs in `storePairs` whose second abstract object might be reached from an object in
    // the contents of the first that no local variable holds; compared by identity, as above.
    Set<IPair<VariableElement, VariableElement>> indirectStorePairs =
        Collections.newSetFromMap(new IdentityHashMap<>());
    indirectStorePairs.addAll(localAssignments.indirectStorePairs);
    // Pairs of local variables such that the second might hold a value that is read from the
    // first's
    // object.  An opaque value, such as the result of the call `h.getRow()`, might be a part of the
    // object that a local variable that it mentions holds, as well as that object itself.
    List<IPair<VariableElement, VariableElement>> readPairs =
        new ArrayList<>(localAssignments.projectionPairs);
    for (IPair<VariableElement, VariableElement> pair : localAssignments.opaqueAliasPairs) {
      readPairs.add(IPair.of(pair.second, pair.first));
    }
    // Maps each abstract object to the abstract objects that might be in its contents.
    Map<VariableElement, Set<VariableElement>> contents = new HashMap<>(2);
    // Maps each abstract object to the abstract objects that might be reached from an object in its
    // contents that no local variable holds, as the array that `a` holds is from the new `Holder`
    // in `Holder[] box = {new Holder(a)};`.  Each is also in `contents`.
    Map<VariableElement, Set<VariableElement>> indirectContents = new HashMap<>(1);
    boolean changed = true;
    while (changed) {
      changed = false;
      for (IPair<VariableElement, VariableElement> pair : identityPairs) {
        // Copy the source, which is the same set as the target if a variable is assigned itself.
        List<VariableElement> source = new ArrayList<>(pointsTo(pointsTo, pair.second));
        changed |= pointsTo(pointsTo, pair.first).addAll(source);
      }
      for (IPair<VariableElement, VariableElement> pair : storePairs) {
        Set<VariableElement> containedObjects = pointsTo(pointsTo, pair.second);
        boolean indirect = indirectStorePairs.contains(pair);
        for (VariableElement container : new ArrayList<>(pointsTo(pointsTo, pair.first))) {
          changed |=
              contents.computeIfAbsent(container, k -> new HashSet<>(2)).addAll(containedObjects);
          if (indirect) {
            changed |=
                indirectContents
                    .computeIfAbsent(container, k -> new HashSet<>(2))
                    .addAll(containedObjects);
          }
        }
      }
      for (IPair<VariableElement, VariableElement> pair : readPairs) {
        Set<VariableElement> containers = new HashSet<>(pointsTo(pointsTo, pair.first));
        Set<VariableElement> read = new HashSet<>(2);
        for (VariableElement container : containers) {
          Set<VariableElement> containedObjects = contents.get(container);
          if (containedObjects != null) {
            read.addAll(containedObjects);
          }
        }
        VariableElement reader = pair.second;
        TypeMirror readerType = types.erasure(reader.asType());
        Set<VariableElement> readerPointsTo = pointsTo(pointsTo, reader);
        Set<VariableElement> reachable = reachableObjects(read, contents);
        // The value read might be an object that no local variable holds, such as the `Holder` in
        // `Holder[] box = {new Holder(a)}; Holder h = box[0];`, which contains the array that `a`
        // holds even though a `Holder` cannot be a `Cell[]`.  The reader stands for that object.
        containers.addAll(reachable);
        for (VariableElement container : containers) {
          Set<VariableElement> indirect = indirectContents.get(container);
          if (indirect == null) {
            continue;
          }
          for (VariableElement object : new ArrayList<>(indirect)) {
            if (!object.equals(reader)) {
              changed |= contents.computeIfAbsent(reader, k -> new HashSet<>(2)).add(object);
              // The object that the reader holds might itself reach `object` only through an
              // object that no local variable holds, as the `OuterBox` in `OuterBox[] box = {new
              // OuterBox(new RowWrapper(a))}; OuterBox o = box[0];` reaches the array that `a`
              // holds through the new `RowWrapper`.  So a read from it, as in `RowWrapper w =
              // o.wrapper;`, might reach `object` too.
              changed |=
                  indirectContents.computeIfAbsent(reader, k -> new HashSet<>(2)).add(object);
              changed |= containmentPairs.add(IPair.of(reader, object));
              // The object might be reached from an object in the reader's contents that no local
              // variable holds, as the array that `a` holds is from the `RowWrapper` that
              // `OuterBox o = box[0];` reaches after `OuterBox[] box = {new OuterBox(new
              // RowWrapper(a))};`.  A later read from the reader's object, as in
              // `RowWrapper w = o.wrapper;`, might read that intermediate object.
              changed |=
                  indirectContents.computeIfAbsent(reader, k -> new HashSet<>(2)).add(object);
            }
          }
        }
        for (VariableElement object : reachable) {
          TypeMirror objectType = types.erasure(object.asType());
          // An object whose type is incompatible with the reader's cannot be the value read, as
          // the array that `a` holds is not the `Node` that `Node n = box[0][0];` reads.
          if (TypesUtils.isCastable(objectType, readerType, env)) {
            changed |= readerPointsTo.add(object);
          }
          // The value read might be an intermediate array of a nested array initializer, which
          // contains the object.  The reader stands for that intermediate array, which is not the
          // object itself.
          if (mightContain(readerType, objectType, env)) {
            changed |= contents.computeIfAbsent(reader, k -> new HashSet<>(2)).add(object);
            changed |= containmentPairs.add(IPair.of(reader, object));
          }
        }
      }
    }
    return pointsTo;
  }

  /**
   * Returns true if a value of type {@code readerType} might be an array that contains an object of
   * type {@code objectType}, directly or through nested arrays.
   *
   * <p>{@link LocalAssignmentScanner#recordInitialContents} records no abstract object for an
   * intermediate array of a nested array initializer, as the {@code Cell[][]} in {@code Cell[][][]
   * box = {{a}};}. It records the array that {@code a} holds as in the contents of {@code box}'s
   * object. So a read of that intermediate array, as in {@code Cell[][] rows = box[0];}, might hold
   * an array that contains the array that {@code a} holds, and {@link #computePointsTo} records the
   * array that {@code a} holds as in the contents of the abstract object that {@code rows} stands
   * for. It does not treat {@code rows} as though it might hold the array that {@code a} holds,
   * because a value that is stored into the contents of the object that {@code rows} holds is not
   * stored into the contents of the array that {@code a} holds.
   *
   * @param readerType the erased type of a local variable that reads a value from an object
   * @param objectType the erased type of an abstract object
   * @param env the processing environment
   * @return true if a value of type {@code readerType} might be an array that contains an object of
   *     type {@code objectType}
   */
  private static boolean mightContain(
      TypeMirror readerType, TypeMirror objectType, ProcessingEnvironment env) {
    TypeMirror type = readerType;
    while (type.getKind() == TypeKind.ARRAY) {
      type = ((ArrayType) type).getComponentType();
      // A cast from a reference type to a primitive type might be legal, because it unboxes the
      // value, but an array of primitives holds no object.
      if (!type.getKind().isPrimitive() && TypesUtils.isCastable(objectType, type, env)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if every given value {@linkplain #isCopyOnly is a copy of a local variable's value
   * or {@code null}}.
   *
   * @param values expression trees
   * @return true if every given value is a copy of a local variable's value or {@code null}
   */
  private static boolean allCopyOnly(List<? extends ExpressionTree> values) {
    for (ExpressionTree value : values) {
      if (!isCopyOnly(value)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given value, assigned to a local variable, is a copy of another local
   * variable's value or {@code null}: every value that it might evaluate to, in the sense of {@link
   * #addPossibleLocals}, is a local variable or {@code null}. Such a value supplies no object that
   * another local variable does not already hold.
   *
   * @param value an expression tree
   * @return true if {@code value} is a copy of a local variable's value or {@code null}
   */
  private static boolean isCopyOnly(ExpressionTree value) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
    if (stripped instanceof ConditionalExpressionTree conditional) {
      return isCopyOnly(conditional.getTrueExpression())
          && isCopyOnly(conditional.getFalseExpression());
    } else if (stripped instanceof AssignmentTree assignment) {
      return isCopyOnly(assignment.getExpression());
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      return allCopyOnly(switchResults(switchExpression));
    } else {
      return stripped.getKind() == Tree.Kind.NULL_LITERAL || possibleLocal(stripped) != null;
    }
  }

  /**
   * Returns the abstract objects that the given local variable might hold, according to the given
   * map, adding an entry for the local variable if there is none. Initially, a local variable might
   * hold only the abstract object that it stands for. See {@link #computePointsTo}.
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
   *       predicate, or an element of such an array, as in {@code (new Node[] {n})[0]},
   *   <li>a {@code new} expression for an object whose arguments and enclosing instance (if any)
   *       satisfy this predicate, and that {@linkplain
   *       LocalAssignmentScanner#mightRetainCapturedValues retains no captured value} or retains
   *       only {@linkplain #areFreshOrPermitted fresh or permitted} ones; the constructor might
   *       store its arguments in the new object. An implicit enclosing instance satisfies this
   *       predicate if it {@linkplain LocalAssignmentScanner#implicitEnclosingInstanceType can be
   *       determined}, as {@code this} or as an enclosing instance such as {@code Outer.this}, and
   *       the {@link SideEffectsOnly} annotation permits its modification.
   *   <li>a local variable in {@code freshLocals} but not in {@code nonFreshContentsLocals} (unless
   *       it {@linkplain #holdsNoObjects cannot hold an object}, as an {@code int[]} cannot), or an
   *       element of the array that such a local variable holds, as in {@code a[0]} or {@code
   *       a[0][1]}, or
   *   <li>an assignment expression whose right-hand side satisfies this predicate, unless {@link
   *       #mightChangeThroughTarget} returns true for it, or
   *   <li>an expression whose modification the {@link SideEffectsOnly} annotation {@linkplain
   *       #sideEffectsOnlyPermitsModification permits}, including that of its enclosing instances
   *       if it might be the object under construction; see {@link #permitsModificationAsContent}.
   * </ul>
   *
   * <p>An element of a fresh array whose local variable is not in {@code nonFreshContentsLocals}
   * satisfies this predicate, because every value stored into that array does. By contrast, a field
   * of a fresh object does not: the object's constructor might have stored a pre-existing object
   * there.
   *
   * <p>An assignment expression that assigns to a local variable in {@code nonFreshContentsLocals},
   * as in {@code {row = new Node[1]}} where the code also contains {@code row[0] = n}, does not
   * satisfy this predicate: the local variable holds the same object as the value does. Likewise
   * for an assignment to an element or field that is reached from such a local variable. But if the
   * value is not a {@code new} expression and modification of the local variable is permitted, then
   * the assignment expression can satisfy this predicate.
   *
   * @param value an expression tree that is stored into the contents of an object
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created, or whose every possible value is fresh, immutable, or permitted; see {@link
   *     #freshOrPermittedLocals}
   * @param nonFreshContentsLocals the local variables currently known to hold an object that might
   *     hold a pre-existing object whose modification is not permitted
   * @param permitsNothing if true, treat the {@link SideEffectsOnly} annotation as permitting
   *     nothing
   * @param call the integer that identifies the call that is passed the object into whose contents
   *     {@code value} is stored, if the call executes at most once per execution of the code being
   *     checked and {@code value} is evaluated before it; otherwise -1. See {@link
   *     #isCleanArrayArgument}.
   * @return true if storing {@code value} into the contents of a fresh object keeps the object free
   *     of pre-existing objects whose modification is not permitted
   */
  private boolean isFreshOrPermittedContent(
      ExpressionTree value,
      Set<VariableElement> freshLocals,
      Set<VariableElement> nonFreshContentsLocals,
      boolean permitsNothing,
      int call) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
    if (TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))) {
      return true;
    }
    // The subexpressions, every one of which must satisfy this predicate.
    List<? extends ExpressionTree> parts;
    if (stripped instanceof ConditionalExpressionTree conditional) {
      parts = List.of(conditional.getTrueExpression(), conditional.getFalseExpression());
    } else if (stripped instanceof AssignmentTree assignment) {
      if (mightChangeThroughTarget(
          assignment, freshLocals, nonFreshContentsLocals, permitsNothing, call)) {
        return false;
      }
      parts = List.of(assignment.getExpression());
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      parts = switchResults(switchExpression);
    } else if (stripped instanceof NewArrayTree newArray) {
      List<? extends ExpressionTree> initializers = newArray.getInitializers();
      parts = initializers == null ? Collections.emptyList() : initializers;
    } else if (stripped instanceof NewClassTree newClass) {
      if (LocalAssignmentScanner.mightRetainCapturedValues(newClass)
          && !areFreshOrPermitted(
              capturedValues.get(newClass),
              freshLocals,
              nonFreshContentsLocals,
              permitsNothing,
              call)) {
        return false;
      }
      if (LocalAssignmentScanner.hasImplicitEnclosingInstance(newClass)) {
        // The implicit enclosing instance is like a written operand, which must satisfy this
        // predicate.
        TypeMirror enclosingInstanceType =
            LocalAssignmentScanner.implicitEnclosingInstanceType(newClass, thisType);
        if (enclosingInstanceType == null
            || permitsNothing
            || !permitsModificationAsContent(new ThisReference(enclosingInstanceType), call)) {
          return false;
        }
      }
      parts = LocalAssignmentScanner.constructorOperands(newClass);
    } else {
      if (stripped.getKind() == Tree.Kind.NULL_LITERAL) {
        return true;
      }
      // The array or receiver that the value is read from might be a conditional expression, as in
      // `(flag ? a : this.left)[0]`.  Every value that the tree might evaluate to must satisfy this
      // predicate.
      List<JavaExpression> alternatives = new ArrayList<>(1);
      addPossibleValues(stripped, alternatives, thisType);
      // Whether every array that the value reads an element from and that is written inline as a
      // `new` expression, as in `(flag ? new Node[] {n} : this.nodes)[0]`, holds only fresh or
      // permitted values.  The test is made on the trees, because `JavaExpression#fromTree` maps
      // a `new` expression for an object in the initializer to `Unknown`.
      boolean inlineArraysClean =
          !(stripped instanceof ArrayAccessTree arrayAccessTree)
              || inlineArrayRootsAreClean(
                  arrayAccessTree.getExpression(),
                  freshLocals,
                  nonFreshContentsLocals,
                  permitsNothing,
                  call);
      for (JavaExpression alternative : alternatives) {
        JavaExpression array = alternative;
        while (array instanceof ArrayAccess arrayAccess) {
          array = arrayAccess.getArray();
        }
        // `addPossibleValues` omits an array that a `new` expression creates.  In its place, it
        // adds the whole access, whose array is an `ArrayCreation`, or an `Unknown` for a
        // conditional, `switch`, or assignment expression that might evaluate to such an array.
        // `inlineArrayRootsAreClean` has examined those arrays, and the other arrays that such an
        // expression might evaluate to are among `alternatives`.
        if ((array instanceof ArrayCreation
                || (array instanceof Unknown && stripped instanceof ArrayAccessTree))
            && inlineArraysClean) {
          continue;
        }
        if (array instanceof LocalVariable localVariable) {
          VariableElement local = localVariable.getElement();
          if (freshLocals.contains(local)
              && (!nonFreshContentsLocals.contains(local) || holdsNoObjects(local))) {
            continue;
          }
        }
        if (permitsNothing || !permitsModificationAsContent(alternative, call)) {
          return false;
        }
      }
      return true;
    }
    for (ExpressionTree part : parts) {
      if (!isFreshOrPermittedContent(
          part, freshLocals, nonFreshContentsLocals, permitsNothing, call)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the given assignment expression might evaluate to an object into which the code
   * being checked stores, through the assignment's target, a pre-existing object whose modification
   * is not permitted. An example is {@code this.saved = new Node[1]} in code that also contains
   * {@code this.saved[0] = n}. Like {@link #localsWithNonFreshContents}, this is flow-insensitive,
   * and it does not determine which published object a store changes.
   *
   * <p>Returns false if the assigned value is an array whose elements are of primitive type or of
   * an immutable JDK type, such as an {@code int[]}, because it cannot hold a modifiable object.
   *
   * @param assignment an assignment expression
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created, or whose every possible value is fresh, immutable, or permitted; see {@link
   *     #freshOrPermittedLocals}
   * @param nonFreshContentsLocals the local variables currently known to hold an object that might
   *     hold a pre-existing object whose modification is not permitted
   * @param permitsNothing if true, treat the {@link SideEffectsOnly} annotation as permitting
   *     nothing
   * @param call the integer that identifies the call that is passed the object, or -1; see {@link
   *     #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int)}
   * @return true if {@code assignment} might evaluate to an object that holds a pre-existing object
   *     that was stored through the assignment's target
   */
  private boolean mightChangeThroughTarget(
      AssignmentTree assignment,
      Set<VariableElement> freshLocals,
      Set<VariableElement> nonFreshContentsLocals,
      boolean permitsNothing,
      int call) {
    if (TreeUtils.typeOf(assignment.getExpression()) instanceof ArrayType arrayType
        && TypesUtils.isImmutableTypeInJdk(arrayType.getComponentType())) {
      // An array such as an `int[]` cannot hold an object that can be modified.
      return false;
    }
    boolean mightBeNew =
        addPossibleValues(assignment.getExpression(), new ArrayList<>(1), thisType);
    // The local variable that is the target, or through which the target is reached.  The local
    // variable holds the value too, or an object that the local variable holds does.  So a store
    // elsewhere, as in `row[0] = n` where the value is `row = new Node[1]`, might change the
    // contents of the value.
    VariableElement root = LocalAssignmentScanner.rootLocal(assignment.getVariable());
    if (root != null
        && nonFreshContentsLocals.contains(root)
        && !holdsNoObjects(root)
        // A value that is not a `new` expression might nonetheless be read from a new object, as in
        // `row = (new Node[1][1])[0]`.
        && (mightBeNew
            || permitsNothing
            || !permitsModificationAsContent(new LocalVariable(root), call))) {
      return true;
    }
    return mightBeNew && publishedContentsUnknown && (root == null || !freshLocals.contains(root));
  }

  /**
   * Returns true if every value that an object of a local or anonymous class captures is fresh or
   * permitted, in the sense of {@link #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean,
   * int)}: each captured variable cannot hold an object that can be modified, is in {@code
   * freshLocals} but not in {@code nonFreshContentsLocals}, or is one whose modification is
   * permitted; and modification of {@code this}, and of every enclosing instance, is permitted if
   * the object might use an enclosing instance.
   *
   * @param captured what the object captures, or null if that is unknown
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created, or whose every possible value is fresh, immutable, or permitted; see {@link
   *     #freshOrPermittedLocals}
   * @param nonFreshContentsLocals the local variables currently known to hold an object that might
   *     hold a pre-existing object whose modification is not permitted
   * @param permitsNothing if true, treat the {@link SideEffectsOnly} annotation as permitting
   *     nothing
   * @param call the integer that identifies the call that is passed the object, or -1; see {@link
   *     #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int)}
   * @return true if every captured value is fresh or permitted; false if {@code captured} is null
   */
  private boolean areFreshOrPermitted(
      @Nullable CapturedValues captured,
      Set<VariableElement> freshLocals,
      Set<VariableElement> nonFreshContentsLocals,
      boolean permitsNothing,
      int call) {
    if (captured == null) {
      return false;
    }
    // In a constructor, `permitsModificationAsContent` also requires that each enclosing instance
    // of the object under construction is permitted, because the captured instance might be one.
    if (captured.enclosingInstance()
        && (permitsNothing || !permitsModificationAsContent(new ThisReference(thisType), call))) {
      return false;
    }
    for (VariableElement local : captured.locals()) {
      if (TypesUtils.isImmutableTypeInJdk(local.asType())
          || (freshLocals.contains(local)
              && (!nonFreshContentsLocals.contains(local) || holdsNoObjects(local)))) {
        continue;
      }
      if (permitsNothing || !permitsModificationAsContent(new LocalVariable(local), call)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if every array that the given array expression might evaluate to and that is
   * written inline as a {@code new} expression holds only {@linkplain
   * #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int) fresh or permitted} values,
   * at any depth. The arrays are found as {@link #addPossibleValues} finds them: through the
   * branches of a conditional expression, the right-hand side of an assignment, the results of a
   * {@code switch} expression, and the array of an array access. Other arrays, such as {@code
   * this.cells} in {@code (flag ? new Cell[] {c} : this.cells)}, are not examined.
   *
   * @param arrayTree an expression tree that evaluates to an array, from which an element is read
   * @param freshLocals the local variables that always hold an object that the code being checked
   *     created, or whose every possible value is fresh, immutable, or permitted; see {@link
   *     #freshOrPermittedLocals}
   * @param nonFreshContentsLocals the local variables currently known to hold an object that might
   *     hold a pre-existing object whose modification is not permitted
   * @param permitsNothing if true, treat the {@link SideEffectsOnly} annotation as permitting
   *     nothing
   * @param call the integer that identifies the call that is passed the array, or -1; see {@link
   *     #isFreshOrPermittedContent(ExpressionTree, Set, Set, boolean, int)}
   * @return true if every inline array that {@code arrayTree} might evaluate to holds only fresh or
   *     permitted values
   */
  private boolean inlineArrayRootsAreClean(
      ExpressionTree arrayTree,
      Set<VariableElement> freshLocals,
      Set<VariableElement> nonFreshContentsLocals,
      boolean permitsNothing,
      int call) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(arrayTree);
    List<? extends ExpressionTree> parts;
    if (stripped instanceof ConditionalExpressionTree conditional) {
      parts = List.of(conditional.getTrueExpression(), conditional.getFalseExpression());
    } else if (stripped instanceof AssignmentTree assignment) {
      if (mightChangeThroughTarget(
          assignment, freshLocals, nonFreshContentsLocals, permitsNothing, call)) {
        return false;
      }
      parts = List.of(assignment.getExpression());
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      parts = switchResults(switchExpression);
    } else if (stripped instanceof ArrayAccessTree arrayAccess) {
      parts = List.of(arrayAccess.getExpression());
    } else if (stripped instanceof NewArrayTree) {
      return isFreshOrPermittedContent(
          stripped, freshLocals, nonFreshContentsLocals, permitsNothing, call);
    } else {
      return true;
    }
    for (ExpressionTree part : parts) {
      if (!inlineArrayRootsAreClean(
          part, freshLocals, nonFreshContentsLocals, permitsNothing, call)) {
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
    addPossibleLocals(tree, locals, false);
  }

  /**
   * Adds to {@code locals} the local variables whose value the given tree might evaluate to, in the
   * sense of {@link #addPossibleValues}. If {@code omitImmutable} is true, omits each part of the
   * tree whose value is of primitive type or of an immutable JDK type, as {@link
   * #isFreshOrNull(ExpressionTree, Set, boolean)} does when its {@code allowImmutable} argument is
   * true.
   *
   * @param tree an expression tree
   * @param locals the set to which to add the local variables
   * @param omitImmutable if true, omit the parts of {@code tree} whose value cannot be modified
   */
  private static void addPossibleLocals(
      ExpressionTree tree, Set<VariableElement> locals, boolean omitImmutable) {
    ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (omitImmutable && TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))) {
      return;
    }
    if (stripped instanceof ConditionalExpressionTree conditional) {
      addPossibleLocals(conditional.getTrueExpression(), locals, omitImmutable);
      addPossibleLocals(conditional.getFalseExpression(), locals, omitImmutable);
    } else if (stripped instanceof AssignmentTree assignment) {
      addPossibleLocals(assignment.getExpression(), locals, omitImmutable);
    } else if (stripped instanceof SwitchExpressionTree switchExpression) {
      for (ExpressionTree result : switchResults(switchExpression)) {
        addPossibleLocals(result, locals, omitImmutable);
      }
    } else if (stripped instanceof IdentifierTree) {
      VariableElement local =
          LocalAssignmentScanner.localVariable(TreeUtils.elementFromTree(stripped));
      if (local != null) {
        locals.add(local);
      }
    }
  }

  /**
   * The values that a local or anonymous class captures. Each object of the class might hold them,
   * though no call site writes them.
   *
   * @param locals the local variables, including formal parameters, that the class captures
   * @param enclosingInstance true if an object of the class might use {@code this} or an enclosing
   *     instance, such as {@code Outer.this}, of the code that contains the class
   */
  private record CapturedValues(Set<VariableElement> locals, boolean enclosingInstance) {}

  /**
   * How an object of a local or anonymous class uses the instances that enclose the class. Each
   * constant subsumes the preceding ones.
   */
  private enum EnclosingInstanceUse {
    /** The object uses no enclosing instance. */
    NONE,
    /** The object might use an enclosing instance. */
    USED,
    /** The values that the object captures cannot be determined. */
    UNKNOWN
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the code
   * being checked created. That is, the expression is a {@code new} expression, the {@code null}
   * literal, or one of the given fresh local variables, possibly within parentheses and reference
   * casts, or it is a conditional expression each of whose branches is such an expression, a {@code
   * switch} expression each of whose {@linkplain #switchResults results} is, or an assignment
   * expression whose right-hand side is such an expression. Examples are {@code (b ? new Node() :
   * null)} and {@code (c = a)}.
   *
   * <p>This method does not look through a cast that involves a primitive type. For example, {@code
   * (int) new Integer(5)} unboxes the new object, and boxing the result might yield a cached {@code
   * Integer} that existed before the call. Likewise, this method does not look through a
   * conditional, {@code switch}, or assignment expression of primitive type.
   *
   * @param tree an expression tree
   * @param freshLocals local variables that always hold {@code null} or an object that the code
   *     being checked created
   * @return true if the given expression evaluates to {@code null} or to an object that the code
   *     being checked created
   */
  private static boolean isFreshOrNull(ExpressionTree tree, Set<VariableElement> freshLocals) {
    return isFreshOrNull(tree, freshLocals, false);
  }

  /**
   * Returns true if the given expression evaluates to {@code null} or to an object that the code
   * being checked created, as described for {@link #isFreshOrNull(ExpressionTree, Set)}. But if
   * {@code allowImmutable} is true, then a value of primitive type or of an immutable JDK type,
   * including one that a conditional, {@code switch}, or assignment expression yields, is also
   * permitted, because it cannot be modified.
   *
   * @param tree an expression tree
   * @param freshLocals local variables that always hold {@code null} or an object that the code
   *     being checked created, or, if {@code allowImmutable} is true, a value that cannot be
   *     modified
   * @param allowImmutable if true, also permit a value of primitive type or of an immutable JDK
   *     type
   * @return true if the given expression evaluates to {@code null} or to an object that the code
   *     being checked created, or, if {@code allowImmutable} is true, to a value that cannot be
   *     modified
   */
  private static boolean isFreshOrNull(
      ExpressionTree tree, Set<VariableElement> freshLocals, boolean allowImmutable) {
    ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
    if (allowImmutable && TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(t))) {
      return true;
    }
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
            && isFreshOrNull(conditional.getTrueExpression(), freshLocals, allowImmutable)
            && isFreshOrNull(conditional.getFalseExpression(), freshLocals, allowImmutable);
      }
      case ASSIGNMENT -> {
        AssignmentTree assignment = (AssignmentTree) t;
        // As for a conditional expression, boxing the result of an assignment expression of
        // primitive type might yield a cached object.
        yield !TreeUtils.typeOf(assignment).getKind().isPrimitive()
            && isFreshOrNull(assignment.getExpression(), freshLocals, allowImmutable);
      }
      case SWITCH_EXPRESSION -> {
        SwitchExpressionTree switchExpression = (SwitchExpressionTree) t;
        // As for a conditional expression, boxing the result of a `switch` expression of
        // primitive type might yield a cached object.
        if (TreeUtils.typeOf(switchExpression).getKind().isPrimitive()) {
          yield false;
        }
        for (ExpressionTree result : switchResults(switchExpression)) {
          if (!isFreshOrNull(result, freshLocals, allowImmutable)) {
            yield false;
          }
        }
        yield true;
      }
      default -> false;
    };
  }

  /**
   * Returns true if the given expression always evaluates to {@code null}: it is the {@code null}
   * literal or one of the given local variables, possibly within parentheses and reference casts,
   * or it is a conditional expression each of whose branches is such an expression, a {@code
   * switch} expression each of whose {@linkplain #switchResults results} is, or an assignment
   * expression whose right-hand side is such an expression. An example is {@code (nil = null)}.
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
      case SWITCH_EXPRESSION -> {
        for (ExpressionTree result : switchResults((SwitchExpressionTree) t)) {
          if (!isNullOnly(result, nullOnlyLocals)) {
            yield false;
          }
        }
        yield true;
      }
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
   * whose branches is such an expression, a {@code switch} expression of reference type each of
   * whose {@linkplain #switchResults results} is, or an assignment expression of reference type
   * whose right-hand side is such an expression.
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
      case SWITCH_EXPRESSION -> {
        SwitchExpressionTree switchExpression = (SwitchExpressionTree) t;
        if (TreeUtils.typeOf(switchExpression).getKind().isPrimitive()) {
          yield false;
        }
        for (ExpressionTree result : switchResults(switchExpression)) {
          if (!isNewPrimitiveArrayOrNull(result, primitiveArrayLocals)) {
            yield false;
          }
        }
        yield true;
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
    // Compute a greatest fixed point, as `freshLocals` does.  Removing a local variable from the
    // result can make another local variable that is assigned its value no longer satisfy
    // `isPermitted`.  The result is sound because Java's definite assignment rules ensure that
    // every local variable that a value mentions has already been assigned, so by induction over
    // the execution it holds a value that satisfies `isPermitted`.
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
   * other expression, such as a field or an array element. It also records the values that are
   * stored into the contents of the object that each local variable holds, and the local variables
   * whose values escape.
   *
   * <p>This scanner descends into the body of a lambda and of a local or anonymous class, which
   * {@link DisallowedSideEffects} itself does not scan, but in such a body it records only
   * assignments to expressions that are not local variables. Such an assignment might run during
   * the code being checked, so it is collected -- unless it assigns to a field of the {@code this}
   * of such a class, which is a different object than the {@code this} of the code being checked.
   * {@link #deferredStoreSites} contains the collected ones, which {@link DisallowedSideEffects}
   * ignores if the code being checked surely does not run them; see {@link #mightRunDeferredBody}.
   *
   * <p>Facts about local variables in such a body are not recorded. Such a body cannot assign to a
   * local variable of the code being checked: Java permits the body to use a local variable of an
   * enclosing method only if that variable is effectively final, and assigning to a variable makes
   * it not effectively final. Skipping those facts keeps facts about code that might never run,
   * such as aliases between the body's own local variables and those of the code being checked, out
   * of the analysis. The scanner does record which local variables of the code being checked a
   * named local class captures, because creating an object of the class might store them into the
   * object; see {@link #localClassCaptures}. And it records, as {@linkplain #escaped escaping}, the
   * captured local variables that an assignment in such a body mentions, as {@code a} in {@code x
   * -> x.saved = a}: the assignment might store the object that the variable holds into
   * pre-existing state.
   *
   * <p>This scanner also records, in {@link #storedValues}, the values that are stored in fields,
   * formal parameters, and arrays, including those that such a body stores, because the body might
   * run before a call that the store affects. This is conservative: in {@code Runnable r = () ->
   * p.self = this; p.self.bumpOuter();}, the call to {@code bumpOuter()} is treated as if {@code
   * p.self} might be {@code this}, even though the lambda never runs. {@link #storedValues} is the
   * exception to the previous paragraph: it also contains the assignments to the body's own local
   * variables.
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
     * The local variables that are incremented or decremented. They are not in {@link
     * #otherwiseAssigned}, because incrementing a variable does not make it hold an object that
     * existed before the call, nor make its value depend on the state of any object. But its value
     * is not necessarily one that is recorded in {@link #assignedValues}.
     */
    final Set<VariableElement> incrementedLocals = new HashSet<>(2);

    /**
     * An assignment to an expression other than a local variable.
     *
     * @param target the expression that is assigned to, with {@code super} replaced by {@code this}
     *     and reference casts removed from its receivers and arrays, as in {@link
     *     DisallowedSideEffects#locationFromTree}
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
     * this.index += 1}. Each target has {@code super} replaced by {@code this} and reference casts
     * removed from its receivers and arrays, as in {@link DisallowedSideEffects#locationFromTree},
     * but is not yet canonicalized. Like {@link #nonLocalAssignments}, this omits a field of an
     * object of a class that is declared within the code being checked.
     */
    final List<Store> nonLocalUpdates = new ArrayList<>(2);

    /**
     * The sites of the stores in {@link #nonLocalAssignments} and {@link #nonLocalUpdates} that are
     * within a lambda body or class body declared within the code being checked. Such a store runs
     * during the code being checked only if the code runs the body.
     */
    final Set<Tree> deferredStoreSites = new HashSet<>(0);

    /**
     * The methods and constructors that the code being checked calls explicitly, other than in a
     * lambda body or class body declared within it.
     */
    final Set<ExecutableElement> callees = new HashSet<>(2);

    /**
     * True if the code being checked, other than in a lambda body or class body declared within it,
     * might run such a body other than through a method or constructor in {@link #callees} that
     * modifies something: it creates an object of a local or anonymous class, which runs the
     * class's initializers, or it implicitly calls a method, as an enhanced {@code for} loop over
     * an {@code Iterable}, a {@code try}-with-resources statement, and a string concatenation do.
     */
    boolean mightRunDeferredBodyImplicitly = false;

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

    /**
     * The number of lambda bodies and class bodies, declared within the code being checked, that
     * enclose the tree being scanned. If it is positive, facts about local variables are not
     * recorded; see the class Javadoc.
     */
    private int deferredBodyDepth = 0;

    /**
     * The local variables of the code being checked that the outermost lambda body or class body
     * that encloses the tree being scanned mentions, such as {@code a} in {@code x -> x.saved = a}.
     * Each other local variable that such a body mentions, such as {@code x}, is declared within
     * the body. Empty if {@link #deferredBodyDepth} is 0.
     */
    private Set<VariableElement> deferredBodyCaptures = Collections.emptySet();

    /**
     * Maps the variable of each enhanced {@code for} loop to the array or {@code Iterable} that the
     * loop iterates over. Each key is also in {@link #otherwiseAssigned}.
     */
    final Map<VariableElement, ExpressionTree> iteratedExpressions = new HashMap<>(2);

    /**
     * The non-primitive values that are stored other than in a local variable. Each key is a field
     * or formal parameter to which the values are assigned, as in {@code self = v} and {@code x.f =
     * v}, or is a field, formal parameter, or local variable that holds an array to whose elements
     * (or nested elements) the values are assigned, as in {@code a[0] = v} and {@code x.f[0][1] =
     * v}. The receiver of a field is disregarded.
     *
     * <p>Also contains the values that are assigned to each local variable that is declared in the
     * body of a lambda or of a local or anonymous class, because {@link #assignedValues} omits
     * them. A store in the body might store the value of such a variable, as in {@code () -> {
     * Inner i = this; p.self = i; }}.
     */
    final Map<VariableElement, List<ExpressionTree>> storedValues = new HashMap<>(2);

    /**
     * The subset of {@link #storedElementValues} that are assigned to nested elements, as in {@code
     * a[0][1] = v}. Such an assignment changes the contents of an array that is an element of the
     * variable's array, and that another variable might hold.
     */
    final Map<VariableElement, List<ExpressionTree>> storedNestedElementValues = new HashMap<>(2);

    /**
     * The subset of {@link #storedValues} that are assigned to the elements (or nested elements) of
     * an array, as in {@code a[0] = v} and {@code x.f[0][1] = v}. This omits a value that is
     * assigned to the variable itself, as in {@code x.f = v}. Such an assignment changes which
     * array the variable holds, but does not change the contents of any array.
     */
    final Map<VariableElement, List<ExpressionTree>> storedElementValues = new HashMap<>(2);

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
     * = b}. The value is recorded for every local variable that might supply the object that the
     * assignment target is in (see {@link #mentionedLocals(Tree, boolean)}), because the target's
     * location might be reached through any of them. A local variable that is mentioned only in an
     * array index, as {@code i} is in {@code a[i].f}, or in the qualifier of a static field, as
     * {@code b} is in {@code b.staticField.f}, does not supply that object. See {@link
     * #contentAssignedValues}, which records a store into the variable's own object.
     */
    final Map<VariableElement, List<ExpressionTree>> deepContentAssignedValues = new HashMap<>(2);

    /**
     * The local variables whose value might be stored somewhere other than in a local variable or
     * in the contents of the object that a local variable holds (for which see {@link
     * #contentAliasPairs}), as in {@code this.saved = a} or {@code Holder.global[0] = a}. After
     * such a store, code can modify the object that the local variable holds without mentioning the
     * local variable. Every local variable that might supply the stored value (see {@link
     * #mentionedLocals(Tree, boolean)}) is included, as {@code a} is for {@code this.saved = a[0]}.
     * A store into the contents of a formal parameter's object, as in {@code p[0] = a}, is recorded
     * in {@link #storeAliasPairs} instead, because a formal parameter is treated as a local
     * variable; see {@link #localVariable}.
     */
    final Set<VariableElement> escaped = new HashSet<>(2);

    /**
     * The stores into the contents of an object that might have escaped (see {@link #escaped}), as
     * in {@code this.saved[0] = v}. This omits a store whose target is a static field, which
     * changes no object, and a store into {@code this} or an enclosing instance, as in {@code
     * this.f = v}, because an object that the code being checked created is neither of those. This
     * also omits a store in a lambda body or class body; see {@link #storesInDeferredBody}.
     */
    final List<UntrackedStore> untrackedStores = new ArrayList<>(2);

    /**
     * True if a lambda body or class body, declared within the code being checked, stores a value
     * that might be a modifiable object somewhere other than in a local variable, as in {@code x ->
     * x.saved = a}. The scanner records no facts about the body's own local variables, so such a
     * store is treated as one that might put any object into the contents of any object that has
     * escaped (see {@link #escaped}).
     *
     * <p>This is false for a store into a field of the object of a class that is declared within
     * the code being checked, as in {@code this.own = b}; see {@link #ownFieldStoreClasses}.
     */
    boolean storesInDeferredBody = false;

    /**
     * The classes, declared within the code being checked, whose body stores a value that might be
     * a modifiable object into a field of an object of the class, as in {@code this.own = b}. Such
     * a store changes only an object of one of these classes. If such an object escapes, the store
     * might put any object into it, but the store does not change an escaped array whose elements
     * cannot be objects of these classes.
     */
    final Set<TypeElement> ownFieldStoreClasses = new HashSet<>(0);

    /**
     * The local variables that are assigned a new object that might hold a value that the code does
     * not show being stored into it and that cannot be determined: a value that an anonymous or
     * local class captures, or an implicit enclosing instance of an inner class. See {@link
     * #recordInitialContents}.
     */
    final Set<VariableElement> unknownContents = new HashSet<>(2);

    /**
     * Pairs of a local variable that is assigned a new object of a local or anonymous class and the
     * values that the class captures, which the object might hold.
     */
    final List<IPair<VariableElement, CapturedValues>> capturedContents = new ArrayList<>(1);

    /**
     * Maps each {@code new} expression in the code being checked for an object of a local or
     * anonymous class to the values that the class captures. An expression is absent if those
     * values cannot be determined.
     */
    final Map<NewClassTree, CapturedValues> capturedValues = new HashMap<>(1);

    /**
     * Pairs of a local variable that is assigned a new object of an inner member class and the type
     * of the object's implicit enclosing instance, as for {@code Inner i = new Inner();}. The
     * object might hold that instance, which is {@code this} or an enclosing instance such as
     * {@code Outer.this}, just as {@code this.new Inner()} or {@code Outer.this.new Inner()} might.
     * See {@link #implicitEnclosingInstanceType}.
     */
    final List<IPair<VariableElement, TypeMirror>> enclosingInstanceContents = new ArrayList<>(1);

    /**
     * Pairs of local variables such that the object that the second holds might be in the contents
     * of the object that the first holds. That is so after a store such as {@code a[0] = b}, after
     * an initialization such as {@code Node[][] a = {b};} or {@code Holder a = new Holder(b);}, if
     * the first is assigned a new object of a local or anonymous class that captures the second, if
     * the first is assigned a lambda that captures the second, a bound method reference whose
     * receiver mentions the second, or a constructor reference for a class that captures the
     * second, and if the second is read from the contents of the first, as in {@code Node[] b =
     * a[0];} or {@code for (Node[] b : a)}. Thereafter, the contents of the object that {@code b}
     * holds can be changed through {@code a}.
     */
    final List<IPair<VariableElement, VariableElement>> contentAliasPairs = new ArrayList<>(2);

    /**
     * The pairs in {@link #contentAliasPairs} that record a store, as in {@code a[0] = b} or {@code
     * a.f.g = b}. If the first local variable might hold an object that existed before the call,
     * then the store puts the second one's object into pre-existing state.
     */
    final List<IPair<VariableElement, VariableElement>> storeAliasPairs = new ArrayList<>(2);

    /**
     * The pairs in {@link #storeAliasPairs} that record a store into an object that is reached from
     * the first local variable's object, rather than into that object itself, as in {@code a[0][1]
     * = b} or {@code a[0].f = b}. Even if the first local variable is fresh, the object that
     * receives the store might have existed before the call, as {@code this.holder} does after
     * {@code Holder[] a = {this.holder};}.
     */
    final List<IPair<VariableElement, VariableElement>> deepStoreAliasPairs = new ArrayList<>(1);

    /**
     * The pairs in {@link #contentAliasPairs} that record a store or an initialization of a value
     * that is not a {@linkplain DisallowedSideEffects#isCopyOnly copy of a local variable's value},
     * as in {@code Holder[] box = {new Holder(a)};} or {@code box[0] = new Holder(a);}. The object
     * that the second local variable holds might then be reached from an object in the contents of
     * the first one's object that no local variable holds, such as the new {@code Holder}, rather
     * than be in those contents itself. So a value that is read from those contents, as in {@code
     * Holder h = box[0];}, might contain the second one's object, whatever its type; see {@link
     * DisallowedSideEffects#computePointsTo}.
     */
    final List<IPair<VariableElement, VariableElement>> indirectStorePairs = new ArrayList<>(1);

    /**
     * The pairs in {@link #contentAliasPairs} that record a read: the second local variable is
     * assigned a value that is read from the contents of the object that the first holds, as in
     * {@code Node[] b = a[0];} or {@code for (Node[] b : a)}, or the second is a pattern binding
     * whose tested expression is such a read, as in {@code a[0] instanceof Node[] b}. The second
     * might therefore hold any object that is in those contents.
     */
    final List<IPair<VariableElement, VariableElement>> projectionPairs = new ArrayList<>(2);

    /**
     * Pairs of local variables such that the first might hold an object that the second holds or
     * reaches, by way of a value that the analysis does not model precisely. That is so if the
     * first is assigned a value such as a method call that mentions the second, as in {@code Node[]
     * view = identity(a);} (see {@link #addOpaqueSources}); if the first is a pattern binding and
     * the second is mentioned in the tested expression, as in {@code x instanceof Node[] row},
     * unless the tested expression reads from the contents of local variables' objects (see {@link
     * #projectionPairs}); if the first is the variable of an enhanced {@code for} loop over an
     * array initializer that mentions the second, as in {@code for (Node[] row : new Node[][] {a})}
     * (see {@link #recordElementSources}); if the first is a {@code catch} parameter and the second
     * is mentioned in the operand of a {@code throw} statement (see {@link #visitThrow}); and if
     * the first is assigned the value of an assignment expression that assigns a new object to the
     * second, as in {@code Node[] view = (a = new Node[1]);} (see {@link #addOpaqueSources}).
     * {@link DisallowedSideEffects#localsWithNonFreshContents} treats them like a local variable
     * that is assigned another's value.
     */
    final List<IPair<VariableElement, VariableElement>> opaqueAliasPairs = new ArrayList<>(2);

    /**
     * The expressions that the enclosing {@code instanceof} expressions and {@code switch}
     * statements and expressions test against patterns, innermost first. A pattern binding holds
     * the value of the innermost one, or a component of it.
     */
    private final ArrayDeque<ExpressionTree> patternTargets = new ArrayDeque<>(1);

    /**
     * For each {@code try} statement whose resources or block is being scanned, innermost first,
     * the parameters of its {@code catch} clauses, in order; see {@link #visitThrow}. This omits
     * each {@code try} statement that encloses a {@code try} statement whose {@code finally} block
     * {@linkplain #cannotCompleteNormally cannot complete normally}, while that inner statement's
     * resources, block, or {@code catch} clauses are being scanned: no value thrown there reaches
     * the outer statement's {@code catch} clauses. Nor does a lambda body or class body that is
     * being scanned inherit the {@code try} statements that enclose its declaration: it does not
     * run there.
     */
    private final ArrayDeque<List<VariableElement>> enclosingCatchParameters = new ArrayDeque<>(1);

    /**
     * For each lambda body or class body that is being scanned, innermost first, the contents that
     * {@link #enclosingCatchParameters} had when the scanner entered it.
     */
    private final ArrayDeque<List<List<VariableElement>>> savedCatchParameters =
        new ArrayDeque<>(1);

    /**
     * For each constructor of a class that is declared in the code being checked -- a local or
     * anonymous class, or a member class of one -- the values that might leave the constructor as
     * exceptions. This includes the values that are thrown by the initializers that the constructor
     * runs and by the constructors that it invokes. Creating an object runs a constructor, so a
     * {@code catch} clause that encloses the creation might catch them; see {@link #visitNewClass}.
     */
    private final Map<ExecutableElement, List<ThrownAlternative>> creationThrows = new HashMap<>(1);

    /**
     * For each class that is declared in the code being checked, the values that its instance
     * initializers and instance field initializers might throw. The keys are the classes whose
     * constructors are in {@link #creationThrows}.
     */
    private final Map<TypeElement, List<ThrownAlternative>> initializerThrows = new HashMap<>(1);

    /**
     * The local variables that each named local class that is declared in the code being checked
     * captures: those that its body mentions, other than those declared within it, and those that
     * its superclass captures if that is also such a class. Creating an object of the class might
     * store them into the object.
     */
    private final Map<TypeElement, Set<VariableElement>> localClassCaptures = new HashMap<>(1);

    /**
     * For each named local class that is declared in the code being checked, how its objects use an
     * enclosing instance.
     */
    private final Map<TypeElement, EnclosingInstanceUse> localClassEnclosingInstanceUses =
        new HashMap<>(1);

    /** The type of {@code this} in the code being checked: the class that contains it. */
    private final TypeMirror thisType;

    /** The type factory, used to find the declarations of constructors. */
    private final AnnotatedTypeFactory atypeFactory;

    /** The type utilities. */
    private final Types types;

    /**
     * Creates a LocalAssignmentScanner.
     *
     * @param thisType the type of {@code this} in the code being checked: the class that contains
     *     it
     * @param atypeFactory the type factory, used to find the declarations of constructors
     */
    LocalAssignmentScanner(TypeMirror thisType, AnnotatedTypeFactory atypeFactory) {
      this.thisType = thisType;
      this.atypeFactory = atypeFactory;
      this.types = atypeFactory.getProcessingEnv().getTypeUtils();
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
      return classCaptures(TreeUtils.elementFromUse(newClass).getEnclosingElement());
    }

    /**
     * Returns the local variables that an object of the given class might retain because a named
     * local class captures them: the captures, in {@link #localClassCaptures}, of the class itself,
     * of its superclasses, and of the classes that enclose any of them. For example, a member class
     * of a local class might extend another local class, as {@code Child} does in {@code class
     * Wrapper { class Child extends CapturingBase {} }}; then an object of {@code Child} retains
     * what {@code CapturingBase} captures.
     *
     * @param classElt a class
     * @return the local variables that an object of {@code classElt} might retain
     */
    private Set<VariableElement> classCaptures(Element classElt) {
      Set<VariableElement> result = null;
      for (TypeElement c : superclassesAndEnclosingClasses(classElt)) {
        Set<VariableElement> captured = localClassCaptures.get(c);
        if (captured != null) {
          if (result == null) {
            result = new HashSet<>(captured);
          } else {
            result.addAll(captured);
          }
        }
      }
      return result == null ? Collections.emptySet() : result;
    }

    /**
     * Returns the given class, its superclasses, and the classes that lexically enclose any of
     * them. The search does not proceed from a static class to the classes that enclose it: an
     * object of a static class has no enclosing instance, so it does not retain what those classes
     * capture.
     *
     * @param classElt a class
     * @return the given class, its superclasses, and the classes that enclose any of them, except
     *     those that enclose only static classes
     */
    private static Set<TypeElement> superclassesAndEnclosingClasses(Element classElt) {
      Set<TypeElement> result = new HashSet<>(4);
      ArrayDeque<Element> worklist = new ArrayDeque<>(4);
      worklist.push(classElt);
      while (!worklist.isEmpty()) {
        if (!(worklist.pop() instanceof TypeElement c) || !result.add(c)) {
          continue;
        }
        TypeMirror superclass = c.getSuperclass();
        if (superclass.getKind() == TypeKind.DECLARED) {
          worklist.push(((DeclaredType) superclass).asElement());
        }
        Element enclosing = ElementUtils.isStatic(c) ? null : c.getEnclosingElement();
        if (enclosing != null) {
          worklist.push(enclosing);
        }
      }
      return result;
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
      Set<VariableElement> result = bodyCaptures(classTree);
      TypeElement classElt = TreeUtils.elementFromDeclaration(classTree);
      if (classElt != null) {
        result.addAll(superclassCaptures(classElt));
      }
      return result;
    }

    /**
     * Returns the local variables that the given lambda body or class body mentions, other than
     * those declared within it, such as {@code a} but not {@code x} for {@code x -> x.saved = a}.
     *
     * @param body a lambda expression or a class declaration
     * @return the local variables that {@code body} mentions but does not declare
     */
    private Set<VariableElement> bodyCaptures(Tree body) {
      Set<VariableElement> result = mentionedLocals(body, false);
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitVariable(VariableTree node, Void aVoid) {
          VariableElement declared = TreeUtils.elementFromDeclaration(node);
          if (declared != null) {
            result.remove(declared);
          }
          return super.visitVariable(node, aVoid);
        }
      }.scan(body, null);
      return result;
    }

    /**
     * Returns the local variables that an object of the superclass of the given class might retain,
     * in the sense of {@link #classCaptures}. The superclass's constructor runs when an object of
     * the given class is created.
     *
     * @param classElt a class
     * @return the local variables that an object of the superclass of {@code classElt} might retain
     */
    private Set<VariableElement> superclassCaptures(TypeElement classElt) {
      TypeMirror superclass = classElt.getSuperclass();
      if (superclass.getKind() != TypeKind.DECLARED) {
        return Collections.emptySet();
      }
      return classCaptures(((DeclaredType) superclass).asElement());
    }

    /**
     * Returns the values that the given {@code new} expression passes to the constructor, that the
     * call site writes, and that the constructor might store into the new object: the enclosing
     * instance, if written, as in {@code outer.new Inner()}, and the arguments. Returns an empty
     * list if the constructor {@linkplain #copiesArguments copies the contents of its arguments}.
     *
     * @param newClass a {@code new} expression for an object
     * @return the enclosing instance (if written) and the arguments of {@code newClass}, or an
     *     empty list if the constructor only copies their contents
     */
    static List<ExpressionTree> constructorOperands(NewClassTree newClass) {
      if (copiesArguments(newClass)) {
        return Collections.emptyList();
      }
      List<ExpressionTree> result = new ArrayList<>(newClass.getArguments().size() + 1);
      ExpressionTree enclosing = newClass.getEnclosingExpression();
      if (enclosing != null) {
        result.add(enclosing);
      }
      result.addAll(newClass.getArguments());
      return result;
    }

    /**
     * Returns true if the given {@code new} expression creates a JDK collection or map, as in
     * {@code new ArrayList<>(c)}. Its constructor copies the contents of a collection, map, or
     * array that is passed to it, rather than storing the argument itself. (A constructor might
     * store a comparator, but no method of the new object modifies a comparator.)
     *
     * <p>The new object might hold pre-existing objects: the elements of {@code c}. They are
     * treated like the argument of {@code list.add(p)}, which also does not make the checking treat
     * a modification of {@code list} as a modification of {@code p}.
     *
     * @param newClass a {@code new} expression for an object
     * @return true if {@code newClass} creates a JDK collection or map
     */
    private static boolean copiesArguments(NewClassTree newClass) {
      if (newClass.getClassBody() != null) {
        return false;
      }
      TypeElement classElt = (TypeElement) TreeUtils.elementFromUse(newClass).getEnclosingElement();
      String packageName = ElementUtils.enclosingPackage(classElt).getQualifiedName().toString();
      if (!packageName.equals("java.util") && !packageName.equals("java.util.concurrent")) {
        return false;
      }
      return isCollectionOrMap(classElt);
    }

    /**
     * Returns true if the given class or interface is {@code java.util.Collection} or {@code
     * java.util.Map}, or a subtype of one of them.
     *
     * @param typeElt a class or interface
     * @return true if {@code typeElt} is a collection or map type
     */
    private static boolean isCollectionOrMap(TypeElement typeElt) {
      if (typeElt.getQualifiedName().contentEquals("java.util.Collection")
          || typeElt.getQualifiedName().contentEquals("java.util.Map")) {
        return true;
      }
      List<TypeMirror> supertypes = new ArrayList<>(typeElt.getInterfaces());
      supertypes.add(typeElt.getSuperclass());
      for (TypeMirror supertype : supertypes) {
        if (supertype instanceof DeclaredType declaredSupertype
            && isCollectionOrMap((TypeElement) declaredSupertype.asElement())) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if the object that the given {@code new} expression creates might hold a
     * variable that an anonymous or local class captures: the class, one of its superclasses, or a
     * class that encloses any of them is an anonymous or local class. The call site does not write
     * such a value as an operand.
     *
     * @param newClass a {@code new} expression for an object
     * @return true if the new object might hold a captured variable
     */
    static boolean mightRetainCapturedValues(NewClassTree newClass) {
      if (newClass.getClassBody() != null) {
        // An anonymous class.
        return true;
      }
      Element classElt = TreeUtils.elementFromUse(newClass).getEnclosingElement();
      for (TypeElement c : superclassesAndEnclosingClasses(classElt)) {
        NestingKind nestingKind = c.getNestingKind();
        if (nestingKind == NestingKind.ANONYMOUS || nestingKind == NestingKind.LOCAL) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns the values that the class of the object that the given {@code new} expression creates
     * captures, or null if they cannot be determined. They can be determined if the class is an
     * anonymous class, or if every local class among it, its superclasses, and the classes that
     * enclose any of them is declared in the code being checked, as for a member class of such a
     * local class; see {@link #classEnclosingInstanceUse}.
     *
     * @param newClass a {@code new} expression for which {@link #mightRetainCapturedValues} is true
     * @return the values that the new object's class captures, or null if they are unknown
     */
    private @Nullable CapturedValues capturedValues(NewClassTree newClass) {
      ClassTree body = newClass.getClassBody();
      EnclosingInstanceUse use =
          body != null
              ? enclosingInstanceUse(body)
              : classEnclosingInstanceUse(
                  (TypeElement) TreeUtils.elementFromUse(newClass).getEnclosingElement());
      if (use == EnclosingInstanceUse.UNKNOWN) {
        return null;
      }
      return new CapturedValues(capturedLocals(newClass), use == EnclosingInstanceUse.USED);
    }

    /**
     * Returns how an object of the given named class uses the instances that enclose the code being
     * checked. For a local class, that is recorded in {@link #localClassEnclosingInstanceUses}, and
     * covers the class's superclasses. A member class of a local class, as {@code Child} is in
     * {@code class Wrapper { class Child {} }}, has no entry of its own, but the scan of the local
     * class that encloses it covers its body and its superclass. So the result is the greatest use
     * among the local classes that are the class itself, its superclasses, or classes that enclose
     * any of them. (The enclosing instance of a member class, such as {@code w} in {@code w.new
     * Child()}, is an operand of the {@code new} expression; see {@link #constructorOperands}.)
     *
     * <p>The result is {@link EnclosingInstanceUse#UNKNOWN} if one of those classes is an anonymous
     * class, or a local class that is not declared in the code being checked.
     *
     * @param classElt a named class
     * @return how an object of the class uses an enclosing instance
     */
    private EnclosingInstanceUse classEnclosingInstanceUse(TypeElement classElt) {
      EnclosingInstanceUse result = EnclosingInstanceUse.NONE;
      for (TypeElement c : superclassesAndEnclosingClasses(classElt)) {
        EnclosingInstanceUse use;
        switch (c.getNestingKind()) {
          case ANONYMOUS -> use = EnclosingInstanceUse.UNKNOWN;
          case LOCAL ->
              use = localClassEnclosingInstanceUses.getOrDefault(c, EnclosingInstanceUse.UNKNOWN);
          default -> use = EnclosingInstanceUse.NONE;
        }
        if (use.compareTo(result) > 0) {
          result = use;
        }
      }
      return result;
    }

    /**
     * Returns how an object of the given local or anonymous class uses the instances that enclose
     * the class: {@code this} in the code being checked, and its enclosing instances. The object
     * uses one if the class's body mentions it, explicitly or as the implicit receiver of a field,
     * method, or {@code new} expression, or if a superclass has an enclosing instance. The result
     * is {@link EnclosingInstanceUse#UNKNOWN} if the class, or a superclass, might contain a
     * qualified superclass constructor invocation, such as {@code owner.super()}, whose qualifier
     * is not known to be an instance that encloses the class.
     *
     * @param classTree the declaration of a local class, or an anonymous class body
     * @return how an object of the class uses an enclosing instance
     */
    private EnclosingInstanceUse enclosingInstanceUse(ClassTree classTree) {
      EnclosingInstanceUseScanner scanner = new EnclosingInstanceUseScanner();
      scanner.scan(classTree, null);
      return scanner.use;
    }

    /** Computes the result of {@link #enclosingInstanceUse}. */
    private class EnclosingInstanceUseScanner extends TreeScanner<Void, Void> {

      /** The result, for the code that has been scanned. */
      EnclosingInstanceUse use = EnclosingInstanceUse.NONE;

      /**
       * The classes whose bodies are being scanned, innermost first. The last one is the class to
       * which the result applies.
       */
      private final ArrayDeque<TypeElement> classes = new ArrayDeque<>(2);

      /** Creates an EnclosingInstanceUseScanner. */
      EnclosingInstanceUseScanner() {}

      /**
       * Incorporates a use into the result.
       *
       * @param newUse how the code uses an enclosing instance
       */
      private void add(EnclosingInstanceUse newUse) {
        if (newUse.compareTo(use) > 0) {
          use = newUse;
        }
      }

      /**
       * Incorporates a use of a non-static member without a qualifier.
       *
       * @param member a field, method, or member class
       */
      private void addUnqualifiedMember(Element member) {
        for (TypeElement c : classes) {
          if (isMemberOf(member, c)) {
            // The receiver is an object of a class that is being scanned.
            return;
          }
        }
        add(EnclosingInstanceUse.USED);
      }

      /**
       * Incorporates the enclosing instance of an object of the given class, or of an object of a
       * subclass, when the source code does not write that enclosing instance.
       *
       * @param classElt a class that is instantiated or extended
       */
      private void addClass(TypeElement classElt) {
        for (TypeElement c = classElt; c != null; ) {
          if (classes.contains(c)) {
            // The scan covers the body and the superclasses of `c`.
            return;
          }
          switch (c.getNestingKind()) {
            case LOCAL -> {
              // The recorded use covers the superclasses of `c`.
              add(localClassEnclosingInstanceUses.getOrDefault(c, EnclosingInstanceUse.UNKNOWN));
              return;
            }
            case ANONYMOUS -> {
              add(EnclosingInstanceUse.UNKNOWN);
              return;
            }
            case MEMBER -> {
              if (!ElementUtils.isStatic(c)) {
                addUnqualifiedMember(c);
              }
              // An object of a static class retains nothing that the enclosing classes capture.
              for (Element e = ElementUtils.isStatic(c) ? null : c.getEnclosingElement();
                  e != null;
                  e = ElementUtils.isStatic(e) ? null : e.getEnclosingElement()) {
                if (e instanceof TypeElement enclosing
                    && enclosing.getNestingKind() != NestingKind.MEMBER
                    && enclosing.getNestingKind() != NestingKind.TOP_LEVEL
                    && !classes.contains(enclosing)) {
                  // `c` is a member of a local or anonymous class, which might capture values.
                  add(EnclosingInstanceUse.UNKNOWN);
                  return;
                }
              }
            }
            case TOP_LEVEL -> {}
          }
          TypeElement superclass = TypesUtils.getTypeElement(c.getSuperclass());
          if (superclass != null
              && superclass.getNestingKind() == NestingKind.MEMBER
              && !ElementUtils.isStatic(superclass)
              && !passesLexicallyEnclosingInstance(c, superclass)) {
            // The enclosing instance of the superclass part need not be one that encloses the code
            // being checked.
            add(EnclosingInstanceUse.UNKNOWN);
            return;
          }
          c = superclass;
        }
      }

      /**
       * Returns true if every constructor of the given class is known to give the superclass part
       * of the new object an enclosing instance that lexically encloses the class. This is false if
       * a constructor contains a call such as {@code owner.super()}, or if the source code of the
       * class is not available. The scan does not cover {@code c}, so {@link
       * #visitMethodInvocation} does not find such a call.
       *
       * @param c a class
       * @param superclass the direct superclass of {@code c}, which is an inner member class
       * @return true if the enclosing instance of {@code superclass}'s part of an object of class
       *     {@code c} is known to lexically enclose {@code c}
       */
      private boolean passesLexicallyEnclosingInstance(TypeElement c, TypeElement superclass) {
        TypeElement enclosingClass = unqualifiedSuperEnclosingClass(superclass, c);
        return enclosingClass != null
            && atypeFactory.declarationFromElement(c) instanceof ClassTree classTree
            && everyConstructorPasses(classTree, c, superclass, enclosingClass);
      }

      @Override
      public Void visitClass(ClassTree node, Void aVoid) {
        TypeElement classElt = TreeUtils.elementFromDeclaration(node);
        if (classElt == null) {
          add(EnclosingInstanceUse.UNKNOWN);
          return null;
        }
        TypeElement superclass = TypesUtils.getTypeElement(classElt.getSuperclass());
        if (superclass != null) {
          addClass(superclass);
        }
        classes.push(classElt);
        try {
          return super.visitClass(node, aVoid);
        } finally {
          classes.pop();
        }
      }

      @Override
      public Void visitAnnotation(AnnotationTree node, Void aVoid) {
        // An annotation is not code that runs.
        return null;
      }

      @Override
      public Void visitIdentifier(IdentifierTree node, Void aVoid) {
        // An unqualified `this` or `super` denotes an object of the innermost class.
        if (!node.getName().contentEquals("this") && !node.getName().contentEquals("super")) {
          Element element = TreeUtils.elementFromUse(node);
          if (element != null
              && (element.getKind() == ElementKind.FIELD || element.getKind() == ElementKind.METHOD)
              && !ElementUtils.isStatic(element)) {
            addUnqualifiedMember(element);
          }
        }
        return super.visitIdentifier(node, aVoid);
      }

      @Override
      public Void visitMemberSelect(MemberSelectTree node, Void aVoid) {
        if (node.getIdentifier().contentEquals("this")
            || node.getIdentifier().contentEquals("super")) {
          TypeElement qualifier = TypesUtils.getTypeElement(TreeUtils.typeOf(node.getExpression()));
          if (qualifier != null
              && qualifier.getKind().isInterface()
              && node.getIdentifier().contentEquals("super")) {
            // In `Iface.super.m()`, the qualifier is a direct superinterface of the innermost
            // class (JLS 15.12.1), and the receiver is that class's own instance, not an enclosing
            // instance.
            return null;
          }
          if (qualifier == null || !classes.contains(qualifier)) {
            add(EnclosingInstanceUse.USED);
          }
          return null;
        }
        return super.visitMemberSelect(node, aVoid);
      }

      @Override
      public Void visitNewClass(NewClassTree node, Void aVoid) {
        if (node.getClassBody() == null && node.getEnclosingExpression() == null) {
          addClass((TypeElement) TreeUtils.elementFromUse(node).getEnclosingElement());
        }
        // `visitClass` handles the superclass of an anonymous class.
        return super.visitNewClass(node, aVoid);
      }

      @Override
      public Void visitMethodInvocation(MethodInvocationTree node, Void aVoid) {
        if (TreeUtils.isSuperConstructorCall(node)
            && TreeUtils.withoutParens(node.getMethodSelect()) instanceof MemberSelectTree) {
          // In a qualified superclass constructor invocation, such as `owner.super()`, the
          // qualifier gives the superclass part of the object an enclosing instance, which need
          // not be one that encloses the code being checked.
          add(EnclosingInstanceUse.UNKNOWN);
        }
        return super.visitMethodInvocation(node, aVoid);
      }

      @Override
      public Void visitMemberReference(MemberReferenceTree node, Void aVoid) {
        if (node.getMode() == MemberReferenceTree.ReferenceMode.NEW) {
          TypeElement created =
              TypesUtils.getTypeElement(TreeUtils.typeOf(node.getQualifierExpression()));
          if (created != null) {
            addClass(created);
          }
        }
        return super.visitMemberReference(node, aVoid);
      }
    }

    /**
     * Returns true if the given {@code new} expression passes the constructor an enclosing instance
     * that the call site does not write, as {@code new Inner()} does for an inner member class
     * {@code Inner}. See {@link #implicitEnclosingInstanceType}.
     *
     * @param newClass a {@code new} expression for an object
     * @return true if {@code newClass} passes an implicit enclosing instance
     */
    static boolean hasImplicitEnclosingInstance(NewClassTree newClass) {
      if (newClass.getEnclosingExpression() != null || newClass.getClassBody() != null) {
        return false;
      }
      Element classElt = TreeUtils.elementFromUse(newClass).getEnclosingElement();
      return ((TypeElement) classElt).getNestingKind() == NestingKind.MEMBER
          && !ElementUtils.isStatic(classElt);
    }

    /**
     * Returns the type of the implicit enclosing instance that the given {@code new} expression
     * passes (see {@link #hasImplicitEnclosingInstance}), or null if it cannot be determined. The
     * enclosing instance is that of the innermost lexically enclosing class of which the class
     * being instantiated is a member, whether declared there or inherited (JLS 15.9.2). The result
     * is {@code thisType} if that class is the class of {@code this}, and otherwise the type of the
     * enclosing class, as for {@code Outer.this}.
     *
     * @param newClass a {@code new} expression for an object of an inner member class, which
     *     appears in code whose {@code this} has type {@code thisType}
     * @param thisType the type of {@code this} in the code that contains {@code newClass}
     * @return the type of the implicit enclosing instance, or null if it cannot be determined
     */
    static @Nullable TypeMirror implicitEnclosingInstanceType(
        NewClassTree newClass, TypeMirror thisType) {
      Element classElt = TreeUtils.elementFromUse(newClass).getEnclosingElement();
      return implicitReceiverType(classElt, thisType);
    }

    /**
     * Returns the type of the implicit receiver of the given non-static member when it is used
     * without a qualifier, or null if it cannot be determined. The receiver is the innermost
     * lexically enclosing instance of whose class the member is a member, whether declared there or
     * inherited (JLS 15.9.2, 15.12.1). The result is {@code thisType} if that class is the class of
     * {@code this}, and otherwise the type of the enclosing class, as for {@code Outer.this}.
     *
     * <p>For example, if a non-static class {@code Inner} is nested in {@code Outer} and extends
     * it, then the receiver of an unqualified call {@code bump()} to a method that {@code Inner}
     * inherits from {@code Outer} is {@code this}, not {@code Outer.this}.
     *
     * @param member a non-static field, method, or member class
     * @param thisType the type of {@code this} in the code that uses {@code member}
     * @return the type of the implicit receiver, or null if it cannot be determined
     */
    static @Nullable TypeMirror implicitReceiverType(Element member, TypeMirror thisType) {
      if (!(member.getEnclosingElement() instanceof TypeElement)) {
        return null;
      }
      TypeElement thisClass = TypesUtils.getTypeElement(thisType);
      for (TypeElement c = thisClass; c != null; c = immediatelyEnclosingInstanceClass(c)) {
        if (isMemberOf(member, c)) {
          return Objects.equals(c, thisClass) ? thisType : c.asType();
        }
      }
      return null;
    }

    /**
     * Returns the class of the immediately enclosing instance of an instance of the given class, or
     * null if it has none. That is the innermost class that lexically encloses {@code c}, if no
     * declaration between them, including {@code c} itself, is static.
     *
     * <p>For a local or anonymous class, the lookup passes through the method, constructor, or
     * initializer that declares it. For example, if {@code Local} is declared in an instance method
     * of {@code Outer}, the result for {@code Local} is {@code Outer}; if the method is static, the
     * result is null.
     *
     * @param c a class or interface
     * @return the class of the immediately enclosing instance of an instance of {@code c}, or null
     */
    static @Nullable TypeElement immediatelyEnclosingInstanceClass(TypeElement c) {
      for (Element e = c; !ElementUtils.isStatic(e); ) {
        e = e.getEnclosingElement();
        if (e == null || e.getKind() == ElementKind.PACKAGE) {
          return null;
        }
        if (e instanceof TypeElement enclosingClass) {
          return enclosingClass;
        }
      }
      return null;
    }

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
      if (deferredBodyDepth == 0) {
        callees.add(TreeUtils.elementFromUse(node));
      }
      return super.visitMethodInvocation(node, aVoid);
    }

    @Override
    public Void visitBinary(BinaryTree node, Void aVoid) {
      if (TreeUtils.isStringConcatenation(node)) {
        recordStringConversion(node.getLeftOperand());
        recordStringConversion(node.getRightOperand());
      }
      return super.visitBinary(node, aVoid);
    }

    /**
     * Records that a string concatenation converts the given operand to a string, which might call
     * its {@code toString} method; see {@link #mightRunDeferredBodyImplicitly}.
     *
     * @param operand an operand of a string concatenation
     */
    private void recordStringConversion(ExpressionTree operand) {
      if (deferredBodyDepth == 0 && !TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(operand))) {
        mightRunDeferredBodyImplicitly = true;
      }
    }

    @Override
    public Void visitNewClass(NewClassTree node, Void aVoid) {
      if (deferredBodyDepth == 0) {
        ExecutableElement constructor = TreeUtils.elementFromUse(node);
        TypeElement constructedClass = ElementUtils.enclosingTypeElement(constructor);
        if (node.getClassBody() != null
            || constructedClass == null
            || constructedClass.getNestingKind() == NestingKind.LOCAL
            || constructedClass.getNestingKind() == NestingKind.ANONYMOUS) {
          mightRunDeferredBodyImplicitly = true;
        }
        callees.add(constructor);
      }
      if (mightRetainCapturedValues(node)) {
        CapturedValues captured = capturedValues(node);
        if (captured != null) {
          capturedValues.put(node, captured);
        }
      }
      TypeElement classElt = TypesUtils.getTypeElement(TreeUtils.typeOf(node));
      if (node.getClassBody() != null
          || node.getEnclosingExpression() != null
          || classElt == null
          || (classElt.getNestingKind() != NestingKind.TOP_LEVEL
              && !ElementUtils.isStatic(classElt))) {
        // The new object might have an enclosing instance, which is `this` or is reached from it.
        thisMightEscape = true;
      }
      super.visitNewClass(node, aVoid);
      // The constructor of a local or anonymous class runs here, not where the class is declared,
      // so a `catch` clause that encloses this expression might catch a value that it throws.  An
      // anonymous class body is scanned by `super.visitNewClass`, which records its values.
      for (ThrownAlternative alternative : thrownByCreation(node)) {
        linkThrownValue(alternative);
      }
      return null;
    }

    /**
     * Returns the values that the given {@code new} expression might throw from the body of a local
     * or anonymous class, or of a member class of one; see {@link #creationThrows}. If the invoked
     * constructor throws one of its formal parameters, then the result contains the corresponding
     * argument of the {@code new} expression.
     *
     * @param node a {@code new} expression
     * @return the values that {@code node} might throw from the body of a class that is declared in
     *     the code being checked
     */
    private List<ThrownAlternative> thrownByCreation(NewClassTree node) {
      ClassTree body = node.getClassBody();
      TypeElement createdClass =
          body == null
              ? TypesUtils.getTypeElement(TreeUtils.typeOf(node))
              : TreeUtils.elementFromDeclaration(body);
      if (createdClass == null) {
        return Collections.emptyList();
      }
      ExecutableElement constructor = TreeUtils.elementFromUse(node);
      if (createdClass.equals(constructor.getEnclosingElement())
          && creationThrows.containsKey(constructor)) {
        return thrownByConstructor(constructor, node.getArguments());
      }
      return thrownByAnyConstructor(createdClass, node.getArguments());
    }

    /**
     * Returns the values that the given constructor might throw when it is passed the given
     * arguments, according to {@link #creationThrows}. The result is empty if the constructor's
     * class is not declared in the code being checked.
     *
     * @param constructor a constructor
     * @param arguments the arguments
     * @return the values that the constructor might throw
     */
    private List<ThrownAlternative> thrownByConstructor(
        ExecutableElement constructor, List<? extends ExpressionTree> arguments) {
      List<ThrownAlternative> thrown = creationThrows.get(constructor);
      if (thrown == null) {
        return Collections.emptyList();
      }
      List<ThrownAlternative> result = new ArrayList<>(thrown.size());
      for (ThrownAlternative alternative : thrown) {
        VariableElement parameter = thrownParameter(alternative);
        if (parameter == null) {
          addAlternative(result, alternative);
          continue;
        }
        if (!ElementUtils.isEffectivelyFinal(parameter)) {
          // The constructor might throw a value that it assigned to the formal parameter.
          addAlternative(result, alternative);
        }
        int index = constructor.getParameters().indexOf(parameter);
        // If the numbers differ, then the correspondence between the formal parameters and the
        // arguments is not known.
        boolean isKnown = index != -1 && constructor.getParameters().size() == arguments.size();
        for (int i = 0; i < arguments.size(); i++) {
          if (!isKnown || index == i) {
            addArgument(result, alternative, arguments.get(i));
          }
        }
      }
      return result;
    }

    /**
     * Returns the values that creating an object of the given class might throw, if it is not known
     * which constructor runs. Each formal parameter that is thrown might be any argument of a
     * compatible type.
     *
     * @param createdClass a class
     * @param arguments the arguments of the constructor invocation
     * @return the values that some constructor of the class might throw
     */
    private List<ThrownAlternative> thrownByAnyConstructor(
        TypeElement createdClass, List<? extends ExpressionTree> arguments) {
      List<ThrownAlternative> result = new ArrayList<>(0);
      for (TypeElement c = createdClass; c != null; c = ElementUtils.getSuperClass(c)) {
        List<ThrownAlternative> thrownByInitializers = initializerThrows.get(c);
        if (thrownByInitializers == null) {
          // The class is not declared in the code being checked, so neither is its superclass.
          break;
        }
        addAlternatives(result, thrownByInitializers);
        boolean hasConstructor = false;
        for (ExecutableElement constructor :
            ElementFilter.constructorsIn(c.getEnclosedElements())) {
          List<ThrownAlternative> thrown = creationThrows.get(constructor);
          if (thrown == null) {
            continue;
          }
          hasConstructor = true;
          for (ThrownAlternative alternative : thrown) {
            addAlternative(result, alternative);
            if (thrownParameter(alternative) != null) {
              for (ExpressionTree argument : arguments) {
                addArgument(result, alternative, argument);
              }
            }
          }
        }
        if (hasConstructor) {
          // The constructors' values include those of the superclass's constructors.
          break;
        }
      }
      return result;
    }

    /**
     * Returns the constructor's formal parameter that the given value is, or null if it is not one.
     *
     * @param alternative a value that a constructor might throw
     * @return the constructor's formal parameter that {@code alternative} is, or null
     */
    private @Nullable VariableElement thrownParameter(ThrownAlternative alternative) {
      if (alternative.value() instanceof IdentifierTree identifier
          && TreeUtils.elementFromUse(identifier) instanceof VariableElement parameter
          && parameter.getKind() == ElementKind.PARAMETER
          && parameter.getEnclosingElement() instanceof ExecutableElement constructor
          && creationThrows.containsKey(constructor)) {
        return parameter;
      }
      return null;
    }

    /**
     * Adds to {@code result} each value that the given argument might evaluate to and that the
     * given formal parameter might hold when it is thrown.
     *
     * @param result the list to which to add
     * @param parameter a formal parameter that a constructor throws
     * @param argument an argument that is passed to the constructor
     */
    private void addArgument(
        List<ThrownAlternative> result, ThrownAlternative parameter, ExpressionTree argument) {
      for (ThrownAlternative alternative : thrownAlternatives(argument)) {
        ThrownAlternative narrowed = narrow(alternative, parameter.type());
        if (narrowed != null) {
          addAlternative(result, narrowed);
        }
      }
    }

    /**
     * Adds the given values to {@code result}, omitting those that it already contains; see {@link
     * #addAlternative}.
     *
     * @param result the list to which to add
     * @param alternatives the values to add
     */
    private void addAlternatives(
        List<ThrownAlternative> result, List<ThrownAlternative> alternatives) {
      for (ThrownAlternative alternative : alternatives) {
        addAlternative(result, alternative);
      }
    }

    /**
     * Adds the given value to {@code result}, unless {@code result} already contains the same value
     * with the same type. This prevents a list from growing exponentially along a chain of
     * constructors, each of which creates several objects of the previous class.
     *
     * @param result the list to which to add
     * @param alternative the value to add
     */
    @SuppressWarnings("interning:not.interned") // tests for the same occurrence of an expression
    private void addAlternative(List<ThrownAlternative> result, ThrownAlternative alternative) {
      ExpressionTree value = alternative.value();
      for (ThrownAlternative existing : result) {
        boolean sameValue =
            existing.value() == value
                || (existing.value() instanceof IdentifierTree existingIdentifier
                    && value instanceof IdentifierTree identifier
                    && TreeUtils.elementFromUse(existingIdentifier)
                        .equals(TreeUtils.elementFromUse(identifier)));
        if (sameValue && types.isSameType(existing.type(), alternative.type())) {
          return;
        }
      }
      result.add(alternative);
    }

    /**
     * Records, in {@link #creationThrows} and {@link #initializerThrows}, the values that creating
     * an object of the given class might throw, and likewise for each class that is declared within
     * it. Does nothing for a class that has already been recorded.
     *
     * @param node the declaration of a class within the code being checked: a local or anonymous
     *     class, or a member class of one
     */
    private void recordCreationThrows(ClassTree node) {
      List<ClassTree> classes = new ArrayList<>(1);
      new TreeScanner<Void, Void>() {
        @Override
        public Void visitClass(ClassTree t, Void p) {
          TypeElement classElt = TreeUtils.elementFromDeclaration(t);
          if (classElt != null && !initializerThrows.containsKey(classElt)) {
            initializerThrows.put(classElt, Collections.emptyList());
            for (Tree member : t.getMembers()) {
              if (member instanceof MethodTree method && TreeUtils.isConstructor(method)) {
                ExecutableElement constructor = TreeUtils.elementFromDeclaration(method);
                if (constructor != null) {
                  creationThrows.put(constructor, Collections.emptyList());
                }
              }
            }
            classes.add(t);
          }
          return super.visitClass(t, p);
        }
      }.scan(node, null);
      // The classes' constructors might create objects of one another, so compute a fixed point.
      // It exists because the recorded lists only grow, and their elements are expressions in the
      // code being checked, with types that appear in it.
      boolean changed = !classes.isEmpty();
      while (changed) {
        changed = false;
        for (ClassTree classTree : classes) {
          if (updateCreationThrows(classTree)) {
            changed = true;
          }
        }
      }
    }

    /**
     * Recomputes, according to the current contents of {@link #creationThrows}, the values that the
     * constructors and the initializers of the given class might throw.
     *
     * @param node the declaration of a class whose constructors are in {@link #creationThrows}
     * @return true if {@link #creationThrows} or {@link #initializerThrows} changed
     */
    private boolean updateCreationThrows(ClassTree node) {
      TypeElement classElt = TreeUtils.elementFromDeclaration(node);
      if (classElt == null) {
        return false;
      }
      EscapingThrowScanner initializerScanner = new EscapingThrowScanner();
      for (Tree member : node.getMembers()) {
        if (member instanceof BlockTree block) {
          if (!block.isStatic()) {
            initializerScanner.scanCode(block);
          }
        } else if (member instanceof VariableTree field) {
          if (!field.getModifiers().getFlags().contains(Modifier.STATIC)) {
            initializerScanner.scanCode(field.getInitializer());
          }
        }
      }
      List<ThrownAlternative> thrownByInitializers = initializerScanner.escaping;
      List<ThrownAlternative> oldThrownByInitializers =
          initializerThrows.put(classElt, thrownByInitializers);
      boolean changed =
          oldThrownByInitializers == null
              || oldThrownByInitializers.size() != thrownByInitializers.size();
      for (Tree member : node.getMembers()) {
        if (!(member instanceof MethodTree method) || !TreeUtils.isConstructor(method)) {
          continue;
        }
        ExecutableElement constructor = TreeUtils.elementFromDeclaration(method);
        if (constructor == null) {
          continue;
        }
        EscapingThrowScanner scanner = new EscapingThrowScanner();
        scanner.scanCode(method.getBody());
        List<ThrownAlternative> thrown = scanner.escaping;
        if (!scanner.callsThis) {
          // A constructor that calls `this(...)` leaves running the initializers to that
          // constructor.
          addAlternatives(thrown, thrownByInitializers);
          TypeElement superclass = ElementUtils.getSuperClass(classElt);
          if (!scanner.callsSuper && superclass != null) {
            // The constructor implicitly calls `super()`.
            addAlternatives(thrown, thrownByAnyConstructor(superclass, Collections.emptyList()));
          }
        }
        List<ThrownAlternative> oldThrown = creationThrows.put(constructor, thrown);
        if (oldThrown == null || oldThrown.size() != thrown.size()) {
          changed = true;
        }
      }
      return changed;
    }

    /**
     * Collects the values that might leave the scanned code as exceptions: those that a {@code
     * throw} statement or the creation of an object throws, other than those that a {@code catch}
     * clause in the scanned code surely catches and those that a {@code finally} block discards.
     * Does not scan lambda bodies and class bodies, which do not run where they appear.
     *
     * <p>Each conditional or {@code switch} expression is split into its {@linkplain
     * #thrownAlternatives alternatives}. A thrown {@code catch} parameter also yields the values
     * that the {@code catch} clause might have caught. A thrown variable, such as {@code copy}
     * after {@code CellException copy = caught;}, also yields the values that the scanned code
     * assigns to it, wherever the assignments appear.
     *
     * <p>Clients call {@link #scanCode} rather than {@link #scan}.
     */
    private class EscapingThrowScanner extends TreeScanner<Void, Void> {
      /** The values that might leave the code that is currently being scanned. */
      List<ThrownAlternative> escaping = new ArrayList<>(0);

      /** True if the scanned code calls {@code this(...)}. */
      boolean callsThis = false;

      /** True if the scanned code calls {@code super(...)}. */
      boolean callsSuper = false;

      /** For each {@code catch} parameter, the values that its {@code catch} clause might catch. */
      private final Map<Element, List<ThrownAlternative>> caughtValues = new HashMap<>(1);

      /** For each variable other than a field, the expressions that the scanned code assigns it. */
      private final Map<Element, List<ExpressionTree>> variableValues = new HashMap<>(1);

      /** Creates an EscapingThrowScanner. */
      EscapingThrowScanner() {}

      /**
       * Scans the given code.
       *
       * @param code the code to scan, or null to do nothing
       */
      void scanCode(@Nullable Tree code) {
        // Record every assignment first, because within a loop, an assignment might run before a
        // `throw` statement that precedes it in the source code.
        new TreeScanner<Void, Void>() {
          @Override
          public Void visitVariable(VariableTree node, Void p) {
            ExpressionTree initializer = node.getInitializer();
            if (initializer != null) {
              recordVariableValue(TreeUtils.elementFromDeclaration(node), initializer);
            }
            return super.visitVariable(node, p);
          }

          @Override
          public Void visitAssignment(AssignmentTree node, Void p) {
            recordVariableValue(assignedVariable(node.getVariable()), node.getExpression());
            return super.visitAssignment(node, p);
          }

          @Override
          public Void visitLambdaExpression(LambdaExpressionTree node, Void p) {
            return null;
          }

          @Override
          public Void visitClass(ClassTree node, Void p) {
            return null;
          }
        }.scan(code, null);
        scan(code, null);
      }

      /**
       * Records an assignment in {@link #variableValues}. Does nothing if the assigned variable is
       * a field.
       *
       * @param variable the variable that is assigned to, or null if the assignment target is not a
       *     variable
       * @param value the assigned expression
       */
      private void recordVariableValue(@Nullable Element variable, ExpressionTree value) {
        VariableElement local = localVariable(variable);
        if (local != null) {
          variableValues.computeIfAbsent(local, k -> new ArrayList<>(1)).add(value);
        }
      }

      /**
       * Adds the given values to {@link #escaping}, along with the values that each one that is a
       * variable might hold.
       *
       * @param thrown values that the scanned code throws
       */
      private void addThrown(List<ThrownAlternative> thrown) {
        for (ThrownAlternative alternative : thrown) {
          addThrown(alternative, new HashSet<>(2));
        }
      }

      /**
       * Adds the given value to {@link #escaping}. If it is a {@code catch} parameter or another
       * variable, also adds the values that it might hold.
       *
       * @param alternative a value that the scanned code throws
       * @param visited the variables whose values have been added, each paired with the string
       *     representation of the type that the thrown value is known to have; this method adds to
       *     it
       */
      private void addThrown(ThrownAlternative alternative, Set<IPair<Element, String>> visited) {
        addAlternative(escaping, alternative);
        if (!(alternative.value() instanceof IdentifierTree identifier)) {
          return;
        }
        Element variable = TreeUtils.elementFromUse(identifier);
        if (!visited.add(IPair.of(variable, alternative.type().toString()))) {
          return;
        }
        for (ThrownAlternative caughtValue :
            caughtValues.getOrDefault(variable, Collections.emptyList())) {
          ThrownAlternative narrowed = narrow(caughtValue, alternative.type());
          if (narrowed != null) {
            addAlternative(escaping, narrowed);
          }
        }
        for (ExpressionTree value :
            variableValues.getOrDefault(variable, Collections.emptyList())) {
          for (ThrownAlternative assignedValue : thrownAlternatives(value)) {
            ThrownAlternative narrowed = narrow(assignedValue, alternative.type());
            if (narrowed != null) {
              addThrown(narrowed, visited);
            }
          }
        }
      }

      @Override
      public Void visitThrow(ThrowTree node, Void p) {
        super.visitThrow(node, p);
        addThrown(thrownAlternatives(node.getExpression()));
        return null;
      }

      @Override
      public Void visitNewClass(NewClassTree node, Void p) {
        super.visitNewClass(node, p);
        addThrown(thrownByCreation(node));
        return null;
      }

      @Override
      public Void visitMethodInvocation(MethodInvocationTree node, Void p) {
        super.visitMethodInvocation(node, p);
        boolean isThisCall = TreeUtils.isThisConstructorCall(node);
        boolean isSuperCall = TreeUtils.isSuperConstructorCall(node);
        if (isThisCall || isSuperCall) {
          callsThis |= isThisCall;
          callsSuper |= isSuperCall;
          addThrown(thrownByConstructor(TreeUtils.elementFromUse(node), node.getArguments()));
        }
        return null;
      }

      @Override
      public Void visitTry(TryTree node, Void p) {
        List<ThrownAlternative> outer = escaping;
        escaping = new ArrayList<>(0);
        scan(node.getResources(), p);
        scan(node.getBlock(), p);
        List<ThrownAlternative> thrownInBlock = escaping;
        escaping = new ArrayList<>(0);
        for (ThrownAlternative alternative : thrownInBlock) {
          if (!recordCaught(alternative, node.getCatches())) {
            addAlternative(escaping, alternative);
          }
        }
        scan(node.getCatches(), p);
        List<ThrownAlternative> thrownBeforeFinally = escaping;
        escaping = outer;
        BlockTree finallyBlock = node.getFinallyBlock();
        if (finallyBlock == null || !cannotCompleteNormally(finallyBlock)) {
          addAlternatives(escaping, thrownBeforeFinally);
        }
        scan(finallyBlock, p);
        return null;
      }

      /**
       * Records, in {@link #caughtValues}, the given value for each of the given {@code catch}
       * clauses that might catch it.
       *
       * @param alternative a value that is thrown in the block of a {@code try} statement
       * @param catches the {@code catch} clauses of the {@code try} statement
       * @return true if one of the {@code catch} clauses surely catches the value
       */
      private boolean recordCaught(
          ThrownAlternative alternative, List<? extends CatchTree> catches) {
        for (CatchTree catchTree : catches) {
          VariableElement catchParameter =
              TreeUtils.elementFromDeclaration(catchTree.getParameter());
          if (catchParameter == null) {
            continue;
          }
          if (mightBeCaught(alternative.type(), catchParameter)) {
            addAlternative(
                caughtValues.computeIfAbsent(catchParameter, k -> new ArrayList<>(1)), alternative);
          }
          if (isSurelyCaught(alternative.type(), catchParameter)) {
            return true;
          }
        }
        return false;
      }

      @Override
      public Void visitLambdaExpression(LambdaExpressionTree node, Void p) {
        return null;
      }

      @Override
      public Void visitClass(ClassTree node, Void p) {
        return null;
      }
    }

    @Override
    public Void visitMemberReference(MemberReferenceTree node, Void aVoid) {
      // The method reference might capture `this`, for example as the enclosing instance of an
      // object that `Inner::new` creates.
      thisMightEscape = true;
      return super.visitMemberReference(node, aVoid);
    }

    @Override
    public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
      // The lambda might capture `this`, for example by reading a field.
      thisMightEscape = true;
      // See the class Javadoc and `DisallowedSideEffects.visitLambdaExpression`.
      enterDeferredBody(node);
      try {
        return super.visitLambdaExpression(node, aVoid);
      } finally {
        exitDeferredBody();
      }
    }

    /**
     * Records that the scanner is entering the given lambda body or class body, which is declared
     * within the code being checked.
     *
     * @param body a lambda expression or a class declaration
     */
    private void enterDeferredBody(Tree body) {
      if (deferredBodyDepth == 0) {
        deferredBodyCaptures = bodyCaptures(body);
      }
      deferredBodyDepth++;
      // The body does not run where it is declared, so a `catch` clause of a `try` statement that
      // encloses the declaration cannot catch a value that the body throws.
      savedCatchParameters.push(new ArrayList<>(enclosingCatchParameters));
      enclosingCatchParameters.clear();
    }

    /** Records that the scanner is leaving a lambda body or class body. */
    private void exitDeferredBody() {
      enclosingCatchParameters.clear();
      enclosingCatchParameters.addAll(savedCatchParameters.pop());
      deferredBodyDepth--;
      if (deferredBodyDepth == 0) {
        deferredBodyCaptures = Collections.emptySet();
      }
    }

    @Override
    public Void visitClass(ClassTree node, Void aVoid) {
      // See the class Javadoc and `DisallowedSideEffects.visitClass`.  The variables that a named
      // local class captures are recorded, because creating an object of the class might store
      // them into the object.  A local class can be used only after its declaration, which this
      // scanner therefore visits first.
      TypeElement classElt = TreeUtils.elementFromDeclaration(node);
      if (classElt != null && classElt.getNestingKind() == NestingKind.LOCAL) {
        localClassCaptures.put(classElt, capturedLocals(node));
        localClassEnclosingInstanceUses.put(classElt, enclosingInstanceUse(node));
      }
      recordCreationThrows(node);
      enterDeferredBody(node);
      try {
        if (classElt == null) {
          return super.visitClass(node, aVoid);
        }
        nestedClasses.push(classElt);
        try {
          return super.visitClass(node, aVoid);
        } finally {
          nestedClasses.pop();
        }
      } finally {
        exitDeferredBody();
      }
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
          // A binding that tests a read from a local variable's object, as in
          // `box[0] instanceof Node[] row`, holds a value from that object's contents, as if it
          // were assigned `box[0]`.
          Set<VariableElement> roots =
              projectionRoots(TreeUtils.withoutParensOrReferenceCasts(tested));
          if (roots != null) {
            for (VariableElement root : roots) {
              recordProjection(root, declared);
            }
          } else {
            for (VariableElement source : mentionedLocals(tested, true)) {
              opaqueAliasPairs.add(IPair.of(declared, source));
            }
          }
        }
      }
      // Scan the initializer before recording it, so that the captures of a local class that is
      // declared within it, as in a block of a `switch` expression, are known; see
      // `recordInitialContents`.
      super.visitVariable(node, aVoid);
      ExpressionTree initializer = node.getInitializer();
      if (initializer != null) {
        // A declaration with no initializer says nothing about what the variable holds.
        record(declared, initializer);
        if (declared != null
            && declared.getKind() == ElementKind.FIELD
            && !ElementUtils.isStatic(declared)
            && nestedClasses.isEmpty()) {
          // An instance field initializer, which runs as part of a constructor, assigns to
          // `this.field`.  A field declared in a class within the code being checked is a field of
          // an object of that class, not of the `this` of the code being checked.
          recordNonLocalAssignment(JavaExpression.fromVariableTree(node), initializer, node);
        }
        if (declared != null
            && (declared.getKind() == ElementKind.FIELD || deferredBodyDepth > 0)) {
          // `record` ignores a local variable that is declared in a lambda body or class body.
          addStoredValue(declared, initializer);
        }
      }
      return null;
    }

    @Override
    public Void visitTry(TryTree node, Void aVoid) {
      if (deferredBodyDepth == 0 && !node.getResources().isEmpty()) {
        // The statement calls each resource's `close` method.
        mightRunDeferredBodyImplicitly = true;
      }
      // See `visitThrow`.  The `catch` clauses of this statement can catch only a value that is
      // thrown while its resources are initialized or its block runs.
      List<VariableElement> handlers = new ArrayList<>(node.getCatches().size());
      for (CatchTree catchTree : node.getCatches()) {
        VariableElement catchParameter =
            localVariable(TreeUtils.elementFromDeclaration(catchTree.getParameter()));
        if (catchParameter != null) {
          handlers.add(catchParameter);
        }
      }
      // A `finally` block that cannot complete normally discards any value that the resources, the
      // block, or a `catch` clause throws, so no `catch` clause of an enclosing `try` statement can
      // catch that value.
      BlockTree finallyBlock = node.getFinallyBlock();
      List<List<VariableElement>> outerCatchParameters = null;
      if (finallyBlock != null && cannotCompleteNormally(finallyBlock)) {
        outerCatchParameters = new ArrayList<>(enclosingCatchParameters);
        enclosingCatchParameters.clear();
      }
      try {
        enclosingCatchParameters.push(handlers);
        try {
          scan(node.getResources(), aVoid);
          scan(node.getBlock(), aVoid);
        } finally {
          enclosingCatchParameters.pop();
        }
        scan(node.getCatches(), aVoid);
      } finally {
        if (outerCatchParameters != null) {
          enclosingCatchParameters.addAll(outerCatchParameters);
        }
      }
      scan(finallyBlock, aVoid);
      return null;
    }

    /**
     * Returns true if the given block surely cannot complete normally, because its last statement
     * surely cannot complete normally: it is a {@code throw}, {@code return}, {@code break}, {@code
     * continue}, or {@code yield} statement, a block whose last statement is one, or an {@code if}
     * statement with an {@code else} branch, both of whose branches are one. Returns false for
     * every other block, even one that cannot complete normally for another reason, such as an
     * infinite loop.
     *
     * @param block a block
     * @return true if the block surely cannot complete normally
     */
    private static boolean cannotCompleteNormally(BlockTree block) {
      List<? extends StatementTree> statements = block.getStatements();
      if (statements.isEmpty()) {
        return false;
      }
      return cannotCompleteNormally(statements.get(statements.size() - 1));
    }

    /**
     * Returns true if the given statement surely cannot complete normally, in the sense of {@link
     * #cannotCompleteNormally(BlockTree)}.
     *
     * @param statement a statement
     * @return true if the statement surely cannot complete normally
     */
    private static boolean cannotCompleteNormally(StatementTree statement) {
      return switch (statement.getKind()) {
        case THROW, RETURN, BREAK, CONTINUE, YIELD -> true;
        case BLOCK -> cannotCompleteNormally((BlockTree) statement);
        case IF -> {
          IfTree ifTree = (IfTree) statement;
          StatementTree elseStatement = ifTree.getElseStatement();
          yield elseStatement != null
              && cannotCompleteNormally(ifTree.getThenStatement())
              && cannotCompleteNormally(elseStatement);
        }
        default -> false;
      };
    }

    @Override
    public Void visitThrow(ThrowTree node, Void aVoid) {
      // The thrown value might be caught by a `catch` clause in the code being checked, and so be
      // held by its parameter, as `ex` might hold `a`'s object in
      // `try { throw a; } catch (E ex) { this.saved = ex; }`.  The thrown value is linked to the
      // parameter of each `catch` clause of an enclosing `try` statement that might catch it,
      // from the innermost outward, until a clause that surely catches it.  A value that a callee
      // throws is not linked, just as a callee is not treated as aliasing its operands.  A value
      // that a `catch` clause rethrows, as in `throw ex`, is linked by that `throw` statement.
      // Each alternative of a conditional or `switch` expression is linked separately, according to
      // its own type, as if it were thrown by a separate `throw` statement.
      // The thrown expression is scanned first, as in `visitVariable`.
      super.visitThrow(node, aVoid);
      for (ThrownAlternative alternative : thrownAlternatives(node.getExpression())) {
        linkThrownValue(alternative);
      }
      return null;
    }

    /**
     * An expression that a thrown expression might evaluate to, and the erased type that the thrown
     * value is known to have.
     *
     * @param value the expression, without parentheses and casts
     * @param type the erased type of the thrown value: the type of {@code value}, or the type of an
     *     enclosing cast if that is more specific, as {@code CellException} is in {@code throw
     *     (CellException) a;} where {@code a} has type {@code RuntimeException}
     */
    private record ThrownAlternative(ExpressionTree value, TypeMirror type) {}

    /**
     * Returns the expressions that the given thrown expression might evaluate to: for a conditional
     * expression, those of both branches; for a {@code switch} expression, those of its {@linkplain
     * #switchResults results}; and otherwise the expression itself. Parentheses and casts are
     * removed, but the type of a cast still constrains the thrown value: a value that is not of
     * that type is not thrown, because the cast throws a {@code ClassCastException} instead. So an
     * expression whose value cannot be of that type is omitted; see {@link #narrow}. The {@code
     * null} literal is omitted: throwing {@code null} throws a new {@code NullPointerException}.
     *
     * @param thrown a thrown expression
     * @return the expressions that {@code thrown} might evaluate to
     */
    private List<ThrownAlternative> thrownAlternatives(ExpressionTree thrown) {
      ExpressionTree t = TreeUtils.withoutParens(thrown);
      if (t instanceof TypeCastTree cast) {
        TypeMirror castType = types.erasure(TreeUtils.typeOf(cast));
        List<ThrownAlternative> result = new ArrayList<>(1);
        for (ThrownAlternative alternative : thrownAlternatives(cast.getExpression())) {
          ThrownAlternative narrowed = narrow(alternative, castType);
          if (narrowed != null) {
            result.add(narrowed);
          }
        }
        return result;
      } else if (t instanceof ConditionalExpressionTree conditional) {
        List<ThrownAlternative> result = new ArrayList<>(2);
        result.addAll(thrownAlternatives(conditional.getTrueExpression()));
        result.addAll(thrownAlternatives(conditional.getFalseExpression()));
        return result;
      } else if (t instanceof SwitchExpressionTree switchExpression) {
        List<ThrownAlternative> result = new ArrayList<>(2);
        for (ExpressionTree switchResult : switchResults(switchExpression)) {
          result.addAll(thrownAlternatives(switchResult));
        }
        return result;
      } else if (t.getKind() == Tree.Kind.NULL_LITERAL) {
        return Collections.emptyList();
      } else {
        return List.of(new ThrownAlternative(t, types.erasure(TreeUtils.typeOf(t))));
      }
    }

    /**
     * Returns the given value with the more specific of its type and the given type, if the value
     * might be of both types. Returns null if the value cannot be of the given type: the two types
     * are unrelated classes, such as {@code CellException} and {@code OtherException}.
     *
     * @param alternative a value
     * @param type an erased type
     * @return the given value, if it is of the given type, or null if it cannot be
     */
    private @Nullable ThrownAlternative narrow(ThrownAlternative alternative, TypeMirror type) {
      if (types.isSubtype(alternative.type(), type)) {
        return alternative;
      }
      ThrownAlternative narrowed = new ThrownAlternative(alternative.value(), type);
      if (types.isSubtype(type, alternative.type())) {
        return narrowed;
      }
      TypeElement alternativeClass = TypesUtils.getTypeElement(alternative.type());
      TypeElement classElt = TypesUtils.getTypeElement(type);
      if (alternativeClass == null || classElt == null) {
        return narrowed;
      }
      if (classElt.getKind().isInterface()) {
        // A subclass of the value's class might implement the interface.
        return alternative;
      }
      return alternativeClass.getKind().isInterface() ? narrowed : null;
    }

    /**
     * Returns true if the given {@code catch} parameter's clause catches every value of the given
     * type that reaches it.
     *
     * @param thrownType the erased type of a thrown value
     * @param catchParameter a {@code catch} parameter
     * @return true if the clause surely catches the value
     */
    private boolean isSurelyCaught(TypeMirror thrownType, VariableElement catchParameter) {
      for (TypeMirror caughtType : caughtTypes(catchParameter)) {
        if (types.isSubtype(thrownType, caughtType)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns true if the given {@code catch} parameter's clause might catch a value of the given
     * type that reaches it.
     *
     * @param thrownType the erased type of a thrown value
     * @param catchParameter a {@code catch} parameter
     * @return true if the clause might catch the value
     */
    private boolean mightBeCaught(TypeMirror thrownType, VariableElement catchParameter) {
      for (TypeMirror caughtType : caughtTypes(catchParameter)) {
        // The run-time class of the thrown value might be a subclass of the caught type.
        if (types.isSubtype(thrownType, caughtType) || types.isSubtype(caughtType, thrownType)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Returns the erased types that the given {@code catch} parameter's clause catches.
     *
     * @param catchParameter a {@code catch} parameter
     * @return the erased types of the exceptions that the clause catches
     */
    private List<TypeMirror> caughtTypes(VariableElement catchParameter) {
      TypeMirror catchType = catchParameter.asType();
      List<? extends TypeMirror> alternatives =
          catchType instanceof UnionType unionType
              ? unionType.getAlternatives()
              : List.of(catchType);
      List<TypeMirror> result = new ArrayList<>(alternatives.size());
      for (TypeMirror alternative : alternatives) {
        result.add(types.erasure(alternative));
      }
      return result;
    }

    /**
     * Links the given thrown value to the parameter of each {@code catch} clause that might catch
     * it, as described in {@link #visitThrow}.
     *
     * @param alternative a value that a {@code throw} statement throws, and its type
     */
    private void linkThrownValue(ThrownAlternative alternative) {
      ExpressionTree exception = alternative.value();
      TypeMirror thrownType = alternative.type();
      outer:
      for (List<VariableElement> handlers : enclosingCatchParameters) {
        for (VariableElement catchParameter : handlers) {
          if (mightBeCaught(thrownType, catchParameter)) {
            recordCaughtValue(catchParameter, exception);
          }
          if (isSurelyCaught(thrownType, catchParameter)) {
            break outer;
          }
        }
      }
    }

    /**
     * Records that the given {@code catch} parameter might hold the given thrown value, as if it
     * were assigned it, but without adding the value to {@link #assignedValues}: the parameter
     * might also hold an exception that came from elsewhere.
     *
     * @param catchParameter a {@code catch} parameter
     * @param thrown the expression that a throw statement throws
     */
    private void recordCaughtValue(VariableElement catchParameter, ExpressionTree thrown) {
      recordValueSources(catchParameter, thrown);
      recordInitialContents(catchParameter, thrown);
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
      if (deferredBodyDepth == 0 && TreeUtils.typeOf(iterable).getKind() != TypeKind.ARRAY) {
        // The loop calls the methods of an `Iterable` and of its `Iterator`.
        mightRunDeferredBodyImplicitly = true;
      }
      // The iterable is scanned before it is recorded, as in `visitVariable`.
      scan(node.getVariable(), aVoid);
      scan(iterable, aVoid);
      if (local != null && deferredBodyDepth == 0) {
        otherwiseAssigned.add(local);
        iteratedExpressions.put(local, iterable);
        // The loop variable holds an element of the iterable or array.
        recordElementSources(local, iterable);
      }
      scan(node.getStatement(), aVoid);
      return null;
    }

    /**
     * Records the local variables whose objects the variable of an enhanced {@code for} loop over
     * the given expression might hold. For a local variable, as in {@code for (Node[] row : a)},
     * and for a read from a local variable's object, as in {@code for (Node[] row : a.rows)}, the
     * loop variable holds a value that is read from the contents of that object; see {@link
     * #recordProjection}. Each branch of a conditional expression is examined separately, as in
     * {@code flag ? a : b}, and so is each result of a {@code switch} expression. Nothing is
     * recorded if the elements are of primitive type, as for an {@code int[]}, because the loop
     * variable then holds a boxed value rather than an object in the array's contents. For an array
     * initializer, as in {@code new Node[][] {a, b}}, the loop variable might hold the value of any
     * of the elements, and an empty initializer contributes nothing. For any other expression, such
     * as a method call, the loop variable might hold an object that any local variable that the
     * expression mentions holds or reaches.
     *
     * @param local the variable of an enhanced {@code for} loop
     * @param iterable the expression that the loop iterates over
     */
    private void recordElementSources(VariableElement local, ExpressionTree iterable) {
      if (TypesUtils.isImmutableTypeInJdk(local.asType())) {
        return;
      }
      ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(iterable);
      TypeMirror iterableType = TreeUtils.typeOf(stripped);
      if (iterableType.getKind() == TypeKind.ARRAY
          && TypesUtils.isImmutableTypeInJdk(((ArrayType) iterableType).getComponentType())) {
        // Each element is of primitive type, as in `for (Object boxed : a)` where `a` is an
        // `int[]`, and is boxed into an object that is not in the contents of the array.
        return;
      }
      if (stripped instanceof ConditionalExpressionTree conditional) {
        recordElementSources(local, conditional.getTrueExpression());
        recordElementSources(local, conditional.getFalseExpression());
      } else if (stripped instanceof AssignmentTree assignment) {
        recordElementSources(local, assignment.getExpression());
      } else if (stripped instanceof SwitchExpressionTree switchExpression) {
        for (ExpressionTree result : switchResults(switchExpression)) {
          recordElementSources(local, result);
        }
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
        Set<VariableElement> roots = projectionRoots(stripped);
        if (roots != null) {
          for (VariableElement root : roots) {
            recordProjection(root, local);
          }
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
      // Scan the subtrees before recording the assignment, so that the captures of a local class
      // that is declared within the value, as in a block of a `switch` expression, are known; see
      // `recordInitialContents` and `mentionedLocals`.
      super.visitAssignment(node, aVoid);
      ExpressionTree target = node.getVariable();
      ExpressionTree value = node.getExpression();
      Element assigned = assignedVariable(target);
      record(assigned, value);
      if (!isFieldOfNestedObject(target)) {
        // The target is normalized as `DisallowedSideEffects.visitAssignment` normalizes it, so
        // that
        // a store through a cast, as in `((Node) scratch).next = q`, is recognized as a store into
        // the object that `scratch` holds.
        recordNonLocalAssignment(locationFromTree(target, thisType), value, node);
      }
      recordStore(target, value, deferredBodyDepth > 0);
      if (assigned == null && !isStaticField(target)) {
        // The assignment stores into the contents of an object, as in `a[0] = v` or `a.f = v`.
        // A store into a static field, as in `a.staticField = v`, changes no object.
        VariableElement shallowRoot = shallowRootLocal(target);
        for (VariableElement local : mentionedLocals(target, true)) {
          recordContent(local, value, !Objects.equals(local, shallowRoot));
        }
        if (deferredBodyDepth == 0) {
          recordUntrackedStore(target, value);
        }
      }
      if (deferredBodyDepth == 0
          && localVariable(assigned) == null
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
            boolean deep = !Objects.equals(root, shallowRootLocal(target));
            boolean indirect = !isCopyOnly(value);
            for (VariableElement valueLocal : valueLocals) {
              IPair<VariableElement, VariableElement> pair = IPair.of(root, valueLocal);
              contentAliasPairs.add(pair);
              storeAliasPairs.add(pair);
              if (deep) {
                deepStoreAliasPairs.add(pair);
              }
              if (indirect) {
                indirectStorePairs.add(pair);
              }
            }
          }
        }
      } else if (deferredBodyDepth > 0
          && localVariable(assigned) == null
          && !TypesUtils.isImmutableTypeInJdk(
              TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(value)))) {
        // The assignment, in a lambda body or class body, might run during the code being checked.
        // It might store the object that a captured local variable holds into pre-existing state,
        // as `x -> x.saved = a` does, or store a pre-existing object into the contents of a
        // captured local variable's object, as `x -> a[0] = x` does.  The scanner records no facts
        // about the body's own local variables, such as `x`, so treat each captured local variable
        // that the assignment mentions as escaping.  If the assignment mentions a local variable
        // that is declared within the body, that variable might hold the object that any captured
        // local variable holds, so treat every captured local variable as escaping.
        // An exception is a store into a field of the object of a class that is declared within
        // the code being checked, as in `this.own = b`.  It changes only that object, which is not
        // the object that any captured local variable holds, and it publishes the stored value
        // only if that object is published.  Publishing that object publishes the local
        // variables that its class captures.  It can change no escaped array.
        Set<VariableElement> mentioned = mentionedLocals(value);
        boolean isOwnFieldStore = isFieldOfNestedObject(target);
        if (isOwnFieldStore) {
          // The object might be one of any enclosing nested class.
          ownFieldStoreClasses.addAll(nestedClasses);
        } else {
          storesInDeferredBody = true;
          mentioned.addAll(mentionedLocals(target, true));
        }
        if (deferredBodyCaptures.containsAll(mentioned)) {
          escaped.addAll(mentioned);
        } else if (isOwnFieldStore) {
          mentioned.retainAll(deferredBodyCaptures);
          escaped.addAll(mentioned);
        } else {
          escaped.addAll(deferredBodyCaptures);
        }
      }
      return null;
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
        if (deferredBodyDepth > 0) {
          deferredStoreSites.add(site);
        }
      }
    }

    /**
     * Adds a store to {@link #untrackedStores} if it might change the contents of an object that
     * has escaped.
     *
     * @param target the left-hand side of an assignment; it is not a variable or a static field
     *     that is accessed through an expression
     * @param value the right-hand side of the assignment
     */
    private void recordUntrackedStore(ExpressionTree target, ExpressionTree value) {
      ExpressionTree strippedTarget = TreeUtils.withoutParens(target);
      ExpressionTree container;
      if (strippedTarget instanceof ArrayAccessTree arrayAccess) {
        container = arrayAccess.getExpression();
      } else if (strippedTarget instanceof MemberSelectTree memberSelect) {
        container = memberSelect.getExpression();
      } else {
        return;
      }
      container = TreeUtils.withoutParensOrReferenceCasts(container);
      if (TreeUtils.isExplicitThisDereference(container)
          || (container instanceof IdentifierTree identifier
              && identifier.getName().contentEquals("super"))) {
        return;
      }
      untrackedStores.add(
          new UntrackedStore(
              container instanceof IdentifierTree
                  ? localVariable(TreeUtils.elementFromTree(container))
                  : null,
              value));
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
     * a.f}, and {@code a[0].f} are. Returns null otherwise, as for {@code this.f}, {@code
     * a.staticField}, or {@code a.get().f}. A formal parameter counts as a local variable; see
     * {@link #localVariable}.
     *
     * <p>A method call's result might be any object, even if its receiver is a fresh local
     * variable: for example, {@code h.pick(this.dest)} might return {@code this.dest}, and {@code
     * h.get()} might return the value of a static field. So a store through a call's result, as in
     * {@code h.pick(this.dest).saved = b}, might publish the stored value.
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
     * object. So is {@code (flag ? a : a)[0]}, each of whose alternatives denotes {@code a}.
     * Returns null otherwise, as for {@code a[0][1]} and {@code a[0].f}, which are in an object
     * that is reached from {@code a}'s object.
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
      return soleLocal(object);
    }

    /**
     * Returns the local variable whose value the given expression always evaluates to: the
     * expression is the local variable, possibly within parentheses and reference casts, or it is a
     * conditional expression, a {@code switch} expression, or an assignment expression each of
     * whose alternatives evaluates to the value of that same local variable. Returns null
     * otherwise.
     *
     * @param tree an expression tree
     * @return the only local variable whose value {@code tree} might evaluate to, or null
     */
    private static @Nullable VariableElement soleLocal(ExpressionTree tree) {
      ExpressionTree t = TreeUtils.withoutParensOrReferenceCasts(tree);
      List<ExpressionTree> alternatives;
      if (t instanceof IdentifierTree) {
        return localVariable(TreeUtils.elementFromTree(t));
      } else if (t instanceof ConditionalExpressionTree conditional) {
        alternatives = List.of(conditional.getTrueExpression(), conditional.getFalseExpression());
      } else if (t instanceof SwitchExpressionTree switchExpression) {
        alternatives = switchResults(switchExpression);
      } else if (t instanceof AssignmentTree assignment) {
        alternatives = List.of(assignment.getExpression());
      } else {
        return null;
      }
      VariableElement result = null;
      for (ExpressionTree alternative : alternatives) {
        VariableElement local = soleLocal(alternative);
        if (local == null || (result != null && !local.equals(result))) {
          return null;
        }
        result = local;
      }
      return result;
    }

    /**
     * Returns the local variable from whose object the given expression reads a value through array
     * accesses and instance field accesses, as {@code a[0]}, {@code a.f}, and {@code ((Node[])
     * a.f)[0]} do from {@code a}'s object. Returns null if the expression is not such a read, as
     * for {@code a} itself, {@code a.get()}, {@code this.f}, or {@code a.staticField}. A formal
     * parameter counts as a local variable; see {@link #localVariable}.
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
     * Returns the local variables from whose objects the given expression reads a value through
     * array accesses and instance field accesses, in the sense of {@link #projectionRoot}. Unlike
     * {@link #projectionRoot}, this also handles an accessed object that is a conditional
     * expression, a {@code switch} expression, or an assignment expression, each of whose
     * alternatives is a local variable, such a read, or {@code null}, as {@code (flag ? a : b)[0]}
     * reads from {@code a}'s or {@code b}'s object and {@code (x = a)[0]} reads from {@code a}'s
     * object. Returns null if the expression is not such a read.
     *
     * @param tree an expression tree, without enclosing parentheses and reference casts
     * @return the local variables from whose objects {@code tree} reads a value, or null
     */
    private static @Nullable Set<VariableElement> projectionRoots(ExpressionTree tree) {
      VariableElement root = projectionRoot(tree);
      if (root != null) {
        return Collections.singleton(root);
      }
      ExpressionTree object;
      if (tree instanceof ArrayAccessTree arrayAccess) {
        object = arrayAccess.getExpression();
      } else if (tree instanceof MemberSelectTree memberSelect) {
        Element field = TreeUtils.elementFromUse(memberSelect);
        if (field.getKind() != ElementKind.FIELD
            || ElementUtils.isStatic(field)
            || TreeUtils.isExplicitThisDereference(memberSelect)) {
          return null;
        }
        object = memberSelect.getExpression();
      } else {
        return null;
      }
      return accessedObjectRoots(TreeUtils.withoutParensOrReferenceCasts(object));
    }

    /**
     * Returns the local variables whose objects the given expression might evaluate to or read a
     * value from, if each of its alternatives is a local variable, a read in the sense of {@link
     * #projectionRoots}, or {@code null}. The value of an assignment expression is that of its
     * right-hand side. Returns null otherwise.
     *
     * @param tree an expression tree, without enclosing parentheses and reference casts, that is
     *     the object of an array access or a field access
     * @return the local variables whose objects {@code tree} evaluates to or reads from, or null
     */
    private static @Nullable Set<VariableElement> accessedObjectRoots(ExpressionTree tree) {
      List<ExpressionTree> alternatives;
      if (tree instanceof ConditionalExpressionTree conditional) {
        alternatives = List.of(conditional.getTrueExpression(), conditional.getFalseExpression());
      } else if (tree instanceof SwitchExpressionTree switchExpression) {
        alternatives = switchResults(switchExpression);
      } else if (tree instanceof AssignmentTree assignment) {
        alternatives = List.of(assignment.getExpression());
      } else if (tree instanceof IdentifierTree) {
        VariableElement local = localVariable(TreeUtils.elementFromTree(tree));
        return local == null ? null : Collections.singleton(local);
      } else {
        return projectionRoots(tree);
      }
      Set<VariableElement> result = new HashSet<>(2);
      for (ExpressionTree alternative : alternatives) {
        ExpressionTree unwrapped = TreeUtils.withoutParensOrReferenceCasts(alternative);
        if (unwrapped.getKind() == Tree.Kind.NULL_LITERAL) {
          // A `null` alternative supplies no object to read from.
          continue;
        }
        Set<VariableElement> roots = accessedObjectRoots(unwrapped);
        if (roots == null) {
          return null;
        }
        result.addAll(roots);
      }
      return result;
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
     * the call, so storing it does not make the object hold one. Also does nothing within the body
     * of a lambda or of a class; see the class Javadoc.
     *
     * @param local a local variable
     * @param value the value stored into the contents of the object that {@code local} holds
     * @param deep false if the value is stored into an element or field of the object that {@code
     *     local} holds, and true if it might be stored into an object that is reached from that
     *     object; see {@link #deepContentAssignedValues}
     */
    private void recordContent(VariableElement local, ExpressionTree value, boolean deep) {
      if (deferredBodyDepth > 0
          || TypesUtils.isImmutableTypeInJdk(
              TreeUtils.typeOf(TreeUtils.withoutParensOrReferenceCasts(value)))) {
        return;
      }
      (deep ? deepContentAssignedValues : contentAssignedValues)
          .computeIfAbsent(local, k -> new ArrayList<>(1))
          .add(value);
    }

    /**
     * Returns the local variables that might supply the value of the given expression, or the
     * object that it accesses; see {@link #mentionedLocals(Tree, boolean)}.
     *
     * @param tree an expression tree
     * @return the local variables that might supply the value of {@code tree}, or the object that
     *     it accesses
     */
    private Set<VariableElement> mentionedLocals(ExpressionTree tree) {
      return mentionedLocals(tree, true);
    }

    /**
     * Returns the local variables that the given tree mentions, including within the body of a
     * lambda or of a class, which might capture them, and including those that a named local class
     * captures if the tree creates an object of it or refers to its constructor ({@link
     * #classCaptures}).
     *
     * <p>If {@code onlyValueSources} is true, then outside the body of a lambda or of a class, the
     * result omits the local variables that cannot supply the value of {@code tree}, or the object
     * that it accesses, because they are mentioned only:
     *
     * <ul>
     *   <li>in a subexpression of primitive type, as {@code i} is in {@code a[i]}, {@code a} is in
     *       {@code make(a.length)}, and {@code a} is in the condition of {@code a == null ? x : y}.
     *       A primitive value is not an object and does not refer to one.
     *   <li>in an array index, as {@code b} is in {@code a[index(b)]}, even if the index is a boxed
     *       value such as an {@code Integer}: it selects an element but is not one. Likewise for an
     *       array dimension, as {@code b} is in {@code new Node[size(b)]}.
     *   <li>in the selector of a {@code switch} expression, or elsewhere in it outside its results,
     *       as {@code b} is in {@code switch (tag(b)) { default -> x; }}: the selector chooses a
     *       result but is not one. (A result that is a pattern binding is linked to the local
     *       variables that the selector mentions by {@link #opaqueAliasPairs}.) Likewise for the
     *       condition of a conditional expression, as {@code b} is in {@code choose(b) ? x : y},
     *       even if the condition is a boxed {@code Boolean}.
     *   <li>in the left-hand side of an assignment expression, as {@code b} is in {@code (b =
     *       this.other)}: the value of the assignment is the value of its right-hand side.
     *   <li>in the expression that qualifies a static field or method, as {@code b} does in {@code
     *       b.staticField} and {@code b.staticMethod()}. The expression is evaluated, but its value
     *       is discarded.
     * </ul>
     *
     * Within the body of a lambda or of a class, every mention might be a capture, which the lambda
     * or object retains.
     *
     * @param tree an expression tree, or a class declaration
     * @param onlyValueSources if true, omit the local variables that cannot supply the value of
     *     {@code tree} or the object that it accesses, as described above
     * @return the local variables that {@code tree} mentions
     */
    private Set<VariableElement> mentionedLocals(Tree tree, boolean onlyValueSources) {
      Set<VariableElement> result = new HashSet<>(2);
      new TreeScanner<Void, Void>() {
        // The number of lambda and class bodies that enclose the tree being scanned.
        private int bodyDepth = 0;

        // Returns true if the local variables in the given subtree `t` of `tree` are omitted from
        // the result, because the subtree is an expression of primitive type that is not in the
        // body of a lambda or of a class.
        private boolean isOmitted(@FindDistinct Tree t) {
          if (!onlyValueSources || bodyDepth != 0 || t == tree) {
            return false;
          }
          if (!(t instanceof ExpressionTree)) {
            return false;
          }
          TypeMirror type = TreeUtils.typeOf(t);
          return type != null && type.getKind().isPrimitive();
        }

        @Override
        public Void scan(@Nullable Tree t, Void aVoid) {
          if (t == null || isOmitted(t)) {
            return null;
          }
          return super.scan(t, aVoid);
        }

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
          if (onlyValueSources && bodyDepth == 0) {
            // The index selects an element, but it is not an object in the array, even if it is
            // a boxed value such as an `Integer` that a call computes from a local variable.
            return scan(node.getExpression(), aVoid);
          }
          return super.visitArrayAccess(node, aVoid);
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree node, Void aVoid) {
          if (onlyValueSources && bodyDepth == 0) {
            Element member = TreeUtils.elementFromTree((Tree) node);
            if (member != null
                && (member.getKind().isField() || member.getKind() == ElementKind.METHOD)
                && ElementUtils.isStatic(member)) {
              // The qualifier's value is discarded.
              return null;
            }
          }
          return super.visitMemberSelect(node, aVoid);
        }

        @Override
        public Void visitSwitchExpression(SwitchExpressionTree node, Void aVoid) {
          if (onlyValueSources && bodyDepth == 0) {
            // The selector chooses a result, but it is not one, as `a` is not in
            // `switch (tag(a)) { default -> this.other; }`.  A result that is a pattern binding,
            // which holds the selector's value or a component of it, is a local variable that
            // `opaqueAliasPairs` links to the local variables that the selector mentions.
            for (ExpressionTree result : switchResults(node)) {
              scan(result, aVoid);
            }
            return null;
          }
          return super.visitSwitchExpression(node, aVoid);
        }

        @Override
        public Void visitConditionalExpression(ConditionalExpressionTree node, Void aVoid) {
          if (onlyValueSources && bodyDepth == 0) {
            // As for a `switch` expression, the condition chooses a result, but it is not one, as
            // `a` is not in `choose(a) ? this.left : this.right`, even if `choose` returns a
            // `Boolean`.
            scan(node.getTrueExpression(), aVoid);
            return scan(node.getFalseExpression(), aVoid);
          }
          return super.visitConditionalExpression(node, aVoid);
        }

        @Override
        public Void visitAssignment(AssignmentTree node, Void aVoid) {
          if (onlyValueSources && bodyDepth == 0) {
            // The value of `x = e` is the value of `e`.  The variable is assigned, but it does not
            // supply the value, as `b` does not in `(b = this.other)`.
            return scan(node.getExpression(), aVoid);
          }
          return super.visitAssignment(node, aVoid);
        }

        @Override
        public Void visitNewArray(NewArrayTree node, Void aVoid) {
          if (onlyValueSources && bodyDepth == 0) {
            // A dimension, as in `new Node[size(a)]`, is not an object in the array, even if it
            // is a boxed value such as an `Integer` that a call computes from a local variable.
            List<? extends ExpressionTree> initializers = node.getInitializers();
            return initializers == null ? null : scan(initializers, aVoid);
          }
          return super.visitNewArray(node, aVoid);
        }

        @Override
        public Void visitLambdaExpression(LambdaExpressionTree node, Void aVoid) {
          bodyDepth++;
          try {
            return super.visitLambdaExpression(node, aVoid);
          } finally {
            bodyDepth--;
          }
        }

        @Override
        public Void visitClass(ClassTree node, Void aVoid) {
          bodyDepth++;
          try {
            return super.visitClass(node, aVoid);
          } finally {
            bodyDepth--;
          }
        }

        @Override
        public Void visitNewClass(NewClassTree node, Void aVoid) {
          // The body of an anonymous class is scanned, but not that of a named class or of the
          // superclass of an anonymous class.
          ClassTree body = node.getClassBody();
          if (body == null) {
            result.addAll(classCaptures(TreeUtils.elementFromUse(node).getEnclosingElement()));
          } else {
            TypeElement anonymousClass = TreeUtils.elementFromDeclaration(body);
            if (anonymousClass != null) {
              result.addAll(superclassCaptures(anonymousClass));
            }
          }
          return super.visitNewClass(node, aVoid);
        }

        @Override
        public Void visitMemberReference(MemberReferenceTree node, Void aVoid) {
          if (node.getMode() == MemberReferenceTree.ReferenceMode.NEW) {
            result.addAll(constructorReferenceCaptures(node));
          }
          return super.visitMemberReference(node, aVoid);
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
     *       into the new object. If the new object might also hold a value that an anonymous or
     *       local class captures, then the local variable and the captured values are added to
     *       {@link #capturedContents} if those values can be determined, the local variable is
     *       added to {@link #unknownContents} otherwise, and the captured local variables are
     *       recorded in {@link #contentAliasPairs}. If it might hold an implicit enclosing
     *       instance, then the local variable and the instance's type are added to {@link
     *       #enclosingInstanceContents} if that type can be determined, and the local variable is
     *       added to {@link #unknownContents} otherwise.
     *   <li>the local variables that a lambda captures, as in {@code Factory f = () -> a;}, the
     *       receiver of a bound method reference, as in {@code Factory f = h::getRow;}, and the
     *       local variables that the class of a constructor reference captures, as in {@code
     *       Factory f = Local::new;}, which are recorded in {@link #contentAliasPairs}. The
     *       lambda's body is not scanned, so a store in it is not recorded.
     * </ul>
     *
     * <p>Each branch of a conditional expression, each result of a {@code switch} expression, and
     * the right-hand side of an assignment expression, is examined, as in {@code Node[] a = flag ?
     * new Node[] {n} : new Node[1];}.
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
      } else if (stripped instanceof SwitchExpressionTree switchExpression) {
        for (ExpressionTree result : switchResults(switchExpression)) {
          recordInitialContents(local, result);
        }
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
        if (mightRetainCapturedValues(newClass)) {
          CapturedValues captured = capturedValues(newClass);
          if (captured == null) {
            unknownContents.add(local);
          } else {
            capturedContents.add(IPair.of(local, captured));
          }
          // The constructor might store a captured variable into the new object.
          for (VariableElement capturedLocal : capturedLocals(newClass)) {
            contentAliasPairs.add(IPair.of(local, capturedLocal));
          }
        } else if (hasImplicitEnclosingInstance(newClass)) {
          TypeMirror enclosingInstanceType = implicitEnclosingInstanceType(newClass, thisType);
          if (enclosingInstanceType != null) {
            enclosingInstanceContents.add(IPair.of(local, enclosingInstanceType));
          } else {
            unknownContents.add(local);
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
      } else if (stripped instanceof MemberReferenceTree memberReference) {
        if (memberReference.getMode() == MemberReferenceTree.ReferenceMode.NEW) {
          // A constructor reference, as in `Local::new`, creates objects that might retain the
          // local variables that their class captures.  The objects are reached through the
          // reference's result, not its contents, but the analysis does not distinguish them.
          for (VariableElement captured : constructorReferenceCaptures(memberReference)) {
            contentAliasPairs.add(IPair.of(local, captured));
          }
        } else if (TreeUtils.MemberReferenceKind.getMemberReferenceKind(memberReference)
            == TreeUtils.MemberReferenceKind.BOUND) {
          // A bound method reference, as in `h::getRow`, retains its receiver.  An unbound or
          // static method reference, as in `Holder::getRow`, retains none.
          for (VariableElement captured :
              mentionedLocals(memberReference.getQualifierExpression())) {
            contentAliasPairs.add(IPair.of(local, captured));
          }
        }
      }
    }

    /**
     * Returns the local variables that an object that the given constructor reference creates might
     * retain, because a named local class captures them; see {@link #classCaptures}. A constructor
     * reference for an array, as in {@code Node[]::new}, creates objects that retain nothing.
     *
     * @param memberReference a constructor reference, as in {@code Local::new}
     * @return the local variables that an object that {@code memberReference} creates might retain
     */
    private Set<VariableElement> constructorReferenceCaptures(MemberReferenceTree memberReference) {
      if (TreeUtils.typeOf(memberReference.getQualifierExpression()).getKind() == TypeKind.ARRAY) {
        return Collections.emptySet();
      }
      Element constructor = TreeUtils.elementFromUse((ExpressionTree) memberReference);
      if (constructor.getKind() != ElementKind.CONSTRUCTOR) {
        return Collections.emptySet();
      }
      return classCaptures(constructor.getEnclosingElement());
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
        boolean indirect = !isCopyOnly(value);
        for (VariableElement valueLocal : mentionedLocals(value)) {
          IPair<VariableElement, VariableElement> pair = IPair.of(local, valueLocal);
          contentAliasPairs.add(pair);
          if (indirect) {
            indirectStorePairs.add(pair);
          }
        }
      }
    }

    /**
     * Records one assignment in {@link #storedValues}, and in {@link #storedElementValues} if the
     * target is an array element. Does nothing if the target is of primitive type or is an element
     * of an array that is not held by a variable. Also does nothing if the target is a local
     * variable, unless {@code inBody} is true.
     *
     * <p>Here, unlike in {@link #localVariable}, a formal parameter, a {@code catch} parameter, and
     * a pattern binding are not local variables. So a value that is assigned to one of them is
     * recorded both here and, by {@link #record}, in {@link #assignedValues}; {@link
     * DisallowedSideEffects#objectUnderConstructionAliases} uses both.
     *
     * @param target the left-hand side of an assignment
     * @param value the assigned value
     * @param inBody true if the assignment is in the body of a lambda or of a local or anonymous
     *     class
     */
    private void recordStore(ExpressionTree target, ExpressionTree value, boolean inBody) {
      if (TreeUtils.typeOf(target).getKind().isPrimitive()) {
        return;
      }
      ExpressionTree stored = TreeUtils.withoutParensOrReferenceCasts(target);
      boolean isElement = false;
      boolean isNestedElement = false;
      while (stored instanceof ArrayAccessTree arrayAccess) {
        stored = TreeUtils.withoutParensOrReferenceCasts(arrayAccess.getExpression());
        isNestedElement = isElement;
        isElement = true;
      }
      if ((stored instanceof IdentifierTree || stored instanceof MemberSelectTree)
          && TreeUtils.elementFromTree(stored) instanceof VariableElement variable
          && (isElement
              || inBody
              || (variable.getKind() != ElementKind.LOCAL_VARIABLE
                  && variable.getKind() != ElementKind.RESOURCE_VARIABLE))) {
        storedValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(value);
        if (isElement) {
          storedElementValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(value);
        }
        if (isNestedElement) {
          // The target is an element of an array that is itself an array element.
          storedNestedElementValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(value);
        }
      }
    }

    /**
     * Records the initializer of a variable in {@link #storedValues}. Does nothing if the variable
     * is of primitive type.
     *
     * @param variable a variable
     * @param initializer the variable's initializer
     */
    private void addStoredValue(VariableElement variable, ExpressionTree initializer) {
      if (!variable.asType().getKind().isPrimitive()) {
        storedValues.computeIfAbsent(variable, k -> new ArrayList<>(1)).add(initializer);
      }
    }

    @Override
    public Void visitCompoundAssignment(CompoundAssignmentTree node, Void aVoid) {
      // The only compound assignment that applies to a reference type is `+=` on a String.  Its
      // result is a fresh String, but a String cannot be modified, so nothing is gained by
      // treating the variable as fresh or as in `sideEffectsOnlyLocals`.
      VariableElement local = localVariable(assignedVariable(node.getVariable()));
      if (local != null && deferredBodyDepth == 0) {
        otherwiseAssigned.add(local);
      }
      if (TreeUtils.isStringCompoundConcatenation(node)) {
        recordStringConversion(node.getExpression());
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
        case POSTFIX_INCREMENT, POSTFIX_DECREMENT, PREFIX_INCREMENT, PREFIX_DECREMENT -> {
          VariableElement local = localVariable(assignedVariable(node.getExpression()));
          if (local != null && deferredBodyDepth == 0) {
            incrementedLocals.add(local);
          }
          recordNonLocalUpdate(node.getExpression(), node);
        }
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
      // The target is normalized as `DisallowedSideEffects.visitUnary` and
      // `DisallowedSideEffects.visitCompoundAssignment` normalize it, so that an update through a
      // cast, as in `((Indexed) o).index++`, is recognized as an update of the object that `o`
      // holds.
      JavaExpression updated = locationFromTree(target, thisType);
      if (!(updated instanceof LocalVariable)) {
        nonLocalUpdates.add(new Store(updated, site));
        if (deferredBodyDepth > 0) {
          deferredStoreSites.add(site);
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
      if (local == null || deferredBodyDepth > 0) {
        return;
      }
      if (local.getKind() == ElementKind.PARAMETER
          || local.getKind() == ElementKind.EXCEPTION_PARAMETER) {
        // A formal parameter also holds the argument, which might be any object.  Likewise, a
        // `catch` parameter also holds the caught exception.
        otherwiseAssigned.add(local);
      }
      assignedValues.computeIfAbsent(local, k -> new ArrayList<>(1)).add(value);
      recordInitialContents(local, value);
      recordProjections(local, value);
      recordPublications(local, value);
      Set<VariableElement> sources = new HashSet<>(2);
      addOpaqueSources(value, sources);
      for (VariableElement source : sources) {
        opaqueAliasPairs.add(IPair.of(local, source));
      }
    }

    /**
     * Records that the object that the given local variable holds is also stored elsewhere, if the
     * given value is an assignment expression that stores a new object somewhere other than in a
     * local variable, as in {@code Node[] a = (this.saved = new Node[1]);}. If the object is stored
     * into pre-existing state, then {@code local} is added to {@link #escaped}. If it is stored
     * into the contents of the object that another local variable holds, as in {@code Node[] a =
     * (h.saved = new Node[1]);}, then the store is recorded as for {@code h.saved = a}. Each branch
     * of a conditional expression, each result of a {@code switch} expression, and the right-hand
     * side of an assignment expression, is examined.
     *
     * <p>If the stored value is not a new object, then nothing need be recorded: {@link
     * #visitAssignment} handles the local variables that supply the value.
     *
     * @param local a local variable
     * @param value a value assigned to {@code local}
     */
    private void recordPublications(VariableElement local, ExpressionTree value) {
      ExpressionTree stripped = TreeUtils.withoutParensOrReferenceCasts(value);
      if (stripped instanceof ConditionalExpressionTree conditional) {
        recordPublications(local, conditional.getTrueExpression());
        recordPublications(local, conditional.getFalseExpression());
      } else if (stripped instanceof SwitchExpressionTree switchExpression) {
        for (ExpressionTree result : switchResults(switchExpression)) {
          recordPublications(local, result);
        }
      } else if (stripped instanceof AssignmentTree assignment) {
        ExpressionTree target = assignment.getVariable();
        if (localVariable(assignedVariable(target)) == null
            && !TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))
            && addPossibleValues(assignment.getExpression(), new ArrayList<>(1), thisType)) {
          VariableElement root = rootLocal(target);
          if (root == null) {
            escaped.add(local);
          } else {
            IPair<VariableElement, VariableElement> pair = IPair.of(root, local);
            contentAliasPairs.add(pair);
            storeAliasPairs.add(pair);
            if (!Objects.equals(root, shallowRootLocal(target))) {
              deepStoreAliasPairs.add(pair);
            }
          }
        }
        recordPublications(local, assignment.getExpression());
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
     * identity(a)}. Such a value might be, or might reach, an object that any of those local
     * variables holds or reaches. Only the {@linkplain #mentionedLocals(Tree, boolean) value
     * sources} are added: not, for example, {@code a} in {@code make(a.length)} or {@code
     * a.staticField}. Nothing is added for a value of primitive type or of an immutable JDK type,
     * nor for a value whose relation to local variables is modeled elsewhere: a local variable (see
     * {@link #addPossibleLocals}), a {@code new} expression, a lambda, or a method reference (see
     * {@link #recordInitialContents}), a read from a local variable's object (see {@link
     * #recordProjections}), or {@code null}. Each branch of a conditional expression, each result
     * of a {@code switch} expression, and the right-hand side of an assignment expression, is
     * examined.
     *
     * <p>If the value is an assignment expression that assigns a new object to a local variable, as
     * in {@code (tmp = new Node[1])}, then that local variable is added too: it is another name for
     * the new object, and the right-hand side mentions no local variable that holds the object.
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
        VariableElement assigned = localVariable(assignedVariable(assignment.getVariable()));
        if (assigned != null
            && addPossibleValues(assignment.getExpression(), new ArrayList<>(1), thisType)) {
          sources.add(assigned);
        }
        addOpaqueSources(assignment.getExpression(), sources);
      } else if (stripped instanceof SwitchExpressionTree switchExpression) {
        for (ExpressionTree result : switchResults(switchExpression)) {
          addOpaqueSources(result, sources);
        }
      } else if (!(stripped instanceof IdentifierTree
              || stripped instanceof NewClassTree
              || stripped instanceof NewArrayTree
              || stripped instanceof LambdaExpressionTree
              || stripped instanceof MemberReferenceTree
              || stripped.getKind() == Tree.Kind.NULL_LITERAL)
          && projectionRoots(stripped) == null) {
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
      } else if (stripped instanceof SwitchExpressionTree switchExpression) {
        for (ExpressionTree result : switchResults(switchExpression)) {
          recordProjections(local, result);
        }
      } else if (!TypesUtils.isImmutableTypeInJdk(TreeUtils.typeOf(stripped))) {
        // A value of primitive type, as `a[0]` is in `Object boxed = a[0];` where `a` is an
        // `int[]`, is boxed into an object that is not in the contents of `a`'s object.
        Set<VariableElement> roots = projectionRoots(stripped);
        if (roots != null) {
          for (VariableElement root : roots) {
            recordProjection(root, local);
          }
        }
      }
    }

    /**
     * Returns the given element if it is a local variable, a try-with-resources resource variable,
     * a pattern binding, a formal parameter, or a {@code catch} parameter, and null otherwise.
     *
     * <p>A formal parameter is treated as a local variable whose initial value, the argument, is
     * unknown; see {@link #record}. Assigning to it, as in {@code p = a;}, makes it an alias of
     * {@code a}, so that a later store through it, as in {@code p[0] = n;}, changes {@code a}'s
     * object. The assignment does not publish {@code a}'s object: no caller can observe the
     * parameter. Likewise, a {@code catch} parameter's initial value, the caught exception, is
     * unknown, though it might be a value that the code being checked throws; see {@link
     * #visitThrow}.
     *
     * @param element an element, or null
     * @return the element if it is a local variable, otherwise null
     */
    private static @Nullable VariableElement localVariable(@Nullable Element element) {
      if (element != null
          && (element.getKind() == ElementKind.LOCAL_VARIABLE
              || element.getKind() == ElementKind.RESOURCE_VARIABLE
              || element.getKind() == ElementKind.BINDING_VARIABLE
              || element.getKind() == ElementKind.PARAMETER
              || element.getKind() == ElementKind.EXCEPTION_PARAMETER)) {
        return (VariableElement) element;
      }
      return null;
    }
  }
}
