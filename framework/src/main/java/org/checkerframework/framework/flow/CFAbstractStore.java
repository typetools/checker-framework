package org.checkerframework.framework.flow;

import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.EnsuresNonNullIf;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.visualize.CFGVisualizer;
import org.checkerframework.dataflow.cfg.visualize.StringCFGVisualizer;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ArrayCreation;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.IteratedCollectionElement;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.framework.qual.MonotonicQualifier;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeFactory.AnnotationWithMetaAnnotation;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.MapsP;
import org.plumelib.util.ToStringComparator;
import org.plumelib.util.UniqueId;

/**
 * A store for the Checker Framework analysis. It tracks the annotations of memory locations such as
 * local variables and fields.
 *
 * <p>When adding a new field to track values for a code construct (similar to {@code
 * localVariableValues} and {@code thisValue}), it is important to review all constructors and
 * methods in this class for locations where the new field must be handled (such as the copy
 * constructor and {@code clearValue}), as well as all constructors/methods in subclasses of {@code
 * CFAbstractStore}. Note that this includes not only overridden methods in the subclasses, but new
 * methods in the subclasses as well. Also check if
 * BaseTypeVisitor#getJavaExpressionContextFromNode(Node) needs to be updated. Failing to do so
 * might result in silent failures that are time-consuming to debug.
 */
// TODO: Split this class into two parts: one that is reusable generally and
// one that is specific to the Checker Framework.
public abstract class CFAbstractStore<V extends CFAbstractValue<V>, S extends CFAbstractStore<V, S>>
    implements Store<S>, UniqueId {

  /** The analysis class this store belongs to. */
  protected final CFAbstractAnalysis<V, S, ?> analysis;

  /** Information collected about local variables (including method parameters). */
  protected final Map<LocalVariable, V> localVariableValues;

  /** Information collected about iterated collection elements. */
  protected final Map<IteratedCollectionElement, V> iteratedCollectionElements;

  /** Information collected about the current object. */
  protected @Nullable V thisValue;

  /** Information collected about fields, using the internal representation {@link FieldAccess}. */
  protected Map<FieldAccess, V> fieldValues;

  /**
   * Returns information about fields. Clients should not side-effect the returned value, which is
   * aliased to internal state.
   *
   * @return information about fields
   */
  public Map<FieldAccess, V> getFieldValues() {
    return fieldValues;
  }

  /**
   * Information collected about array elements, using the internal representation {@link
   * ArrayAccess}.
   */
  protected final Map<ArrayAccess, V> arrayValues;

  /**
   * Information collected about the expressions to which method calls evaluate, using the internal
   * representation {@link MethodCall}.
   */
  protected final Map<MethodCall, V> methodCallExpressions;

  /**
   * Information collected about <i>classname</i>.class values, using the internal representation
   * {@link ClassName}.
   */
  protected final Map<ClassName, V> classValues;

  /**
   * True if the analysis should use sequential Java semantics (i.e., assume that only one thread is
   * running at all times).
   */
  protected final boolean sequentialSemantics;

  /** The unique ID for the next-created object. */
  private static final AtomicLong nextUid = new AtomicLong(0);

  /** The unique ID of this object. */
  private final transient long uid = nextUid.getAndIncrement();

  @Override
  public long getUid() {
    return uid;
  }

  /* --------------------------------------------------------- */
  /* Initialization */
  /* --------------------------------------------------------- */

  /**
   * Creates a new CFAbstractStore.
   *
   * @param analysis the analysis class this store belongs to
   * @param sequentialSemantics true if the analysis should use sequential Java semantics
   */
  protected CFAbstractStore(CFAbstractAnalysis<V, S, ?> analysis, boolean sequentialSemantics) {
    this.analysis = analysis;
    this.localVariableValues = new HashMap<>();
    this.iteratedCollectionElements = new HashMap<>();
    this.thisValue = null;
    this.fieldValues = new HashMap<>();
    this.methodCallExpressions = new HashMap<>();
    this.arrayValues = new HashMap<>();
    this.classValues = new HashMap<>();
    this.sequentialSemantics = sequentialSemantics;
  }

  /**
   * Copy constructor.
   *
   * @param other a CFAbstractStore to copy into this
   */
  protected CFAbstractStore(CFAbstractStore<V, S> other) {
    this.analysis = other.analysis;
    this.localVariableValues = new HashMap<>(other.localVariableValues);
    this.iteratedCollectionElements = new HashMap<>(other.iteratedCollectionElements);
    this.thisValue = other.thisValue;
    this.fieldValues = new HashMap<>(other.fieldValues);
    this.methodCallExpressions = new HashMap<>(other.methodCallExpressions);
    this.arrayValues = new HashMap<>(other.arrayValues);
    this.classValues = new HashMap<>(other.classValues);
    this.sequentialSemantics = other.sequentialSemantics;
  }

  /**
   * Sets the abstract value of a method parameter (only adds the information to the store, does not
   * remove any other knowledge). Any previous information is erased; this method should only be
   * used to initialize the abstract value.
   */
  public void initializeMethodParameter(LocalVariableNode p, @Nullable V value) {
    if (value != null) {
      localVariableValues.put(new LocalVariable(p.getElement()), value);
    }
  }

  /**
   * Sets the value of the current object. Any previous information is erased; this method should
   * only be used to initialize the value.
   */
  public void initializeThisValue(AnnotationMirror a, TypeMirror underlyingType) {
    if (a != null) {
      thisValue = analysis.createSingleAnnotationValue(a, underlyingType);
    }
  }

  /* --------------------------------------------------------- */
  /* Handling of fields */
  /* --------------------------------------------------------- */

  /**
   * Removes any information that might not be valid any more after a method call, and adds
   * information guaranteed by the method.
   *
   * <ol>
   *   <li>If the method is side-effect-free (as determined by {@link
   *       AnnotatedTypeFactory#isSideEffectFree}), then no information needs to be removed.
   *   <li>Otherwise, all information about field accesses {@code a.f} needs to be removed, except
   *       if the method cannot modify {@code a.f}. This unmodifiability property holds if {@code a}
   *       is a local variable or {@code this}, and {@code f} is final, or if {@code a.f} has a
   *       {@link MonotonicQualifier} in the current store. Subclasses can change this behavior by
   *       overriding {@link #newFieldValueAfterMethodCall(FieldAccess, GenericAnnotatedTypeFactory,
   *       CFAbstractValue)}.
   *   <li>Furthermore, if the field has a monotonic annotation, then its information can also be
   *       kept.
   * </ol>
   *
   * Furthermore, if the method is deterministic, we store its result {@code val} in the store.
   *
   * @param methodInvocationNode method whose information is being updated
   * @param val abstract value of the method call, or null to store no value for the method call
   */
  public void updateForMethodCall(MethodInvocationNode methodInvocationNode, @Nullable V val) {
    ExecutableElement method = methodInvocationNode.getTarget().getMethod();

    @SuppressWarnings("unchecked")
    GenericAnnotatedTypeFactory<V, S, ?, ?> atypeFactory = analysis.atypeFactory;

    // Case 1: If the method is side-effect-free, then no information needs to be removed.
    if (!atypeFactory.isSideEffectFree(method)) {
      boolean sideEffectsUnrefineAliases = atypeFactory.sideEffectsUnrefineAliases;
      Node receiver = methodInvocationNode.getTarget().getReceiver();

      boolean hasDoesNotUnrefineReceiver = atypeFactory.hasDoesNotUnrefineReceiver(method);
      // This is an expression that is exempted from unrefinement, or null if no expression is
      // exempted.
      @Nullable JavaExpression unrefinableReceiverJe =
          hasDoesNotUnrefineReceiver ? JavaExpression.fromNode(receiver) : null;

      @Nullable List<JavaExpression> seOnlyExpressions =
          analysis.getSideEffectsOnlyExpressions(methodInvocationNode);

      // TODO: Also remove if any element/argument to the annotation is not
      // isUnmodifiableByOtherCode.  Example: @KeyFor("valueThatCanBeMutated").

      // Update local variables and iterated collection elements.
      if (sideEffectsUnrefineAliases) {
        localVariableValues
            .entrySet()
            .removeIf(e -> isSideEffected(e.getKey(), unrefinableReceiverJe, seOnlyExpressions));
        iteratedCollectionElements
            .entrySet()
            .removeIf(e -> isSideEffected(e.getKey(), unrefinableReceiverJe, seOnlyExpressions));
      }

      // Update this value.
      // `thisValue` is the abstract value of the expression `this`.  A callee with a
      // `@SideEffectsOnly` annotation can change it only if the annotation lists `this` itself or
      // an
      // expression that might denote the same object.
      // (At call site `x.m()`, the callee's `this` corresponds to `x`.)
      if (sideEffectsUnrefineAliases
          && thisValue != null
          && (seOnlyExpressions == null
              || seOnlyExpressions.stream().anyMatch(je -> je instanceof ThisReference)
              || mightDenoteSideEffectedObject(
                  new ThisReference(thisValue.getUnderlyingType()),
                  unrefinableReceiverJe,
                  seOnlyExpressions))
          && !(unrefinableReceiverJe instanceof ThisReference)
          && !(unrefinableReceiverJe instanceof SuperReference)) {
        thisValue = null;
      }

      // Update field values.
      if (sideEffectsUnrefineAliases) {
        fieldValues
            .entrySet()
            .removeIf(e -> isSideEffected(e.getKey(), unrefinableReceiverJe, seOnlyExpressions));
      } else {
        // Case 2 (unassignable fields) and case 3 (monotonic fields).
        updateFieldValuesForMethodCall(atypeFactory, unrefinableReceiverJe, seOnlyExpressions);
      }

      // Update array values.
      Iterator<Map.Entry<ArrayAccess, V>> arrayValuesIterator = arrayValues.entrySet().iterator();
      while (arrayValuesIterator.hasNext()) {
        Map.Entry<ArrayAccess, V> entry = arrayValuesIterator.next();
        if (isSideEffected(entry.getKey(), unrefinableReceiverJe, seOnlyExpressions)) {
          V newValue =
              sideEffectsUnrefineAliases
                  ? null
                  : newValueAfterPossibleAssignment(entry.getKey(), entry.getValue());
          if (newValue == null) {
            arrayValuesIterator.remove();
          } else {
            entry.setValue(newValue);
          }
        }
      }

      // Update information about method calls.
      methodCallExpressions
          .entrySet()
          .removeIf(e -> isSideEffected(e.getKey(), unrefinableReceiverJe, seOnlyExpressions));
    }

    // Store information about method calls if possible.
    JavaExpression methodCall = JavaExpression.fromNode(methodInvocationNode);
    replaceValue(methodCall, val);
  }

  /**
   * Returns true if a method call might change the abstract value of the given expression, so its
   * refinement should be discarded.
   *
   * <p>When {@code sideEffectsOnlyExpressions} is non-null (the method has a
   * {@code @SideEffectsOnly} annotation), {@code expr} is side-effected only if {@link
   * #mayChangeValue} holds of it and one of those expressions, or if side effects unrefine aliases
   * and {@link #mightDenoteSideEffectedObject} holds of it and those expressions. Those expressions
   * use {@code this} rather than {@code super}, so this method first replaces every {@code super}
   * in {@code expr} by {@code this}; for example, it compares a stored {@code super.f} as {@code
   * this.f}. It treats accesses of a static field through different qualifiers as the same
   * expression. This is the counterpart of the exact-equality test used at the declaration site in
   * {@code DisallowedSideEffects}, which checks what the method body actually modifies.
   *
   * <p>Some side effects are ignored: {@code notSideEffectedExpression} is treated as if it cannot
   * change. Concretely, the implementation evaluates to false if {@code expr} is strictly equal to
   * {@code notSideEffectedExpression}.
   *
   * <p>An {@link IteratedCollectionElement} is side-effected exactly when its {@link
   * IteratedCollectionElement#reference reference} is, such as the loop variable {@code o} in
   * {@code for (Object o : list)}.
   *
   * @param expr an expression
   * @param notSideEffectedExpression an expression that is never considered to be side-effected, or
   *     null
   * @param sideEffectsOnlyExpressions if non-null, only these expressions (and expressions whose
   *     value they might change) are considered to be side-effected
   * @return true if the abstract value of the expression might have changed
   */
  private boolean isSideEffected(
      JavaExpression expr,
      @Nullable JavaExpression notSideEffectedExpression,
      @Nullable List<JavaExpression> sideEffectsOnlyExpressions) {
    if (expr instanceof IteratedCollectionElement ice) {
      return isSideEffected(ice.reference, notSideEffectedExpression, sideEffectsOnlyExpressions);
    }
    if (!expr.isModifiableByOtherCode()) {
      return false;
    }
    if (notSideEffectedExpression != null && expr.equals(notSideEffectedExpression)) {
      return false;
    }
    if (sideEffectsOnlyExpressions != null) {
      return sideEffectsOnlyMayChangeValue(analysis, expr, sideEffectsOnlyExpressions)
          || (analysis.atypeFactory.sideEffectsUnrefineAliases
              && mightDenoteSideEffectedObject(
                  expr, notSideEffectedExpression, sideEffectsOnlyExpressions));
    }
    return true;
  }

  /**
   * Returns true if a call that side-effects only the given expressions might modify the object
   * that {@code expr} denotes, because that object might be the same object as one of those
   * expressions, or might be reached from such an object through final instance fields (see {@link
   * #mayBeReachedFromAlias}).
   *
   * <p>Such a call does not change which object {@code expr} denotes, so this matters only if
   * {@link GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases} is true. For example, after a
   * call that clears the list {@code list}, a local variable {@code alias} that might hold the same
   * list is no longer known to hold a non-empty list.
   *
   * @param expr an expression
   * @param notSideEffectedExpression an expression whose object's type qualifiers the call does not
   *     change, or null
   * @param sideEffectsOnlyExpressions the expressions that the call might side-effect
   * @return true if the call might modify the object that {@code expr} denotes
   */
  private boolean mightDenoteSideEffectedObject(
      JavaExpression expr,
      @Nullable JavaExpression notSideEffectedExpression,
      List<JavaExpression> sideEffectsOnlyExpressions) {
    if (!denotesModifiableObject(expr)) {
      return false;
    }
    JavaExpression exprWithThis = JavaExpression.superToThis(expr);
    // The side-effected expressions use `this` rather than `super`, but the receiver of a call
    // `super.m()` is `super`.
    JavaExpression notSideEffectedWithThis =
        notSideEffectedExpression == null
            ? null
            : JavaExpression.superToThis(notSideEffectedExpression);
    for (JavaExpression seOnly : sideEffectsOnlyExpressions) {
      if (!seOnly.equals(notSideEffectedWithThis)
          && denotesModifiableObject(seOnly)
          && mayBeReachedFromAlias(analysis, exprWithThis, seOnly)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if a call that side-effects only the given expressions (the viewpoint-adapted
   * expressions of a {@code @SideEffectsOnly} annotation; see {@link
   * CFAbstractAnalysis#getSideEffectsOnlyExpressions}) might change the value of {@code expr}: that
   * is, if {@link #mayChangeValue} holds of {@code expr} and one of those expressions. This is the
   * test that {@link #isSideEffected} uses for a call to a {@code @SideEffectsOnly} method.
   *
   * <p>For an expression that the call passes as a field or array element that the call cannot
   * reassign (see {@link #sideEffectsOnlyContentsOfLocation}), this method instead uses {@link
   * #sideEffectedContentsMayChangeValue}, which is more precise.
   *
   * <p>This method treats accesses of a static field through different qualifiers as the same
   * expression.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression
   * @param sideEffectsOnlyExpressions the expressions that a call might side-effect
   * @return true if modifying {@code sideEffectsOnlyExpressions}, or anything reached through them,
   *     might change the value of {@code expr}
   */
  static boolean sideEffectsOnlyMayChangeValue(
      CFAbstractAnalysis<?, ?, ?> analysis,
      JavaExpression expr,
      List<JavaExpression> sideEffectsOnlyExpressions) {
    // The side-effected expressions use `this` rather than `super` (see
    // `CFAbstractAnalysis.getSideEffectsOnlyExpressions`), but a stored expression such as
    // `super.f` might use `super`.  The rewritten expression still refers to the same field or
    // method as `expr` does, so `super.f` does not match a side-effected `this.f` that names a
    // field that hides `f`.
    JavaExpression exprWithThis = JavaExpression.superToThis(expr);
    if (sideEffectsOnlyExpressions.stream()
        .anyMatch(seOnly ->
            sideEffectsOnlyContentsOfLocation(analysis, seOnly)
                ? sideEffectedContentsMayChangeValue(analysis, exprWithThis, seOnly)
                : mayChangeValue(analysis, exprWithThis, seOnly))) {
      return true;
    }
    // `mayChangeValue` compares some expressions syntactically, but `A.f` and `B.f` denote the same
    // location if the classes `A` and `B` inherit the static field `f`.  So also compare the
    // expressions with each static field qualified by its declaring class.  The comparison above
    // is necessary too:  only it relates the static call `A.m(x)` to a side-effected `A.f`.
    JavaExpression exprWithDeclaringClass =
        JavaExpression.qualifyStaticFieldsByDeclaringClass(exprWithThis, analysis.getTypes());
    return sideEffectsOnlyExpressions.stream()
        .anyMatch(seOnly -> {
          JavaExpression seOnlyWithDeclaringClass =
              JavaExpression.qualifyStaticFieldsByDeclaringClass(seOnly, analysis.getTypes());
          // Pass `seOnly` itself to `sideEffectsOnlyContentsOfLocation`, which looks it up by
          // identity (see `CFAbstractAnalysis.designatesSideEffectedObject`).
          return sideEffectsOnlyContentsOfLocation(analysis, seOnly)
              ? sideEffectedContentsMayChangeValue(
                  analysis, exprWithDeclaringClass, seOnlyWithDeclaringClass)
              : mayChangeValue(analysis, exprWithDeclaringClass, seOnlyWithDeclaringClass);
        });
  }

  /**
   * Returns true if {@code seOnlyExpr} is a field access or an array access, and a call that
   * side-effects it might modify the object that the location holds but cannot reassign any
   * location that holds the object. That is the case if {@code seOnlyExpr} designates an object
   * rather than a location (see {@link CFAbstractAnalysis#designatesSideEffectedObject}), and the
   * object reaches no other mutable object through which the call might reassign the location. For
   * example, a call {@code touch(rows[0])} to a method that is annotated as
   * {@code @SideEffectsOnly("#1")} does not reassign {@code rows[0]} if {@code rows} is an {@code
   * int[][]}.
   *
   * <p>Returns false if side effects unrefine aliases (see {@link
   * GenericAnnotatedTypeFactory#sideEffectsUnrefineAliases}), because then modifying an object
   * might change the abstract value of a location that holds it, even if the location is not
   * reassigned.
   *
   * @param analysis the analysis
   * @param seOnlyExpr an expression that a call side-effects
   * @return true if {@code seOnlyExpr} is a field access or an array access, and the call modifies
   *     only the object that it holds
   */
  private static boolean sideEffectsOnlyContentsOfLocation(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression seOnlyExpr) {
    if (!(seOnlyExpr instanceof FieldAccess || seOnlyExpr instanceof ArrayAccess)
        || analysis.atypeFactory.sideEffectsUnrefineAliases
        || !analysis.designatesSideEffectedObject(seOnlyExpr)) {
      return false;
    }
    CFAbstractTransfer<?, ?, ?> transfer = analysis.getTransferFunction();
    return transfer != null && transfer.reachesNoOtherMutableObject(seOnlyExpr.getType());
  }

  /**
   * Returns true if modifying the object that {@code seOnlyExpr} denotes, without modifying any
   * other object, might change the value of {@code expr}. Unlike {@link #mayChangeValue}, this
   * method accounts for the fact that the location that {@code seOnlyExpr} denotes is not
   * reassigned. For example, if {@code seOnlyExpr} is {@code b[0]}, which holds an {@code int[]},
   * this method returns false for {@code a[0]} and for {@code b[0]}, but true for {@code a[0][1]},
   * because {@code a[0]} might be the same array as {@code b[0]}.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr a field access or an array access for which {@link
   *     #sideEffectsOnlyContentsOfLocation} returns true, possibly with its static fields qualified
   *     by their declaring classes
   * @return true if modifying only the object that {@code seOnlyExpr} denotes might change the
   *     value of {@code expr}
   */
  private static boolean sideEffectedContentsMayChangeValue(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    if (expr instanceof FieldAccess fieldAccess) {
      if (fieldAccess.isStatic()) {
        // A static field is not part of any object.
        return false;
      }
      JavaExpression receiver = fieldAccess.getReceiver();
      return (!fieldAccess.isFinal() && mayBeReachedFromAlias(analysis, receiver, seOnlyExpr))
          || sideEffectedContentsMayChangeValue(analysis, receiver, seOnlyExpr);
    } else if (expr instanceof ArrayAccess arrayAccess) {
      JavaExpression array = arrayAccess.getArray();
      return mayBeReachedFromAlias(analysis, array, seOnlyExpr)
          || sideEffectedContentsMayChangeValue(analysis, array, seOnlyExpr)
          || sideEffectedContentsMayChangeValue(analysis, arrayAccess.getIndex(), seOnlyExpr);
    } else {
      // This is conservative for an expression such as a method call that contains `seOnlyExpr`.
      return mayChangeValue(analysis, expr, seOnlyExpr);
    }
  }

  /**
   * Returns true if a call that side-effects the given expression, which designates an object (see
   * {@link CFAbstractAnalysis#designatesSideEffectedObject}), might write the field or array
   * element that {@code location} denotes. The call might write a field or element of the object
   * that {@code seOnlyExpr} denotes or of an object reached through it, so this method returns true
   * if the object that holds {@code location} (the receiver of a field access, or the array of an
   * array access) might be such an object.
   *
   * <p>Unlike {@link #sideEffectsOnlyMayChangeValue}, this method does not consider the location
   * that holds the object that {@code seOnlyExpr} denotes to be written. For example, a call {@code
   * touch(h.box)} to a method that is annotated as {@code @SideEffectsOnly("#1")} might write
   * {@code h.box.value}, but it does not reassign {@code h.box} unless {@code h} might be reached
   * through {@code h.box}.
   *
   * <p>This method determines whether the holder might be reached through {@code seOnlyExpr} only
   * syntactically, through aliasing, and through final fields (see {@link #mayChangeValue} and
   * {@link #mayBeReachedFromAlias}). It does not account for an object that is reached through a
   * non-final field of the object that {@code seOnlyExpr} denotes: for example, {@code h.box} might
   * have a field that refers back to {@code h}, even if no object is both of the type of {@code h}
   * and of the type of {@code h.box}. Therefore, a caller should use this method only when that
   * object reaches no mutable object other than itself, such as an {@code int[]}.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param location a field access or an array access
   * @param seOnlyExpr an expression that a call side-effects and that designates an object
   * @return true if the call might write the location that {@code location} denotes
   */
  static boolean sideEffectedObjectMayHoldLocation(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression location, JavaExpression seOnlyExpr) {
    JavaExpression holder;
    // A static field is not part of any object, so it is written only if `seOnlyExpr` is a class
    // name that its receiver contains.
    boolean isStaticField = false;
    if (location instanceof FieldAccess fieldAccess) {
      isStaticField = fieldAccess.isStatic();
      holder = fieldAccess.getReceiver();
    } else if (location instanceof ArrayAccess arrayAccess) {
      holder = arrayAccess.getArray();
    } else {
      throw new BugInCF("Not a field access or an array access: " + location);
    }
    holder = JavaExpression.superToThis(holder);
    boolean seOnlyIsObject = !isStaticField && denotesModifiableObject(seOnlyExpr);
    // `mayChangeValue` determines whether `holder` might be reached through `seOnlyExpr`
    // syntactically or through a non-final field of an alias, and `mayBeReachedFromAlias` whether
    // `holder` itself might be an alias or be reached from one through final fields.  The receiver
    // of a static field is not an object that holds it.
    return mayChangeValue(analysis, holder, seOnlyExpr)
        || (seOnlyIsObject && mayBeReachedFromAlias(analysis, holder, seOnlyExpr));
  }

  /**
   * Returns true if modifying {@code seOnlyExpr}, or anything reached through it, might change the
   * value of {@code expr}.
   *
   * <p>That is the case when {@code expr} contains {@code seOnlyExpr} as a subexpression: modifying
   * {@code x} can change {@code x.f}.
   *
   * <p>It is also the case when {@code expr} contains a method call through which {@code
   * seOnlyExpr} is reached; see {@link #callMayChangeValue}.
   *
   * <p>It is also the case when {@code seOnlyExpr} is an array access and {@code expr} contains an
   * access of an array element that might be the same element; see {@link
   * #containsAliasedArrayAccess}. For example, after a call to a method that is annotated as
   * {@code @SideEffectsOnly("#1[0]")} with argument {@code a}, the refinement of {@code a[i]} is
   * discarded because {@code i} might be 0.
   *
   * <p>It is also the case when {@code seOnlyExpr} is a class name and {@code expr} contains an
   * access of a static field that the class declares, through any qualifier; see {@link
   * #containsStaticFieldOfClass}.
   *
   * <p>It is also the case when {@code seOnlyExpr} is a field access and {@code expr} contains an
   * access of the same field on a receiver that might be the same object; see {@link
   * #containsAliasedFieldAccess}. For example, after a call {@code s.m()} to a method that is
   * annotated as {@code @SideEffectsOnly("this.f")} or {@code @SideEffectsOnly("super.f")}, the
   * side-effected expression is {@code s.f}, and the refinement of {@code this.f} is discarded
   * because {@code s} might be {@code this}.
   *
   * <p>It is also the case when {@code seOnlyExpr} denotes an object, and {@code expr} contains an
   * access of a non-final instance field of, or of an element of, an object that might be the same
   * object as {@code seOnlyExpr}; see {@link #containsAccessOfAlias}. For example, after a call to
   * a method that is annotated as {@code @SideEffectsOnly("#1")} with argument {@code b}, the
   * refinement of {@code a.f} and of {@code a[0]} is discarded because {@code a} might be {@code
   * b}. That holds as well when {@code seOnlyExpr} is a field or array element that the annotation
   * lists as a location, such as {@code this.box}: the call might modify the object that the
   * location holds, not only reassign the location. Likewise for an object that {@code expr}
   * reaches from such an object through final fields, such as the object that {@code a.inner}
   * refers to if {@code inner} is final.
   *
   * <p>This method is unsound for an object that is reached from {@code seOnlyExpr} but that {@code
   * expr} does not access through {@code seOnlyExpr} or through an object that might be the same
   * object as {@code seOnlyExpr}. For example, after {@code c = a.inner}, a call to a method that
   * is annotated as {@code @SideEffectsOnly("#1")} with argument {@code a} might write {@code
   * a.inner.v}, but this method returns false for {@code c.v} and {@code a} when no object is both
   * of the type of {@code c} and of the type of {@code a}. TODO: account for the objects that are
   * reached from {@code seOnlyExpr}. Doing so by types alone would discard nearly every refinement
   * of a field: an object of a non-final class might belong to a subclass that reaches an object of
   * any type, and a method that is annotated as {@code SideEffectsOnly("this")} might write any
   * field of that subclass.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if modifying {@code seOnlyExpr} might change the value of {@code expr}
   */
  private static boolean mayChangeValue(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    return mayChangeValueIgnoringCalls(analysis, expr, seOnlyExpr)
        || callMayChangeValue(analysis, expr, seOnlyExpr);
  }

  /**
   * Returns true if modifying {@code seOnlyExpr}, or anything reached through it, might change the
   * value of {@code expr} in one of the ways that {@link #mayChangeValue} describes, other than by
   * changing the value of a method call within {@code expr} (see {@link #callMayChangeValue}).
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if modifying {@code seOnlyExpr} might change the value of {@code expr}, without
   *     regard to the state that method calls within {@code expr} read
   */
  private static boolean mayChangeValueIgnoringCalls(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    return expr.containsSyntacticEqualJavaExpression(seOnlyExpr)
        || containsStaticFieldOfClass(expr, seOnlyExpr)
        || containsAliasedFieldAccess(analysis, expr, seOnlyExpr)
        || containsAliasedArrayAccess(analysis, expr, seOnlyExpr)
        || containsAccessOfAlias(analysis, expr, seOnlyExpr);
  }

  /**
   * Returns true if {@code seOnlyExpr} is a class name and {@code expr} contains, as a
   * subexpression, an access of a static field that the class declares. An annotation such as
   * {@code @SideEffectsOnly("Base.class")} permits writes to the static fields that {@code Base}
   * declares, which {@code expr} might access through another qualifier, as {@code Child.f} does
   * for a static field {@code f} that {@code Base} declares and {@code Child} inherits. Such an
   * access does not contain {@code Base} syntactically.
   *
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code seOnlyExpr} is a class name and {@code expr} contains an access of a
   *     static field that the class declares
   */
  private static boolean containsStaticFieldOfClass(
      JavaExpression expr, JavaExpression seOnlyExpr) {
    if (!(seOnlyExpr instanceof ClassName)) {
      return false;
    }
    TypeElement seOnlyClass = TypesUtils.getTypeElement(seOnlyExpr.getType());
    if (seOnlyClass == null) {
      return false;
    }
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        if (fieldAccess.isStatic()) {
          TypeElement declaringClass = ElementUtils.enclosingTypeElement(fieldAccess.getField());
          if (declaringClass != null && declaringClass.equals(seOnlyClass)) {
            found[0] = true;
          }
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }
    }.scan(expr, null);
    return found[0];
  }

  /**
   * Returns true if {@code expr} contains, as a subexpression, an access of a non-final instance
   * field whose receiver, or an access of an element of an array that, might be the same object as
   * {@code seOnlyExpr}, as {@link #mayBeSameObject} determines, or might be reached from such an
   * object through final instance fields (see {@link #mayBeReachedFromAlias}). A call that
   * side-effects {@code seOnlyExpr} might write any such field or element.
   *
   * <p>Returns false if {@code seOnlyExpr} does not denote an object: if it has a primitive type,
   * is the null literal (as when the annotation lists a formal parameter and the call passes {@code
   * null}), or is a class name.
   *
   * <p>A field access or an array access that the {@code @SideEffectsOnly} annotation lists as a
   * location, such as {@code this.box}, is treated like any other expression that denotes an
   * object: the annotation permits the call to modify the object that the location holds, as by
   * {@code this.box.v = -1}, and not only to reassign the location (see {@link
   * CFAbstractAnalysis#designatesSideEffectedObject}).
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code expr} contains an access of a non-final field or an element of an object
   *     that might alias {@code seOnlyExpr}
   */
  private static boolean containsAccessOfAlias(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    if (!denotesModifiableObject(seOnlyExpr)) {
      return false;
    }
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        if (!fieldAccess.isStatic()
            && !fieldAccess.isFinal()
            && mayBeReachedFromAlias(analysis, fieldAccess.getReceiver(), seOnlyExpr)) {
          found[0] = true;
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }

      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccess, Void unused) {
        if (mayBeReachedFromAlias(analysis, arrayAccess.getArray(), seOnlyExpr)) {
          found[0] = true;
        }
        return super.visitArrayAccess(arrayAccess, unused);
      }
    }.scan(expr, null);
    return found[0];
  }

  /**
   * Returns true if the object that {@code receiver} denotes might be the same object as {@code
   * seOnlyExpr}, or might be reached from such an object through final instance fields. For
   * example, if {@code inner} is a final field, then {@code b.inner} might be reached from {@code
   * a} when {@code b} might be the same object as {@code a}: the finality of {@code inner} prevents
   * reassigning {@code b.inner}, but not modifying the object that it refers to.
   *
   * <p>The receiver of a non-final field in the chain need not be checked here: {@link
   * #containsAccessOfAlias} checks that field access itself, as a subexpression of the access whose
   * receiver it is.
   *
   * <p>If {@code seOnlyExpr} is an array creation, then the array that it yields is fresh, so it is
   * not the same object as any object that {@code receiver} denotes. But the call might reach, and
   * side-effect, an object that an initializer of the array creation supplies, so this method
   * checks each initializer in place of the array creation (see {@link #mayBeSameObject}). As for
   * any {@code seOnlyExpr} (see {@link #mayChangeValue}), this is unsound for an object that is
   * reached from an initializer, such as the array that {@code h.array} refers to for {@code new
   * Holder[] {h}}, when {@code receiver} does not access it through an object that might be the
   * same object as the initializer.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param receiver the receiver of a field access or the array of an array access
   * @param seOnlyExpr an expression that might be modified
   * @return true if the object that {@code receiver} denotes might be {@code seOnlyExpr} or might
   *     be reached from it through final instance fields
   */
  private static boolean mayBeReachedFromAlias(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression receiver, JavaExpression seOnlyExpr) {
    JavaExpression object = receiver;
    while (true) {
      if (mayBeSameObject(analysis, object, seOnlyExpr)) {
        return true;
      }
      if (object instanceof FieldAccess fieldAccess
          && !fieldAccess.isStatic()
          && fieldAccess.isFinal()) {
        object = fieldAccess.getReceiver();
      } else {
        return false;
      }
    }
  }

  /**
   * Returns true if the object that {@code object} denotes might be the same object as {@code
   * seOnlyExpr}, or (if {@code seOnlyExpr} is an array creation) as an element that the array
   * creation stores in the fresh array. A fresh array is not the same object as any existing
   * object, but a call that side-effects it might modify the objects that its initializers supply.
   *
   * <p>Returns false if {@code object} is an array creation, because each evaluation of it yields a
   * fresh array. A client that cares about the objects that the initializers of {@code object}
   * supply must check them itself.
   *
   * <p>If {@code seOnlyExpr} is an element of an array creation, as in {@code (new Object[]
   * {b})[0]}, then the only existing objects that it might denote are those that the initializers
   * supply, so this method treats {@code seOnlyExpr} like the array creation.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param object an expression that denotes an object
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code object} might be {@code seOnlyExpr} or, for an array creation or an
   *     element of one, one of the array creation's initializers
   */
  private static boolean mayBeSameObject(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression object, JavaExpression seOnlyExpr) {
    if (object instanceof ArrayCreation) {
      return false;
    }
    JavaExpression seOnlyArray =
        seOnlyExpr instanceof ArrayAccess arrayAccess ? arrayAccess.getArray() : seOnlyExpr;
    if (seOnlyArray instanceof ArrayCreation arrayCreation) {
      for (JavaExpression initializer : arrayCreation.getInitializers()) {
        // A class literal, such as `Box.class`, is a `ClassName` whose type is that of its operand
        // (`Box`), but it denotes a `Class` object, which the call cannot modify.
        if (denotesModifiableObject(initializer)
            && mayBeSameObject(analysis, object, initializer)) {
          return true;
        }
      }
      return false;
    }
    return analysis.canAlias(object, seOnlyExpr);
  }

  /**
   * Returns true if {@code seOnlyExpr} is a field access and {@code expr} contains, as a
   * subexpression, an access of the same field (the same element, not merely the same name) whose
   * receiver might be the same object as the receiver of {@code seOnlyExpr}, as {@link
   * CFAbstractAnalysis#canAlias} determines, or that is a static field. Accesses of different
   * fields never match, even if one field hides the other.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code expr} contains an access of the field that {@code seOnlyExpr} accesses,
   *     on a receiver that might alias that of {@code seOnlyExpr}
   */
  private static boolean containsAliasedFieldAccess(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    if (!(seOnlyExpr instanceof FieldAccess seOnlyFieldAccess)) {
      return false;
    }
    VariableElement seOnlyField = seOnlyFieldAccess.getField();
    JavaExpression seOnlyReceiver = seOnlyFieldAccess.getReceiver();
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        // A static field is the same location regardless of the receiver.
        if (fieldAccess.getField().equals(seOnlyField)
            && (fieldAccess.isStatic()
                || analysis.canAlias(fieldAccess.getReceiver(), seOnlyReceiver))) {
          found[0] = true;
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }
    }.scan(expr, null);
    return found[0];
  }

  /**
   * Returns true if {@code seOnlyExpr} is an array access and {@code expr} contains, as a
   * subexpression, an array access that might denote the same element: the two arrays might be the
   * same object, as {@link CFAbstractAnalysis#canAlias} determines, and the two indices are not
   * different literals.
   *
   * <p>An access whose array is an array creation, whether in {@code seOnlyExpr} or in {@code
   * expr}, matches no other access, because a fresh array is not the same object as any existing
   * array. {@link #containsAccessOfAlias} accounts for an existing object that the element of a
   * fresh array in {@code seOnlyExpr} refers to.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code expr} contains an access of an array element that might be the one that
   *     {@code seOnlyExpr} accesses
   */
  private static boolean containsAliasedArrayAccess(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    if (!(seOnlyExpr instanceof ArrayAccess seOnlyArrayAccess)) {
      return false;
    }
    JavaExpression seOnlyArray = seOnlyArrayAccess.getArray();
    if (seOnlyArray instanceof ArrayCreation) {
      return false;
    }
    JavaExpression seOnlyIndex = seOnlyArrayAccess.getIndex();
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccess, Void unused) {
        if (!(arrayAccess.getArray() instanceof ArrayCreation)
            && !areDifferentLiteralIndices(arrayAccess.getIndex(), seOnlyIndex)
            && analysis.canAlias(arrayAccess.getArray(), seOnlyArray)) {
          found[0] = true;
        }
        return super.visitArrayAccess(arrayAccess, unused);
      }
    }.scan(expr, null);
    return found[0];
  }

  /**
   * Returns true if the given array indices are integral or character literals with different
   * numeric values, as {@code 0} and {@code '\1'} are.
   *
   * @param index1 an array index
   * @param index2 an array index
   * @return true if {@code index1} and {@code index2} are integral or character literals with
   *     different numeric values
   */
  private static boolean areDifferentLiteralIndices(JavaExpression index1, JavaExpression index2) {
    Long value1 = literalIndexValue(index1);
    Long value2 = literalIndexValue(index2);
    return value1 != null && value2 != null && !value1.equals(value2);
  }

  /**
   * Returns the numeric value of the given array index if it is an integral or character literal,
   * or null otherwise. For example, the result for {@code '\1'} is 1.
   *
   * @param index an array index
   * @return the numeric value of {@code index} if it is an integral or character literal, or null
   */
  private static @Nullable Long literalIndexValue(JavaExpression index) {
    if (index instanceof ValueLiteral literal) {
      Object value = literal.getValue();
      if (value instanceof Integer
          || value instanceof Long
          || value instanceof Short
          || value instanceof Byte) {
        return ((Number) value).longValue();
      } else if (value instanceof Character c) {
        return (long) c.charValue();
      }
    }
    return null;
  }

  /**
   * Returns true if {@code expr} contains a method call such that modifying {@code seOnlyExpr}
   * might change the method call's value.
   *
   * <p>The value of a call to a {@code @Pure} method depends on the state that the method reads,
   * which no annotation declares; this method approximates the read state by what is reachable from
   * the call's receiver and arguments. If {@code getF()} returns {@code this.f}, then a call to a
   * {@code @SideEffectsOnly("x.f")} method can change the value of {@code x.getF()}, even though
   * {@code x.getF()} does not contain {@code x.f}.
   *
   * <p>The approximation misses state that a call reads but does not reach through its receiver or
   * arguments. Static state is the main such case: the receiver of a static call is a class name,
   * which reaches nothing, so only the arguments contribute. If {@code Util.getField()} returns
   * {@code Other.field}, this method returns false for {@code Util.getField()} and {@code
   * Other.field}, even though a call to a {@code @SideEffectsOnly("Other.field")} method can change
   * the call's value. (For a static call with no modifiable argument, the omission is masked by
   * {@link #isSideEffected}, which returns false before reaching this method because such a call is
   * not {@link JavaExpression#isModifiableByOtherCode}; its refinement survives every call, not
   * just a {@code @SideEffectsOnly} one.)
   *
   * <p>The call need not be {@code expr} itself: the value of {@code x.getF().g} and of {@code
   * x.getArr()[0]} also changes when the value of the call within them does. Such an expression
   * contains no method call as a <em>subexpression</em> in the sense of {@link
   * JavaExpression#containsSyntacticEqualJavaExpression}, because a receiver or array is not
   * compared against {@code seOnlyExpr} but is descended into here.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param expr an expression whose value is stored in a store
   * @param seOnlyExpr an expression that might be modified
   * @return true if modifying {@code seOnlyExpr} might change the value of expr, by changing the
   *     value of a call within {@code expr}
   */
  private static boolean callMayChangeValue(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression expr, JavaExpression seOnlyExpr) {
    if (expr instanceof MethodCall methodCall) {
      if (mayReach(analysis, methodCall.getReceiver(), seOnlyExpr)) {
        return true;
      }
      for (JavaExpression argument : methodCall.getArguments()) {
        if (mayReach(analysis, argument, seOnlyExpr)) {
          return true;
        }
      }
      return false;
    } else if (expr instanceof FieldAccess fieldAccess) {
      return callMayChangeValue(analysis, fieldAccess.getReceiver(), seOnlyExpr);
    } else if (expr instanceof ArrayAccess arrayAccess) {
      return callMayChangeValue(analysis, arrayAccess.getArray(), seOnlyExpr)
          || callMayChangeValue(analysis, arrayAccess.getIndex(), seOnlyExpr);
    } else if (expr instanceof ArrayCreation arrayCreation) {
      for (JavaExpression dimension : arrayCreation.getDimensions()) {
        if (dimension != null && callMayChangeValue(analysis, dimension, seOnlyExpr)) {
          return true;
        }
      }
      for (JavaExpression initializer : arrayCreation.getInitializers()) {
        if (callMayChangeValue(analysis, initializer, seOnlyExpr)) {
          return true;
        }
      }
      return false;
    } else {
      return false;
    }
  }

  /**
   * Returns true if {@code seOnlyExpr} might be reached through {@code input}.
   *
   * <p>That is the case if {@code input} might be the same object as {@code seOnlyExpr} or be
   * reached from it through final instance fields (see {@link #mayBeReachedFromAlias}), even when
   * neither expression contains the other. For example, after a call to a method that is annotated
   * as {@code @SideEffectsOnly("#1")} with argument {@code b}, the refinement of {@code a.get()} is
   * discarded because {@code a} might be {@code b}, and {@code get()} might read a field that the
   * call writes. This does not hold if either object is immutable, such as a {@code String} (see
   * {@link CFAbstractTransfer#isImmutableWithSubtypes}): the call cannot modify an immutable {@code
   * seOnlyExpr}, and the stored call reads no mutable state through an immutable {@code input}. For
   * example, a call that side-effects only a {@code String} {@code otherKey} does not change {@code
   * a.get(key)}, even though {@code key} and {@code otherKey} might be the same object.
   *
   * <p>It is also the case if {@code seOnlyExpr} is a field, an array element, or the result of a
   * method call that is reached from an object that might be the same object as {@code input} (see
   * {@link #isReachedFromAliasOf}). For example, a call that side-effects {@code c.inner} or {@code
   * c.getInner()} might change the value of {@code a.getInnerItem()}, if {@code a} might be {@code
   * c}.
   *
   * <p>If {@code input} is an array creation, then the fresh array is not the same object as {@code
   * seOnlyExpr}, but {@code seOnlyExpr} might be reached through an initializer. For example, after
   * a call that side-effects {@code b}, the refinement of {@code getFirst(new Getter[] {a})} is
   * discarded if {@code a} might be {@code b}.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param input the receiver or an argument of a stored method call
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code seOnlyExpr} might be reached through {@code input}
   */
  private static boolean mayReach(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression input, JavaExpression seOnlyExpr) {
    if (seOnlyExpr.containsSyntacticEqualJavaExpression(input)
        || mayChangeValueIgnoringCalls(analysis, input, seOnlyExpr)) {
      return true;
    }
    if (input instanceof ArrayCreation arrayCreation) {
      // Do not call `callMayChangeValue` on `input`.  It would examine the calls in each
      // initializer, which the recursive call to `mayReach` also does, so the running time would be
      // exponential in the nesting depth of calls to varargs methods.
      for (JavaExpression dimension : arrayCreation.getDimensions()) {
        if (dimension != null && callMayChangeValue(analysis, dimension, seOnlyExpr)) {
          return true;
        }
      }
      for (JavaExpression initializer : arrayCreation.getInitializers()) {
        if (mayReach(analysis, initializer, seOnlyExpr)) {
          return true;
        }
      }
      return false;
    }
    // This handles a nested call such as `x.getA().getB()`, whose receiver is itself a method call.
    if (callMayChangeValue(analysis, input, seOnlyExpr)) {
      return true;
    }
    if (!denotesModifiableObject(input)
        || CFAbstractTransfer.isImmutableWithSubtypes(input.getType())) {
      return false;
    }
    // This does not depend on the type of `seOnlyExpr`, because the call might write the location
    // that `seOnlyExpr` denotes even if the location holds a primitive or an immutable object.
    if (isReachedFromAliasOf(analysis, input, seOnlyExpr)) {
      return true;
    }
    return denotesModifiableObject(seOnlyExpr)
        && !CFAbstractTransfer.isImmutableWithSubtypes(seOnlyExpr.getType())
        && mayBeReachedFromAlias(analysis, input, seOnlyExpr);
  }

  /**
   * Returns true if {@code seOnlyExpr} is an instance field access, an array access, or a method
   * call, and an object through which {@code seOnlyExpr} is reached might be the same object as
   * {@code input}. Such an object is the one that holds the field or element, the receiver or an
   * argument of the method call, or an object through which one of those is reached. For example,
   * if {@code seOnlyExpr} is {@code c.boxes[0]}, this method returns true if {@code input} might be
   * the same object as {@code c.boxes} or as {@code c}. If {@code seOnlyExpr} is {@code
   * c.getInner()}, this method returns true if {@code input} might be the same object as {@code c},
   * because the call might return an object that {@code c} reaches.
   *
   * <p>This method does not test whether {@code input} might be the same object as {@code
   * seOnlyExpr} itself; {@link #mayBeReachedFromAlias} does that.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param input an expression that denotes an object
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code seOnlyExpr} is a field, array element, or method call result that might
   *     be reached from an object that might be the same object as {@code input}
   */
  private static boolean isReachedFromAliasOf(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression input, JavaExpression seOnlyExpr) {
    if (seOnlyExpr instanceof FieldAccess fieldAccess) {
      return !fieldAccess.isStatic()
          && isOrIsReachedFromAliasOf(analysis, input, fieldAccess.getReceiver());
    } else if (seOnlyExpr instanceof ArrayAccess arrayAccess) {
      return isOrIsReachedFromAliasOf(analysis, input, arrayAccess.getArray());
    } else if (seOnlyExpr instanceof MethodCall methodCall) {
      if (isOrIsReachedFromAliasOf(analysis, input, methodCall.getReceiver())) {
        return true;
      }
      for (JavaExpression argument : methodCall.getArguments()) {
        if (isOrIsReachedFromAliasOf(analysis, input, argument)) {
          return true;
        }
      }
      return false;
    } else {
      return false;
    }
  }

  /**
   * Returns true if {@code source} might be the same object as {@code input}, or might be reached
   * from an object that might be the same object as {@code input} (see {@link
   * #isReachedFromAliasOf}). Returns false if {@code source} is a class name, such as the receiver
   * of a static method call, or is null or a primitive value.
   *
   * @param analysis the analysis, which determines which expressions can alias
   * @param input an expression that denotes an object
   * @param source an expression through which a side-effected expression is reached
   * @return true if {@code source} might be, or might be reached from, the same object as {@code
   *     input}
   */
  private static boolean isOrIsReachedFromAliasOf(
      CFAbstractAnalysis<?, ?, ?> analysis, JavaExpression input, JavaExpression source) {
    return denotesModifiableObject(source)
        && (mayBeSameObject(analysis, input, source)
            || isReachedFromAliasOf(analysis, input, source));
  }

  /**
   * Returns true if {@code expr} might denote an object that a call can modify: that is, if it does
   * not have a primitive type, is not the null literal, and is not a class name. A class name, such
   * as the receiver of a static call or a class literal such as {@code Box.class}, has the type of
   * the class it names, but it denotes no object that a call can modify.
   *
   * @param expr an expression
   * @return true if {@code expr} might denote an object that a call can modify
   */
  private static boolean denotesModifiableObject(JavaExpression expr) {
    TypeKind kind = expr.getType().getKind();
    return !kind.isPrimitive() && kind != TypeKind.NULL && !(expr instanceof ClassName);
  }

  /**
   * Returns the new value of a field after a method call, or {@code null} if the field should be
   * removed from the store.
   *
   * <p>In this default implementation, the field's value is preserved if it is either not
   * assignable (see {@link FieldAccess#isAssignableByOtherCode()}) or has a monotonic qualifier
   * (see {@link #newMonotonicFieldValueAfterMethodCall(FieldAccess, GenericAnnotatedTypeFactory,
   * CFAbstractValue)}). Otherwise, it is removed from the store.
   *
   * @param fieldAccess the field whose value to update
   * @param atypeFactory AnnotatedTypeFactory of the associated checker
   * @param value the field's value before the method call
   * @return the field's value after the method call, or {@code null} if the field should be removed
   *     from the store
   */
  protected @Nullable V newFieldValueAfterMethodCall(
      FieldAccess fieldAccess, GenericAnnotatedTypeFactory<V, S, ?, ?> atypeFactory, V value) {
    // Handle unassignable fields.
    if (!fieldAccess.isAssignableByOtherCode()) {
      return value;
    }

    // Handle fields with monotonic annotations.
    return newMonotonicFieldValueAfterMethodCall(fieldAccess, atypeFactory, value);
  }

  /**
   * Returns the value of {@code expr} after a side effect that might or might not assign {@code
   * expr} or a part of it, or {@code null} if {@code expr} should be removed from the store. An
   * example is the value of {@code a[0]} after the assignment {@code b[i] = x} or after a method
   * call.
   *
   * <p>This default implementation returns {@code null}.
   *
   * @param expr a field access or an array access
   * @param value the value of {@code expr} before the side effect
   * @return the value of {@code expr} after the side effect, or {@code null} if {@code expr} should
   *     be removed from the store
   */
  protected @Nullable V newValueAfterPossibleAssignment(JavaExpression expr, V value) {
    return null;
  }

  /**
   * Updates or removes a store entry after an assignment to {@code assigned} that might change the
   * value of the entry's expression. If the expression contains {@code assigned}, as {@code a[0].f}
   * contains {@code a[0]}, then the assignment does change what the expression denotes, so this
   * method removes the entry. Accesses of a static field through different qualifiers are the same
   * expression for this purpose. Otherwise, this method uses {@link
   * #newValueAfterPossibleAssignment}.
   *
   * @param <E> the type of the entry's expression
   * @param entry an entry for a field access or an array access
   * @param iterator the iterator that most recently returned {@code entry}
   * @param assigned the target of the assignment
   */
  private <E extends JavaExpression> void updateOrRemove(
      Map.Entry<E, V> entry, Iterator<Map.Entry<E, V>> iterator, JavaExpression assigned) {
    E expr = entry.getKey();
    // `A.f` and `B.f` denote the same location if the classes `A` and `B` inherit the static field
    // `f`, so compare the expressions with each static field qualified by its declaring class.
    JavaExpression exprWithDeclaringClass =
        JavaExpression.qualifyStaticFieldsByDeclaringClass(expr, analysis.getTypes());
    JavaExpression assignedWithDeclaringClass =
        JavaExpression.qualifyStaticFieldsByDeclaringClass(assigned, analysis.getTypes());
    V newValue =
        exprWithDeclaringClass.containsSyntacticEqualJavaExpression(assignedWithDeclaringClass)
            ? null
            : newValueAfterPossibleAssignment(expr, entry.getValue());
    if (newValue == null) {
      iterator.remove();
    } else {
      entry.setValue(newValue);
    }
  }

  /**
   * Computes the value of a field whose declaration has a monotonic annotation, or returns {@code
   * null} if the field has no monotonic annotation.
   *
   * <p>Used by {@link #newFieldValueAfterMethodCall(FieldAccess, GenericAnnotatedTypeFactory,
   * CFAbstractValue)} to handle fields with monotonic annotations.
   *
   * @param fieldAccess the field whose value to compute
   * @param atypeFactory AnnotatedTypeFactory of the associated checker
   * @param value the field's value before the method call
   * @return the field's value after the method call, or {@code null} if the field has no monotonic
   *     annotation
   */
  protected V newMonotonicFieldValueAfterMethodCall(
      FieldAccess fieldAccess, GenericAnnotatedTypeFactory<V, S, ?, ?> atypeFactory, V value) {

    // case 3: the field has a monotonic annotation
    if (atypeFactory.getSupportedMonotonicTypeQualifiers().isEmpty()) {
      return null;
    }

    List<AnnotationWithMetaAnnotation> fieldAnnotationPairs =
        atypeFactory.getAnnotationWithMetaAnnotation(
            fieldAccess.getField(), MonotonicQualifier.class);
    List<AnnotationMirror> metaAnnotations =
        CollectionsP.withoutDuplicates(
            CollectionsP.mapList(
                AnnotationWithMetaAnnotation::metaAnnotation, fieldAnnotationPairs));
    List<AnnotationMirror> monotonicAnnotations = new ArrayList<>(metaAnnotations.size());
    for (AnnotationMirror metaAnnotation : metaAnnotations) {
      @SuppressWarnings("deprecation") // permitted for use in the framework
      Name annoName = AnnotationUtils.getElementValueClassName(metaAnnotation, "value", false);
      monotonicAnnotations.add(
          AnnotationBuilder.fromName(atypeFactory.getElementUtils(), annoName));
    }
    Collection<AnnotationMirror> valueAnnos = value.getAnnotations();
    V newValue = null;
    for (AnnotationMirror monotonicAnnotation : monotonicAnnotations) {
      // Make sure the target annotation is present.
      if (AnnotationUtils.containsSame(valueAnnos, monotonicAnnotation)) {
        newValue =
            analysis
                .createSingleAnnotationValue(monotonicAnnotation, value.getUnderlyingType())
                .mostSpecific(newValue, null);
      }
    }
    return newValue;
  }

  /**
   * Helper for {@link #updateForMethodCall(MethodInvocationNode, CFAbstractValue)}. Removes any
   * information about field values that might not be valid any more after a method call, and adds
   * information guaranteed by the method.
   *
   * <p>More specifically, removes all information about fields except for unassignable fields and
   * fields that have a monotonic annotation.
   *
   * <p>A non-null {@code sideEffectsOnlyExpressions} indicates that the invoked method has limited
   * side effects. In this case, removes information for fields that appear in the list of
   * side-effected expressions.
   *
   * @param atypeFactory AnnotatedTypeFactory of the associated checker
   * @param unrefinableReceiverJe if non-null, the receiver, which should not be unrefined
   * @param sideEffectsOnlyExpressions the expressions that are side-effected by a method call
   */
  private void updateFieldValuesForMethodCall(
      GenericAnnotatedTypeFactory<V, S, ?, ?> atypeFactory,
      @Nullable JavaExpression unrefinableReceiverJe,
      @Nullable List<JavaExpression> sideEffectsOnlyExpressions) {
    Map<FieldAccess, V> newFieldValues = new HashMap<>(MapsP.mapCapacity(fieldValues));
    for (Map.Entry<FieldAccess, V> e : fieldValues.entrySet()) {
      FieldAccess fieldAccess = e.getKey();
      V previousValue = e.getValue();

      if (!isSideEffected(fieldAccess, unrefinableReceiverJe, sideEffectsOnlyExpressions)) {
        // If the field hasn't been side-effected, there is no need to compute a new value for it.
        // For unmodifiable fields, this is safe because they are not assignable by other code.
        // For the exempt receiver, skipping recomputation is necessary to preserve its value.
        newFieldValues.put(fieldAccess, previousValue);
      } else {
        V newValue = newFieldValueAfterMethodCall(fieldAccess, atypeFactory, previousValue);
        if (newValue != null) {
          // Keep information for all hierarchies where we had a monotonic annotation.
          newFieldValues.put(fieldAccess, newValue);
        }
      }
    }
    fieldValues = newFieldValues;
  }

  /**
   * Adds the annotation {@code a} for the expression {@code expr} (correctly deciding where to
   * store the information depending on the type of the expression {@code expr}).
   *
   * <p>This method does not take care of removing other information that might be influenced by
   * changes to certain parts of the state.
   *
   * <p>If there is already a value {@code v} present for {@code expr}, then this method inserts the
   * greatest lower bound of {@code v} and {@code a}. However, if the only common subtype of the two
   * is the bottom qualifier, then this method inserts the result of {@link
   * QualifierHierarchy#combineFacts}, which by default is the old qualifier. Note that this happens
   * per hierarchy, and if the store already contains information about a hierarchy other than
   * {@code a}'s hierarchy, that information is preserved.
   *
   * <p>If {@code expr} is nondeterministic, this method does not insert {@code a} into the store.
   *
   * @param expr an expression
   * @param a an annotation for the expression
   */
  public void insertValue(JavaExpression expr, AnnotationMirror a) {
    insertValue(expr, analysis.createSingleAnnotationValue(a, expr.getType()));
  }

  /**
   * Like {@link #insertValue(JavaExpression, AnnotationMirror)}, but permits nondeterministic
   * expressions to be stored.
   *
   * <p>For an explanation of when to permit nondeterministic expressions, see {@link
   * #insertValuePermitNondeterministic(JavaExpression, CFAbstractValue)}.
   *
   * @param expr an expression
   * @param a an annotation for the expression
   */
  public void insertValuePermitNondeterministic(JavaExpression expr, AnnotationMirror a) {
    insertValuePermitNondeterministic(
        expr, analysis.createSingleAnnotationValue(a, expr.getType()));
  }

  /**
   * Adds the annotation {@code newAnno} for the expression {@code expr} (correctly deciding where
   * to store the information depending on the type of the expression {@code expr}).
   *
   * <p>This method does not take care of removing other information that might be influenced by
   * changes to certain parts of the state.
   *
   * <p>If there is already a value {@code v} present for {@code expr}, then this method inserts the
   * greatest lower bound of {@code v} and {@code newAnno}. However, if the only common subtype of
   * the two is the bottom qualifier, then this method inserts the result of {@link
   * QualifierHierarchy#combineFacts}, which by default is {@code newAnno}. That is the only
   * difference from {@link #insertValue(JavaExpression, AnnotationMirror)}: this method prefers the
   * new qualifier, because a programmer wrote it, for example in a postcondition.
   *
   * <p>Note that this happens per hierarchy, and if the store already contains information about a
   * hierarchy other than {@code newAnno}'s hierarchy, that information is preserved.
   *
   * <p>If {@code expr} is nondeterministic, this method does not insert {@code newAnno} into the
   * store.
   *
   * @param expr an expression
   * @param newAnno the expression's annotation
   */
  public final void insertOrRefine(JavaExpression expr, AnnotationMirror newAnno) {
    insertOrRefine(expr, newAnno, false);
  }

  /**
   * Like {@link #insertOrRefine(JavaExpression, AnnotationMirror)}, but permits nondeterministic
   * expressions to be inserted.
   *
   * <p>For an explanation of when to permit nondeterministic expressions, see {@link
   * #insertValuePermitNondeterministic(JavaExpression, CFAbstractValue)}.
   *
   * @param expr an expression
   * @param newAnno the expression's annotation
   */
  public final void insertOrRefinePermitNondeterministic(
      JavaExpression expr, AnnotationMirror newAnno) {
    insertOrRefine(expr, newAnno, true);
  }

  /**
   * Helper function for {@link #insertOrRefine(JavaExpression, AnnotationMirror)} and {@link
   * #insertOrRefinePermitNondeterministic}.
   *
   * @param expr an expression
   * @param newAnno the expression's annotation
   * @param permitNondeterministic true if nondeterministic expressions can be inserted into the
   *     store
   */
  protected void insertOrRefine(
      JavaExpression expr, AnnotationMirror newAnno, boolean permitNondeterministic) {
    V newValue = analysis.createSingleAnnotationValue(newAnno, expr.getType());
    V oldValue = canInsertJavaExpression(expr) ? getValue(expr) : null;
    if (oldValue == null || !onlyCommonSubtypeIsBottom(oldValue, newAnno)) {
      insertValue(expr, newValue, permitNondeterministic);
      return;
    }
    computeNewValueAndInsert(
        expr,
        newValue,
        (old, value) -> {
          assert value != null
              : "@AssumeAssertion(nullness): shouldInsert ensures a non-null value";
          return combineFacts(old, value, /* preferNew= */ true);
        },
        permitNondeterministic);
  }

  /**
   * Returns true if {@code value} has an annotation in the hierarchy of {@code anno}, neither of
   * the two annotations is the bottom qualifier, and their greatest lower bound is the bottom
   * qualifier.
   *
   * @param value an abstract value
   * @param anno an annotation
   * @return true if the bottom qualifier is the only common subtype of {@code anno} and the
   *     annotation of {@code value} in the same hierarchy, and neither is the bottom qualifier
   */
  private boolean onlyCommonSubtypeIsBottom(V value, AnnotationMirror anno) {
    QualifierHierarchy qualHierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    AnnotationMirror valueAnno =
        qualHierarchy.findAnnotationInSameHierarchy(value.getAnnotations(), anno);
    if (valueAnno == null) {
      return false;
    }
    AnnotationMirror bottom = qualHierarchy.getBottomAnnotation(anno);
    AnnotationMirror glb = qualHierarchy.greatestLowerBoundQualifiersOnly(valueAnno, anno);
    return glb != null
        && AnnotationUtils.areSame(glb, bottom)
        && !AnnotationUtils.areSame(valueAnno, bottom)
        && !AnnotationUtils.areSame(anno, bottom);
  }

  /** Returns true if {@code expr} can be stored in this store. */
  public static boolean canInsertJavaExpression(JavaExpression expr) {
    if (expr instanceof FieldAccess
        || expr instanceof ThisReference
        || expr instanceof SuperReference
        || expr instanceof LocalVariable
        || expr instanceof IteratedCollectionElement
        || expr instanceof MethodCall
        || expr instanceof ArrayAccess
        || expr instanceof ClassName) {
      return !expr.containsUnknown();
    }
    return false;
  }

  /**
   * Adds the abstract value {@code value} for the expression {@code expr} (correctly deciding where
   * to store the information depending on the type of the expression {@code expr}).
   *
   * <p>This method does not take care of removing other information that might be influenced by
   * changes to certain parts of the state.
   *
   * <p>If there is already a value {@code v} present for {@code expr}, then this method inserts the
   * greatest lower bound of {@code v} and {@code value}. However, in a hierarchy where the only
   * common subtype of the two is the bottom qualifier, this method inserts the result of {@link
   * QualifierHierarchy#combineFacts}, which by default is the old qualifier. Note that this happens
   * per hierarchy, and if the store already contains information about a hierarchy for which {@code
   * value} does not contain information, then that information is preserved.
   *
   * <p>If {@code expr} is nondeterministic, this method does not insert {@code value} into the
   * store.
   *
   * @param expr the expression to insert in the store
   * @param value the value of the expression
   */
  public final void insertValue(JavaExpression expr, @Nullable V value) {
    insertValue(expr, value, false);
  }

  /**
   * Like {@link #insertValue(JavaExpression, CFAbstractValue)}, but updates the store even if
   * {@code expr} is nondeterministic.
   *
   * <p>Usually, nondeterministic JavaExpressions should not be stored in a Store. For example, in
   * the body of {@code if (nondet() == 3) {...}}, the store should not record that the value of
   * {@code nondet()} is 3, because it might not be 3 the next time {@code nondet()} is executed.
   *
   * <p>However, contracts can mention a nondeterministic JavaExpression. For example, a contract
   * might have a postcondition that {@code nondet()} is odd. This means that the next call to
   * {@code nondet()} will return odd. Such a postcondition can be evicted from the store by calling
   * a side-effecting method.
   *
   * @param expr the expression to insert in the store
   * @param value the value of the expression
   */
  public final void insertValuePermitNondeterministic(JavaExpression expr, @Nullable V value) {
    insertValue(expr, value, true);
  }

  /**
   * Returns true if the given (expression, value) pair can be inserted in the store, namely if the
   * value is non-null and the expression does not contain an unknown or a nondeterministic
   * expression.
   *
   * <p>This method returning true does not guarantee that the value will be inserted; the
   * implementation of {@link #insertValue(JavaExpression, CFAbstractValue, boolean)} might still
   * not insert it.
   *
   * @param expr the expression to insert in the store
   * @param value the value of the expression
   * @param permitNondeterministic if false, returns false if {@code expr} is nondeterministic; if
   *     true, permits nondeterministic expressions to be placed in the store
   * @return true if the given (expression, value) pair can be inserted in the store
   */
  @EnsuresNonNullIf(expression = "#2", result = true)
  protected boolean shouldInsert(
      JavaExpression expr, @Nullable V value, boolean permitNondeterministic) {
    if (value == null) {
      // No need to insert a null abstract value because it represents
      // top and top is also the default value.
      return false;
    }
    if (expr.containsUnknown()) {
      // Expressions containing unknown expressions are not stored.
      return false;
    }
    if (!(permitNondeterministic || expr.isDeterministic(analysis.getTypeFactory()))) {
      // Nondeterministic expressions may not be stored.
      // (They are likely to be quickly evicted, as soon as a side-effecting method is
      // called.)
      return false;
    }
    return true;
  }

  /**
   * Helper method for {@link #insertValue(JavaExpression, CFAbstractValue)} and {@link
   * #insertValuePermitNondeterministic}.
   *
   * <p>Every overriding implementation should start with
   *
   * <pre>{@code
   * if (!shouldInsert) {
   *   return;
   * }
   * }</pre>
   *
   * @param expr the expression to insert in the store
   * @param value the value of the expression
   * @param permitNondeterministic if false, does nothing if {@code expr} is nondeterministic; if
   *     true, permits nondeterministic expressions to be placed in the store
   */
  protected void insertValue(
      JavaExpression expr, @Nullable V value, boolean permitNondeterministic) {
    computeNewValueAndInsert(
        expr,
        value,
        (old, newValue) -> {
          assert newValue != null
              : "@AssumeAssertion(nullness): shouldInsert ensures a non-null value";
          return combineFacts(old, newValue, /* preferNew= */ false);
        },
        permitNondeterministic);
  }

  /**
   * Returns a value for an expression that both {@code old} and {@code newValue} describe. The
   * result is the greatest lower bound of the two, except in these hierarchies:
   *
   * <ul>
   *   <li>In each hierarchy where {@code newValue} has no annotation but {@code old} does, the
   *       result has the annotation of {@code old}. The greatest lower bound alone might have no
   *       annotation in such a hierarchy: if {@code newValue} is an unannotated type variable, then
   *       a primary annotation of {@code old} that lies strictly between the bounds of the type
   *       variable does not yield a type that is a subtype of both. Both values describe the
   *       expression, however, so the annotation of {@code old} still holds.
   *   <li>In each hierarchy where the greatest lower bound is the bottom qualifier but neither
   *       {@code old} nor {@code newValue} has the bottom qualifier, the result has the annotation
   *       that {@link QualifierHierarchy#combineFacts} returns. A value can satisfy two qualifiers
   *       whose only common subtype is the bottom qualifier.
   * </ul>
   *
   * @param old the previous value, or null
   * @param newValue the new value
   * @param preferNew true if the preferred argument to {@link QualifierHierarchy#combineFacts} is
   *     the annotation of {@code newValue}; false if it is the annotation of {@code old}
   * @return a value for an expression that both {@code old} and {@code newValue} describe
   */
  private V combineFacts(@Nullable V old, V newValue, boolean preferNew) {
    V glb = newValue.greatestLowerBound(old);
    if (old == null) {
      return glb;
    }
    QualifierHierarchy qualHierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    AnnotationMirrorSet glbAnnos = glb.getAnnotations();
    // The annotations of `old` in hierarchies where neither `newValue` nor `glb` has an annotation.
    AnnotationMirrorSet retained = null;
    // `glbAnnos`, with each unsound bottom annotation replaced; null if there is none.
    AnnotationMirrorSet withoutUnsoundBottom = null;
    for (AnnotationMirror oldAnno : old.getAnnotations()) {
      AnnotationMirror top = qualHierarchy.getTopAnnotation(oldAnno);
      AnnotationMirror newAnno =
          qualHierarchy.findAnnotationInHierarchy(newValue.getAnnotations(), top);
      AnnotationMirror glbAnno = qualHierarchy.findAnnotationInHierarchy(glbAnnos, top);
      if (glbAnno == null) {
        if (newAnno == null) {
          if (retained == null) {
            retained = new AnnotationMirrorSet();
          }
          retained.add(oldAnno);
        }
        continue;
      }
      AnnotationMirror bottom = qualHierarchy.getBottomAnnotation(oldAnno);
      if (newAnno != null
          && AnnotationUtils.areSame(glbAnno, bottom)
          && !AnnotationUtils.areSame(oldAnno, bottom)
          && !AnnotationUtils.areSame(newAnno, bottom)) {
        if (withoutUnsoundBottom == null) {
          withoutUnsoundBottom = new AnnotationMirrorSet(glbAnnos);
        }
        withoutUnsoundBottom.remove(glbAnno);
        withoutUnsoundBottom.add(
            preferNew
                ? qualHierarchy.combineFacts(newAnno, oldAnno)
                : qualHierarchy.combineFacts(oldAnno, newAnno));
      }
    }
    if (withoutUnsoundBottom != null) {
      V replacement = analysis.createAbstractValue(withoutUnsoundBottom, glb.getUnderlyingType());
      // If the replacement cannot be created, then `old` is sound.
      glb = replacement == null ? old : replacement;
    }
    if (retained == null) {
      return glb;
    }
    V result = glb.withAnnotationsInMissingHierarchies(retained);
    return result == null ? glb : result;
  }

  /**
   * Inserts the result of applying {@code merger} to {@code value} and the previous value for
   * {@code expr}.
   *
   * @param expr the JavaExpression
   * @param value the value of the JavaExpression
   * @param merger the function used to merge {@code value} and the previous value of {@code expr}
   * @param permitNondeterministic if false, does nothing if {@code expr} is nondeterministic; if
   *     true, permits nondeterministic expressions to be placed in the store
   */
  protected void computeNewValueAndInsert(
      JavaExpression expr,
      @Nullable V value,
      BinaryOperator<@Nullable V> merger,
      boolean permitNondeterministic) {
    if (!shouldInsert(expr, value, permitNondeterministic)) {
      return;
    }

    if (expr instanceof LocalVariable localVar) {
      mergeIntoMap(localVariableValues, localVar, value, merger);
    } else if (expr instanceof IteratedCollectionElement collectionElt) {
      mergeIntoMap(iteratedCollectionElements, collectionElt, value, merger);
    } else if (expr instanceof FieldAccess fieldAcc) {
      // Only store information about final fields (where the receiver is
      // also fixed) if concurrent semantics are enabled.
      boolean isMonotonic = isMonotonicUpdate(fieldAcc, value);
      if (sequentialSemantics || isMonotonic || !fieldAcc.isAssignableByOtherCode()) {
        mergeIntoMap(fieldValues, fieldAcc, value, merger);
      }
    } else if (expr instanceof MethodCall method) {
      // Don't store any information if concurrent semantics are enabled.
      if (sequentialSemantics) {
        mergeIntoMap(methodCallExpressions, method, value, merger);
      }
    } else if (expr instanceof ArrayAccess arrayAccess) {
      if (sequentialSemantics) {
        mergeIntoMap(arrayValues, arrayAccess, value, merger);
      }
    } else if (expr instanceof ThisReference || expr instanceof SuperReference) {
      if (sequentialSemantics || !expr.isAssignableByOtherCode()) {
        @Nullable V oldValue = thisValue;
        @Nullable V newValue = merger.apply(oldValue, value);
        if (newValue != null) {
          thisValue = newValue;
        }
      }
    } else if (expr instanceof ClassName className) {
      if (sequentialSemantics || !className.isAssignableByOtherCode()) {
        mergeIntoMap(classValues, className, value, merger);
      }
    } else {
      // No other types of expressions need to be stored.
    }
  }

  /**
   * Puts into {@code map} the result of applying {@code merger} to the value that {@code map} gives
   * {@code key} (or null) and {@code value}. Does nothing if the result is null.
   *
   * @param <K> the type of the keys, such as {@link LocalVariable}
   * @param map a map in this store, such as {@link #localVariableValues}, which this method
   *     side-effects
   * @param key the key whose value to update
   * @param value the value to merge with the value that {@code map} gives {@code key}
   * @param merger the function that merges the value that {@code map} gives {@code key} and {@code
   *     value}
   */
  private <K extends Object> void mergeIntoMap(
      Map<K, V> map, K key, @Nullable V value, BinaryOperator<@Nullable V> merger) {
    @Nullable V newValue = merger.apply(map.get(key), value);
    if (newValue != null) {
      map.put(key, newValue);
    }
  }

  /**
   * Returns true if fieldAcc is an update of a monotonic qualifier to its target qualifier (e.g.,
   * {@code @MonotonicNonNull} to {@code @NonNull}). Always returns false if {@code
   * sequentialSemantics} is true.
   *
   * @return true if fieldAcc is an update of a monotonic qualifier to its target qualifier
   *     (e.g. @MonotonicNonNull to @NonNull)
   */
  protected boolean isMonotonicUpdate(FieldAccess fieldAcc, V value) {
    if (analysis.atypeFactory.getSupportedMonotonicTypeQualifiers().isEmpty()) {
      return false;
    }
    if (sequentialSemantics) { // only compute if necessary
      return false;
    }
    AnnotatedTypeFactory atypeFactory = this.analysis.atypeFactory;
    List<AnnotationWithMetaAnnotation> fieldAnnotations =
        atypeFactory.getAnnotationWithMetaAnnotation(fieldAcc.getField(), MonotonicQualifier.class);
    for (AnnotationWithMetaAnnotation fieldAnnotation : fieldAnnotations) {
      AnnotationMirror metaAnnotation = fieldAnnotation.metaAnnotation();
      @SuppressWarnings("deprecation") // permitted for use in the framework
      Name annoName = AnnotationUtils.getElementValueClassName(metaAnnotation, "value", false);
      AnnotationMirror monotonicAnnotation =
          AnnotationBuilder.fromName(atypeFactory.getElementUtils(), annoName);
      // Make sure the 'target' annotation is present.
      if (AnnotationUtils.containsSame(value.getAnnotations(), monotonicAnnotation)) {
        return true;
      }
    }
    return false;
  }

  public void insertThisValue(AnnotationMirror a, TypeMirror underlyingType) {
    if (a == null) {
      return;
    }

    V value = analysis.createSingleAnnotationValue(a, underlyingType);

    V oldValue = thisValue;
    V newValue = value.mostSpecific(oldValue, null);
    if (newValue != null) {
      thisValue = newValue;
    }
  }

  /**
   * Completely replaces the abstract value for the expression {@code expr} (correctly deciding
   * where to store the information depending on the type of the expression {@code expr}). Any
   * previous information is discarded.
   *
   * <p>This method does not take care of removing other information that might be influenced by
   * changes to certain parts of the state.
   *
   * @param expr the expression whose value to replace
   * @param a the new annotation
   */
  public void replaceValue(JavaExpression expr, AnnotationMirror a) {
    replaceValue(expr, analysis.createSingleAnnotationValue(a, expr.getType()));
  }

  /**
   * Completely replaces the abstract value for the expression {@code expr} (correctly deciding
   * where to store the information depending on the type of the expression {@code expr}). Any
   * previous information is discarded.
   *
   * <p>This method does not take care of removing other information that might be influenced by
   * changes to certain parts of the state.
   *
   * @param expr the expression whose value to replace
   * @param value the new value
   */
  public void replaceValue(JavaExpression expr, @Nullable V value) {
    clearValue(expr);
    insertValue(expr, value);
  }

  /**
   * Removes any knowledge about the expression {@code expr} (correctly deciding where to remove the
   * information depending on the type of the expression {@code expr}).
   */
  public void clearValue(JavaExpression expr) {
    if (expr.containsUnknown()) {
      // Expressions containing unknown expressions are not stored.
      return;
    }
    if (expr instanceof LocalVariable localVar) {
      localVariableValues.remove(localVar);
    } else if (expr instanceof IteratedCollectionElement collectionElt) {
      iteratedCollectionElements.remove(collectionElt);
    } else if (expr instanceof FieldAccess fieldAcc) {
      fieldValues.remove(fieldAcc);
    } else if (expr instanceof MethodCall method) {
      methodCallExpressions.remove(method);
    } else if (expr instanceof ArrayAccess a) {
      arrayValues.remove(a);
    } else if (expr instanceof ClassName c) {
      classValues.remove(c);
    } else if (expr instanceof ThisReference || expr instanceof SuperReference) {
      // `this` and `super` denote the same object, so they share a slot, as in insertValue and
      // getValue.
      thisValue = null;
    } else {
      // No other types of expressions are stored.
    }
  }

  /**
   * Returns the {@link IteratedCollectionElement} in this store that the given node or tree
   * denotes, or null if this store has no such element.
   *
   * <p>An element is denoted by its own tree (compared by reference) and by every node that {@link
   * IteratedCollectionElement#isDenotedBy denotes} it, such as each use of {@code o} in the body of
   * {@code for (Object o : list)}. An element whose tree is {@code tree} takes precedence, because
   * more than one element might be denoted by {@code node}: for example, two loops that each call
   * {@code it.next()} on the same iterator {@code it} have equal references.
   *
   * @param node a CFG node, such as the node for {@code o} in {@code o.close()}
   * @param tree a tree that might be an element's tree, or null
   * @return the {@link IteratedCollectionElement} that {@code node} or {@code tree} denotes, or
   *     null if this store has no such element
   */
  public @Nullable IteratedCollectionElement getIteratedCollectionElement(
      Node node, @Nullable Tree tree) {
    // Check for an exact tree match first, because `isDenotedBy` can match more than one element.
    for (IteratedCollectionElement ice : iteratedCollectionElements.keySet()) {
      // `Tree` does not override `equals`, so this compares trees by reference.
      if (ice.tree.equals(tree)) {
        return ice;
      }
    }
    for (IteratedCollectionElement ice : iteratedCollectionElements.keySet()) {
      if (ice.isDenotedBy(node)) {
        return ice;
      }
    }
    return null;
  }

  /**
   * Returns the current abstract value of a Java expression, or {@code null} if no information is
   * available.
   *
   * @return the current abstract value of a Java expression, or {@code null} if no information is
   *     available
   */
  public @Nullable V getValue(JavaExpression expr) {
    if (expr instanceof LocalVariable localVar) {
      return localVariableValues.get(localVar);
    } else if (expr instanceof IteratedCollectionElement collectionElt) {
      return iteratedCollectionElements.get(collectionElt);
    } else if (expr instanceof ThisReference || expr instanceof SuperReference) {
      return thisValue;
    } else if (expr instanceof FieldAccess fieldAcc) {
      return fieldValues.get(fieldAcc);
    } else if (expr instanceof MethodCall method) {
      return methodCallExpressions.get(method);
    } else if (expr instanceof ArrayAccess a) {
      return arrayValues.get(a);
    } else if (expr instanceof ClassName c) {
      return classValues.get(c);
    } else {
      throw new BugInCF("Unexpected JavaExpression: " + expr + " (" + expr.getClass() + ")");
    }
  }

  /**
   * Returns the current abstract value of a field access, or {@code null} if no information is
   * available.
   *
   * @param n the node whose abstract value to return
   * @return the current abstract value of a field access, or {@code null} if no information is
   *     available
   */
  public @Nullable V getValue(FieldAccessNode n) {
    JavaExpression je = JavaExpression.fromNodeFieldAccess(n);
    if (je instanceof FieldAccess fa) {
      return fieldValues.get(fa);
    } else if (je instanceof ClassName cn) {
      return classValues.get(cn);
    } else if (je instanceof ThisReference || je instanceof SuperReference) {
      // "return thisValue" is wrong, because the node refers to an outer this.
      // So, return null for now.  TODO: improve.
      return null;
    } else {
      throw new BugInCF(
          "Unexpected JavaExpression %s %s for FieldAccessNode %s",
          je.getClass().getSimpleName(), je, n);
    }
  }

  /**
   * Returns the current abstract value of a field access, or {@code null} if no information is
   * available.
   *
   * @param fieldAccess the field access to look up in this store
   * @return current abstract value of a field access, or {@code null} if no information is
   *     available
   */
  public @Nullable V getFieldValue(FieldAccess fieldAccess) {
    return fieldValues.get(fieldAccess);
  }

  /**
   * Returns the current abstract value of a method call, or {@code null} if no information is
   * available.
   *
   * @param n a method call
   * @return the current abstract value of a method call, or {@code null} if no information is
   *     available
   */
  public @Nullable V getValue(MethodInvocationNode n) {
    JavaExpression method = JavaExpression.fromNode(n);
    if (method == null) {
      return null;
    }
    return methodCallExpressions.get(method);
  }

  /**
   * Returns the current abstract value of an array access, or {@code null} if no information is
   * available.
   *
   * @param n the node whose abstract value to return
   * @return the current abstract value of an array access, or {@code null} if no information is
   *     available
   */
  public @Nullable V getValue(ArrayAccessNode n) {
    ArrayAccess arrayAccess = JavaExpression.fromArrayAccess(n);
    return arrayValues.get(arrayAccess);
  }

  /**
   * Updates the information in the store by considering an assignment with target {@code n}.
   *
   * @param n the left-hand side of an assignment
   * @param val the right-hand value of an assignment
   */
  public void updateForAssignment(Node n, @Nullable V val) {
    JavaExpression je = JavaExpression.fromNode(n);
    if (je instanceof ArrayAccess aa) {
      updateForArrayAssignment(aa, val);
    } else if (je instanceof FieldAccess fa) {
      updateForFieldAccessAssignment(fa, val);
    } else if (je instanceof LocalVariable lv) {
      updateForLocalVariableAssignment(lv, val);
    } else {
      throw new BugInCF("Unexpected je of class " + je.getClass());
    }
  }

  /**
   * Removes each value in this store that might name {@code variable} (see {@link
   * CFAbstractValue#mightName}), such as a value that has a dependent type annotation that might
   * name {@code variable}, or replaces the value by the result of {@code replacement}, if that is
   * non-null and does not itself name {@code variable}. Call this when {@code variable} is assigned
   * a new value. For example, after {@code a = c}, {@code replacement} might replace a value
   * {@code @LTLengthOf({"a", "b"})} by {@code @LTLengthOf("b")}, which remains true.
   *
   * <p>If this method kept such a value unchanged, the analysis would be unsound. For example,
   * suppose that the store holds the type {@code @LTLengthOf("a")} for {@code i}. After {@code a =
   * c}, that type would unsoundly claim that {@code i} is less than the length of the new array,
   * because the analysis established that fact only for the old array.
   *
   * <p>Removing a value makes a local variable revert to its declared type. That is sound only if
   * the declared type does not depend on the old value of {@code variable}.
   *
   * <p>Removing the whole value also discards its annotations in other qualifier hierarchies, even
   * though they do not name {@code variable}. An alternative would replace only each annotation
   * that names {@code variable} by top. The alternative would keep the other annotations, but it
   * would hide the declared type from code that consults the declared type only when the store has
   * no value, such as the check of a precondition about {@code this}. Neither choice is more
   * precise in every case, and removing the whole value is simpler.
   *
   * @param variable a local variable (including a formal parameter) or a field that is assigned, or
   *     null if an array element is assigned
   * @param path the location of the assignment, at which to parse the expressions in the
   *     annotations, or null if it is not known
   * @param replacement returns a supertype of its argument that does not name {@code variable}, or
   *     null to remove the value
   */
  public void removeValuesThatMightName(
      @Nullable VariableElement variable,
      @Nullable TreePath path,
      Function<? super V, ? extends @Nullable V> replacement) {
    Function<V, @Nullable V> newValue =
        value -> {
          if (!value.mightName(variable, path)) {
            return value;
          }
          V replaced = replacement.apply(value);
          return replaced == null || replaced.mightName(variable, path) ? null : replaced;
        };
    replaceValues(localVariableValues, newValue);
    replaceValues(fieldValues, newValue);
    replaceValues(arrayValues, newValue);
    replaceValues(methodCallExpressions, newValue);
    replaceValues(classValues, newValue);
    replaceValues(iteratedCollectionElements, newValue);
    if (thisValue != null) {
      thisValue = newValue.apply(thisValue);
    }
  }

  /**
   * Replaces each value in {@code map} by the result of {@code newValue}, or removes the entry if
   * that is null.
   *
   * @param <K> the type of the keys of {@code map}
   * @param map a map in this store
   * @param newValue returns the new value for an old value, or null to remove the entry
   */
  private <K> void replaceValues(Map<K, V> map, Function<V, @Nullable V> newValue) {
    for (Iterator<Map.Entry<K, V>> it = map.entrySet().iterator(); it.hasNext(); ) {
      Map.Entry<K, V> entry = it.next();
      V replaced = newValue.apply(entry.getValue());
      if (replaced == null) {
        it.remove();
      } else {
        entry.setValue(replaced);
      }
    }
  }

  /**
   * Updates the information in the store by considering a field assignment with target {@code
   * fieldAccess}, where the right-hand side has the abstract value {@code val}.
   *
   * @param fieldAccess the target of the assignment
   * @param val the abstract value of the value assigned to {@code fieldAccess} (or {@code null} if
   *     the abstract value is not known)
   */
  protected void updateForFieldAccessAssignment(FieldAccess fieldAccess, @Nullable V val) {
    removeConflicting(fieldAccess, val);
    // If an array index in the receiver reads the assigned field, as `holder.arr` does in
    // `boxes[holder.arr.length].arr = v`, then the assignment might change which element the
    // receiver denotes:  if `holder` is `boxes[0]`, then afterward `boxes[holder.arr.length]` might
    // denote a different element than the one whose field was assigned.  Likewise if an index
    // contains a method call, which might read the field.  removeConflicting has removed any value
    // for `fieldAccess`; do not store a new one.
    if (indexInReceiverReadsField(fieldAccess, fieldAccess)) {
      return;
    }
    if (!fieldAccess.containsUnknown() && val != null) {
      // Only store information about final fields (where the receiver is
      // also fixed) if concurrent semantics are enabled.
      if (sequentialSemantics
          || isMonotonicUpdate(fieldAccess, val)
          || !fieldAccess.isAssignableByOtherCode()) {
        fieldValues.put(fieldAccess, val);
      }
    }
  }

  /**
   * Returns true if an array index within the receiver of {@code fieldAccess} contains an access of
   * the field that {@code written} accesses, as {@code boxes[holder.arr.length].arr} does if {@code
   * written} is {@code boxes[holder.arr.length].arr}, or a method call (which might read the
   * field), as {@code boxes[holder.index()].arr} does. Assigning {@code written} might change the
   * value of such an index, and so which variable {@code fieldAccess} denotes. An access of the
   * field through a receiver that cannot be an alias of the receiver of {@code written} (see {@link
   * #canAliasConservatively}) does not count: if {@code boxes} is a {@code Left[]} and {@code
   * holder} is a {@code Right}, where {@code Left} and {@code Right} are unrelated final classes
   * that inherit the field {@code arr}, then assigning {@code boxes[holder.arr.length].arr} does
   * not change {@code holder.arr}. An access of a static field always counts, because it is the
   * same location regardless of the receiver.
   *
   * <p>This does not examine other parts of the receiver. For example, in {@code n.next.next = v},
   * if {@code n.next} is {@code n}, then afterward {@code n.next.next} denotes a different field
   * than the one that was assigned. Not storing a value for such a common pattern would cause many
   * false positive warnings.
   *
   * @param fieldAccess a field access
   * @param written the target of a field assignment
   * @return true if an array index within the receiver of {@code fieldAccess} accesses the field
   *     that {@code written} accesses, or contains a method call
   */
  private boolean indexInReceiverReadsField(FieldAccess fieldAccess, FieldAccess written) {
    return indexReadsField(fieldAccess.getReceiver(), written);
  }

  /**
   * Returns true if an array index within {@code expr} contains an access of the field that {@code
   * written} accesses, through a receiver that might be an alias of the receiver of {@code written}
   * (see {@link #canAliasConservatively}) or through any receiver if the field is static, or a
   * method call (which might read the field). Assigning {@code written} might change the value of
   * such an index. For example, {@code arr[idx()]} denotes a different element after the assignment
   * if {@code idx()} reads the field.
   *
   * @param expr a Java expression
   * @param written the target of a field assignment
   * @return true if an array index within {@code expr} accesses the field that {@code written}
   *     accesses, or contains a method call
   */
  private boolean indexReadsField(JavaExpression expr, FieldAccess written) {
    VariableElement field = written.getField();
    JavaExpression writtenReceiver = written.getReceiver();
    boolean[] found = {false};
    JavaExpressionScanner<Boolean> scanner =
        new JavaExpressionScanner<Boolean>() {
          @Override
          protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Boolean inIndex) {
            visit(arrayAccessExpr.getArray(), inIndex);
            visit(arrayAccessExpr.getIndex(), true);
            return null;
          }

          @Override
          protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Boolean inIndex) {
            // A static field is the same location regardless of the receiver, as for `Left.f`
            // and `Right.f` where `Left` and `Right` inherit `f`.
            if (inIndex
                && fieldAccessExpr.getField().equals(field)
                && (fieldAccessExpr.isStatic()
                    || canAliasConservatively(fieldAccessExpr.getReceiver(), writtenReceiver))) {
              found[0] = true;
            }
            return super.visitFieldAccess(fieldAccessExpr, inIndex);
          }

          @Override
          protected Void visitMethodCall(MethodCall methodCallExpr, Boolean inIndex) {
            // A method call might read the field, as `h.index()` does if it returns
            // `value == null ? 0 : 1`.
            if (inIndex) {
              found[0] = true;
            }
            return super.visitMethodCall(methodCallExpr, inIndex);
          }
        };
    scanner.scan(expr, false);
    return found[0];
  }

  /**
   * Updates the information in the store by considering an assignment with target {@code
   * arrayAccess}, where the right-hand side has the abstract value {@code val}.
   *
   * <p>See {@link #removeConflicting(ArrayAccess,CFAbstractValue)}, as it is called first by this
   * method.
   *
   * @param arrayAccess the target of the assignment
   * @param val the abstract value of the value assigned to {@code arrayAccess} (or {@code null} if
   *     the abstract value is not known)
   */
  protected void updateForArrayAssignment(ArrayAccess arrayAccess, @Nullable V val) {
    removeConflicting(arrayAccess, val);
    // An element of a fresh array, as in `(new int[1])[0] = x` or `(new int[1][1])[0][0] = x`,
    // denotes an element of a different array at each evaluation, so a value for it in the store
    // describes the initial contents of each such array.  The assignment writes the element of only
    // the array that this evaluation created.  By contrast, `(new int[][] {row})[0][0]` denotes
    // `row[0]` at each evaluation.  Likewise, an index whose value might depend on the identity of
    // a fresh array, as in `a[pick(new int[1])]` for a pure method `pick`, might select a different
    // element at each evaluation.  So might an array access that is not deterministic, as
    // `makeRow()[0]` is if `makeRow()` might return a different row at each call.
    if (!arrayAccess.containsUnknown()
        && val != null
        && arrayAccess.isDeterministic(analysis.getTypeFactory())
        && !mayDenoteDifferentArrays(arrayAccess.getArray())
        && !mayDependOnFreshArrayIdentity(arrayAccess.getIndex())) {
      // Only store information about final fields (where the receiver is
      // also fixed) if concurrent semantics are enabled.
      if (sequentialSemantics) {
        arrayValues.put(arrayAccess, val);
      }
    }
  }

  /**
   * Returns true if the given array expression might denote a different array at each evaluation,
   * because it contains an array creation that might create the array that it denotes. That is the
   * case for an array creation itself, as in {@code new int[1]}, and for a row of a fresh array
   * that the creation allocates, as in {@code (new int[1][1])[0]}, or that an initializer creates,
   * as in {@code (new int[][] {new int[1]})[0]}, or that an initializer might obtain from a method
   * call, as in {@code (new int[][] {make()})[0]}. It is not the case for a row of a fresh array
   * that an initializer selects from existing arrays, as in {@code (new int[][] {row})[0]}, which
   * denotes {@code row} at each evaluation. If the index is an integer literal, only the
   * initializer that it selects matters, so neither is it the case for {@code (new int[][] {row,
   * new int[1]})[0]}. Nor is it the case for a row of an array that does not itself denote a
   * different array at each evaluation, as in {@code matrix[(new int[0]).length]}, whose array
   * creation supplies only the length that is the index, unless the index's value might depend on
   * the identity of a fresh array, as in {@code matrix[pick(new int[1])]} for a pure method {@code
   * pick} (see {@link #mayDependOnFreshArrayIdentity}). This method is conservative: it returns
   * true for any other expression that contains an array creation, such as {@code id(new int[1])}.
   *
   * @param array the array of an array access
   * @return true if {@code array} might denote a different array at each evaluation
   */
  private static boolean mayDenoteDifferentArrays(JavaExpression array) {
    if (!array.containsOfClass(ArrayCreation.class)) {
      return false;
    }
    if (array instanceof ArrayAccess rowAccess) {
      if (rowAccess.getArray() instanceof ArrayCreation outer) {
        if (!outer.getDimensions().isEmpty()
            || rowAccess.getIndex().containsOfClass(ArrayCreation.class)) {
          return true;
        }
        // The row is one of the initializers, each of which a later evaluation of `array`
        // evaluates again.  An initializer denotes the same array at each evaluation unless it
        // contains an array creation or a method call, which might return a fresh array, as
        // `make()` might in `(new int[][] {make()})[0]`.  If the index is a constant, then only
        // the initializer that it selects matters, as `row` in `(new int[][] {row, new
        // int[1]})[0]`.
        List<JavaExpression> initializers = outer.getInitializers();
        Integer selected = constantIndex(rowAccess.getIndex());
        if (selected != null && selected >= 0 && selected < initializers.size()) {
          return mayBeFreshArray(initializers.get(selected));
        }
        for (JavaExpression initializer : initializers) {
          if (mayBeFreshArray(initializer)) {
            return true;
          }
        }
        return initializers.isEmpty();
      }
      // The row is an existing row of the array that `rowAccess.getArray()` denotes, so it denotes
      // a different array at each evaluation only if that array does or if the index might select
      // a different row at each evaluation.
      return mayDependOnFreshArrayIdentity(rowAccess.getIndex())
          || mayDenoteDifferentArrays(rowAccess.getArray());
    }
    return true;
  }

  /**
   * Returns true if the given initializer of an array creation might evaluate to a fresh array: if
   * it contains an array creation or a method call, which might return a fresh array.
   *
   * @param initializer an initializer of an array creation
   * @return true if {@code initializer} might evaluate to a fresh array
   */
  private static boolean mayBeFreshArray(JavaExpression initializer) {
    return initializer.containsOfClass(ArrayCreation.class)
        || initializer.containsOfClass(MethodCall.class);
  }

  /**
   * Returns the value of the given array index if it is an integer literal, or null otherwise.
   *
   * @param index an array index
   * @return the value of {@code index} if it is an integer literal, or null
   */
  private static @Nullable Integer constantIndex(JavaExpression index) {
    if (index instanceof ValueLiteral literal && literal.getValue() instanceof Integer i) {
      return i;
    }
    return null;
  }

  /**
   * Returns true if the value of the given expression might depend on the identity of an array that
   * it creates, and therefore might differ at each evaluation, even if the expression is
   * deterministic. For example, the value of {@code pick(new int[1])}, for a pure method {@code
   * pick} that returns {@code System.identityHashCode(key) & 1}, might differ at each evaluation.
   * By contrast, the length of a fresh array, as in {@code (new int[0]).length}, does not depend on
   * its identity, nor on its initializers other than through their number, as in {@code (new
   * Object[] {new Object[0]}).length}. This method is conservative: it returns true for any other
   * use of an array creation, such as {@code (new int[] {i})[0]}.
   *
   * @param expr an expression, such as the index of an array access
   * @return true if the value of {@code expr} might depend on the identity of an array that it
   *     creates
   */
  private static boolean mayDependOnFreshArrayIdentity(JavaExpression expr) {
    if (!expr.containsOfClass(ArrayCreation.class)) {
      return false;
    }
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        if (fieldAccess.getReceiver() instanceof ArrayCreation arrayCreation
            && fieldAccess.getField().getSimpleName().contentEquals("length")) {
          // The length of the fresh array does not depend on its identity, but its dimensions
          // might.  It does not depend on the values of its initializers, only on their number,
          // so `(new Object[] {new Object[0]}).length` is always 1.
          scan(arrayCreation.getDimensions(), unused);
          return null;
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }

      @Override
      protected Void visitArrayCreation(ArrayCreation arrayCreation, Void unused) {
        found[0] = true;
        return null;
      }
    }.scan(expr, null);
    return found[0];
  }

  /**
   * Sets the abstract value of a local variable in the store. Overwrites any value that might have
   * been available previously.
   *
   * @param receiver the local variable that is assigned
   * @param val the abstract value of the value assigned to {@code receiver} (or {@code null} if the
   *     abstract value is not known)
   */
  protected void updateForLocalVariableAssignment(LocalVariable receiver, @Nullable V val) {
    removeConflicting(receiver);
    if (val != null) {
      localVariableValues.put(receiver, val);
    } else {
      localVariableValues.remove(receiver);
    }
  }

  /**
   * Removes any information in this store that might not be true any more after {@code fieldAccess}
   * has been assigned a new value (with the abstract value {@code val}). This includes the
   * following steps (assume that {@code fieldAccess} is of the form <em>a.f</em> for some
   * <em>a</em>). A subclass can retain some information about a field access or an array access
   * that the assignment might not change, by overriding {@link #newValueAfterPossibleAssignment}.
   *
   * <ol>
   *   <li value="1">Update the abstract value of other field accesses <em>b.g</em> where the field
   *                 is equal (that is, <em>f=g</em>), and the receiver <em>b</em> might alias the
   *                 receiver of {@code fieldAccess}, <em>a</em>, or the field is static. This
   *                 update will raise the abstract value for such field accesses to at least {@code
   *                 val} (or the old value, if that was less precise). However, this is only
   *                 necessary if the field <em>g</em> is not final.
   *   <li value="2">Remove any abstract values for field accesses <em>b.g</em> where {@code
   *                 fieldAccess} might alias any expression in the receiver <em>b</em>, or where an
   *                 array index in <em>b</em> might read the field <em>f</em>, as {@code
   *                 boxes[index()].g} does if {@code index()} reads <em>f</em>.
   *   <li value="3">Remove any information about method calls, including about iterated collection
   *                 elements whose reference is a method call.
   *   <li value="4">Remove any abstract values for an array access <em>b[i]</em> where {@code
   *                 fieldAccess} might alias any expression in the receiver <em>a</em> or index
   *                 <em>i</em>, or where an array index might read the field <em>f</em>, as {@code
   *                 arr[idx()]} does if {@code idx()} reads <em>f</em>.
   * </ol>
   *
   * @param fieldAccess the field access that is assigned
   * @param val the abstract value of the value assigned to {@code fieldAccess} (or {@code null} if
   *     the abstract value is not known)
   */
  protected void removeConflicting(FieldAccess fieldAccess, @Nullable V val) {
    Iterator<Map.Entry<FieldAccess, V>> fieldValuesIterator = fieldValues.entrySet().iterator();
    while (fieldValuesIterator.hasNext()) {
      Map.Entry<FieldAccess, V> entry = fieldValuesIterator.next();
      FieldAccess otherFieldAccess = entry.getKey();
      V otherVal = entry.getValue();
      // case 2:
      if (otherFieldAccess.getReceiver().containsModifiableAliasOf(this, fieldAccess)
          // The assignment might change an index in the receiver, and so which variable
          // `otherFieldAccess` denotes, as for `boxes[index()].value` if `index()` reads `value`.
          || indexInReceiverReadsField(otherFieldAccess, fieldAccess)) {
        updateOrRemove(entry, fieldValuesIterator, fieldAccess);
      }
      // case 1:
      else if (fieldAccess.getField().equals(otherFieldAccess.getField())) {
        // A static field is the same location regardless of the receiver, whose type might not be
        // related to the other receiver's type, as for `Left.f` and `Right.f` where `Left` and
        // `Right` inherit `f`, or for a receiver whose type is a union type.
        if (fieldAccess.isStatic()
            || canAliasConservatively(fieldAccess.getReceiver(), otherFieldAccess.getReceiver())) {
          if (!otherFieldAccess.isFinal()) {
            if (val != null) {
              V newVal = val.leastUpperBound(otherVal);
              entry.setValue(newVal);
            } else {
              updateOrRemove(entry, fieldValuesIterator, fieldAccess);
            }
          }
        }
      }
    }

    Iterator<Map.Entry<ArrayAccess, V>> arrayValuesIterator = arrayValues.entrySet().iterator();
    while (arrayValuesIterator.hasNext()) {
      Map.Entry<ArrayAccess, V> entry = arrayValuesIterator.next();
      ArrayAccess otherArrayAccess = entry.getKey();
      if (otherArrayAccess.containsModifiableAliasOf(this, fieldAccess)
          // The assignment might change an index, and so which element `otherArrayAccess`
          // denotes, as for `arr[idx()]` if `idx()` reads the assigned field.
          || indexReadsField(otherArrayAccess, fieldAccess)) {
        updateOrRemove(entry, arrayValuesIterator, fieldAccess);
      }
    }

    // case 3:
    methodCallExpressions.clear();
    removeIteratedCollectionElementsWithMethodCallReference();
  }

  /**
   * Removes any information about iterated collection elements whose {@link
   * IteratedCollectionElement#reference reference} is a method call, such as {@code list.get(i)}.
   * This is called wherever all information about method calls is removed.
   */
  private void removeIteratedCollectionElementsWithMethodCallReference() {
    iteratedCollectionElements.keySet().removeIf(ice -> ice.reference instanceof MethodCall);
  }

  /**
   * Removes any information in the store that might not be true any more after {@code arrayAccess}
   * has been assigned a new value (with the abstract value {@code val}). This includes the
   * following steps (assume that {@code arrayAccess} is of the form <em>a[i]</em> for some
   * <em>a</em>). A subclass can retain some information about a field access or an array access
   * that the assignment might not change, by overriding {@link #newValueAfterPossibleAssignment}.
   *
   * <ol>
   *   <li value="1">Remove any abstract value for other array access <em>b[j]</em> where <em>a</em>
   *                 and <em>b</em> can be aliases, or where either <em>b</em> or <em>j</em>
   *                 contains a modifiable alias of <em>a[i]</em>.
   *   <li value="2">Remove any abstract values for field accesses <em>b.g</em> where <em>a[i]</em>
   *                 might alias any expression in the receiver <em>b</em> and there is an array
   *                 access or a method call (which might read an array element) somewhere in the
   *                 receiver.
   *   <li value="3">Remove any information about method calls, including about iterated collection
   *                 elements whose reference is a method call.
   * </ol>
   *
   * @param arrayAccess the array access that is assigned
   * @param val the abstract value of the value assigned to {@code arrayAccess} (or {@code null} if
   *     the abstract value is not known)
   */
  protected void removeConflicting(ArrayAccess arrayAccess, @Nullable V val) {
    Iterator<Map.Entry<ArrayAccess, V>> arrayValuesIterator = arrayValues.entrySet().iterator();
    while (arrayValuesIterator.hasNext()) {
      Map.Entry<ArrayAccess, V> entry = arrayValuesIterator.next();
      ArrayAccess otherArrayAccess = entry.getKey();
      // case 1:
      // TODO: When the arrays can be aliases, this code could be less strict:  rather than removing
      // the abstract value of the other array access, it could raise that abstract value.
      if (otherArrayAccess.containsModifiableAliasOf(this, arrayAccess)) {
        updateOrRemove(entry, arrayValuesIterator, arrayAccess);
      }
    }

    // case 2:
    Iterator<Map.Entry<FieldAccess, V>> fieldValuesIterator = fieldValues.entrySet().iterator();
    while (fieldValuesIterator.hasNext()) {
      Map.Entry<FieldAccess, V> entry = fieldValuesIterator.next();
      FieldAccess otherFieldAccess = entry.getKey();
      JavaExpression otherReceiver = otherFieldAccess.getReceiver();
      if (otherReceiver.containsModifiableAliasOf(this, arrayAccess)
          && (otherReceiver.containsOfClass(ArrayAccess.class)
              || otherReceiver.containsOfClass(MethodCall.class))) {
        updateOrRemove(entry, fieldValuesIterator, arrayAccess);
      }
    }

    // case 3:
    methodCallExpressions.clear();
    removeIteratedCollectionElementsWithMethodCallReference();
  }

  /**
   * Removes any information in this store that might not be true any more after {@code var} has
   * been assigned a new value. This includes the following steps:
   *
   * <ol>
   *   <li value="1">Remove any abstract values for field accesses <em>b.g</em> where {@code var}
   *                 might alias any expression in the receiver <em>b</em>.
   *   <li value="2">Remove any abstract values for array accesses <em>a[i]</em> where {@code var}
   *                 might alias the receiver <em>a</em>.
   *   <li value="3">Remove any information about method calls where the receiver or any of the
   *                 parameters contains {@code var}, including about iterated collection elements
   *                 whose reference is such a method call, such as {@code list.get(i)}.
   * </ol>
   *
   * @param var the local variable that is assigned
   */
  protected void removeConflicting(LocalVariable var) {
    Iterator<Map.Entry<FieldAccess, V>> fieldValuesIterator = fieldValues.entrySet().iterator();
    while (fieldValuesIterator.hasNext()) {
      Map.Entry<FieldAccess, V> entry = fieldValuesIterator.next();
      FieldAccess otherFieldAccess = entry.getKey();
      // case 1:
      if (otherFieldAccess.containsSyntacticEqualJavaExpression(var)) {
        fieldValuesIterator.remove();
      }
    }

    Iterator<Map.Entry<ArrayAccess, V>> arrayValuesIterator = arrayValues.entrySet().iterator();
    while (arrayValuesIterator.hasNext()) {
      Map.Entry<ArrayAccess, V> entry = arrayValuesIterator.next();
      ArrayAccess otherArrayAccess = entry.getKey();
      // case 2:
      if (otherArrayAccess.containsSyntacticEqualJavaExpression(var)) {
        arrayValuesIterator.remove();
      }
    }

    Iterator<Map.Entry<MethodCall, V>> methodCallExpressionsIterator =
        methodCallExpressions.entrySet().iterator();
    while (methodCallExpressionsIterator.hasNext()) {
      Map.Entry<MethodCall, V> entry = methodCallExpressionsIterator.next();
      MethodCall otherMethodAccess = entry.getKey();
      // case 3:
      if (otherMethodAccess.containsSyntacticEqualJavaExpression(var)) {
        methodCallExpressionsIterator.remove();
      }
    }

    // case 3, for iterated collection elements such as `list.get(i)`:
    iteratedCollectionElements
        .keySet()
        .removeIf(ice ->
            ice.reference instanceof MethodCall
                && ice.reference.containsSyntacticEqualJavaExpression(var));
  }

  /**
   * Returns true if the objects {@code a} and {@code b} can be aliases, judging by their types.
   * This method returns the result of {@link CFAbstractAnalysis#canAlias}, which does not depend on
   * the contents of the store. It is final so that every client gets the same answer; a checker
   * that changes the aliasing judgment overrides {@link CFAbstractAnalysis#canAlias} (and see
   * {@link #canAliasConservatively}).
   *
   * <p>Contrary to the specification of {@link Store#canAlias}, the answer is not conservative when
   * an interface type is involved. See https://github.com/typetools/checker-framework/issues/8558.
   */
  @Override
  public final boolean canAlias(JavaExpression a, JavaExpression b) {
    return analysis.canAlias(a, b);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This method returns true if {@link CFAbstractAnalysis#canAlias} or {@link
   * TypesUtils#classBoundsAreRelated} returns true. Unlike {@link #canAlias}, the latter is
   * conservative even when an interface type is involved. Consulting {@link
   * CFAbstractAnalysis#canAlias} makes the answer at least as conservative as that of a checker
   * that overrides {@link CFAbstractAnalysis#canAlias}. A checker that rules out aliasing for more
   * expressions must also override this method, because this method determines which refinements an
   * assignment discards.
   */
  @Override
  public boolean canAliasConservatively(JavaExpression a, JavaExpression b) {
    return analysis.canAlias(a, b)
        || TypesUtils.classBoundsAreRelated(a.getType(), b.getType(), analysis.getTypes());
  }

  /* --------------------------------------------------------- */
  /* Handling of local variables */
  /* --------------------------------------------------------- */

  /**
   * Returns the current abstract value of a local variable, or {@code null} if no information is
   * available.
   *
   * @param n the local variable
   * @return the current abstract value of a local variable, or {@code null} if no information is
   *     available
   */
  public @Nullable V getValue(LocalVariableNode n) {
    VariableElement el = n.getElement();
    return localVariableValues.get(new LocalVariable(el));
  }

  /* --------------------------------------------------------- */
  /* Handling of the current object */
  /* --------------------------------------------------------- */

  /**
   * Returns the current abstract value of the current object, or {@code null} if no information is
   * available.
   *
   * @param n a reference to "this"
   * @return the current abstract value of the current object, or {@code null} if no information is
   *     available
   */
  public @Nullable V getValue(ThisNode n) {
    return thisValue;
  }

  /* --------------------------------------------------------- */
  /* Helper and miscellaneous methods */
  /* --------------------------------------------------------- */

  @SuppressWarnings("unchecked")
  @Override
  public S copy() {
    return analysis.createCopiedStore((S) this);
  }

  @Override
  public S leastUpperBound(S other) {
    return upperBound(other, false);
  }

  @Override
  public S widenedUpperBound(S previous) {
    return upperBound(previous, true);
  }

  private S upperBound(S other, boolean shouldWiden) {
    S newStore = analysis.createEmptyStore(sequentialSemantics);

    upperBoundOfMaps(
        localVariableValues, other.localVariableValues, newStore.localVariableValues, shouldWiden);
    upperBoundOfMaps(
        iteratedCollectionElements,
        other.iteratedCollectionElements,
        newStore.iteratedCollectionElements,
        shouldWiden);

    // information about the current object
    {
      V otherVal = other.thisValue;
      V myVal = thisValue;
      if (myVal == null || otherVal == null) {
        newStore.thisValue = null;
      } else {
        newStore.thisValue = upperBoundOfValues(otherVal, myVal, shouldWiden);
      }
    }

    upperBoundOfMaps(fieldValues, other.fieldValues, newStore.fieldValues, shouldWiden);
    upperBoundOfMaps(arrayValues, other.arrayValues, newStore.arrayValues, shouldWiden);
    upperBoundOfMaps(
        methodCallExpressions,
        other.methodCallExpressions,
        newStore.methodCallExpressions,
        shouldWiden);
    upperBoundOfMaps(classValues, other.classValues, newStore.classValues, shouldWiden);
    return newStore;
  }

  /**
   * Puts into {@code result} the upper bound of the values that {@code thisMap} and {@code
   * otherMap} give each key that both maps contain. A key that only one of the maps contains is
   * discarded, because the other map implicitly gives it the value top.
   *
   * @param <K> the type of the keys, such as {@link LocalVariable}
   * @param thisMap a map in this store, such as {@link #localVariableValues}
   * @param otherMap the corresponding map in the other store
   * @param result the corresponding map in the new store, which this method side-effects
   * @param shouldWiden true if the values should be widened rather than joined
   */
  private <K extends Object> void upperBoundOfMaps(
      Map<K, V> thisMap, Map<K, V> otherMap, Map<K, V> result, boolean shouldWiden) {
    for (Map.Entry<K, V> e : otherMap.entrySet()) {
      K key = e.getKey();
      V thisVal = thisMap.get(key);
      if (thisVal != null) {
        V mergedVal = upperBoundOfValues(e.getValue(), thisVal, shouldWiden);
        if (mergedVal != null) {
          result.put(key, mergedVal);
        }
      }
    }
  }

  private V upperBoundOfValues(V otherVal, V thisVal, boolean shouldWiden) {
    return shouldWiden ? thisVal.widenUpperBound(otherVal) : thisVal.leastUpperBound(otherVal);
  }

  /**
   * Returns true iff this {@link CFAbstractStore} contains a superset of the map entries of the
   * argument {@link CFAbstractStore}. Note that we test the entry keys and values by Java equality,
   * not by any subtype relationship. This method is used primarily to simplify the equals
   * predicate.
   *
   * @param other a store
   * @return true iff this store contains a superset of the map entries of {@code other}
   */
  protected boolean supersetOf(CFAbstractStore<V, S> other) {
    return mapSupersetOf(localVariableValues, other.localVariableValues)
        && mapSupersetOf(iteratedCollectionElements, other.iteratedCollectionElements)
        && Objects.equals(thisValue, other.thisValue)
        && mapSupersetOf(fieldValues, other.fieldValues)
        && mapSupersetOf(arrayValues, other.arrayValues)
        && mapSupersetOf(methodCallExpressions, other.methodCallExpressions)
        && mapSupersetOf(classValues, other.classValues);
  }

  /**
   * Returns true if {@code map} contains every entry of {@code otherMap}, comparing keys and values
   * by {@code equals}.
   *
   * @param <K> the type of the keys, such as {@link LocalVariable}
   * @param map a map in this store, such as {@link #localVariableValues}
   * @param otherMap the corresponding map in another store
   * @return true if {@code map} contains every entry of {@code otherMap}
   */
  private <K> boolean mapSupersetOf(Map<K, V> map, Map<K, V> otherMap) {
    return map.entrySet().containsAll(otherMap.entrySet());
  }

  @Override
  public boolean equals(@Nullable Object o) {
    if (o instanceof CFAbstractStore) {
      @SuppressWarnings("unchecked")
      CFAbstractStore<V, S> other = (CFAbstractStore<V, S>) o;
      return this.supersetOf(other) && other.supersetOf(this);
    } else {
      return false;
    }
  }

  @Override
  public int hashCode() {
    // `equals` is mutual containment of the six maps, so equal stores have equal key sets --
    // except that a subclass may ignore some entries of `fieldValues`, which is why the keys of
    // `fieldValues` are hashed by the overridable `fieldValuesKeysHashCode`.  `Set.hashCode` does
    // not depend on iteration order.
    // This hashes only the keys, not the values, because `CFAbstractValue.hashCode` is not
    // consistent with `CFAbstractValue.equals`: `equals` compares underlying types with
    // `Types.isSameType` and annotations with `AnnotationUtils.areSame`, but `hashCode` uses the
    // identity hash codes of the javac `Type` and of each javac annotation mirror.
    return Objects.hash(
        localVariableValues.keySet(),
        iteratedCollectionElements.keySet(),
        fieldValuesKeysHashCode(),
        arrayValues.keySet(),
        methodCallExpressions.keySet(),
        classValues.keySet());
  }

  /**
   * Returns the contribution of the keys of {@link #fieldValues} to {@link #hashCode}. The result
   * is the hash code of a set of field accesses, as defined by {@link java.util.Set#hashCode}: the
   * sum of the hash codes of its elements.
   *
   * <p>A subclass whose {@code supersetOf} ignores some entries of {@code fieldValues} must
   * override this method to ignore the same entries, so that {@code hashCode} remains consistent
   * with {@code equals}.
   *
   * @return the contribution of the keys of {@code fieldValues} to {@code hashCode}
   */
  protected int fieldValuesKeysHashCode() {
    return fieldValues.keySet().hashCode();
  }

  @SideEffectFree
  @Override
  public String toString() {
    return visualize(new StringCFGVisualizer<>());
  }

  @Override
  public String visualize(CFGVisualizer<?, S, ?> viz) {
    // This cast is guaranteed to be safe, as long as the CFGVisualizer is created by
    // CFGVisualizer<Value, Store, TransferFunction> createCFGVisualizer() of
    // GenericAnnotatedTypeFactory.
    @SuppressWarnings("unchecked")
    CFGVisualizer<V, S, ?> castedViz = (CFGVisualizer<V, S, ?>) viz;
    String internal = internalVisualize(castedViz);
    if (internal.trim().isEmpty()) {
      return this.getClassAndUid() + "()";
    } else {
      return this.getClassAndUid() + "(" + viz.getSeparator() + internal + ")";
    }
  }

  /**
   * Adds a representation of the internal information of this Store to visualizer {@code viz}.
   *
   * @param viz the visualizer
   * @return a representation of the internal information of this {@link Store}
   */
  protected String internalVisualize(CFGVisualizer<V, S, ?> viz) {
    StringJoiner res = new StringJoiner(viz.getSeparator());
    for (LocalVariable lv : ToStringComparator.sorted(localVariableValues.keySet())) {
      res.add(viz.visualizeStoreLocalVar(lv, localVariableValues.get(lv)));
    }
    List<Map.Entry<IteratedCollectionElement, V>> iceEntries =
        new ArrayList<>(iteratedCollectionElements.entrySet());
    // Sort by node uid, which is cheap and deterministic.  Elements of different loops can have the
    // same `toString()`, so sorting by `toString()` would not be deterministic.
    iceEntries.sort(Comparator.comparingLong(e -> e.getKey().node.getUid()));
    for (Map.Entry<IteratedCollectionElement, V> iceEntry : iceEntries) {
      res.add(viz.visualizeStoreIteratedCollectionElt(iceEntry.getKey(), iceEntry.getValue()));
    }
    if (thisValue != null) {
      res.add(viz.visualizeStoreThisVal(thisValue));
    }
    for (FieldAccess fa : ToStringComparator.sorted(fieldValues.keySet())) {
      res.add(viz.visualizeStoreFieldVal(fa, fieldValues.get(fa)));
    }
    for (ArrayAccess fa : ToStringComparator.sorted(arrayValues.keySet())) {
      res.add(viz.visualizeStoreArrayVal(fa, arrayValues.get(fa)));
    }
    for (MethodCall fa : ToStringComparator.sorted(methodCallExpressions.keySet())) {
      res.add(viz.visualizeStoreMethodVals(fa, methodCallExpressions.get(fa)));
    }
    for (ClassName fa : ToStringComparator.sorted(classValues.keySet())) {
      res.add(viz.visualizeStoreClassVals(fa, classValues.get(fa)));
    }
    return res.toString();
  }
}
