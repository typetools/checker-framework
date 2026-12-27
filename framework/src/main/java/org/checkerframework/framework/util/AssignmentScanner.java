package org.checkerframework.framework.util;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BlockTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import java.util.List;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.dataflow.expression.JavaExpressionScanner;
import org.checkerframework.dataflow.expression.LocalVariable;
import org.checkerframework.dataflow.expression.MethodCall;
import org.checkerframework.javacutil.TreeUtils;

/**
 * A scanner that returns true if a tree contains an assignment, a compound assignment, an
 * increment, or a decrement that might change the value of a given expression. The bodies of lambda
 * expressions are not evaluated when the lambda expression is.
 *
 * <p>Clients should call {@link #mightAssignTo}.
 */
public final class AssignmentScanner extends TreeScanner<Boolean, Void> {
  /** The expression whose value might change. */
  private final JavaExpression expr;

  /**
   * Creates an AssignmentScanner.
   *
   * @param expr an expression whose value might change
   */
  private AssignmentScanner(JavaExpression expr) {
    this.expr = expr;
  }

  /**
   * Returns true if any of the given expressions contains an assignment, a compound assignment, an
   * increment, or a decrement that might change the value of {@code expr}, that is, which object
   * {@code expr} denotes. This method ignores the possibility that a method or constructor
   * invocation changes the value of a field. For example, it returns true for {@code r = s}, but it
   * returns false for {@code h.f.a()} even if {@code expr} is {@code h.f}. It also returns false
   * for {@code r = r}, which does not change the value of {@code r}. The bodies of lambda
   * expressions are not evaluated when the lambda expression is.
   *
   * @param expr an expression
   * @param trees expressions that are evaluated
   * @return true if an assignment in {@code trees} might change the value of {@code expr}
   */
  public static boolean mightAssignTo(JavaExpression expr, List<? extends ExpressionTree> trees) {
    AssignmentScanner scanner = new AssignmentScanner(expr);
    for (ExpressionTree tree : trees) {
      if (Boolean.TRUE.equals(scanner.scan(tree, null))) {
        return true;
      }
    }
    return false;
  }

  @Override
  public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
    return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
  }

  /**
   * Returns true if assigning to {@code variable} might change the value of {@link #expr}.
   *
   * @param variable a left-hand side of an assignment, such as {@code r} in {@code r = s}
   * @return true if assigning to {@code variable} might change the value of {@link #expr}
   */
  private boolean assignmentMightChange(ExpressionTree variable) {
    JavaExpression variableExpr = JavaExpression.fromTree(variable);
    if (variableExpr instanceof LocalVariable) {
      return expr.containsSyntacticEqualJavaExpression(variableExpr);
    }
    if (expr.containsOfClass(MethodCall.class)) {
      // The result of a method call might depend on any field or array element, even if the
      // method call has no receiver or arguments that are modifiable, as in a static method
      // that returns the value of a static field.
      return true;
    }
    if (variableExpr instanceof FieldAccess fieldAccess) {
      // The receiver of an access of the same field in expr might be an alias of the receiver of
      // variableExpr.
      return containsAccessOfField(expr, fieldAccess.getField());
    }
    if (variableExpr instanceof ArrayAccess) {
      // An array in expr might be an alias of the array of variableExpr.
      return expr.containsOfClass(ArrayAccess.class);
    }
    return expr.isAssignableByOtherCode();
  }

  /**
   * Returns true if {@code expression} contains an access of {@code field}, on any receiver.
   *
   * @param expression an expression
   * @param field a field
   * @return true if {@code expression} contains an access of {@code field}
   */
  private static boolean containsAccessOfField(JavaExpression expression, VariableElement field) {
    boolean[] found = {false};
    new JavaExpressionScanner<Void>() {
      @Override
      protected Void visitFieldAccess(FieldAccess fieldAccess, Void unused) {
        if (fieldAccess.getField().equals(field)) {
          found[0] = true;
        }
        return super.visitFieldAccess(fieldAccess, unused);
      }
    }.scan(expression, null);
    return found[0];
  }

  /**
   * Returns true if {@code tree} assigns a local variable to itself, as in {@code r = r}. Such an
   * assignment does not change which object the variable denotes.
   *
   * @param tree an assignment
   * @return true if {@code tree} assigns a local variable to itself
   */
  private static boolean isSelfAssignmentOfLocal(AssignmentTree tree) {
    JavaExpression variableExpr = JavaExpression.fromTree(tree.getVariable());
    return variableExpr instanceof LocalVariable
        && variableExpr.syntacticEquals(
            JavaExpression.fromTree(TreeUtils.withoutParens(tree.getExpression())));
  }

  // The left-hand side of an assignment is scanned, because a subexpression of it, such as an
  // array index, might contain an assignment.  A scan of a leaf, such as a literal, returns null.

  @Override
  public Boolean visitAssignment(AssignmentTree tree, Void p) {
    return (!isSelfAssignmentOfLocal(tree) && assignmentMightChange(tree.getVariable()))
        || reduce(scan(tree.getVariable(), p), scan(tree.getExpression(), p));
  }

  @Override
  public Boolean visitCompoundAssignment(CompoundAssignmentTree tree, Void p) {
    return assignmentMightChange(tree.getVariable())
        || reduce(scan(tree.getVariable(), p), scan(tree.getExpression(), p));
  }

  @Override
  public Boolean visitUnary(UnaryTree tree, Void p) {
    switch (tree.getKind()) {
      case PREFIX_INCREMENT, PREFIX_DECREMENT, POSTFIX_INCREMENT, POSTFIX_DECREMENT -> {
        if (assignmentMightChange(tree.getExpression())) {
          return true;
        }
      }
      default -> {}
    }
    return super.visitUnary(tree, p);
  }

  @Override
  public Boolean visitNewClass(NewClassTree tree, Void p) {
    if (reduce(scan(tree.getEnclosingExpression(), p), scan(tree.getArguments(), p))) {
      return true;
    }
    // The field initializers and initializer blocks of an anonymous class are evaluated during
    // the construction:  the instance ones always, and the static ones if this is the first
    // construction.  Its methods and other members are not.
    ClassTree body = tree.getClassBody();
    if (body != null) {
      for (Tree member : body.getMembers()) {
        if (member instanceof VariableTree variable) {
          if (Boolean.TRUE.equals(scan(variable.getInitializer(), p))) {
            return true;
          }
        } else if (member instanceof BlockTree block) {
          if (Boolean.TRUE.equals(scan(block, p))) {
            return true;
          }
        }
      }
    }
    return false;
  }

  @Override
  public Boolean visitLambdaExpression(LambdaExpressionTree tree, Void p) {
    return false;
  }

  // A local class declaration, as in an initializer block of an anonymous class, does not
  // evaluate any of its members.  (visitNewClass handles the members of an anonymous class that
  // are evaluated during construction.)
  @Override
  public Boolean visitClass(ClassTree tree, Void p) {
    return false;
  }

  // An annotation, such as one in the type of a cast, is not evaluated.  Its element-value
  // pairs, such as "value = {"a"}", are AssignmentTrees whose left-hand side is an annotation
  // element, not a variable.
  @Override
  public Boolean visitAnnotation(AnnotationTree tree, Void p) {
    return false;
  }
}
