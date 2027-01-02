package org.checkerframework.framework.util.typeinference8.constraint;

import org.checkerframework.checker.interning.qual.InternedDistinct;
import org.checkerframework.framework.util.typeinference8.bound.BoundSet;

/**
 * A result of reduction. One of: {@link TypeConstraint}, {@link ConstraintSet}, {@link BoundSet},
 * {@link ReductionResultPair}, or {@link Deferred}.
 */
public interface ReductionResult {

  /**
   * A reduction result that says that a constraint should be reduced again as late as possible,
   * because reducing other constraints can add bounds that its reduction depends on. Those
   * constraints include ones that are not in the same constraint set, such as the constraint on the
   * return type of a method invocation. {@link BoundSet#reduceDeferred} reduces the constraint
   * again. A constraint that gives this result must not give it again when it is reduced again, so
   * that reduction terminates.
   *
   * @param constraint the constraint to reduce later
   */
  record Deferred(Constraint constraint) implements ReductionResult {}

  /**
   * Indicates that the constraint reduced to true, but unchecked conversion is required for the
   * method to be applicable.
   */
  @SuppressWarnings("interning:assignment")
  @InternedDistinct ReductionResult UNCHECKED_CONVERSION =
      new ReductionResult() {
        @Override
        public String toString() {
          return "UNCHECKED_CONVERSION";
        }
      };

  /**
   * A reduction result that contains a bound set and a constraint set.
   *
   * @param constraintSet a constraint set
   * @param boundSet a bound set
   */
  record ReductionResultPair(ConstraintSet constraintSet, BoundSet boundSet)
      implements ReductionResult {

    /**
     * Creates a reduction result pair.
     *
     * @param constraintSet a constraint set
     * @param boundSet a bound set
     * @return a reduction result pair
     */
    public static ReductionResultPair of(ConstraintSet constraintSet, BoundSet boundSet) {
      return new ReductionResultPair(constraintSet, boundSet);
    }
  }
}
