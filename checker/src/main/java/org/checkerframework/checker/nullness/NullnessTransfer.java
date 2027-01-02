package org.checkerframework.checker.nullness;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import org.checkerframework.checker.initialization.InitializationTransfer;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.dataflow.analysis.ConditionalTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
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
import org.checkerframework.dataflow.cfg.node.ThrowNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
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
   * True if the invocationPreservesArgumentNullness flag is turned on, meaning that after a method
   * call or constructor invocation, non-null arguments of the invocation (including the receiver)
   * are assumed to still be non-null.
   */
  private final boolean nonNullAssumptionAfterInvocation;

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
  }

  /**
   * Sets a given {@link Node} to non-null in the given {@code store}. If the node is an assignment
   * or a value-preserving cast, also sets to non-null the other expressions that {@link
   * #nodesWithValueOf} returns for it, because they have the same value as the node. For example,
   * after {@code (s = t).length()} both {@code s} and {@code t} are non-null, and after {@code
   * ((String) o).length()} {@code o} is non-null. Calls to this method implement case 2.
   *
   * @param store the store to update
   * @param node the node that should be non-null
   */
  protected void makeNonNull(NullnessStore store, Node node) {
    // For a node that is neither an assignment nor a cast, the result of nodesWithValueOf contains
    // at most the node itself.  Not calling nodesWithValueOf avoids its cost at every dereference.
    List<Node> parts =
        isAssignmentOrCast(node) ? nodesWithValueOf(node) : Collections.singletonList(node);
    for (Node part : parts) {
      store.insertValue(JavaExpression.fromNode(part), NONNULL);
    }
  }

  /**
   * Sets a given {@link Node} to non-null in the given {@code store}, which is the store
   * immediately after {@code node} is evaluated, as for the receiver of a field access. This is
   * like {@link #makeNonNull(NullnessStore, Node)}, but the code that is evaluated after {@code
   * node} does not affect which expressions are set to non-null (see {@link
   * #nodesWithValueOfWhereEvaluated}). It calls {@link #makeNonNull(NullnessStore, Node)} for each
   * of those expressions, so that an override of that method applies to them.
   *
   * @param store the store to update, which is the store immediately after {@code node} is
   *     evaluated
   * @param node the node that should be non-null
   */
  private void makeNonNullWhereEvaluated(NullnessStore store, Node node) {
    if (!isAssignmentOrCast(node)) {
      makeNonNull(store, node);
      return;
    }
    for (Node part : nodesWithValueOfWhereEvaluated(node)) {
      makeNonNull(store, part);
    }
  }

  /**
   * Returns true if the given node is an assignment or a cast. Only for such a node does {@link
   * #makeNonNull(NullnessStore, Node)} refine expressions other than the node itself.
   *
   * @param node a node
   * @return true if {@code node} is an assignment or a cast
   */
  private static boolean isAssignmentOrCast(Node node) {
    return node instanceof AssignmentNode || node instanceof TypeCastNode;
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
   * Sets a given {@link Node} {@code node} to non-null in the given {@link TransferResult}, which
   * is the result of the node that immediately follows {@code node}, as for the receiver of a field
   * access (see {@link #makeNonNullWhereEvaluated(NullnessStore, Node)}).
   *
   * @param result the transfer result to update
   * @param node the node that should be non-null
   */
  private void makeNonNullWhereEvaluated(
      TransferResult<NullnessValue, NullnessStore> result, Node node) {
    if (result.containsTwoStores()) {
      makeNonNullWhereEvaluated(result.getThenStore(), node);
      makeNonNullWhereEvaluated(result.getElseStore(), node);
    } else {
      makeNonNullWhereEvaluated(result.getRegularStore(), node);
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
   * Refines the result value of {@code result} to {@code @NonNull}.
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
      @Nullable NullnessValue firstValue,
      @Nullable NullnessValue secondValue,
      boolean notEqualTo) {
    res =
        super.strengthenAnnotationOfEqualTo(
            res, firstNode, secondNode, firstValue, secondValue, notEqualTo);
    if (firstNode instanceof NullLiteralNode) {
      NullnessStore thenStore = res.getThenStore();
      NullnessStore elseStore = res.getElseStore();

      List<Node> secondParts = nodesWithValueOf(secondNode);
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
    // pattern.  A record pattern calls the record component accessors after the operand is
    // evaluated and before `n` evaluates to true, and they might write an expression that has the
    // value of the operand, so for a record pattern, account for the code that is evaluated after
    // the operand.
    if (n.getPatternNode() instanceof DeconstructorPatternNode) {
      makeNonNull(thenStore, n.getOperand());
    } else {
      makeNonNullWhereEvaluated(thenStore, n.getOperand());
    }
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
  public TransferResult<NullnessValue, NullnessStore> visitMethodAccess(
      MethodAccessNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitMethodAccess(n, p);
    // The receiver of an instance method access is non-null. A static method access does not
    // ensure that the receiver is non-null.  The arguments of the call are evaluated after `n`.
    if (!n.isStatic()) {
      makeNonNullWhereEvaluated(result, n.getReceiver());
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
      makeNonNullWhereEvaluated(result, n.getReceiver());
    }
    return result;
  }

  @Override
  public TransferResult<NullnessValue, NullnessStore> visitThrow(
      ThrowNode n, TransferInput<NullnessValue, NullnessStore> p) {
    TransferResult<NullnessValue, NullnessStore> result = super.visitThrow(n, p);
    makeNonNullWhereEvaluated(result, n.getExpression());
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>When the invocationPreservesArgumentNullness flag is turned on, the receiver and arguments
   * that are passed to non-null parameters in a method call or constructor invocation are unsoundly
   * assumed to be non-null after the invocation. If the invocation throws an exception, this
   * assumption applies only to a receiver or argument that was non-null before the invocation.
   *
   * <p>When the flag is turned off, the analysis is sound: it checks that the method is
   * SideEffectFree or the receiver is unassignable. Only if either one of the two is true is the
   * receiver made non-null. Similar logic is applied to the arguments of the invocation.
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
    TransferResult<NullnessValue, NullnessStore> result = super.visitMethodInvocation(n, in);

    MethodInvocationTree tree = n.getTree();
    ExecutableElement method = n.getTarget().getMethod();

    boolean isMethodSideEffectFree = atypeFactory.isSideEffectFree(method);
    Node receiver = n.getTarget().getReceiver();
    // A static method invocation does not dereference its receiver.
    if (!n.getTarget().isStatic()
        && (nonNullAssumptionAfterInvocation
            || isMethodSideEffectFree
            || !JavaExpression.fromNode(receiver).isAssignableByOtherCode())) {
      // Make receiver non-null.
      makeNonNull(result, receiver);
      if (storeBeforeInvocation != null) {
        preserveNonNullInExceptionalStores(result, receiver, storeBeforeInvocation);
      }
    }

    // The rest of this method uses the tree.  A call that a CFG builder inserted, such as an
    // unboxing call, might have no tree.  An unboxing call has no arguments and is not a call to
    // Map.get.
    if (tree == null) {
      return result;
    }

    // For all formal parameters with a non-null annotation, make the actual argument non-null.
    // The point of this is to prevent cascaded errors -- the Nullness Checker will issue a
    // warning for the method invocation, but not for subsequent uses of the argument.  See test
    // case FlowNullness.java.
    AnnotatedExecutableType methodType = nullnessTypeFactory.getAnnotatedType(method);
    List<AnnotatedTypeMirror> methodParams = methodType.getParameterTypes();
    List<? extends ExpressionTree> methodArgs = tree.getArguments();
    for (int i = 0; i < methodParams.size() && i < methodArgs.size(); ++i) {
      if (methodParams.get(i).hasPrimaryAnnotation(NONNULL)
          && (nonNullAssumptionAfterInvocation
              || isMethodSideEffectFree
              || !JavaExpression.fromTree(methodArgs.get(i)).isAssignableByOtherCode())) {
        makeNonNull(result, n.getArgument(i));
        if (storeBeforeInvocation != null) {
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
        JavaExpression mapJe = JavaExpression.fromNode(receiver);
        // Viewpoint adaptation to a call such as `super.containsKey(k)` replaces the callee's
        // `this` by the caller's `this`, so a postcondition of `containsKey` such as
        // `@EnsuresKeyForIf(map = "this")` names the map `this`.  `super` and `this` denote the
        // same object, so a key for either one is a key for the map, whichever of the two is the
        // receiver.
        ExpressionTree keyTree = methodArgs.get(0);
        if (mapJe instanceof ThisReference || mapJe instanceof SuperReference) {
          isKeyFor =
              keyForTypeFactory.isKeyForMap("this", keyTree)
                  || keyForTypeFactory.isKeyForMap("super", keyTree);
        } else {
          isKeyFor = keyForTypeFactory.isKeyForMap(mapJe.toString(), keyTree);
        }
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
