package org.checkerframework.checker.index;

import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ParenthesizedTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreePath;
import java.util.function.Predicate;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.WideningConversionNode;
import org.checkerframework.dataflow.expression.ClassName;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/** A collection of utility functions used by several Index Checker subcheckers. */
public final class IndexUtil {

  /** Do not instantiate IndexUtil. */
  private IndexUtil() {
    throw new Error("Do not instantiate IndexUtil.");
  }

  /**
   * Returns true if the type is a sequence supported by this checker.
   *
   * @param type a type
   * @return true if the type is a sequence supported by this checker
   */
  public static boolean isSequenceType(TypeMirror type) {
    return type.getKind() == TypeKind.ARRAY || TypesUtils.isString(type);
  }

  /** Gets a sequence tree for a length access tree, or null if it is not a length access. */
  public static @Nullable ExpressionTree getLengthSequenceTree(
      Tree lengthTree, IndexMethodIdentifier imf, ProcessingEnvironment processingEnv) {
    if (TreeUtils.isArrayLengthAccess(lengthTree)) {
      return ((MemberSelectTree) lengthTree).getExpression();
    } else if (imf.isLengthOfMethodInvocation(lengthTree)) {
      return TreeUtils.getReceiverTree((MethodInvocationTree) lengthTree);
    }

    return null;
  }

  /**
   * Returns the variable that an assignment to {@code target} assigns: the local variable
   * (including a formal parameter) or the field. Returns null if {@code target} is neither, as for
   * an array element.
   *
   * @param target the Java expression for the left-hand side of an assignment
   * @return the variable that an assignment to {@code target} assigns, or null
   */
  public static @Nullable VariableElement assignedVariable(JavaExpression target) {
    if (target instanceof LocalVariable localVariable) {
      return localVariable.getElement();
    } else if (target instanceof FieldAccess fieldAccess) {
      return fieldAccess.getField();
    } else {
      return null;
    }
  }

  /**
   * Returns true if {@code target} denotes the same variable regardless of the values of variables:
   * it is a local variable, or a field whose receiver is {@code this}, {@code super}, or a class
   * name. Evaluating such an assignment target reads no variable, so reassigning a variable cannot
   * change which variable the target denotes.
   *
   * @param target the Java expression for the left-hand side of an assignment
   * @return true if {@code target} denotes the same variable regardless of the values of variables
   */
  public static boolean denotesFixedVariable(JavaExpression target) {
    return target instanceof LocalVariable
        || (target instanceof FieldAccess fieldAccess
            && (fieldAccess.getReceiver() instanceof ThisReference
                || fieldAccess.getReceiver() instanceof SuperReference
                || fieldAccess.getReceiver() instanceof ClassName));
  }

  /**
   * Returns true if {@code test} is true of an expression that selects which variable {@code
   * target} denotes: the receiver of a field access, or the array or the index of an array access.
   * For example, the assignment {@code boxes[holder.f.length].f = x} might change the variable that
   * its target denotes, if {@code holder} is {@code boxes[0]}: {@code test} is true of {@code
   * boxes[holder.f.length]} if it is true of expressions that might name the field {@code f}.
   *
   * <p>A receiver {@code this} or {@code super} always denotes the current object, so this method
   * returns false for a field access with such a receiver, without testing it.
   *
   * @param target the Java expression for the left-hand side of an assignment
   * @param test a test of Java expressions
   * @return true if {@code test} is true of an expression that selects which variable {@code
   *     target} denotes
   */
  public static boolean selectorMightName(JavaExpression target, Predicate<String> test) {
    if (target instanceof FieldAccess fieldAccess
        && (fieldAccess.getReceiver() instanceof ThisReference
            || fieldAccess.getReceiver() instanceof SuperReference)) {
      return false;
    }
    return DependentTypesHelper.selectors(target).stream()
        .anyMatch(selector -> test.test(selector.toString()));
  }

  /**
   * Returns true if {@code first} is evaluated before {@code second}: they represent the left and
   * the right operand, respectively, of the same binary operation. Returns false if they do not, or
   * if that cannot be determined. A transfer function can use this method to determine the order in
   * which the operands of a comparison are evaluated, because {@link
   * org.checkerframework.framework.flow.CFAbstractTransfer#strengthenAnnotationOfEqualTo} is called
   * with the operands in both orders.
   *
   * @param first a node
   * @param second a node
   * @param factory the type factory, which locates the trees of the nodes
   * @return true if {@code first} and {@code second} represent the left and the right operand of
   *     the same binary operation
   */
  @SuppressWarnings("interning:not.interned") // AST node comparison
  public static boolean isEvaluatedBefore(
      Node first, Node second, GenericAnnotatedTypeFactory<?, ?, ?, ?> factory) {
    Tree firstTree = operandTree(first, factory);
    Tree secondTree = operandTree(second, factory);
    if (firstTree == null || secondTree == null) {
      return false;
    }
    TreePath path = factory.getPath(firstTree);
    if (path == null) {
      return false;
    }
    TreePath parent = path.getParentPath();
    while (parent != null && parent.getLeaf() instanceof ParenthesizedTree) {
      parent = parent.getParentPath();
    }
    return parent != null
        && parent.getLeaf() instanceof BinaryTree binary
        && TreeUtils.withoutParens(binary.getLeftOperand()) == firstTree
        && TreeUtils.withoutParens(binary.getRightOperand()) == secondTree;
  }

  /**
   * Returns the tree of the source code expression whose value {@code node} represents, ignoring
   * the conversions that the control flow graph applies to an operand of a binary operation. The
   * tree of an unboxing conversion is a synthetic call such as {@code x.intValue()}, which does not
   * appear in the source code; for such a node, this method returns the tree for {@code x}.
   * Likewise, the value of a postfix increment such as {@code i++} is represented by a use of a
   * synthetic variable; for such a node, this method returns the tree for {@code i++}.
   *
   * @param node a node
   * @param factory a type factory, which locates the trees of synthetic variables
   * @return the tree of the expression that {@code node} converts, or the tree of {@code node} if
   *     it is not a conversion; null if there is no such tree
   */
  private static @Nullable Tree operandTree(
      Node node, GenericAnnotatedTypeFactory<?, ?, ?, ?> factory) {
    // Binary numeric promotion unboxes an operand and then widens it.
    while (node instanceof WideningConversionNode widening) {
      node = widening.getOperand();
    }
    if (node instanceof MethodInvocationNode invocation && invocation.isUnboxing()) {
      node = invocation.getTarget().getReceiver();
    }
    return factory.getDependentTypesHelper().sourceTree(node);
  }
}
