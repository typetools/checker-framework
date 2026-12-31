package org.checkerframework.checker.nullness;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.util.TreePath;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.KeyFor;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFAbstractValue;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;

/**
 * KeyForValue holds additional information about which maps this value is a key for. This extra
 * information is required when adding the @KeyFor qualifier to the type is not a refinement of the
 * type. For example,
 *
 * <pre>
 *     {@code @NonNull Object o = map.get(param);}
 * </pre>
 *
 * <pre><code>
 * Map&lt;T, Object&gt; map = ...;
 * &lt;T&gt; T method(T param) {
 *   if (map.containsKey(param)) {
 *    &nbsp;@NonNull Object o = map.get(param);
 *     return param;
 *   }
 * }
 * </code></pre>
 *
 * Inside the if statement, {@code param} is a key for "map". This would normally be represented as
 * {@code @KeyFor("map") T}, but this is not a subtype of {@code T}, so the type cannot be refined.
 * Instead, the value for {@code param} includes "map" in the list of keyForMaps. This information
 * is used in {@link KeyForAnnotatedTypeFactory#isKeyForMap(String, ExpressionTree)}.
 */
public class KeyForValue extends CFAbstractValue<KeyForValue> {
  /**
   * The possibly-empty set of maps for which this value is a key, or null. See {@link
   * #getKeyForMaps} for when this set is non-null.
   */
  private final @Nullable Set<String> keyForMaps;

  /**
   * Create a KeyForValue.
   *
   * @param analysis the analysis
   * @param annotations the annotations
   * @param underlyingType the underlying type
   */
  public KeyForValue(
      CFAbstractAnalysis<KeyForValue, ?, ?> analysis,
      AnnotationMirrorSet annotations,
      TypeMirror underlyingType) {
    super(analysis, annotations, underlyingType);
    KeyForAnnotatedTypeFactory atypeFactory =
        (KeyForAnnotatedTypeFactory) analysis.getTypeFactory();
    if (underlyingType.getKind() == TypeKind.TYPEVAR
        || underlyingType.getKind() == TypeKind.WILDCARD) {
      AnnotationMirror keyfor = atypeFactory.getAnnotationByClass(annotations, KeyFor.class);
      if (keyfor == null) {
        keyForMaps = new LinkedHashSet<>();
      } else {
        keyForMaps =
            new LinkedHashSet<>(
                AnnotationUtils.getElementValueArray(
                    keyfor, atypeFactory.keyForValueElement, String.class));
      }
    } else {
      keyForMaps = null;
    }
  }

  /**
   * Create a KeyForValue with the given keyForMaps.
   *
   * @param analysis the analysis
   * @param annotations the annotations
   * @param underlyingType the underlying type
   * @param keyForMaps the maps for which this value is a key, or null
   */
  private KeyForValue(
      CFAbstractAnalysis<KeyForValue, ?, ?> analysis,
      AnnotationMirrorSet annotations,
      TypeMirror underlyingType,
      @Nullable Set<String> keyForMaps) {
    super(analysis, annotations, underlyingType);
    this.keyForMaps = keyForMaps;
  }

  /**
   * Returns the maps for which this value is a key. Code that reads this value uses the set only if
   * the annotations include no {@code @KeyFor} annotation.
   *
   * <p>The public constructor makes the set non-null if and only if the underlying type is a type
   * variable or a wildcard. Combining two values, as {@link #mostSpecific}, {@link
   * #greatestLowerBound}, and {@link #leastUpperBound(CFAbstractValue)} do, can also make the set
   * non-null for a value whose underlying type is not a type variable or a wildcard.
   *
   * @return the possibly-empty set of maps for which this value is a key, or null
   */
  public @Nullable Set<String> getKeyForMaps() {
    return keyForMaps;
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    return super.equals(obj)
        && obj instanceof KeyForValue other
        && Objects.equals(keyForMaps, other.keyForMaps);
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), keyForMaps);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If {@link #keyForMaps} is non-null, then {@link #upperBound(KeyForValue, TypeMirror,
   * boolean)} might refine the annotation to include the maps, even when the two operands are
   * equal.
   */
  @Override
  protected boolean isLeastUpperBoundWithItself() {
    return keyForMaps == null;
  }

  /**
   * {@inheritDoc}
   *
   * <p>This also examines the maps for which this value is a key, which need not appear in an
   * annotation.
   */
  @Override
  public boolean mightName(@Nullable VariableElement variable, @Nullable TreePath path) {
    if (super.mightName(variable, path)) {
      return true;
    }
    if (keyForMaps != null) {
      DependentTypesHelper dependentTypesHelper =
          analysis.getTypeFactory().getDependentTypesHelper();
      for (String map : keyForMaps) {
        if (dependentTypesHelper.mightName(map, variable, path)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns a value like this one, but without each map that might name {@code variable}, both in
   * its {@code @KeyFor} annotation and in the maps for which this value is a key. For example, if
   * this value is a key for "m" and "other", then the result for {@code m} is a key for "other"
   * only. The result is a supertype of this value. A {@code @KeyFor} annotation all of whose maps
   * are removed becomes {@code @UnknownKeyFor}.
   *
   * @param variable a local variable (including a formal parameter), a field, or null for an array
   *     element
   * @param path the location at which to parse the map expressions, or null to examine only their
   *     text
   * @return a value like this one, but without each map that might name {@code variable}
   */
  public KeyForValue withoutMapsNaming(
      @Nullable VariableElement variable, @Nullable TreePath path) {
    KeyForAnnotatedTypeFactory atypeFactory =
        (KeyForAnnotatedTypeFactory) analysis.getTypeFactory();
    DependentTypesHelper dependentTypesHelper = atypeFactory.getDependentTypesHelper();
    AnnotationMirrorSet newAnnotations = new AnnotationMirrorSet();
    for (AnnotationMirror anno : getAnnotations()) {
      if (atypeFactory.areSameByClass(anno, KeyFor.class)) {
        Set<String> maps = new LinkedHashSet<>();
        for (String map :
            AnnotationUtils.getElementValueArray(
                anno, atypeFactory.keyForValueElement, String.class)) {
          if (!dependentTypesHelper.mightName(map, variable, path)) {
            maps.add(map);
          }
        }
        newAnnotations.add(
            maps.isEmpty()
                ? atypeFactory.UNKNOWNKEYFOR
                : atypeFactory.createKeyForAnnotationMirrorWithValue(maps));
      } else {
        newAnnotations.add(anno);
      }
    }
    Set<String> newKeyForMaps = null;
    if (keyForMaps != null) {
      newKeyForMaps = new LinkedHashSet<>();
      for (String map : keyForMaps) {
        if (!dependentTypesHelper.mightName(map, variable, path)) {
          newKeyForMaps.add(map);
        }
      }
    }
    return new KeyForValue(analysis, newAnnotations, getUnderlyingType(), newKeyForMaps);
  }

  @Override
  protected KeyForValue upperBound(
      @Nullable KeyForValue other, TypeMirror upperBoundTypeMirror, boolean shouldWiden) {
    KeyForValue upperBound = super.upperBound(other, upperBoundTypeMirror, shouldWiden);

    if (other == null || (other.keyForMaps == null && this.keyForMaps == null)) {
      return upperBound;
    }
    KeyForAnnotatedTypeFactory atypeFactory =
        (KeyForAnnotatedTypeFactory) analysis.getTypeFactory();
    // A bottom value is a key for every map, so it is the identity for lub.
    boolean thisIsBottom = this.getAnnotations().contains(atypeFactory.KEYFORBOTTOM);
    boolean otherIsBottom = other.getAnnotations().contains(atypeFactory.KEYFORBOTTOM);
    Set<String> lubKeyForMaps;
    if (thisIsBottom && otherIsBottom) {
      return upperBound;
    } else if (thisIsBottom) {
      lubKeyForMaps = other.allKeyForMaps();
    } else if (otherIsBottom) {
      lubKeyForMaps = this.allKeyForMaps();
    } else {
      // Lub the maps for which each operand is a key, in its annotation or in its set, by
      // intersecting them.  An operand that has neither is a key for no map.
      Set<String> thisAllKeyForMaps = this.allKeyForMaps();
      Set<String> otherAllKeyForMaps = other.allKeyForMaps();
      lubKeyForMaps = new LinkedHashSet<>();
      if (thisAllKeyForMaps != null && otherAllKeyForMaps != null) {
        lubKeyForMaps.addAll(thisAllKeyForMaps);
        lubKeyForMaps.retainAll(otherAllKeyForMaps);
      }
    }
    if (lubKeyForMaps == null) {
      return upperBound;
    }
    // The maps in the lub's own annotation, if any, are also ones for which it is a key.
    Set<String> lubAnnotationMaps = upperBound.allKeyForMaps();
    if (lubAnnotationMaps != null) {
      lubKeyForMaps.addAll(lubAnnotationMaps);
    }

    // Type-checking uses the annotation rather than the set, so refine the lub's annotation to
    // include the maps.  If the lub has no annotation (it is an unannotated type variable), adding
    // one might not be a refinement.  Only @UnknownKeyFor and @KeyFor are refined.
    AnnotationMirrorSet lubAnnotations = upperBound.getAnnotations();
    AnnotationMirror lubAnno =
        qualHierarchy.findAnnotationInHierarchy(lubAnnotations, atypeFactory.UNKNOWNKEYFOR);
    if (lubAnno != null
        && !lubKeyForMaps.isEmpty()
        && (AnnotationUtils.areSame(lubAnno, atypeFactory.UNKNOWNKEYFOR)
            || atypeFactory.areSameByClass(lubAnno, KeyFor.class))) {
      AnnotationMirror keyfor = atypeFactory.createKeyForAnnotationMirrorWithValue(lubKeyForMaps);
      AnnotationMirror refinedAnno =
          qualHierarchy.greatestLowerBoundShallow(
              lubAnno, upperBoundTypeMirror, keyfor, upperBoundTypeMirror);
      if (refinedAnno != null && !AnnotationUtils.areSame(refinedAnno, lubAnno)) {
        lubAnnotations = new AnnotationMirrorSet(lubAnnotations);
        lubAnnotations.remove(lubAnno);
        lubAnnotations.add(refinedAnno);
      }
    }
    return new KeyForValue(analysis, lubAnnotations, upperBound.getUnderlyingType(), lubKeyForMaps);
  }

  @Override
  public @Nullable KeyForValue mostSpecific(
      @Nullable KeyForValue other, @Nullable KeyForValue backup) {
    KeyForValue mostSpecific = super.mostSpecific(other, backup);
    if (mostSpecific == null) {
      if (other == null) {
        return this;
      }
      // mostSpecific is null if the two types are not comparable.  This is normally
      // because one of this or other is a type variable and annotations is empty, but the
      // other annotations are not empty.  In this case, add the keyForMaps to the value with
      // no annotations and return it as most specific.
      if (other.getAnnotations().isEmpty()) {
        return other.withKeyFor(this.keyForMaps, null);
      } else if (this.getAnnotations().isEmpty()) {
        return this.withKeyFor(other.keyForMaps, null);
      }
      return null;
    }

    return mostSpecific.withKeyFor(this.keyForMaps, other == null ? null : other.keyForMaps);
  }

  /**
   * {@inheritDoc}
   *
   * <p>If this value has a set of maps, then this implementation adds the maps of a {@code @KeyFor}
   * annotation in {@code annotations} to the set rather than adding the annotation. That is because
   * code that reads the value uses the set if the value has no {@code @KeyFor} annotation, and a
   * {@code @KeyFor} annotation would hide the maps in the set. It adds the other annotations, such
   * as {@code @PolyKeyFor}, to the annotations of the result, as the overridden implementation
   * does.
   */
  @Override
  protected @Nullable KeyForValue withAnnotationsInMissingHierarchies(
      AnnotationMirrorSet annotations) {
    if (keyForMaps == null) {
      return super.withAnnotationsInMissingHierarchies(annotations);
    }
    KeyForAnnotatedTypeFactory atypeFactory =
        (KeyForAnnotatedTypeFactory) analysis.getTypeFactory();
    AnnotationMirror keyfor = atypeFactory.getAnnotationByClass(annotations, KeyFor.class);
    KeyForValue result = this;
    if (keyfor != null) {
      Set<String> maps =
          new LinkedHashSet<>(
              AnnotationUtils.getElementValueArray(
                  keyfor, atypeFactory.keyForValueElement, String.class));
      result = withKeyFor(maps, null);
    }
    AnnotationMirrorSet otherAnnotations = new AnnotationMirrorSet(annotations);
    if (keyfor != null) {
      otherAnnotations.remove(keyfor);
    }
    if (otherAnnotations.isEmpty()) {
      return result;
    }
    AnnotationMirrorSet resultAnnotations = new AnnotationMirrorSet(result.getAnnotations());
    resultAnnotations.addAll(otherAnnotations);
    return new KeyForValue(
        analysis, resultAnnotations, result.getUnderlyingType(), result.keyForMaps);
  }

  @Override
  public KeyForValue greatestLowerBound(@Nullable KeyForValue other) {
    KeyForValue glb = super.greatestLowerBound(other);
    if (other == null) {
      return glb;
    }
    // If the glb is a type variable or wildcard, its primary annotation might have been dropped.
    // If an operand has a set, then the glb might lack a @KeyFor annotation, so code that reads
    // the glb uses its set.  In either case, the glb's set must contain the maps in each
    // operand's @KeyFor annotation.
    TypeKind glbKind = glb.getUnderlyingType().getKind();
    if (glbKind != TypeKind.TYPEVAR
        && glbKind != TypeKind.WILDCARD
        && this.keyForMaps == null
        && other.keyForMaps == null) {
      return glb;
    }
    return glb.withKeyFor(this.allKeyForMaps(), other.allKeyForMaps());
  }

  /**
   * Returns the maps for which this value is a key: those in {@link #keyForMaps} and those in this
   * value's {@code @KeyFor} annotation, if any. Does not side-effect this value.
   *
   * @return a fresh set of the maps for which this value is a key, or null if none are known
   */
  private @Nullable Set<String> allKeyForMaps() {
    KeyForAnnotatedTypeFactory atypeFactory =
        (KeyForAnnotatedTypeFactory) analysis.getTypeFactory();
    AnnotationMirror keyfor = atypeFactory.getAnnotationByClass(getAnnotations(), KeyFor.class);
    if (keyfor == null) {
      return keyForMaps == null ? null : new LinkedHashSet<>(keyForMaps);
    }
    Set<String> result = new LinkedHashSet<>();
    if (keyForMaps != null) {
      result.addAll(keyForMaps);
    }
    result.addAll(
        AnnotationUtils.getElementValueArray(
            keyfor, atypeFactory.keyForValueElement, String.class));
    return result;
  }

  /**
   * Returns a value that is like this one, but whose keyForMaps also contains {@code
   * newKeyForMaps1} and {@code newKeyForMaps2}. Does not side-effect this value, which might be
   * shared by multiple stores.
   *
   * @param newKeyForMaps1 maps to add, or null
   * @param newKeyForMaps2 more maps to add, or null
   * @return a value like this one whose keyForMaps also contains {@code newKeyForMaps1} and {@code
   *     newKeyForMaps2}; it is {@code this} if this value's keyForMaps already contains both
   */
  private KeyForValue withKeyFor(
      @Nullable Set<String> newKeyForMaps1, @Nullable Set<String> newKeyForMaps2) {
    Set<String> resultKeyForMaps = unionIfLarger(keyForMaps, newKeyForMaps1, newKeyForMaps2);
    if (resultKeyForMaps == null) {
      return this;
    }
    return new KeyForValue(analysis, getAnnotations(), getUnderlyingType(), resultKeyForMaps);
  }
}
