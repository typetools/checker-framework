package org.checkerframework.common.accumulation;

import com.sun.source.tree.AnnotationTree;
import java.util.Collections;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.javacutil.TreeUtils;

/**
 * The visitor for an accumulation checker. Issues predicate errors if the user writes an invalid
 * predicate.
 */
public class AccumulationVisitor extends BaseTypeVisitor<AccumulationAnnotatedTypeFactory> {

  /**
   * Creates an AccumulationVisitor.
   *
   * @param checker the checker
   */
  public AccumulationVisitor(BaseTypeChecker checker) {
    super(checker);
  }

  /** Checks each predicate annotation to make sure the predicate is well-formed. */
  @Override
  public Void visitAnnotation(AnnotationTree tree, Void p) {
    AnnotationMirror anno = TreeUtils.annotationFromAnnotationTree(tree);
    if (atypeFactory.isPredicate(anno)) {
      String errorMessage = atypeFactory.isValidPredicate(anno);
      if (errorMessage != null) {
        checker.reportError(tree, "predicate", errorMessage);
      }
    }
    return super.visitAnnotation(tree, p);
  }

  /**
   * {@inheritDoc}
   *
   * <p>In addition, the contract is satisfied if the values that the store retains for {@code
   * expr}, in {@link AccumulationValue#getAccumulatedValues()}, establish {@code
   * necessaryAnnotation}. Such values are retained, for example, for an expression whose type is an
   * unannotated type variable, which has no accumulator annotation. For such an expression, the
   * annotation on the upper bound of the type variable also helps to establish {@code
   * necessaryAnnotation}.
   */
  @Override
  protected boolean checkContract(
      JavaExpression expr,
      AnnotationMirror necessaryAnnotation,
      AnnotationMirror inferredAnnotation,
      CFAbstractStore<?, ?> store) {
    if (super.checkContract(expr, necessaryAnnotation, inferredAnnotation, store)) {
      return true;
    }
    if (!CFAbstractStore.canInsertJavaExpression(expr)) {
      return false;
    }
    if (!(store.getValue(expr) instanceof AccumulationValue value)) {
      return false;
    }
    Set<String> accumulatedValues = value.getAccumulatedValues();
    // If the declared type of the expression has a primary annotation, then its type is not merely
    // the type variable, so the annotation on the type variable's upper bound is irrelevant.  The
    // value can have an annotation even if the declared type does not:  the store holds a predicate
    // if an invocation might have accumulated unknown values.
    AnnotationMirror upperBoundAnno =
        value.getAnnotations().isEmpty()
            ? atypeFactory.declaredUpperBoundAnnotation(value)
            : atypeFactory.declaredUpperBoundAnnotation(expr);
    if (accumulatedValues == null && upperBoundAnno == null) {
      return false;
    }
    AnnotationMirror base = upperBoundAnno == null ? atypeFactory.top : upperBoundAnno;
    AnnotationMirror accumulated = atypeFactory.refineUpperBound(base, value);
    if (accumulated == null) {
      accumulated =
          atypeFactory.accumulateInto(
              base, accumulatedValues == null ? Collections.emptySet() : accumulatedValues);
    }
    return super.checkContract(expr, necessaryAnnotation, accumulated, store);
  }
}
