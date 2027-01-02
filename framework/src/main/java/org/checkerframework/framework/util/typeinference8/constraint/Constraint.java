package org.checkerframework.framework.util.typeinference8.constraint;

import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;

/**
 * A constraint. See <a
 * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.1.2">JLS</a>.
 */
public interface Constraint extends ReductionResult {

  /**
   * Returns the kind of constraint.
   *
   * @return the kind of constraint
   */
  Kind getKind();

  /**
   * Reduces this constraint; what this means depends on the kind of constraint. Reduction can
   * produce new bounds and/or new constraints.
   *
   * <p>Reduction is documented in <a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.2">JLS section
   * 18.2</a>.
   *
   * @param context Java8InferenceContext
   * @return the result of reducing this constraint
   */
  ReductionResult reduce(Java8InferenceContext context);

  /**
   * Returns true if reducing this constraint has given the result {@link ReductionResult.Deferred}.
   * Then a constraint set reduces this constraint only when it contains no constraint that has not
   * been deferred.
   *
   * @return true if this constraint has been deferred
   */
  default boolean isDeferred() {
    return false;
  }

  /** A kind of Constraint. */
  enum Kind {
    /**
     * {@code < Expression -> T >}: An expression is compatible in a loose invocation context with
     * type T.
     */
    EXPRESSION,
    /** {@code < S -> T >}: A type S is compatible in a loose invocation context with type T. */
    TYPE_COMPATIBILITY,
    /** {@code < S <: T >}: A reference type S is a subtype of a reference type T. */
    SUBTYPE,
    /** {@code < S <= T >}: A type argument S is contained by a type argument T. */
    CONTAINED,
    /**
     * {@code < S = T >}: A type S is the same as a type T, or a type argument S is the same as a
     * type argument T.
     */
    TYPE_EQUALITY,
    /**
     * {@code < LambdaExpression -> throws T>}: The checked exceptions thrown by the body of the
     * LambdaExpression are declared by the throws clause of the function type derived from T.
     */
    LAMBDA_EXCEPTION,
    /**
     * {@code < MethodReferenceExpression -> throws T>}: The checked exceptions thrown by the
     * referenced method are declared by the throws clause of the function type derived from T.
     */
    METHOD_REF_EXCEPTION,

    /**
     * The additional argument constraints produced by the body of an implicitly typed lambda
     * expression, deferred until the lambda's parameter types are proper types. See {@link
     * LambdaBodyConstraint}.
     */
    LAMBDA_BODY,

    /** {@code < Q <: R >}: A qualifier Q is a subtype of a qualifier R. */
    QUALIFIER_SUBTYPE,

    /** {@code < Q = R >}: A qualifier Q is the same as a qualifier R. */
    QUALIFIER_EQUALITY,
  }
}
