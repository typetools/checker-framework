package org.checkerframework.common.accumulation;

import javax.lang.model.element.AnnotationMirror;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractStore;

/** This class is boilerplate, to enable the logic in AccumulationValue. */
public class AccumulationStore extends CFAbstractStore<AccumulationValue, AccumulationStore> {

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
  }

  /**
   * {@inheritDoc}
   *
   * <p>If {@code newAnno} is an accumulator annotation and the store's value for {@code expr} is a
   * predicate, then this implementation replaces the predicate by the result of {@link
   * AccumulationAnnotatedTypeFactory#accumulateIntoPredicate}, rather than by the glb of the
   * predicate and {@code newAnno}. The reason is that the predicate might describe the value before
   * the accumulation, such as before a call to a method whose postcondition accumulates values.
   * For example, if the predicate is {@code "a || !b"} and {@code newAnno} accumulates {@code b},
   * then the glb would be equivalent to {@code "a && b"}, which is unjustified.
   */
  @Override
  protected void insertOrRefine(
      JavaExpression expr, AnnotationMirror newAnno, boolean permitNondeterministic) {
    AccumulationAnnotatedTypeFactory atypeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    if (atypeFactory.isAccumulatorAnnotation(newAnno)
        && canInsertJavaExpression(expr)
        && (permitNondeterministic || expr.isDeterministic(atypeFactory))) {
      AccumulationValue oldValue = getValue(expr);
      if (oldValue != null) {
        for (AnnotationMirror oldAnno : oldValue.getAnnotations()) {
          if (atypeFactory.isPredicate(oldAnno)) {
            AnnotationMirror resultAnno =
                atypeFactory.accumulateIntoPredicate(
                    oldAnno, atypeFactory.getAccumulatedValues(newAnno));
            clearValue(expr);
            insertValue(
                expr,
                analysis.createSingleAnnotationValue(resultAnno, expr.getType()),
                permitNondeterministic);
            return;
          }
        }
      }
    }
    super.insertOrRefine(expr, newAnno, permitNondeterministic);
  }
}
