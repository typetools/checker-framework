package org.checkerframework.framework.flow;

import com.sun.source.util.TreePath;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.AbstractValue;
import org.checkerframework.dataflow.analysis.Analysis;
import org.checkerframework.dataflow.qual.Pure;
import org.checkerframework.dataflow.qual.SideEffectFree;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.dependenttypes.DependentTypesHelper;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;

/**
 * An implementation of an abstract value used by the Checker Framework
 * org.checkerframework.dataflow analysis.
 *
 * <p>A value holds a set of annotations and a type mirror. The set of annotations represents the
 * primary annotation on a type; therefore, the set of annotations must have an annotation for each
 * hierarchy unless the type mirror is a type variable or a wildcard that extends a type variable.
 * Both type variables and wildcards can be missing a primary annotation. For this set of
 * annotations, there is an additional constraint that only wildcards that extend type variables can
 * be missing annotations.
 *
 * <p>In order to compute {@link #leastUpperBound(CFAbstractValue)} and {@link
 * #mostSpecific(CFAbstractValue, CFAbstractValue)}, the case where one value has an annotation in a
 * hierarchy and the other does not must be handled. For type variables, the {@link
 * AnnotatedTypeVariable} for the declaration of the type variable is used. The {@link
 * AnnotatedTypeVariable} is computed using the type mirror. For wildcards, it is not always
 * possible to get the {@link AnnotatedWildcardType} for the type mirror. However, a
 * CFAbstractValue's type mirror is only a wildcard if the type of some expression is a wildcard.
 * The type of an expression is only a wildcard because the Checker Framework does not implement
 * capture conversion. For these uses of uncaptured wildcards, only the primary annotation on the
 * upper bound is ever used. So, the set of annotations represents the primary annotation on the
 * wildcard's upper bound. If that upper bound is a type variable, then the set of annotations could
 * be missing an annotation in a hierarchy.
 *
 * @param <V> the values that this CFAbstractValue wraps
 */
public abstract class CFAbstractValue<V extends CFAbstractValue<V>> implements AbstractValue<V> {

  /** The analysis class this value belongs to. */
  protected final CFAbstractAnalysis<V, ?, ?> analysis;

  /** The type factory. */
  protected final AnnotatedTypeFactory atypeFactory;

  /** The qualifier hierarchy. */
  protected final QualifierHierarchy qualHierarchy;

  /** The underlying (Java) type in this abstract value. */
  protected final TypeMirror underlyingType;

  /**
   * The annotations in this abstract value. Its size is the same as the number of hierarchies, with
   * two exceptions. First, some typekinds are excluded by {@link #canBeMissingAnnotations}. Second,
   * it can be empty if, when creating this CFAbstractValue, true was passed for the {@code
   * permitEmptyAnnotations} formal parameter.
   */
  protected final AnnotationMirrorSet annotations;

  /**
   * Creates a new CFAbstractValue.
   *
   * @param analysis the analysis class this value belongs to
   * @param annotations the annotations in this abstract value
   * @param underlyingType the underlying (Java) type in this abstract value
   */
  @SuppressWarnings("this-escape")
  protected CFAbstractValue(
      CFAbstractAnalysis<V, ?, ?> analysis,
      AnnotationMirrorSet annotations,
      TypeMirror underlyingType) {
    this.analysis = analysis;
    this.atypeFactory = analysis.getTypeFactory();
    this.qualHierarchy = atypeFactory.getQualifierHierarchy();
    this.annotations = annotations;
    this.underlyingType = underlyingType;

    assert hasAnnotationFromEveryHierarchy(annotations, underlyingType, atypeFactory)
        : "Attempted to create incomplete CFAbstractValue: "
            + (underlyingType + " [" + underlyingType.getClass().getSimpleName() + "]")
            + (" annotations: " + annotations)
            + (" missing hierarchies: "
                + missingAnnotations(annotations, underlyingType, atypeFactory));
  }

  /**
   * Returns true if the set has an annotation from every hierarchy (or if it doesn't need to);
   * returns false if the set is missing an annotation from some hierarchy.
   *
   * <p>Method {@link #missingAnnotations} provides better diagnostics but is less efficient.
   *
   * @param annos a set of annotations
   * @param typeMirror where the annotations are written
   * @param atypeFactory the type factory
   * @return true if no annotations are missing
   */
  public static boolean hasAnnotationFromEveryHierarchy(
      AnnotationMirrorSet annos, TypeMirror typeMirror, AnnotatedTypeFactory atypeFactory) {

    boolean canBeMissing = canBeMissingAnnotations(typeMirror);
    if (canBeMissing) {
      return true;
    }

    if (annos.isEmpty()) {
      return false;
    }

    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror anno = qualHierarchy.findAnnotationInHierarchy(annos, top);
      if (anno == null) {
        return false;
      }
    }

    return true;
  }

  /**
   * Returns the union of the given sets, or null if the union is within {@code base}. That is,
   * returns null if {@code base} already contains {@code set1} and {@code set2}. A null argument
   * represents the empty set. Does not side-effect any argument.
   *
   * <p>This is useful for subclasses whose values hold a set in addition to annotations, since
   * values must not be side-effected.
   *
   * @param base a set, or null
   * @param set1 a set, or null
   * @param set2 a set, or null
   * @return the union of the given sets, or null if the union is within {@code base}
   */
  protected static @Nullable Set<String> unionIfLarger(
      @Nullable Set<String> base, @Nullable Set<String> set1, @Nullable Set<String> set2) {
    if (isSubset(set1, base) && isSubset(set2, base)) {
      return null;
    }
    Set<String> result = new LinkedHashSet<>();
    if (base != null) {
      result.addAll(base);
    }
    if (set1 != null) {
      result.addAll(set1);
    }
    if (set2 != null) {
      result.addAll(set2);
    }
    return result;
  }

  /**
   * Returns true if {@code subset} is a subset of {@code superset}. Null represents the empty set.
   *
   * @param subset a set, or null
   * @param superset a set, or null
   * @return true if {@code subset} is a subset of {@code superset}
   */
  private static boolean isSubset(@Nullable Set<String> subset, @Nullable Set<String> superset) {
    return subset == null || subset.isEmpty() || (superset != null && superset.containsAll(subset));
  }

  /**
   * Returns a set of top annotations -- one for every hierarchy where {@code annos} should have an
   * annotation but does not. For efficiency, never returns an empty set -- returns null instead.
   *
   * @param annos a set of annotations
   * @param typeMirror where the annotations are written
   * @param atypeFactory the type factory
   * @return top annotations for hierarchies where {@code annos} is missing an annotation, or null
   */
  public static @Nullable AnnotationMirrorSet missingAnnotations(
      AnnotationMirrorSet annos, TypeMirror typeMirror, AnnotatedTypeFactory atypeFactory) {

    boolean canBeMissing = canBeMissingAnnotations(typeMirror);
    if (canBeMissing) {
      return null;
    }

    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
    AnnotationMirrorSet missingHierarchy = null;
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror anno = qualHierarchy.findAnnotationInHierarchy(annos, top);
      if (anno == null) {
        if (missingHierarchy == null) {
          missingHierarchy = new AnnotationMirrorSet();
        }
        missingHierarchy.add(top);
      }
    }

    return missingHierarchy;
  }

  /**
   * Returns true if the set of annotations can be missing an annotation for any hierarchy.
   *
   * @return true if the set of annotations can be missing an annotation
   */
  public boolean canBeMissingAnnotations() {
    return canBeMissingAnnotations(underlyingType);
  }

  /**
   * Returns true if it is OK for the given type mirror not to be annotated, such as for VOID, NONE,
   * PACKAGE, TYPEVAR, and some WILDCARD.
   *
   * @param typeMirror a type
   * @return true if it is OK for the given type mirror not to be annotated
   */
  private static boolean canBeMissingAnnotations(TypeMirror typeMirror) {
    if (typeMirror == null) {
      return false;
    }
    if (typeMirror.getKind() == TypeKind.VOID
        || typeMirror.getKind() == TypeKind.NONE
        || typeMirror.getKind() == TypeKind.PACKAGE) {
      return true;
    }
    if (typeMirror.getKind() == TypeKind.WILDCARD) {
      return canBeMissingAnnotations(((WildcardType) typeMirror).getExtendsBound());
    }
    return typeMirror.getKind() == TypeKind.TYPEVAR;
  }

  /**
   * Returns a set of annotations. If {@link #canBeMissingAnnotations()} returns true, then the set
   * of annotations might not have an annotation for every hierarchy.
   *
   * <p>To get the single annotation in a particular hierarchy, use {@link
   * QualifierHierarchy#findAnnotationInHierarchy}.
   *
   * @return a set of annotations
   */
  @Pure
  public AnnotationMirrorSet getAnnotations() {
    return annotations;
  }

  @Pure
  public TypeMirror getUnderlyingType() {
    return underlyingType;
  }

  /**
   * Returns a value that is like this one, but that also records the facts that {@code annotations}
   * express. Each element of {@code annotations} is in a hierarchy in which this value has no
   * annotation. Does not side-effect this value.
   *
   * <p>This implementation returns a value whose annotations are this value's and {@code
   * annotations}. A subclass that adds state should override this method to retain that state. A
   * subclass that records such facts in that state instead can return a value that records them
   * there, or this value if it already records them.
   *
   * @param annotations annotations in hierarchies in which this value has no annotation
   * @return a value like this one that also records the facts that {@code annotations} express, or
   *     null if no such value can be created
   */
  protected @Nullable V withAnnotationsInMissingHierarchies(AnnotationMirrorSet annotations) {
    AnnotationMirrorSet resultAnnotations = new AnnotationMirrorSet(this.annotations);
    resultAnnotations.addAll(annotations);
    return analysis.createAbstractValue(resultAnnotations, underlyingType);
  }

  /**
   * Returns a value like this one, except that it uses the annotation of {@code preferred} in each
   * hierarchy where the only common subtype of the two values' annotations is the bottom qualifier.
   * More precisely, in each such hierarchy the result has the annotation that {@link
   * QualifierHierarchy#combineFacts} returns when the annotation of {@code preferred} is the
   * preferred one. Does not side-effect this value.
   *
   * @param preferred a value whose annotations take precedence
   * @return a value like this one, but with the annotations of {@code preferred} where the two
   *     values have only the bottom qualifier in common
   */
  @SuppressWarnings("unchecked") // `this` has type V
  /*package-private*/ V preferringWhereIncompatible(V preferred) {
    QualifierHierarchy qualHierarchy = analysis.getTypeFactory().getQualifierHierarchy();
    AnnotationMirrorSet resultAnnotations = null;
    for (AnnotationMirror anno : annotations) {
      AnnotationMirror preferredAnno =
          qualHierarchy.findAnnotationInSameHierarchy(preferred.getAnnotations(), anno);
      if (preferredAnno != null && qualHierarchy.onlyCommonSubtypeIsBottom(preferredAnno, anno)) {
        if (resultAnnotations == null) {
          resultAnnotations = new AnnotationMirrorSet(annotations);
        }
        resultAnnotations.remove(anno);
        resultAnnotations.add(qualHierarchy.combineFacts(preferredAnno, anno));
      }
    }
    if (resultAnnotations == null) {
      return (V) this;
    }
    V result = analysis.createAbstractValue(resultAnnotations, underlyingType);
    return result == null ? (V) this : result;
  }

  /**
   * Returns true if this value might state a fact that names {@code variable}, which is a local
   * variable (including a formal parameter) or a field. When {@code variable} is reassigned, such a
   * fact describes its old value, so the analysis discards this value (see {@link
   * CFAbstractStore#removeValuesThatMightName}).
   *
   * <p>This implementation examines the dependent type annotations of this value (see {@link
   * DependentTypesHelper#mightName(java.util.Collection, VariableElement, TreePath)}). A subclass
   * that holds other facts that name variables must override this method to examine them, too.
   *
   * @param variable a local variable (including a formal parameter) or a field
   * @param path the location at which to parse the expressions in the facts, or null to examine
   *     only their text
   * @return true if this value might state a fact that names {@code variable}
   */
  public boolean mightName(VariableElement variable, @Nullable TreePath path) {
    return analysis
        .getTypeFactory()
        .getDependentTypesHelper()
        .mightName(annotations, variable, path);
  }

  /**
   * {@inheritDoc}
   *
   * <p>A subclass that adds state must override this method and {@link #hashCode} to account for
   * that state. The dataflow analysis uses {@code equals} to determine whether it has reached a
   * fixed point, so ignoring some state could stop the analysis before that state has stabilized.
   * Furthermore, the least upper bound of two equal values may be the receiver, so ignoring some
   * state would discard that state of the argument.
   */
  @SuppressWarnings({"interning:not.interned", "TypeEquals"}) // efficiency pre-test
  @Override
  public boolean equals(@Nullable Object obj) {
    if (this == obj) {
      return true;
    }
    if (!(obj instanceof CFAbstractValue<?> other) || this.getClass() != other.getClass()) {
      return false;
    }

    if (this.getUnderlyingType() != other.getUnderlyingType()
        && !analysis.getTypes().isSameType(this.getUnderlyingType(), other.getUnderlyingType())) {
      return false;
    }
    return AnnotationUtils.areSame(this.getAnnotations(), other.getAnnotations());
  }

  @Pure
  @Override
  public int hashCode() {
    return Objects.hash(getAnnotations(), underlyingType);
  }

  /**
   * Returns the string representation, using fully-qualified names.
   *
   * @return the string representation, using fully-qualified names
   */
  @SideEffectFree
  public String toStringFullyQualified() {
    return "CFAV{" + annotations + ", " + underlyingType + '}';
  }

  /**
   * Returns the string representation, using simple (not fully-qualified) names.
   *
   * @return the string representation, using simple (not fully-qualified) names
   */
  @SideEffectFree
  public String toStringSimple() {
    return "CFAV{"
        + AnnotationUtils.toStringSimple(annotations)
        + ", "
        + TypesUtils.simpleTypeName(underlyingType)
        + '}';
  }

  /**
   * Returns the string representation.
   *
   * @return the string representation
   */
  @SideEffectFree
  @Override
  public String toString() {
    return toStringSimple();
  }

  /**
   * Returns the more specific of two values {@code this} and {@code other}. If they do not contain
   * information for all hierarchies, then it is possible that information from both {@code this}
   * and {@code other} is taken.
   *
   * <p>If neither of the two is more specific for one of the hierarchies (i.e., if the two are
   * incomparable as determined by {@link QualifierHierarchy#isSubtypeShallow(AnnotationMirror,
   * TypeMirror, AnnotationMirror, TypeMirror)}), then the respective value from {@code backup} is
   * used.
   *
   * @param other the other value to obtain information from
   * @param backup the value to use if {@code this} and {@code other} are incomparable
   * @return the more specific of two values {@code this} and {@code other}
   */
  public V mostSpecific(@Nullable V other, @Nullable V backup) {
    if (other == null) {
      @SuppressWarnings("unchecked")
      V v = (V) this;
      return v;
    }
    TypeMirror mostSpecifTypeMirror = mostSpecificUnderlyingType(other);

    MostSpecificVisitor ms = new MostSpecificVisitor(backup);
    AnnotationMirrorSet mostSpecific =
        ms.combineSets(
            this.getUnderlyingType(),
            this.getAnnotations(),
            other.getUnderlyingType(),
            other.getAnnotations(),
            canBeMissingAnnotations(mostSpecifTypeMirror));
    if (ms.error) {
      return backup;
    }
    return analysis.createAbstractValue(mostSpecific, mostSpecifTypeMirror);
  }

  /**
   * Returns the more specific of the underlying types of {@code this} and {@code other}, or the
   * underlying type of {@code this} if neither is more specific.
   *
   * @param other another value
   * @return the more specific of the underlying types of {@code this} and {@code other}
   */
  private TypeMirror mostSpecificUnderlyingType(V other) {
    Types types = analysis.getTypes();
    TypeMirror thisType = this.getUnderlyingType();
    TypeMirror otherType = other.getUnderlyingType();
    if (types.isAssignable(thisType, otherType)) {
      return thisType;
    } else if (types.isAssignable(otherType, thisType)) {
      return otherType;
    } else if (TypesUtils.isErasedSubtype(thisType, otherType, types)) {
      return thisType;
    } else if (TypesUtils.isErasedSubtype(otherType, thisType, types)) {
      return otherType;
    } else {
      return thisType;
    }
  }

  /**
   * Returns the more specific of the underlying types of {@code this} and {@code other}. If neither
   * is more specific than the other, or if each is, then returns the one whose string
   * representation is lexicographically smaller, or, for distinct type variables or classes with
   * the same name, the one whose declaration's string representation is smaller (see {@link
   * #declarationString}). The result does not depend on the order of the two values, which makes
   * {@link #greatestLowerBound} commutative.
   *
   * @param other another value
   * @return the more specific of the underlying types of {@code this} and {@code other}, or the one
   *     whose string representation is smaller if neither is more specific
   */
  private TypeMirror moreSpecificUnderlyingTypeCommutative(V other) {
    Types types = analysis.getTypes();
    TypeMirror thisType = this.getUnderlyingType();
    TypeMirror otherType = other.getUnderlyingType();
    boolean thisIsMoreSpecific =
        types.isAssignable(thisType, otherType)
            || TypesUtils.isErasedSubtype(thisType, otherType, types);
    boolean otherIsMoreSpecific =
        types.isAssignable(otherType, thisType)
            || TypesUtils.isErasedSubtype(otherType, thisType, types);
    if (thisIsMoreSpecific && !otherIsMoreSpecific) {
      return thisType;
    } else if (otherIsMoreSpecific && !thisIsMoreSpecific) {
      return otherType;
    } else {
      int cmp = thisType.toString().compareTo(otherType.toString());
      if (cmp == 0) {
        // Distinct type variables can have the same name, such as `T` declared by two classes.
        cmp = declarationString(thisType).compareTo(declarationString(otherType));
      }
      return cmp <= 0 ? thisType : otherType;
    }
  }

  /**
   * Returns a string that distinguishes {@code type} from other types with the same string
   * representation. For a type variable, the string includes the elements that enclose the type
   * variable's declaration, such as its declaring class or method and the enclosing classes and
   * package. For a class or interface type, it includes the binary name of the class. For any other
   * type, it is the string representation of {@code type}.
   *
   * <p>A class is represented by its binary name, such as {@code C$1L}, because two local classes
   * in the same method can have the same simple name.
   *
   * @param type a type
   * @return a string that distinguishes the declaration of {@code type}, if it is a type variable
   *     or a class or interface type
   */
  private String declarationString(TypeMirror type) {
    Elements elements = analysis.getEnv().getElementUtils();
    if (type instanceof DeclaredType declaredType
        && declaredType.asElement() instanceof TypeElement typeElement) {
      return type + " " + elements.getBinaryName(typeElement);
    }
    if (type.getKind() != TypeKind.TYPEVAR) {
      return type.toString();
    }
    StringBuilder result = new StringBuilder(type.toString());
    for (Element enclosing = ((TypeVariable) type).asElement().getEnclosingElement();
        enclosing != null;
        enclosing = enclosing.getEnclosingElement()) {
      result.append(" in ");
      if (enclosing instanceof TypeElement typeElement) {
        result.append(elements.getBinaryName(typeElement));
      } else {
        result.append(enclosing);
      }
      if (enclosing.getKind() == ElementKind.PACKAGE || enclosing.getKind() == ElementKind.MODULE) {
        break;
      }
    }
    return result.toString();
  }

  /** Computes the most specific annotations. */
  private class MostSpecificVisitor extends AnnotationSetCombiner {
    /** True if this visitor was unable to find a most specific annotation. */
    boolean error = false;

    /** Set of annotations to use if a most specific value cannot be found. */
    final AnnotationMirrorSet backupAMSet;

    /**
     * Creates a {@link MostSpecificVisitor}.
     *
     * @param backup value to use if no most specific value is found
     */
    public MostSpecificVisitor(@Nullable V backup) {
      if (backup != null) {
        this.backupAMSet = backup.getAnnotations();
        // this.backupTypeMirror = backup.getUnderlyingType();
        // this.backupAtv = getTypeVar(backupTypeMirror);
      } else {
        // this.backupAtv = null;
        // this.backupTypeMirror = null;
        this.backupAMSet = null;
      }
    }

    /**
     * Returns the backup annotation that is in the same hierarchy as {@code top}.
     *
     * @param top an annotation
     * @return the backup annotation that is in the same hierarchy as {@code top}
     */
    private @Nullable AnnotationMirror getBackupAnnoIn(AnnotationMirror top) {
      if (backupAMSet == null) {
        // If there is no backup value, but one is required, then the resulting set will
        // not be the most specific.  Indicate this with the error.
        error = true;
        return null;
      }
      return qualHierarchy.findAnnotationInHierarchy(backupAMSet, top);
    }

    @Override
    protected @Nullable AnnotationMirror combineTwoAnnotations(
        AnnotationMirror a,
        TypeMirror aTypeMirror,
        AnnotationMirror b,
        TypeMirror bTypeMirror,
        AnnotationMirror top) {
      if (aTypeMirror == null) {
        throw new NullPointerException("combineTwoAnnotations: aTypeMirror==null");
      }
      if (bTypeMirror == null) {
        throw new NullPointerException("combineTwoAnnotations: bTypeMirror==null");
      }
      GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf = analysis.getTypeFactory();
      if (gatf.hasQualifierParameterInHierarchy(TypesUtils.getTypeElement(aTypeMirror), top)
          && gatf.hasQualifierParameterInHierarchy(TypesUtils.getTypeElement(bTypeMirror), top)) {
        // Both types have qualifier parameters, so they are related by invariance rather
        // than subtyping.
        if (qualHierarchy.isSubtypeShallow(a, aTypeMirror, b, bTypeMirror)
            && qualHierarchy.isSubtypeShallow(b, bTypeMirror, a, aTypeMirror)) {
          return b;
        }
      } else if (qualHierarchy.isSubtypeShallow(a, aTypeMirror, b, bTypeMirror)) {
        // `a` may not be a subtype of `b`, if one of the type mirrors isn't relevant,
        // so return the lower of the two.
        return lowestQualifier(a, b);
      } else if (qualHierarchy.isSubtypeShallow(b, bTypeMirror, a, aTypeMirror)) {
        // `b` may not be a subtype of `a`, if one of the type mirrors isn't relevant,
        // so return the lower of the two.
        return lowestQualifier(a, b);
      }
      return getBackupAnnoIn(top);
    }

    /**
     * Returns the qualifier that is the lowest in the hierarchy. If the two qualifiers are not
     * comparable, then returns the qualifier that is ordered first by {@link
     * AnnotationUtils#compareAnnotationMirrors(AnnotationMirror, AnnotationMirror)}.
     *
     * <p>This is similar to glb, but one of the given qualifiers is always returned.
     *
     * @param qual1 a qualifier
     * @param qual2 a qualifier
     * @return the qualifier that is the lowest in the hierarchy
     */
    private final AnnotationMirror lowestQualifier(AnnotationMirror qual1, AnnotationMirror qual2) {
      if (qualHierarchy.isSubtypeQualifiersOnly(qual1, qual2)) {
        return qual1;
      } else if (qualHierarchy.isSubtypeQualifiersOnly(qual2, qual1)) {
        return qual2;
      } else {
        int i = AnnotationUtils.compareAnnotationMirrors(qual1, qual2);
        if (i > 0) {
          return qual2;
        } else {
          return qual1;
        }
      }
    }

    @Override
    protected @Nullable AnnotationMirror combineTwoTypeVarsUsingExtendsBounds(
        AnnotatedTypeVariable aAtv, AnnotatedTypeVariable bAtv, AnnotationMirror top) {
      AnnotationMirror aUB = aAtv.getAnnotationInHierarchy(top);
      AnnotationMirror bUB = bAtv.getAnnotationInHierarchy(top);
      TypeMirror aTM = aAtv.getUnderlyingType();
      TypeMirror bTM = bAtv.getUnderlyingType();
      return combineTwoAnnotations(aUB, aTM, bUB, bTM, top);
    }

    @Override
    protected @Nullable AnnotationMirror combineAnnotationWithTypeVar(
        AnnotationMirror annotation,
        AnnotatedTypeVariable typeVar,
        AnnotationMirror top,
        boolean canCombinedSetBeMissingAnnos) {

      AnnotationMirror upperBound = typeVar.getAnnotationInHierarchy(top);

      if (!canCombinedSetBeMissingAnnos) {
        TypeVariable typeVarTM = typeVar.getUnderlyingType();
        return combineTwoAnnotations(annotation, typeVarTM, upperBound, typeVarTM, top);
      }

      TypeMirror upperBoundTM = typeVar.getUpperBound().getUnderlyingType();
      TypeMirror typeVarTM = typeVar.getUnderlyingType();
      if (qualHierarchy.isSubtypeShallow(upperBound, upperBoundTM, annotation, typeVarTM)) {
        // no anno is more specific than anno
        return null;
      }
      AnnotationMirrorSet lBSet =
          AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, typeVar);
      AnnotationMirror lowerBound = qualHierarchy.findAnnotationInHierarchy(lBSet, top);
      TypeMirror lowerBoundTM = typeVar.getLowerBound().getUnderlyingType();
      if (qualHierarchy.isSubtypeShallow(annotation, typeVarTM, lowerBound, lowerBoundTM)) {
        return lowestQualifier(annotation, lowerBound);
      } else {
        return getBackupAnnoIn(top);
      }
    }
  }

  /**
   * {@inheritDoc}
   *
   * <p>Subclasses should override {@link #upperBound(CFAbstractValue, TypeMirror, boolean)} instead
   * of this method.
   */
  @Override
  public final V leastUpperBound(@Nullable V other) {
    return upperBound(other, false);
  }

  /**
   * Computes the least upper bound of two abstract values. The returned value has a Java type of
   * {@code typeMirror}. {@code typeMirror} should be an upper bound of the Java types of {@code
   * this} and {@code other}, but it does not have to be the least upper bound.
   *
   * <p>Subclasses should override {@link #upperBound(CFAbstractValue, TypeMirror, boolean)} instead
   * of this method.
   *
   * @param other another value
   * @param typeMirror the underlying Java type of the returned value, which might or might not be
   *     the least upper bound
   * @return the least upper bound of two abstract values
   */
  public final V leastUpperBound(@Nullable V other, TypeMirror typeMirror) {
    return upperBound(other, typeMirror, false);
  }

  /**
   * Computes an upper bound of two values that is wider than the least upper bound of the two
   * values. Used to jump to a higher abstraction to allow faster termination of the fixed point
   * computations in {@link Analysis}.
   *
   * <p>A particular analysis might not require widening and should implement this method by calling
   * leastUpperBound.
   *
   * <p><em>Important</em>: This method must fulfill the following contract:
   *
   * <ul>
   *   <li>Does not change {@code this}.
   *   <li>Does not change {@code previous}.
   *   <li>Returns {@code this} if {@code previous} is null; otherwise returns a fresh object which
   *       is not aliased yet.
   *   <li>Returns an object of the same (dynamic) type as {@code this}, even if the signature is
   *       more permissive.
   *   <li>Is commutative.
   * </ul>
   *
   * Subclasses should override {@link #upperBound(CFAbstractValue, TypeMirror, boolean)} instead of
   * this method.
   *
   * @param previous must be the previous value
   * @return an upper bound of two values that is wider than the least upper bound of the two values
   */
  public final V widenUpperBound(@Nullable V previous) {
    return upperBound(previous, true);
  }

  /**
   * Returns the least upper bound of this and {@code other}.
   *
   * @param other an abstract value
   * @param shouldWiden true if the lub should perform widening
   * @return the least upper bound of this and {@code other}
   */
  private V upperBound(@Nullable V other, boolean shouldWiden) {
    if (other == null) {
      @SuppressWarnings("unchecked")
      V v = (V) this;
      return v;
    }
    // The least upper bound of a value and itself is that value.  This improves efficiency when
    // merging the stores at a control-flow join point.  The shortcut does not apply to widening,
    // because QualifierHierarchy.widenedUpperBound is permitted to return a strict supertype of the
    // least upper bound.  The shortcut does not apply to a wildcard, not even when `this == other`:
    // TypesUtils.leastUpperBound replaces a wildcard by its upper bound, so the upper bound of a
    // wildcard value and itself has a different underlying type.
    if (!shouldWiden
        && underlyingType.getKind() != TypeKind.WILDCARD
        && isLeastUpperBoundWithItself()
        && this.equals(other)) {
      @SuppressWarnings("unchecked")
      V v = (V) this;
      return v;
    }
    ProcessingEnvironment processingEnv = atypeFactory.getProcessingEnv();
    TypeMirror lubTypeMirror =
        TypesUtils.leastUpperBound(
            this.getUnderlyingType(), other.getUnderlyingType(), processingEnv);
    return upperBound(other, lubTypeMirror, shouldWiden);
  }

  /**
   * Returns true if the least upper bound of this value and a value equal to it (according to
   * {@link #equals}) is this value. If this returns true, then {@link #leastUpperBound} may return
   * {@code this} without calling {@link #upperBound(CFAbstractValue, TypeMirror, boolean)}.
   *
   * <p>A subclass whose {@link #upperBound(CFAbstractValue, TypeMirror, boolean)} can return a
   * value that differs from equal operands (for example, by refining the annotations) must override
   * this method to return false in that case.
   *
   * @return true if the least upper bound of this value and an equal value is this value
   */
  protected boolean isLeastUpperBoundWithItself() {
    return true;
  }

  /**
   * Returns an upper bound of {@code this} and {@code other}. The underlying type of the value
   * returned is {@code upperBoundTypeMirror}. If {@code shouldWiden} is false, this method returns
   * the least upper bound of {@code this} and {@code other}.
   *
   * <p>This is the implementation of {@link #leastUpperBound(CFAbstractValue, TypeMirror)}, {@link
   * #leastUpperBound(CFAbstractValue)}, {@link #widenUpperBound(CFAbstractValue)}, and {@link
   * #upperBound(CFAbstractValue, boolean)}. Subclasses can override it.
   *
   * @param other an abstract value
   * @param upperBoundTypeMirror the underlying type of the returned value
   * @param shouldWiden true if the method should perform widening
   * @return an upper bound of this and {@code other}
   */
  protected V upperBound(@Nullable V other, TypeMirror upperBoundTypeMirror, boolean shouldWiden) {
    ValueLub valueLub = new ValueLub(shouldWiden);
    AnnotationMirrorSet lub =
        valueLub.combineSets(
            this.getUnderlyingType(),
            this.getAnnotations(),
            other.getUnderlyingType(),
            other.getAnnotations(),
            canBeMissingAnnotations(upperBoundTypeMirror));
    return analysis.createAbstractValue(lub, upperBoundTypeMirror);
  }

  /**
   * Computes the least upper bound or, if {@code shouldWiden} is true, an upper bound of two sets
   * of annotations. The computation accounts for sets that are missing annotations in hierarchies.
   */
  protected class ValueLub extends AnnotationSetCombiner {

    /**
     * If true, this class computes an upper bound; if false, this class computes the least upper
     * bound.
     */
    private final boolean widen;

    /**
     * Creates a {@link ValueLub}.
     *
     * @param shouldWiden if true, this class computes an upper bound
     */
    public ValueLub(boolean shouldWiden) {
      this.widen = shouldWiden;
    }

    @Override
    protected @Nullable AnnotationMirror combineTwoAnnotations(
        AnnotationMirror a,
        TypeMirror aTypeMirror,
        AnnotationMirror b,
        TypeMirror bTypeMirror,
        AnnotationMirror top) {
      if (widen) {
        return qualHierarchy.widenedUpperBound(a, b);
      } else {
        return qualHierarchy.leastUpperBoundShallow(a, aTypeMirror, b, bTypeMirror);
      }
    }

    @Override
    protected @Nullable AnnotationMirror combineTwoTypeVarsUsingExtendsBounds(
        AnnotatedTypeVariable aAtv, AnnotatedTypeVariable bAtv, AnnotationMirror top) {
      AnnotationMirror aUB = aAtv.getAnnotationInHierarchy(top);
      AnnotationMirror bUB = bAtv.getAnnotationInHierarchy(top);
      return combineTwoAnnotations(
          aUB, aAtv.getUnderlyingType(), bUB, bAtv.getUnderlyingType(), top);
    }

    @Override
    protected @Nullable AnnotationMirror combineAnnotationWithTypeVar(
        AnnotationMirror annotation,
        AnnotatedTypeVariable typeVar,
        AnnotationMirror top,
        boolean canCombinedSetBeMissingAnnos) {
      TypeMirror typeVarTM = typeVar.getUnderlyingType();
      if (canCombinedSetBeMissingAnnos) {
        // anno is the primary annotation on the use of a type variable. typeVar is a use of
        // the same type variable that does not have a primary annotation. The lub of the
        // two type variables is computed as follows. If anno is a subtype (or equal) to the
        // annotation on the lower bound of typeVar, then typeVar is the lub, so no
        // annotation is added to lubset.
        // If anno is a supertype of the annotation on the lower bound of typeVar, then the
        // lub is typeVar with a primary annotation of lub(anno, upperBound), where
        // upperBound is the annotation on the upper bound of typeVar.
        AnnotationMirrorSet lBSet =
            AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, typeVar);
        AnnotationMirror lowerBound = qualHierarchy.findAnnotationInHierarchy(lBSet, top);
        if (qualHierarchy.isSubtypeQualifiersOnly(annotation, lowerBound)) {
          return null;
        } else {
          return combineTwoAnnotations(
              annotation, typeVarTM, typeVar.getAnnotationInHierarchy(top), typeVarTM, top);
        }
      } else {
        return combineTwoAnnotations(
            annotation, typeVarTM, typeVar.getAnnotationInHierarchy(top), typeVarTM, top);
      }
    }
  }

  /**
   * Computes the greatest lower bound of two values.
   *
   * <p><em>Important</em>: This method must fulfill the following contract:
   *
   * <ul>
   *   <li>Does not change {@code this}.
   *   <li>Does not change {@code other}.
   *   <li>Returns a fresh object which is not aliased yet.
   *   <li>Returns an object of the same (dynamic) type as {@code this}, even if the signature is
   *       more permissive.
   *   <li>Is commutative.
   * </ul>
   *
   * @param other another value
   * @return the greatest lower bound of two values
   */
  public V greatestLowerBound(@Nullable V other) {
    if (other == null) {
      @SuppressWarnings("unchecked")
      V v = (V) this;
      return v;
    }
    ProcessingEnvironment processingEnv = atypeFactory.getProcessingEnv();
    TypeMirror glbTypeMirror =
        TypesUtils.greatestLowerBound(
            this.getUnderlyingType(), other.getUnderlyingType(), processingEnv);
    if (glbTypeMirror.getKind() == TypeKind.ERROR || glbTypeMirror.getKind() == TypeKind.NONE) {
      // The two underlying types have no greatest lower bound, as for two unrelated classes.
      glbTypeMirror = moreSpecificUnderlyingTypeCommutative(other);
    }

    ValueGlb valueGlb = new ValueGlb();
    AnnotationMirrorSet glb =
        valueGlb.combineSets(
            this.getUnderlyingType(),
            this.getAnnotations(),
            other.getUnderlyingType(),
            other.getAnnotations(),
            canBeMissingAnnotations(glbTypeMirror));
    return analysis.createAbstractValue(glb, glbTypeMirror);
  }

  /**
   * Computes the GLB of two sets of annotations. The computation accounts for sets that are missing
   * annotations in hierarchies.
   */
  protected class ValueGlb extends AnnotationSetCombiner {

    @Override
    protected @Nullable AnnotationMirror combineTwoAnnotations(
        AnnotationMirror a,
        TypeMirror aTypeMirror,
        AnnotationMirror b,
        TypeMirror bTypeMirror,
        AnnotationMirror top) {
      return qualHierarchy.greatestLowerBoundShallow(a, aTypeMirror, b, bTypeMirror);
    }

    @Override
    protected @Nullable AnnotationMirror combineTwoTypeVarsUsingExtendsBounds(
        AnnotatedTypeVariable aAtv, AnnotatedTypeVariable bAtv, AnnotationMirror top) {
      AnnotationMirror aUB = aAtv.getAnnotationInHierarchy(top);
      AnnotationMirror bUB = bAtv.getAnnotationInHierarchy(top);
      TypeMirror aTM = aAtv.getUnderlyingType();
      TypeMirror bTM = bAtv.getUnderlyingType();
      return combineTwoAnnotations(aUB, aTM, bUB, bTM, top);
    }

    @Override
    protected @Nullable AnnotationMirror combineAnnotationWithTypeVar(
        AnnotationMirror annotation,
        AnnotatedTypeVariable typeVar,
        AnnotationMirror top,
        boolean canCombinedSetBeMissingAnnos) {
      TypeMirror typeVarTM = typeVar.getUnderlyingType();
      if (canCombinedSetBeMissingAnnos) {
        // `annotation` is the primary annotation on the use of a type variable. typeVar is a use
        // of the same type variable that does not have a primary annotation.
        // If `annotation` is a supertype of (or equal to) the annotation on the upper bound of
        // typeVar, then typeVar is the glb, so this method returns null and adds no annotation
        // to the glb set.
        // If `annotation` is a subtype of (or equal to) the annotation on the lower bound of
        // typeVar, then the glb is typeVar with primary annotation `annotation`.
        // Otherwise, no type that is typeVar with a primary annotation is both a subtype of
        // typeVar and a supertype of every value of both types; for example, the type whose
        // primary annotation is the glb of `annotation` and the annotation on the lower bound of
        // typeVar (often bottom) omits values of both types.  This method returns null, so the
        // glb is the unannotated typeVar, which is sound as a dataflow refinement.  A subclass
        // can retain the information in `annotation` in another way, as AccumulationValue and
        // KeyForValue do.
        @SuppressWarnings("nullness:assignment") // a type variable has an effective annotation
        @NonNull AnnotationMirror upperBound = typeVar.getAnnotationInHierarchy(top);
        if (qualHierarchy.isSubtypeQualifiersOnly(upperBound, annotation)) {
          return null;
        }
        AnnotationMirrorSet lBSet =
            AnnotatedTypes.findEffectiveLowerBoundAnnotations(qualHierarchy, typeVar);
        @SuppressWarnings("nullness:assignment") // lBSet has an annotation in every hierarchy
        @NonNull AnnotationMirror lowerBound = qualHierarchy.findAnnotationInHierarchy(lBSet, top);
        if (qualHierarchy.isSubtypeQualifiersOnly(annotation, lowerBound)) {
          return annotation;
        }
        return null;
      } else {
        return combineTwoAnnotations(
            annotation, typeVarTM, typeVar.getAnnotationInHierarchy(top), typeVarTM, top);
      }
    }
  }

  /**
   * Combines two sets of AnnotationMirrors by hierarchy.
   *
   * <p>Subclasses must define how to combine sets by implementing the following methods:
   *
   * <ol>
   *   <li>{@link #combineTwoAnnotations}
   *   <li>{@link #combineAnnotationWithTypeVar}
   *   <li>{@link #combineTwoTypeVarsUsingExtendsBounds}
   * </ol>
   *
   * If a set is missing an annotation in a hierarchy, and if the combined set can be missing an
   * annotation, then there must be a TypeVariable for the set that can be used to find annotations
   * on its bounds.
   */
  protected abstract class AnnotationSetCombiner {

    /**
     * Combines the two sets.
     *
     * @param aTypeMirror the type mirror associated with {@code aSet}
     * @param aSet a set of annotation mirrors
     * @param bTypeMirror the type mirror associated with {@code bSet}
     * @param bSet a set of annotation mirrors
     * @param canCombinedSetBeMissingAnnos true if the combined set can be missing annotations
     * @return the combined sets
     */
    protected AnnotationMirrorSet combineSets(
        TypeMirror aTypeMirror,
        AnnotationMirrorSet aSet,
        TypeMirror bTypeMirror,
        AnnotationMirrorSet bSet,
        boolean canCombinedSetBeMissingAnnos) {
      if (aTypeMirror == null) {
        throw new NullPointerException("combineSets: aTypeMirror==null");
      }
      if (bTypeMirror == null) {
        throw new NullPointerException("combineSets: bTypeMirror==null");
      }

      AnnotatedTypeVariable aAtv = null;
      boolean aAtvIsSet = false;
      AnnotatedTypeVariable bAtv = null;
      boolean bAtvIsSet = false;
      AnnotationMirrorSet tops = qualHierarchy.getTopAnnotations();
      AnnotationMirrorSet combinedSets = new AnnotationMirrorSet();
      for (AnnotationMirror top : tops) {
        AnnotationMirror a = qualHierarchy.findAnnotationInHierarchy(aSet, top);
        AnnotationMirror b = qualHierarchy.findAnnotationInHierarchy(bSet, top);
        AnnotationMirror result;
        if (a != null && b != null) {
          result = combineTwoAnnotations(a, aTypeMirror, b, bTypeMirror, top);
        } else if (a != null) {
          if (!bAtvIsSet) {
            bAtv = getTypeVar(bTypeMirror);
            bAtvIsSet = true;
          }
          if (bAtv == null) {
            throw new BugInCF("getTypeVar(%s) => null", bTypeMirror);
          }
          result = combineAnnotationWithTypeVar(a, bAtv, top, canCombinedSetBeMissingAnnos);
        } else if (b != null) {
          if (aAtv == null) {
            if (!aAtvIsSet) {
              aAtv = getTypeVar(aTypeMirror);
              aAtvIsSet = true;
            }
            if (aAtv == null) {
              throw new BugInCF("getTypeVar(%s) => null", aTypeMirror);
            }
          }
          result = combineAnnotationWithTypeVar(b, aAtv, top, canCombinedSetBeMissingAnnos);
        } else {
          if (!aAtvIsSet) {
            aAtv = getTypeVar(aTypeMirror);
            aAtvIsSet = true;
          }
          if (!bAtvIsSet) {
            bAtv = getTypeVar(bTypeMirror);
            bAtvIsSet = true;
          }
          // Both annotations are null.
          if (canCombinedSetBeMissingAnnos) {
            // If the result can be missing an annotation, then if both annotations are null, then
            // just make this annotation missing.
            result = null;
          } else {
            // If the result must have an annotation, use the bounds.
            result = combineTwoTypeVarsUsingExtendsBounds(aAtv, bAtv, top);
          }
        }
        if (result != null) {
          combinedSets.add(result);
        }
      }
      return combinedSets;
    }

    /**
     * Returns the result of combining the two annotations. This method is called when an annotation
     * exists in both sets for the hierarchy whose top is {@code top}.
     *
     * @param a an annotation in the hierarchy
     * @param aTypeMirror the type that is annotated by {@code a}
     * @param b an annotation in the hierarchy
     * @param bTypeMirror the type that is annotated by {@code b}
     * @param top the top annotation in the hierarchy
     * @return the result of combining the two annotations or null if no combination exists
     */
    protected abstract @Nullable AnnotationMirror combineTwoAnnotations(
        AnnotationMirror a,
        TypeMirror aTypeMirror,
        AnnotationMirror b,
        TypeMirror bTypeMirror,
        AnnotationMirror top);

    /**
     * Returns the primary annotation that results from combining the two {@link
     * AnnotatedTypeVariable}s that do not have primary annotations.
     *
     * @param aAtv a type variable that does not have a primary annotation in the {@code top}
     *     hierarchy
     * @param bAtv a type variable that does not have a primary annotation in the {@code top}
     *     hierarchy
     * @param top the top annotation in the hierarchy
     * @return the result of combining the two type variables, which might be null
     */
    protected abstract @Nullable AnnotationMirror combineTwoTypeVarsUsingExtendsBounds(
        AnnotatedTypeVariable aAtv, AnnotatedTypeVariable bAtv, AnnotationMirror top);

    /**
     * Returns the result of combining {@code annotation} with {@code typeVar}.
     *
     * <p>This is called when an annotation exists for the hierarchy in one set, but not the other.
     *
     * @param annotation an annotation
     * @param typeVar a type variable that does not have a primary annotation in the hierarchy
     * @param top the top annotation of the hierarchy
     * @param canCombinedSetBeMissingAnnos true if the combined set can be missing annotations
     * @return the result of combining {@code annotation} with {@code typeVar}
     */
    protected abstract @Nullable AnnotationMirror combineAnnotationWithTypeVar(
        AnnotationMirror annotation,
        AnnotatedTypeVariable typeVar,
        AnnotationMirror top,
        boolean canCombinedSetBeMissingAnnos);
  }

  /**
   * Returns the AnnotatedTypeVariable associated with the given TypeMirror or null.
   *
   * <p>If {@code typeMirror} is a type variable, then the {@link AnnotatedTypeVariable} of its
   * declaration is returned. If {@code typeMirror} is a wildcard whose extends bound is a type
   * variable, then the {@link AnnotatedTypeVariable} for its declaration is returned. Otherwise,
   * {@code null} is returned.
   *
   * @param typeMirror a type mirror
   * @return the AnnotatedTypeVariable associated with the given TypeMirror or null
   */
  private @Nullable AnnotatedTypeVariable getTypeVar(@Nullable TypeMirror typeMirror) {
    if (typeMirror == null) {
      return null;
    } else if (typeMirror.getKind() == TypeKind.WILDCARD) {
      return getTypeVar(((WildcardType) typeMirror).getExtendsBound());

    } else if (typeMirror.getKind() == TypeKind.TYPEVAR) {
      TypeVariable typevar = ((TypeVariable) typeMirror);
      AnnotatedTypeMirror atm = atypeFactory.getAnnotatedType(typevar.asElement());
      return (AnnotatedTypeVariable) atm;
    } else {
      return null;
    }
  }
}
