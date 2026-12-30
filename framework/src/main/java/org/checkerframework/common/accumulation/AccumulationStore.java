package org.checkerframework.common.accumulation;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.expression.ArrayAccess;
import org.checkerframework.dataflow.expression.FieldAccess;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;

/** This class is boilerplate, to enable the logic in AccumulationValue. */
public class AccumulationStore extends CFAbstractStore<AccumulationValue, AccumulationStore> {

  /**
   * While the postconditions of an invocation are being inserted in this store, the expressions
   * about which a predicate postcondition of that invocation has been inserted. For each of them,
   * this store's negative facts, such as {@code "!b"}, come from postconditions of that invocation,
   * so another postcondition does not invalidate them. Null at all other times.
   *
   * @see #startPostconditions
   * @see #finishPostconditions
   */
  private @Nullable Set<JavaExpression> predicatePostconditionExpressions = null;

  /**
   * Creates an AccumulationStore.
   *
   * @param analysis the analysis
   * @param sequentialSemantics if true, use sequential semantics; if false, use concurrent
   *     semantics
   */
  protected AccumulationStore(
      CFAbstractAnalysis<AccumulationValue, AccumulationStore, ?> analysis,
      boolean sequentialSemantics) {
    super(analysis, sequentialSemantics);
  }

  /**
   * Creates an AccumulationStore as a copy of the given store.
   *
   * @param other another store
   */
  protected AccumulationStore(CFAbstractStore<AccumulationValue, AccumulationStore> other) {
    super(other);
    // The "else" store for conditional postconditions is a copy of the "then" store, in which the
    // unconditional postconditions have been inserted.
    if (other instanceof AccumulationStore otherStore
        && otherStore.predicatePostconditionExpressions != null) {
      predicatePostconditionExpressions =
          new HashSet<>(otherStore.predicatePostconditionExpressions);
    }
  }

  /**
   * Prepares this store for the insertion of the postconditions of an invocation. Until {@link
   * #finishPostconditions} is called, inserting another postcondition about an expression retains
   * what previously-inserted predicates say about values not having been accumulated.
   */
  /*package-private*/ void startPostconditions() {
    predicatePostconditionExpressions = new HashSet<>();
  }

  /** Indicates that every postcondition of an invocation has been inserted in this store. */
  /*package-private*/ void finishPostconditions() {
    predicatePostconditionExpressions = null;
  }

  /**
   * {@inheritDoc}
   *
   * <p>If {@code newAnno} is an accumulator annotation and the store's value for {@code expr} is a
   * predicate, then this implementation replaces the predicate by the result of {@link
   * AccumulationAnnotatedTypeFactory#accumulateIntoPredicate}, rather than by the glb of the
   * predicate and {@code newAnno}. The reason is that the predicate might describe the value before
   * the accumulation, such as before a call to a method whose postcondition accumulates values. For
   * example, if the predicate is {@code "a || !b"} and {@code newAnno} accumulates {@code b}, then
   * the glb would be equivalent to {@code "a && b"}, which is unjustified. However, if the
   * predicate accounts for a predicate postcondition of the same invocation, then the glb is
   * justified, because both postconditions hold after the invocation.
   *
   * <p>Likewise, if the store has no value for {@code expr} and the declared type of {@code expr}
   * (such as the declared type of a field) is a predicate, then this implementation accumulates
   * {@code newAnno}'s values into what that predicate says about values having been accumulated.
   *
   * <p>If {@code newAnno} is a predicate, such as in a postcondition, then values that {@code
   * newAnno} does not determine might have been accumulated. Therefore, this implementation
   * combines {@code newAnno} with only what the old predicate says about values having been
   * accumulated. For example, if the old predicate is {@code "a || !b"} and {@code newAnno} is the
   * predicate {@code "b"}, then the result is {@code "b"}. However, if the old predicate already
   * accounts for a predicate postcondition of the same invocation, then this implementation retains
   * all of it, because both postconditions hold after the invocation. For example, postconditions
   * {@code "a && !b"} and {@code "a"} yield {@code "a && !b"}.
   */
  @Override
  protected void insertOrRefine(
      JavaExpression expr, AnnotationMirror newAnno, boolean permitNondeterministic) {
    AccumulationAnnotatedTypeFactory atypeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    if (atypeFactory.isPredicate(newAnno)
        && canInsertJavaExpression(expr)
        && (permitNondeterministic || expr.isDeterministic(atypeFactory))) {
      // `add` returns false if a predicate postcondition of the same invocation has already been
      // inserted, in which case the negative facts from before the invocation are already gone.
      if (predicatePostconditionExpressions == null
          || predicatePostconditionExpressions.add(expr)) {
        forgetNegativeFacts(expr, permitNondeterministic);
      }
    }
    if (atypeFactory.isAccumulatorAnnotation(newAnno)
        && canInsertJavaExpression(expr)
        && (permitNondeterministic || expr.isDeterministic(atypeFactory))) {
      AccumulationValue oldValue = getValue(expr);
      if (oldValue != null) {
        for (AnnotationMirror oldAnno : oldValue.getAnnotations()) {
          if (atypeFactory.isPredicate(oldAnno)) {
            if (predicatePostconditionExpressions != null
                && predicatePostconditionExpressions.contains(expr)) {
              refineByAccumulator(expr, oldValue, oldAnno, newAnno, permitNondeterministic);
            } else {
              replaceWithAccumulation(expr, oldValue, oldAnno, newAnno, permitNondeterministic);
            }
            return;
          }
        }
      } else {
        // The store has no entry for expr, so the type factory uses the declared type of expr, such
        // as the declared type of a field.  If it is a predicate, then inserting newAnno would
        // replace it by an accumulator that might not satisfy it and that says that no other value
        // has been accumulated.  The store might have no entry because a method invocation removed
        // it, after values had been accumulated into expr, so the declared type might not describe
        // expr.  Therefore, use only what the declared type says about values having been
        // accumulated.
        AnnotationMirror declaredAnno = atypeFactory.declaredAnnotation(expr);
        if (declaredAnno != null && atypeFactory.isPredicate(declaredAnno)) {
          replaceWithAccumulation(
              expr,
              null,
              atypeFactory.forgetNegativeFacts(declaredAnno),
              newAnno,
              permitNondeterministic);
          return;
        }
      }
    }
    super.insertOrRefine(expr, newAnno, permitNondeterministic);
  }

  /**
   * If the value of {@code expr} is a predicate, replaces it by what the predicate says about
   * values having been accumulated. If this store has no value for {@code expr}, uses its declared
   * type instead. The value retains its set of accumulated values, if any.
   *
   * @param expr an expression that can be inserted in this store
   * @param permitNondeterministic whether nondeterministic expressions may be inserted
   */
  private void forgetNegativeFacts(JavaExpression expr, boolean permitNondeterministic) {
    AccumulationAnnotatedTypeFactory atypeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    AccumulationValue oldValue = getValue(expr);
    AnnotationMirror oldAnno =
        oldValue == null
            ? atypeFactory.declaredAnnotation(expr)
            : atypeFactory
                .getQualifierHierarchy()
                .findAnnotationInHierarchy(oldValue.getAnnotations(), atypeFactory.top);
    if (oldAnno == null || !atypeFactory.isPredicate(oldAnno)) {
      return;
    }
    AccumulationValue positiveValue =
        analysis
            .createSingleAnnotationValue(atypeFactory.forgetNegativeFacts(oldAnno), expr.getType())
            .retainingAccumulatedValuesOf(oldValue, Collections.emptyList());
    clearValue(expr);
    insertValue(expr, positiveValue, permitNondeterministic);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If the default implementation removes the field from the store, then this implementation
   * returns the result of {@link #positiveDeclaredValue}.
   */
  @Override
  protected @Nullable AccumulationValue newFieldValueAfterMethodCall(
      FieldAccess fieldAccess,
      GenericAnnotatedTypeFactory<AccumulationValue, AccumulationStore, ?, ?> atypeFactory,
      AccumulationValue value) {
    AccumulationValue result = super.newFieldValueAfterMethodCall(fieldAccess, atypeFactory, value);
    return result != null ? result : positiveDeclaredValue(fieldAccess, value);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation returns the result of {@link #positiveDeclaredValue}.
   */
  @Override
  protected @Nullable AccumulationValue newArrayValueAfterMethodCall(
      ArrayAccess arrayAccess,
      GenericAnnotatedTypeFactory<AccumulationValue, AccumulationStore, ?, ?> atypeFactory,
      AccumulationValue value) {
    return positiveDeclaredValue(arrayAccess, value);
  }

  /**
   * Returns the value of {@code expr} after a method call that might assign {@code expr}, if the
   * declared type of {@code expr} might not describe that value. Returns null if the declared type
   * describes the value, in which case this store needs no entry for {@code expr}, because
   * subsequent reads of {@code expr} use its declared type.
   *
   * <p>The declared type does not describe the value if {@code value} contradicts a declared
   * predicate, as after {@code h.f.a()} where the declared type of {@code h.f} is {@code "c &&
   * !a"}: the declared negative facts no longer hold for the object that {@code h.f} denoted, and
   * the method call need not have assigned {@code h.f}. In that case, this method returns what the
   * declared predicate says about values having been accumulated, such as {@code "c"}. That holds
   * both for the object that {@code h.f} denoted and for any new value, which must satisfy the
   * declared type.
   *
   * @param expr a field access or an array access
   * @param value the value of {@code expr} before the method call
   * @return the value of {@code expr} after the method call, or null if the declared type of {@code
   *     expr} describes it
   */
  private @Nullable AccumulationValue positiveDeclaredValue(
      JavaExpression expr, AccumulationValue value) {
    AccumulationAnnotatedTypeFactory accumulationAtf =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    AnnotationMirror declaredAnno = accumulationAtf.declaredAnnotation(expr);
    if (declaredAnno == null || !accumulationAtf.isPredicate(declaredAnno)) {
      return null;
    }
    AnnotationMirror positiveAnno = accumulationAtf.forgetNegativeFacts(declaredAnno);
    if (AnnotationUtils.areSame(positiveAnno, declaredAnno)) {
      // The declared predicate has no negative facts, so it holds after the call.
      return null;
    }
    QualifierHierarchy qualHierarchy = accumulationAtf.getQualifierHierarchy();
    AnnotationMirror oldAnno =
        qualHierarchy.findAnnotationInHierarchy(value.getAnnotations(), accumulationAtf.top);
    if (oldAnno != null
        && value.getAccumulatedValues() == null
        && qualHierarchy.isSubtypeQualifiersOnly(oldAnno, declaredAnno)) {
      // The store's value satisfies the declared type, so the declared type holds after the call,
      // unless the call accumulates values through an alias (see the manual).
      return null;
    }
    return analysis.createSingleAnnotationValue(positiveAnno, value.getUnderlyingType());
  }

  /**
   * Replaces the value of {@code expr} by the result of accumulating the values in {@code
   * accumulatorAnno} into {@code predicateAnno}. The new value retains the set of accumulated
   * values of {@code oldValue}, if any (see {@link AccumulationValue#getAccumulatedValues()}),
   * which can contain values that a predicate cannot express.
   *
   * @param expr an expression
   * @param oldValue the store's value for {@code expr} before the accumulation, or null
   * @param predicateAnno a predicate that describes {@code expr} before the accumulation
   * @param accumulatorAnno an accumulator annotation whose values are accumulated
   * @param permitNondeterministic whether nondeterministic expressions may be inserted
   */
  private void replaceWithAccumulation(
      JavaExpression expr,
      @Nullable AccumulationValue oldValue,
      AnnotationMirror predicateAnno,
      AnnotationMirror accumulatorAnno,
      boolean permitNondeterministic) {
    AccumulationAnnotatedTypeFactory atypeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    List<String> accumulated = atypeFactory.getAccumulatedValues(accumulatorAnno);
    AnnotationMirror resultAnno = atypeFactory.accumulateIntoPredicate(predicateAnno, accumulated);
    replaceAnnotation(expr, oldValue, resultAnno, accumulated, permitNondeterministic);
  }

  /**
   * Replaces the value of {@code expr} by the conjunction of {@code predicateAnno} and what {@code
   * accumulatorAnno} says about values having been accumulated. Use this, rather than {@link
   * #replaceWithAccumulation}, if both annotations describe {@code expr} at the same time.
   *
   * @param expr an expression
   * @param oldValue the store's value for {@code expr}
   * @param predicateAnno the predicate annotation in {@code oldValue}
   * @param accumulatorAnno an accumulator annotation that also describes {@code expr}
   * @param permitNondeterministic whether nondeterministic expressions may be inserted
   */
  private void refineByAccumulator(
      JavaExpression expr,
      AccumulationValue oldValue,
      AnnotationMirror predicateAnno,
      AnnotationMirror accumulatorAnno,
      boolean permitNondeterministic) {
    AccumulationAnnotatedTypeFactory atypeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    // Convert the accumulator to a predicate, because the glb of a trivial predicate and an
    // accumulator is the accumulator, which is treated as saying that no other value has been
    // accumulated.
    AnnotationMirror resultAnno =
        atypeFactory
            .getQualifierHierarchy()
            .greatestLowerBoundQualifiersOnly(
                predicateAnno, atypeFactory.accumulatorAsOpenPredicate(accumulatorAnno));
    if (resultAnno == null) {
      throw new BugInCF("no glb of %s and %s", predicateAnno, accumulatorAnno);
    }
    replaceAnnotation(
        expr,
        oldValue,
        resultAnno,
        atypeFactory.getAccumulatedValues(accumulatorAnno),
        permitNondeterministic);
  }

  /**
   * Replaces the value of {@code expr} by one whose annotation is {@code newAnno}. The new value
   * retains the set of accumulated values of {@code oldValue}, if any.
   *
   * @param expr an expression
   * @param oldValue the store's value for {@code expr}, or null
   * @param newAnno the new annotation for {@code expr}
   * @param accumulated the newly-accumulated values
   * @param permitNondeterministic whether nondeterministic expressions may be inserted
   */
  private void replaceAnnotation(
      JavaExpression expr,
      @Nullable AccumulationValue oldValue,
      AnnotationMirror newAnno,
      List<String> accumulated,
      boolean permitNondeterministic) {
    AccumulationValue newValue =
        analysis
            .createSingleAnnotationValue(newAnno, expr.getType())
            .retainingAccumulatedValuesOf(oldValue, accumulated);
    clearValue(expr);
    insertValue(expr, newValue, permitNondeterministic);
  }
}
