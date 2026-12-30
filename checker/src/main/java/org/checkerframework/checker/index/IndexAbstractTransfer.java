package org.checkerframework.checker.index;

import com.sun.source.tree.Tree;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueAnnotatedTypeFactory;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.AssignmentNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanNode;
import org.checkerframework.dataflow.cfg.node.GreaterThanOrEqualNode;
import org.checkerframework.dataflow.cfg.node.LessThanNode;
import org.checkerframework.dataflow.cfg.node.LessThanOrEqualNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.NarrowingConversionNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NumericalSubtractionNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * This class provides methods shared by the Index Checker's internal checkers in their transfer
 * functions. In particular, it provides a common framework for visiting comparison operators.
 */
@SuppressWarnings("ArgumentSelectionDefectChecker") // TODO: apply suggested error-prone fixes
public abstract class IndexAbstractTransfer extends CFTransfer {

  protected IndexAbstractTransfer(CFAnalysis analysis) {
    super(analysis);
  }

  @Override
  public TransferResult<CFValue, CFStore> visitGreaterThan(
      GreaterThanNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitGreaterThan(node, in);

    IndexRefinementInfo rfi = new IndexRefinementInfo(result, analysis, node);
    if (rfi.leftAnno == null || rfi.rightAnno == null) {
      return result;
    }
    // Refine the then branch.
    refineGT(rfi.left, rfi.leftAnno, rfi.right, rfi.rightAnno, rfi.thenStore, in);

    // Refine the else branch, which is the inverse of the then branch, unless an operand might be
    // NaN.
    if (!isFloatingPointComparison(rfi.left, rfi.right)) {
      refineGTE(rfi.right, rfi.rightAnno, rfi.left, rfi.leftAnno, rfi.elseStore, in);
    }

    return rfi.newResult;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitGreaterThanOrEqual(
      GreaterThanOrEqualNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitGreaterThanOrEqual(node, in);

    IndexRefinementInfo rfi = new IndexRefinementInfo(result, analysis, node);
    if (rfi.leftAnno == null || rfi.rightAnno == null) {
      return result;
    }

    // Refine the then branch.
    refineGTE(rfi.left, rfi.leftAnno, rfi.right, rfi.rightAnno, rfi.thenStore, in);

    // Refine the else branch, unless an operand might be NaN.
    if (!isFloatingPointComparison(rfi.left, rfi.right)) {
      refineGT(rfi.right, rfi.rightAnno, rfi.left, rfi.leftAnno, rfi.elseStore, in);
    }

    return rfi.newResult;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitLessThanOrEqual(
      LessThanOrEqualNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitLessThanOrEqual(node, in);

    IndexRefinementInfo rfi = new IndexRefinementInfo(result, analysis, node);
    if (rfi.leftAnno == null || rfi.rightAnno == null) {
      return result;
    }

    // Refine the then branch. A <= is just a flipped >=.
    refineGTE(rfi.right, rfi.rightAnno, rfi.left, rfi.leftAnno, rfi.thenStore, in);

    // Refine the else branch, unless an operand might be NaN.
    if (!isFloatingPointComparison(rfi.left, rfi.right)) {
      refineGT(rfi.left, rfi.leftAnno, rfi.right, rfi.rightAnno, rfi.elseStore, in);
    }
    return rfi.newResult;
  }

  @Override
  public TransferResult<CFValue, CFStore> visitLessThan(
      LessThanNode node, TransferInput<CFValue, CFStore> in) {
    TransferResult<CFValue, CFStore> result = super.visitLessThan(node, in);

    IndexRefinementInfo rfi = new IndexRefinementInfo(result, analysis, node);
    if (rfi.leftAnno == null || rfi.rightAnno == null) {
      return result;
    }

    // Refine the then branch. A < is just a flipped >.
    refineGT(rfi.right, rfi.rightAnno, rfi.left, rfi.leftAnno, rfi.thenStore, in);

    // Refine the else branch, unless an operand might be NaN.
    if (!isFloatingPointComparison(rfi.left, rfi.right)) {
      refineGTE(rfi.left, rfi.leftAnno, rfi.right, rfi.rightAnno, rfi.elseStore, in);
    }
    return rfi.newResult;
  }

  /**
   * Inserts the given annotation into the store for each expression that has the value of the given
   * node when the comparison that contains the node completes (see {@link #nodesWithValueOf}).
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison
   * @param anno the annotation to insert for each expression that has the value of {@code node}
   */
  protected void insertValueForComparedNode(CFStore store, Node node, AnnotationMirror anno) {
    for (Node internal : nodesWithValueOf(node)) {
      store.insertValue(JavaExpression.fromNode(internal), anno);
    }
  }

  /**
   * Returns true if the comparison of the given operands is a floating-point comparison: that is,
   * if an operand has a floating-point type, primitive or boxed. Such a comparison differs from an
   * integral comparison in two ways.
   *
   * <ul>
   *   <li>An operand of such a comparison might be NaN. Every comparison with NaN is false, so the
   *       else branch of such a comparison does not imply the inverse comparison: if {@code d} is
   *       NaN, then both {@code i > d} and {@code i <= d} are false.
   *   <li>The comparison converts an integral operand to a floating-point type, which might round
   *       it. If the {@code float} {@code f} is 16777216.0f and the {@code int} {@code i} is
   *       16777217, then {@code f >= i} is true, because {@code i} rounds to 16777216.0f, but
   *       {@code i < f + 1} is false. A strict comparison is not affected, because rounding is
   *       monotonic: if {@code f > i} is true, then so is {@code i < f}.
   * </ul>
   *
   * @param left the left operand of a numerical comparison
   * @param right the right operand of the comparison
   * @return true if the comparison of {@code left} and {@code right} is a floating-point comparison
   */
  protected static boolean isFloatingPointComparison(Node left, Node right) {
    return TypesUtils.isFloatingPoint(left.getType())
        || TypesUtils.isFloatingPoint(right.getType());
  }

  /**
   * Returns true if the comparison of the given operands is a {@code double} comparison: that is,
   * if an operand has type {@code double} or {@code Double}.
   *
   * @param left the left operand of a numerical comparison
   * @param right the right operand of the comparison
   * @return true if the comparison of {@code left} and {@code right} is a {@code double} comparison
   */
  protected static boolean isDoubleComparison(Node left, Node right) {
    return TypeKindUtils.primitiveOrBoxedToTypeKind(left.getType()) == TypeKind.DOUBLE
        || TypeKindUtils.primitiveOrBoxedToTypeKind(right.getType()) == TypeKind.DOUBLE;
  }

  /**
   * Returns true if the value of {@code operand}, an operand of a numerical comparison, might have
   * been rounded to a {@code float} before the comparison converts it to the type of the
   * comparison: that is, if {@code operand} has type {@code float} or {@code Float}, or if it is an
   * assignment, conversion, cast, or boxing or unboxing of a {@code double} and the value that it
   * assigns, converts, boxes, or unboxes might have been rounded to a {@code float}. For example,
   * the value of {@code d = (f = n)} for a {@code double} {@code d} and a {@code float} {@code f}
   * might have been rounded to a {@code float}, but the value of {@code d = i} for an {@code int}
   * {@code i} was not. The conversion that the comparison itself performs, such as that of {@code
   * a.length} in {@code f < a.length}, does not count: it converts both operands in the same
   * monotonic way.
   *
   * @param operand an operand of a numerical comparison
   * @return true if the value of {@code operand} might have been rounded to a {@code float} before
   *     the comparison
   */
  protected static boolean mightBeRoundedToFloat(Node operand) {
    Node node = operand;
    while (node instanceof WideningConversionNode widening) {
      node = widening.getOperand();
    }
    while (true) {
      if (TypeKindUtils.primitiveOrBoxedToTypeKind(node.getType()) == TypeKind.FLOAT) {
        return true;
      }
      if (node instanceof AssignmentNode assignment) {
        node = assignment.getExpression();
      } else if (node instanceof WideningConversionNode widening) {
        node = widening.getOperand();
      } else if (node instanceof NarrowingConversionNode narrowing) {
        node = narrowing.getOperand();
      } else if (node instanceof TypeCastNode cast) {
        node = cast.getOperand();
      } else if (node instanceof MethodInvocationNode invocation
          && isDoubleBoxingOrUnboxing(invocation)) {
        node = boxedOrUnboxedValue(invocation);
      } else {
        return false;
      }
    }
  }

  /**
   * Returns true if the given method invocation is a call to {@code Float.floatValue()} or {@code
   * Float.valueOf(float)}, which unbox or box a {@code float} without changing it.
   *
   * @param invocation a method invocation
   * @return true if {@code invocation} unboxes or boxes a {@code float}
   */
  protected static boolean isFloatBoxingOrUnboxing(MethodInvocationNode invocation) {
    return isBoxingOrUnboxing(invocation, "java.lang.Float", "floatValue", TypeKind.FLOAT);
  }

  /**
   * Returns true if the given method invocation is a call to {@code Double.doubleValue()} or {@code
   * Double.valueOf(double)}, which unbox or box a {@code double} without changing it.
   *
   * @param invocation a method invocation
   * @return true if {@code invocation} unboxes or boxes a {@code double}
   */
  protected static boolean isDoubleBoxingOrUnboxing(MethodInvocationNode invocation) {
    return isBoxingOrUnboxing(invocation, "java.lang.Double", "doubleValue", TypeKind.DOUBLE);
  }

  /**
   * Returns true if the given method invocation is a call to the unboxing method of the given boxed
   * class, such as {@code Float.floatValue()}, or to its {@code valueOf} method that boxes the
   * given primitive type, such as {@code Float.valueOf(float)}.
   *
   * @param invocation a method invocation
   * @param boxedClass the fully-qualified name of a boxed class, such as {@code "java.lang.Float"}
   * @param unboxingMethod the name of the unboxing method of {@code boxedClass}, such as {@code
   *     "floatValue"}
   * @param primitive the primitive type that {@code boxedClass} boxes, such as {@code FLOAT}
   * @return true if {@code invocation} unboxes or boxes a value of type {@code primitive}
   */
  private static boolean isBoxingOrUnboxing(
      MethodInvocationNode invocation,
      String boxedClass,
      String unboxingMethod,
      TypeKind primitive) {
    ExecutableElement method = invocation.getTarget().getMethod();
    TypeElement enclosingType = ElementUtils.enclosingTypeElement(method);
    if (enclosingType == null || !enclosingType.getQualifiedName().contentEquals(boxedClass)) {
      return false;
    }
    List<? extends VariableElement> parameters = method.getParameters();
    if (method.getSimpleName().contentEquals(unboxingMethod)) {
      return parameters.isEmpty();
    } else if (method.getSimpleName().contentEquals("valueOf")) {
      return parameters.size() == 1 && parameters.get(0).asType().getKind() == primitive;
    } else {
      return false;
    }
  }

  /**
   * Returns the value that the given boxing or unboxing call boxes or unboxes: its argument for a
   * call to {@code valueOf}, or its receiver for a call to an unboxing method.
   *
   * @param invocation a call that {@link #isFloatBoxingOrUnboxing} or {@link
   *     #isDoubleBoxingOrUnboxing} returns true for
   * @return the value that {@code invocation} boxes or unboxes
   */
  protected static Node boxedOrUnboxedValue(MethodInvocationNode invocation) {
    List<Node> arguments = invocation.getArguments();
    return arguments.isEmpty() ? invocation.getTarget().getReceiver() : arguments.get(0);
  }

  /**
   * Returns true if {@code n} narrows the result of a subtraction to {@code byte}, {@code short},
   * or {@code char}, and the narrowed result might wrap around to a large value. That is, the
   * minimum of the minuend (according to {@link #getMinValue}) minus the maximum of the subtrahend
   * (according to the Value Checker) might be less than the minimum value of the narrowed type, or
   * one of them is unknown. For example, the CFG represents {@code --c}, for a {@code char c}, as a
   * narrowing conversion of {@code c - 1}, which is 65535 if {@code c} is 0.
   *
   * @param n a narrowing conversion
   * @param valueFactory the Value Checker's type factory
   * @return true if {@code n} narrows the result of a subtraction, and the narrowed result might
   *     wrap around
   */
  protected boolean narrowedSubtractionMightWrap(
      NarrowingConversionNode n, ValueAnnotatedTypeFactory valueFactory) {
    if (!(n.getOperand() instanceof NumericalSubtractionNode subtraction)) {
      return false;
    }
    long minValue;
    switch (n.getType().getKind()) {
      case BYTE -> minValue = Byte.MIN_VALUE;
      case SHORT -> minValue = Short.MIN_VALUE;
      case CHAR -> minValue = Character.MIN_VALUE;
      default -> {
        return false;
      }
    }
    Long leftMin = getMinValue(subtraction.getLeftOperand(), valueFactory);
    Tree rightTree = subtraction.getRightOperand().getTree();
    Long rightMax =
        rightTree == null ? null : ValueCheckerUtils.getMaxValue(rightTree, valueFactory);
    if (leftMin == null || rightMax == null) {
      return true;
    }
    try {
      return Math.subtractExact(leftMin, rightMax) < minValue;
    } catch (ArithmeticException e) {
      return true;
    }
  }

  /**
   * Returns the minimum value of {@code node}, or null if it is unknown. This implementation uses
   * the Value Checker; an override can use other information too.
   *
   * @param node a node of numeric type
   * @param valueFactory the Value Checker's type factory
   * @return the minimum value of {@code node}, or null if it is unknown
   */
  protected @Nullable Long getMinValue(Node node, ValueAnnotatedTypeFactory valueFactory) {
    Tree tree = node.getTree();
    return tree == null ? null : ValueCheckerUtils.getMinValue(tree, valueFactory);
  }

  /**
   * Returns true if {@code operandJe}, the Java expression for {@code operand}, might name a
   * variable that is reassigned after {@code operand} reads it: a variable that {@code operand}
   * itself reassigns, or that {@code other} reassigns, unless {@code other} is evaluated before
   * {@code operand}. For example, in {@code i + j < (j = n)}, the right operand reassigns {@code j}
   * after the left operand reads it. But in {@code bound(a, i = start) > i}, the left operand
   * reassigns {@code i} before the right operand reads it, so {@code i} names the value that was
   * compared.
   *
   * <p>Do not call this method if {@code operand} is an assignment, possibly converted (see {@link
   * #isPossiblyConvertedAssignment}), which reassigns its own target before the comparison: use
   * {@link #nodesWithValueOf}, which determines which sides of the assignment have the compared
   * value afterward.
   *
   * @param operandJe the Java expression for {@code operand}
   * @param operand an operand of a comparison
   * @param other the other operand of the comparison
   * @return true if {@code operandJe} might name a variable that is reassigned after {@code
   *     operand} reads it
   */
  protected boolean mightBeReassignedAfterRead(JavaExpression operandJe, Node operand, Node other) {
    return mightBeReassignedAfterRead(operandJe.toString(), operand, other);
  }

  /**
   * Returns true if {@code expression}, which is the Java expression for {@code operand} or is in
   * an annotation of {@code operand}, might name a variable that is reassigned after {@code
   * operand} reads it or after the annotation is computed. See {@link
   * #mightBeReassignedAfterRead(JavaExpression, Node, Node)}.
   *
   * @param expression a Java expression
   * @param operand an operand of a comparison
   * @param other the other operand of the comparison
   * @return true if {@code expression} might name a variable that {@code operand} reassigns, or
   *     that {@code other} reassigns, unless {@code other} is evaluated before {@code operand}
   */
  protected boolean mightBeReassignedAfterRead(String expression, Node operand, Node other) {
    DependentTypesHelper dependentTypesHelper = analysis.getTypeFactory().getDependentTypesHelper();
    if (dependentTypesHelper.mightNameVariableAssignedIn(expression, operand)) {
      return true;
    }
    return !IndexUtil.isEvaluatedBefore(other, operand, analysis.getTypeFactory())
        && dependentTypesHelper.mightNameVariableAssignedIn(expression, other);
  }

  /**
   * Returns true if {@code operand} is an assignment, or is a widening conversion or a
   * value-preserving cast (see {@link #isValuePreservingCast}) of an assignment, possibly through
   * several of them. For example, returns true for {@code (long) (i = j)}. For such an operand,
   * {@link #nodesWithValueOf} omits each side of the assignment that does not have the compared
   * value when the comparison completes.
   *
   * @param operand an operand of a comparison, or a part of one
   * @return true if {@code operand} is an assignment, possibly converted
   */
  protected static boolean isPossiblyConvertedAssignment(Node operand) {
    Node node = operand;
    while (true) {
      if (node instanceof WideningConversionNode widening) {
        node = widening.getOperand();
      } else if (node instanceof TypeCastNode cast && isValuePreservingCast(cast)) {
        node = cast.getOperand();
      } else {
        return node instanceof AssignmentNode;
      }
    }
  }

  /**
   * Refines the given store, given that {@code left > right} holds in it.
   *
   * @param left the greater operand of a comparison
   * @param leftAnno the annotation on the type of {@code left}
   * @param right the lesser operand of the comparison
   * @param rightAnno the annotation on the type of {@code right}
   * @param store the store to refine, in which {@code left > right} holds
   * @param in the input to the transfer function for the comparison
   */
  protected abstract void refineGT(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in);

  /**
   * Refines the given store, given that {@code left >= right} holds in it.
   *
   * @param left the greater-or-equal operand of a comparison
   * @param leftAnno the annotation on the type of {@code left}
   * @param right the lesser-or-equal operand of the comparison
   * @param rightAnno the annotation on the type of {@code right}
   * @param store the store to refine, in which {@code left >= right} holds
   * @param in the input to the transfer function for the comparison
   */
  protected abstract void refineGTE(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in);
}
