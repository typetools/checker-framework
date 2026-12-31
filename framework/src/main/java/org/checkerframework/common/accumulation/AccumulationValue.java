package org.checkerframework.common.accumulation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.TransferResult;
import org.checkerframework.dataflow.cfg.node.Node;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;

/**
 * AccumulationValue holds additional information about accumulated facts ("values", not to be
 * confused with "Value" in the name of this class) that cannot be stored in the accumulation type,
 * because they are not a refinement of that type. This situation occurs for type variables and
 * wildcards, for which calling {@link AccumulationTransfer#accumulate(Node, TransferResult,
 * String...)} would otherwise have no effect (since the types are invariant: {@code T} is not a
 * supertype of {@code Accumulator(a) T} unless both bounds of T are supertypes of Accumulator(a)).
 * This enables an accumulation checker (or, typically, a client of that accumulation checker) to
 * resolve accumulated facts even on types that are type variables. For example, the Resource Leak
 * Checker uses this facility to check that calls to close() on variables whose type is a type
 * variable have actually occurred, such as in this example:
 *
 * <pre><code>
 *   public static &lt;T extends java.io.Closeable&gt; void close(
 *       &#064;Owning @MustCall("close") T value) throws Exception {
 *     value.close();
 *   }
 * </code></pre>
 */
public class AccumulationValue extends CFAbstractValue<AccumulationValue> {

  /**
   * The set of accumulated values, which might be empty, or null. See {@link #getAccumulatedValues}
   * for when this set is non-null.
   */
  private @Nullable Set<String> accumulatedValues = null;

  /**
   * Creates a new AccumulationValue.
   *
   * @param analysis the analysis class this value belongs to
   * @param annotations the annotations in this abstract value
   * @param underlyingType the underlying (Java) type in this abstract value
   */
  protected AccumulationValue(
      CFAbstractAnalysis<AccumulationValue, ?, ?> analysis,
      AnnotationMirrorSet annotations,
      TypeMirror underlyingType) {
    super(analysis, annotations, underlyingType);
    if (underlyingType.getKind() == TypeKind.TYPEVAR
        || underlyingType.getKind() == TypeKind.WILDCARD) {
      AccumulationAnnotatedTypeFactory typeFactory =
          (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
      AnnotationMirror accumulator = null;
      for (AnnotationMirror anm : annotations) {
        if (typeFactory.isAccumulatorAnnotation(anm)) {
          accumulator = anm;
          break;
        }
      }
      if (accumulator != null) {
        accumulatedValues = new HashSet<>(typeFactory.getAccumulatedValues(accumulator));
      }
    }
  }

  /**
   * Creates a new AccumulationValue with the given accumulated values.
   *
   * @param analysis the analysis class this value belongs to
   * @param annotations the annotations in this abstract value
   * @param underlyingType the underlying (Java) type in this abstract value
   * @param accumulatedValues the accumulated values, or null
   */
  private AccumulationValue(
      CFAbstractAnalysis<AccumulationValue, ?, ?> analysis,
      AnnotationMirrorSet annotations,
      TypeMirror underlyingType,
      @Nullable Set<String> accumulatedValues) {
    super(analysis, annotations, underlyingType);
    this.accumulatedValues = accumulatedValues;
  }

  /**
   * Returns the set of accumulated values, which might be empty, or null. When the set is non-null,
   * code that reads this value uses the set instead of the accumulator annotation in the
   * annotations.
   *
   * <p>The constructor makes the set non-null if the underlying type is a type variable or a
   * wildcard and the annotations include an accumulator annotation. Combining two values, as {@link
   * #mostSpecific}, {@link #greatestLowerBound}, and {@link #leastUpperBound(CFAbstractValue)} do,
   * can also make the set non-null for a value whose annotations include no accumulator annotation,
   * such as an unannotated type variable, or for a value whose underlying type is not a type
   * variable or a wildcard.
   *
   * @return the set (this is not a copy of the set, but an alias), or null
   */
  public @Nullable Set<String> getAccumulatedValues() {
    return accumulatedValues;
  }

  /**
   * {@inheritDoc}
   *
   * <p>If this value has a set of accumulated values, then code that reads it uses the set instead
   * of an annotation, so this implementation adds the values of an accumulator annotation in {@code
   * annotations} to the set rather than adding the annotation. It does not add a predicate
   * annotation to a value that has a set.
   */
  @Override
  protected @Nullable AccumulationValue withAnnotationsInMissingHierarchies(
      AnnotationMirrorSet annotations) {
    if (accumulatedValues == null) {
      return super.withAnnotationsInMissingHierarchies(annotations);
    }
    AccumulationAnnotatedTypeFactory typeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    Set<String> annotationValues = new HashSet<>();
    for (AnnotationMirror anm : annotations) {
      if (typeFactory.isAccumulatorAnnotation(anm)) {
        annotationValues.addAll(typeFactory.getAccumulatedValues(anm));
      }
    }
    return withAccumulatedValues(annotationValues, null);
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    return super.equals(obj)
        && obj instanceof AccumulationValue other
        && Objects.equals(accumulatedValues, other.accumulatedValues);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), accumulatedValues);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If {@link #accumulatedValues} is non-null, then {@link #upperBound(AccumulationValue,
   * TypeMirror, boolean)} might refine the annotation to include the accumulated values, even when
   * the two operands are equal.
   */
  @Override
  protected boolean isLeastUpperBoundWithItself() {
    return accumulatedValues == null;
  }

  @Override
  protected AccumulationValue upperBound(
      @Nullable AccumulationValue other, TypeMirror upperBoundTypeMirror, boolean shouldWiden) {
    AccumulationValue lub = super.upperBound(other, upperBoundTypeMirror, shouldWiden);

    if (other == null || (this.accumulatedValues == null && other.accumulatedValues == null)) {
      return lub;
    }
    AccumulationAnnotatedTypeFactory typeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    // A bottom value represents every value having been accumulated, so it is the identity for
    // lub.  Its accumulatedValues, whether null or non-null (from mostSpecific), must not shrink
    // the other's set.
    boolean thisIsBottom = this.getAnnotations().contains(typeFactory.bottom);
    boolean otherIsBottom = other.getAnnotations().contains(typeFactory.bottom);
    Set<String> lubAccumulatedValues;
    if (thisIsBottom && otherIsBottom) {
      return lub;
    } else if (thisIsBottom) {
      lubAccumulatedValues = other.allAccumulatedValues();
    } else if (otherIsBottom) {
      lubAccumulatedValues = this.allAccumulatedValues();
    } else {
      // Lub the values that each operand accumulates, in its annotation or in its set, by
      // intersecting them.  An operand that has neither accumulates no values.
      Set<String> thisAllAccumulatedValues = this.allAccumulatedValues();
      Set<String> otherAllAccumulatedValues = other.allAccumulatedValues();
      lubAccumulatedValues = new HashSet<>();
      if (thisAllAccumulatedValues != null && otherAllAccumulatedValues != null) {
        lubAccumulatedValues.addAll(thisAllAccumulatedValues);
        lubAccumulatedValues.retainAll(otherAllAccumulatedValues);
      }
    }
    if (lubAccumulatedValues == null) {
      return lub;
    }
    // The values in the lub's own annotation, if any, are also accumulated.
    Set<String> lubAnnotationValues = lub.allAccumulatedValues();
    if (lubAnnotationValues != null) {
      lubAccumulatedValues.addAll(lubAnnotationValues);
    }

    // Code that reads a value might use its annotation rather than its set, as type-checking does,
    // so refine the lub's annotation to include the accumulated values.  If the lub has no
    // annotation (it is an unannotated type variable), adding one might not be a refinement.  Only
    // an accumulator annotation, not a predicate annotation, is refined.
    AnnotationMirrorSet lubAnnotations = lub.getAnnotations();
    AnnotationMirror lubAnno =
        qualHierarchy.findAnnotationInHierarchy(lubAnnotations, typeFactory.top);
    if (lubAnno != null
        && typeFactory.isAccumulatorAnnotation(lubAnno)
        && !lubAccumulatedValues.isEmpty()) {
      AnnotationMirror accumulator =
          typeFactory.createAccumulatorAnnotation(new ArrayList<>(lubAccumulatedValues));
      AnnotationMirror refinedAnno =
          qualHierarchy.greatestLowerBoundShallow(
              lubAnno, upperBoundTypeMirror, accumulator, upperBoundTypeMirror);
      if (refinedAnno != null && !AnnotationUtils.areSame(refinedAnno, lubAnno)) {
        AnnotationMirrorSet refinedAnnotations = new AnnotationMirrorSet(lubAnnotations);
        refinedAnnotations.remove(lubAnno);
        refinedAnnotations.add(refinedAnno);
        AccumulationValue refinedLub =
            analysis.createAbstractValue(refinedAnnotations, upperBoundTypeMirror);
        if (refinedLub != null) {
          lub = refinedLub;
        }
      }
    }
    // super.upperBound may return an operand, which must not be side-effected.
    @SuppressWarnings("interning:not.interned") // checking for identity with an operand
    boolean lubIsOperand = lub == this || lub == other;
    if (lubIsOperand) {
      if (Objects.equals(lub.accumulatedValues, lubAccumulatedValues)) {
        return lub;
      }
      return new AccumulationValue(
          analysis, lub.getAnnotations(), lub.getUnderlyingType(), lubAccumulatedValues);
    }
    lub.accumulatedValues = lubAccumulatedValues;
    return lub;
  }

  @Override
  public @Nullable AccumulationValue mostSpecific(
      AccumulationValue other, AccumulationValue backup) {
    if (other == null) {
      return this;
    }
    AccumulationValue mostSpecific = super.mostSpecific(other, backup);
    if (mostSpecific != null) {
      return mostSpecific.withAccumulatedValues(this.accumulatedValues, other.accumulatedValues);
    }

    // mostSpecific is null if the two types are not comparable.  This is normally
    // because one of this or other is a type variable with no annotations, but the
    // other annotations are non-empty.  In this case, add the accumulatedValues to the
    // value with no annotations and return it as most specific.
    if (other.getAnnotations().isEmpty()) {
      return other.withAccumulatedValues(this.accumulatedValues, null);
    } else if (this.getAnnotations().isEmpty()) {
      return this.withAccumulatedValues(other.accumulatedValues, null);
    }
    return null;
  }

  @Override
  public AccumulationValue greatestLowerBound(@Nullable AccumulationValue other) {
    AccumulationValue glb = super.greatestLowerBound(other);
    if (other == null) {
      return glb;
    }
    // A bottom value represents every value having been accumulated; a set would weaken it.
    AnnotationMirror bottom = ((AccumulationAnnotatedTypeFactory) analysis.getTypeFactory()).bottom;
    if (glb.getAnnotations().contains(bottom)) {
      return glb;
    }
    // If the glb is a type variable or wildcard, its primary annotation might have been dropped.
    // If an operand has a set, then code that reads the glb uses the glb's set instead of its
    // annotation.  In either case, the glb's set must contain the values that each operand's
    // annotation accumulates.
    TypeKind glbKind = glb.getUnderlyingType().getKind();
    if (glbKind != TypeKind.TYPEVAR
        && glbKind != TypeKind.WILDCARD
        && this.accumulatedValues == null
        && other.accumulatedValues == null) {
      return glb;
    }
    return glb.withAccumulatedValues(this.allAccumulatedValues(), other.allAccumulatedValues());
  }

  /**
   * Returns the values accumulated by this value: those in {@link #accumulatedValues} and those in
   * this value's accumulator annotation, if any. Does not side-effect this value.
   *
   * @return a fresh set of the values accumulated by this value, or null if none are known
   */
  private @Nullable Set<String> allAccumulatedValues() {
    Set<String> result = accumulatedValues == null ? null : new HashSet<>(accumulatedValues);
    AccumulationAnnotatedTypeFactory typeFactory =
        (AccumulationAnnotatedTypeFactory) analysis.getTypeFactory();
    for (AnnotationMirror anm : getAnnotations()) {
      if (typeFactory.isAccumulatorAnnotation(anm)) {
        if (result == null) {
          result = new HashSet<>();
        }
        result.addAll(typeFactory.getAccumulatedValues(anm));
        break;
      }
    }
    return result;
  }

  /**
   * Returns a value that is like this one, but whose {@link #accumulatedValues} also contains
   * {@code newAccumulatedValues1} and {@code newAccumulatedValues2}, and also the values in this
   * value's annotation if this value has no set. Does not side-effect this value, which might be
   * shared by multiple stores.
   *
   * @param newAccumulatedValues1 accumulated values to add, or null
   * @param newAccumulatedValues2 more accumulated values to add, or null
   * @return a value like this one whose accumulatedValues also contains {@code
   *     newAccumulatedValues1} and {@code newAccumulatedValues2}; it is {@code this} if this
   *     value's accumulatedValues already contains both
   */
  private AccumulationValue withAccumulatedValues(
      @Nullable Set<String> newAccumulatedValues1, @Nullable Set<String> newAccumulatedValues2) {
    Set<String> resultAccumulatedValues =
        unionIfLarger(accumulatedValues, newAccumulatedValues1, newAccumulatedValues2);
    if (resultAccumulatedValues == null) {
      return this;
    }
    if (accumulatedValues == null) {
      // Code that reads the result uses its set instead of its annotation, so the set must also
      // contain the values in this value's annotation.
      Set<String> annotationValues = allAccumulatedValues();
      if (annotationValues != null) {
        resultAccumulatedValues.addAll(annotationValues);
      }
    }
    return new AccumulationValue(
        analysis, getAnnotations(), getUnderlyingType(), resultAccumulatedValues);
  }

  /**
   * Returns a value that is like this one, but that also retains the set of accumulated values of
   * {@code oldValue}, if it has one, together with {@code newlyAccumulated}. Use this when this
   * value replaces {@code oldValue}, for example when this value's predicate replaces the predicate
   * of {@code oldValue} after an accumulation. The set can contain values, such as {@code "a ||
   * b"}, that a predicate cannot express, and accumulation is monotonic, so they remain
   * accumulated. Does not side-effect this value or {@code oldValue}.
   *
   * @param oldValue the value that this value replaces, or null
   * @param newlyAccumulated values accumulated since {@code oldValue}
   * @return a value like this one that retains the set of {@code oldValue}; it is {@code this} if
   *     {@code oldValue} has no set
   */
  /*package-private*/ AccumulationValue retainingAccumulatedValuesOf(
      @Nullable AccumulationValue oldValue, Collection<String> newlyAccumulated) {
    if (oldValue == null || oldValue.accumulatedValues == null) {
      return this;
    }
    return withAccumulatedValues(oldValue.accumulatedValues, new HashSet<>(newlyAccumulated));
  }

  @Override
  public String toString() {
    String superToString = super.toString();
    // remove last '}'
    superToString = superToString.substring(0, superToString.length() - 1);
    return superToString
        + ", "
        + "["
        + (accumulatedValues == null
            ? "null"
            : String.join(", ", accumulatedValues.toArray(new String[0])))
        + "] }";
  }
}
