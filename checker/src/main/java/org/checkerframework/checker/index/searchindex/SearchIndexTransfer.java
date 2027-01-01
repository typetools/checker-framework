package org.checkerframework.checker.index.searchindex;

import com.sun.source.tree.Tree;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Predicate;
import javax.lang.model.element.AnnotationMirror;
import org.checkerframework.checker.index.IndexAbstractTransfer;
import org.checkerframework.checker.index.qual.NegativeIndexFor;
import org.checkerframework.checker.index.qual.SearchIndexFor;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.value.ValueCheckerUtils;
import org.checkerframework.dataflow.analysis.TransferInput;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.dataflow.expression.JavaExpression;
import org.checkerframework.framework.flow.CFAbstractStore;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;

/**
 * The transfer function for the SearchIndexFor checker. Allows {@link SearchIndexFor} to be refined
 * to {@link NegativeIndexFor}.
 *
 * <p>Contains 1 refinement rule: SearchIndexFor &rarr; NegativeIndexFor when compared against zero.
 */
public class SearchIndexTransfer extends IndexAbstractTransfer {

  /** The annotated type factory. */
  private final SearchIndexAnnotatedTypeFactory atypeFactory;

  /**
   * Create a new SearchIndexTransfer.
   *
   * @param analysis the CFAnalysis
   */
  public SearchIndexTransfer(CFAnalysis analysis) {
    super(analysis);
    atypeFactory = (SearchIndexAnnotatedTypeFactory) analysis.getTypeFactory();
  }

  /**
   * If a {@link SearchIndexFor} value is negative, then refine it to {@link NegativeIndexFor}. This
   * method is called by refinement rules for binary comparison operators.
   *
   * <p>If the left value (in a greater-than or greater-than-or-equal binary comparison) is exactly
   * the value of {@code valueToCompareTo}, and the right side has type {@link SearchIndexFor}, then
   * the right side's new value in the store should become {@link NegativeIndexFor}.
   *
   * <p>For example, this allows the following code to typecheck:
   *
   * <pre>
   * <code>
   * {@literal @}SearchIndexFor("a") int index = Arrays.binarySearch(a, y);
   * if (index &lt; 0) {
   *   {@literal @}NegativeIndexFor("a") int negInsertionPoint = index;
   * }
   * </code>
   * </pre>
   *
   * @param valueToCompareTo this value must be 0 (for greater than or less than) or -1 (for greater
   *     than or equal or less than or equal)
   */
  private void refineSearchIndexToNegativeIndexFor(
      Node left, Node right, CFStore store, int valueToCompareTo) {
    assert valueToCompareTo == 0 || valueToCompareTo == -1;
    Tree leftTree = left.getTree();
    Tree rightTree = right.getTree();
    if (leftTree == null || rightTree == null) {
      return;
    }
    Long leftValue =
        ValueCheckerUtils.getExactValue(leftTree, atypeFactory.getValueAnnotatedTypeFactory());
    if (leftValue == null || leftValue != valueToCompareTo) {
      return;
    }
    List<String> arrays;
    AnnotationMirror rightSIF = atypeFactory.getAnnotationMirror(rightTree, SearchIndexFor.class);
    if (rightSIF != null) {
      arrays =
          AnnotationUtils.getElementValueArray(
              rightSIF, atypeFactory.searchIndexForValueElement, String.class);
    } else {
      // A NegativeIndexFor value needs no promotion, but the stored values of the expressions that
      // have its value might name an array that changes before the comparison completes.
      AnnotationMirror rightNIF =
          atypeFactory.getAnnotationMirror(rightTree, NegativeIndexFor.class);
      if (rightNIF == null) {
        return;
      }
      arrays =
          AnnotationUtils.getElementValueArray(
              rightNIF, atypeFactory.negativeIndexForValueElement, String.class);
    }
    // The SearchIndexFor annotation describes the arrays as they were when `right` was
    // evaluated. Omit each array that might change before the comparison completes, as `a` in
    // `(copy = index) < (a = new int[0]).length`.
    Predicate<AnnotationMirror> changed = annotationChangedBeforeComparisonCompletes(right);
    if (changed == null) {
      insertValueForNodesWithValueOf(store, right, atypeFactory.createNegativeIndexFor(arrays));
      return;
    }
    List<String> unchangedArrays = unchangedArrays(arrays, changed);
    // If no array remains, there is no NegativeIndexFor to insert, but the stored values might
    // still name a changed array, and such a value describes the new array.
    AnnotationMirror nif =
        unchangedArrays.isEmpty() ? null : atypeFactory.createNegativeIndexFor(unchangedArrays);
    replaceValueForComparedNode(store, right, nif, changed);
  }

  /**
   * Returns the given arrays, except those that might change before the comparison completes.
   *
   * @param arrays arrays that a SearchIndex Checker qualifier names
   * @param changed the result of {@link #annotationChangedBeforeComparisonCompletes} for the node
   *     whose qualifier names {@code arrays}
   * @return the arrays in {@code arrays} that do not change before the comparison completes
   */
  private List<String> unchangedArrays(List<String> arrays, Predicate<AnnotationMirror> changed) {
    List<String> result = new ArrayList<>(arrays.size());
    for (String array : arrays) {
      AnnotationMirror arrayNif =
          atypeFactory.createNegativeIndexFor(Collections.singletonList(array));
      if (!changed.test(arrayNif)) {
        result.add(array);
      }
    }
    return result;
  }

  /**
   * Refines the value in the store of each expression that has the value of the given node when the
   * comparison that contains the node completes, given that it is {@code nif}. The store's current
   * value for such an expression might name an array that changed before the comparison completed.
   * That value is incomparable to {@code nif}, so {@link CFStore#insertValue} would keep neither.
   * Instead, this method drops the changed arrays from the current value, and replaces the value by
   * the greatest lower bound of the result and {@code nif}. It keeps every array of the current
   * value that does not change, even one that {@code nif} does not name. If {@code nif} is null,
   * this method only drops the changed arrays from the current value.
   *
   * <p>For example, in {@code (copy = index) < zero(a = new int[0])}, the value of {@code copy} is
   * {@code @SearchIndexFor({"a", "b"})}, and {@code nif} is {@code @NegativeIndexFor("b")}. This
   * method replaces the value of {@code copy} by {@code @NegativeIndexFor("b")}.
   *
   * @param store the store to modify
   * @param node a node in an operand of a comparison
   * @param nif a {@link NegativeIndexFor} annotation that holds for {@code node} when the
   *     comparison completes, or null if there is none
   * @param changed the result of {@link #annotationChangedBeforeComparisonCompletes} for {@code
   *     node}
   */
  private void replaceValueForComparedNode(
      CFStore store,
      Node node,
      @Nullable AnnotationMirror nif,
      Predicate<AnnotationMirror> changed) {
    QualifierHierarchy hierarchy = atypeFactory.getQualifierHierarchy();
    for (Node internal : nodesWithValueOf(node)) {
      JavaExpression expr = JavaExpression.fromNode(internal);
      if (!CFAbstractStore.canInsertJavaExpression(expr)) {
        // No store holds a value for `expr`, such as a cast.
        continue;
      }
      CFValue oldValue = store.getValue(expr);
      AnnotationMirror oldAnno =
          oldValue == null
              ? null
              : hierarchy.findAnnotationInHierarchy(
                  oldValue.getAnnotations(), atypeFactory.UNKNOWN);
      AnnotationMirror newAnno;
      if (oldAnno == null) {
        if (nif == null) {
          // There is nothing to drop and nothing to refine.
          continue;
        }
        newAnno = nif;
      } else {
        AnnotationMirror unchangedOldAnno = withoutChangedArrays(oldAnno, changed);
        if (nif == null) {
          if (AnnotationUtils.areSame(unchangedOldAnno, oldAnno)) {
            continue;
          }
          newAnno = unchangedOldAnno;
        } else {
          AnnotationMirror glb =
              hierarchy.greatestLowerBoundShallow(
                  unchangedOldAnno, internal.getType(), nif, internal.getType());
          if (glb == null) {
            // Both arguments are in the SearchIndex hierarchy, so their GLB exists.
            throw new BugInCF(
                "No GLB for %s and %s, which are in the same hierarchy", unchangedOldAnno, nif);
          }
          newAnno = glb;
        }
      }
      store.replaceValue(expr, newAnno);
    }
  }

  /**
   * Returns the given annotation, without the arrays that might change before the comparison
   * completes.
   *
   * @param anno a SearchIndex Checker qualifier
   * @param changed the result of {@link #annotationChangedBeforeComparisonCompletes} for the node
   *     whose qualifier is {@code anno}
   * @return {@code anno} without the arrays that might change before the comparison completes, or
   *     the top qualifier if that leaves no arrays in a {@link SearchIndexFor} or {@link
   *     NegativeIndexFor}
   */
  private AnnotationMirror withoutChangedArrays(
      AnnotationMirror anno, Predicate<AnnotationMirror> changed) {
    boolean isNegativeIndexFor = atypeFactory.areSameByClass(anno, NegativeIndexFor.class);
    if (!isNegativeIndexFor && !atypeFactory.areSameByClass(anno, SearchIndexFor.class)) {
      return anno;
    }
    List<String> kept =
        unchangedArrays(
            AnnotationUtils.getElementValueArray(
                anno,
                isNegativeIndexFor
                    ? atypeFactory.negativeIndexForValueElement
                    : atypeFactory.searchIndexForValueElement,
                String.class),
            changed);
    if (kept.isEmpty()) {
      return atypeFactory.UNKNOWN;
    }
    return isNegativeIndexFor
        ? atypeFactory.createNegativeIndexFor(kept)
        : atypeFactory.createSearchIndexFor(kept);
  }

  @Override
  protected void refineGT(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    refineSearchIndexToNegativeIndexFor(left, right, store, 0);
  }

  @Override
  protected void refineGTE(
      Node left,
      AnnotationMirror leftAnno,
      Node right,
      AnnotationMirror rightAnno,
      CFStore store,
      TransferInput<CFValue, CFStore> in) {
    refineSearchIndexToNegativeIndexFor(left, right, store, -1);
  }
}
