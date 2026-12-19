package org.checkerframework.common.accumulation;

import com.sun.source.tree.AnnotationTree;
import java.util.ArrayList;
import java.util.List;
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
   * expr}, in {@link AccumulationValue#getAccumulatedValues()}, together with {@code
   * inferredAnnotation}, establish {@code necessaryAnnotation}. Such values are retained, for
   * example, for an expression whose type is an unannotated type variable, which has no accumulator
   * annotation. A value that an accumulator {@code necessaryAnnotation} requires is established if
   * the retained values contain it, even if a predicate cannot express it.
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
    if (accumulatedValues == null) {
      return false;
    }
    AnnotationMirror remainingNecessary = necessaryAnnotation;
    if (atypeFactory.isAccumulatorAnnotation(necessaryAnnotation)) {
      // A required value that the set contains has been accumulated.  Check it by membership:  a
      // value such as "a || b" cannot be expressed in a predicate, so the combination below would
      // omit it if the inferred annotation is a predicate.  Check the other required values below.
      List<String> required = atypeFactory.getAccumulatedValues(necessaryAnnotation);
      List<String> remaining = new ArrayList<>();
      for (String requiredValue : required) {
        if (!accumulatedValues.contains(requiredValue)) {
          remaining.add(requiredValue);
        }
      }
      if (remaining.isEmpty()) {
        return true;
      }
      remainingNecessary = atypeFactory.createAccumulatorAnnotation(remaining);
    }
    // The retained values say only which values have been accumulated.  Combine them with the
    // facts in the inferred annotation, so that, for example, a requirement "!c" fails if that
    // annotation says that c has been accumulated.
    AnnotationMirror accumulated;
    if (inferredAnnotation != null && atypeFactory.isPredicate(inferredAnnotation)) {
      accumulated = atypeFactory.accumulateIntoPredicate(inferredAnnotation, accumulatedValues);
    } else {
      List<String> values = new ArrayList<>(accumulatedValues);
      if (inferredAnnotation != null && atypeFactory.isAccumulatorAnnotation(inferredAnnotation)) {
        values.addAll(atypeFactory.getAccumulatedValues(inferredAnnotation));
      }
      accumulated = atypeFactory.createAccumulatorAnnotation(values);
    }
    return super.checkContract(expr, remainingNecessary, accumulated, store);
  }
}
