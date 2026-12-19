package org.checkerframework.common.basetype;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreeScanner;
import java.util.Objects;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.util.PurityChecker;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Determines whether a method body contains a use of a functional-interface parameter that relies
 * on the purity of the argument, in the sense of {@code
 * BaseTypeVisitor.mightRelyOnFunctionalParameter}.
 *
 * <p>To use it, call {@code scan(body, null)} on a fresh scanner, and then read {@link #found}.
 * Scanning has no other effect, and the visit methods return null. Scanning stops early once {@link
 * #found} is true.
 */
class FunctionalParameterUseScanner extends TreeScanner<Void, Void> {

  /** The parameter whose uses are sought. */
  private final VariableElement parameter;

  /** The functional method of the type of {@link #parameter}. */
  private final ExecutableElement parameterFunction;

  /** The processing environment. */
  private final ProcessingEnvironment env;

  /** True if a use that relies on the purity of the argument has been found. */
  boolean found = false;

  /**
   * Creates a scanner for uses of {@code parameter}.
   *
   * @param parameter a functional-interface parameter
   * @param parameterFunction the functional method of {@code parameter}'s type
   * @param env the processing environment
   */
  FunctionalParameterUseScanner(
      VariableElement parameter, ExecutableElement parameterFunction, ProcessingEnvironment env) {
    this.parameter = parameter;
    this.parameterFunction = parameterFunction;
    this.env = env;
  }

  @Override
  public Void scan(@Nullable Tree tree, Void p) {
    return found ? null : super.scan(tree, p);
  }

  /**
   * Scans {@code tree}, which is in a context that uses its value only as a reference, unless it is
   * {@link #parameter} itself. Such a context, such as the expression of a return statement, does
   * not call the functional method of {@link #parameter}.
   *
   * <p>If {@code tree} is a conditional expression, possibly in parentheses or casts, then its
   * condition is scanned, and each of its result expressions is treated in the same way as {@code
   * tree}: the value of the conditional expression is one of them, and no cast calls the functional
   * method of {@link #parameter}, so the context uses it only as a reference too. For example,
   * neither {@code return enabled ? f : null;} nor {@code return (Object) (enabled ? f : null);}
   * calls {@code f}. This method does not distinguish reference casts from primitive casts, because
   * distinguishing them requires type information that an unattributed body lacks.
   *
   * <p>The body might not have been attributed yet; see {@link #visitIdentifier}. In such a body,
   * {@code tree} is treated as {@link #parameter} if it is an identifier with the same name,
   * possibly in parentheses or casts. If the identifier is in fact {@link #parameter}, the context
   * does not call its functional method, and if it is not, it is not a use of {@link #parameter} at
   * all.
   *
   * @param tree an expression, or null
   */
  private void scanUnlessParameter(@Nullable ExpressionTree tree) {
    if (tree == null) {
      return;
    }
    if (TreeUtils.withoutParensOrCasts(tree) instanceof ConditionalExpressionTree conditional) {
      scan(conditional.getCondition(), null);
      scanUnlessParameter(conditional.getTrueExpression());
      scanUnlessParameter(conditional.getFalseExpression());
      return;
    }
    if (TreeUtils.withoutParensOrCasts(tree) instanceof IdentifierTree identifier) {
      Element elt = TreeUtils.elementFromTree(identifier);
      if (elt == null
          ? identifier.getName().contentEquals(parameter.getSimpleName())
          : parameter.equals(elt)) {
        return;
      }
    }
    scan(tree, null);
  }

  /**
   * Returns true if {@code tree} is a use of {@link #parameter}, possibly in parentheses or casts.
   * A cast of a functional-interface parameter is a reference cast, which yields the same object
   * and does not call its functional method.
   *
   * <p>Unlike {@link #scanUnlessParameter}, this method does not treat an identifier that has no
   * element as {@link #parameter}. It is used for the receiver of a method invocation or method
   * reference, whose referenced method also has no element in a body that has not been attributed,
   * so such a receiver is conservatively treated as relying on the purity of the argument.
   *
   * @param tree an expression, or null
   * @return true if {@code tree} is a use of {@link #parameter}
   */
  private boolean isParameter(@Nullable ExpressionTree tree) {
    return tree != null
        && TreeUtils.withoutParensOrCasts(tree) instanceof IdentifierTree identifier
        && Objects.equals(parameter, TreeUtils.elementFromTree(identifier));
  }

  /**
   * {@inheritDoc}
   *
   * <p>The body might not have been attributed yet, as when it is in a top-level class that javac
   * has not yet processed. An identifier that has no element is treated as a use of {@link
   * #parameter} if it has the same name. Such a use is treated as relying on the purity of the
   * argument, unless it is in a context that {@link #scanUnlessParameter} exempts, such as {@code
   * return (Object) f;}. In particular, it is treated as relying on the purity of the argument if
   * it is the receiver of a method invocation or method reference.
   */
  @Override
  public Void visitIdentifier(IdentifierTree tree, Void p) {
    Element elt = TreeUtils.elementFromTree(tree);
    if (elt == null
        ? tree.getName().contentEquals(parameter.getSimpleName())
        : parameter.equals(elt)) {
      found = true;
    }
    return null;
  }

  /**
   * {@inheritDoc}
   *
   * <p>Overwriting a variable does not read it, so a destination that is a bare identifier is not a
   * use. That is so whether or not the body has been attributed, so the identifier's element is not
   * consulted. A compound destination, such as an array access, is scanned, because its
   * subexpressions are evaluated.
   */
  @Override
  public Void visitAssignment(AssignmentTree tree, Void p) {
    if (!(TreeUtils.withoutParens(tree.getVariable()) instanceof IdentifierTree)) {
      scan(tree.getVariable(), p);
    }
    scanUnlessParameter(tree.getExpression());
    return null;
  }

  @Override
  public Void visitVariable(VariableTree tree, Void p) {
    scan(tree.getModifiers(), p);
    scan(tree.getType(), p);
    scanUnlessParameter(tree.getInitializer());
    return null;
  }

  @Override
  public Void visitReturn(ReturnTree tree, Void p) {
    scanUnlessParameter(tree.getExpression());
    return null;
  }

  /**
   * {@inheritDoc}
   *
   * <p>The body of an expression lambda, such as {@code () -> f}, is the value that the lambda
   * returns, so it is treated like the expression of a return statement.
   */
  @Override
  public Void visitLambdaExpression(LambdaExpressionTree tree, Void p) {
    if (tree.getBodyKind() == LambdaExpressionTree.BodyKind.EXPRESSION) {
      scan(tree.getParameters(), p);
      scanUnlessParameter((ExpressionTree) tree.getBody());
      return null;
    }
    return super.visitLambdaExpression(tree, p);
  }

  @Override
  public Void visitBinary(BinaryTree tree, Void p) {
    // A reference is an operand only of == or !=, or of a string concatenation, which calls
    // toString rather than the functional method.
    scanUnlessParameter(tree.getLeftOperand());
    scanUnlessParameter(tree.getRightOperand());
    return null;
  }

  /**
   * {@inheritDoc}
   *
   * <p>A plain type test of {@link #parameter}, such as {@code f instanceof Serializable}, does not
   * call the functional method. A pattern, by contrast, is scanned along with the expression: a
   * binding pattern such as {@code f instanceof IntSupplier g} gives the parameter another name,
   * through which the functional method can be called, and a record pattern calls accessor methods.
   */
  @Override
  public Void visitInstanceOf(InstanceOfTree tree, Void p) {
    if (tree.getPattern() == null) {
      scanUnlessParameter(tree.getExpression());
      scan(tree.getType(), p);
      return null;
    }
    return super.visitInstanceOf(tree, p);
  }

  @Override
  public Void visitMethodInvocation(MethodInvocationTree tree, Void p) {
    if (tree.getMethodSelect() instanceof MemberSelectTree select
        && isParameter(select.getExpression())
        && !PurityChecker.isSameOrOverrides(
            TreeUtils.elementFromUse(tree), parameterFunction, env)) {
      scan(tree.getTypeArguments(), p);
      scan(tree.getArguments(), p);
      return null;
    }
    return super.visitMethodInvocation(tree, p);
  }

  /**
   * {@inheritDoc}
   *
   * <p>A method reference whose qualifier is {@link #parameter}, such as {@code f::hashCode}, is
   * treated like a call of the referenced method on the parameter: it relies on the purity of the
   * argument only if the referenced method is {@link #parameterFunction} or overrides it, as for
   * {@code f::get}. Only for such a method reference does the checker assume the purity that the
   * caller guarantees; see {@code PurityChecker.functionalParameterCallPurity}.
   */
  @Override
  public Void visitMemberReference(MemberReferenceTree tree, Void p) {
    if (isParameter(tree.getQualifierExpression())
        && !PurityChecker.isSameOrOverrides(
            TreeUtils.elementFromUse(tree), parameterFunction, env)) {
      scan(tree.getTypeArguments(), p);
      return null;
    }
    return super.visitMemberReference(tree, p);
  }
}
