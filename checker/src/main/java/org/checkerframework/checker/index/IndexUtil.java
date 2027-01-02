package org.checkerframework.checker.index;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.Tree;
import java.util.function.Predicate;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.SuperReference;
import org.checkerframework.dataflow.expression.ThisReference;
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
}
