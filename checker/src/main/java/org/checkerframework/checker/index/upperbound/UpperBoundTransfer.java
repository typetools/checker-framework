package org.checkerframework.checker.index.upperbound;

import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TryTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.index.IndexAbstractTransfer;
import org.checkerframework.checker.index.IndexRefinementInfo;
import org.checkerframework.checker.index.IndexUtil;
import org.checkerframework.checker.index.Subsequence;
import org.checkerframework.checker.index.inequality.LessThanAnnotatedTypeFactory;
import org.checkerframework.checker.index.qual.LessThan;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.checker.index.qual.SubstringIndexFor;
import org.checkerframework.checker.index.upperbound.UBQualifier.LessThanLengthOf;
import org.checkerframework.checker.index.upperbound.UBQualifier.UpperBoundUnknownQualifier;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PolyNull;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.common.value.qual.StaticallyExecutable;
import org.checkerframework.dataflow.analysis.RegularTransferResult;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.ArrayAccessNode;
import org.checkerframework.dataflow.cfg.node.ArrayCreationNode;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.BinaryOperationNode;
import org.checkerframework.dataflow.cfg.node.CaseNode;
import org.checkerframework.dataflow.cfg.node.ClassNameNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.FloatLiteralNode;
import org.checkerframework.dataflow.cfg.node.IntegerLiteralNode;
import org.checkerframework.dataflow.cfg.node.LocalVariableNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NumericalAdditionNode;
import org.checkerframework.dataflow.cfg.node.NumericalMultiplicationNode;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.cfg.node.SuperNode;
import org.checkerframework.dataflow.cfg.node.SwitchExpressionNode;
import org.checkerframework.dataflow.cfg.node.TernaryExpressionNode;
import org.checkerframework.dataflow.cfg.node.ThisNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.cfg.node.UnaryOperationNode;
import org.checkerframework.dataflow.cfg.node.ValueLiteralNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseException;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.dataflow.util.NodeUtils;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.StringToJavaExpression;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Contains the transfer functions for the upper bound type system, a part of the Index Checker.
 * This class implements the following refinement rules:
 *
 * <ul>
 *   <li>1. Refine the type of expressions used as an array dimension to be less than the length of
 *       the array to which the new array is assigned. For example, in {@code int[] array = new
 *       int[expr];}, the type of expr is {@code @LTEqLengthOf("array")}.
 *   <li>2. If {@code other * node} has type {@code typeOfMultiplication}, then if {@code other} is
 *       positive, then {@code node} is {@code typeOfMultiplication}.
 *   <li>3. If {@code other * node} has type {@code typeOfMultiplication}, if {@code other} is
 *       greater than 1, then {@code node} is {@code typeOfMultiplication} plus 1.
 *   <li>4. Given a subtraction node, {@code node}, that is known to have type {@code
 *       typeOfSubtraction}. An offset can be applied to the left node (i.e., the left node has the
 *       same type, but with an offset based on the right node).
 *   <li>5. In an addition expression, refine the two operands based on the type of the whole
 *       expression with appropriate offsets.
 *   <li>6. If an addition expression has a type that is less than the length of an array, and one
 *       of the operands is non-negative, then the other is less than or equal to the length of the
 *       array.
 *   <li>7. If an addition expression has a type that is less than the length of an array, and one
 *       of the operands is positive, then the other is also less than the length of the array.
 *   <li>8. if x &lt; y, and y has a type that is related to the length of an array, then x has the
 *       same type, with an offset that is one less.
 *   <li>9. if x &le; y, and y has a type that is related to the length of an array, then x has the
 *       same type.
 *   <li>10. refine the subtrahend in a subtraction which is greater than or equal to a certain
 *       offset. The type of the subtrahend is refined to the type of the minuend with the offset
 *       added.
 *   <li>11. if two variables are equal, they have the same type
 *   <li>12. If one node in a != expression is a sequence length field or method access (optionally
 *       with a constant offset subtracted) and the other node is less than or equal to that
 *       sequence length (minus the offset), then refine the other node's type to less than the
 *       sequence length (minus the offset).
 *   <li>13. If some Node a is known to be less than the length of some array, x, then the type of a
 *       + b is {@code @LTLengthOf(value="x", offset="-b")}. If b is known to be less than the
 *       length of some other array, y, then the type of a + b is {@code @LTLengthOf(value={"x",
 *       "y"}, offset={"-b", "-a"})}.
 *   <li>14. If a is known to be less than the length of x when some offset, o, is added to a (the
 *       type of a is {@code @LTLengthOf(value="x", offset="o"))}, then the type of a + b is
 *       {@code @LTLengthOf(value="x",offset="o - b")}. (Note, if "o - b" can be computed, then it
 *       is and the result is used in the annotation.)
 *   <li>15. If expression i has type {@code @LTLengthOf(value = "f2", offset = "f1.length")} int
 *       and expression j is less than or equal to the length of f1, then the type of i + j is
 *       {@code @LTLengthOf("f2")}.
 *   <li>16. If some Node a is known to be less than the length of some sequence x, then the type of
 *       a - b is {@code @LTLengthOf(value="x", offset="b")}.
 *   <li>17. If some Node a is known to be less than the length of some sequence x, and if b is
 *       non-negative or positive, then a - b should keep the types of a.
 *   <li>18. The type of a sequence length access (i.e., array.length) is
 *       {@code @LTLengthOf(value={"array"...}, offset="-1")} where "array"... is the set of all
 *       sequences that are the same length (via the SameLen checker) as "array"
 *   <li>19. If n is an array length field access, then the type of a.length combines
 *       {@code @LTEqLengthOf("a")} and the value of a.length in the store.
 *   <li>20. If n is a String.length() method invocation, then the type of s.length() combines
 *       {@code @LTEqLengthOf("s")} and the value of s.length() in the store.
 * </ul>
 */
public class UpperBoundTransfer extends IndexAbstractTransfer {

  /** The type factory associated with this transfer function. */
  private final UpperBoundAnnotatedTypeFactory atypeFactory;

  /** The int TypeMirror. */
  private final TypeMirror intTM;

  /** String.startsWith(String) method. */
  private final ExecutableElement startsWithMethod;

  /** String.endsWith(String) method. */
  private final ExecutableElement endsWithMethod;

  /** String.length() method. */
  private final ExecutableElement stringLengthMethod;

  /**
   * The assignment whose array dimension {@link #visitAssignment} is relating to the length of the
   * assigned array, or null if it is not doing so. When this is non-null, the refinements that
   * {@link #propagateToOperands} makes hold when this assignment completes, rather than when an
   * enclosing comparison completes (see {@link #nodesWithValueWhenRefined}).
   */
  private @Nullable AssignmentNode arrayDimensionAssignment = null;

  /**
   * Creates a new UpperBoundTransfer.
   *
   * @param analysis the analysis for this transfer function
   */
  public UpperBoundTransfer(UpperBoundAnalysis analysis) {
    super(analysis);
    atypeFactory = (UpperBoundAnnotatedTypeFactory) analysis.getTypeFactory();
    intTM = atypeFactory.types.getPrimitiveType(TypeKind.INT);

    startsWithMethod =
        TreeUtils.getMethod("java.lang.String", "startsWith", 1, atypeFactory.getProcessingEnv());
    endsWithMethod =
        TreeUtils.getMethod("java.lang.String", "endsWith", 1, atypeFactory.getProcessingEnv());
    stringLengthMethod =
        TreeUtils.getMethod("java.lang.String", "length", 0, atypeFactory.getProcessingEnv());
  }

  /**
   * Case 1: Refine the type of expressions used as an array dimension to be less than the length of
   * the array to which the new array is assigned. For example, in "int[] array = new int[expr];",
   * the type of expr is @LTEqLengthOf("array").
   *
   * <p>Does nothing else for an assignment to a {@code float} of a value that might have been
   * rounded (see {@link #mayRoundAssignedValue}), whose bound {@link #processCommonAssignment}
   * discards.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitAssignment(
      AssignmentNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitAssignment(node, in);

    if (mayRoundAssignedValue(node.getTarget(), node.getExpression())) {
      return result;
    }

    Node expNode = node.getExpression();

    // strip off typecast if any
    Node expNodeSansCast = (expNode instanceof TypeCastNode tcn) ? tcn.getOperand() : expNode;
    // null if right-hand-side is not an array creation expression
    ArrayCreationNode acNode = (expNodeSansCast instanceof ArrayCreationNode acn2) ? acn2 : null;

    // If the right-hand side might change the receiver or index of the target, as in `h.arr = new
    // int[(h = other).arr.length]`, or otherwise might change which array the target's expression
    // denotes, as `h = other` does in `h.a = new int[i][(h = other).n]`, then after the assignment
    // the target denotes a different array than the one that was created, so the dimension says
    // nothing about its length.
    if (acNode != null && !rhsMayRelocateTarget(node) && !targetMayDenoteDifferentLocation(node)) {
      // Right-hand side of assignment is an array creation expression
      List<Node> nodeList = acNode.getDimensions();
      // The tree is null only for a varargs array, which is not the right-hand side of an
      // assignment.
      if (nodeList.isEmpty() || !(acNode.getTree() instanceof NewArrayTree newArrayTree)) {
        return result;
      }
      Node dim = acNode.getDimension(0);
      JavaExpression arrayExpr = JavaExpression.fromNode(node.getTarget());
      Predicate<String> namesTarget = mightNameAssignedVariable(arrayExpr, node.getTarget());
      Node[] dims = nodeList.toArray(new Node[0]);
      Node[] laterDims = nodeList.subList(1, nodeList.size()).toArray(new Node[0]);
      // True of each expression that might name a variable that a dimension assigns.  The
      // assignments in the dimensions are collected once, rather than once per expression.
      Predicate<String> namesAssignedInDims = mightNameVariableAssignedIn(dims);
      Predicate<String> namesAssignedInLaterDims = mightNameVariableAssignedIn(laterDims);
      // A dimension that assigns an array element, as `(rows[0] = larger)` does in
      // `new int[rows[0].length][(rows[0] = larger).length]`, or that calls a method that is not
      // side-effect-free, might change the value of each expression that reads the heap.
      Tree targetTree = node.getTarget().getTree();
      TreePath targetPath = targetTree == null ? null : atypeFactory.getPath(targetTree);
      Predicate<String> readsHeap = expression -> mightReadHeap(expression, targetPath);
      // Use the source code of the dimensions, not the trees of their nodes, because the node for a
      // postfix increment such as `sizes[0]++` is a use of a synthetic variable.
      List<? extends ExpressionTree> dimTrees = newArrayTree.getDimensions();
      if (mightWriteHeap(dimTrees)) {
        namesAssignedInDims = namesAssignedInDims.or(readsHeap);
      }
      if (mightWriteHeap(dimTrees.subList(1, dimTrees.size()))) {
        namesAssignedInLaterDims = namesAssignedInLaterDims.or(readsHeap);
      }
      // Effectively final, so that a lambda expression can use it.
      Predicate<String> laterDimsMightChange = namesAssignedInLaterDims;
      DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
      if (arrayExpr instanceof ArrayAccess
          && DependentTypesHelper.selectors(arrayExpr).stream()
              .anyMatch(selector -> dependentTypesHelper.mightRead(selector, arrayExpr))) {
        // The array or the index of the target might read the element that the assignment
        // assigns, as `rows[0].length` does in `rows[rows[0].length] = new int[n + 1]` when it
        // evaluates to 0.  Then afterward the target's text might denote a different element than
        // the one that was assigned.  A method call might read the element too, as `index()` might
        // in `rows[index()] = new int[n + 1]`.  The selectors of a target such as `rows[0]`,
        // `rows[sizes[0]]`, `rows[s.length()]` (where `s` is a String), or `cube[0][0]` (where
        // `cube` is an `int[][][]`) do not read the assigned element.
        return result;
      }
      // For an array-element target, the test above handles the assignment itself.
      Predicate<String> selectorNamesTarget =
          arrayExpr instanceof ArrayAccess ? expression -> false : namesTarget;
      if (IndexUtil.selectorMightName(
          arrayExpr,
          selectorNamesTarget
              .or(namesAssignedInDims)
              .or(mightNameVariableAssignedIn(node.getTarget())))) {
        // The target was evaluated before the dimensions and before the assignment, so if
        // evaluating the dimensions, the target, or the assignment reassigns a variable that
        // selects the target, then afterward the target's text no longer denotes the array that was
        // assigned.  For example, `k = 1` reassigns `k` in `arrs[k] = new int[n][k = 1]`.  The
        // target itself reassigns `box` after reading `box.n` in
        // `rows[box.n + (box = other).width]`; its text is `rows[box.n + Box.width]`, because a
        // Java expression omits the qualifier `(box = other)` of the static field `Box.width`.  The
        // assignment itself changes `f` in `boxes[holder.f.length].f = new int[n + 1]` when
        // `holder` is `boxes[0]`.  A dimension that reassigns the target's variable but not its
        // selector, as in `h.arr = new int[one(h.arr = b) + n]`, does not change which variable the
        // target denotes; that variable holds the new array, and the filters below remove the facts
        // about its old value.
        return result;
      }
      JavaExpression dimExpr = JavaExpression.fromNode(dim);
      // An array element that the assignment assigns holds an array, so it is not an element of
      // primitive type, such as `sizes[0]` in `out[0] = new int[sizes[0]]` or in
      // `out[0] = new int[sizes[0] + 1]`.  But a method call might read the assigned element, as
      // `sizes()` might in `out[0] = new int[sizes()[0] + 1]`, so a fact about an expression that
      // contains a method call, other than one of `String.length()`, is not stored.  This is
      // consistent with the store, which discards the values of method calls when an array element
      // is assigned.
      Predicate<JavaExpression> expressionNamesTarget =
          arrayExpr instanceof ArrayAccess
              ? expression -> dependentTypesHelper.mightRead(expression, arrayExpr)
              : expression -> namesTarget.test(expression.toString());
      boolean dimNamesTarget = expressionNamesTarget.test(dimExpr);
      // An offset of a fact that is derived from the dimension is (a part of) an operand of the
      // dimension.  For an array-element target, `namesTarget` ignores method calls, so use
      // `mightRead`, which does not:  keep an offset such as `sizes[0]` in
      // `out[0] = new int[n + sizes[0]]`, but not `size()` in
      // `out[0] = new int[n + size()]`.  If `mightRead` is false of the whole dimension, then it is
      // false of each part, so there is no need to parse the offsets.  The facts from `in` are
      // filtered by `stalePrevious`, which does not depend on the dimension.
      Predicate<String> staleOffset;
      if (!(arrayExpr instanceof ArrayAccess)) {
        staleOffset = namesTarget;
      } else if (!dimNamesTarget) {
        staleOffset = expression -> false;
      } else {
        staleOffset =
            expression -> dependentTypesHelper.mightRead(expression, arrayExpr, targetPath);
      }
      // A later dimension might reassign a variable in the first dimension, as `n = m` does in
      // `a = new int[n][n = m]` and in `a = new int[m + n][n = 1]`.  Then the first dimension no
      // longer denotes the length of `a`, so no fact is stored for it (see the use of
      // `staleOperand` below), for an operand that names the variable, such as `n`, or with an
      // offset that names the variable.  A fact is still stored for an operand that the later
      // dimension does not change, such as `m`, if it does not depend on the reassigned variable.
      // That is the role of `laterDimsMightChange`.
      // The qualifiers in `in` describe the state before the assignment, so their facts that name
      // the target are about the old array.  Remove those facts before combining the qualifiers
      // with the new bound, so that no fact about the old array is restored for the new array.
      // Also remove facts that name a variable that a dimension assigns, as `b` in
      // `a = new int[n][(b = c).length]`:  such a fact might come from the value of a node that was
      // computed before the assignment, so it would be about the old value of the variable.
      Predicate<String> stalePrevious = namesTarget.or(namesAssignedInDims);
      String arrayString = arrayExpr.toString();
      LessThanLengthOf newInfo =
          (LessThanLengthOf) UBQualifier.createUBQualifier(arrayString, "-1");
      UBQualifier previousQualifier =
          withoutFactsNaming(stalePrevious).apply(getUBQualifier(dim, in));
      UBQualifier combined = previousQualifier.combineFacts(newInfo);

      // The dimension was evaluated before the assignment, so an expression in it that names the
      // target, such as `a.length` in `a = new int[i + a.length]`, is about the old array.  After
      // the assignment, the same text would name the new array.  So, store no fact for such an
      // expression, and store no fact whose offset is such an expression, such as the fact
      // `@LTLengthOf(value = "a", offset = "a.length - 1")` that would be derived for `i`.  Other
      // facts remain valid, such as `@LTEqLengthOf("a")` for `i`, which follows from the old
      // `a.length` being non-negative.  Likewise, store no fact for a dimension that names a
      // variable that a dimension assigns:  the dimension might have read the variable before the
      // assignment, as `sizes[box.n + (box = other).width]` reads `box.n`, but a Java expression
      // omits the qualifier `(box = other)` of the static field `Box.width`.
      // `insertUnlessStale` checks for variables, fields, and array elements that `dim` itself
      // assigns.
      Predicate<JavaExpression> staleOperand =
          expressionNamesTarget.or(expression -> laterDimsMightChange.test(expression.toString()));

      // The refinements of `dim` and of its operands hold when `node` completes.  Code that is
      // evaluated later, as `i = 0` in `sink(a = new int[i + 1], a[i], i = 0)`, does not matter.
      // But code that is evaluated after `dim` and before `node` completes does, such as a later
      // dimension:  in `a = new int[this.f][incrementF()]`, the length of `a` is the value of
      // `this.f` before `incrementF()` changes it.
      arrayDimensionAssignment = node;
      try {
        insertUnlessStale(result.getRegularStore(), dim, combined, staleOperand);
        propagateToOperands(
            newInfo,
            dim,
            in,
            result.getRegularStore(),
            stalePrevious,
            staleOffset.or(laterDimsMightChange),
            staleOperand);
      } finally {
        arrayDimensionAssignment = null;
      }
    }
    return result;
  }

  /**
   * Discards the bound of a value that is stored into a {@code float} (or {@code Float}) and might
   * have been rounded (see {@link #mayRoundAssignedValue}), so that neither the assignment nor its
   * target has a {@link LessThanLengthOf} or polymorphic qualifier. The Upper Bound Checker gives a
   * {@code float} that is converted from an integral value the type of that value, but rounding
   * might make the {@code float} greater than the integral value, so the bound might not hold for
   * the {@code float}. If {@code n} is 67108870 and has type {@code @LTLengthOf("a")}, and {@code
   * a.length} is 67108871, then after {@code float f = n}, {@code f} is 67108872.0f. A later
   * conversion to {@code double}, as in {@code double d = f}, would otherwise carry the invalid
   * bound to a variable that {@link #mightBeRoundedToFloat} cannot recognize. A literal qualifier
   * is kept, because {@link UpperBoundAnnotatedTypeFactory#getWidenedAnnotations} discards it if
   * rounding changes it. The same holds for an assignment to a {@code double} of a {@code float}
   * that might have been rounded, as in {@code double d = (float) n}.
   *
   * <p>If the only rounding is that of a {@code long} to {@code double}, then the part of the bound
   * that rounding cannot invalidate is kept (see {@link #boundAfterRounding}).
   *
   * <p>The bound is discarded before the store is updated, because the store also merges the
   * assigned value into the values of locations that might be aliases of the target. For example,
   * if {@code p} and {@code q} might be the same object, then {@code p.v = n} for a {@code float}
   * field {@code v} gives {@code q.v} the least upper bound of its previous value and the value of
   * {@code n}, which might not hold for the rounded value that {@code q.v} then holds.
   */
  @Override
  protected @Nullable CFValue processCommonAssignment(
      TransferInput<CFValue, CFStore> in,
      AssignmentNode assignment,
      Node lhs,
      Node rhs,
      CFStore store,
      @Nullable CFValue rhsValue) {
    CFValue value = rhsValue;
    if (value != null && mayRoundAssignedValue(lhs, rhs)) {
      UBQualifier qualifier =
          getUBQualifier(analysis.getTypeFactory().getQualifierHierarchy(), value);
      if (qualifier.isLessThanLengthQualifier() || qualifier.isPoly()) {
        value =
            analysis.createSingleAnnotationValue(
                atypeFactory.convertUBQualifierToAnnotation(
                    boundAfterRounding(qualifier, assignment)),
                value.getUnderlyingType());
      }
    }
    return super.processCommonAssignment(in, assignment, lhs, rhs, store, value);
  }

  /**
   * Returns the part of the given qualifier that holds for the value that the given assignment
   * stores, if the assignment might round the value (see {@link #mayRoundAssignedValue}).
   *
   * <p>If the only rounding is that of a {@code long} to {@code double}, as in {@code double d =
   * l}, then each bound with an integer offset still holds. If {@code l + k < a.length} for an
   * {@code int} {@code k}, then {@code l} is less than 2<sup>31</sup> + 2<sup>31</sup>, which is
   * less than 2<sup>53</sup>, so either {@code l} converts to {@code double} exactly, or {@code l}
   * is less than -2<sup>53</sup>, and rounding it changes it by at most 1024, so that the rounded
   * value plus {@code k} is still negative. A bound with an offset that is an expression, such as
   * {@code @LTLengthOf(value = "a", offset = "x")}, might not hold, because {@code x} might be a
   * {@code long}. Nor might a bound whose sequence the right-hand side changes after computing the
   * value (see {@link #qualifierWhenAssignmentCompletes}). Otherwise, no bound is known to hold.
   *
   * @param qualifier the qualifier of the assigned value, a {@link LessThanLengthOf} or polymorphic
   *     qualifier
   * @param node an assignment that might round the value that it stores
   * @return the part of {@code qualifier} that holds for the stored value
   */
  private UBQualifier boundAfterRounding(UBQualifier qualifier, AssignmentNode node) {
    if (qualifier instanceof LessThanLengthOf && onlyRoundsLongToDouble(node)) {
      // The qualifier might describe a sequence that the right-hand side changes after the value is
      // computed, as in `d = keep(n, a = new int[0])` for a method `keep` whose return type is
      // polymorphic:  the type of the call is the type of `n`, which is about the old `a`.
      UBQualifier whenAssignmentCompletes =
          qualifierWhenAssignmentCompletes(qualifier, node.getExpression(), node);
      if (whenAssignmentCompletes instanceof LessThanLengthOf ltl) {
        return ltl.keepOnlyIntOffsets();
      }
    }
    return UpperBoundUnknownQualifier.UNKNOWN;
  }

  /**
   * Returns true if the only conversion that might round the value that the given assignment stores
   * is a conversion of a {@code long} to {@code double} (see {@link #mightRoundLongToDouble}).
   *
   * @param node an assignment
   * @return true if the only rounding of the stored value is that of a {@code long} to {@code
   *     double}
   */
  private boolean onlyRoundsLongToDouble(AssignmentNode node) {
    TypeKind targetKind = TypeKindUtils.primitiveOrBoxedToTypeKind(node.getTarget().getType());
    Node rhs = node.getExpression();
    return targetKind == TypeKind.DOUBLE
        && !boundOfValueMightPrecedeRounding(rhs)
        && mightRoundLongToDouble(rhs);
  }

  /**
   * Returns true if the given assignment stores into a {@code float} (or {@code Float}) a value
   * whose bound might not hold for the stored value, because a conversion to {@code float} might
   * have rounded it (see {@link #processCommonAssignment}). Returns false if the value is a {@code
   * float} that the assignment does not change (see {@link #isUnroundedFloat}) or is converted
   * exactly (see {@link #isExactConversionToFloat}).
   *
   * <p>Also returns true if the assignment stores into a {@code double} a {@code float} value whose
   * bound might not hold for it, which a conversion widens to {@code double}, as in {@code double d
   * = (float) n}. The explicit cast keeps the bound of {@code n}, but it might round {@code n} up.
   * The {@code double} {@code d} holds the rounded value, and a later comparison of {@code d}
   * cannot recognize that it was rounded (see {@link #mightBeRoundedToFloat}). The same holds for a
   * {@code double} conditional expression, an arm of which might have been rounded to {@code
   * float}, as in {@code double d = b ? (float) n : x} (see {@link
   * #boundOfValueMightPrecedeRounding}). Likewise, returns true if the assignment stores into a
   * {@code double} a {@code long} value, which a conversion to {@code double} might round up, as in
   * {@code double d = l} (see {@link #mightRoundLongToDouble}).
   *
   * @param lhs the left-hand side of an assignment
   * @param rhs the right-hand side of the assignment
   * @return true if the assignment stores into a {@code float} or {@code double} a value that might
   *     have been rounded
   */
  private boolean mayRoundAssignedValue(Node lhs, Node rhs) {
    TypeKind targetKind = TypeKindUtils.primitiveOrBoxedToTypeKind(lhs.getType());
    if (targetKind == TypeKind.DOUBLE) {
      return boundOfValueMightPrecedeRounding(rhs) || mightRoundLongToDouble(rhs);
    }
    if (targetKind != TypeKind.FLOAT) {
      return false;
    }
    return !isUnroundedFloat(rhs) && !isExactConversionToFloat(rhs);
  }

  /**
   * Returns true if the given value, of type {@code double} or {@code Double}, might be the result
   * of a conversion of a {@code long} to {@code double}, which might round the value up, so that
   * the bound of the {@code long} might not hold for it. Looks through widening and narrowing
   * conversions, casts, boxing conversions, and the arms of a conditional expression. For example,
   * returns true for {@code l}, {@code (double) l}, and {@code b ? l : d} for a {@code long} {@code
   * l} and a {@code double} {@code d}, and for the boxing in {@code Double boxed = (double) l}.
   * Returns false for {@code (int) l}, whose {@code int} value converts to {@code double} exactly.
   *
   * @param value a value of type {@code double} or {@code Double}
   * @return true if {@code value} might be a {@code long} value rounded to {@code double}
   */
  private boolean mightRoundLongToDouble(Node value) {
    Node node = value;
    while (true) {
      if (node instanceof TernaryExpressionNode ternary) {
        return mightRoundLongToDouble(ternary.getThenOperand())
            || mightRoundLongToDouble(ternary.getElseOperand());
      }
      if (node instanceof MethodInvocationNode invocation && invocation.isBoxing()) {
        // A boxing conversion does not change the value, and the boxed value has the bound of the
        // value that it boxes.
        node = invocation.getArgument(0);
        continue;
      }
      Node operand;
      if (node instanceof WideningConversionNode widening) {
        operand = widening.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        operand = narrowing.getOperand();
      } else if (node instanceof TypeCastNode cast) {
        operand = cast.getOperand();
      } else {
        return false;
      }
      TypeKind operandKind = TypeKindUtils.primitiveOrBoxedToTypeKind(operand.getType());
      if (operandKind == TypeKind.LONG) {
        // Only a conversion of the `long` to a floating-point type might round it.  A conversion
        // to an integral type, as in `(@LTLengthOf("a") int) l`, yields an integral value whose
        // conversion to `double` is exact.
        TypeKind nodeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType());
        return nodeKind != null && TypeKindUtils.isFloatingPoint(nodeKind);
      }
      if (operandKind != null && !TypeKindUtils.isFloatingPoint(operandKind)) {
        // The operand is a `byte`, `short`, `char`, or `int`, which converts to `double` exactly.
        // Conversions inside it, such as from a `long` to `int`, do not round to `double`.
        return false;
      }
      node = operand;
    }
  }

  /**
   * Returns true if the bound of the given value might describe a value from before a conversion
   * rounded it to a {@code float}. Looks through widening and narrowing conversions, casts, and
   * boxing and unboxing of a {@code double} (as in {@code Double boxed = (double) (float) n}) to
   * the first {@code float} value, and returns true if that value is neither a {@code float} whose
   * type the Upper Bound Checker does not take from an unrounded value (see {@link
   * #isUnroundedFloat}) nor an exact conversion to {@code float} (see {@link
   * #isExactConversionToFloat}). For example, returns true for {@code (double) (float) n} for an
   * {@code int} {@code n}, but false for the widening to {@code double} of a {@code float}
   * variable. Returns false if there is no such {@code float} value, as for {@code d} or {@code
   * (double) i} for a {@code double} {@code d} and an {@code int} {@code i}.
   *
   * <p>Also looks through the arms of a conditional expression, and returns true if it returns true
   * for either arm. The Upper Bound Checker gives a conditional expression the least upper bound of
   * the types of its arms, after converting each arm to the type of the conditional expression, so
   * the bound of the conditional expression might describe an arm that was rounded. For example,
   * returns true for the {@code double} conditional expression {@code b ? (c ? n : f) : d}, because
   * the inner conditional expression, of type {@code float}, converts {@code n} to {@code float}.
   * If {@code n} is 67108870 and has type {@code @LTLengthOf("a")}, then the inner conditional
   * expression might be 67108872.0f, though its type is {@code @LTLengthOf("a")}. Likewise, looks
   * through the arguments of a call to {@code Math.min}, whose type the Upper Bound Checker
   * computes from the types of its arguments, as for {@code Math.min((float) n, 67108872.0)}.
   * Likewise, looks through the arguments of a call to a method whose declared return type is
   * {@code @PolyUpperBound}, because the call might have the type of an argument.
   *
   * @param value a value
   * @return true if the bound of {@code value} might describe a value from before rounding to a
   *     {@code float}
   */
  private boolean boundOfValueMightPrecedeRounding(Node value) {
    Node node = value;
    while (true) {
      if (node instanceof TernaryExpressionNode ternary) {
        return boundOfValueMightPrecedeRounding(ternary.getThenOperand())
            || boundOfValueMightPrecedeRounding(ternary.getElseOperand());
      }
      if (TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType()) == TypeKind.FLOAT) {
        return !isUnroundedFloat(node) && !isExactConversionToFloat(node);
      }
      if (node instanceof WideningConversionNode widening) {
        node = widening.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        node = narrowing.getOperand();
      } else if (node instanceof TypeCastNode cast) {
        node = cast.getOperand();
      } else if (node instanceof MethodInvocationNode invocation
          && isDoubleBoxingOrUnboxing(invocation)) {
        // Boxing or unboxing a `double` does not change it, and the result has the bound of the
        // value, as `Double boxed = (double) (float) n` does.
        node = boxedOrUnboxedValue(invocation);
      } else if (node instanceof MethodInvocationNode invocation
          && (isMathMinCall(invocation) || hasPolymorphicReturnType(invocation))) {
        // The Upper Bound Checker gives a call to `Math.min` a type that it computes from the
        // types of the arguments.  It discards the bound of an argument that the call's own
        // conversion might round, but not of an argument that was rounded earlier, as `(float) n`
        // is in the `double` call `Math.min((float) n, 67108872.0)`.  Likewise, the type of a call
        // to a method whose return type is `@PolyUpperBound` comes from the types of the
        // arguments.  (A `float` call is handled above, by `isUnroundedFloat`.)
        for (Node argument : invocation.getArguments()) {
          if (boundOfValueMightPrecedeRounding(argument)) {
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
   * Returns true if the given method invocation is a call to {@code Math.min}.
   *
   * @param invocation a method invocation
   * @return true if {@code invocation} is a call to {@code Math.min}
   */
  private boolean isMathMinCall(MethodInvocationNode invocation) {
    MethodInvocationTree invocationTree = invocation.getTree();
    return invocationTree != null && atypeFactory.isMathMin(invocationTree);
  }

  /**
   * Returns true if the given method invocation calls a method whose declared return type is
   * polymorphic, as in {@code @PolyUpperBound double id(@PolyUpperBound double d)}. The type of
   * such a call might be the type of an argument.
   *
   * @param invocation a method invocation
   * @return true if {@code invocation} calls a method whose declared return type is polymorphic
   */
  private boolean hasPolymorphicReturnType(MethodInvocationNode invocation) {
    return atypeFactory
        .getAnnotatedType(invocation.getTarget().getMethod())
        .getReturnType()
        .hasPrimaryAnnotation(atypeFactory.POLY);
  }

  /**
   * Returns true if {@code rhs}, the right-hand side of an assignment, is a conversion to {@code
   * float} of a {@code byte}, {@code short}, or {@code char}, possibly through assignments and
   * boxing or unboxing of the {@code float}, as in {@code f = s} or {@code f = (float) s} for a
   * {@code short} {@code s}. Every value of those types is exactly representable as a {@code
   * float}, so the conversion does not round the value, and the value's bound holds for the target.
   * By contrast, a conversion of an {@code int} or {@code long} might round it. The type of an
   * explicit cast does not have the bound of its operand, but it has a bound that is written in the
   * cast, as in {@code f = (@LTLengthOf("a") float) s}.
   *
   * @param rhs the right-hand side of an assignment
   * @return true if {@code rhs} converts a {@code byte}, {@code short}, or {@code char} to {@code
   *     float}
   */
  private static boolean isExactConversionToFloat(Node rhs) {
    Node node = rhs;
    while (true) {
      if (node instanceof AssignmentNode assignment) {
        node = assignment.getExpression();
      } else if (node instanceof MethodInvocationNode invocation
          && isFloatBoxingOrUnboxing(invocation)) {
        // Boxing or unboxing a `float` does not change it, as in `Float boxed = (float) s`.
        node = boxedOrUnboxedValue(invocation);
      } else {
        break;
      }
    }
    Node operand;
    if (node instanceof WideningConversionNode widening) {
      operand = widening.getOperand();
    } else if (node instanceof TypeCastNode cast && cast.getType().getKind() == TypeKind.FLOAT) {
      // The control flow graph represents an explicit cast, as in `(float) s`, as a
      // `TypeCastNode` rather than as a `WideningConversionNode`.
      operand = cast.getOperand();
    } else {
      return false;
    }
    TypeKind operandKind = operand.getType().getKind();
    return operandKind == TypeKind.BYTE
        || operandKind == TypeKind.SHORT
        || operandKind == TypeKind.CHAR;
  }

  /**
   * Returns true if the given node, the right-hand side of an assignment to a {@code float} or
   * {@code Float}, is a {@code float} or {@code Float} whose type the Upper Bound Checker does not
   * take from an unrounded value. Then the assignment does not change the value, so {@link
   * #processCommonAssignment} need not remove its bound. That is the case for a read of a variable,
   * field, or array element of type {@code float} or {@code Float}, for an assignment to one, and
   * for an unboxing or boxing of such a value, possibly cast to {@code float} or {@code Float}.
   * Their types are the declared or refined types of {@code float} locations. It is also the case
   * for a {@code float} literal, such as {@code 10f}, whose value the compiler has already rounded
   * to a {@code float}. It is also the case for a call to a method whose declared return type is
   * not polymorphic, other than {@code Math.min}: the type of such a call is the declared type of
   * the value that the method returns, as for a {@code float} parameter. It is also the case for a
   * conditional expression, or a call to {@code Math.min}, each of whose arms or arguments is such
   * a {@code float} or an exact conversion to {@code float} (see {@link
   * #isExactConversionToFloat}), as for {@code b ? f : g} for {@code float}s {@code f} and {@code
   * g}, and for {@code Math.min(limit, 10f)} for a {@code float} {@code limit}. The Upper Bound
   * Checker gives a call to {@code Math.min} a type that it computes from the types of the
   * arguments. It is not the case for other {@code float} expressions, such as {@code b ? n : 0f}
   * for an {@code int} {@code n}, which rounds {@code n} but might have its type, {@code Math.min(b
   * ? n : f, 0f)}, which might have the type of that conditional expression, or a call to a method
   * whose return type is {@code @PolyUpperBound}, which might have the type of an argument that the
   * call rounds.
   *
   * @param rhs the right-hand side of an assignment to a {@code float} or {@code Float}
   * @return true if the value of {@code rhs} is a {@code float} whose type does not come from an
   *     unrounded value
   */
  private boolean isUnroundedFloat(Node rhs) {
    Node node = rhs;
    while (true) {
      if (TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType()) != TypeKind.FLOAT) {
        return false;
      }
      if (node instanceof TernaryExpressionNode ternary) {
        // The type of a conditional expression is the least upper bound of the types of its arms,
        // each converted to `float`.  Its bound holds if the bound of each arm holds.
        Node thenOperand = ternary.getThenOperand();
        Node elseOperand = ternary.getElseOperand();
        return (isUnroundedFloat(thenOperand) || isExactConversionToFloat(thenOperand))
            && (isUnroundedFloat(elseOperand) || isExactConversionToFloat(elseOperand));
      } else if (node instanceof TypeCastNode cast) {
        node = cast.getOperand();
      } else if (node instanceof MethodInvocationNode invocation) {
        MethodInvocationTree invocationTree = invocation.getTree();
        if (isFloatBoxingOrUnboxing(invocation)) {
          node = boxedOrUnboxedValue(invocation);
        } else if (invocationTree != null && atypeFactory.isMathMin(invocationTree)) {
          // The type of the call comes from the types of its arguments, as for a conditional
          // expression.  The factory discards the bound of an argument that the call converts from
          // an `int` or `long`, but not of a `float` argument that was rounded earlier, as `b ? n :
          // f` is.
          for (Node argument : invocation.getArguments()) {
            if (!isUnroundedFloat(argument) && !isExactConversionToFloat(argument)) {
              return false;
            }
          }
          return true;
        } else {
          return !hasPolymorphicReturnType(invocation);
        }
      } else {
        // The type of a `float` literal, such as `10f`, describes the literal's value, which the
        // compiler has already rounded to a `float`.
        return node instanceof LocalVariableNode
            || node instanceof FieldAccessNode
            || node instanceof ArrayAccessNode
            || node instanceof AssignmentNode
            || node instanceof FloatLiteralNode;
      }
    }
  }

  /**
   * A variable that an assignment assigns (null for an array element), and the location of the
   * assignment.
   *
   * @param variable the variable that the assignment assigns, or null if the assignment assigns an
   *     array element
   * @param path the path to the assignment, or null if it is not known
   */
  private record AssignedVariable(@Nullable VariableElement variable, @Nullable TreePath path) {}

  /**
   * Returns a predicate that is true of each Java expression that might name a variable that one of
   * {@code nodes} assigns. It is equivalent to {@link
   * DependentTypesHelper#mightNameVariableAssignedIn(String, Node...)}, but it scans {@code nodes}
   * only once, rather than once per expression.
   *
   * @param nodes nodes, possibly assignment nodes
   * @return a predicate that is true of each Java expression that might name a variable that one of
   *     {@code nodes} assigns
   */
  private Predicate<String> mightNameVariableAssignedIn(Node... nodes) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    List<AssignedVariable> assigned = new ArrayList<>();
    dependentTypesHelper.assignsVariableThat(
        (variable, path) -> {
          assigned.add(new AssignedVariable(variable, path));
          return false;
        },
        nodes);
    if (assigned.isEmpty()) {
      return expression -> false;
    }
    return expression -> {
      for (AssignedVariable a : assigned) {
        if (dependentTypesHelper.mightName(expression, a.variable(), a.path())) {
          return true;
        }
      }
      return false;
    };
  }

  /**
   * Returns a predicate that is true of each Java expression that might name the variable that
   * {@code target} assigns, or a predicate that is always false if {@code target} is not a local
   * variable, a field, or an array element.
   *
   * <p>If {@code target} is an array element, the predicate is true of each expression whose value
   * the assignment might change: each expression that contains an access of an array element that
   * might be the assigned one, or a method call other than {@code String.length()} (see {@link
   * DependentTypesHelper#mightRead(String, JavaExpression, TreePath)}). For example, after {@code
   * rows[0] = new int[n + 1]}, the text {@code rows[0].length} denotes the length of the new row.
   * But {@code cube[0][0] = new int[n + 1]}, where {@code cube} is an {@code int[][][]}, does not
   * change {@code cube[0]}.
   *
   * @param targetExpr the Java expression for {@code target}
   * @param target the left-hand side of an assignment
   * @return a predicate that is true of each Java expression that might name the variable that
   *     {@code target} assigns
   */
  private Predicate<String> mightNameAssignedVariable(JavaExpression targetExpr, Node target) {
    Tree targetTree = target.getTree();
    TreePath path = targetTree == null ? null : atypeFactory.getPath(targetTree);
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    if (targetExpr instanceof ArrayAccess) {
      // `mightName` ignores method calls.  `mightRead` assumes that each name in the expression
      // denotes the same variable at `path` as where the expression was written.
      return expression ->
          dependentTypesHelper.mightName(expression, null, path)
              || dependentTypesHelper.mightRead(expression, targetExpr, path);
    }
    VariableElement variable = IndexUtil.assignedVariable(targetExpr);
    if (variable == null) {
      return expression -> false;
    }
    return expression -> dependentTypesHelper.mightName(expression, variable, path);
  }

  /**
   * Returns true if evaluating one of {@code trees} might assign an array element or might call a
   * method or constructor that is not side-effect-free. An array element is assigned via an
   * assignment, a compound assignment, or an increment or decrement whose target is an array
   * access. A method or constructor that is not side-effect-free might assign any field or array
   * element, as the constructor of a local class whose field initializer assigns a field does.
   * Assignments of local variables and fields are not considered; see {@link
   * #mightNameVariableAssignedIn}. This method is conservative: it also examines the bodies of
   * lambda expressions and of classes, which might not be evaluated.
   *
   * @param trees expressions in the source code
   * @return true if evaluating one of {@code trees} might assign an array element or might call a
   *     method or constructor that is not side-effect-free
   */
  private boolean mightWriteHeap(List<? extends ExpressionTree> trees) {
    /* Sets {@code found} if the scanned tree might write the heap. */
    class HeapWriteFinder extends TreeScanner<Void, Void> {
      /* True if the scanned tree might write an array element or call an impure method. */
      boolean found = false;

      @Override
      public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
        if (!atypeFactory.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
          found = true;
        }
        return super.visitMethodInvocation(tree, p);
      }

      @Override
      public Void visitNewClass(NewClassTree tree, Void p) {
        if (!atypeFactory.isSideEffectFree(TreeUtils.elementFromUse(tree))) {
          found = true;
        }
        return super.visitNewClass(tree, p);
      }

      /*
       * Sets {@code found} if {@code target} is an array access.
       *
       * @param target the target of an assignment, compound assignment, increment, or decrement
       */
      void checkTarget(ExpressionTree target) {
        if (TreeUtils.withoutParens(target) instanceof ArrayAccessTree) {
          found = true;
        }
      }

      @Override
      public Void visitAssignment(AssignmentTree tree, Void p) {
        checkTarget(tree.getVariable());
        return super.visitAssignment(tree, p);
      }

      @Override
      public Void visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
        checkTarget(tree.getVariable());
        return super.visitCompoundAssignment(tree, p);
      }

      @Override
      public Void visitUnary(UnaryTree tree, Void p) {
        switch (tree.getKind()) {
          case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT ->
              checkTarget(tree.getExpression());
          default -> {}
        }
        return super.visitUnary(tree, p);
      }
    }
    HeapWriteFinder finder = new HeapWriteFinder();
    finder.scan(trees, null);
    return finder.found;
  }

  /**
   * Returns true if the value of {@code expression} might depend on the heap: that is, if {@code
   * expression} contains an array access, a method call other than {@code String.length()}, or an
   * access of a field that is not final, or if it cannot be parsed at {@code path}. A method that
   * is not side-effect-free might change the value of such an expression. For example, a call in a
   * dimension of an array creation might assign the field {@code sf} that another dimension reads.
   *
   * @param expression a Java expression
   * @param path the location at which to parse {@code expression}, or null if it is not known
   * @return true if the value of {@code expression} might depend on the heap
   */
  private boolean mightReadHeap(String expression, @Nullable TreePath path) {
    if (path == null) {
      return true;
    }
    JavaExpression expr;
    try {
      expr = StringToJavaExpression.atPath(expression, path, atypeFactory.getChecker());
    } catch (JavaExpressionParseException e) {
      return true;
    }
    boolean[] result = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitArrayAccess(ArrayAccess arrayAccessExpr, Void p) {
        result[0] = true;
        return null;
      }

      @Override
      protected Void visitMethodCall(MethodCall methodCallExpr, Void p) {
        if (!methodCallExpr.getElement().equals(stringLengthMethod)) {
          result[0] = true;
          return null;
        }
        return super.visitMethodCall(methodCallExpr, p);
      }

      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccessExpr, Void p) {
        if (!fieldAccessExpr.isFinal()) {
          result[0] = true;
          return null;
        }
        return super.visitFieldAccess(fieldAccessExpr, p);
      }
    }.scan(expr, null);
    return result[0] || expr.containsUnknown();
  }

  /**
   * Returns a function that removes from a qualifier each fact that has an expression for which
   * {@code remove} is true. The function is for qualifiers that were computed before an assignment,
   * with {@code remove} true of expressions that might name the assigned variable, such as one from
   * {@link #mightNameAssignedVariable}: their facts that name the assigned variable describe its
   * old value.
   *
   * @param remove true of each expression whose facts to remove
   * @return a function that removes from a qualifier each fact that has an expression for which
   *     {@code remove} is true
   */
  private static UnaryOperator<UBQualifier> withoutFactsNaming(Predicate<String> remove) {
    return qualifier ->
        qualifier instanceof LessThanLengthOf ltlQualifier
            ? ltlQualifier.removeExpressions(remove)
            : qualifier;
  }

  /**
   * Returns {@code value} without each sequence-offset pair of its upper bound in which the
   * sequence or the offset might name {@code variable}. For example, for the assignment {@code i =
   * x}, if the value of {@code x} is {@code @LTLengthOf(value = {"a", "b"}, offset = {"i", "0"})},
   * then this method returns {@code @LTLengthOf("b")}, which {@link #processCommonAssignment}
   * stores as {@code i}'s value after the assignment.
   */
  @Override
  protected @Nullable CFValue valueNotNaming(
      CFValue value, @Nullable VariableElement variable, @Nullable TreePath path) {
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    UBQualifier qualifier =
        withoutFactsNaming(expression -> dependentTypesHelper.mightName(expression, variable, path))
            .apply(getUBQualifier(atypeFactory.getQualifierHierarchy(), value));
    return analysis.createSingleAnnotationValue(
        atypeFactory.convertUBQualifierToAnnotation(qualifier), value.getUnderlyingType());
  }

  /**
   * {@code node} is known to be {@code typeOfNode}. If the node is a plus or a minus then the types
   * of the left and right operands can be refined to include offsets. If the node is a
   * multiplication, its operands can also be refined. See {@link
   * #propagateToAdditionOperand(LessThanLengthOf, Node, Node, boolean, TransferInput, CFStore,
   * Predicate, Predicate, Predicate)}, {@link #propagateToSubtractionOperands(LessThanLengthOf,
   * NumericalSubtractionNode, TransferInput, CFStore, Predicate, Predicate, Predicate)}, and {@link
   * #propagateToMultiplicationOperand(LessThanLengthOf, Node, Node, boolean, TransferInput,
   * CFStore, Predicate, Predicate, Predicate)} for details.
   *
   * <p>This method does not use or store certain facts about expressions whose values might have
   * changed since {@code node} was evaluated. It removes from each operand's qualifier from {@code
   * in} each fact that has an expression for which {@code stalePrevious} is true. It stores no
   * qualifier for an operand for which {@code staleOperand} is true, and it removes from each
   * stored qualifier each fact whose offset is an expression for which {@code staleOffset} is true.
   *
   * @param typeOfNode the type of {@code node}
   * @param node a node
   * @param in a TransferInput
   * @param store location to store the refined types
   * @param stalePrevious true of each expression whose facts to remove from the qualifiers in
   *     {@code in}
   * @param staleOffset true of each expression that must not be the offset of a stored fact
   * @param staleOperand true of each operand for which to store no fact
   */
  private void propagateToOperands(
      LessThanLengthOf typeOfNode,
      Node node,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    if (node instanceof NumericalAdditionNode nan) {
      Node right = nan.getRightOperand();
      Node left = nan.getLeftOperand();
      propagateToAdditionOperand(
          typeOfNode, left, right, true, in, store, stalePrevious, staleOffset, staleOperand);
      propagateToAdditionOperand(
          typeOfNode, right, left, false, in, store, stalePrevious, staleOffset, staleOperand);
    } else if (node instanceof NumericalSubtractionNode nsn) {
      propagateToSubtractionOperands(
          typeOfNode, nsn, in, store, stalePrevious, staleOffset, staleOperand);
    } else if (node instanceof NumericalMultiplicationNode nmn) {
      if (atypeFactory.hasLowerBoundTypeByClass(node, Positive.class)) {
        Node right = nmn.getRightOperand();
        Node left = nmn.getLeftOperand();
        propagateToMultiplicationOperand(
            typeOfNode, left, right, true, in, store, stalePrevious, staleOffset, staleOperand);
        propagateToMultiplicationOperand(
            typeOfNode, right, left, false, in, store, stalePrevious, staleOffset, staleOperand);
      }
    }
  }

  /**
   * {@code other} times {@code node} is known to be {@code typeOfMultiplication}.
   *
   * <p>This implies that if {@code other} is positive, then {@code node} is {@code
   * typeOfMultiplication}. If {@code other} is greater than 1, then {@code node} is {@code
   * typeOfMultiplication} plus 1. These are cases 2 and 3, respectively.
   *
   * @param typeOfMultiplication type of {@code other * node}
   * @param node the Node to refine
   * @param other the Node multiplied by {@code node}
   * @param otherIsEvaluatedLater true if {@code other} is evaluated after {@code node}
   * @param in a TransferInput
   * @param store location to store the refined type
   * @param stalePrevious see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void propagateToMultiplicationOperand(
      LessThanLengthOf typeOfMultiplication,
      Node node,
      Node other,
      boolean otherIsEvaluatedLater,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    if (atypeFactory.hasLowerBoundTypeByClass(other, Positive.class)) {
      Long minValue = getMinValue(other, atypeFactory.getValueAnnotatedTypeFactory());
      // Not a LessThanLengthOf if adding 1 overflows every offset; then it is UNKNOWN.
      UBQualifier typeOfNode =
          (minValue != null && minValue > 1)
              ? typeOfMultiplication.plusOffset(1)
              : typeOfMultiplication;
      UBQualifier qual =
          withoutFactsNaming(stalePrevious)
              .apply(qualifierWhenComparisonCompletes(getUBQualifier(node, in), node));
      UBQualifier newQual = qual.combineFacts(typeOfNode);
      insertOperandValue(
          node, other, otherIsEvaluatedLater, newQual, store, staleOffset, staleOperand);
    }
  }

  /**
   * The subtraction node, {@code node}, is known to be {@code typeOfSubtraction}.
   *
   * <p>This means that the left node is less than or equal to the length of the array when the
   * right node is subtracted from the left node. Note that unlike {@link
   * #propagateToAdditionOperand(LessThanLengthOf, Node, Node, boolean, TransferInput, CFStore,
   * Predicate, Predicate, Predicate)} and {@link
   * #propagateToMultiplicationOperand(LessThanLengthOf, Node, Node, boolean, TransferInput,
   * CFStore, Predicate, Predicate, Predicate)}, this method takes the NumericalSubtractionNode
   * instead of the two operand nodes. This implements case 4.
   *
   * @param typeOfSubtraction type of node
   * @param node subtraction node that has typeOfSubtraction
   * @param in a TransferInput
   * @param store location to store the refined type
   * @param stalePrevious see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void propagateToSubtractionOperands(
      LessThanLengthOf typeOfSubtraction,
      NumericalSubtractionNode node,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    // `newInfo` mentions the right operand. If later code might change its value, as in
    // `j - k < (k = a.length)`, then offsetByComparedNode uses only its constant value, if any.
    UBQualifier left =
        withoutFactsNaming(stalePrevious)
            .apply(
                qualifierWhenComparisonCompletes(
                    getUBQualifier(node.getLeftOperand(), in), node.getLeftOperand()));
    UBQualifier newInfo = offsetByComparedNode(typeOfSubtraction, node.getRightOperand(), '-');

    UBQualifier newLeft = left.combineFacts(newInfo);
    insertOperandValue(
        node.getLeftOperand(),
        node.getRightOperand(),
        true,
        newLeft,
        store,
        staleOffset,
        staleOperand);
  }

  /**
   * Refines the type of {@code operand} to {@code typeOfAddition} plus {@code other}. If {@code
   * other} is non-negative, then {@code operand} is also less than the length of the arrays in
   * {@code typeOfAddition}. If {@code other} is positive, then {@code operand} is also less than
   * the length of the arrays in {@code typeOfAddition} plus 1. These are cases 5, 6, and 7.
   *
   * @param typeOfAddition type of {@code operand + other}
   * @param operand the Node to refine
   * @param other the Node added to {@code operand}
   * @param otherIsEvaluatedLater true if {@code other} is evaluated after {@code operand}
   * @param in a TransferInput
   * @param store location to store the refined types
   * @param stalePrevious see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void propagateToAdditionOperand(
      LessThanLengthOf typeOfAddition,
      Node operand,
      Node other,
      boolean otherIsEvaluatedLater,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stalePrevious,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    // The qualifier of `operand` might mention a location that later code changes, as `arr` in
    // `(i = n) + shrink() <= arr.length` if `shrink()` reassigns `arr`.
    UBQualifier operandQual =
        withoutFactsNaming(stalePrevious)
            .apply(qualifierWhenComparisonCompletes(getUBQualifier(operand, in), operand));
    // The offset qualifier mentions `other`. If later code might change the value of `other`, as
    // in `j + k < (k = a.length)`, then offsetByComparedNode uses only its constant value, if any.
    // The lower bound of `other` below is a fact about the value that was added, so it holds
    // regardless.
    UBQualifier newQual =
        operandQual.combineFacts(offsetByComparedNode(typeOfAddition, other, '+'));

    // If the node is NonNegative, add an LTEL to the qual. If Positive, add an LTL.
    if (atypeFactory.hasLowerBoundTypeByClass(other, Positive.class)) {
      newQual = newQual.combineFacts(typeOfAddition.plusOffset(1));
    } else if (atypeFactory.hasLowerBoundTypeByClass(other, NonNegative.class)) {
      newQual = newQual.combineFacts(typeOfAddition);
    }
    insertOperandValue(
        operand, other, otherIsEvaluatedLater, newQual, store, staleOffset, staleOperand);
  }

  /**
   * Returns {@code qualifier} plus or minus the value of {@code offsetNode}, for a qualifier that
   * will be inserted into the store after the comparison that contains {@code offsetNode}
   * completes.
   *
   * <p>A symbolic offset such as {@code z} denotes the value of {@code z} at the point where the
   * store is used, but the fact being recorded is about the value that {@code offsetNode} had when
   * it was evaluated. If that value might change before the comparison completes, as {@code z} does
   * in {@code (x = y) + z < (z = a.length)}, or if it is not deterministic, as {@code choose()} is
   * in {@code (x = y) + choose() < a.length} for a nondeterministic method {@code choose}, then
   * this method uses only the compile-time constant value of {@code offsetNode}, if there is one,
   * and otherwise returns UNKNOWN.
   *
   * <p>If {@link #arrayDimensionAssignment} is non-null, then the qualifier will be inserted after
   * that assignment completes instead (see {@link #nodesWithValueWhenRefined}).
   *
   * @param qualifier the qualifier to offset
   * @param offsetNode a node in an operand of a comparison, whose value is the offset
   * @param op '+' to add the value of {@code offsetNode}, or '-' to subtract it
   * @return {@code qualifier} plus or minus the value of {@code offsetNode}
   */
  private UBQualifier offsetByComparedNode(UBQualifier qualifier, Node offsetNode, char op) {
    if (nodesWithValueWhenRefined(offsetNode).contains(offsetNode)
        && JavaExpression.fromNode(offsetNode).isDeterministic(atypeFactory)) {
      return op == '+'
          ? qualifier.plusOffset(offsetNode, atypeFactory)
          : qualifier.minusOffset(offsetNode, atypeFactory);
    }
    Tree offsetTree = offsetNode.getTree();
    if (offsetTree == null || !TreeUtils.isExpressionTree(offsetTree)) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    Long value =
        ValueCheckerUtils.getExactValue(offsetTree, atypeFactory.getValueAnnotatedTypeFactory());
    if (value == null || value <= Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    return op == '+'
        ? qualifier.plusOffset(value.intValue())
        : qualifier.minusOffset(value.intValue());
  }

  /**
   * Inserts {@code qualifier}, without its facts whose offset satisfies {@code staleOffset}, into
   * {@code store} as the value of each expression that has the value of {@code operand} (see {@link
   * #nodesWithValueWhenRefined}), such as {@code x} and {@code y} if {@code operand} is {@code x =
   * y}. Omits an expression that satisfies {@code staleOperand}, one that names a variable that
   * evaluating {@code operand} itself might reassign (see {@link #insertUnlessStale}), and one that
   * names a variable that evaluating {@code other} after {@code operand} might reassign. For
   * example, in {@code n + (n = 1)}, a bound that is derived from the sum describes the old value
   * of {@code n}, so the bound must not be stored for {@code n}. But in {@code (n = size) + n}, the
   * right operand {@code n} is read after the assignment, so a bound that is derived from the sum
   * describes the current value of {@code n}. Also removes each fact whose offset names a variable
   * that {@code operand} or {@code other} assigns: the offset might have been read before the
   * assignment.
   *
   * @param operand an operand of a binary operation
   * @param other the other operand of the binary operation
   * @param otherIsEvaluatedLater true if {@code other} is evaluated after {@code operand}
   * @param qualifier the refined qualifier of {@code operand}
   * @param store location to store the refined type
   * @param staleOffset see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   * @param staleOperand see {@link #propagateToOperands(LessThanLengthOf, Node, TransferInput,
   *     CFStore, Predicate, Predicate, Predicate)}
   */
  private void insertOperandValue(
      Node operand,
      Node other,
      boolean otherIsEvaluatedLater,
      UBQualifier qualifier,
      CFStore store,
      Predicate<String> staleOffset,
      Predicate<JavaExpression> staleOperand) {
    if (qualifier instanceof LessThanLengthOf ltlQualifier) {
      // An offset that names a variable that `operand` or `other` assigns might have been read
      // before the assignment, as `box.n` is in `box.n + (box = other).width`, where the offset
      // `box.n` of the right operand is read before `box` is reassigned.
      Predicate<String> namesAssignedInOperands = mightNameVariableAssignedIn(operand, other);
      qualifier = ltlQualifier.removeOffsets(staleOffset.or(namesAssignedInOperands));
    }
    Predicate<JavaExpression> stale = staleOperand;
    if (otherIsEvaluatedLater) {
      Predicate<String> namesAssignedInOther = mightNameVariableAssignedIn(other);
      stale = stale.or(expression -> namesAssignedInOther.test(expression.toString()));
    }
    insertUnlessStale(store, operand, qualifier, stale);
  }

  /**
   * Inserts {@code qualifier} into {@code store}, as {@link #insertRefinedQualifierForComparedNode}
   * does, for each expression that has the value of {@code node}, except for an expression that
   * satisfies {@code stale} or that names a variable that evaluating {@code node} itself might
   * reassign. If {@code node} is an assignment such as {@code x = y}, then its target {@code x} has
   * the assigned value afterward, so the target is omitted only if {@code node} might reassign a
   * variable that selects which variable the target denotes (see {@link
   * IndexUtil#selectorMightName}), or if the target satisfies {@code stale}.
   *
   * @param store a store, which this method side-effects
   * @param node a node in an operand of a comparison or in an array dimension
   * @param qualifier the refined qualifier of each expression that has the value of {@code node}
   * @param stale true of each expression for which to store no fact
   */
  private void insertUnlessStale(
      CFStore store, Node node, UBQualifier qualifier, Predicate<JavaExpression> stale) {
    // `node` itself might reassign a variable that it names after reading the variable, as
    // `sizes[box.n + (box = other).width]` reads `box.n` before it reassigns `box`.  Its Java
    // expression `sizes[box.n + Box.width]` omits the qualifier `(box = other)` of the static
    // field `Box.width`, and afterward it would name a different element.
    Predicate<String> namesAssignedInNode = mightNameVariableAssignedIn(node);
    for (Node internal : nodesWithValueWhenRefined(node)) {
      JavaExpression expr = JavaExpression.fromNode(internal);
      boolean changedByNode =
          internal.isLValue()
              ? IndexUtil.selectorMightName(expr, namesAssignedInNode)
              : namesAssignedInNode.test(expr.toString());
      if (!changedByNode && !stale.test(expr)) {
        insertRefinedQualifier(store, expr, qualifier);
      }
    }
  }

  /**
   * Case 8: if x &lt; y, and y has a type that is related to the length of an array, then x has the
   * same type, with an offset that is one less.
   *
   * <p>Each annotation omits the bounds that might not hold when the comparison completes (see
   * {@link #qualifierWhenComparisonCompletes(UBQualifier, Node)}).
   *
   * <p>For a floating-point comparison (see {@link #isFloatingPointComparison}), refines only
   * {@code smaller} itself, not the operands of an arithmetic operation in {@code smaller} or
   * {@code larger}. Rounding is monotonic, so a strict comparison implies the same comparison of
   * the unrounded operands. But floating-point arithmetic rounds an integral operand before
   * operating on it. If {@code f} is a {@code float}, {@code i} is 16777217, {@code z} is -1, and
   * {@code a.length} is 16777216, then {@code (f = i) + z < a.length} is true, because {@code f} is
   * 16777216.0f, but {@code i + z} is not less than {@code a.length}.
   *
   * <p>For a floating-point comparison, {@code larger >= smaller + 1} holds only if the values of
   * both {@code larger} and {@code smaller} are integral. So the offset of a floating-point
   * expression that has the value of {@code smaller} is not one less than that of {@code larger},
   * nor is the offset of any expression if the value of {@code larger} is floating-point. If {@code
   * limit} is a {@code double} whose value is 9.5 and whose type is {@code @LTLengthOf("a")},
   * {@code j} is 9, and {@code a.length} is 10, then {@code limit > j} is true, but {@code j + 1}
   * is not less than {@code a.length}. Rounding does not affect this refinement of an integral
   * expression that has the value of {@code smaller}: the comparison converts that expression and
   * an integral {@code larger} to its type in the same monotonic way, so {@code larger > smaller}
   * holds for their unrounded values too, and a floating-point {@code larger} is not rounded. For
   * the same reason, if {@code smaller} is the result of converting an integral value to the type
   * of the comparison, as {@code f = i} is for a {@code float} {@code f}, or as the comparison
   * itself converts {@code i} in {@code limit > i} for a {@code float} {@code limit}, then this
   * method refines that integral value, such as {@code i} (see {@link
   * #integralValueRoundedToComparisonType}).
   *
   * <p>The expressions that have the value of {@code smaller} include the sides of an assignment
   * that the comparison converts exactly, as {@code f} and {@code x} in {@code limit > (f = x)} for
   * a {@code double} {@code limit} and {@code float}s {@code f} and {@code x} (see {@link
   * #nodesWithValueOf}).
   *
   * <p>A fact about {@code larger} that names a variable that {@code smaller} assigns is not used:
   * it might describe the old value of the variable, as the offset {@code z} of {@code limit} does
   * in {@code limit > (j = (z = r))}. Likewise, a fact about {@code smaller} that names a variable
   * that {@code larger} assigns is not used, as in {@code i < (z = r)} for the offset {@code z} of
   * {@code i}.
   *
   * <p>For a floating-point comparison whose {@code larger} operand has a bound that might describe
   * a value from before rounding to a {@code float} (see {@link #boundMightPrecedeRounding}), such
   * as the {@code double} {@code d = (f = n)}, refines nothing. The Upper Bound Checker gives a
   * {@code float} that is converted from an integral value the type of that value, but rounding
   * might make the {@code float} greater than the integral value. If {@code n} is 67108870 and has
   * type {@code @LTLengthOf("a")}, {@code a.length} is 67108871, and {@code i} is 67108871, then
   * {@code (f = n) > (d = i)} is true for a {@code float} {@code f} and a {@code double} {@code d},
   * because {@code f} is 67108872.0f, but {@code i} is not less than {@code a.length}. Converting
   * an integral value to a {@code double} does not have this problem: rounding is monotonic, and a
   * {@code double} represents every {@code int} exactly, so the converted value satisfies every
   * bound that the integral value does.
   */
  @Override
  protected void refineGT(
      Node larger,
      AnnotationMirror largerAnno,
      Node smaller,
      AnnotationMirror smallerAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    // larger > smaller
    // `largerAnno` describes the value of `larger` when it was evaluated.  Evaluating `smaller`
    // might change an expression that it mentions, as in `arr.length > (i = clear())` where
    // `clear()` reassigns `arr`; qualifierWhenComparisonCompletes omits such bounds.  A change to
    // `larger` itself does not matter, as in `limit > i + (limit = 0)`:  only `smaller` is refined.
    // qualifierWithoutStaleFacts omits a fact about `larger` that names a variable that is assigned
    // after the fact was computed, as the offset `z` of `limit` is in `limit > (j = (z = r))`.
    UBQualifier largerQual =
        qualifierWhenComparisonCompletes(
            qualifierWithoutStaleFacts(larger, largerAnno, smaller), larger);
    // larger + 1 >= smaller, if both are integral
    UBQualifier largerQualPlus1 = largerQual.plusOffset(1);
    // `smaller` might be the left operand, as in `(i = n) < shrinkAndGetLength()`, so its own
    // qualifier might not hold when the comparison completes either.  Likewise, a fact about
    // `smaller` that names a variable that `larger` assigns might describe the old value of the
    // variable, as the offset `z` of `i` does in `i < (z = r)`.  The store has already removed such
    // a fact from the value of `i`; do not restore it.
    UBQualifier rightQualifier =
        qualifierWhenComparisonCompletes(
            qualifierWithoutStaleFacts(smaller, smallerAnno, larger), smaller);

    if (isFloatingPointComparison(larger, smaller)) {
      if (boundMightPrecedeRounding(larger)) {
        return;
      }
      if (comparesOldValue(smaller, larger)) {
        return;
      }
      // Use the types of the expressions, not of the nodes:  JavaExpression.fromNode ignores a
      // widening conversion, such as the one that converts an integral operand to the type of the
      // comparison.
      TypeMirror largerType = JavaExpression.fromNode(larger).getType();
      // A bound such as @LTLengthOf("a") holds for every value that is less than a value that
      // satisfies it, but a literal or polymorphic qualifier does not: a literal qualifier denotes
      // an exact value.  As in the integral case, where `largerQualPlus1` is UNKNOWN for such a
      // qualifier, use only a LessThanLengthOf qualifier.
      UBQualifier largerBound =
          largerQual.isLessThanLengthQualifier() ? largerQual : UpperBoundUnknownQualifier.UNKNOWN;
      UBQualifier integralBound =
          TypesUtils.isFloatingPoint(largerType) ? largerBound : largerQualPlus1;
      // In a `double` comparison, an expression whose value was rounded to a `float` to compute
      // the value of `smaller`, such as `i` in `limit > (f = i)`, does not have the compared value,
      // but `larger` was not rounded to a `float`.  If `limit` is 16777216.5, then `limit > (f =
      // i)` is true for `i` equal to 16777217, because `f` is 16777216.0f.  nodesWithValueOf omits
      // such an expression, because it omits the operand of a conversion that might change the
      // value.  Each expression that it returns has the compared value, or a value that the
      // comparison converts to the compared value monotonically:  `f` in that example, `d` in
      // `a.length > (d = (f = n))`, and the `int` `copy` in `limit > (copy = (int) f)`.  Java
      // converts a `double` to a `float` implicitly only in a compound assignment such as `f +=
      // d`, and nodesWithValueOf omits its right-hand side `f + d`, which reads `f`.
      for (Node internal : nodesWithValueOf(smaller)) {
        JavaExpression expr = JavaExpression.fromNode(internal);
        UBQualifier bound =
            TypesUtils.isFloatingPoint(expr.getType()) ? largerBound : integralBound;
        insertRefinedQualifier(store, expr, rightQualifier.combineFacts(bound));
      }
      // nodesWithValueOf omits an integral value that a conversion rounds, such as `i` in
      // `(f = i) < a.length` or in `limit > i` for a `float` `limit`.  If the conversion rounds it
      // to the type of the comparison, then the integral value is less than `larger`.  If `larger`
      // is integral, then the comparison rounds `larger` in the same monotonic way.  If `larger`
      // is floating-point, then its value is exactly representable in the type of the comparison,
      // so rounding does not change it, and rounding an integral value that is at least `larger`
      // gives a value that is at least `larger`.  (Its bound holds for its value, because
      // `boundMightPrecedeRounding(larger)` is false.)  Then `integralBound` is the bound of
      // `larger` itself, because `larger` might be fractional.  The value of `smaller` is the
      // rounded value, so `rightQualifier` might not describe the integral value; use the integral
      // value's own qualifier instead.
      Node rounded = integralValueRoundedToComparisonType(smaller, larger.getType().getKind());
      if (rounded != null && integralBound.isLessThanLengthQualifier()) {
        UBQualifier roundedQualifier =
            withoutFactsNaming(mightNameVariableAssignedIn(larger))
                .apply(
                    qualifierWhenComparisonCompletes(
                        getUBQualifierWhenEvaluated(rounded, in), rounded));
        for (Node internal : nodesWithValueOf(rounded)) {
          insertRefinedQualifier(
              store,
              JavaExpression.fromNode(internal),
              roundedQualifier.combineFacts(integralBound));
        }
      }
      return;
    }

    // See refineGTE.
    Predicate<String> assignedInLarger = mightNameVariableAssignedIn(larger);
    Predicate<String> assignedInOperands = mightNameVariableAssignedIn(larger, smaller);
    if (largerQualPlus1.isLessThanLengthQualifier()) {
      propagateToOperands(
          (LessThanLengthOf) largerQualPlus1,
          smaller,
          in,
          store,
          assignedInOperands,
          assignedInLarger,
          expression -> assignedInLarger.test(expression.toString()));
    }

    refineSubtrahendWithOffset(larger, smaller, true, in, store, assignedInOperands);

    if (!comparesOldValue(smaller, larger)) {
      UBQualifier refinedRight = rightQualifier.combineFacts(largerQualPlus1);
      insertRefinedQualifierForComparedNode(store, smaller, refinedRight);
    }
  }

  /**
   * Returns true if a comparison of {@code operand} and {@code other} might be about the old value
   * of a variable that {@code operand} names, because the comparison reassigns the variable after
   * {@code operand} reads it (see {@link #mightBeReassignedAfterRead(JavaExpression, Node, Node)}).
   * Returns false if {@code operand} is an assignment, possibly converted (see {@link
   * #isPossiblyConvertedAssignment}), because {@link #nodesWithValueOf} omits each side of the
   * assignment that does not have the compared value when the comparison completes.
   *
   * @param operand an operand of a comparison
   * @param other the other operand of the comparison
   * @return true if the comparison might be about the old value of a variable that {@code operand}
   *     names
   */
  private boolean comparesOldValue(Node operand, Node other) {
    return !isPossiblyConvertedAssignment(operand)
        && mightBeReassignedAfterRead(JavaExpression.fromNode(operand), operand, other);
  }

  /**
   * Returns the integral value that a conversion in {@code operand} rounds to the floating-point
   * type {@code comparisonKind}, or null if there is none. Looks through assignments and
   * value-preserving casts (see {@link #isValuePreservingCast}). For example, returns {@code i} for
   * {@code f = i} if {@code f} is a {@code float}, {@code i} is an {@code int}, and {@code
   * comparisonKind} is {@link TypeKind#FLOAT}. Returns null for {@code d = (f = i)} if {@code d} is
   * a {@code double} and {@code comparisonKind} is {@link TypeKind#DOUBLE}: the conversion to
   * {@code float} rounds {@code i} to a type other than {@code comparisonKind}.
   *
   * @param operand an operand of a floating-point comparison
   * @param comparisonKind the kind of the type to which the comparison converts its operands
   * @return the integral operand of a conversion to {@code comparisonKind} whose result {@code
   *     operand} has, or null if there is none
   */
  private static @Nullable Node integralValueRoundedToComparisonType(
      Node operand, TypeKind comparisonKind) {
    Node node = operand;
    while (true) {
      if (node instanceof AssignmentNode assignment) {
        node = assignment.getExpression();
      } else if (node instanceof TypeCastNode cast && isValuePreservingCast(cast)) {
        node = cast.getOperand();
      } else if (node instanceof WideningConversionNode widening
          && widening.getType().getKind() == comparisonKind
          && TypesUtils.isFloatingPoint(widening.getType())
          && TypesUtils.isIntegralPrimitive(widening.getOperand().getType())) {
        return widening.getOperand();
      } else {
        return null;
      }
    }
  }

  /**
   * Returns true if the bound of {@code operand}, an operand of a numerical comparison, might
   * describe a value from before a conversion rounded it to a {@code float}: that is, if {@code
   * operand} might have been rounded to a {@code float} (see {@link #mightBeRoundedToFloat}),
   * unless, apart from the conversion that the comparison itself performs, it is a read of a {@code
   * float} location or another {@code float} whose type the Upper Bound Checker does not take from
   * an unrounded value (see {@link #isUnroundedFloat}). The bound of such a {@code float} holds for
   * its value, because an assignment to a {@code float} location discards a bound that rounding
   * might invalidate (see {@link #processCommonAssignment}). For example, this method returns false
   * for a {@code float} parameter {@code limit} whose declared type is {@code @LTLengthOf("a")},
   * but returns true for {@code (double) (f = n)}.
   *
   * <p>Also returns true if {@code operand} is a conditional expression whose type is not {@code
   * float}, possibly converted or cast, an arm of which might have been rounded to a {@code float}
   * (see {@link #boundOfValueMightPrecedeRounding}), as for the {@code double} conditional
   * expression {@code b ? (c ? n : f) : d} for an {@code int} {@code n}.
   *
   * @param operand an operand of a numerical comparison
   * @return true if the bound of {@code operand} might describe a value from before rounding
   */
  private boolean boundMightPrecedeRounding(Node operand) {
    Node node = operand;
    while (node instanceof WideningConversionNode widening) {
      node = widening.getOperand();
    }
    if (!mightBeRoundedToFloat(operand)) {
      return boundOfValueMightPrecedeRounding(node);
    }
    return !isUnroundedFloat(node);
  }

  /**
   * Returns the upper bound qualifier of {@code operand}, an operand of a comparison, without each
   * fact that might describe the old value of a variable that the comparison reassigns.
   *
   * <p>If any fact of an operand might be stale, then {@link IndexRefinementInfo} gives the top
   * annotation for the operand. In that case, this method recovers the facts that name no variable
   * that the comparison reassigns. For example, in {@code limit > i + positiveOf(a = shorter)},
   * where {@code limit} is {@code @LTLengthOf({"a", "b"})}, the result is {@code @LTLengthOf("b")}.
   *
   * @param operand an operand of a comparison
   * @param anno the annotation that {@link IndexRefinementInfo} gives for {@code operand}
   * @param other the other operand of the comparison
   * @return the upper bound qualifier of {@code operand}, without stale facts
   */
  private UBQualifier qualifierWithoutStaleFacts(Node operand, AnnotationMirror anno, Node other) {
    UpperBoundChecker ubChecker = (UpperBoundChecker) atypeFactory.getChecker();
    UBQualifier qualifier = UBQualifier.createUBQualifier(anno, ubChecker);
    if (!qualifier.isUnknown()) {
      return qualifier;
    }
    AnnotationMirror recovered = annotationWithoutFactsAssignedIn(operand, operand, other);
    return recovered == null ? qualifier : UBQualifier.createUBQualifier(recovered, ubChecker);
  }

  /**
   * Case 9: if x &le; y, and y has a type that is related to the length of an array, then x has the
   * same type.
   *
   * <p>Each annotation omits the bounds that might not hold when the comparison completes (see
   * {@link #qualifierWhenComparisonCompletes(UBQualifier, Node)}).
   *
   * <p>For a comparison that might hold only because it rounds an operand (see {@link
   * #comparisonMightRound}), refines only the expressions that have the compared value (see {@link
   * #refineGTEOfDoubles}). If {@code f} is a {@code float}, {@code i} is 16777217, and {@code
   * a.length} is 16777216, then {@code (f = i) <= a.length} is true, because both operands round to
   * 16777216.0f, but {@code i} is greater than {@code a.length}.
   *
   * <p>For any other floating-point comparison (see {@link #isFloatingPointComparison}), such as
   * {@code d <= limit} where {@code d} and {@code limit} are {@code double}s, refines only {@code
   * right} itself, not the operands of an arithmetic operation in {@code left} or {@code right}:
   * floating-point arithmetic rounds its result, and the facts that relate the operands of such an
   * operation, such as that a positive operand is at least 1, hold only for integral values.
   */
  @Override
  protected void refineGTE(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    if (comparisonMightRound(left, right)) {
      refineGTEOfDoubles(left, leftAnno, right, store);
      return;
    }
    // As in refineGT, qualifierWhenComparisonCompletes omits the bounds of `left` that evaluating
    // `right` might invalidate, as in `arr.length >= (i = clear())` where `clear()` reassigns
    // `arr`, and qualifierWithoutStaleFacts omits a fact about `left` that names a variable that is
    // assigned after the fact was computed.
    UBQualifier leftQualifier =
        qualifierWhenComparisonCompletes(qualifierWithoutStaleFacts(left, leftAnno, right), left);
    // `right` might be the left operand of the comparison, so its own qualifier might not hold when
    // the comparison completes either.
    UBQualifier rightQualifier =
        qualifierWhenComparisonCompletes(qualifierWithoutStaleFacts(right, rightAnno, left), right);
    // A literal qualifier denotes an exact value, but left is only an upper bound on right, so a
    // literal left qualifier yields no refinement of right.  Neither does a polymorphic qualifier,
    // which a caller might instantiate with a literal qualifier:  in a method with a
    // @PolyUpperBound parameter `p`, `p >= i` holds for `p` equal to 1 and `i` equal to 0.
    UBQualifier refinedRight =
        leftQualifier.isLiteral() || leftQualifier.isPoly()
            ? rightQualifier
            : rightQualifier.combineFacts(leftQualifier);

    if (isFloatingPointComparison(left, right)) {
      // As in `refineGT`, a bound of a value that might have been rounded to a `float` might not
      // hold for that value.
      if (!boundMightPrecedeRounding(left) && !comparesOldValue(right, left)) {
        insertRefinedQualifierForComparedNode(store, right, refinedRight);
      }
      return;
    }

    // An operand might reassign a variable after the other operand, or a part of an operand, read
    // it.  For example, in `i + j < (j = n)`, the left operand reads the old `j`.  Then a fact that
    // is derived from the comparison describes the old value of the variable, so do not store a
    // fact about an expression that names such a variable, and do not store a fact whose offset
    // names such a variable.  Except when refining `right` itself (see comparesOldValue and
    // nodesWithValueOf), the order of the operands is not taken into account, which is
    // conservative.  The qualifiers of the operands themselves contain no stale facts; see
    // qualifierWithoutStaleFacts.
    Predicate<String> assignedInLeft = mightNameVariableAssignedIn(left);
    Predicate<String> assignedInOperands = mightNameVariableAssignedIn(left, right);
    if (leftQualifier.isLessThanLengthQualifier()) {
      propagateToOperands(
          (LessThanLengthOf) leftQualifier,
          right,
          in,
          store,
          assignedInOperands,
          assignedInLeft,
          expression -> assignedInLeft.test(expression.toString()));
    }

    refineSubtrahendWithOffset(left, right, false, in, store, assignedInOperands);

    if (!comparesOldValue(right, left)) {
      insertRefinedQualifierForComparedNode(store, right, refinedRight);
    }
  }

  /**
   * Implements {@link #refineGTE} for a floating-point comparison: if {@code left >= right} in a
   * {@code double} comparison, then each expression that has the value of {@code right} (see {@link
   * #nodesWithValueOf}) has the bound of {@code left}. For example, if {@code limit} is a {@code
   * double} whose type is {@code @LTEqLengthOf("a")}, then {@code limit >= d} implies that {@code
   * d} is too. A {@code double} comparison converts an integral operand monotonically, and it
   * converts every value of a bound exactly, because the length of a sequence is an {@code int}. So
   * the converted value of {@code left} satisfies the bound of {@code left}, and so does every
   * value that is at most it. The expressions that have the value of {@code right} include an
   * integral value that is converted to {@code double} exactly, such as {@code i} in {@code limit
   * >= (d = i)}, but not one that the conversion might round, such as a {@code long}.
   *
   * <p>Does nothing for a {@code float} comparison, if the bound of {@code left} might describe a
   * value from before rounding to a {@code float} (see {@link #boundMightPrecedeRounding}), because
   * rounding to {@code float} might make a value greater than its bound, or if the value of {@code
   * left} is the result of a conversion that might round it (see {@link #convertsValue}), such as
   * the conversion of a {@code long} to {@code double}, because the rounded value might not satisfy
   * the bound of the unrounded value. Refines neither the operands of an arithmetic operation in
   * {@code right}, because floating-point arithmetic rounds, nor {@code right} with a literal or
   * polymorphic qualifier of {@code left}, because such a qualifier denotes an exact value.
   *
   * @param left the greater or equal operand of a floating-point comparison
   * @param leftAnno the upper bound annotation of {@code left}
   * @param right the lesser or equal operand of the comparison
   * @param store the store to refine
   */
  private void refineGTEOfDoubles(Node left, AnnotationMirror leftAnno, Node right, CFStore store) {
    if (!isDoubleComparison(left, right)
        || boundMightPrecedeRounding(left)
        || convertsValue(left)
        || comparesOldValue(right, left)) {
      return;
    }
    // As in refineGTE, omit a fact about `left` that names a variable that is assigned after the
    // fact was computed.
    UBQualifier leftQualifier =
        qualifierWhenComparisonCompletes(qualifierWithoutStaleFacts(left, leftAnno, right), left);
    if (!leftQualifier.isLessThanLengthQualifier()) {
      return;
    }
    for (Node internal : nodesWithValueOf(right)) {
      insertRefinedQualifier(store, JavaExpression.fromNode(internal), leftQualifier);
    }
  }

  /**
   * Refines the subtrahend in a subtraction which is greater than or equal to a certain offset. The
   * type of the subtrahend is refined to the type of the minuend with the offset added. This is
   * case 10.
   *
   * <p>This is based on the fact that if {@code (minuend - subtrahend) >= offset}, and {@code
   * minuend + o < l}, then {@code subtrahend + o + offset < l}.
   *
   * <p>If {@code gtNode} is not a {@link NumericalSubtractionNode}, the method does nothing. If the
   * value of the minuend might change before the comparison completes, the method uses the bound of
   * the value that was subtracted from (see {@link #getUBQualifierWhenEvaluated}).
   *
   * @param gtNode the node that is greater than or equal to the offset
   * @param offsetNode a node part of the offset
   * @param offsetAddOne if true, add one to the offset
   * @param in input of the transfer function
   * @param store location to store the refined types
   * @param stale true of each expression that might name a variable that the comparison of {@code
   *     gtNode} and {@code offsetNode} reassigns. No fact is stored for such an expression, unless
   *     the subtrahend is an assignment, whose sides are refined if they have the compared value
   *     when the comparison completes (see {@link #insertUnlessStale}). No fact whose offset is
   *     such an expression is derived (see also {@link #offsetByComparedNode}), and the facts in
   *     the qualifiers of the minuend and the subtrahend that name such an expression are not used.
   */
  private void refineSubtrahendWithOffset(
      Node gtNode,
      Node offsetNode,
      boolean offsetAddOne,
      TransferInput<CFValue, CFStore> in,
      CFStore store,
      Predicate<String> stale) {
    // The new qualifier mentions `offsetNode`. If later code might change the value of
    // `offsetNode`, then offsetByComparedNode uses only its constant value, if any.
    if (gtNode instanceof NumericalSubtractionNode subtractionNode) {

      Node minuend = subtractionNode.getLeftOperand();
      Node subtrahend = subtractionNode.getRightOperand();
      if (!isPossiblyConvertedAssignment(subtrahend)
          && stale.test(JavaExpression.fromNode(subtrahend).toString())) {
        return;
      }
      // The subtrahend or the rest of the comparison might change the minuend, as `i = limit` does
      // in `i - (x = (i = limit) + y) > 0`, and as `x = t` does in `x - y >= limits(x = t).ZERO`
      // where `ZERO` is a static field.  Then `in`, which describes the state after they are
      // evaluated, holds the qualifier of the new value.  So use the qualifier of the value that
      // the subtraction used.
      UBQualifier minuendQual =
          withoutFactsNaming(stale)
              .apply(
                  qualifierWhenComparisonCompletes(
                      getUBQualifierWhenEvaluated(minuend, in), minuend));
      UBQualifier subtrahendQual =
          withoutFactsNaming(stale)
              .apply(qualifierWhenComparisonCompletes(getUBQualifier(subtrahend, in), subtrahend));

      // If `offsetNode` might name a variable that the comparison reassigns, then an offset that
      // mentions it describes the old value of the variable, so omit such an offset.
      UBQualifier offsetMinuendQual =
          withoutFactsNaming(stale).apply(offsetByComparedNode(minuendQual, offsetNode, '+'));
      UBQualifier newQual =
          subtrahendQual.combineFacts(offsetMinuendQual.plusOffset(offsetAddOne ? 1 : 0));
      Predicate<String> namesAssignedInOffset = mightNameVariableAssignedIn(offsetNode);
      insertUnlessStale(
          store,
          assignmentThroughExactWidening(subtrahend),
          newQual,
          expression -> namesAssignedInOffset.test(expression.toString()));
    }
  }

  /**
   * Returns the given qualifier of the given node, without each (sequence, offset) pair that might
   * not hold when the comparison that contains the node completes, because the sequence or offset
   * contains an expression whose value might change after the node is evaluated (see {@link
   * #mayChangeBeforeComparisonCompletes}). Call this method on a qualifier of a node before using
   * it to refine any node, including the node itself: in {@code (i = (a = b).length - 1) < (a =
   * c).length + 100}, the type {@code @LTLengthOf("a")} of the left operand is about {@code b}, and
   * it does not hold for {@code i} after {@code a} is reassigned. A pair whose expressions do not
   * change is kept: in {@code limit == (i = keep(k, a = new int[0]))}, if the type of {@code limit}
   * is {@code @LTLengthOf({"a", "b"})}, then the result is {@code @LTLengthOf("b")}.
   *
   * @param qualifier a qualifier of {@code node}
   * @param node a node in an operand of a comparison
   * @return {@code qualifier}, without the pairs that might not hold when the comparison completes,
   *     or UNKNOWN if no pair remains
   */
  private UBQualifier qualifierWhenComparisonCompletes(UBQualifier qualifier, Node node) {
    if (!(qualifier instanceof LessThanLengthOf)) {
      return qualifier;
    }
    if (switchCasesMayWrite(firstEvaluatedOperand(node))) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    // The qualifier of an arithmetic operation is computed from the qualifiers of its operands,
    // which describe the values that the operands' expressions had when the operands were
    // evaluated.  So consider the writes after the first operand is evaluated, as in `a.length -
    // reset()` where `reset()` reassigns `a`.
    return withoutPairsThatMayChange(
        qualifier, node, mayChangeBeforeComparisonCompletes(firstEvaluatedOperand(node)));
  }

  /**
   * Returns the given qualifier of the given node, without each (sequence, offset) pair that might
   * not hold when the given assignment completes, because the sequence or offset contains an
   * expression whose value might change after the node is evaluated (see {@link
   * #mayChangeBeforeAssignmentCompletes}). This is like {@link
   * #qualifierWhenComparisonCompletes(UBQualifier, Node)}, but for a node in the right-hand side of
   * an assignment. For example, in {@code d = keep(n, a = new int[0])} for a method {@code keep}
   * whose return type is polymorphic, the type of the call is the type of {@code n}, which is about
   * the array that {@code a} referred to before the call, so it does not hold for the new array.
   *
   * @param qualifier a qualifier of {@code node}
   * @param node a node in the right-hand side of {@code assignment}
   * @param assignment an assignment
   * @return {@code qualifier}, without the pairs that might not hold when {@code assignment}
   *     completes, or UNKNOWN if no pair remains
   */
  private UBQualifier qualifierWhenAssignmentCompletes(
      UBQualifier qualifier, Node node, AssignmentNode assignment) {
    if (!(qualifier instanceof LessThanLengthOf)) {
      return qualifier;
    }
    return withoutPairsThatMayChange(
        qualifier,
        node,
        mayChangeBeforeAssignmentCompletes(firstEvaluatedOperand(node), assignment));
  }

  /**
   * Returns the given qualifier of the given node, without each (sequence, offset) pair whose
   * sequence or offset contains an expression that satisfies {@code mayChange}.
   *
   * @param qualifier a qualifier of {@code node}
   * @param node the node whose qualifier is {@code qualifier}; used to parse the expressions in it
   * @param mayChangeOrNull a test for expressions whose values might change, or null if none might
   * @return {@code qualifier}, without the pairs that might not hold, or UNKNOWN if no pair remains
   */
  private UBQualifier withoutPairsThatMayChange(
      UBQualifier qualifier, Node node, @Nullable Predicate<JavaExpression> mayChangeOrNull) {
    if (!(qualifier instanceof LessThanLengthOf ltl)) {
      return qualifier;
    }
    Predicate<JavaExpression> mayChange = mayChangeOrNull;
    if (mayChange == null) {
      return qualifier;
    }
    TreePath path = sourcePath(node);
    if (path == null) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    return ltl.removeDependentsOf(s -> {
      JavaExpression je;
      try {
        je = UpperBoundVisitor.parseJavaExpressionString(s, atypeFactory, path);
      } catch (NullPointerException npe) {
        // As in visitNumericalSubtraction, parsing can throw this exception for a few JDK classes.
        je = null;
      }
      // Conservatively assume that an expression that cannot be parsed might change.
      return je == null || mayChange.test(je);
    });
  }

  /**
   * Returns a node that is evaluated, when {@code node} is evaluated, no later than any node whose
   * qualifier the qualifier of {@code node} is computed from. Looks through assignments, casts,
   * conversions, and unary operations to their operands, through binary operations to their left
   * operands, and through conditional expressions to their conditions. For example, returns {@code
   * a.length} for {@code (i = a.length - reset())}, and returns {@code flag} for {@code (flag ? x :
   * y)}. A conditional expression's condition does not contribute to the conditional expression's
   * qualifier, but the condition is evaluated before either branch, so the writes after the
   * condition include the writes after each branch. Does not look through a comparison, such as
   * {@code p == q} in {@code (p == q ? x : y)}: the writes that matter after an operand of a
   * comparison end when that comparison completes, so they would omit the writes after the
   * conditional expression.
   *
   * <p>Also looks through a call to a method whose return type has a polymorphic qualifier to the
   * call's receiver, or to its first argument if the receiver is implicit (as for {@code this} or
   * for a class name that is not written). The qualifier of such a call is computed from the
   * qualifiers of the receiver and arguments, and a later argument, or the call itself, might
   * change an expression that such a qualifier contains. For example, returns {@code a.length} for
   * {@code id(a.length, reset())}, where {@code id} returns its first argument and {@code reset()}
   * reassigns {@code a}.
   *
   * <p>Likewise looks through a call to a method whose return type has a dependent qualifier, such
   * as {@code @LTEqLengthOf("#1")}. Viewpoint adaptation replaces {@code #1} by the argument
   * expression, such as {@code a}, but a later argument might reassign {@code a}, as in {@code
   * len(a, (a = new int[0]).length)}, so the adapted qualifier might not hold for the value of
   * {@code a} when the call completes. Likewise, the call itself might reassign a field that is an
   * argument, as in {@code len(this.arr)}. The exception is a call whose receiver and arguments are
   * all local variables, formal parameters, {@code this}, {@code super}, class names, or literals
   * (see {@link #isUnchangedByCall}), as in {@code other.resize(n)} where {@code resize} returns
   * {@code @LTEqLengthOf("this.values")}. Evaluating them writes nothing, and the call cannot
   * change what they denote, so the adapted qualifier holds when the call completes, even if the
   * call reassigns {@code other.values}. The declared qualifier of any other method's return type
   * also holds when the call completes.
   *
   * <p>Also looks through a call to {@code Math.min} to its first argument. The type factory
   * computes the qualifier of such a call from the qualifiers of both arguments, and the second
   * argument might change an expression that the qualifier of the first argument contains, as in
   * {@code Math.min(this.a.length, reset())} where {@code reset()} reassigns {@code this.a}.
   *
   * <p>Also looks through a boxing or unboxing conversion, whose value and qualifier are those of
   * the converted value.
   *
   * @param node a node
   * @return a node that is evaluated, when {@code node} is evaluated, no later than any node whose
   *     qualifier the qualifier of {@code node} is computed from
   */
  private Node firstEvaluatedOperand(Node node) {
    while (true) {
      if (node instanceof MethodInvocationNode unboxing && unboxing.isUnboxing()) {
        node = unboxing.getTarget().getReceiver();
      } else if (node instanceof MethodInvocationNode boxing && boxing.isBoxing()) {
        node = boxing.getArgument(0);
      } else if (node instanceof MethodInvocationNode mathMin && isMathMinCall(mathMin)) {
        node = mathMin.getArgument(0);
      } else if (node instanceof MethodInvocationNode invocation
          && returnQualifierMightDependOnOperands(invocation)) {
        Node receiver = invocation.getTarget().getReceiver();
        if (!hasPolymorphicReturnQualifier(invocation)
            && isUnchangedByCall(receiver)
            && invocation.getArguments().stream().allMatch(UpperBoundTransfer::isUnchangedByCall)) {
          return node;
        } else if (sourcePath(receiver) != null) {
          node = receiver;
        } else if (!invocation.getArguments().isEmpty()) {
          node = invocation.getArguments().get(0);
        } else {
          return node;
        }
      } else if (node instanceof AssignmentNode assignment) {
        node = assignment.getExpression();
      } else if (node instanceof TypeCastNode cast) {
        node = cast.getOperand();
      } else if (node instanceof WideningConversionNode widening) {
        node = widening.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        node = narrowing.getOperand();
      } else if (node instanceof UnaryOperationNode unary) {
        node = unary.getOperand();
      } else if (node instanceof BinaryOperationNode
          && node.getTree() instanceof BinaryTree binaryTree
          && TreeUtils.isBinaryComparison(binaryTree)) {
        // A comparison is the boundary of the writes that mayChangeBeforeComparisonCompletes
        // considers, so the writes after an operand of `p == q` would omit the writes of the
        // enclosing expressions, such as `clear()` in `(p == q ? a.length : 0) > (i = clear())`.
        // A comparison's value is boolean, so no qualifier is computed from its operands.
        return node;
      } else if (node instanceof BinaryOperationNode binary) {
        node = binary.getLeftOperand();
      } else if (node instanceof TernaryExpressionNode ternary) {
        node = ternary.getConditionOperand();
      } else {
        return node;
      }
    }
  }

  /**
   * Returns true if evaluating {@code operand}, the receiver or an argument of a call, writes
   * nothing, and the call cannot change what {@code operand} denotes: that is, if it is a local
   * variable, a formal parameter, {@code this}, {@code super}, a class name, or a literal. Returns
   * false for the temporary variable that the control flow graph uses for the value of a postfix
   * increment or decrement such as {@code i++}, whose evaluation writes {@code i}.
   *
   * @param operand the receiver or an argument of a call
   * @return true if neither evaluating {@code operand} nor the call can change what {@code operand}
   *     denotes
   */
  private static boolean isUnchangedByCall(Node operand) {
    return (operand instanceof LocalVariableNode && operand.getInSource())
        || operand instanceof ThisNode
        || operand instanceof SuperNode
        || operand instanceof ClassNameNode
        || operand instanceof ValueLiteralNode;
  }

  /**
   * Returns true if {@code node} is a switch expression, and the code in its cases might write a
   * variable, field, or array element: that is, if a case contains an assignment, an increment or
   * decrement, a call to a method that is not side-effect-free, an object creation, a string
   * concatenation, which might call a {@code toString()} method, or a construct that implicitly
   * calls methods: a try-with-resources statement, which calls {@code close()} after its body might
   * have yielded a value, an enhanced {@code for} loop over an {@code Iterable}, or a record
   * pattern, which calls record component accessors.
   *
   * <p>The qualifier of a switch expression is computed from the qualifiers of the values that its
   * cases yield, which describe the values that the expressions in them had when the values were
   * evaluated. The writes that {@link #mayChangeBeforeComparisonCompletes} considers for the switch
   * expression follow all of its cases, so they omit a write in a case, such as that of {@code
   * reset()} in {@code switch (k) { default -> a.length - reset(); }}, where {@code reset()}
   * reassigns {@code a}. The body of a lambda expression or of a class in a case is not evaluated
   * with the case, so it is not considered.
   *
   * @param node a node
   * @return true if {@code node} is a switch expression whose cases might write a location
   */
  private boolean switchCasesMayWrite(Node node) {
    if (!(node instanceof SwitchExpressionNode switchNode)) {
      return false;
    }
    boolean[] found = {false};
    new TreeScanner<Void, Void>() {
      @Override
      public Void scan(Tree tree, Void p) {
        if (tree == null || found[0]) {
          return null;
        }
        if (tree instanceof LambdaExpressionTree || tree instanceof ClassTree) {
          return null;
        }
        if (tree instanceof MethodInvocationTree invocation) {
          ExecutableElement method = TreeUtils.elementFromUse(invocation);
          if (!atypeFactory.isSideEffectFree(method)) {
            found[0] = true;
            return null;
          }
          // A side-effect-free call, such as `s.length()`, writes nothing, but its receiver and
          // arguments might.
          return super.scan(tree, p);
        }
        if (tree instanceof AssignmentTree
            || tree instanceof CompoundAssignmentTree
            || tree instanceof NewClassTree
            || TreeUtils.isStringConcatenation(tree)
            // A try-with-resources statement implicitly calls `close()` on each resource, after
            // its body might have yielded a value.
            || (tree instanceof TryTree tryTree && !tryTree.getResources().isEmpty())
            // A loop over an `Iterable` implicitly calls `iterator()`, `hasNext()`, and `next()`.
            || (tree instanceof EnhancedForLoopTree loop
                && TreeUtils.typeOf(loop.getExpression()).getKind() != TypeKind.ARRAY)
            // Matching a record pattern implicitly calls record component accessors.
            || TreeUtils.isDeconstructionPatternTree(tree)) {
          found[0] = true;
          return null;
        }
        switch (tree.getKind()) {
          case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT -> {
            found[0] = true;
            return null;
          }
          default -> {
            return super.scan(tree, p);
          }
        }
      }
    }.scan(switchNode.getTree().getCases(), null);
    return found[0];
  }

  /**
   * Returns true if the declared return type of the called method has a polymorphic qualifier.
   *
   * @param invocation a method invocation
   * @return true if the declared return type of the called method has a polymorphic qualifier
   */
  private boolean hasPolymorphicReturnQualifier(MethodInvocationNode invocation) {
    return atypeFactory
        .getAnnotatedType(invocation.getTarget().getMethod())
        .getReturnType()
        .hasPrimaryAnnotation(atypeFactory.POLY);
  }

  /**
   * Returns true if the qualifier of the given call might be computed from, or mention expressions
   * in, the call's receiver or arguments: that is, if the declared return type of the called method
   * has a polymorphic qualifier or a dependent qualifier such as {@code @LTLengthOf("#1")}.
   *
   * @param invocation a method invocation
   * @return true if the qualifier of {@code invocation} might depend on its receiver or arguments
   */
  private boolean returnQualifierMightDependOnOperands(MethodInvocationNode invocation) {
    if (hasPolymorphicReturnQualifier(invocation)) {
      return true;
    }
    AnnotatedTypeMirror returnType =
        atypeFactory.getAnnotatedType(invocation.getTarget().getMethod()).getReturnType();
    AnnotationMirror anno = returnType.getPrimaryAnnotationInHierarchy(atypeFactory.UNKNOWN);
    return anno != null
        && UBQualifier.createUBQualifier(anno, (UpperBoundChecker) atypeFactory.getChecker())
            .isLessThanLengthQualifier();
  }

  /**
   * Implements case 11.
   *
   * <p>The superclass inserts {@code firstValue} for {@code secondNode}. This method first omits
   * from {@code firstValue} the bounds that might not hold when the comparison completes (see
   * {@link #qualifierWhenComparisonCompletes(UBQualifier, Node)}), because the store keeps the more
   * precise of an existing value and an inserted value, so a later insertion of a filtered value
   * could not remove them.
   *
   * <p>For a comparison that might hold only because it rounds an operand (see {@link
   * #comparisonMightRound}), does not call the superclass method, which copies the type of one
   * operand to the other, unless the type of {@code firstNode} holds for the compared value (see
   * {@link #holdsForComparedValue}). Like {@link #refineEq}, copying it otherwise is unsound for
   * such a comparison.
   */
  @Override
  protected TransferResult<CFValue, CFStore> strengthenAnnotationOfEqualTo(
      TransferResult<CFValue, CFStore> res,
      Node firstNode,
      Node secondNode,
      @Nullable CFValue firstValue,
      @Nullable CFValue secondValue,
      boolean notEqualTo) {
    TransferResult<CFValue, CFStore> result =
        comparisonMightRound(firstNode, secondNode) && !holdsForComparedValue(firstNode, secondNode)
            ? res
            : super.strengthenAnnotationOfEqualTo(
                res,
                firstNode,
                secondNode,
                valueWhenComparisonCompletes(firstValue, firstNode),
                secondValue,
                notEqualTo);
    IndexRefinementInfo rfi = new IndexRefinementInfo(result, analysis, firstNode, secondNode);
    AnnotationMirror leftAnno = rfi.leftAnno;
    AnnotationMirror rightAnno = rfi.rightAnno;
    if (leftAnno == null || rightAnno == null || rfi.replacedStaleAnno) {
      // IndexRefinementInfo gives the top annotation for an operand whose annotation might name a
      // variable that is reassigned after the annotation was computed, as the fact about `a` in
      // `i == (a = c).length`:  it would describe the old value of the variable.  Refine with the
      // facts that do not name a variable that an operand reassigns.
      leftAnno = annotationWithoutFactsAssignedIn(rfi.left, firstNode, secondNode);
      rightAnno = annotationWithoutFactsAssignedIn(rfi.right, firstNode, secondNode);
      if (leftAnno == null || rightAnno == null) {
        return result;
      }
    }

    CFStore equalsStore = notEqualTo ? rfi.elseStore : rfi.thenStore;
    CFStore notEqualStore = notEqualTo ? rfi.thenStore : rfi.elseStore;

    // An operand might reassign a variable after the other operand read it, as `n = 1` does in
    // `n != a.length - (n = 1)`.  Then a fact that is derived from the comparison describes the old
    // value of the variable, so refineEq and refineNeqSequenceLength store no fact about such an
    // expression (see mightDenoteOtherValueAfter).
    refineEq(rfi.left, leftAnno, rfi.right, rightAnno, equalsStore, firstNode, secondNode);

    refineNeqSequenceLength(rfi.left, rfi.right, rightAnno, notEqualStore, firstNode, secondNode);
    refineNeqSequenceLength(rfi.right, rfi.left, leftAnno, notEqualStore, firstNode, secondNode);
    return rfi.newResult;
  }

  /**
   * Returns the upper bound annotation of {@code node}, without each fact that might name a
   * variable that {@code firstNode} or {@code secondNode} reassigns. Returns null if the analysis
   * has no value for {@code node}.
   *
   * @param node an operand of a comparison
   * @param firstNode the first operand of the comparison
   * @param secondNode the second operand of the comparison
   * @return the upper bound annotation of {@code node}, without each fact that might name a
   *     variable that {@code firstNode} or {@code secondNode} reassigns, or null
   */
  private @Nullable AnnotationMirror annotationWithoutFactsAssignedIn(
      Node node, Node firstNode, Node secondNode) {
    CFValue value = analysis.getValue(node);
    if (value == null) {
      return null;
    }
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    UBQualifier qualifier =
        withoutFactsNaming(expression ->
                dependentTypesHelper.mightNameVariableAssignedIn(expression, firstNode, secondNode))
            .apply(getUBQualifier(atypeFactory.getQualifierHierarchy(), value));
    return atypeFactory.convertUBQualifierToAnnotation(qualifier);
  }

  /**
   * Refines the types of the left and right nodes to the combination of the left and right
   * annotations that {@link UBQualifier#combineFacts} computes.
   *
   * <p>Each annotation omits the bounds that might not hold when the comparison completes (see
   * {@link #qualifierWhenComparisonCompletes(UBQualifier, Node)}).
   *
   * <p>Does nothing for a comparison that might hold only because it rounds an operand (see {@link
   * #comparisonMightRound}). If {@code f} is a {@code float}, {@code i} is 16777217, and {@code
   * a.length} is 16777216, then {@code (f = i) == a.length} is true, because both operands round to
   * 16777216.0f, but {@code i} is greater than {@code a.length}.
   *
   * <p>Does not refine an expression that might denote a different value after the comparison than
   * the one that was compared (see {@link #mightDenoteOtherValueAfter}).
   *
   * @param left the left operand of an equality comparison
   * @param leftAnno the upper bound annotation of {@code left}
   * @param right the right operand of the equality comparison
   * @param rightAnno the upper bound annotation of {@code right}
   * @param store the store in which the operands are equal, which this method side-effects
   * @param firstNode the first operand of the comparison, which contains {@code left} or {@code
   *     right}
   * @param secondNode the second operand of the comparison
   */
  private void refineEq(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      Node firstNode,
      Node secondNode) {
    if (comparisonMightRound(left, right)) {
      // An operand whose type holds for the compared value still refines each expression that has
      // the compared value, such as `d` in `limit == (d = l)` for `double`s `limit` and `d` and a
      // `long` `l`.  The type of the other operand, which comes from `l`, is not used.
      if (holdsForComparedValue(left, right)) {
        UBQualifier leftQualifier = qualifierWhenComparisonCompletes(leftAnno, left);
        for (Node internal : nodesWithValueOf(right)) {
          JavaExpression je = JavaExpression.fromNode(internal);
          if (!mightDenoteOtherValueAfter(internal, je, firstNode, secondNode)) {
            insertRefinedQualifier(store, je, leftQualifier);
          }
        }
      }
      if (holdsForComparedValue(right, left)) {
        UBQualifier rightQualifier = qualifierWhenComparisonCompletes(rightAnno, right);
        for (Node internal : nodesWithValueOf(left)) {
          JavaExpression je = JavaExpression.fromNode(internal);
          if (!mightDenoteOtherValueAfter(internal, je, firstNode, secondNode)) {
            insertRefinedQualifier(store, je, rightQualifier);
          }
        }
      }
      return;
    }
    UBQualifier leftQualifier = qualifierWhenComparisonCompletes(leftAnno, left);
    UBQualifier rightQualifier = qualifierWhenComparisonCompletes(rightAnno, right);
    UBQualifier refined = rightQualifier.combineFacts(leftQualifier);

    // An exact widening of an assignment, as of `f = x` in `limit == (f = x)` for a `double`
    // `limit` and `float`s `f` and `x`, has the value of the assignment.
    Node firstOperand = assignmentThroughExactWidening(firstNode);
    Node secondOperand = assignmentThroughExactWidening(secondNode);
    List<Node> internals = new ArrayList<>();
    internals.addAll(nodesWithValueOf(assignmentThroughExactWidening(right)));
    internals.addAll(nodesWithValueOf(assignmentThroughExactWidening(left)));
    for (Node internal : internals) {
      JavaExpression je = JavaExpression.fromNode(internal);
      if (!mightDenoteOtherValueAfter(internal, je, firstOperand, secondOperand)) {
        insertRefinedQualifier(store, je, refined);
      }
    }
  }

  /**
   * Returns true if a comparison of the given operands might hold only because a conversion rounds
   * an operand. That is the case for a floating-point comparison (see {@link
   * #isFloatingPointComparison}), unless both operands are references, which an equality comparison
   * compares by identity, or both operands have the same primitive type, neither converts a value
   * (see {@link #convertsValue}), and the bound of neither might describe a value from before
   * rounding to a {@code float} (see {@link #boundMightPrecedeRounding}). For example, this method
   * returns false for {@code limit == d} and {@code d <= limit} where {@code limit} and {@code d}
   * are {@code double}s, for {@code limit == f} where {@code f} is a {@code float}, which Java
   * widens to a {@code double} exactly, and for {@code x == y} where {@code x} and {@code y} are
   * {@code Double}s, but returns true for {@code (f = i) == a.length}, for {@code (f = i) <=
   * a.length}, for {@code d == (double) l}, and for {@code x == (b ? n : bounded)} where {@code x}
   * and {@code bounded} are {@code float}s and {@code n} is an {@code int}, because the conditional
   * expression rounds {@code n} but might have its bound. (The operands of a numerical comparison
   * such as {@code <=} are primitive, because the control flow graph unboxes them.)
   *
   * @param left the left operand of a comparison
   * @param right the right operand of the comparison
   * @return true if the comparison might hold only because a conversion rounds an operand
   */
  private boolean comparisonMightRound(Node left, Node right) {
    if (!isFloatingPointComparison(left, right)) {
      return false;
    }
    TypeKind leftKind = left.getType().getKind();
    TypeKind rightKind = right.getType().getKind();
    if (!leftKind.isPrimitive() && !rightKind.isPrimitive()) {
      return false;
    }
    return leftKind != rightKind
        || convertsValue(left)
        || convertsValue(right)
        || boundMightPrecedeRounding(left)
        || boundMightPrecedeRounding(right);
  }

  /**
   * Returns true if the type of {@code operand}, an operand of an equality comparison whose other
   * operand is {@code other}, holds for the value that the comparison compares. That is the case if
   * {@code operand} has the primitive type to which the comparison converts both operands, so the
   * comparison does not convert it, if {@code operand} does not itself convert a value (see {@link
   * #convertsValue}), whose type might not hold for the converted value, and if the bound of {@code
   * operand} does not describe a value from before rounding to a {@code float} (see {@link
   * #boundMightPrecedeRounding}), as that of {@code b ? n : bounded} might. For example, this
   * method returns true for {@code limit} in {@code limit == (d = l)}, where {@code limit} and
   * {@code d} are {@code double}s and {@code l} is a {@code long}, but false for {@code (d = l)}.
   * If the comparison holds, then each expression that has the compared value (see {@link
   * #nodesWithValueOf}), such as {@code d}, equals {@code operand}, so it has the type of {@code
   * operand}.
   *
   * @param operand an operand of an equality comparison
   * @param other the other operand of the comparison
   * @return true if the type of {@code operand} holds for the value that the comparison compares
   */
  private boolean holdsForComparedValue(Node operand, Node other) {
    TypeKind kind = operand.getType().getKind();
    return kind.isPrimitive()
        && kind == TypeKindUtils.widenedNumericType(kind, other.getType().getKind())
        && !convertsValue(operand)
        && !boundMightPrecedeRounding(operand);
  }

  /**
   * Returns true if the value of {@code operand}, an operand of a comparison, is the result of a
   * primitive conversion or cast that might round the value, possibly through assignments, exact
   * widening conversions (see {@link #isExactWidening}), casts that widen exactly (see {@link
   * #isExactConversion}), and identity casts (see {@link #isIdentityCast}), as for {@code (double)
   * l} or {@code d = l} where {@code d} is a {@code double} and {@code l} is a {@code long}.
   * Returns false for an exact widening of a value that is not itself converted, as for a {@code
   * float} variable {@code f} in {@code limit == f}, where {@code limit} is a {@code double}, for
   * {@code (double) n}, where {@code n} is an {@code int}, or for {@code (double) d}, where {@code
   * d} is a {@code double}.
   *
   * @param operand an operand of a comparison
   * @return true if the value of {@code operand} is the result of a conversion or cast that might
   *     round it
   */
  private boolean convertsValue(Node operand) {
    Node node = operand;
    while (true) {
      if (node instanceof AssignmentNode assignment) {
        node = assignment.getExpression();
      } else if (node instanceof WideningConversionNode widening && isExactWidening(widening)) {
        node = widening.getOperand();
      } else if (node instanceof TypeCastNode cast
          && (isIdentityCast(cast)
              || isExactConversion(cast.getOperand(), cast.getType().getKind()))) {
        // The control flow graph represents an explicit cast, as in `(double) n` for an `int` `n`,
        // as a `TypeCastNode` rather than as a `WideningConversionNode`.  An identity cast, as in
        // `(double) d` for a `double` `d`, does not change the value.  The operand itself might
        // convert a value, as in `(double) (d = l)` for a `long` `l`.  The caller separately checks
        // whether the bound of the operand might describe a value from before rounding (see
        // `boundMightPrecedeRounding`).
        node = cast.getOperand();
      } else {
        return node instanceof WideningConversionNode
            || node instanceof NarrowingConversionNode
            || node instanceof TypeCastNode;
      }
    }
  }

  /**
   * Returns true if the given widening conversion converts its operand exactly, and the bound of
   * the operand holds for the operand's value. That is the case for a conversion from a {@code
   * byte}, {@code short}, or {@code char} to any type, from an {@code int} to a {@code long} or
   * {@code double}, and from a {@code float} to a {@code double} if the Upper Bound Checker does
   * not take the type of the {@code float} from an unrounded value (see {@link #isUnroundedFloat}).
   * A conversion from an {@code int} or {@code long} to a {@code float}, or from a {@code long} to
   * a {@code double}, might round the value.
   *
   * @param widening a widening conversion
   * @return true if {@code widening} converts its operand exactly, and the bound of the operand
   *     holds for its value
   */
  private boolean isExactWidening(WideningConversionNode widening) {
    return isExactConversion(widening.getOperand(), widening.getType().getKind());
  }

  /**
   * Returns true if the given cast converts a primitive value to its own type, as {@code (double)
   * d} does for a {@code double} {@code d}. Such a cast does not change the value.
   *
   * @param cast a cast
   * @return true if {@code cast} converts a primitive value to its own type
   */
  private static boolean isIdentityCast(TypeCastNode cast) {
    TypeKind to = cast.getType().getKind();
    return to.isPrimitive() && cast.getOperand().getType().getKind() == to;
  }

  /**
   * Returns true if converting {@code operand} to the primitive type {@code to} is a widening
   * conversion that converts it exactly, and the bound of the operand holds for the operand's value
   * (see {@link #isExactWidening}). Unlike a widening conversion, a cast might convert to a type
   * that is not wider, as {@code (char) b} does for a {@code byte} {@code b}; this method returns
   * false for such a conversion.
   *
   * @param operand the value that is converted
   * @param to the kind of the type to which {@code operand} is converted
   * @return true if converting {@code operand} to {@code to} widens it exactly, and the bound of
   *     the operand holds for its value
   */
  private boolean isExactConversion(Node operand, TypeKind to) {
    TypeKind from = operand.getType().getKind();
    if (!TypeKindUtils.isNumericPrimitive(from)
        || !TypeKindUtils.isNumericPrimitive(to)
        || TypeKindUtils.getPrimitiveConversionKind(from, to)
            != TypeKindUtils.PrimitiveConversionKind.WIDENING) {
      return false;
    }
    return switch (from) {
      case BYTE, SHORT, CHAR -> true;
      case INT -> to == TypeKind.LONG || to == TypeKind.DOUBLE;
      case FLOAT -> isUnroundedFloat(operand);
      default -> false;
    };
  }

  /**
   * If lengthAccess node is a sequence length field or method access (optionally with a constant
   * offset subtracted) and the other node is less than or equal to that sequence length (minus the
   * offset), then refine the other node's type to less than the sequence length (minus the offset).
   * This is case 12. Does nothing if the length access might have a different value when the
   * comparison completes (see {@link #nodesWithValueOf}).
   *
   * <p>Does nothing if the sequence might change after its length is read and before the comparison
   * completes (including by the subtracted offset), because then the comparison does not relate the
   * other node to the length of the sequence that the new type refers to. Omits the bounds of the
   * other node's type that might not hold when the comparison completes (see {@link
   * #qualifierWhenComparisonCompletes(UBQualifier, Node)}).
   *
   * <p>Does not refine an expression of the other node that might denote a different value after
   * the comparison than the one that was compared (see {@link #mightDenoteOtherValueAfter}), as
   * {@code n} in {@code n != a.length - (n = 1)}: the refinement would describe the value of the
   * variable before the reassignment. Likewise, does nothing if the sequence might name a variable
   * that either node reassigns.
   *
   * @param lengthAccess an operand of a comparison, possibly a sequence length access
   * @param otherNode the other operand of the comparison
   * @param otherNodeAnno the upper bound annotation of {@code otherNode}
   * @param store the store in which the operands are not equal, which this method side-effects
   * @param firstNode the first operand of the comparison
   * @param secondNode the second operand of the comparison
   */
  private void refineNeqSequenceLength(
      Node lengthAccess,
      Node otherNode,
      AnnotationMirror otherNodeAnno,
      CFStore store,
      Node firstNode,
      Node secondNode) {
    Predicate<String> assignedInOperands = mightNameVariableAssignedIn(lengthAccess, otherNode);

    // If lengthAccess is "receiver.length - c" where c is an integer constant,
    // then lengthOffset is "c".
    int lengthOffset = 0;
    if (lengthAccess instanceof NumericalSubtractionNode subtraction) {
      Node offsetNode = subtraction.getRightOperand();
      Long offsetValue =
          ValueCheckerUtils.getExactValue(
              offsetNode.getTree(), atypeFactory.getValueAnnotatedTypeFactory());
      if (offsetValue != null
          && offsetValue > Integer.MIN_VALUE
          && offsetValue <= Integer.MAX_VALUE) {
        lengthOffset = offsetValue.intValue();
        lengthAccess = subtraction.getLeftOperand();
      } else {
        // Subtraction of non-constant expressions is not supported
        return;
      }
    }

    JavaExpression receiver = null;
    if (NodeUtils.isArrayLengthFieldAccess(lengthAccess)) {
      FieldAccess fa =
          (FieldAccess) JavaExpression.fromNodeFieldAccess((FieldAccessNode) lengthAccess);
      receiver = fa.getReceiver();

    } else if (atypeFactory.getMethodIdentifier().isLengthOfMethodInvocation(lengthAccess)) {
      JavaExpression ma = JavaExpression.fromNode(lengthAccess);
      if (ma instanceof MethodCall mc) {
        receiver = mc.getReceiver();
      }
    }

    // The refinement relates the other node to the length of the sequence when the comparison
    // completes.  That is the length that the comparison read only if the length access has the
    // same value then:  in `i != a.length - c()`, the call `c()` might reassign `a`.
    // If the sequence whose length was compared might change before the comparison completes, as
    // in `a.length != (i = (a = b).length - 1)`, then the comparison says nothing about the length
    // of the sequence that `receiver` refers to afterward.
    if (receiver != null
        && !receiver.containsUnknown()
        && !assignedInOperands.test(receiver.toString())
        && nodesWithValueOf(lengthAccess).contains(lengthAccess)) {
      // Use the length access itself, not the entire operand: the subtracted constant, as in
      // `a.length - reset()` where `reset()` has a known value, is evaluated after the length is
      // read and might change the sequence.
      Predicate<JavaExpression> mayChange = mayChangeBeforeComparisonCompletes(lengthAccess);
      if (mayChange != null && mayChange.test(receiver)) {
        // The comparison used the length of the sequence before it changed.
        return;
      }
      UBQualifier otherQualifier = qualifierWhenComparisonCompletes(otherNodeAnno, otherNode);
      String sequence = receiver.toString();
      // Check if otherNode + c - 1 < receiver.length
      if (otherQualifier.hasSequenceWithOffset(sequence, lengthOffset - 1)) {
        // Add otherNode + c < receiver.length
        UBQualifier newQualifier =
            UBQualifier.createUBQualifier(sequence, Integer.toString(lengthOffset));
        otherQualifier = otherQualifier.combineFacts(newQualifier);
        for (Node internal : nodesWithValueOf(otherNode)) {
          JavaExpression leftJe = JavaExpression.fromNode(internal);
          if (!mightDenoteOtherValueAfter(internal, leftJe, firstNode, secondNode)) {
            store.insertValue(leftJe, atypeFactory.convertUBQualifierToAnnotation(otherQualifier));
          }
        }
      }
    }
  }

  /**
   * Returns the qualifier for the given annotation of an operand of a comparison, without the
   * bounds that might not hold when the comparison completes (see {@link
   * #qualifierWhenComparisonCompletes(UBQualifier, Node)}).
   *
   * @param anno the upper bound annotation of {@code operand}
   * @param operand an operand of a comparison
   * @return the qualifier for {@code anno}, without the bounds that might not hold when the
   *     comparison completes
   */
  private UBQualifier qualifierWhenComparisonCompletes(AnnotationMirror anno, Node operand) {
    return qualifierWhenComparisonCompletes(
        UBQualifier.createUBQualifier(anno, (UpperBoundChecker) atypeFactory.getChecker()),
        operand);
  }

  /**
   * Returns the given abstract value of an operand of a comparison, without the upper bounds that
   * might not hold when the comparison completes (see {@link
   * #qualifierWhenComparisonCompletes(UBQualifier, Node)}).
   *
   * @param value the abstract value of {@code operand}, or null
   * @param operand an operand of a comparison
   * @return {@code value}, without the upper bounds that might not hold when the comparison
   *     completes, or null if {@code value} is null
   */
  private @PolyNull CFValue valueWhenComparisonCompletes(@PolyNull CFValue value, Node operand) {
    if (value == null) {
      return null;
    }
    AnnotationMirror anno =
        atypeFactory
            .getQualifierHierarchy()
            .findAnnotationInHierarchy(value.getAnnotations(), atypeFactory.UNKNOWN);
    if (anno == null) {
      return value;
    }
    UBQualifier filtered = qualifierWhenComparisonCompletes(anno, operand);
    AnnotationMirror filteredAnno = atypeFactory.convertUBQualifierToAnnotation(filtered);
    if (AnnotationUtils.areSame(anno, filteredAnno)) {
      return value;
    }
    return analysis.createSingleAnnotationValue(filteredAnno, value.getUnderlyingType());
  }

  /**
   * If some Node a is known to be less than the length of some array, x, then the type of a + b
   * is @LTLengthOf(value="x", offset="-b"). If b is known to be less than the length of some other
   * array, y, then the type of a + b is @LTLengthOf(value={"x", "y"}, offset={"-b", "-a"}).
   *
   * <p>Alternatively, if a is known to be less than the length of x when some offset, o, is added
   * to a (the type of a is @LTLengthOf(value="x", offset="o")), then the type of a + b
   * is @LTLengthOf(value="x",offset="o - b"). (Note, if "o - b" can be computed, then it is and the
   * result is used in the annotation.)
   *
   * <p>In addition, if expression i has type @LTLengthOf(value = "f2", offset = "f1.length") int
   * and expression j is less than or equal to the length of f1, then the type of i + j is
   * {@code @LTLengthOf("f2")}.
   *
   * <p>These three cases correspond to cases 13-15.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNumericalAddition(
      NumericalAdditionNode n, TransferInput<CFValue, CFStore> in) {
    // type of  leftNode + rightNode  is  glb(t, s) where
    // t = minusOffset(type(leftNode), rightNode) and
    // s = minusOffset(type(rightNode), leftNode)

    UBQualifier left = getUBQualifierForAddition(n.getLeftOperand(), in);
    UBQualifier t = left.minusOffset(n.getRightOperand(), atypeFactory);

    UBQualifier right = getUBQualifierForAddition(n.getRightOperand(), in);
    UBQualifier s = right.minusOffset(n.getLeftOperand(), atypeFactory);

    UBQualifier glb = t.combineFacts(s);
    if (left.isLessThanLengthQualifier() && right.isLessThanLengthQualifier()) {
      // If expression i has type @LTLengthOf(value = "f2", offset = "f1.length") int and
      // expression j is less than or equal to the length of f1, then the type of i + j is
      // @LTLengthOf("f2").
      UBQualifier r = removeSequenceLengths((LessThanLengthOf) left, (LessThanLengthOf) right);
      glb = glb.combineFacts(r);
      UBQualifier l = removeSequenceLengths((LessThanLengthOf) right, (LessThanLengthOf) left);
      glb = glb.combineFacts(l);
    }

    return createTransferResult(n, in, glb);
  }

  /**
   * Returns the result of adding i to j.
   *
   * <p>When expression i has type {@code @LTLengthOf(value = "f2", offset = "f1.length") int} and
   * expression j is less than or equal to the length of f1, then the type of i + j
   * is @LTLengthOf("f2").
   *
   * <p>When expression i has type {@code @LTLengthOf (value = "f2", offset = "f1.length - 1") int}
   * and expression j is less than the length of f1, then the type of i + j is @LTLengthOf("f2").
   *
   * @param i the type of the expression added to j
   * @param j the type of the expression added to i
   * @return the type of i + j
   */
  private UBQualifier removeSequenceLengths(LessThanLengthOf i, LessThanLengthOf j) {
    List<String> lessThan = new ArrayList<>();
    List<String> lessThanOrEqual = new ArrayList<>();
    for (String sequence : i.getSequences()) {
      if (i.isLessThanLengthOf(sequence)) {
        lessThan.add(sequence);
      } else if (i.hasSequenceWithOffset(sequence, -1)) {
        lessThanOrEqual.add(sequence);
      }
    }
    // Creates a qualifier that is the same a j with the array.length offsets removed. If
    // an offset doesn't have an array.length, then the offset/array pair is removed. If
    // there are no such pairs, Unknown is returned.
    UBQualifier lessThanEqQ = j.removeSequenceLengthAccess(lessThanOrEqual);
    // Creates a qualifier that is the same a j with the array.length - 1 offsets removed. If
    // an offset doesn't have an array.length, then the offset/array pair is removed. If
    // there are no such pairs, Unknown is returned.
    UBQualifier lessThanQ = j.removeSequenceLengthAccessAndNeg1(lessThan);

    return lessThanEqQ.combineFacts(lessThanQ);
  }

  /**
   * If some Node a is known to be less than the length of some sequence x, then the type of a - b
   * is @LTLengthOf(value="x", offset="b"). If b is known to be less than the length of some other
   * sequence, this doesn't add any information about the type of a - b. But, if b is non-negative
   * or positive, then a - b should keep the types of a. This corresponds to cases 16 and 17.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNumericalSubtraction(
      NumericalSubtractionNode n, TransferInput<CFValue, CFStore> in) {
    UBQualifier left = getUBQualifier(n.getLeftOperand(), in);
    UBQualifier leftWithOffset = left.plusOffset(n.getRightOperand(), atypeFactory);
    if (atypeFactory.hasLowerBoundTypeByClass(n.getRightOperand(), NonNegative.class)
        || atypeFactory.hasLowerBoundTypeByClass(n.getRightOperand(), Positive.class)) {
      // If the right side of the expression is NN or POS, then all the left side's
      // annotations should be kept.
      if (left.isLessThanLengthQualifier()) {
        leftWithOffset = left.combineFacts(leftWithOffset);
      }
    }

    // If the result of a numerical subtraction would be LTEL(b) or LTL(b), and b is HSS(a,
    // from, to), and the subtraction node itself is i - from where i is LTEL(b), then the
    // result is LTEL(a).  If i is LTL(b) instead, the result is LTL(a).

    if (leftWithOffset.isLessThanLengthQualifier()) {

      LessThanLengthOf subtractionResult = (LessThanLengthOf) leftWithOffset;

      for (String b : subtractionResult.getSequences()) {
        if (subtractionResult.hasSequenceWithOffset(b, -1)
            || subtractionResult.hasSequenceWithOffset(b, 0)) {

          TreePath currentPath = this.atypeFactory.getPath(n.getTree());
          JavaExpression je;
          try {
            je = UpperBoundVisitor.parseJavaExpressionString(b, atypeFactory, currentPath);
          } catch (NullPointerException npe) {
            // I have no idea why this seems to happen only on a few JDK classes.  It
            // appears to only happen during the preprocessing step - the NPE is thrown
            // while trying to find the enclosing class of a class tree, which is null.
            // I can't find a reproducible test case that's smaller than the size of
            // DualPivotQuicksort.  Since this refinement is optional, but useful
            // elsewhere, catching this NPE here and returning is always safe.
            return createTransferResult(n, in, leftWithOffset);
          }

          Subsequence subsequence = Subsequence.getSubsequenceFromReceiver(je, atypeFactory);

          if (subsequence != null) {
            String from = subsequence.from;
            String to = subsequence.to;
            String a = subsequence.array;

            JavaExpression leftOp = JavaExpression.fromNode(n.getLeftOperand());
            JavaExpression rightOp = JavaExpression.fromNode(n.getRightOperand());

            if (rightOp.toString().equals(from)) {
              LessThanAnnotatedTypeFactory lessThanAtypeFactory =
                  atypeFactory.getLessThanAnnotatedTypeFactory();
              AnnotationMirror lessThanType =
                  lessThanAtypeFactory
                      .getAnnotatedType(n.getLeftOperand().getTree())
                      .getPrimaryAnnotation(LessThan.class);

              if (lessThanType != null && lessThanAtypeFactory.isLessThan(lessThanType, to)) {
                UBQualifier ltlA = UBQualifier.createUBQualifier(a, "0");
                leftWithOffset = leftWithOffset.combineFacts(ltlA);
              } else if (leftOp.toString().equals(to)
                  || (lessThanType != null
                      && lessThanAtypeFactory.isLessThanOrEqual(lessThanType, to))) {
                // It's necessary to check if leftOp == to because LessThan doesn't
                // infer that things are less than or equal to themselves.
                UBQualifier ltelA = UBQualifier.createUBQualifier(a, "-1");
                leftWithOffset = leftWithOffset.combineFacts(ltelA);
              }
            }
          }
        }
      }
    }
    return createTransferResult(n, in, leftWithOffset);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If the operand is a subtraction whose narrowed result might wrap around, as in {@code --c}
   * for a {@code char c}, then the result is {@code @UpperBoundUnknown}.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNarrowingConversion(
      NarrowingConversionNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitNarrowingConversion(n, in);
    if (narrowedSubtractionMightWrap(n, atypeFactory.getValueAnnotatedTypeFactory())) {
      result.setResultValue(
          analysis.createSingleAnnotationValue(atypeFactory.UNKNOWN, n.getType()));
    }
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also uses the Lower Bound Checker.
   */
  @Override
  protected @Nullable Long getMinValue(Node node, ValueAnnotatedTypeFactory valueFactory) {
    Long valueMin = super.getMinValue(node, valueFactory);
    Long lowerBoundMin =
        atypeFactory.hasLowerBoundTypeByClass(node, Positive.class)
            ? Long.valueOf(1)
            : atypeFactory.hasLowerBoundTypeByClass(node, NonNegative.class)
                ? Long.valueOf(0)
                : null;
    if (valueMin == null) {
      return lowerBoundMin;
    } else if (lowerBoundMin == null) {
      return valueMin;
    } else {
      return Math.max(valueMin, lowerBoundMin);
    }
  }

  /**
   * Computes a type of a sequence length access. This is case 18.
   *
   * @param n sequence length access node
   */
  private @Nullable TransferResult<CFValue, CFStore> visitLengthAccess(
      Node n, TransferInput<CFValue, CFStore> in, JavaExpression sequenceJe, Tree sequenceTree) {
    if (sequenceTree == null) {
      return null;
    }
    // Look up the SameLen type of the sequence.
    AnnotationMirror sameLenAnno = atypeFactory.sameLenAnnotationFromTree(sequenceTree);
    List<String> sameLenSequences;
    if (sameLenAnno == null) {
      sameLenSequences = Collections.singletonList(sequenceJe.toString());
    } else {
      sameLenSequences =
          AnnotationUtils.getElementValueArray(
              sameLenAnno, atypeFactory.sameLenValueElement, String.class);
      String sequenceString = sequenceJe.toString();
      if (!sameLenSequences.contains(sequenceString)) {
        sameLenSequences.add(sequenceString);
      }
    }

    List<String> offsets = Collections.nCopies(sameLenSequences.size(), "-1");

    if (CFAbstractStore.canInsertJavaExpression(sequenceJe)) {
      UBQualifier qualifier = UBQualifier.createUBQualifier(sameLenSequences, offsets);
      UBQualifier previous = getUBQualifier(n, in);
      return createTransferResult(n, in, qualifier.combineFacts(previous));
    }

    return null;
  }

  /**
   * If n is an array length field access, then the type of a.length combines @LTEqLengthOf("a") and
   * the value of a.length in the store, as {@link UBQualifier#combineFacts} does. This is case 19.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitFieldAccess(
      FieldAccessNode n, TransferInput<CFValue, CFStore> in) {
    if (NodeUtils.isArrayLengthFieldAccess(n)) {
      FieldAccess arrayLength = (FieldAccess) JavaExpression.fromNodeFieldAccess(n);
      JavaExpression arrayJe = arrayLength.getReceiver();
      Tree arrayTree = n.getReceiver().getTree();
      TransferResult<CFValue, CFStore> result = visitLengthAccess(n, in, arrayJe, arrayTree);
      if (result != null) {
        return result;
      }
    }
    return super.visitFieldAccess(n, in);
  }

  /**
   * If n is a String.length() method invocation, then the type of s.length()
   * combines @LTEqLengthOf("s") and the value of s.length() in the store, as {@link
   * UBQualifier#combineFacts} does. This is case 20.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitMethodInvocation(
      MethodInvocationNode n, TransferInput<CFValue, CFStore> in) {

    if (atypeFactory.getMethodIdentifier().isLengthOfMethodInvocation(n)) {
      JavaExpression stringLength = JavaExpression.fromNode(n);
      if (stringLength instanceof MethodCall mc2) {
        JavaExpression receiverJe = mc2.getReceiver();
        Tree receiverTree = n.getTarget().getReceiver().getTree();
        // receiverTree is null when the receiver is implicit "this".
        if (receiverTree != null) {
          TransferResult<CFValue, CFStore> result =
              visitLengthAccess(n, in, receiverJe, receiverTree);
          if (result != null) {
            return result;
          }
        }
      }
    }
    return super.visitMethodInvocation(n, in);
  }

  /**
   * {@inheritDoc}
   *
   * <p>For {@code String.startsWith(String)} and {@code String.endsWith(String)}, refine the type
   * of argument.length() to be {@code @LTEqLengthOf(receiver)} in the then-branch.
   *
   * <p>When {@code receiver.startsWith(argument)} evaluates to true, we know that {@code
   * receiver.length() >= argument.length()}. This means {@code argument.length()} is a valid index
   * for {@code receiver.substring()}. This method makes that refinement only if each evaluation of
   * {@code receiver} yields an equal string (see {@link #hasDeterministicValue}) and {@code
   * argument} is deterministic.
   */
  @Override
  protected void processConditionalPostconditions(
      MethodInvocationNode n,
      ExecutableElement methodElement,
      ExpressionTree tree,
      CFStore thenStore,
      CFStore elseStore) {

    super.processConditionalPostconditions(n, methodElement, tree, thenStore, elseStore);

    // For String.startsWith(String) and String.endsWith(String), refine the type of
    // argument.length() to be @LTEqLengthOf(receiver) in the then-branch.
    if (methodElement.equals(startsWithMethod) || methodElement.equals(endsWithMethod)) {

      Node receiverNode = n.getTarget().getReceiver();
      Node argumentNode = n.getArgument(0);

      JavaExpression receiverExpr = JavaExpression.fromNode(receiverNode);
      JavaExpression argumentExpr = JavaExpression.fromNode(argumentNode);

      // The refinement names the receiver and the argument, so it is valid only if each evaluation
      // of the receiver yields a string of the same length, and likewise for the argument.  For
      // example, two calls to `next()` might return strings of different lengths.
      if (!receiverExpr.containsUnknown()
          && !argumentExpr.containsUnknown()
          && hasDeterministicValue(receiverExpr)
          && argumentExpr.isDeterministic(atypeFactory)) {
        // Create @LTEqLengthOf(receiver).
        // LTLengthOf with offset=0 means "< length", so offset=-1 means "<= length".
        String receiverString = receiverExpr.toString();
        LessThanLengthOf lteqReceiver =
            (LessThanLengthOf) UBQualifier.createUBQualifier(receiverString, "-1");

        // Create a MethodCall expression for argument.length().
        MethodCall argLengthExpr =
            new MethodCall(intTM, stringLengthMethod, argumentExpr, Collections.emptyList());

        // Insert the refined type into thenStore when the expression is insertable.
        if (CFAbstractStore.canInsertJavaExpression(argLengthExpr)) {
          AnnotationMirror anno = atypeFactory.convertUBQualifierToAnnotation(lteqReceiver);
          thenStore.insertValue(argLengthExpr, anno);
        }
      }
    }
  }

  /**
   * Returns true if each evaluation of {@code expr} yields an equal value, though not necessarily
   * the same object. For example, each evaluation of {@code s.trim()} yields an equal string, but
   * {@code s.trim()} is not deterministic, because {@code trim()} can return a new string each
   * time. This method is conservative: it returns false for some expressions that do yield equal
   * values.
   *
   * @param expr an expression
   * @return true if each evaluation of {@code expr} yields an equal value; false if it might not
   */
  private boolean hasDeterministicValue(JavaExpression expr) {
    // A statically executable method computes its result from the values of its receiver and
    // arguments.  A deterministic method might depend on the identity of its receiver and
    // arguments, so this method does not recurse into the call of a deterministic method.
    if (expr instanceof MethodCall methodCall
        && atypeFactory.getDeclAnnotation(methodCall.getElement(), StaticallyExecutable.class)
            != null) {
      return hasDeterministicValue(methodCall.getReceiver())
          && methodCall.getArguments().stream().allMatch(this::hasDeterministicValue);
    }
    return expr.isDeterministic(atypeFactory);
  }

  /**
   * Returns the UBQualifier for a node, with additional refinement useful specifically for integer
   * addition, based on the information from subcheckers of the Index Checker.
   *
   * @param n the node
   * @param in dataflow analysis transfer input
   * @return the UBQualifier for {@code n}
   */
  private UBQualifier getUBQualifierForAddition(Node n, TransferInput<CFValue, CFStore> in) {

    // The method combines the qualifier returned by getUBQualifier with a qualifier created
    // from a SubstringIndexFor annotation, if such annotation is present and the index is known
    // to be non-negative.

    UBQualifier ubQualifier = getUBQualifier(n, in);
    Tree nodeTree = n.getTree();
    // Annotation from the Substring Index hierarchy
    AnnotatedTypeMirror substringIndexType =
        atypeFactory.getSubstringIndexAnnotatedTypeFactory().getAnnotatedType(nodeTree);
    AnnotationMirror substringIndexAnno =
        substringIndexType.getPrimaryAnnotation(SubstringIndexFor.class);
    // Annotation from the Lower bound hierarchy
    AnnotatedTypeMirror lowerBoundType =
        atypeFactory.getLowerBoundAnnotatedTypeFactory().getAnnotatedType(nodeTree);
    // If the index has an SubstringIndexFor annotation and at the same time is non-negative,
    // convert the SubstringIndexFor annotation to a upper bound qualifier.
    if (substringIndexAnno != null
        && (lowerBoundType.hasPrimaryAnnotation(NonNegative.class)
            || lowerBoundType.hasPrimaryAnnotation(Positive.class))) {
      UBQualifier substringIndexQualifier =
          UBQualifier.createUBQualifier(
              substringIndexAnno, (UpperBoundChecker) atypeFactory.getChecker());
      ubQualifier = ubQualifier.combineFacts(substringIndexQualifier);
    }
    return ubQualifier;
  }

  /**
   * Inserts {@code qual} into {@code store} as the qualifier of {@code expr}. The store usually
   * keeps the more specific of {@code qual} and the qualifier that it already has for {@code expr},
   * and it keeps the qualifier that it already has if the two are incomparable.
   *
   * <p>However, if the qualifier that the store has is a {@link LessThanLengthOf}, then this method
   * combines it with {@code qual}. Otherwise, the store would discard {@code qual} if the two are
   * incomparable, as {@code @LTLengthOf("b")} and {@code @LTEqLengthOf("a")} are.
   *
   * <p>Also, if the qualifier that the store has is a literal qualifier and {@code qual} is a
   * {@link LessThanLengthOf} or polymorphic qualifier that is not its supertype, as {@link
   * UBQualifier#combineFacts} can return, then this method replaces the literal qualifier by {@code
   * qual}. Otherwise, the store would keep the literal qualifier. Then, the least upper bound of
   * the literal qualifier and the {@link LessThanLengthOf} qualifier at a later merge point, such
   * as the head of a loop that starts at the literal, would be {@code @UpperBoundUnknown}. Also, an
   * expression that equals a {@code @PolyUpperBound} expression would not be polymorphic. The
   * Constant Value Checker retains the exact value.
   *
   * @param store a store, which this method side-effects
   * @param expr an expression whose qualifier to set
   * @param qual the refined qualifier of {@code expr}
   */
  private void insertRefinedQualifier(CFStore store, JavaExpression expr, UBQualifier qual) {
    AnnotationMirror anno = atypeFactory.convertUBQualifierToAnnotation(qual);
    if ((qual.isLessThanLengthQualifier() || qual.isPoly())
        && CFAbstractStore.canInsertJavaExpression(expr)) {
      UBQualifier oldQual =
          getUBQualifier(analysis.getTypeFactory().getQualifierHierarchy(), store.getValue(expr));
      if (oldQual.isLiteral() && !oldQual.isSubtype(qual)) {
        store.replaceValue(expr, anno);
        return;
      }
      if (oldQual.isLessThanLengthQualifier()) {
        anno = atypeFactory.convertUBQualifierToAnnotation(oldQual.combineFacts(qual));
      }
    }
    store.insertValue(expr, anno);
  }

  /**
   * Inserts {@code qual} into {@code store}, as {@link #insertRefinedQualifier} does, for each
   * expression that has the value of {@code node} when the comparison that contains {@code node}
   * completes, or when {@link #arrayDimensionAssignment} completes if it is non-null (see {@link
   * #nodesWithValueWhenRefined}).
   *
   * @param store a store, which this method side-effects
   * @param node a node in an operand of a comparison
   * @param qual the refined qualifier of each expression that has the value of {@code node}
   */
  private void insertRefinedQualifierForComparedNode(CFStore store, Node node, UBQualifier qual) {
    for (Node internal : nodesWithValueWhenRefined(assignmentThroughExactWidening(node))) {
      insertRefinedQualifier(store, JavaExpression.fromNode(internal), qual);
    }
  }

  /**
   * Returns the assignment that {@code node} converts without changing its value, if {@code node}
   * is a widening conversion of an assignment that does not round it (see {@link
   * #wideningMightRound}), possibly through several such conversions. Otherwise returns {@code
   * node}. For example, in {@code limit > (f = x)} for a {@code double} {@code limit} and {@code
   * float}s {@code f} and {@code x}, the comparison converts {@code f = x} to {@code double}. The
   * expression for the conversion cannot represent the assignment, but the sides of the assignment,
   * {@code f} and {@code x}, have the value of the conversion (see {@link #nodesWithValueOf}).
   *
   * <p>The caller must check separately whether the bound of an operand might describe a value from
   * before rounding, as for a {@code float} that was converted from an {@code int}: this method
   * does not.
   *
   * @param node a node in an operand of a comparison
   * @return the assignment that {@code node} converts exactly, or {@code node}
   */
  private static Node assignmentThroughExactWidening(Node node) {
    Node current = node;
    while (current instanceof WideningConversionNode widening && !wideningMightRound(widening)) {
      current = widening.getOperand();
    }
    return current instanceof AssignmentNode ? current : node;
  }

  /**
   * Returns true if the given widening conversion might change the value of its operand: that is,
   * if it converts an {@code int} or {@code long} to {@code float}, or a {@code long} to {@code
   * double} (JLS 5.1.2).
   *
   * @param widening a widening conversion
   * @return true if {@code widening} might round its operand
   */
  private static boolean wideningMightRound(WideningConversionNode widening) {
    TypeKind from = widening.getOperand().getType().getKind();
    TypeKind to = widening.getType().getKind();
    return (to == TypeKind.FLOAT && (from == TypeKind.INT || from == TypeKind.LONG))
        || (to == TypeKind.DOUBLE && from == TypeKind.LONG);
  }

  /**
   * Returns the nodes that have the value of the given node when the refinements that this transfer
   * function is making hold: when {@link #arrayDimensionAssignment} completes if it is non-null
   * (see {@link #nodesWithValueOfWhenAssignmentCompletes}), and otherwise when the comparison that
   * contains the node completes (see {@link #nodesWithValueOf}).
   *
   * @param node a node in an operand of a comparison, or in the right-hand side of {@link
   *     #arrayDimensionAssignment} if it is non-null
   * @return the nodes that have the value of {@code node} when the refinements hold
   */
  private List<Node> nodesWithValueWhenRefined(Node node) {
    return arrayDimensionAssignment == null
        ? nodesWithValueOf(node)
        : nodesWithValueOfWhenAssignmentCompletes(node, arrayDimensionAssignment);
  }

  /**
   * Returns the UBQualifier for node. It does this by finding a {@link CFValue} for node. First it
   * checks the store in the transfer input. If one isn't there, the analysis is checked. If the
   * UNKNOWN qualifier is returned, then the AnnotatedTypeMirror from the type factory is used.
   *
   * @param n node
   * @param in transfer input
   * @return the UBQualifier for node
   */
  private UBQualifier getUBQualifier(Node n, TransferInput<CFValue, CFStore> in) {
    QualifierHierarchy hierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    JavaExpression je = JavaExpression.fromNode(n);
    CFValue value = null;
    if (CFAbstractStore.canInsertJavaExpression(je)) {
      value = in.getRegularStore().getValue(je);
    }
    if (value == null) {
      value = analysis.getValue(n);
    }
    UBQualifier qualifier = getUBQualifier(hierarchy, value);
    Tree tree = n.getTree();
    if (qualifier.isUnknown() && tree != null) {
      // The qualifier from the store or analysis might be UNKNOWN if there was some error.
      // For example,
      //   @LTLength("a") int i = 4;  // error
      // The type of i in the store is @UpperBoundUnknown, but the type of i as computed by
      // the type factory is @LTLength("a"), so use that type.
      CFValue valueFromFactory = getValueFromFactory(tree, n);
      qualifier = getUBQualifier(hierarchy, valueFromFactory);
    }
    return qualifier;
  }

  /**
   * Returns the UBQualifier of the value that the given node had when it was evaluated. This is
   * like {@link #getUBQualifier(Node, TransferInput)}, but if the node might have a different value
   * when the comparison that contains it completes (see {@link #nodesWithValueOf}), then this
   * method does not use the store in the transfer input, which describes the value at that point.
   *
   * @param n a node in an operand of a comparison
   * @param in transfer input for the comparison
   * @return the UBQualifier of the value of {@code n} when it was evaluated
   */
  private UBQualifier getUBQualifierWhenEvaluated(Node n, TransferInput<CFValue, CFStore> in) {
    if (nodesWithValueOf(n).contains(n)) {
      return getUBQualifier(n, in);
    }
    QualifierHierarchy hierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    UBQualifier qualifier = getUBQualifier(hierarchy, analysis.getValue(n));
    Tree tree = n.getTree();
    if (qualifier.isUnknown() && tree != null) {
      return getUBQualifier(hierarchy, getValueFromFactory(tree, n));
    }
    return qualifier;
  }

  /**
   * Returns the upper bound qualifier of {@code value}, or {@link
   * UpperBoundUnknownQualifier#UNKNOWN} if {@code value} is null or has no annotation in the Upper
   * Bound hierarchy.
   *
   * @param hierarchy the qualifier hierarchy of the Upper Bound Checker
   * @param value an abstract value, or null
   * @return the upper bound qualifier of {@code value}
   */
  private UBQualifier getUBQualifier(QualifierHierarchy hierarchy, @Nullable CFValue value) {
    if (value == null) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    AnnotationMirrorSet set = value.getAnnotations();
    AnnotationMirror anno = hierarchy.findAnnotationInHierarchy(set, atypeFactory.UNKNOWN);
    if (anno == null) {
      return UpperBoundUnknownQualifier.UNKNOWN;
    }
    return UBQualifier.createUBQualifier(anno, (UpperBoundChecker) atypeFactory.getChecker());
  }

  private TransferResult<CFValue, CFStore> createTransferResult(
      Node n, TransferInput<CFValue, CFStore> in, UBQualifier qualifier) {
    AnnotationMirror newAnno = atypeFactory.convertUBQualifierToAnnotation(qualifier);
    return createTransferResult(newAnno, n.getType(), in);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitCase(
      CaseNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitCase(n, in);
    // Refines subtrahend in the switch expression
    // TODO: This cannot be done in strengthenAnnotationOfEqualTo, because that does not provide
    // transfer input.
    List<Node> caseNodes = n.getCaseOperands();
    // For a case with several labels, as in `case 0, 1`, the then store holds if any label matches.
    // Refining it by each label would combine the refinements as if every label matched.
    if (caseNodes.size() != 1) {
      return result;
    }
    AssignmentNode assign = n.getSwitchOperand();
    Node switchNode = assign.getExpression();
    Node caseNode = caseNodes.get(0);
    refineSubtrahendWithOffset(
        switchNode,
        caseNode,
        false,
        in,
        result.getThenStore(),
        mightNameVariableAssignedIn(switchNode, caseNode));
    return result;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitIntegerLiteral(
      IntegerLiteralNode n, TransferInput<CFValue, CFStore> pi) {
    TransferResult<CFValue, CFStore> result = super.visitIntegerLiteral(n, pi);

    int intValue = n.getValue();
    AnnotationMirror newAnno;
    switch (intValue) {
      case 0 -> newAnno = atypeFactory.ZERO;
      case -1 -> newAnno = atypeFactory.NEGATIVEONE;
      default -> {
        return result;
      }
    }
    CFValue c = new CFValue(analysis, AnnotationMirrorSet.singleton(newAnno), intTM);
    return new RegularTransferResult<>(c, result.getRegularStore());
  }
}
