package org.checkerframework.framework.util.typeinference8.constraint;

import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.SwitchExpressionTree;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.StringJoiner;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.util.typeinference8.types.AbstractType;
import org.checkerframework.framework.util.typeinference8.types.UseOfVariable;
import org.checkerframework.framework.util.typeinference8.types.Variable;
import org.checkerframework.javacutil.SwitchExpressionScanner;
import org.checkerframework.javacutil.SwitchExpressionScanner.FunctionalSwitchExpressionScanner;
import org.checkerframework.javacutil.TreeUtils;

/**
 * Constraints are between either an expression and a type, two types, or an expression and a thrown
 * type. Defined in <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.1.2">JLS section
 * 18.1.2</a>.
 */
public abstract class TypeConstraint implements Constraint {

  /** T, the type on the right-hand side of the constraint; might contain inference variables. */
  protected AbstractType T;

  /**
   * The constraint whose reduction created this constraint, or null if this constraint is the root
   * of a constraint history. If null, then {@code source} should be nonnull.
   */
  public @Nullable Constraint parent;

  /**
   * A string that describes where this constraint is from, for a constraint that has no {@code
   * parent}. Null if this constraint has a {@code parent}.
   */
  public @Nullable String source;

  /**
   * A string that describes how {@code parent} gave rise to this constraint. Null if {@code parent}
   * is null, or if this constraint came from an ordinary reduction of {@code parent}.
   */
  public @Nullable String derivation;

  /**
   * The invocation that needs unchecked conversion if unchecked conversion is necessary to reduce
   * this constraint, or null if that is determined by this constraint's {@code parent}. Non-null
   * for an argument constraint of an invocation or method reference that has no {@code parent} (JLS
   * 18.5.1 and 18.5.2.2), for an argument constraint of an exact method reference (JLS 18.2.1), and
   * for a constraint that no argument constraint gave rise to but that two bounds of a variable
   * imply, if the variable's invocation is already known to need unchecked conversion. See {@link
   * #getInvocation}.
   */
  public @Nullable ExpressionTree invocation;

  /**
   * Creates a type constraint.
   *
   * @param source a string describing where this constraint came from
   * @param T the type of the right-hand side of the constraint
   */
  protected TypeConstraint(String source, AbstractType T) {
    assert T != null : "Can't create a constraint with a null type.";
    this.T = T;
    this.parent = null;
    this.source = source;
    this.derivation = null;
  }

  /**
   * Creates a type constraint.
   *
   * @param parent the constraint whose reduction created this constraint, or null if no constraint
   *     did
   * @param T the type of the right-hand side of the constraint
   */
  protected TypeConstraint(@Nullable Constraint parent, AbstractType T) {
    assert T != null : "Can't create a constraint with a null type.";
    this.T = T;
    this.parent = parent;
    this.source = null;
    this.derivation = null;
  }

  /**
   * Returns a string that explains where this constraint came from.
   *
   * @return a string that explains where this constraint came from
   */
  public String constraintHistory() {
    StringJoiner constraintStack = new StringJoiner(System.lineSeparator());
    constraintStack.add(this.toString());

    // Each iteration prints the parent of `child`, labeled by how it gave rise to `child`.
    TypeConstraint child = this;
    while (child.parent != null) {
      constraintStack.add((child.derivation != null ? child.derivation + ": " : "") + child.parent);
      if (!(child.parent instanceof TypeConstraint tc)) {
        return constraintStack.toString();
      }
      child = tc;
    }
    if (child.source != null) {
      constraintStack.add("From: " + child.source);
    }
    return constraintStack.toString();
  }

  /**
   * Returns the invocation whose argument constraint gave rise to this constraint: the first
   * non-null {@link #invocation} found by starting at this constraint and following {@link #parent}
   * links. If unchecked conversion is necessary to reduce this constraint, then that invocation
   * needs unchecked conversion.
   *
   * @return the invocation whose argument constraint gave rise to this constraint, or null if none
   *     did
   */
  public @Nullable ExpressionTree getInvocation() {
    TypeConstraint constraint = this;
    while (constraint.invocation == null) {
      if (!(constraint.parent instanceof TypeConstraint tc)) {
        return null;
      }
      constraint = tc;
    }
    return constraint.invocation;
  }

  /**
   * Returns T, which is the type on the right-hand side of the constraint.
   *
   * @return T, that is, the type on the right-hand side of the constraint
   */
  public AbstractType getT() {
    return T;
  }

  /**
   * Returns a collection of all inference variables contained in this constraint.
   *
   * @return a collection of all inference variables contained in this constraint
   */
  public Collection<Variable> getInferenceVariables() {
    return T.getInferenceVariables();
  }

  /**
   * For lambda and method reference constraints, input variables are roughly the inference
   * variables contained in the function type's parameter types and return types. For conditional
   * expression constraints and switch expression constraints, input variables are the union of the
   * input variables of its subexpressions. For all other constraints, no input variables exist.
   *
   * <p>Defined in <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS section
   * 18.5.2.2</a>.
   *
   * @return input variables for this constraint
   */
  public abstract List<Variable> getInputVariables();

  /**
   * "The output variables of [expression] constraints are all inference variables mentioned by the
   * type on the right-hand side of the constraint, T, that are not input variables."
   *
   * <p>As defined in <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS section
   * 18.5.2.2</a>.
   *
   * @return output variables for this constraint
   */
  public abstract List<Variable> getOutputVariables();

  /**
   * Implementation of {@link #getInputVariables()} that is used both by expression constraints and
   * checked exception constraints. See <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.5.2.2">JLS
   * 18.5.2.2</a>.
   *
   * @param tree an expression tree; its target type is {@code T}, the type of the right-hand side
   *     of this constraint
   * @return the input variables for this constraint
   */
  protected List<Variable> getInputVariablesForExpression(ExpressionTree tree) {
    switch (tree.getKind()) {
      case LAMBDA_EXPRESSION -> {
        if (T.isUseOfVariable()) {
          return Collections.singletonList(((UseOfVariable) T).getVariable());
        } else {
          LambdaExpressionTree lambdaTree = (LambdaExpressionTree) tree;
          List<Variable> inputs = new ArrayList<>();
          if (TreeUtils.isImplicitlyTypedLambda(lambdaTree)) {
            List<Variable> paramVariables = functionTypeParameterVariables();
            if (paramVariables == null) {
              // T is not a function type.
              return Collections.emptyList();
            }
            inputs.addAll(paramVariables);
          }
          AbstractType R = this.T.getFunctionTypeReturnType();
          if (R == null) {
            // The function type's return type is void.
            return inputs;
          }
          for (ExpressionTree e : TreeUtils.getReturnedExpressions(lambdaTree)) {
            TypeConstraint c = new Expression("Returned expression constraint", e, R);
            inputs.addAll(c.getInputVariables());
          }
          return inputs;
        }
      }
      case MEMBER_REFERENCE -> {
        if (T.isUseOfVariable()) {
          return Collections.singletonList(((UseOfVariable) T).getVariable());
        } else if (TreeUtils.isExactMethodReference((MemberReferenceTree) tree)) {
          return Collections.emptyList();
        } else {
          List<Variable> paramVariables = functionTypeParameterVariables();
          if (paramVariables == null) {
            // T is not a function type.
            return Collections.emptyList();
          }
          return paramVariables;
        }
      }
      case PARENTHESIZED -> {
        return getInputVariablesForExpression(TreeUtils.withoutParens(tree));
      }
      case CONDITIONAL_EXPRESSION -> {
        ConditionalExpressionTree conditional = (ConditionalExpressionTree) tree;
        List<Variable> inputs = new ArrayList<>();
        inputs.addAll(getInputVariablesForExpression(conditional.getTrueExpression()));
        inputs.addAll(getInputVariablesForExpression(conditional.getFalseExpression()));
        return inputs;
      }
      case SWITCH_EXPRESSION -> {
        List<Variable> inputs = new ArrayList<>();

        SwitchExpressionScanner<@Nullable Boolean, Void> scanner =
            new FunctionalSwitchExpressionScanner<>(
                (ExpressionTree exTree, Void unused) ->
                    inputs.addAll(getInputVariablesForExpression(exTree)),
                (r1, r2) -> null);
        scanner.scanSwitchExpression((SwitchExpressionTree) tree, null);
        return inputs;
      }
      default -> {
        return Collections.emptyList();
      }
    }
  }

  /**
   * Returns the inference variables contained in the parameter types of the function type of {@code
   * T}, or null if {@code T} is not a functional interface type.
   *
   * @return the inference variables contained in the parameter types of the function type of {@code
   *     T}, or null if {@code T} is not a functional interface type
   */
  protected @Nullable List<Variable> functionTypeParameterVariables() {
    List<AbstractType> params = T.getFunctionTypeParameterTypes();
    if (params == null) {
      return null;
    }
    List<Variable> inputs = new ArrayList<>();
    for (AbstractType param : params) {
      inputs.addAll(param.getInferenceVariables());
    }
    return inputs;
  }

  /**
   * Applies the instantiations of inference variables to the types in this constraint -- that is,
   * replaces each occurrence of an instantiated variable with its proper type.
   */
  public void applyInstantiations() {
    T = T.applyInstantiations();
  }

  @Override
  public boolean equals(@Nullable Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }

    TypeConstraint that = (TypeConstraint) o;

    return T.equals(that.T);
  }

  @Override
  public int hashCode() {
    return T.hashCode();
  }
}
