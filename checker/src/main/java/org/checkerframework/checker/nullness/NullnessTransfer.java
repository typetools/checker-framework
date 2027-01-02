package org.checkerframework.checker.nullness;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssertTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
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
import com.sun.source.util.TreeScanner;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.RecordComponentElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.initialization.InitializationTransfer;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.block.ExceptionBlock;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.AssertionErrorNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.DeconstructorPatternNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.InstanceOfNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NullLiteralNode;
import org.checkerframework.dataflow.cfg.node.ReturnNode;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.ThrowNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.dataflow.expression.Unknown;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.dataflow.expression.ViewpointAdaptJavaExpression;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFCFGBuilder;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeSystemError;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Transfer function for the non-null type system. Performs the following refinements:
 *
 * <ol>
 *   <li>After an expression is compared with the {@code null} literal, then that expression can
 *       safely be considered {@link NonNull} if the result of the comparison is false or {@link
 *       Nullable} if the result is true.
 *   <li>If an expression is dereferenced, then it can safely be assumed to be non-null in the
 *       future. If it would not be, then the dereference would have raised a {@link
 *       NullPointerException}.
 *   <li>Tracks whether {@link PolyNull} is known to be {@link NonNull} or {@link Nullable} (or not
 *       known to be either).
 * </ol>
 */
public class NullnessTransfer
    extends InitializationTransfer<NullnessValue, NullnessTransfer, NullnessStore> {

  /** The @{@link NonNull} annotation. */
  protected final AnnotationMirror NONNULL;

  /** The @{@link Nullable} annotation. */
  protected final AnnotationMirror NULLABLE;

  /** The @{@link PolyNull} annotation. */
  protected final AnnotationMirror POLYNULL;

  /**
   * Java's Map interface.
   *
   * <p>The qualifiers in this type don't matter -- it is not used as a fully-annotated
   * AnnotatedDeclaredType, but just passed to asSuper().
   */
  protected final AnnotatedDeclaredType MAP_TYPE;

  /** The type factory for the nullness analysis that was passed to the constructor. */
  protected final NullnessAnnotatedTypeFactory nullnessTypeFactory;

  /**
   * The type factory for the map key analysis, or null if the Map Key Checker should not be run.
   */
  protected final @Nullable KeyForAnnotatedTypeFactory keyForTypeFactory;

  /** True if -AassumeKeyFor was provided on the command line. */
  private final boolean assumeKeyFor;

  /**
   * True if -AassumeAssertionsAreDisabled was provided on the command line. Then the CFG omits each
   * assert statement, except one whose detail message activates it with {@code @AssumeAssertion}.
   */
  private final boolean assumeAssertionsDisabled;

  /**
   * True if the invocationPreservesArgumentNullness flag is turned on, meaning that after a method
   * call or constructor invocation, non-null arguments of the invocation (including the receiver)
   * are assumed to still be non-null.
   */
  private final boolean nonNullAssumptionAfterInvocation;

  /** The method {@code Object.toString()}. */
  private final ExecutableElement objectToString;

  /**
   * A cache for {@link #noArgMemberMethods}. Maps a type element and a method name to the result,
   * which is null if the methods cannot be determined. Scanning the arguments of one invocation
   * might look up the same methods many times, as when each suffix of the arguments is scanned.
   */
  private final Map<TypeElement, Map<String, @Nullable List<ExecutableElement>>>
      noArgMemberMethodsCache = new HashMap<>();

  /**
   * Create a new NullnessTransfer for the given analysis.
   *
   * @param analysis nullness analysis
   */
  public NullnessTransfer(NullnessAnalysis analysis) {
    super(analysis);
    this.nullnessTypeFactory = (NullnessAnnotatedTypeFactory) analysis.getTypeFactory();
    Elements elements = nullnessTypeFactory.getElementUtils();
    BaseTypeChecker checker = nullnessTypeFactory.getChecker();
    assumeKeyFor = checker.hasOption("assumeKeyFor");
    assumeAssertionsDisabled = checker.hasOption("assumeAssertionsAreDisabled");
    if (assumeKeyFor) {
      this.keyForTypeFactory = null;
    } else {
      // It is error-prone to put a type factory in a field.  It is OK here because
      // keyForTypeFactory is used only to call methods isMapGet() and isKeyForMap().
      this.keyForTypeFactory =
          nullnessTypeFactory.getTypeFactoryOfSubchecker(KeyForSubchecker.class);
    }

    NONNULL = AnnotationBuilder.fromClass(elements, NonNull.class);
    NULLABLE = AnnotationBuilder.fromClass(elements, Nullable.class);
    POLYNULL = AnnotationBuilder.fromClass(elements, PolyNull.class);

    MAP_TYPE =
        (AnnotatedDeclaredType)
            AnnotatedTypeMirror.createType(
                TypesUtils.typeFromClass(Map.class, analysis.getTypes(), elements),
                nullnessTypeFactory,
                false);

    // The assumption is on if the option is supplied without a value (as in
    // `-AinvocationPreservesArgumentNullness`) or with the value `true`.  It is off if the option
    // is absent or its value is `false`.
    nonNullAssumptionAfterInvocation =
        checker.hasOption("invocationPreservesArgumentNullness")
            && checker.getBooleanOption("invocationPreservesArgumentNullness", true);

    objectToString = TreeUtils.getMethod("java.lang.Object", "toString", 0, analysis.getEnv());
  }

  /**
   * Sets a given {@link Node} to non-null in the given {@code store}. Calls to this method
   * implement case 2.
   *
   * @param store the store to update
   * @param node the node that should be non-null
   */
  protected void makeNonNull(NullnessStore store, Node node) {
    JavaExpression internalRepr = JavaExpression.fromNode(node);
    store.insertValue(internalRepr, NONNULL);
  }

  /** Sets a given {@link Node} {@code node} to non-null in the given {@link TransferResult}. */
  protected void makeNonNull(TransferResult<NullnessValue, NullnessStore> result, Node node) {
    if (result.containsTwoStores()) {
      makeNonNull(result.getThenStore(), node);
      makeNonNull(result.getElseStore(), node);
    } else {
      makeNonNull(result.getRegularStore(), node);
    }
  }

  /**
   * If {@code node} is non-null in {@code storeBeforeInvocation}, sets {@code node} to non-null in
   * each exceptional store of {@code result}.
   *
   * @param result the transfer result of a method invocation
   * @param node the receiver or an argument of the method invocation
   * @param storeBeforeInvocation the store after the receiver and all the arguments have been
   *     evaluated, but before the method is invoked. It accounts for an argument that assigns to
   *     {@code node}, as in {@code m(x, x = null)}.
   */
  private void preserveNonNullInExceptionalStores(
      TransferResult<NullnessValue, NullnessStore> result,
      Node node,
      NullnessStore storeBeforeInvocation) {
    Map<TypeMirror, NullnessStore> exceptionalStores = result.getExceptionalStores();
    JavaExpression expr = JavaExpression.fromNode(node);
    if (exceptionalStores == null || !CFAbstractStore.canInsertJavaExpression(expr)) {
      return;
    }
    NullnessValue valueBeforeInvocation = storeBeforeInvocation.getValue(expr);
    if (valueBeforeInvocation == null
        || !AnnotationUtils.containsSame(valueBeforeInvocation.getAnnotations(), NONNULL)) {
      return;
    }
    for (NullnessStore exceptionalStore : exceptionalStores.values()) {
      makeNonNull(exceptionalStore, node);
    }
  }

  /**
   * Refine the given result to @NonNull.
   *
   * @param result the transfer result whose result value to refine
   */
  protected void refineToNonNull(TransferResult<NullnessValue, NullnessStore> result) {
    NullnessValue oldResultValue = result.getResultValue();
    NullnessValue refinedResultValue =
        analysis.createSingleAnnotationValue(NONNULL, oldResultValue.getUnderlyingType());
    NullnessValue newResultValue = refinedResultValue.mostSpecific(oldResultValue, null);
    result.setResultValue(newResultValue);
  }

  @Override
  protected @Nullable NullnessValue finishValue(
      @Nullable NullnessValue value, NullnessStore store) {
    value = super.finishValue(value, store);
    if (value != null) {
      value = withPolyNull(value, store.isPolyNullNonNull(), store.isPolyNullNull());
    }
    return value;
  }

  @Override
  protected @Nullable NullnessValue finishValue(
      @Nullable NullnessValue value, NullnessStore thenStore, NullnessStore elseStore) {
    value = super.finishValue(value, thenStore, elseStore);
    if (value != null) {
      value =
          withPolyNull(
              value,
              thenStore.isPolyNullNonNull() && elseStore.isPolyNullNonNull(),
              thenStore.isPolyNullNull() && elseStore.isPolyNullNull());
    }
    return value;
  }

  /**
   * Returns a value like {@code value}, but whose poly-null fields have the given values. Returns
   * {@code value} itself if its fields already have those values.
   *
   * <p>This method does not set the fields of {@code value} in place, because {@code value} might
   * be aliased: it might be the value that a store holds for some expression, or the value of some
   * other node.
   *
   * @param value a value
   * @param isPolyNullNonNull true if {@link PolyNull} is known to be {@link NonNull}
   * @param isPolyNullNull true if {@link PolyNull} is known to be {@link Nullable}
   * @return a value like {@code value}, but whose poly-null fields have the given values
   */
  private NullnessValue withPolyNull(
      NullnessValue value, boolean isPolyNullNonNull, boolean isPolyNullNull) {
    if (value.isPolyNullNonNull == isPolyNullNonNull && value.isPolyNullNull == isPolyNullNull) {
      return value;
    }
    NullnessValue result =
        new NullnessValue(
            analysis, new AnnotationMirrorSet(value.getAnnotations()), value.getUnderlyingType());
    result.isPolyNullNonNull = isPolyNullNonNull;
    result.isPolyNullNull = isPolyNullNull;
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Furthermore, this method refines the type to {@code NonNull} for the appropriate branch if
   * an expression is compared to the {@code null} literal (listed as case 1 in the class
   * description).
   */
  @Override
  protected TransferResult<NullnessValue, NullnessStore> strengthenAnnotationOfEqualTo(
      TransferResult<NullnessValue, NullnessStore> res,
      Node firstNode,
      Node secondNode,
      NullnessValue firstValue,
      NullnessValue secondValue,
      boolean notEqualTo) {
    res =
        super.strengthenAnnotationOfEqualTo(
            res, firstNode, secondNode, firstValue, secondValue, notEqualTo);
    if (firstNode instanceof NullLiteralNode) {
      NullnessStore thenStore = res.getThenStore();
      NullnessStore elseStore = res.getElseStore();

      List<Node> secondParts = splitAssignments(secondNode);
      for (Node secondPart : secondParts) {
        JavaExpression secondInternal = JavaExpression.fromNode(secondPart);
        if (CFAbstractStore.canInsertJavaExpression(secondInternal)) {
          thenStore = thenStore == null ? res.getThenStore() : thenStore;
          elseStore = elseStore == null ? res.getElseStore() : elseStore;
          if (notEqualTo) {
            thenStore.insertValue(secondInternal, NONNULL);
          } else {
            elseStore.insertValue(secondInternal, NONNULL);
          }
        }
      }

      if (secondValue != null
          && nullnessTypeFactory.containsSameByClass(
              secondValue.getAnnotations(), PolyNull.class)) {
        thenStore = thenStore == null ? res.getThenStore() : thenStore;
        elseStore = elseStore == null ? res.getElseStore() : elseStore;
        // TODO: methodTree is null for lambdas.  Handle that case.  See Issue3850.java.
        MethodTree methodTree = analysis.getEnclosingMethod(secondNode.getTree());
        ExecutableElement methodElem =
            methodTree == null ? null : TreeUtils.elementFromDeclaration(methodTree);
        if (notEqualTo) {
          elseStore.setPolyNullNull(true);
          if (methodElem != null && polyNullIsNonNull(methodElem, thenStore)) {
            thenStore.setPolyNullNonNull(true);
          }
        } else {
          thenStore.setPolyNullNull(true);
          if (methodElem != null && polyNullIsNonNull(methodElem, elseStore)) {
            elseStore.setPolyNullNonNull(true);
          }
        }
      }

      if (thenStore != null) {
        return new ConditionalTransferResult<>(res.getResultValue(), thenStore, elseStore);
      }
    }
    return res;
  }

  /**
   * Returns true if every formal parameter that is declared as @PolyNull is currently known to be
   * non-null.
   *
   * @param method a method
   * @param s a store
   * @return true if every formal parameter declared as @PolyNull is non-null
   */
  private boolean polyNullIsNonNull(ExecutableElement method, NullnessStore s) {
    // No need to check the receiver, which is always non-null.
    for (VariableElement var : method.getParameters()) {
      AnnotatedTypeMirror varType = atypeFactory.fromElement(var);

      if (containsPolyNullNotAtTopLevel(varType)) {
        return false;
      }

      if (varType.hasPrimaryAnnotation(POLYNULL)) {
        NullnessValue v = s.getValue(new LocalVariable(var));
        if (!AnnotationUtils.containsSameByName(v.getAnnotations(), NONNULL)) {
          return false;
        }
      }
    }
    return true;
  }

  /**
   * A scanner that returns true if there is an occurrence of @PolyNull that is not at the top
   * level.
   */
  // Not static so it can access field POLYNULL.
  private class ContainsPolyNullNotAtTopLevelScanner
      extends SimpleAnnotatedTypeScanner<Boolean, Void> {
    /**
     * True if the top-level type has not yet been processed (by the first call to defaultAction).
     */
    private boolean isTopLevel = true;

    /** Create a ContainsPolyNullNotAtTopLevelScanner. */
    ContainsPolyNullNotAtTopLevelScanner() {
      super(Boolean::logicalOr, false);
    }

    @Override
    protected Boolean defaultAction(AnnotatedTypeMirror type, Void p) {
      if (isTopLevel) {
        isTopLevel = false;
        return false;
      } else {
        return type.hasPrimaryAnnotation(POLYNULL);
      }
    }
  }

  /**
   * Returns true if there is an occurrence of @PolyNull that is not at the top level.
   *
   * @param t a type
   * @return true if there is an occurrence of @PolyNull that is not at the top level
   */
  private boolean containsPolyNullNotAtTopLevel(AnnotatedTypeMirror t) {
    return new ContainsPolyNullNotAtTopLevelScanner().visit(t);
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitArrayAccess(
      ArrayAccessNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitArrayAccess(n, p);
    makeNonNull(result, n.getArray());
    return result;
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitInstanceOf(
      InstanceOfNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitInstanceOf(n, p);
    NullnessStore thenStore = result.getThenStore();
    NullnessStore elseStore = result.getElseStore();
    // `n` evaluates to true only if its operand is non-null.  So, in the then store, the operand
    // is non-null, and so is the binding variable of `n`'s pattern, if that pattern is a type
    // pattern.
    makeNonNull(thenStore, n.getOperand());
    LocalVariableNode bindingVar = n.getBindingPatternVariable();
    if (bindingVar != null) {
      makeNonNull(thenStore, bindingVar);
    }
    return new ConditionalTransferResult<>(result.getResultValue(), thenStore, elseStore);
  }

  @Override
  protected void refineCaseLabelBindingVariable(
      NullnessStore store, VariableTree varTree, ExpressionTree selector) {
    super.refineCaseLabelBindingVariable(store, varTree, selector);
    // A type pattern that is a case label does not match null (JLS 14.11.1.2).
    store.insertValue(JavaExpression.fromVariableTree(varTree), NONNULL);
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitDeconstructorPattern(
      DeconstructorPatternNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitDeconstructorPattern(n, p);
    Tree recordPattern = n.getTree();
    assert recordPattern != null : "@AssumeAssertion(nullness): a pattern node has a tree";
    List<Node> nestedPatterns = n.getNestedPatterns();
    for (int i = 0; i < nestedPatterns.size(); i++) {
      // A type pattern that is not unconditional for the type of its record component does not
      // match null (JLS 14.30.2).
      if (nestedPatterns.get(i) instanceof LocalVariableNode bindingVar
          && !nullnessTypeFactory.isUnconditionalNestedTypePattern(recordPattern, i)) {
        makeNonNull(result, bindingVar);
      }
    }
    return result;
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitFieldAccess(
      FieldAccessNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitFieldAccess(n, p);
    // The receiver of an instance field access is non-null. A static field access does not
    // ensure that the receiver is non-null.
    if (!n.isStatic()) {
      makeNonNull(result, n.getReceiver());
    }
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Furthermore, this method refines the qualifier of a qualified superclass constructor
   * invocation, such as {@code outer} in {@code outer.super(outer.number)}, to non-null. Such an
   * invocation tests its qualifier for nullness before it evaluates its arguments (JLS 8.8.7.1), so
   * the arguments may assume that the qualifier is non-null. The refinement applies only on the
   * normal successor; the {@code NullPointerException} edge gets the store before the access.
   *
   * <p>Any other method invocation tests its receiver for nullness after it evaluates its
   * arguments, and {@link #visitMethodInvocation} refines the receiver.
   *
   * <p>If the method has no parameters and its receiver is a reference cast or an assignment, as in
   * {@code ((Boolean) b).booleanValue()} or the unboxing of the condition of {@code if (b =
   * other)}, then this method also refines the cast's operand and the assignment's target to
   * non-null.
   */
  @Override
  public TransferResult<NullnessValue, NullnessStore> visitMethodAccess(
      MethodAccessNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitMethodAccess(n, p);
    // The only method access of a constructor is that of an explicit constructor invocation,
    // `this(...)` or `super(...)`, whose receiver is tested before the arguments.  A `this` or
    // `super` receiver is always non-null.
    Node receiver = n.getReceiver();
    if (n.getMethod().getKind() == ElementKind.CONSTRUCTOR
        && !(receiver instanceof ThisNode)
        && !(receiver instanceof SuperNode)) {
      makeNonNull(result, receiver);
    }
    // If the receiver is a reference cast, as in `((Boolean) b).booleanValue()` or the unboxing
    // of `(Boolean) b` in `((Boolean) b) && flag`, then the cast's operand is non-null too:  a
    // reference cast does not change the reference, and the method access immediately follows
    // the cast.  Likewise for the targets of an assignment in the receiver.
    // Do this only for a method without parameters, such as an unboxing method.  The method access
    // follows the arguments, and evaluating an argument might reassign an assignment's target, as
    // in `(a = x).m(a = null)`.
    // Refine a cast's operand only if evaluating the operand cannot change what it denotes, as
    // evaluating the operand of `(Boolean) h.values[(h = other).ZERO]` does.
    if (!n.isStatic() && n.getMethod().getParameters().isEmpty()) {
      // The exceptional successors of the invocation see these refinements, so the invoked method
      // must not be able to undo them.
      boolean mayHaveSideEffects =
          !nonNullAssumptionAfterInvocation && !atypeFactory.isSideEffectFree(n.getMethod());
      while (receiver instanceof TypeCastNode cast && isReferenceCast(cast)) {
        receiver = cast.getOperand();
        JavaExpression operandExpr = JavaExpression.fromNode(receiver);
        if (isVariableOrFieldPath(operandExpr)
            && !(mayHaveSideEffects && mayChangeByOtherCode(operandExpr))) {
          makeNonNull(result, receiver);
        }
      }
      makeAssignmentTargetsNonNull(result, receiver, mayHaveSideEffects);
    }
    return result;
  }

  /**
   * If {@code node}, whose value is non-null, is an assignment, then makes its target non-null, and
   * likewise for each assignment nested in its right-hand side, as in {@code (b = (c =
   * other)).booleanValue()} or the unboxing of the condition of {@code if (b = other)}. Each such
   * target holds the value of {@code node}, provided that it is stable: no evaluation follows the
   * assignment except that of the enclosing assignments, and those write the same value. This
   * method does not refine a right-hand side that is not an assignment, because the enclosing
   * assignments might change what it denotes, as in {@code (x = x.next).hashCode()}.
   *
   * <p>After an enclosing assignment to a static field, this method refines only local variables.
   * Such an assignment might initialize the field's class, whose initializer might write a field
   * that a nested assignment wrote, as in {@code (Lazy.value = (Inner.value = other))}.
   *
   * @param result the transfer result to update
   * @param node a node whose value is non-null
   * @param mayHaveSideEffects true if code with side effects runs next; then this method does not
   *     refine a target that other code can assign
   */
  private void makeAssignmentTargetsNonNull(
      TransferResult<NullnessValue, NullnessStore> result, Node node, boolean mayHaveSideEffects) {
    // True if an enclosing assignment writes a static field.
    boolean afterStaticFieldAssignment = false;
    while (true) {
      if (node instanceof TypeCastNode cast && isReferenceCast(cast)) {
        node = cast.getOperand();
      } else if (node instanceof AssignmentNode assignment) {
        Node target = assignment.getTarget();
        JavaExpression targetJe = JavaExpression.fromNode(target);
        if ((afterStaticFieldAssignment
                ? targetJe instanceof LocalVariable
                : isStableAssignmentTarget(target))
            && !(mayHaveSideEffects && mayChangeByOtherCode(targetJe))) {
          makeNonNull(result, target);
        }
        if (targetJe instanceof FieldAccess fieldAccess && fieldAccess.isStatic()) {
          afterStaticFieldAssignment = true;
        }
        node = assignment.getExpression();
      } else {
        return;
      }
    }
  }

  /**
   * Returns true if {@code cast} converts a reference to a reference type, so that its value is the
   * same reference as its operand.
   *
   * @param cast a cast
   * @return true if {@code cast} is a reference cast
   */
  private static boolean isReferenceCast(TypeCastNode cast) {
    return !cast.getType().getKind().isPrimitive()
        && !cast.getOperand().getType().getKind().isPrimitive();
  }

  /**
   * Returns true if {@code je} is a local variable, a static field, or a (possibly nested) field of
   * a local variable, a static field, {@code this}, or {@code super}, as in {@code p.next.flag}.
   * Evaluating such an expression only reads variables, so it does not change what the expression
   * denotes.
   *
   * <p>Unlike {@link #isStableAssignmentTarget}, this method permits a field of any variable. It is
   * for an expression whose value is used immediately, whereas the right-hand side of an assignment
   * is evaluated after the assignment's target.
   *
   * @param je an expression
   * @return true if {@code je} is a variable or a sequence of field accesses that starts at a
   *     variable, {@code this}, {@code super}, or a class name
   */
  private static boolean isVariableOrFieldPath(JavaExpression je) {
    if (je instanceof LocalVariable) {
      return true;
    }
    if (je instanceof FieldAccess fieldAccess) {
      JavaExpression fieldReceiver = fieldAccess.getReceiver();
      return fieldReceiver instanceof ThisReference
          || fieldReceiver instanceof SuperReference
          || fieldReceiver instanceof ClassName
          || isVariableOrFieldPath(fieldReceiver);
    }
    return false;
  }

  /**
   * Returns true if {@code target}, the target of an assignment, denotes the same variable after
   * the assignment as when it was evaluated. That is the case for a local variable, and for a field
   * of {@code this} or {@code super} or a static field. It might not be the case for another
   * target, because the right-hand side of the assignment might change what the target denotes. For
   * example, in {@code p.f = (p = q).g}, the assignment writes the field {@code f} of the original
   * value of {@code p}, so after the assignment, {@code p.f} is the field {@code f} of {@code q}.
   *
   * @param target the target of an assignment
   * @return true if {@code target} denotes the same variable after the assignment as when it was
   *     evaluated
   */
  private static boolean isStableAssignmentTarget(Node target) {
    JavaExpression je = JavaExpression.fromNode(target);
    if (je instanceof LocalVariable) {
      return true;
    }
    if (je instanceof FieldAccess fieldAccess) {
      JavaExpression fieldReceiver = fieldAccess.getReceiver();
      return fieldReceiver instanceof ThisReference
          || fieldReceiver instanceof SuperReference
          || fieldReceiver instanceof ClassName;
    }
    return false;
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitThrow(
      ThrowNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitThrow(n, p);
    makeNonNull(result, n.getExpression());
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>For a method annotated {@link org.checkerframework.dataflow.qual.AssertMethod}, the CFG
   * models the path on which the assertion fails by an {@code AssertionErrorNode} for the
   * invocation, followed by a synthetic {@code ThrowNode}; that path bypasses the invocation's
   * {@code MethodInvocationNode}. On that path, the method was invoked, so its receiver is
   * non-null. This method refines the receiver as {@link #visitMethodInvocation} does on the
   * exceptional successors of an invocation: if the receiver is refined after normal completion, or
   * if the store's handling of the method's side effects (such as a {@link
   * org.checkerframework.dataflow.qual.SideEffectsOnly} annotation) determines that the method
   * cannot change the receiver expression. The method's postconditions, which hold only after
   * normal completion, are not used. A {@code NullPointerException} for a null receiver is thrown
   * by the {@code AssertionErrorNode} itself, so its exceptional successor gets the unrefined
   * store.
   */
  @Override
  public TransferResult<NullnessValue, NullnessStore> visitAssertionError(
      AssertionErrorNode n, TransferInput<NullnessValue, NullnessStore> in) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitAssertionError(n, in);
    if (!(n.getTree() instanceof MethodInvocationTree tree)) {
      return result;
    }
    ExecutableElement method = TreeUtils.elementFromUse(tree);
    ExpressionTree receiverTree = TreeUtils.getReceiverTree(tree);
    if (ElementUtils.isStatic(method) || receiverTree == null) {
      return result;
    }
    JavaExpression receiverExpr = JavaExpression.fromTree(receiverTree);
    if (receiverExpr instanceof ThisReference
        || receiverExpr instanceof SuperReference
        || !CFAbstractStore.canInsertJavaExpression(receiverExpr)) {
      return result;
    }
    // As in visitMethodInvocation, the refinement applies to the receiver expression, so it is
    // skipped if evaluating the arguments might reassign the receiver expression.
    if (argumentsMayReassign(tree.getArguments(), receiverExpr, in.getRegularStore())) {
      return result;
    }
    if (nonNullAssumptionAfterInvocation
        || atypeFactory.isSideEffectFree(method)
        || atypeFactory.hasDoesNotUnrefineReceiver(method)
        || !mayChangeByOtherCode(receiverExpr)
        || sideEffectsPreserveNonNullReceiver(tree, in.getRegularStore())) {
      if (result.containsTwoStores()) {
        result.getThenStore().insertValue(receiverExpr, NONNULL);
        result.getElseStore().insertValue(receiverExpr, NONNULL);
      } else {
        result.getRegularStore().insertValue(receiverExpr, NONNULL);
      }
    }
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>When the invocationPreservesArgumentNullness flag is turned on, the receiver and arguments
   * that are passed to non-null parameters in a method call or constructor invocation are unsoundly
   * assumed to be non-null after the invocation. If the invocation throws an exception, this
   * assumption applies only to an argument that was non-null before the invocation, and to the
   * receiver, which was non-null because the invoked method was entered.
   *
   * <p>When the flag is turned off, the analysis is sound: the receiver is made non-null only if
   * the method is SideEffectFree, the receiver is unassignable, the method is annotated {@link
   * org.checkerframework.framework.qual.DoesNotUnrefineReceiver}, or the receiver expression
   * contains no method call and the store's handling of method side effects (which accounts for
   * {@link org.checkerframework.dataflow.qual.SideEffectsOnly}) determines that the method cannot
   * change the receiver expression. Similar logic is applied to the arguments of the invocation.
   *
   * <p>The receiver of a static method invocation is never made non-null, because the invocation
   * does not dereference it.
   *
   * <p>Provided that m is of a type that implements interface java.util.Map:
   *
   * <ul>
   *   <li>Given a call m.get(k), if k is @KeyFor("m") and m's value type is @NonNull, then the
   *       result is @NonNull in the thenStore and elseStore of the transfer result.
   * </ul>
   */
  @Override
  public TransferResult<NullnessValue, NullnessStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<NullnessValue, NullnessStore> in) {
    // The call to `super.visitMethodInvocation()` side-effects the input store.
    NullnessStore storeBeforeInvocation =
        nonNullAssumptionAfterInvocation ? in.getRegularStore().copy() : null;

    MethodInvocationTree tree = n.getTree();
    ExecutableElement method = n.getTarget().getMethod();

    boolean isMethodSideEffectFree = atypeFactory.isSideEffectFree(method);
    Node receiver = n.getTarget().getReceiver();
    // A static method invocation does not dereference its receiver.
    // The receiver is refined here, after the invocation completes normally.  A call tests its
    // receiver for nullness after evaluating its arguments (at the MethodAccessNode, which follows
    // the arguments), so neither the arguments nor a handler for the NullPointerException may
    // assume that the receiver is non-null.  (A qualified superclass constructor invocation tests
    // its receiver before the arguments; see visitMethodAccess.)
    // The refinement applies to the receiver expression, not to the value that was evaluated
    // before the arguments, so it is skipped if evaluating the arguments might reassign the
    // receiver expression, as in `r.m(r = null)`.  It is also skipped for a synthetic invocation
    // that has no tree, whose arguments cannot be examined.
    // A method annotated @DoesNotUnrefineReceiver does not reassign its receiver expression.
    JavaExpression receiverExpr = JavaExpression.fromNode(receiver);
    boolean receiverMayBeRefined =
        !n.getTarget().isStatic()
            && tree != null
            && !argumentsMayReassign(tree.getArguments(), receiverExpr, in.getRegularStore());
    // True if the invoked method cannot make the receiver expression null.
    boolean refineReceiver =
        receiverMayBeRefined
            && (nonNullAssumptionAfterInvocation
                || isMethodSideEffectFree
                || atypeFactory.hasDoesNotUnrefineReceiver(method)
                || !mayChangeByOtherCode(receiverExpr));

    // The exceptional successors of the invocation get the exceptional stores that
    // super.visitMethodInvocation creates, which account for the side effects of the invoked
    // method.  A `this` or `super` receiver is always non-null, so its exceptional successors need
    // no refinement.
    // The receiver is refined on the exceptional successors if it is refined after normal
    // completion, or if the store's side-effect analysis determines that the invoked method cannot
    // change the receiver expression.  The postconditions of the method, which hold only after
    // normal completion, are not used.
    boolean refineReceiverOnException =
        receiverMayBeRefined
            && n.getBlock() instanceof ExceptionBlock
            && !(receiver instanceof ThisNode)
            && !(receiver instanceof SuperNode)
            && (refineReceiver || sideEffectsPreserveNonNullReceiver(n, in.getRegularStore()));

    if (receiverMayBeRefined
        && !refineReceiver
        && storeTracksChangesTo(receiverExpr)
        && !sideEffectsOnlyMayChangeUnnoticed(n, receiverExpr)) {
      // The invoked method might make the receiver expression null.  Refine the receiver in the
      // store before the invocation, so that super.visitMethodInvocation discards the refinement
      // exactly if the store's side-effect analysis (for example, of a @SideEffectsOnly
      // annotation) determines that the invoked method might change the receiver expression.
      // The store's analysis is unsound for two array accesses that might denote the same element
      // for a write through an object that might be the receiver of a field access, and for a
      // static field accessed through different qualifiers, so the receiver is not refined in
      // those cases.
      // super.visitMethodInvocation creates the exceptional stores from `in` too, and discards the
      // refinement from them under the same condition.  That is sound, because an exception that
      // `n` throws comes from the invoked method; see refineReceiverOnExceptionalSuccessors.
      if (in.containsTwoStores()) {
        // in.getRegularStore() would return a new store, the least upper bound of these two.
        makeNonNull(in.getThenStore(), receiver);
        makeNonNull(in.getElseStore(), receiver);
      } else {
        makeNonNull(in.getRegularStore(), receiver);
      }
    }

    TransferResult<NullnessValue, NullnessStore> result = super.visitMethodInvocation(n, in);

    if (refineReceiver) {
      // Make receiver non-null.
      makeNonNull(result, receiver);
    }
    if (refineReceiverOnException) {
      refineReceiverOnExceptionalSuccessors(n, result);
    } else if (storeBeforeInvocation != null && !n.getTarget().isStatic()) {
      // Evaluating the arguments might have reassigned the receiver expression, but
      // storeBeforeInvocation accounts for that.
      preserveNonNullInExceptionalStores(result, receiver, storeBeforeInvocation);
    }

    // The refinements below examine the arguments in the tree.  A call that a CFG builder inserted,
    // such as an unboxing call, might have no tree; it is not refined.  An unboxing call has no
    // arguments and is not a call to Map.get.
    if (tree == null) {
      return result;
    }

    // For all formal parameters with a non-null annotation, make the actual argument non-null.
    // The point of this is to prevent cascaded errors -- the Nullness Checker will issue a
    // warning for the method invocation, but not for subsequent uses of the argument.  See test
    // case FlowNullness.java.
    // As for the receiver, the refinement is skipped if evaluating a later argument might reassign
    // the argument expression, as in `r.m(r, r = null)`.
    AnnotatedExecutableType methodType = nullnessTypeFactory.getAnnotatedType(method);
    List<AnnotatedTypeMirror> methodParams = methodType.getParameterTypes();
    List<? extends ExpressionTree> methodArgs = tree.getArguments();
    for (int i = 0; i < methodParams.size() && i < methodArgs.size(); ++i) {
      if (methodParams.get(i).hasPrimaryAnnotation(NONNULL)) {
        // Use the same expression that makeNonNull refines.
        JavaExpression argExpr = JavaExpression.fromNode(n.getArgument(i));
        if ((nonNullAssumptionAfterInvocation
                || isMethodSideEffectFree
                || !mayChangeByOtherCode(argExpr))
            && !argumentsMayReassign(
                methodArgs.subList(i + 1, methodArgs.size()), argExpr, in.getRegularStore())) {
          makeNonNull(result, n.getArgument(i));
        }
        if (storeBeforeInvocation != null) {
          // There is no need to call argumentsMayReassign, because storeBeforeInvocation accounts
          // for a later argument that reassigns this one.
          // This call has no effect on the array of variable arguments, which the next `if`
          // statement handles, because the store cannot contain an array creation expression.
          preserveNonNullInExceptionalStores(result, n.getArgument(i), storeBeforeInvocation);
        }
      }
    }
    if (storeBeforeInvocation != null && TreeUtils.isVarargsCall(tree)) {
      // The CFG packs the variable arguments into an array.  Handle each of them.  Only the
      // nullness of the array's component type matters, not that of the array itself, which is
      // nullable in `void m(Object @Nullable ... args)`.
      int varargsIndex = methodParams.size() - 1;
      AnnotatedTypeMirror componentType =
          ((AnnotatedArrayType) methodParams.get(varargsIndex)).getComponentType();
      if (componentType.hasPrimaryAnnotation(NONNULL)
          && n.getArgument(varargsIndex) instanceof ArrayCreationNode varargsArray) {
        for (Node vararg : varargsArray.getInitializers()) {
          preserveNonNullInExceptionalStores(result, vararg, storeBeforeInvocation);
        }
      }
    }

    // Refine result to @NonNull if n is an invocation of Map.get, the argument is a key for
    // the map, and the map's value type is not @Nullable.
    if (nullnessTypeFactory.isMapGet(n)) {
      boolean isKeyFor;
      if (keyForTypeFactory != null) {
        String mapName = JavaExpression.fromNode(receiver).toString();
        isKeyFor = keyForTypeFactory.isKeyForMap(mapName, methodArgs.get(0));
      } else {
        isKeyFor = assumeKeyFor;
      }
      if (isKeyFor) {
        @SuppressWarnings("nullness:assignment") // Map.get has a receiver
        @NonNull AnnotatedTypeMirror receiverType = nullnessTypeFactory.getReceiverType(tree);
        if (!isValueTypeNullable(receiverType)) {
          makeNonNull(result, n);
          refineToNonNull(result);
        }
      }
    }

    return result;
  }

  /**
   * Refines the receiver of {@code n} to non-null in each exceptional store of {@code result}. An
   * exception that {@code n} throws comes from the invoked method, which the invocation entered
   * only because the receiver is non-null.
   *
   * <p>This is sound because the {@code NullPointerException} for a null receiver does not come
   * from {@code n}, but from its {@code MethodAccessNode}, which precedes {@code n}. That is true
   * both for an invocation in source code and for a synthetic invocation, such as the {@code
   * iterator()} call of an enhanced {@code for} loop. A handler that the {@code MethodAccessNode}'s
   * {@code NullPointerException} edge reaches, such as a handler for {@code NullPointerException}
   * or {@code RuntimeException}, merges in the unrefined store from that edge, so the receiver is
   * not non-null there.
   *
   * @param n a method invocation whose receiver should be refined
   * @param result the transfer result for {@code n}; its exceptional stores, which {@code
   *     CFAbstractTransfer.visitMethodInvocation} supplies, are side-effected by this method
   */
  private void refineReceiverOnExceptionalSuccessors(
      MethodInvocationNode n, TransferResult<NullnessValue, NullnessStore> result) {
    Map<TypeMirror, NullnessStore> exceptionalStores = result.getExceptionalStores();
    if (exceptionalStores == null) {
      return;
    }
    Node receiver = n.getTarget().getReceiver();
    for (NullnessStore exceptionalStore : exceptionalStores.values()) {
      makeNonNull(exceptionalStore, receiver);
    }
  }

  /**
   * Returns true if the store's handling of the side effects of {@code n} (which accounts for
   * {@link org.checkerframework.dataflow.qual.SideEffectsOnly}, unassignable fields, and monotonic
   * fields) keeps a non-null receiver non-null. Unlike the store after {@code n} completes
   * normally, the result does not depend on the postconditions of the invoked method, which hold
   * only after normal completion. Returns false for a receiver whose side effects the store does
   * not track (see {@link #storeTracksChangesTo}).
   *
   * @param n a method invocation
   * @param storeBefore the store before {@code n}; is not side-effected
   * @return true if the side effects of {@code n} cannot make its receiver expression null
   */
  private boolean sideEffectsPreserveNonNullReceiver(
      MethodInvocationNode n, NullnessStore storeBefore) {
    Node receiver = n.getTarget().getReceiver();
    JavaExpression receiverExpr = JavaExpression.fromNode(receiver);
    if (!CFAbstractStore.canInsertJavaExpression(receiverExpr)
        || !storeTracksChangesTo(receiverExpr)
        || sideEffectsOnlyMayChangeUnnoticed(n, receiverExpr)) {
      return false;
    }
    NullnessStore store = storeBefore.copy();
    store.insertValue(receiverExpr, NONNULL);
    store.updateForMethodCall(n, null);
    NullnessValue value = store.getValue(receiverExpr);
    return value != null && AnnotationUtils.containsSameByName(value.getAnnotations(), NONNULL);
  }

  /**
   * Returns true if the store's handling of the side effects of the invocation {@code tree} keeps a
   * non-null receiver non-null, as {@link #sideEffectsPreserveNonNullReceiver(MethodInvocationNode,
   * NullnessStore)} determines for the invocation's {@link MethodInvocationNode}. Returns false if
   * the CFG has no such node.
   *
   * @param tree a method invocation
   * @param storeBefore the store before the invocation; is not side-effected
   * @return true if the side effects of {@code tree} cannot make its receiver expression null
   */
  private boolean sideEffectsPreserveNonNullReceiver(
      MethodInvocationTree tree, NullnessStore storeBefore) {
    // Use the nodes before conversion:  if the invocation's value is converted, as when an int
    // result is widened to a long variable, getNodesForTree returns the conversion node rather
    // than the invocation.
    Set<Node> nodes = analysis.getUnconvertedNodesForTree(tree);
    if (nodes == null) {
      return false;
    }
    for (Node node : nodes) {
      if (node instanceof MethodInvocationNode invocation) {
        return sideEffectsPreserveNonNullReceiver(invocation, storeBefore);
      }
    }
    return false;
  }

  /**
   * Returns true if the method that {@code n} invokes is annotated {@link
   * org.checkerframework.dataflow.qual.SideEffectsOnly} with an expression whose modification might
   * change the value of {@code expr}, even if the store retains its refinement. That is the case
   * for an expression that contains an array access that {@linkplain #mayAccessSameArrayElement
   * might denote the same element} as an array access in {@code expr}: two array accesses might
   * denote the same element, as {@code a[i]} and {@code a[0]} do when {@code i} is 0, but {@link
   * CFAbstractStore#mayChangeValue} returns false for them. It is also the case for an expression
   * that {@linkplain #mayWriteThroughAliasedBase might be the receiver of a field access} in {@code
   * expr}, as {@code this} might be {@code other} in {@code other.f}. It is also the case for a
   * {@linkplain #containsStaticFieldAccess static field that {@code expr} accesses} through a
   * different qualifier, as {@code this.f} and {@code B.f} might denote the same static field.
   * Finally, it is the case if an expression of the annotation {@linkplain
   * #sideEffectsOnlyMentionsEnclosingInstance refers to an enclosing instance}, such as {@code
   * Outer.this.f}, which viewpoint adaptation replaces by the receiver of the call.
   *
   * @param n a method invocation
   * @param expr an expression
   * @return true if modifying a {@code @SideEffectsOnly} expression of the invoked method might
   *     change {@code expr}, though the store does not notice
   */
  private boolean sideEffectsOnlyMayChangeUnnoticed(MethodInvocationNode n, JavaExpression expr) {
    List<JavaExpression> seOnlyExprs = analysis.getSideEffectsOnlyExpressions(n);
    if (seOnlyExprs == null) {
      // The store's handling of the side effects of a method without a @SideEffectsOnly
      // annotation is sound.
      return false;
    }
    if (sideEffectsOnlyMentionsEnclosingInstance(n.getTarget().getMethod())) {
      return true;
    }
    JavaExpression exprWithThis = JavaExpression.superToThis(expr);
    for (JavaExpression seOnlyExpr : seOnlyExprs) {
      if (mayAccessSameArrayElement(expr, seOnlyExpr)
          || mayWriteThroughAliasedBase(exprWithThis, seOnlyExpr)
          || containsStaticFieldAccess(expr, seOnlyExpr)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if an array access in {@code expr} and an array access in {@code seOnlyExpr} might
   * denote the same array element, or might be changed by a write through such an element. Two
   * accesses of the same array whose indices are different constants, such as {@code a[1]} and
   * {@code a[0]}, never denote the same element. Every other pair of array accesses might.
   *
   * <p>The different-constants shortcut applies only if the array access in {@code expr} is {@code
   * expr} itself. A method that may modify {@code a[0]} may also modify what is reachable through
   * it, and {@code a[0]} and {@code a[1]} might be the same object. So such a method might change
   * {@code a[1][1]} or {@code a[1].f}, though not {@code a[1]}.
   *
   * <p>The shortcut also applies only if the two array accesses are of syntactically the same
   * array. Otherwise, the array in {@code expr} might be reachable through the element in {@code
   * seOnlyExpr}: a method that may modify {@code a[0]} might change {@code row[1]} if {@code row}
   * is {@code a[0]}.
   *
   * <p>An element of primitive type, such as {@code counts[0]} of an {@code int[]}, refers to no
   * object, so modifying it can change only that element. So an array access in {@code seOnlyExpr}
   * whose type is primitive overlaps only an array access in {@code expr} of the same primitive
   * type: an {@code int[]} is never the same array as an array of another type.
   *
   * <p>Only the location that is written matters, not the array accesses that locate it. If {@code
   * seOnlyExpr} is a field access, such as {@code a[i].count}, then modifying it writes a field,
   * not the element {@code a[i]}, so it cannot change {@code a[i]} or {@code a[0]}. The store
   * handles an access of the same field through a receiver that might be the same object, such as
   * {@code a[0].count}, and {@link #mayWriteThroughAliasedBase} handles a write through the field's
   * value.
   *
   * @param expr an expression
   * @param seOnlyExpr an expression that a method might modify
   * @return true if an array access in {@code expr} might denote the same element as an array
   *     access in {@code seOnlyExpr}
   */
  private boolean mayAccessSameArrayElement(JavaExpression expr, JavaExpression seOnlyExpr) {
    List<ArrayAccess> exprAccesses = arrayAccesses(expr);
    if (exprAccesses.isEmpty()) {
      return false;
    }
    // The array elements that modifying seOnlyExpr writes.
    List<ArrayAccess> writtenAccesses;
    if (seOnlyExpr instanceof ArrayAccess seOnlyArrayAccess) {
      writtenAccesses = List.of(seOnlyArrayAccess);
    } else if (seOnlyExpr instanceof FieldAccess) {
      writtenAccesses = List.of();
    } else {
      writtenAccesses = arrayAccesses(seOnlyExpr);
    }
    javax.lang.model.util.Types types = analysis.getTypes();
    for (ArrayAccess seOnlyAccess : writtenAccesses) {
      Long seOnlyIndex = constantIndex(seOnlyAccess);
      TypeMirror seOnlyElementType = seOnlyAccess.getType();
      for (ArrayAccess exprAccess : exprAccesses) {
        if (seOnlyElementType.getKind().isPrimitive()
            && !types.isSameType(exprAccess.getType(), seOnlyElementType)) {
          continue;
        }
        Long exprIndex = constantIndex(exprAccess);
        if (seOnlyIndex == null
            || exprIndex == null
            || seOnlyIndex.equals(exprIndex)
            || !exprAccess.equals(expr)
            || !exprAccess.getArray().equals(seOnlyAccess.getArray())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns the array accesses that the given expression contains, including the expression itself
   * if it is an array access.
   *
   * @param expr an expression
   * @return the array accesses in {@code expr}
   */
  private static List<ArrayAccess> arrayAccesses(JavaExpression expr) {
    List<ArrayAccess> result = new ArrayList<>();
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Void unused) {
        result.add(arrayAccessExpr);
        return super.visitArrayAccess(arrayAccessExpr, unused);
      }
    }.scan(expr, null);
    return result;
  }

  /**
   * Returns true if {@code expr} contains a field access or an array access whose receiver or array
   * might be the object that {@code seOnlyExpr} denotes or an object that is reachable from it (see
   * {@link #mayBeReachableFrom}). Then a method that may modify {@code seOnlyExpr}, or anything
   * reached through it, might change {@code expr}, even though {@link
   * CFAbstractStore#mayChangeValue} returns false: for example, a method annotated
   * {@code @SideEffectsOnly("this")} might change {@code other.f}, because {@code other} might be
   * {@code this}, and a method annotated {@code @SideEffectsOnly("#1")} might change {@code
   * other.f}, because {@code other} might be {@code holder.child} for the argument {@code holder}.
   * Returns false if {@code seOnlyExpr} has a primitive type, because nothing is reached through
   * it.
   *
   * @param expr an expression
   * @param seOnlyExpr an expression that a method might modify
   * @return true if a write through the object that {@code seOnlyExpr} denotes might change {@code
   *     expr}
   */
  private boolean mayWriteThroughAliasedBase(JavaExpression expr, JavaExpression seOnlyExpr) {
    if (seOnlyExpr.getType().getKind().isPrimitive()) {
      return false;
    }
    boolean[] result = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        if (!fieldAccess.isStatic() && mayBeReachableFrom(fieldAccess.getReceiver(), seOnlyExpr)) {
          result[0] = true;
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }

      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccess, Void unused) {
        if (mayBeReachableFrom(arrayAccess.getArray(), seOnlyExpr)) {
          result[0] = true;
        }
        return super.visitArrayAccess(arrayAccess, unused);
      }
    }.scan(expr, null);
    return result[0];
  }

  /**
   * Returns true if the object that {@code base} denotes might be the object that {@code from}
   * denotes or an object that is reachable from it through fields, array elements, and the results
   * of side-effect-free methods, judging by their types.
   *
   * <p>The result is true unless every object that is reachable from {@code from} has a type that
   * is known. That is the case for a final class whose instance fields and side-effect-free
   * instance methods have such types, as for {@code String} and the boxed primitive types, and for
   * an array whose elements have such types. A side-effect-free method counts because its result is
   * treated as reached through its receiver (see {@code MethodCall.containsAsReceiver}), so a
   * method annotated {@code @SideEffectsOnly("#1")} may write {@code holder.child().f}. Methods
   * declared in the JDK, such as {@code String.chars()} and {@code Object.getClass()}, do not
   * count; their results are new objects or are not part of the receiver's state. An object of any
   * other type might be an instance of a subclass whose fields refer to any object, and an object
   * of an inner class, or of a subclass of one, refers to an enclosing instance. If a supertype of
   * a class is not on the classpath, then the members that the class inherits are not known.
   *
   * <p>The result is conservative, even though {@code CFAbstractAnalysis.canAlias}, which this
   * method uses to compare types, is not conservative when an interface type is involved. This
   * method returns false only after it has compared {@code base}'s type with types whose objects
   * are known exactly: a final top-level or static class, or an array whose elements have such a
   * type or a primitive type. An object of such a type has no other class type and implements no
   * other interface, so {@code canAlias} is conservative for it. For example, if {@code from} has
   * type {@code Cleanup}, an interface, and {@code base} has type {@code Holder}, an unrelated
   * class, then the result is true, because the object that {@code from} denotes might be an
   * instance of a class {@code Both extends Holder implements Cleanup}.
   *
   * @param base an expression
   * @param from an expression
   * @return true if {@code base} might be {@code from} or an object reachable from it
   */
  private boolean mayBeReachableFrom(JavaExpression base, JavaExpression from) {
    if (analysis.canAlias(base, from)) {
      return true;
    }
    TypeMirror baseType = base.getType();
    javax.lang.model.util.Types types = analysis.getTypes();
    Deque<TypeMirror> worklist = new ArrayDeque<>();
    worklist.add(from.getType());
    Set<TypeElement> visited = new HashSet<>();
    while (!worklist.isEmpty()) {
      TypeMirror type = worklist.pop();
      if (type.getKind().isPrimitive()) {
        continue;
      }
      // The objects that an object of the given type refers to directly.
      List<TypeMirror> referencedTypes = new ArrayList<>();
      if (type.getKind() == TypeKind.ARRAY) {
        referencedTypes.add(((ArrayType) type).getComponentType());
      } else if (type.getKind() == TypeKind.DECLARED) {
        TypeElement typeElement = (TypeElement) ((DeclaredType) type).asElement();
        if (!typeElement.getModifiers().contains(Modifier.FINAL)
            || (typeElement.getNestingKind() != NestingKind.TOP_LEVEL
                && !typeElement.getModifiers().contains(Modifier.STATIC))) {
          return true;
        }
        if (!visited.add(typeElement)) {
          continue;
        }
        if (hasMissingSupertype(typeElement)) {
          // The fields and methods that a missing supertype declares are not known.
          return true;
        }
        for (TypeElement c = typeElement; c != null; ) {
          if (c.getNestingKind() != NestingKind.TOP_LEVEL
              && !c.getModifiers().contains(Modifier.STATIC)) {
            // An instance of a subclass of an inner class refers to an enclosing instance, which
            // no field lists.
            return true;
          }
          for (VariableElement field : ElementFilter.fieldsIn(c.getEnclosedElements())) {
            if (!ElementUtils.isStatic(field)) {
              referencedTypes.add(field.asType());
            }
          }
          TypeMirror superclass = c.getSuperclass();
          c =
              superclass.getKind() == TypeKind.DECLARED
                  ? (TypeElement) ((DeclaredType) superclass).asElement()
                  : null;
        }
        // The result of a side-effect-free method counts as reached through its receiver (see
        // MethodCall.containsAsReceiver), so a method that may modify `from` may write through
        // `from.getter()`.
        for (ExecutableElement method :
            ElementFilter.methodsIn(atypeFactory.getElementUtils().getAllMembers(typeElement))) {
          TypeMirror returnType = method.getReturnType();
          if (!ElementUtils.isStatic(method)
              && returnType.getKind() != TypeKind.VOID
              && !isDeclaredInJdk(method)
              && atypeFactory.isSideEffectFree(method)) {
            referencedTypes.add(returnType);
          }
        }
      } else {
        // A type variable, an intersection type, or another type whose objects are not known.
        return true;
      }
      for (TypeMirror referencedType : referencedTypes) {
        if (referencedType.getKind().isPrimitive()) {
          continue;
        }
        if (TypesUtils.canAlias(referencedType, baseType, types)) {
          return true;
        }
        worklist.add(referencedType);
      }
    }
    return false;
  }

  /**
   * Returns true if some supertype of {@code typeElement} is not on the classpath. javac might not
   * report an error for such a supertype.
   *
   * @param typeElement a class or interface
   * @return true if some supertype of {@code typeElement} is not on the classpath
   */
  private static boolean hasMissingSupertype(TypeElement typeElement) {
    Deque<TypeElement> worklist = new ArrayDeque<>();
    worklist.add(typeElement);
    // Visit each supertype only once, even if it is inherited along many paths.
    Set<TypeElement> visited = new HashSet<>();
    visited.add(typeElement);
    while (!worklist.isEmpty()) {
      TypeElement current = worklist.remove();
      List<TypeMirror> directSupertypes = new ArrayList<>(current.getInterfaces());
      directSupertypes.add(current.getSuperclass());
      for (TypeMirror supertype : directSupertypes) {
        if (supertype.getKind() == TypeKind.NONE) {
          // `current` is Object or an interface, so it has no superclass.
          continue;
        }
        if (supertype.getKind() != TypeKind.DECLARED) {
          return true;
        }
        TypeElement supertypeElement = (TypeElement) ((DeclaredType) supertype).asElement();
        if (visited.add(supertypeElement)) {
          worklist.add(supertypeElement);
        }
      }
    }
    return false;
  }

  /**
   * Returns true if the given resource of a try-with-resources statement is definitely null: it is
   * a variable declaration whose initializer is the literal {@code null}, possibly parenthesized or
   * cast. A try-with-resources statement does not call {@code close()} on a null resource (JLS
   * 14.20.3.1).
   *
   * @param resource a resource of a try-with-resources statement
   * @return true if the resource is definitely null
   */
  private static boolean isDefinitelyNullResource(Tree resource) {
    if (!(resource instanceof VariableTree variableTree)) {
      return false;
    }
    ExpressionTree initializer = variableTree.getInitializer();
    return initializer != null
        && TreeUtils.withoutParensOrCasts(initializer).getKind() == Tree.Kind.NULL_LITERAL;
  }

  /**
   * Returns true if {@code method} is declared in a class or interface of the JDK, in a package
   * whose name starts with {@code java.}.
   *
   * @param method a method
   * @return true if {@code method} is declared in the JDK
   */
  private static boolean isDeclaredInJdk(ExecutableElement method) {
    TypeElement declaringType = ElementUtils.enclosingTypeElement(method);
    return declaringType != null && declaringType.getQualifiedName().toString().startsWith("java.");
  }

  /**
   * Returns true if {@code seOnlyExpr} is an access of a static field and {@code expr} contains an
   * access of the same field, whatever its qualifier. A static field has one value, so modifying
   * {@code B.f} changes {@code this.f} and {@code A.f}, even though the qualifiers are unrelated
   * and {@link CFAbstractStore#mayChangeValue} returns false.
   *
   * @param expr an expression
   * @param seOnlyExpr an expression that might be modified
   * @return true if {@code seOnlyExpr} is a static field that {@code expr} accesses
   */
  private static boolean containsStaticFieldAccess(JavaExpression expr, JavaExpression seOnlyExpr) {
    if (!(seOnlyExpr instanceof FieldAccess seOnlyFieldAccess) || !seOnlyFieldAccess.isStatic()) {
      return false;
    }
    VariableElement field = seOnlyFieldAccess.getField();
    boolean[] result = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        if (fieldAccess.getField().equals(field)) {
          result[0] = true;
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }
    }.scan(expr, null);
    return result[0];
  }

  /**
   * Returns true if an expression of the {@code @SideEffectsOnly} annotation that applies to {@code
   * method} refers to an enclosing instance (see {@link #containsEnclosingInstance}), or cannot be
   * parsed. Viewpoint adaptation to a call site replaces such an instance, such as {@code
   * Outer.this}, by the receiver of the call, which is not that instance, so the adapted expression
   * does not denote what the method may modify.
   *
   * @param method a method
   * @return true if the {@code @SideEffectsOnly} annotation of {@code method} refers to an
   *     enclosing instance or cannot be parsed
   */
  private boolean sideEffectsOnlyMentionsEnclosingInstance(ExecutableElement method) {
    Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
        atypeFactory.getSideEffectsOnlyExpressionMap(method);
    if (seOnlyExpressionStrings == null) {
      return false;
    }
    for (Map.Entry<ExecutableElement, List<String>> entry : seOnlyExpressionStrings.entrySet()) {
      for (String exprString : entry.getValue()) {
        JavaExpression atDeclaration;
        try {
          atDeclaration =
              StringToJavaExpression.atMethodDecl(
                  exprString, entry.getKey(), nullnessTypeFactory.getChecker());
        } catch (JavaExpressionParseException e) {
          return true;
        }
        if (containsEnclosingInstance(
            atDeclaration, ElementUtils.enclosingTypeElement(entry.getKey()))) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if the given expression refers to an enclosing instance of the given class, as
   * {@code Outer.this} or an unqualified field of an outer class does, in the body of a method of
   * an inner class. Such an expression is a {@link ThisReference} whose type is not the class.
   *
   * @param expr an expression, parsed in the scope of a method of {@code thisClass}
   * @param thisClass the class whose instance {@code this} denotes in {@code expr}, or null if it
   *     is not known, in which case every {@link ThisReference} is treated as an enclosing instance
   * @return true if {@code expr} refers to an enclosing instance of {@code thisClass}
   */
  private static boolean containsEnclosingInstance(
      JavaExpression expr, @Nullable TypeElement thisClass) {
    boolean[] result = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitThisReference(ThisReference thisExpr, Void unused) {
        if (thisClass == null
            || !Objects.equals(thisClass, TypesUtils.getTypeElement(thisExpr.getType()))) {
          result[0] = true;
        }
        return super.visitThisReference(thisExpr, unused);
      }
    }.scan(expr, null);
    return result[0];
  }

  /**
   * Returns the index of the given array access, if it is a literal.
   *
   * @param arrayAccess an array access
   * @return the index of {@code arrayAccess} if it is a literal, or null otherwise
   */
  private static @Nullable Long constantIndex(ArrayAccess arrayAccess) {
    if (arrayAccess.getIndex() instanceof ValueLiteral literal) {
      Object value = literal.getValue();
      if (value instanceof Number number) {
        return number.longValue();
      } else if (value instanceof Character c) {
        return (long) c.charValue();
      }
    }
    return null;
  }

  /**
   * Returns true if evaluating the given method arguments might reassign the given receiver
   * expression or a subexpression of it. The "receiver" may also be an earlier argument of the
   * invocation. This is conservative. It returns true if an argument assigns any part of the
   * receiver expression. If the receiver expression is assignable by other code or contains a
   * method call (whose value might depend on state that does not appear in the expression), it also
   * returns true if an argument assigns a non-local variable or (unless {@link
   * #nonNullAssumptionAfterInvocation} is set) invokes a method or constructor that is not
   * side-effect-free. An explicit invocation of a method annotated {@link
   * org.checkerframework.dataflow.qual.SideEffectsOnly} is handled as the store handles it: it
   * might reassign the receiver only if modifying one of the expressions that the annotation lists
   * might change the receiver. An assignment to a non-local variable is handled likewise, as if the
   * annotation listed the variable.
   *
   * <p>Matching a record pattern, as in {@code o instanceof R(int i)}, implicitly invokes the
   * record's component accessors. Likewise, string conversion (including that of the detail message
   * of a failing {@code assert} statement) implicitly invokes {@code toString()}, a
   * try-with-resources statement implicitly invokes {@code close()}, and an enhanced {@code for}
   * loop over an {@code Iterable} implicitly invokes {@code iterator()}, {@code hasNext()}, and
   * {@code next()}. (An argument can contain a statement within a switch expression.) This method
   * handles these implicit invocations as it handles explicit method invocations.
   *
   * <p>This method does not examine the bodies of lambda expressions and anonymous classes in the
   * arguments. Evaluating the arguments executes such a body only through a method or constructor
   * invocation (an anonymous class's initializers run as part of its constructor), which this
   * method handles as described above.
   *
   * @param arguments the arguments of a method invocation
   * @param receiverExpr the receiver of the method invocation
   * @param store the store before the method invocation, which decides whether modifying an
   *     expression that a {@code @SideEffectsOnly} annotation lists might change {@code
   *     receiverExpr}
   * @return true if evaluating {@code arguments} might reassign {@code receiverExpr}
   */
  private boolean argumentsMayReassign(
      List<? extends ExpressionTree> arguments, JavaExpression receiverExpr, NullnessStore store) {
    if (arguments.isEmpty()) {
      return false;
    }
    // An assignment to a non-local variable or a call with side effects might change the value of
    // a receiver that is assignable by other code or that contains a method call.
    boolean receiverMayChangeByOtherCode = mayChangeByOtherCode(receiverExpr);
    TreeScanner<Boolean, Void> scanner =
        new TreeScanner<Boolean, Void>() {
          @Override
          public Boolean reduce(Boolean r1, Boolean r2) {
            return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
          }

          @Override
          public Boolean visitAssignment(AssignmentTree tree, Void p) {
            return assignsReceiver(tree.getVariable()) || super.visitAssignment(tree, p);
          }

          @Override
          public Boolean visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
            // `s += o` is string concatenation if either operand is a String.  It implicitly
            // invokes toString() on an operand that is not a String:  on o for a String variable
            // s, and on the old value of s for an Object variable s and a String o.
            return assignsReceiver(tree.getVariable())
                || (tree.getKind() == Tree.Kind.PLUS_ASSIGNMENT
                    && (TypesUtils.isString(TreeUtils.typeOf(tree.getVariable()))
                        || TypesUtils.isString(TreeUtils.typeOf(tree.getExpression())))
                    && (stringConversionMayHaveSideEffect(tree.getVariable())
                        || stringConversionMayHaveSideEffect(tree.getExpression())))
                || super.visitCompoundAssignment(tree, p);
          }

          // String concatenation implicitly invokes toString() on an operand that is not a String.
          @Override
          public Boolean visitBinary(BinaryTree tree, Void p) {
            return (tree.getKind() == Tree.Kind.PLUS
                    && TypesUtils.isString(TreeUtils.typeOf(tree))
                    && (stringConversionMayHaveSideEffect(tree.getLeftOperand())
                        || stringConversionMayHaveSideEffect(tree.getRightOperand())))
                || super.visitBinary(tree, p);
          }

          @Override
          public Boolean visitUnary(UnaryTree tree, Void p) {
            switch (tree.getKind()) {
              case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT -> {
                if (assignsReceiver(tree.getExpression())) {
                  return true;
                }
              }
              default -> {}
            }
            return super.visitUnary(tree, p);
          }

          @Override
          public Boolean visitMethodInvocation(MethodInvocationTree tree, Void p) {
            return (mayHaveSideEffect(TreeUtils.elementFromUse(tree))
                    && !sideEffectsOnlyCannotChangeReceiver(tree))
                || super.visitMethodInvocation(tree, p);
          }

          /*
           * Returns true if the method that the given invocation invokes is annotated
           * {@code @SideEffectsOnly}, and modifying the expressions that the annotation lists,
           * viewpoint-adapted to the invocation, cannot change the receiver.  This is the test
           * that the store uses to decide whether such an invocation discards a refinement, with
           * the exceptions that {@link #seOnlyExpressionsCannotChangeReceiver} describes.
           *
           * @param tree a method invocation within an argument
           * @return true if the invocation's {@code @SideEffectsOnly} annotation shows that it
           *     cannot reassign the receiver
           */
          private boolean sideEffectsOnlyCannotChangeReceiver(MethodInvocationTree tree) {
            if (!storeTracksChangesTo(receiverExpr)) {
              return false;
            }
            // Use the nodes before conversion:  if the invocation's value is converted, as when an
            // int result is widened to a long parameter, getNodesForTree returns the conversion
            // node rather than the invocation.
            Set<Node> nodes = analysis.getUnconvertedNodesForTree(tree);
            if (nodes == null) {
              return false;
            }
            boolean foundInvocation = false;
            for (Node node : nodes) {
              if (node instanceof MethodInvocationNode invocation) {
                // As for an implicit invocation (see implicitCallSideEffectsOnlyExpressions),
                // viewpoint adaptation would replace an enclosing instance by the receiver.
                if (sideEffectsOnlyMentionsEnclosingInstance(invocation.getTarget().getMethod())
                    || !seOnlyExpressionsCannotChangeReceiver(
                        analysis.getSideEffectsOnlyExpressions(invocation))) {
                  return false;
                }
                foundInvocation = true;
              }
            }
            return foundInvocation;
          }

          /*
           * Returns true if modifying the given {@code @SideEffectsOnly} expressions, which are
           * viewpoint-adapted to a call site, cannot change the receiver.  This is the test that
           * the store uses to decide whether a call discards a refinement, with four exceptions
           * where that test is unsound.  First, a method call within the receiver might read
           * state, such as a static field, that the test does not connect to the listed
           * expressions.  Second, two array accesses might denote the same element, as {@code
           * a[i]} and {@code a[0]} do when {@code i} is 0.  Third, a listed object might be the
           * object whose field the receiver accesses, as {@code this} might be {@code other} in
           * {@code other.f}; see {@link #mayWriteThroughAliasedBase}.  Fourth, the receiver might
           * access a listed static field through a different qualifier, as {@code this.f} and
           * {@code B.f} both denote a static field {@code f} that classes {@code A} and {@code B}
           * inherit; see {@link #containsStaticFieldAccess}.  In those cases, this method returns
           * false.
           *
           * <p>The third exception applies only to a method's effects, which may write through a
           * listed object.  An assignment to a variable replaces the reference that the variable
           * holds, without writing through the object that it previously held, so it is tested
           * with {@code isAssignment} set.
           *
           * @param seOnlyExprs the viewpoint-adapted expressions of a {@code @SideEffectsOnly}
           *     annotation, or null if the invoked method has no such annotation
           * @return true if modifying {@code seOnlyExprs} cannot reassign the receiver
           */
          private boolean seOnlyExpressionsCannotChangeReceiver(
              @Nullable List<JavaExpression> seOnlyExprs) {
            return seOnlyExpressionsCannotChangeReceiver(seOnlyExprs, false);
          }

          /*
           * Returns true if modifying the given expressions cannot change the receiver, as {@link
           * #seOnlyExpressionsCannotChangeReceiver(List)} determines.
           *
           * @param seOnlyExprs the viewpoint-adapted expressions of a {@code @SideEffectsOnly}
           *     annotation, or the assigned variable of an assignment, or null if the invoked
           *     method has no such annotation
           * @param isAssignment true if {@code seOnlyExprs} is the variable of an assignment,
           *     which is modified by replacing its value, not by writing through that value
           * @return true if modifying {@code seOnlyExprs} cannot reassign the receiver
           */
          private boolean seOnlyExpressionsCannotChangeReceiver(
              @Nullable List<JavaExpression> seOnlyExprs, boolean isAssignment) {
            if (seOnlyExprs == null || !storeTracksChangesTo(receiverExpr)) {
              return false;
            }
            // The @SideEffectsOnly expressions use `this` rather than `super`, but the receiver
            // might use `super`, as in `super.f`.  As in CFAbstractStore.isSideEffected, the
            // rewritten expression still refers to the same field, so `super.f` does not match a
            // listed `this.f` that names a field that hides `f`.
            JavaExpression receiverExprWithThis = JavaExpression.superToThis(receiverExpr);
            // Also as in CFAbstractStore.isSideEffected, compare the expressions both as written
            // and with each static field qualified by its declaring class.  For example, a listed
            // `Base.class` includes `A.f` if `A` inherits the static field `f` from `Base`.
            JavaExpression receiverExprWithDeclaringClass =
                JavaExpression.qualifyStaticFieldsByDeclaringClass(
                    receiverExprWithThis, analysis.getTypes());
            for (JavaExpression seOnlyExpr : seOnlyExprs) {
              if (store.mayChangeValue(receiverExprWithThis, seOnlyExpr)
                  || store.mayChangeValue(
                      receiverExprWithDeclaringClass,
                      JavaExpression.qualifyStaticFieldsByDeclaringClass(
                          seOnlyExpr, analysis.getTypes()))
                  || mayAccessSameArrayElement(receiverExpr, seOnlyExpr)
                  || (!isAssignment && mayWriteThroughAliasedBase(receiverExprWithThis, seOnlyExpr))
                  || containsStaticFieldAccess(receiverExpr, seOnlyExpr)) {
                return false;
              }
            }
            return true;
          }

          /*
           * Returns the expressions of the {@code @SideEffectsOnly} annotation that applies to the
           * given no-argument method, viewpoint-adapted to an implicit invocation of it on the
           * given receiver, as {@code CFAbstractAnalysis.getSideEffectsOnlyExpressions} adapts
           * them to an explicit invocation.  Returns null if no such annotation applies, or if an
           * expression cannot be parsed or represented at the implicit invocation.
           *
           * @param method a no-argument method that is invoked implicitly
           * @param implicitReceiver the receiver of the implicit invocation
           * @return the viewpoint-adapted {@code @SideEffectsOnly} expressions of {@code
           *     method}, or null
           */
          private @Nullable List<JavaExpression> implicitCallSideEffectsOnlyExpressions(
              ExecutableElement method, JavaExpression implicitReceiver) {
            Map<ExecutableElement, List<String>> seOnlyExpressionStrings =
                atypeFactory.getSideEffectsOnlyExpressionMap(method);
            if (seOnlyExpressionStrings == null) {
              return null;
            }
            List<JavaExpression> result = new ArrayList<>();
            for (Map.Entry<ExecutableElement, List<String>> entry :
                seOnlyExpressionStrings.entrySet()) {
              for (String exprString : entry.getValue()) {
                JavaExpression atDeclaration;
                try {
                  // An expression is parsed in the scope of the method that declares it.
                  atDeclaration =
                      StringToJavaExpression.atMethodDecl(
                          exprString, entry.getKey(), nullnessTypeFactory.getChecker());
                } catch (JavaExpressionParseException e) {
                  // The error is reported at the declaration.
                  return null;
                }
                // Test for an enclosing instance before rewriting `super`:  the rewritten `super`
                // is a `this` whose type is the superclass, which is not an enclosing instance.
                if (containsEnclosingInstance(
                    atDeclaration, ElementUtils.enclosingTypeElement(entry.getKey()))) {
                  // Viewpoint adaptation would replace an enclosing instance, such as
                  // `Outer.this`, by the implicit receiver, which is not that instance.
                  return null;
                }
                // Viewpoint adaptation replaces the callee's `this` but not its `super`.  A field
                // access such as `super.count` keeps its field element.
                atDeclaration = JavaExpression.superToThisExceptCallReceivers(atDeclaration);
                if (atDeclaration.containsOfClass(SuperReference.class)) {
                  // No expression at the call site denotes a call such as `super.m()`.
                  return null;
                }
                JavaExpression atCallSite =
                    ViewpointAdaptJavaExpression.viewpointAdapt(atDeclaration, implicitReceiver);
                if (atCallSite.containsUnknown()) {
                  return null;
                }
                result.add(JavaExpression.superToThis(atCallSite));
              }
            }
            return result;
          }

          @Override
          public Boolean visitNewClass(NewClassTree tree, Void p) {
            return mayHaveSideEffect(TreeUtils.elementFromUse(tree))
                || super.visitNewClass(tree, p);
          }

          // Matching a record pattern implicitly invokes the record's component accessors.
          // TreeScanner has no visitDeconstructionPattern method before Java 21, so this method
          // overrides scan instead.
          @Override
          public Boolean scan(@Nullable Tree tree, Void p) {
            if (tree != null
                && tree.getKind().name().equals("DECONSTRUCTION_PATTERN")
                && recordPatternMayHaveSideEffect(tree)) {
              return true;
            }
            return super.scan(tree, p);
          }

          // A failing assert statement converts its detail message to a string, in the
          // AssertionError constructor.  That implicitly invokes toString() on a detail that is
          // not a String or a primitive.
          // An assert statement that the CFG omits, because assertions are assumed to be
          // disabled, is not evaluated.
          @Override
          public Boolean visitAssert(AssertTree tree, Void p) {
            if (assumeAssertionsDisabled
                && !CFCFGBuilder.assumeAssertionsActivatedForAssertTree(
                    nullnessTypeFactory.getChecker(), tree)) {
              return false;
            }
            ExpressionTree detail = tree.getDetail();
            return (detail != null && stringConversionMayHaveSideEffect(detail))
                || super.visitAssert(tree, p);
          }

          // A try-with-resources statement implicitly invokes close() on each resource that is not
          // null.  super.visitTry scans the resources' initializers and the blocks.
          @Override
          public Boolean visitTry(TryTree tree, Void p) {
            for (Tree resource : tree.getResources()) {
              if (isDefinitelyNullResource(resource)) {
                continue;
              }
              // A resource is a variable declaration or an expression.  The type of a variable
              // declaration tree is the type of the variable.
              JavaExpression resourceExpr =
                  resource instanceof VariableTree variableTree
                      ? JavaExpression.fromVariableTree(variableTree)
                      : JavaExpression.fromTree((ExpressionTree) resource);
              if (noArgMethodMayHaveSideEffect(
                  TreeUtils.typeOf(resource), "close", null, resourceExpr)) {
                return true;
              }
            }
            return super.visitTry(tree, p);
          }

          // An enhanced for loop over an Iterable implicitly invokes iterator(), hasNext(), and
          // next().  A loop over an array invokes no method.
          @Override
          public Boolean visitEnhancedForLoop(EnhancedForLoopTree tree, Void p) {
            TypeMirror iterableType = TreeUtils.typeOf(tree.getExpression());
            // If mayHaveUnknownSideEffect() is false, then so is mayHaveSideEffect() for every
            // method.
            if (iterableType.getKind() != TypeKind.ARRAY && mayHaveUnknownSideEffect()) {
              List<ExecutableElement> iteratorMethods = noArgMethods(iterableType, "iterator");
              if (iteratorMethods == null || iteratorMethods.isEmpty()) {
                return true;
              }
              JavaExpression iterableExpr = JavaExpression.fromTree(tree.getExpression());
              for (ExecutableElement iteratorMethod : iteratorMethods) {
                if (implicitCallMayHaveSideEffect(iteratorMethod, iterableExpr)) {
                  return true;
                }
              }
              // Do not use the return types of iteratorMethods.  For an intersection type,
              // noArgMethods chooses methods by their side-effect contracts, so it might omit the
              // method with the most specific return type.
              ExecutableElement resolvedMethod =
                  ElementUtils.resolveNoArgumentCall(iterableType, "iterator", analysis.getEnv());
              if (resolvedMethod == null) {
                return true;
              }
              TypeMirror iteratorType = returnTypeAsMemberOf(iterableType, resolvedMethod);
              // The receiver of hasNext() and next() is the iterator, which no expression denotes.
              // As for a record pattern, a `@SideEffectsOnly` annotation on hasNext() or next() is
              // used only if none of its expressions refers to the iterator, as `Counter.ticks`
              // does not.
              JavaExpression iterator = new Unknown(iteratorType);
              if (noArgMethodMayHaveSideEffect(iteratorType, "hasNext", null, iterator)
                  || noArgMethodMayHaveSideEffect(iteratorType, "next", null, iterator)) {
                return true;
              }
            }
            return super.visitEnhancedForLoop(tree, p);
          }

          // visitMethodInvocation and visitNewClass handle the invocations that execute the body
          // of a lambda expression or anonymous class.

          @Override
          public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
            return false;
          }

          @Override
          public Boolean visitClass(ClassTree tree, Void p) {
            return false;
          }

          // An annotation is not evaluated at run time.  Its element-value pairs, such as
          // `value = 1`, are AssignmentTrees whose left-hand side is not a variable.
          @Override
          public Boolean visitAnnotation(AnnotationTree tree, Void p) {
            return false;
          }

          /*
           * Returns true if assigning the given variable might reassign the receiver.  An
           * assignment to a non-local variable might reassign a receiver that is assignable by
           * other code, unless the store shows that it cannot:  assigning the variable modifies
           * it, as a method annotated {@code @SideEffectsOnly} with the variable might, so it is
           * handled as such a method is, except that the assignment does not write through the
           * object that the variable previously held.  For example, assigning {@code this.count}
           * cannot reassign {@code this.f}, but assigning {@code other.f} can, because {@code
           * other} might be {@code this}.  Assigning {@code this.child} cannot reassign {@code
           * other.f}, even if {@code other} is the object that {@code this.child} held.
           *
           * @param variable the left-hand side of an assignment
           * @return true if assigning {@code variable} might reassign the receiver
           */
          private boolean assignsReceiver(ExpressionTree variable) {
            JavaExpression assigned = JavaExpression.fromTree(variable);
            if (receiverExpr.containsSyntacticEqualJavaExpression(assigned)) {
              return true;
            }
            if (!receiverMayChangeByOtherCode || assigned instanceof LocalVariable) {
              return false;
            }
            return assigned.containsUnknown()
                || !seOnlyExpressionsCannotChangeReceiver(
                    List.of(JavaExpression.superToThis(assigned)), true);
          }

          /*
           * Returns true if matching the given record pattern might reassign the receiver, by
           * invoking one of the record's component accessors.  Does not examine nested patterns;
           * scan visits them.
           *
           * @param recordPattern a record pattern (a deconstruction pattern)
           * @return true if matching {@code recordPattern} might reassign the receiver
           */
          private boolean recordPatternMayHaveSideEffect(Tree recordPattern) {
            TypeMirror recordType = TreeUtils.typeOf(recordPattern);
            TypeElement recordElement = TypesUtils.getTypeElement(recordType);
            if (recordElement == null) {
              return mayHaveUnknownSideEffect();
            }
            // No expression denotes the matched record, which might be a component of an
            // enclosing record.  A {@code @SideEffectsOnly} annotation on an accessor is used only
            // if none of its expressions refers to the record, as {@code Counter.ticks} does not.
            JavaExpression matchedRecord = new Unknown(recordType);
            for (RecordComponentElement component : recordElement.getRecordComponents()) {
              if (implicitCallMayHaveSideEffect(component.getAccessor(), matchedRecord)) {
                return true;
              }
            }
            return false;
          }

          /*
           * Returns true if converting the given expression to a string, as string concatenation
           * does, might reassign the receiver by invoking a toString() method.  Does not examine
           * the subexpressions of the operand; scan visits them.
           *
           * @param operand an operand of string concatenation
           * @return true if converting {@code operand} to a string might reassign the receiver
           */
          private boolean stringConversionMayHaveSideEffect(ExpressionTree operand) {
            TypeMirror type = TreeUtils.typeOf(operand);
            if (type.getKind().isPrimitive()
                || type.getKind() == TypeKind.NULL
                || TypesUtils.isString(type)) {
              return false;
            }
            // An interface need not declare or inherit a toString() method, and an array type has
            // no type element.
            // The receiver of the implicit toString() call is the value of the operand.  If no
            // expression denotes it, fromTree returns an Unknown, so a @SideEffectsOnly annotation
            // is used only if none of its expressions refers to the receiver, as `Label.ticks`
            // does not.
            return noArgMethodMayHaveSideEffect(
                type, "toString", objectToString, JavaExpression.fromTree(operand));
          }

          /*
           * Returns true if implicitly invoking the no-argument method with the given name on a
           * value of the given static type might reassign the receiver.  As for an explicit
           * invocation, uses the methods of the static type.
           *
           * @param type the static type of the receiver of the implicit invocation
           * @param name the name of the invoked method
           * @param fallback the method that is invoked if {@code type} has no such method, or null
           *     if it is not known
           * @param implicitReceiver the receiver of the implicit invocation, or null if it is not
           *     known; see {@link #implicitCallMayHaveSideEffect}
           * @return true if the implicit invocation might reassign the receiver
           */
          private boolean noArgMethodMayHaveSideEffect(
              TypeMirror type,
              String name,
              @Nullable ExecutableElement fallback,
              @Nullable JavaExpression implicitReceiver) {
            if (!mayHaveUnknownSideEffect()) {
              // mayHaveSideEffect returns false for every method.
              return false;
            }
            List<ExecutableElement> methods = noArgMethods(type, name);
            if (methods == null) {
              return mayHaveUnknownSideEffect();
            }
            if (methods.isEmpty()) {
              return fallback == null
                  ? mayHaveUnknownSideEffect()
                  : implicitCallMayHaveSideEffect(fallback, implicitReceiver);
            }
            for (ExecutableElement m : methods) {
              if (implicitCallMayHaveSideEffect(m, implicitReceiver)) {
                return true;
              }
            }
            return false;
          }

          /*
           * Returns true if implicitly invoking the given no-argument method on the given receiver
           * might reassign the receiver of the enclosing invocation.  As for an explicit
           * invocation, a method that is annotated {@code @SideEffectsOnly} might reassign it only
           * if modifying one of the listed expressions, viewpoint-adapted to the implicit
           * invocation, might.
           *
           * @param method a no-argument method that is invoked implicitly
           * @param implicitReceiver the receiver of the implicit invocation, or null if no
           *     expression denotes it, in which case a {@code @SideEffectsOnly} annotation is not
           *     used
           * @return true if the implicit invocation might reassign the receiver
           */
          private boolean implicitCallMayHaveSideEffect(
              ExecutableElement method, @Nullable JavaExpression implicitReceiver) {
            return mayHaveSideEffect(method)
                && (implicitReceiver == null
                    || !seOnlyExpressionsCannotChangeReceiver(
                        implicitCallSideEffectsOnlyExpressions(method, implicitReceiver)));
          }

          /*
           * Returns the return type of {@code method}, viewed as a member of {@code type}.
           * Substitutes the type arguments of {@code type}, so that, for example, the return type
           * {@code I} of {@code Items<I>.iterator()} is {@code PureIterator} for a receiver of
           * type {@code Items<PureIterator>}.  For a type variable, uses its upper bound, which
           * might be an intersection type.  Captures a wildcard type argument, so that the return
           * type of {@code iterator()} for {@code ItemsOf<? extends BaseIterator>}, where {@code
           * ItemsOf<I extends PureIterator>}, is bounded by {@code PureIterator}.  Returns the
           * declared return type if the substitution is not possible.
           *
           * @param type the static type of the receiver of an invocation of {@code method}
           * @param method a method that is a member of {@code type}
           * @return the return type of {@code method}, as a member of {@code type}
           */
          private TypeMirror returnTypeAsMemberOf(TypeMirror type, ExecutableElement method) {
            TypeMirror returnType =
                TypesUtils.substituteMethodReturnType(method, type, analysis.getEnv());
            return returnType.getKind() == TypeKind.ERROR ? method.getReturnType() : returnType;
          }

          /*
           * Returns the no-argument methods with the given name that are members (declared or
           * inherited) of the erasure of the given type, omitting static methods (which an
           * implicit invocation never invokes) and each method that another of them overrides.
           * (The checker requires an overriding method to be at least as pure as the method it
           * overrides.)  Returns more than one method if the type inherits several of them, which
           * is conservative.  Returns an empty list if the erasure has no type element, as for an
           * array type.  Returns null if the methods cannot be determined, as when a supertype is
           * missing from the classpath.
           *
           * <p>For a type variable, uses its upper bound.  For a union type, such as the type of a
           * multi-catch parameter, uses the least upper bound of its alternatives, whose members
           * are those of the union type (JLS 14.20).  For an intersection type, such as the
           * bound of {@code T extends Base & PureClose}, returns the methods of every component
           * (rather than only those of the erasure, which is the first component), omitting each
           * method that a method of another component overrides or {@linkplain
           * #implementsInIntersection implements}.
           *
           * @param type a type
           * @param name a method name
           * @return the most specific no-argument methods named {@code name} in {@code type}, or
           *     null if they cannot be determined
           */
          private @Nullable List<ExecutableElement> noArgMethods(TypeMirror type, String name) {
            if (type.getKind() == TypeKind.TYPEVAR) {
              return noArgMethods(((TypeVariable) type).getUpperBound(), name);
            }
            if (type.getKind() == TypeKind.UNION) {
              // The least upper bound of the alternatives, which might be an intersection type.
              return noArgMethods(TypesUtils.upperBoundForMemberLookup(type), name);
            }
            Elements elements = nullnessTypeFactory.getElementUtils();
            // Maps each candidate method to the type element of a type that has it as a member.
            Map<ExecutableElement, TypeElement> candidates = new LinkedHashMap<>();
            if (type.getKind() == TypeKind.INTERSECTION) {
              for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
                TypeElement boundElement =
                    TypesUtils.getTypeElement(analysis.getTypes().erasure(bound));
                if (boundElement == null) {
                  // noArgMethods(bound, name) is empty.
                  continue;
                }
                List<ExecutableElement> boundMethods = noArgMethods(bound, name);
                if (boundMethods == null) {
                  return null;
                }
                for (ExecutableElement m : boundMethods) {
                  // A private method that a component declares is not a member of the
                  // intersection type.
                  if (!m.getModifiers().contains(Modifier.PRIVATE)) {
                    candidates.putIfAbsent(m, boundElement);
                  }
                }
              }
            } else {
              TypeElement typeElement =
                  TypesUtils.getTypeElement(analysis.getTypes().erasure(type));
              if (typeElement == null) {
                return List.of();
              }
              List<ExecutableElement> memberMethods = noArgMemberMethods(typeElement, name);
              if (memberMethods == null) {
                return null;
              }
              for (ExecutableElement m : memberMethods) {
                candidates.put(m, typeElement);
              }
            }
            boolean isIntersection = type.getKind() == TypeKind.INTERSECTION;
            List<ExecutableElement> result = new ArrayList<>();
            for (ExecutableElement m : candidates.keySet()) {
              boolean isOverridden = false;
              for (Map.Entry<ExecutableElement, TypeElement> other : candidates.entrySet()) {
                ExecutableElement otherMethod = other.getKey();
                if (otherMethod.equals(m)) {
                  continue;
                }
                // An actual override takes precedence over implementsInIntersection.  For
                // example, for `T extends B & PureCloseable`, where the abstract class `B`
                // implements `PureCloseable` and redeclares `close()` as abstract, `B.close()`
                // overrides `PureCloseable.close()`, so it is retained.
                if (elements.overrides(otherMethod, m, other.getValue())
                    || (isIntersection
                        && implementsInIntersection(otherMethod, m)
                        && !elements.overrides(m, otherMethod, candidates.get(m)))) {
                  isOverridden = true;
                  break;
                }
              }
              if (!isOverridden) {
                result.add(m);
              }
            }
            return result;
          }

          /*
           * Returns true if, in an intersection type whose components have the given methods as
           * members, the contract of {@code method} makes that of {@code other} irrelevant:  the
           * method that an invocation of either method dispatches to must obey the contract of
           * {@code method}.  Both are non-static no-argument methods with the same name, as every
           * method that {@link #noArgMethods} considers is.  That is the case in three situations.
           *
           * <p>First, {@code method} is a concrete public method of a class and {@code other} is
           * a method of an interface.  An object of the intersection type is an instance of a
           * subclass of the class, so the method that an invocation dispatches to is {@code
           * method} or a method that overrides it.  For example, for {@code T extends PureBase &
           * AutoCloseable}, where the class {@code PureBase} declares a public {@code close()}
           * method, {@code PureBase.close()} implements {@code AutoCloseable.close()}.
           *
           * <p>Second, one of the methods is a method of an interface and the other is an
           * abstract public method of a class, and the contract of {@code method} is more
           * restrictive than that of {@code other} (see {@link #contractRestrictiveness}).  The
           * abstract method has no implementation, so the method that an invocation dispatches
           * to implements both methods, and it must obey both contracts, in particular that of
           * {@code method}.  For example, for {@code T extends Base & PureClose}, where the class
           * {@code Base} declares {@code public abstract void close()} and the interface {@code
           * PureClose} declares a side-effect-free {@code close()}, every implementation of
           * {@code close()} is side-effect-free; the same holds if the abstract method is the
           * side-effect-free one.  If the contracts are equally restrictive, as for two {@code
           * @SideEffectsOnly} annotations with different expressions, this method returns false
           * for both orders of the arguments, so both contracts are kept.
           *
           * <p>Third, both methods are methods of interfaces, and the contract of {@code method}
           * is more restrictive than that of {@code other}.  The method that an invocation
           * dispatches to implements both methods, so it must obey both contracts, as in the
           * second situation.  For example, for {@code T extends AutoCloseable & PureClose},
           * where the interface {@code PureClose} does not extend {@code AutoCloseable}, every
           * implementation of {@code close()} is side-effect-free.
           *
           * @param method a method of a component of an intersection type
           * @param other a method of another component of the intersection type
           * @return true if the method that an invocation of {@code other} dispatches to must
           *     obey the contract of {@code method}
           */
          private boolean implementsInIntersection(
              ExecutableElement method, ExecutableElement other) {
            boolean methodIsInterface = method.getEnclosingElement().getKind().isInterface();
            boolean otherIsInterface = other.getEnclosingElement().getKind().isInterface();
            if (!methodIsInterface && !otherIsInterface) {
              return false;
            }
            if (methodIsInterface != otherIsInterface) {
              ExecutableElement classMethod = methodIsInterface ? other : method;
              if (!classMethod.getModifiers().contains(Modifier.PUBLIC)) {
                return false;
              }
              if (!classMethod.getModifiers().contains(Modifier.ABSTRACT)) {
                return !methodIsInterface;
              }
            }
            int methodRestrictiveness = contractRestrictiveness(method);
            int otherRestrictiveness = contractRestrictiveness(other);
            // If the contracts are equally restrictive, keep both, so that a caller uses the
            // effects that either permits.
            return methodRestrictiveness > otherRestrictiveness;
          }

          /*
           * Returns how restrictive the side-effect contract of the given method is:  2 if it is
           * side-effect-free, 1 if a {@code @SideEffectsOnly} annotation applies to it, and 0
           * otherwise.
           *
           * @param method a method
           * @return how restrictive the side-effect contract of {@code method} is
           */
          private int contractRestrictiveness(ExecutableElement method) {
            if (atypeFactory.isSideEffectFree(method)) {
              return 2;
            }
            return atypeFactory.getSideEffectsOnlyExpressionMap(method) != null ? 1 : 0;
          }

          /*
           * Returns true if invoking the given method or constructor might reassign the receiver.
           *
           * @param executable a method or constructor
           * @return true if invoking {@code executable} might reassign the receiver
           */
          private boolean mayHaveSideEffect(ExecutableElement executable) {
            return mayHaveUnknownSideEffect() && !atypeFactory.isSideEffectFree(executable);
          }

          /*
           * Returns true if invoking a method that is not known might reassign the receiver.
           *
           * @return true if invoking a method that is not known might reassign the receiver
           */
          private boolean mayHaveUnknownSideEffect() {
            return receiverMayChangeByOtherCode && !nonNullAssumptionAfterInvocation;
          }
        };
    for (ExpressionTree argument : arguments) {
      if (Boolean.TRUE.equals(scanner.scan(argument, null))) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the non-static no-argument methods named {@code name} that are members of the type that
   * {@code typeElement} declares, including inherited ones. The result omits a method that the type
   * does not inherit, such as a private method of a supertype. The result is cached.
   *
   * @param typeElement a type element
   * @param name a method name
   * @return the non-static no-argument methods named {@code name} that are members of {@code
   *     typeElement}, or null if they cannot be determined
   */
  private @Nullable List<ExecutableElement> noArgMemberMethods(
      TypeElement typeElement, String name) {
    Map<String, @Nullable List<ExecutableElement>> cacheForType =
        noArgMemberMethodsCache.computeIfAbsent(typeElement, k -> new HashMap<>());
    if (cacheForType.containsKey(name)) {
      return cacheForType.get(name);
    }
    List<ExecutableElement> result = computeNoArgMemberMethods(typeElement, name);
    cacheForType.put(name, result);
    return result;
  }

  /**
   * Computes {@link #noArgMemberMethods}, without caching.
   *
   * @param typeElement a type element
   * @param name a method name
   * @return the non-static no-argument methods named {@code name} that are members of {@code
   *     typeElement}, or null if they cannot be determined
   */
  private @Nullable List<ExecutableElement> computeNoArgMemberMethods(
      TypeElement typeElement, String name) {
    // getAllMembers omits a method that the type does not inherit, such as a private method of a
    // supertype.
    List<? extends Element> members;
    try {
      members = nullnessTypeFactory.getElementUtils().getAllMembers(typeElement);
    } catch (com.sun.tools.javac.code.Symbol.CompletionFailure cf) {
      // In rare cases, as when a supertype is missing from the classpath, getAllMembers crashes.
      // See https://github.com/typetools/checker-framework/issues/6396.
      return null;
    }
    List<ExecutableElement> result = new ArrayList<>();
    for (ExecutableElement m : ElementFilter.methodsIn(members)) {
      if (m.getSimpleName().contentEquals(name)
          && m.getParameters().isEmpty()
          && !ElementUtils.isStatic(m)) {
        result.add(m);
      }
    }
    return result;
  }

  /**
   * Returns true if the store's handling of a method call's side effects discards the refinement of
   * {@code expr} whenever the call might change the value of {@code expr}. That is the case if
   * {@code expr} contains no method call. The store approximates the state on which a method call's
   * value depends by the state reachable from the call's receiver and arguments. The method might
   * read other state, such as a static field: if a static method {@code current()} returns a static
   * field, the store retains a refinement of {@code current()} across a call that writes that
   * field.
   *
   * @param expr an expression
   * @return true if the store discards the refinement of {@code expr} whenever a method call might
   *     change its value
   */
  private static boolean storeTracksChangesTo(JavaExpression expr) {
    return !expr.containsOfClass(MethodCall.class);
  }

  /**
   * Returns true if code other than an assignment to the given expression (or to a subexpression of
   * it) might change the expression's value. That is the case if the expression is assignable by
   * other code or contains a method call. A method call's value can depend on state that does not
   * appear in the expression, such as a static field that the method reads. ({@link
   * MethodCall#isAssignableByOtherCode()} examines only the receiver and arguments.)
   *
   * @param expr an expression
   * @return true if code other than an assignment to {@code expr} might change its value
   */
  private static boolean mayChangeByOtherCode(JavaExpression expr) {
    return expr.isAssignableByOtherCode() || expr.containsOfClass(MethodCall.class);
  }

  /**
   * Returns true if {@code mapOrSubtype}'s value type (the V type argument to Map) is @Nullable.
   *
   * @param mapOrSubtype the Map type, or a subtype
   * @return true if {@code mapOrSubtype}'s value type is @Nullable
   */
  private boolean isValueTypeNullable(AnnotatedTypeMirror mapOrSubtype) {
    AnnotatedDeclaredType mapType =
        AnnotatedTypes.asSuper(nullnessTypeFactory, mapOrSubtype, MAP_TYPE);
    int numTypeArguments = mapType.getTypeArguments().size();
    if (numTypeArguments != 2) {
      throw new TypeSystemError("Wrong number %d of type arguments: %s", numTypeArguments, mapType);
    }
    AnnotatedTypeMirror valueType = mapType.getTypeArguments().get(1);
    return valueType.hasPrimaryAnnotation(NULLABLE);
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitReturn(
      ReturnNode n, TransferInput<NullnessValue, NullnessStore> in) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitReturn(n, in);

    if (result.getResultValue() == null) {
      // Make sure there is a value for return statements, to record (at this return
      // statement) the values of isPolyNullNotNull and isPolyNullNull.
      return recreateTransferResult(createDummyValue(), result);
    } else {
      return result;
    }
  }

  /**
   * Creates a dummy abstract value (whose type is not supposed to be looked at).
   *
   * @return a dummy abstract value
   */
  private NullnessValue createDummyValue() {
    TypeMirror dummy = analysis.getEnv().getTypeUtils().getPrimitiveType(TypeKind.BOOLEAN);
    AnnotationMirrorSet annos = new AnnotationMirrorSet();
    annos.addAll(nullnessTypeFactory.getQualifierHierarchy().getBottomAnnotations());
    return new NullnessValue(analysis, annos, dummy);
  }
}
