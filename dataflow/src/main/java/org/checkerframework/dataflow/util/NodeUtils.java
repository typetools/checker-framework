package org.checkerframework.dataflow.util;

import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.tree.JCTree;
import java.util.List;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.cfg.node.BinaryOperationNode;
import org.checkerframework.dataflow.cfg.node.BitwiseAndNode;
import org.checkerframework.dataflow.cfg.node.BitwiseOrNode;
import org.checkerframework.dataflow.cfg.node.BitwiseXorNode;
import org.checkerframework.dataflow.cfg.node.BooleanLiteralNode;
import org.checkerframework.dataflow.cfg.node.ConditionalAndNode;
import org.checkerframework.dataflow.cfg.node.ConditionalNotNode;
import org.checkerframework.dataflow.cfg.node.ConditionalOrNode;
import org.checkerframework.dataflow.cfg.node.EqualToNode;
import org.checkerframework.dataflow.cfg.node.FieldAccessNode;
import org.checkerframework.dataflow.cfg.node.MethodInvocationNode;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.cfg.node.NotEqualNode;
import org.checkerframework.dataflow.cfg.node.TypeCastNode;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/** A utility class to operate on a given {@link Node}. */
public final class NodeUtils {

  /** Do not instantiate. */
  private NodeUtils() {
    throw new Error("Do not instantiate");
  }

  /**
   * Returns true iff {@code node} corresponds to a boolean typed expression (either the primitive
   * type {@code boolean}, or class type {@link java.lang.Boolean}).
   *
   * @return true iff {@code node} corresponds to a boolean typed expression (either the primitive
   *     type {@code boolean}, or class type {@link java.lang.Boolean})
   */
  public static boolean isBooleanTypeNode(Node node) {

    if (node instanceof ConditionalOrNode) {
      return true;
    }

    // not all nodes have an associated tree, but those are all not of a boolean type.
    Tree tree = node.getTree();
    if (tree == null) {
      return false;
    }

    Type type = ((JCTree) tree).type;
    if (TypesUtils.isBooleanType(type)) {
      return true;
    }

    return false;
  }

  /**
   * Returns true iff {@code node} is a {@link FieldAccessNode} that is an access to an array's
   * length.
   *
   * @return true iff {@code node} is a {@link FieldAccessNode} that is an access to an array's
   *     length
   */
  public static boolean isArrayLengthFieldAccess(Node node) {
    if (!(node instanceof FieldAccessNode fieldAccess)) {
      return false;
    }
    return fieldAccess.getFieldName().equals("length")
        && fieldAccess.getReceiver().getType().getKind() == TypeKind.ARRAY;
  }

  /**
   * Returns true if {@code node} is an invocation of the given method.
   *
   * @param node a node, not necessarily a method invocation
   * @param method a method
   * @param env a processing environment
   * @return true if {@code node} is an invocation of the given method
   */
  public static boolean isMethodInvocation(
      Node node, ExecutableElement method, ProcessingEnvironment env) {
    if (!(node instanceof MethodInvocationNode methodInvocationNode)) {
      return false;
    }
    ExecutableElement invoked = methodInvocationNode.getTarget().getMethod();
    return ElementUtils.isMethod(invoked, method, env);
  }

  /**
   * Returns true iff {@code node} is an invocation of one of the given methods.
   *
   * @param node a node, not necessarily a method invocation
   * @param methods a list of methods
   * @param env a processing environment
   * @return true if {@code node} is an invocation of one of the given methods
   */
  public static boolean isMethodInvocation(
      Node node, List<ExecutableElement> methods, ProcessingEnvironment env) {
    if (!(node instanceof MethodInvocationNode methodInvocationNode)) {
      return false;
    }
    ExecutableElement invoked = methodInvocationNode.getTarget().getMethod();
    return CollectionsP.anyMatch(methods, method -> ElementUtils.isMethod(invoked, method, env));
  }

  /**
   * Returns true if the given node statically evaluates to {@code value} and has no side effects.
   *
   * @param n a node
   * @param value the boolean value that the node is tested against
   * @return true if the node is equivalent to a literal with value {@code value}
   */
  public static boolean isConstantBoolean(Node n, boolean value) {
    Boolean constant = constantBooleanValue(n);
    return constant != null && constant == value;
  }

  /**
   * Returns the value of the given node if it statically evaluates to a boolean value and has no
   * side effects, as {@code !(boolean) true} does. Otherwise, returns null.
   *
   * @param n a node
   * @return the boolean value that the node is equivalent to, or null if the node is not equivalent
   *     to a boolean literal
   */
  public static @Nullable Boolean constantBooleanValue(Node n) {
    boolean negated = false;
    n = removeCasts(n);
    while (n instanceof ConditionalNotNode cnn) {
      negated = !negated;
      n = removeCasts(cnn.getOperand());
    }
    if (n instanceof BooleanLiteralNode bln) {
      return bln.getValue() != negated;
    } else if (n instanceof MethodInvocationNode min && isBooleanUnboxingCall(min)) {
      // An unboxing call has no side effects and equals its receiver.
      Boolean receiverValue = constantBooleanValue(min.getTarget().getReceiver());
      return receiverValue == null ? null : receiverValue != negated;
    } else {
      return null;
    }
  }

  /** Bit for the value {@code true} in the result of {@link #possibleBooleanValues}. */
  private static final int CAN_BE_TRUE = 1;

  /** Bit for the value {@code false} in the result of {@link #possibleBooleanValues}. */
  private static final int CAN_BE_FALSE = 2;

  /**
   * Returns true if the given boolean expression can evaluate to {@code value}. Returns false only
   * if the expression certainly does not evaluate to {@code value}. For example, {@code (b ^ true)
   * & false} cannot evaluate to true, whatever the value of {@code b}. The expression may be the
   * boxing conversion of a boolean expression, as for {@code return false;} in a method that
   * returns {@code Boolean}.
   *
   * @param n a node for a boolean expression, or for its boxing conversion
   * @param value a boolean value
   * @return true if {@code n} can evaluate to {@code value}
   */
  public static boolean canEvaluateTo(Node n, boolean value) {
    return (possibleBooleanValues(n) & (value ? CAN_BE_TRUE : CAN_BE_FALSE)) != 0;
  }

  /**
   * Returns the values that the given boolean expression can evaluate to, as a combination of
   * {@link #CAN_BE_TRUE} and {@link #CAN_BE_FALSE}. The result is conservative: it contains a value
   * unless the expression certainly does not evaluate to it.
   *
   * @param n a node for a boolean expression
   * @return the values that {@code n} can evaluate to
   */
  private static int possibleBooleanValues(Node n) {
    n = removeCasts(n);
    if (n instanceof ConditionalNotNode cnn) {
      int operandValues = possibleBooleanValues(cnn.getOperand());
      return ((operandValues & CAN_BE_TRUE) != 0 ? CAN_BE_FALSE : 0)
          | ((operandValues & CAN_BE_FALSE) != 0 ? CAN_BE_TRUE : 0);
    } else if (n instanceof BooleanLiteralNode bln) {
      return bln.getValue() ? CAN_BE_TRUE : CAN_BE_FALSE;
    } else if (n instanceof MethodInvocationNode min && isBooleanUnboxingCall(min)) {
      // An unboxing call equals its receiver.
      return possibleBooleanValues(min.getTarget().getReceiver());
    } else if (n instanceof MethodInvocationNode min && min.isBoxing()) {
      // A boxing conversion that the CFG builder inserted, as for `return false;` in a method that
      // returns `Boolean`, equals its argument.
      return possibleBooleanValues(min.getArgument(0));
    } else if (n instanceof BinaryOperationNode bon
        // An operator of another type, such as `==` on two boxed operands, which Java compares by
        // reference, is not handled.
        && bon.getLeftOperand().getType().getKind() == TypeKind.BOOLEAN
        && bon.getRightOperand().getType().getKind() == TypeKind.BOOLEAN) {
      int leftValues = possibleBooleanValues(bon.getLeftOperand());
      int rightValues = possibleBooleanValues(bon.getRightOperand());
      int result = 0;
      for (boolean left : new boolean[] {true, false}) {
        if ((leftValues & (left ? CAN_BE_TRUE : CAN_BE_FALSE)) == 0) {
          continue;
        }
        for (boolean right : new boolean[] {true, false}) {
          if ((rightValues & (right ? CAN_BE_TRUE : CAN_BE_FALSE)) == 0) {
            continue;
          }
          boolean opValue;
          if (bon instanceof BitwiseAndNode || bon instanceof ConditionalAndNode) {
            opValue = left && right;
          } else if (bon instanceof BitwiseOrNode || bon instanceof ConditionalOrNode) {
            opValue = left || right;
          } else if (bon instanceof BitwiseXorNode || bon instanceof NotEqualNode) {
            opValue = left != right;
          } else if (bon instanceof EqualToNode) {
            opValue = left == right;
          } else {
            return CAN_BE_TRUE | CAN_BE_FALSE;
          }
          result |= opValue ? CAN_BE_TRUE : CAN_BE_FALSE;
        }
      }
      return result;
    } else {
      return CAN_BE_TRUE | CAN_BE_FALSE;
    }
  }

  /**
   * Returns true if the given node is an unboxing call whose result is a {@code boolean}. That is
   * the case if {@link MethodInvocationNode#isUnboxing} says so and the call's type is {@code
   * boolean}, or if the node is a call to {@code Boolean.booleanValue()}, which a custom CFG might
   * create without marking it as an unboxing call. Another unboxing call, such as the {@code
   * intValue()} in {@code ((Integer) (Object) true).intValue()}, is not equivalent to its receiver
   * as a boolean.
   *
   * @param n a method invocation node
   * @return true if {@code n} is an unboxing call whose result is a {@code boolean}
   */
  private static boolean isBooleanUnboxingCall(MethodInvocationNode n) {
    if (n.isUnboxing() && n.getType().getKind() == TypeKind.BOOLEAN) {
      return true;
    }
    ExecutableElement method = n.getTarget().getMethod();
    return n.getArguments().isEmpty()
        && method.getSimpleName().contentEquals("booleanValue")
        && ((TypeElement) method.getEnclosingElement())
            .getQualifiedName()
            .contentEquals("java.lang.Boolean");
  }

  /**
   * Removes any {@link TypeCastNode}s wrapping a node, returning the operand nested within the type
   * casts.
   *
   * @param node a node
   * @return node, but with any surrounding typecasts removed
   */
  public static Node removeCasts(Node node) {
    while (node instanceof TypeCastNode) {
      node = ((TypeCastNode) node).getOperand();
    }
    return node;
  }
}
