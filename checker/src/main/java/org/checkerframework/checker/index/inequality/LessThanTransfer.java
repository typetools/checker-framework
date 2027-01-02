package org.checkerframework.checker.index.inequality;

import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.index.IndexAbstractTransfer;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionParseUtil;
import org.checkerframework.dataflow.expression.ValueLiteral;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/**
 * Implements 3 refinement rules:
 *
 * <ul>
 *   <li>1. if left &gt; right, right has type {@code @LessThan("left")}
 *   <li>2. if left &ge; right, right has type {@code @LessThan("left + 1")}, unless the comparison
 *       is a floating-point comparison (see {@link #isFloatingPointComparison})
 *   <li>3. if {@code 0 < right}, {@code left - right} has type {@code @LessThan("left")}
 * </ul>
 *
 * These are implemented generally, so they also apply to e.g., &lt; and &le; comparisons.
 */
public class LessThanTransfer extends IndexAbstractTransfer {

  public LessThanTransfer(CFAnalysis analysis) {
    super(analysis);
  }

  /** Case 1. */
  @Override
  protected void refineGT(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    // left > right so right < left
    // Refine right to @LessThan("left")
    JavaExpression leftJe = JavaExpression.fromNode(left);
    LessThanAnnotatedTypeFactory factory = (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
    // If evaluating `right` might change the value of `left`, as in `i > (i = 0)`, then the
    // comparison says nothing about the current value of `left`.  If `left` is not deterministic,
    // as for a call to a nondeterministic method `choose()`, then a later evaluation of it might
    // yield a different value than the one that was compared.
    if (leftJe != null
        && !leftJe.isAssignableByOtherCode()
        && leftJe.isDeterministic(factory)
        && !mayBeChangedByLaterOperand(left)) {
      if (isDoubleOrFloatLiteral(leftJe)) {
        return;
      }
      List<String> lessThanExpressions = lessThanExpressionsWhenComparisonCompletes(right, left);
      if (lessThanExpressions == null) {
        // right is already bottom, nothing to refine.
        return;
      }
      String leftString = leftJe.toString();
      if (!lessThanExpressions.contains(leftString)) {
        if (comparesOldValue(left, leftJe, right)) {
          // The comparison is about the old value of a variable.  If `right` is an assignment, the
          // insertion below handles it:  it omits each side whose value might have changed.
          return;
        }
        lessThanExpressions = CollectionsP.append(lessThanExpressions, leftString);
        AnnotationMirror refinedRightAnno = factory.createLessThanQualifier(lessThanExpressions);
        if (isDoubleComparison(left, right) && mightBeRoundedToFloat(right)) {
          insertValueForUnroundedNodes(store, right, refinedRightAnno);
        } else {
          insertValueForComparedNode(store, right, refinedRightAnno);
        }
      }
    }
  }

  /** Case 2. */
  @Override
  protected void refineGTE(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    // left >= right so right is less than left
    // Refine right to @LessThan("left + 1")
    if (isFloatingPointComparison(left, right)) {
      return;
    }
    JavaExpression leftJe = JavaExpression.fromNode(left);
    LessThanAnnotatedTypeFactory factory = (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
    // As in refineGT, `left` must still have the compared value after the comparison.
    if (leftJe != null
        && !leftJe.isAssignableByOtherCode()
        && leftJe.isDeterministic(factory)
        && !mayBeChangedByLaterOperand(left)) {
      if (isDoubleOrFloatLiteral(leftJe)) {
        return;
      }
      List<String> lessThanExpressions = lessThanExpressionsWhenComparisonCompletes(right, left);
      if (lessThanExpressions == null) {
        // right is already bottom, nothing to refine.
        return;
      }
      String leftIncremented = incrementedExpression(leftJe);
      if (!lessThanExpressions.contains(leftIncremented)) {
        if (comparesOldValue(left, leftJe, right)) {
          // The comparison is about the old value of a variable, as in refineGT.
          return;
        }
        lessThanExpressions = CollectionsP.append(lessThanExpressions, leftIncremented);
        AnnotationMirror refinedRightAnno = factory.createLessThanQualifier(lessThanExpressions);
        insertValueForComparedNode(store, right, refinedRightAnno);
      }
    }
  }

  /**
   * Returns true if a comparison of {@code left} and {@code right} might be about the old value of
   * a variable that {@code left} or {@code right} names, because an operand reassigns the variable
   * after the comparison reads it (see {@link #mightBeReassignedAfterRead(JavaExpression, Node,
   * Node)}). If {@code right} is an assignment, this method does not check the names of its sides,
   * because {@link #nodesWithValueOf} omits each side that does not have the compared value when
   * the comparison completes.
   *
   * @param left the greater operand of a comparison
   * @param leftJe the Java expression for {@code left}
   * @param right the lesser operand of the comparison
   * @return true if the comparison might be about the old value of a variable
   */
  private boolean comparesOldValue(Node left, JavaExpression leftJe, Node right) {
    return mightBeReassignedAfterRead(leftJe, left, right)
        || (!(right instanceof AssignmentNode)
            && mightBeReassignedAfterRead(JavaExpression.fromNode(right), right, left));
  }

  /** Case 3. */
  @Override
  public TransferResult<CFValue, CFStore> visitNumericalSubtraction(
      NumericalSubtractionNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitNumericalSubtraction(n, in);
    LessThanAnnotatedTypeFactory factory = (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
    JavaExpression leftJe = JavaExpression.fromNode(n.getLeftOperand());
    if (leftJe != null && !leftJe.isAssignableByOtherCode()) {
      ValueAnnotatedTypeFactory valueFactory = factory.getValueAnnotatedTypeFactory();
      Long right = ValueCheckerUtils.getMinValue(n.getRightOperand().getTree(), valueFactory);
      if (right != null && 0 < right) {
        // left - right < left iff 0 < right
        List<String> expressions = getLessThanExpressions(n.getLeftOperand());
        if (!isDoubleOrFloatLiteral(leftJe)) {
          if (expressions == null) {
            expressions = Collections.singletonList(leftJe.toString());
          } else {
            expressions = CollectionsP.append(expressions, leftJe.toString());
          }
        }
        AnnotationMirror refine = factory.createLessThanQualifier(expressions);
        return recreateTransferResult(refine, result);
      }
    }
    return result;
  }

  /**
   * Inserts the given annotation for each floating-point expression that has the value of {@code
   * node} when the comparison that contains {@code node} completes. {@code node} is an operand of a
   * {@code double} comparison whose value might have been rounded to a {@code float} (see {@link
   * #mightBeRoundedToFloat}). The comparison does not imply the fact for an expression whose value
   * was rounded to a {@code float} to compute the value of {@code node}: the other operand is not
   * rounded to a {@code float}. If the {@code double} {@code limit} is 33554432.5 and the {@code
   * int} {@code n} is 33554433, then {@code limit > (f = n)} is true, because {@code f} is
   * 33554432.0f, but {@code n} is not less than {@code limit}. A floating-point expression has the
   * compared value: converting a {@code float} to a {@code double} is exact, and a {@code double}
   * expression that {@link #nodesWithValueOf} returns, such as {@code d} in {@code limit > (d =
   * f)}, holds the value after the rounding. Java converts a {@code double} to a {@code float}
   * implicitly only in a compound assignment such as {@code f += d}, and {@link #nodesWithValueOf}
   * omits its right-hand side {@code f + d}, which reads {@code f}.
   *
   * @param store the store to modify
   * @param node an operand of a {@code double} comparison whose value might have been rounded to a
   *     {@code float}
   * @param anno the annotation to insert
   */
  private void insertValueForUnroundedNodes(CFStore store, Node node, AnnotationMirror anno) {
    for (Node internal : nodesWithValueOf(node)) {
      JavaExpression expr = JavaExpression.fromNode(internal);
      if (TypesUtils.isFloatingPoint(expr.getType())) {
        store.insertValue(expr, anno);
      }
    }
  }

  /**
   * Returns the expressions that {@code node} is less than, except those whose value might change
   * after the value of {@code node} is computed and before the comparison that contains {@code
   * node} completes. For example, if {@code x} is {@code @LessThan("bound")}, then the result for
   * {@code (bound = x)} omits {@code "bound"}, because after the assignment {@code x} equals {@code
   * bound}.
   *
   * <p>This method uses the value of {@code node}, rather than the annotation that {@link
   * org.checkerframework.checker.index.IndexRefinementInfo} gives for it, because the latter is the
   * top annotation if any of the expressions might be stale.
   *
   * @param node an operand of a comparison
   * @param other the other operand of the comparison
   * @return the expressions that {@code node} is still less than when the comparison completes, or
   *     null if the type of {@code node} is bottom
   */
  private @Nullable List<String> lessThanExpressionsWhenComparisonCompletes(Node node, Node other) {
    List<String> expressions = getLessThanExpressions(node);
    if (expressions == null) {
      return null;
    }
    Predicate<AnnotationMirror> changed = annotationChangedBeforeComparisonCompletes(node);
    LessThanAnnotatedTypeFactory factory = (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
    List<String> result = new ArrayList<>(expressions.size());
    for (String expression : expressions) {
      if (mightBeReassignedAfterRead(expression, node, other)) {
        continue;
      }
      if (changed == null
          || !changed.test(
              factory.createLessThanQualifier(Collections.singletonList(expression)))) {
        result.add(expression);
      }
    }
    return result;
  }

  /**
   * Returns {@code value} with each expression that might name {@code variable} removed from its
   * {@code @LessThan} annotation. For example, for the assignment {@code i = i - 1}, if the value
   * of {@code i - 1} is {@code @LessThan({"end", "i"})}, then this method returns
   * {@code @LessThan("end")}, which {@link #processCommonAssignment} stores as {@code i}'s value
   * after the assignment.
   */
  @Override
  protected @Nullable CFValue valueNotNaming(
      CFValue value, @Nullable VariableElement variable, @Nullable TreePath path) {
    LessThanAnnotatedTypeFactory factory = (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
    AnnotationMirror anno =
        factory
            .getQualifierHierarchy()
            .findAnnotationInHierarchy(value.getAnnotations(), factory.LESS_THAN_UNKNOWN);
    if (anno == null) {
      return null;
    }
    List<String> expressions = factory.getLessThanExpressions(anno);
    if (expressions == null) {
      return null;
    }
    DependentTypesHelper dependentTypesHelper = factory.getDependentTypesHelper();
    List<String> kept = new ArrayList<>(expressions.size());
    for (String expression : expressions) {
      if (!dependentTypesHelper.mightName(expression, variable, path)) {
        kept.add(expression);
      }
    }
    return analysis.createSingleAnnotationValue(
        factory.createLessThanQualifier(kept), value.getUnderlyingType());
  }

  /**
   * {@inheritDoc}
   *
   * <p>If the operand is a subtraction whose narrowed result might wrap around, as in {@code --c}
   * for a {@code char c}, then the result is {@code @LessThanUnknown}, because a result that wraps
   * around to a large value is not less than the minuend.
   */
  @Override
  public TransferResult<CFValue, CFStore> visitNarrowingConversion(
      NarrowingConversionNode n, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitNarrowingConversion(n, in);
    LessThanAnnotatedTypeFactory factory = (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
    if (narrowedSubtractionMightWrap(n, factory.getValueAnnotatedTypeFactory())) {
      result.setResultValue(
          analysis.createSingleAnnotationValue(factory.LESS_THAN_UNKNOWN, n.getType()));
    }
    return result;
  }

  /**
   * Returns the expressions that {@code node} is less than.
   *
   * @param node a CFG node
   * @return the expressions that {@code node} is less than
   */
  private List<String> getLessThanExpressions(Node node) {
    AnnotationMirrorSet s = analysis.getValue(node).getAnnotations();
    if (s != null && !s.isEmpty()) {
      LessThanAnnotatedTypeFactory factory =
          (LessThanAnnotatedTypeFactory) analysis.getTypeFactory();
      return factory.getLessThanExpressions(
          factory.getQualifierHierarchy().findAnnotationInHierarchy(s, factory.LESS_THAN_UNKNOWN));
    } else {
      return Collections.emptyList();
    }
  }

  /**
   * Returns true if {@code expr} is a double or float literal, which can't be parsed by {@link
   * JavaExpressionParseUtil}.
   */
  private boolean isDoubleOrFloatLiteral(JavaExpression expr) {
    if (expr instanceof ValueLiteral) {
      return expr.getType().getKind() == TypeKind.DOUBLE
          || expr.getType().getKind() == TypeKind.FLOAT;
    } else {
      return false;
    }
  }

  /**
   * Returns the string representation of {@code expr + 1}.
   *
   * @param expr a JavaExpression
   * @return the string representation of {@code expr + 1}
   */
  private String incrementedExpression(JavaExpression expr) {
    expr = ValueCheckerUtils.optimize(expr, analysis.getTypeFactory());
    if (expr instanceof ValueLiteral literal) {
      if (literal.getValue() instanceof Number) {
        long longLiteral = ((Number) literal.getValue()).longValue();
        if (longLiteral != Long.MAX_VALUE) {
          return (longLiteral + 1) + "L";
        }
      }
    }

    // Could do more optimization to merge with a literal at end of `exprString`.  Is that
    // needed?
    return expr + " + 1";
  }
}
