package org.checkerframework.checker.index.upperbound;

import java.util.Collections;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.index.qual.LTEqLengthOf;
import org.checkerframework.checker.index.qual.LTLengthOf;
import org.checkerframework.checker.index.qual.LTOMLengthOf;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.flow.CFAnalysis;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;

/**
 * The dataflow analysis for the Upper Bound Checker.
 *
 * <p>It differs from the default analysis only in that it converts each upper bound annotation to
 * canonical form. For example, it converts {@code @LTLengthOf(value = "a", offset = "-1")} to
 * {@code @LTEqLengthOf("a")}. Without this conversion, two abstract values with the same meaning
 * could differ, because a programmer wrote one annotation and the Upper Bound Checker computed the
 * other. Then dataflow analysis of a loop would iterate more and would widen the loop's types
 * sooner.
 */
public class UpperBoundAnalysis extends CFAnalysis {

  /** The type factory, with a more specific type than the superclass field. */
  private final UpperBoundAnnotatedTypeFactory upperBoundAtypeFactory;

  /**
   * Creates a new {@code UpperBoundAnalysis}.
   *
   * @param checker the checker
   * @param factory the type factory
   */
  public UpperBoundAnalysis(BaseTypeChecker checker, UpperBoundAnnotatedTypeFactory factory) {
    super(checker, factory);
    this.upperBoundAtypeFactory = factory;
  }

  @Override
  public @Nullable CFValue createAbstractValue(
      AnnotationMirrorSet annotations, TypeMirror underlyingType) {
    return super.createAbstractValue(canonicalize(annotations), underlyingType);
  }

  /**
   * Returns {@code annotations}, with each annotation in canonical form. Does not modify {@code
   * annotations}.
   *
   * @param annotations a set of annotations
   * @return {@code annotations} if each of its elements is in canonical form; otherwise, a new set
   *     that contains the canonical form of each element
   */
  private AnnotationMirrorSet canonicalize(AnnotationMirrorSet annotations) {
    AnnotationMirrorSet result = null;
    for (AnnotationMirror anno : annotations) {
      if (needsCanonicalization(anno)) {
        if (result == null) {
          result = new AnnotationMirrorSet(annotations);
        }
        result.remove(anno);
        result.add(
            upperBoundAtypeFactory.convertUBQualifierToAnnotation(
                UBQualifier.createUBQualifier(anno, (UpperBoundChecker) checker)));
      }
    }
    return result == null ? annotations : result;
  }

  /**
   * Returns true if {@code anno} is an upper bound annotation that might not be in canonical form
   * and that {@link UBQualifier} can represent.
   *
   * @param anno an annotation
   * @return true if {@code anno} should be converted to canonical form
   */
  private boolean needsCanonicalization(AnnotationMirror anno) {
    if (upperBoundAtypeFactory.areSameByClass(anno, LTEqLengthOf.class)) {
      return AnnotationUtils.getElementValueArray(
                  anno, upperBoundAtypeFactory.ltEqLengthOfValueElement, String.class)
              .size()
          != 1;
    } else if (upperBoundAtypeFactory.areSameByClass(anno, LTOMLengthOf.class)) {
      return AnnotationUtils.getElementValueArray(
                  anno, upperBoundAtypeFactory.ltOMLengthOfValueElement, String.class)
              .size()
          != 1;
    } else if (!upperBoundAtypeFactory.areSameByClass(anno, LTLengthOf.class)) {
      return false;
    }

    List<String> sequences =
        AnnotationUtils.getElementValueArray(
            anno, upperBoundAtypeFactory.ltLengthOfValueElement, String.class);
    List<String> offsets =
        AnnotationUtils.getElementValueArray(
            anno,
            upperBoundAtypeFactory.ltLengthOfOffsetElement,
            String.class,
            Collections.emptyList());
    if (offsets.isEmpty()) {
      return sequences.size() != 1;
    }
    // UBQualifier cannot represent a malformed annotation.  The Upper Bound Checker reports a
    // malformed annotation where the programmer wrote it.
    if (sequences.size() != offsets.size()) {
      return false;
    }
    for (String offset : offsets) {
      if (OffsetEquation.createOffsetFromJavaExpression(offset).hasError()) {
        return false;
      }
    }
    return true;
  }
}
