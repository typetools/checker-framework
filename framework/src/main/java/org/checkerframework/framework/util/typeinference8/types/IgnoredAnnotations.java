package org.checkerframework.framework.util.typeinference8.types;

import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext.ReplacedTypes;
import org.checkerframework.framework.util.typeinference8.util.Theta;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Utility methods for operating on types while ignoring some of their annotations.
 *
 * <p>In a constraint where one type is a use of an inference variable with an explicit primary
 * annotation, the primary annotations in that constraint should not influence the primary
 * annotations of the variable's instantiation. To ensure this, some types are marked as ignoring
 * annotations (see {@link AbstractType#ignoreAnnotations}).
 *
 * <p>A <em>position</em> in a type is a location in its tree of nested types: the type itself or,
 * at any depth, a type argument, an enclosing type, an array component type, a wildcard bound, or
 * an intersection bound. The bounds of a type variable are not positions in it. Code identifies a
 * position by the {@link AnnotatedTypeMirror} object at it, so a set of positions is an identity
 * set.
 *
 * <p>Two kinds of annotations are ignored:
 *
 * <ul>
 *   <li>the primary annotations of a type whose {@link AbstractType#ignoreAnnotations} is true,
 *       including those of its bounds if it is a type variable or a wildcard, and
 *   <li>the annotations at an <em>ignored position</em> of a {@link ProperType}. {@link
 *       AbstractType#applyInstantiations} makes a proper type by replacing each use of an inference
 *       variable with the variable's instantiation. A position in the result is ignored if either:
 *       <ul>
 *         <li>a use was replaced there, and the instantiation ignores annotations, or
 *         <li>it is within a replaced use, at an ignored position of the instantiation.
 *       </ul>
 *       The type's {@link ProperType#getOrigin() origin} is the type before instantiations were
 *       applied. The origin has a use of an inference variable at or enclosing each ignored
 *       position.
 *       <p>The annotations at an ignored position are ignored only in some qualifier hierarchies:
 *       those in which the use does not have a non-polymorphic primary annotation. In a hierarchy
 *       in which it does, that annotation replaces the instantiation's (see {@link
 *       UseOfVariable#applyInstantiations}), so it is not ignored. A position is an ignored
 *       position only if its annotations are ignored in at least one hierarchy.
 * </ul>
 *
 * <p>The <em>current instantiation</em> of an inference variable is its instantiation at this
 * moment (see {@link Variable#getInstantiation}). It can change during inference: for example, an
 * instantiation that ignores annotations can be replaced by one that does not. A type that was made
 * by applying instantiations is then out of date (see {@link #upToDate}).
 *
 * <p>Before two types are compared for subtyping or equality, or combined by a least upper bound or
 * greatest lower bound, the methods of this class replace their ignored annotations with
 * annotations that cannot affect the result: for example, bottom for a subtype and top for a
 * supertype, or the annotations at the corresponding position of the other type. (An exception: in
 * a hierarchy in which both types ignore the annotations at a position, that position is not
 * replaced before a least upper bound, so that the least upper bound there combines the annotations
 * of both types, and both are replaced by the greatest lower bound of their annotations before a
 * greatest lower bound unless either is a type variable; see {@link #replaceIgnoredForLubOrGlb}.)
 * The rest of each type is then compared or combined as usual.
 */
final class IgnoredAnnotations {

  /** Do not instantiate. */
  private IgnoredAnnotations() {
    throw new AssertionError("Class IgnoredAnnotations cannot be instantiated.");
  }

  /**
   * Returns the annotated types of {@code sub} and {@code sup} with their ignored annotations
   * replaced.
   *
   * <ul>
   *   <li>If the primary annotations of {@code sub} are ignored, then they are replaced with bottom
   *       annotations.
   *   <li>If the primary annotations of {@code sup} are ignored, then they are replaced with top
   *       annotations.
   *   <li>Exception: in a hierarchy in which both types have a class qualifier parameter, the type
   *       hierarchy requires their primary annotations to be equivalent, so ignored primary
   *       annotations are replaced by those of the other type, as in {@link
   *       #replaceIgnoredForEquality}.
   *   <li>Exception: if both types are arrays, and the {@code -AinvariantArrays} command-line
   *       option is given, then the type hierarchy requires the component types to be equal, so
   *       ignored primary annotations of the component types are replaced as by {@link
   *       #replaceIgnoredForEquality}. If the component types have the same Java type, then all
   *       their ignored annotations are replaced that way.
   *   <li>If both types are arrays, then the primary annotations of each component type are ignored
   *       only in the hierarchies in which the component type is an ignored position of the array.
   *   <li>Ignored annotations elsewhere in either type are replaced with the annotations at the
   *       corresponding position in the other type. Positions correspond after this method views
   *       {@code sub}, or its component type if both types are arrays, as the class of {@code sup}
   *       or of its component type; this method views an intersection type as that class through
   *       its first declared component whose class is a subtype of that class. If {@code sub} is a
   *       type variable and {@code sup} is a declared type, then this method views the upper bound
   *       of {@code sub} that way, and the result holds that upper bound rather than {@code sub}
   *       itself.
   * </ul>
   *
   * <p>If {@code sup} is an intersection type, then no class corresponds to all of its bounds, so
   * the positions of a declared type or a type variable {@code sub} do not correspond to those of
   * {@code sup}.
   *
   * <p>Several declared components of an intersection type can be subtypes of the class, and they
   * can differ in their annotations, but this method uses only the first one. So {@link
   * AbstractType#checkAnnotationSubtype(ProperType)} does not call this method on such an
   * intersection type whose components are proper types, or on an array of one; it compares each
   * such component separately (see {@code
   * AbstractType#checkAnnotationSubtypeOfIntersectionSubtypeBounds} and {@code
   * AbstractType#checkAnnotationSubtypeOfArrayByComponents}).
   *
   * <p>If neither type has ignored annotations, the result holds the types' own annotated types;
   * otherwise it holds copies.
   *
   * @param sub a potential subtype
   * @param sup the potential supertype
   * @param atypeFactory the type factory
   * @param types the type utilities
   * @return a pair of annotated types: {@code sub} and {@code sup}, with ignored annotations
   *     replaced
   */
  static ReplacedTypes replaceIgnoredForSubtype(
      AbstractType sub, AbstractType sup, AnnotatedTypeFactory atypeFactory, Types types) {
    QualifierHierarchy qh = atypeFactory.getQualifierHierarchy();
    AbstractType upToDateSub = upToDate(sub);
    AbstractType upToDateSup = upToDate(sup);
    boolean mayHaveIgnoredPositions =
        upToDateSub.getOrigin() != null || upToDateSup.getOrigin() != null;
    if (!upToDateSub.ignoreAnnotations
        && !upToDateSup.ignoreAnnotations
        && !mayHaveIgnoredPositions) {
      return new ReplacedTypes(upToDateSub.getAnnotatedType(), upToDateSup.getAnnotatedType());
    }
    if (mayHaveIgnoredPositions) {
      if (upToDateSub.getTypeKind() == TypeKind.ARRAY
          && upToDateSup.getTypeKind() == TypeKind.ARRAY) {
        AbstractType subComponent = upToDateSub.getComponentType();
        AbstractType supComponent = upToDateSup.getComponentType();
        if (subComponent != null
            && supComponent != null
            && subComponent.isProper()
            && supComponent.isProper()) {
          AnnotatedArrayType subArray =
              (AnnotatedArrayType) upToDateSub.getAnnotatedType().deepCopy();
          AnnotatedArrayType supArray =
              (AnnotatedArrayType) upToDateSup.getAnnotatedType().deepCopy();
          // A component type that is a use of a variable with an explicit annotation in some but
          // not all hierarchies ignores its primary annotations in every hierarchy (see
          // ProperType#withPrimaryAnnotationsReplaced).  The ignored positions of the arrays record
          // the hierarchies precisely, so use them for the primary annotations of the component
          // types instead.
          AnnotationMirrorSet subComponentIgnored =
              ignoredHierarchies(
                  ignoredPositions(upToDateSub, subArray, qh), subArray.getComponentType());
          AnnotationMirrorSet supComponentIgnored =
              ignoredHierarchies(
                  ignoredPositions(upToDateSup, supArray, qh), supArray.getComponentType());
          // Replace within the component types, so that each is viewed as the class of the other
          // as below.  With -AinvariantArrays, the type hierarchy compares the component types
          // for equality rather than for subtyping, so replace as for equality.
          boolean invariantArrays = atypeFactory.getTypeHierarchy().hasInvariantArrayComponents();
          ReplacedTypes components =
              invariantArrays
                      && types.isSameType(subComponent.getJavaType(), supComponent.getJavaType())
                  ? replaceIgnoredForEquality(
                      withoutIgnoreAnnotations(subComponent),
                      withoutIgnoreAnnotations(supComponent),
                      qh)
                  : replaceIgnoredForSubtype(
                      withoutIgnoreAnnotations(subComponent),
                      withoutIgnoreAnnotations(supComponent),
                      atypeFactory,
                      types);
          AnnotatedTypeMirror subComponentATM = components.type1().deepCopy();
          AnnotatedTypeMirror supComponentATM = components.type2().deepCopy();
          if (invariantArrays) {
            // The type hierarchy compares the primary annotations of the component types for
            // equality even if their Java types differ.
            replaceIgnoredPrimaryForEquality(
                subComponentATM, supComponentATM, subComponentIgnored, supComponentIgnored);
          } else {
            replaceIgnoredPrimaryForSubtype(
                subComponentATM,
                supComponentATM,
                subComponentIgnored,
                supComponentIgnored,
                atypeFactory);
          }
          subArray.setComponentType(subComponentATM);
          supArray.setComponentType(supComponentATM);
          if (upToDateSub.ignoreAnnotations) {
            subArray.replaceAnnotations(qh.getBottomAnnotations());
          }
          if (upToDateSup.ignoreAnnotations) {
            supArray.replaceAnnotations(qh.getTopAnnotations());
          }
          return new ReplacedTypes(subArray, supArray);
        }
      }
      if (isTypeVariable(upToDateSub) && upToDateSup.getTypeKind() == TypeKind.DECLARED) {
        // The type hierarchy compares a type variable with a declared type by the type variable's
        // upper bound, so pair the positions of that bound.
        AbstractType bound = upperBoundIfTypeVariable(upToDateSub);
        if (bound.isProper()) {
          return replaceIgnoredForSubtype(bound, upToDateSup, atypeFactory, types);
        }
      }
    }
    AbstractType subAsSuper = upToDateSub;
    if (mayHaveIgnoredPositions) {
      // Compare the type arguments of the same class, so that corresponding positions line up.
      subAsSuper = asSuper(upToDateSub, upToDateSup.getJavaType(), types);
    }
    AnnotatedTypeMirror subATM = subAsSuper.getAnnotatedType().deepCopy();
    AnnotatedTypeMirror supATM = upToDateSup.getAnnotatedType().deepCopy();
    if (mayHaveIgnoredPositions) {
      replaceIgnoredWithCorresponding(
          subATM,
          supATM,
          ignoredPositions(subAsSuper, subATM, qh),
          ignoredPositions(upToDateSup, supATM, qh),
          false);
    }
    replaceIgnoredPrimaryForSubtype(
        subATM,
        supATM,
        ignoredPrimaryHierarchies(upToDateSub, qh),
        ignoredPrimaryHierarchies(upToDateSup, qh),
        atypeFactory);
    return new ReplacedTypes(subATM, supATM);
  }

  /**
   * Returns the annotated types of {@code type1} and {@code type2} with their ignored annotations
   * replaced.
   *
   * <ul>
   *   <li>Each ignored annotation of {@code type1} is replaced by the annotation at the
   *       corresponding position of {@code type2}, even if that annotation is ignored too.
   *   <li>Each other ignored annotation of {@code type2} is replaced by the annotation at the
   *       corresponding position of {@code type1}.
   * </ul>
   *
   * <p>Either way, the corresponding annotations are then the same, so ignored annotations cannot
   * make the types unequal.
   *
   * <p>If neither type has ignored annotations, the result holds the types' own annotated types;
   * otherwise it holds modified copies.
   *
   * @param type1 a type
   * @param type2 a type with the same Java type as {@code type1}
   * @param qh the qualifier hierarchy
   * @return a pair of annotated types: {@code type1} and {@code type2}, with ignored annotations
   *     replaced from the other type
   */
  static ReplacedTypes replaceIgnoredForEquality(
      AbstractType type1, AbstractType type2, QualifierHierarchy qh) {
    AbstractType upToDate1 = upToDate(type1);
    AbstractType upToDate2 = upToDate(type2);
    boolean mayHaveIgnoredPositions =
        upToDate1.getOrigin() != null || upToDate2.getOrigin() != null;
    if (!upToDate1.ignoreAnnotations && !upToDate2.ignoreAnnotations && !mayHaveIgnoredPositions) {
      return new ReplacedTypes(upToDate1.getAnnotatedType(), upToDate2.getAnnotatedType());
    }
    AnnotatedTypeMirror atm1 = upToDate1.getAnnotatedType().deepCopy();
    AnnotatedTypeMirror atm2 = upToDate2.getAnnotatedType().deepCopy();
    if (mayHaveIgnoredPositions) {
      replaceIgnoredWithCorresponding(
          atm1,
          atm2,
          ignoredPositions(upToDate1, atm1, qh),
          ignoredPositions(upToDate2, atm2, qh),
          false);
    }
    replaceIgnoredPrimaryForEquality(
        atm1,
        atm2,
        ignoredPrimaryHierarchies(upToDate1, qh),
        ignoredPrimaryHierarchies(upToDate2, qh));
    return new ReplacedTypes(atm1, atm2);
  }

  /**
   * Returns the annotated types of {@code type1} and {@code type2}, with the annotations at their
   * ignored positions replaced. The steps are:
   *
   * <ol>
   *   <li>If neither type has an origin (see {@link ProperType#getOrigin}), then neither has
   *       ignored positions, so return the types' own annotated types.
   *   <li>If both types and {@code resultType} are arrays, then replace within their component
   *       types, viewed as the component type of {@code resultType}, as in these steps, and replace
   *       the primary annotations of the arrays and of their component types as in the last step
   *       (see {@link #replaceIgnoredInArraysForLubOrGlb}).
   *   <li>Otherwise, find the supertype whose class is that of {@code resultType} (see {@link
   *       #asSuper}) of each type, or of its upper bound if it is a type variable. If the two
   *       supertypes are of different classes, then their positions do not correspond, so return
   *       the types' own annotated types.
   *   <li>Otherwise, return copies of the two supertypes in which each ignored position of one gets
   *       the annotations of the corresponding position of the other, in each hierarchy in which
   *       the annotations of only one of the two positions are ignored (see {@link
   *       #replaceIgnoredWithCorresponding}), except that a type variable is returned itself, with
   *       no annotations replaced. In a hierarchy in which the annotations of both positions are
   *       ignored:
   *       <ul>
   *         <li>for a least upper bound, both are kept, so that the least upper bound combines them
   *             and does not depend on the order of {@code type1} and {@code type2}.
   *         <li>for a greatest lower bound, both get the greatest lower bound of their annotations.
   *             {@link org.checkerframework.framework.util.AnnotatedTypes#annotatedGLB} combines
   *             only the primary annotations and takes the rest from one of its arguments, so
   *             without this replacement its result would depend on the order of {@code type1} and
   *             {@code type2}. Exception: if either position is a type variable, then neither is
   *             replaced, because a type variable's annotations are not a single qualifier (see
   *             {@link #replaceBothIgnoredWithGlb}). The greatest lower bound then takes the
   *             annotations at that position from one of its arguments, so they depend on the order
   *             of {@code type1} and {@code type2}.
   *       </ul>
   * </ol>
   *
   * <p>This method does not replace primary annotations that are ignored because of {@link
   * AbstractType#ignoreAnnotations}; the caller handles them.
   *
   * @param type1 a type
   * @param type2 a type
   * @param resultType the Java type of the least upper bound or greatest lower bound of {@code
   *     type1} and {@code type2}
   * @param forGlb true if the caller computes a greatest lower bound, false if it computes a least
   *     upper bound
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   * @return a pair of annotated types: {@code type1} and {@code type2}, or their supertypes whose
   *     class is that of {@code resultType}, with ignored positions replaced; a type variable is
   *     returned itself
   */
  static ReplacedTypes replaceIgnoredForLubOrGlb(
      AbstractType type1,
      AbstractType type2,
      TypeMirror resultType,
      boolean forGlb,
      QualifierHierarchy qh,
      Types types) {
    AbstractType upToDate1 = upToDate(type1);
    AbstractType upToDate2 = upToDate(type2);
    if (upToDate1.getOrigin() == null && upToDate2.getOrigin() == null) {
      return new ReplacedTypes(upToDate1.getAnnotatedType(), upToDate2.getAnnotatedType());
    }
    // The least upper bound or greatest lower bound of a type variable is computed from its upper
    // bound, so the positions of a type variable are those of its upper bound.
    AbstractType bound1 = upperBoundIfTypeVariable(upToDate1);
    AbstractType bound2 = upperBoundIfTypeVariable(upToDate2);
    // The upper bound of a type variable is never an array type, so these are not type variables.
    if (upToDate1.getTypeKind() == TypeKind.ARRAY
        && upToDate2.getTypeKind() == TypeKind.ARRAY
        && resultType.getKind() == TypeKind.ARRAY) {
      ReplacedTypes arrays =
          replaceIgnoredInArraysForLubOrGlb(
              upToDate1, upToDate2, ((ArrayType) resultType).getComponentType(), forGlb, qh, types);
      if (arrays != null) {
        return arrays;
      }
    }
    AbstractType asSuper1 = asSuper(bound1, resultType, types);
    AbstractType asSuper2 = asSuper(bound2, resultType, types);
    if (!types.isSameType(
        types.erasure(asSuper1.getJavaType()), types.erasure(asSuper2.getJavaType()))) {
      return new ReplacedTypes(upToDate1.getAnnotatedType(), upToDate2.getAnnotatedType());
    }
    AnnotatedTypeMirror atm1 = asSuper1.getAnnotatedType().deepCopy();
    AnnotatedTypeMirror atm2 = asSuper2.getAnnotatedType().deepCopy();
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1 = ignoredPositions(asSuper1, atm1, qh);
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2 = ignoredPositions(asSuper2, atm2, qh);
    replaceIgnoredWithCorresponding(atm1, atm2, ignored1, ignored2, true);
    if (forGlb) {
      replaceBothIgnoredWithGlb(atm1, atm2, ignored1, ignored2, qh);
    }
    // A type variable is returned itself, because the least upper bound or greatest lower bound
    // needs it rather than its upper bound.  TODO: Replace the ignored positions within the upper
    // bound of a type variable too.
    return new ReplacedTypes(
        isTypeVariable(upToDate1) ? upToDate1.getAnnotatedType() : atm1,
        isTypeVariable(upToDate2) ? upToDate2.getAnnotatedType() : atm2);
  }

  /**
   * Returns the annotated types of the arrays {@code array1} and {@code array2}, with the
   * annotations at their ignored positions replaced as {@link #replaceIgnoredForLubOrGlb} does, but
   * with the positions within the component types aligned: the component types are first viewed as
   * {@code resultComponentType} by {@link #replaceIgnoredForLubOrGlb}, recursively, which {@link
   * #asSuper} does not do for array types. For example, for {@code Child<A>[]} and {@code
   * Parent<@NonNull String>[]}, where {@code Child<T> extends Parent<T>}, the type argument of
   * {@code Child} corresponds to that of {@code Parent}.
   *
   * <p>The primary annotations of the arrays and of their component types are ignored in the
   * hierarchies in which they are ignored positions of the arrays, as in {@link
   * #replaceIgnoredForSubtype}.
   *
   * @param array1 an array type
   * @param array2 an array type
   * @param resultComponentType the component type of the least upper bound or greatest lower bound
   *     of {@code array1} and {@code array2}
   * @param forGlb true if the caller computes a greatest lower bound, false if it computes a least
   *     upper bound
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   * @return the annotated types of {@code array1} and {@code array2} with ignored positions
   *     replaced, or null if a component type is not a proper type
   */
  private static @Nullable ReplacedTypes replaceIgnoredInArraysForLubOrGlb(
      AbstractType array1,
      AbstractType array2,
      TypeMirror resultComponentType,
      boolean forGlb,
      QualifierHierarchy qh,
      Types types) {
    AbstractType component1 = array1.getComponentType();
    AbstractType component2 = array2.getComponentType();
    if (component1 == null
        || component2 == null
        || !component1.isProper()
        || !component2.isProper()) {
      return null;
    }
    AnnotatedArrayType atm1 = (AnnotatedArrayType) array1.getAnnotatedType().deepCopy();
    AnnotatedArrayType atm2 = (AnnotatedArrayType) array2.getAnnotatedType().deepCopy();
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1 = ignoredPositions(array1, atm1, qh);
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2 = ignoredPositions(array2, atm2, qh);
    // Replace within the component types, viewed as the class of the result's component type.
    ReplacedTypes components =
        replaceIgnoredForLubOrGlb(
            withoutIgnoreAnnotations(component1),
            withoutIgnoreAnnotations(component2),
            resultComponentType,
            forGlb,
            qh,
            types);
    AnnotatedTypeMirror componentATM1 = components.type1().deepCopy();
    AnnotatedTypeMirror componentATM2 = components.type2().deepCopy();
    // A component type that is a use of a variable with an explicit annotation in some but not all
    // hierarchies ignores its primary annotations in every hierarchy (see
    // ProperType#withPrimaryAnnotationsReplaced).  The ignored positions of the arrays record the
    // hierarchies precisely, so use them for the primary annotations of the arrays and of their
    // component types.  The positions within the component types have been replaced above.
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> primaryIgnored1 =
        ignoredArrayPrimaries(ignored1, atm1, componentATM1);
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> primaryIgnored2 =
        ignoredArrayPrimaries(ignored2, atm2, componentATM2);
    atm1.setComponentType(componentATM1);
    atm2.setComponentType(componentATM2);
    replaceIgnoredWithCorresponding(atm1, atm2, primaryIgnored1, primaryIgnored2, true);
    if (forGlb) {
      replaceBothIgnoredWithGlb(atm1, atm2, primaryIgnored1, primaryIgnored2, qh);
    }
    return new ReplacedTypes(atm1, atm2);
  }

  /**
   * Returns the ignored positions of {@code array} that are {@code array} itself or its component
   * type, with the component type mapped to {@code newComponent}.
   *
   * @param ignored the ignored positions of {@code array}, as returned by {@link #ignoredPositions}
   * @param array an array type
   * @param newComponent the type that will replace the component type of {@code array}
   * @return the ignored positions among {@code array} and {@code newComponent}
   */
  private static Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignoredArrayPrimaries(
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored,
      AnnotatedArrayType array,
      AnnotatedTypeMirror newComponent) {
    IdentityHashMap<AnnotatedTypeMirror, AnnotationMirrorSet> result = new IdentityHashMap<>();
    AnnotationMirrorSet arrayIgnored = ignoredHierarchies(ignored, array);
    if (!arrayIgnored.isEmpty()) {
      result.put(array, arrayIgnored);
    }
    AnnotationMirrorSet componentIgnored = ignoredHierarchies(ignored, array.getComponentType());
    if (!componentIgnored.isEmpty()) {
      result.put(newComponent, componentIgnored);
    }
    return result;
  }

  /**
   * Returns true if no ignored position of {@code type} corresponds to a position of {@code other}
   * at which the annotations of some hierarchy are not ignored, but are ignored at the position of
   * {@code type}. Positions correspond as in {@link #replaceIgnoredForLubOrGlb}, which gives each
   * such ignored position of {@code type} the annotations of that position of {@code other} in
   * those hierarchies, except that if {@code other} is a type variable, then the positions of its
   * upper bound are used. If both types and {@code resultType} are arrays, then the positions
   * within their component types are aligned as {@link #replaceIgnoredInArraysForLubOrGlb} aligns
   * them (see {@link #arrayIgnoredPositionsCorrespondToIgnored}).
   *
   * <p>This method is not commutative: it tests only the ignored positions of {@code type}, and
   * only {@code other} is replaced by its upper bound. For example, if {@code type} has an ignored
   * position and {@code other} has no origin, then {@code ignoredPositionsCorrespondToIgnored(type,
   * other)} may be false, but {@code ignoredPositionsCorrespondToIgnored(other, type)} is true.
   *
   * <p>If {@code type} has an ignored position and both types, viewed as {@code resultType}, are
   * intersection types whose bounds do not correspond one-to-one in order, then this method returns
   * false, because it cannot pair their positions.
   *
   * @param type a type
   * @param other a type
   * @param resultType the Java type of the least upper bound or greatest lower bound of {@code
   *     type} and {@code other}
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   * @return true if every ignored position of {@code type} that corresponds to a position of {@code
   *     other} corresponds to an ignored position of {@code other} whose annotations are ignored in
   *     at least the same hierarchies
   */
  static boolean ignoredPositionsCorrespondToIgnored(
      AbstractType type,
      AbstractType other,
      TypeMirror resultType,
      QualifierHierarchy qh,
      Types types) {
    AbstractType upToDate = upToDate(type);
    if (upToDate.getOrigin() == null) {
      return true;
    }
    // The least upper bound or greatest lower bound of a type variable is computed from its upper
    // bound, so compare the positions of that bound.
    AbstractType otherBound = upperBoundIfTypeVariable(upToDate(other));
    if (upToDate.getTypeKind() == TypeKind.ARRAY
        && otherBound.getTypeKind() == TypeKind.ARRAY
        && resultType.getKind() == TypeKind.ARRAY) {
      return arrayIgnoredPositionsCorrespondToIgnored(
          upToDate, otherBound, ((ArrayType) resultType).getComponentType(), qh, types);
    }
    AbstractType typeAsSuper = asSuper(upToDate, resultType, types);
    AbstractType otherAsSuper = asSuper(otherBound, resultType, types);
    AnnotatedTypeMirror atm = typeAsSuper.getAnnotatedType();
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored = ignoredPositions(typeAsSuper, atm, qh);
    if (ignored.isEmpty()) {
      return true;
    }
    AnnotatedTypeMirror otherATM = otherAsSuper.getAnnotatedType();
    if (!boundsCorrespondInOrder(atm, otherATM, types)) {
      // The positions of intersection types correspond by the index of their bounds (see
      // #allCorrespondingPositionsMatch).  If the bounds are in different orders, a bound of `type`
      // is paired with a bound of `other` of a different class, so its ignored positions would not
      // be tested, although the bound of `other` of the same class has corresponding positions.
      // TODO: Pair the bounds by class rather than by index.
      return false;
    }
    if (!types.isSameType(
        types.erasure(typeAsSuper.getJavaType()), types.erasure(otherAsSuper.getJavaType()))) {
      return true;
    }
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> otherIgnored =
        ignoredPositions(otherAsSuper, otherATM, qh);
    return allCorrespondingPositionsMatch(
        atm,
        otherATM,
        (position, otherPosition) ->
            ignoredHierarchies(otherIgnored, otherPosition)
                .containsAll(ignoredHierarchies(ignored, position)));
  }

  /**
   * Returns {@link #ignoredPositionsCorrespondToIgnored} for the arrays {@code array} and {@code
   * otherArray}, with the positions within their component types aligned as {@link
   * #replaceIgnoredInArraysForLubOrGlb} aligns them: the component types are compared, viewed as
   * {@code resultComponentType}, by {@link #ignoredPositionsCorrespondToIgnored}, recursively, and
   * the primary annotations of the arrays and of their component types are compared directly.
   *
   * <p>If a component type is not a proper type, then the positions cannot be aligned. In that
   * case, the arrays' positions are compared directly if the arrays have the same erasure, and
   * otherwise this method returns false if {@code array} has any ignored position, because some
   * ignored position of {@code array} might correspond to a position of {@code otherArray} whose
   * annotations are not ignored.
   *
   * @param array an array type that has an origin (see {@link ProperType#getOrigin})
   * @param otherArray an array type
   * @param resultComponentType the component type of the least upper bound or greatest lower bound
   *     of {@code array} and {@code otherArray}
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   * @return true if every ignored position of {@code array} that corresponds to a position of
   *     {@code otherArray} corresponds to an ignored position of {@code otherArray} whose
   *     annotations are ignored in at least the same hierarchies
   */
  private static boolean arrayIgnoredPositionsCorrespondToIgnored(
      AbstractType array,
      AbstractType otherArray,
      TypeMirror resultComponentType,
      QualifierHierarchy qh,
      Types types) {
    AnnotatedArrayType atm = (AnnotatedArrayType) array.getAnnotatedType();
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored = ignoredPositions(array, atm, qh);
    if (ignored.isEmpty()) {
      return true;
    }
    AnnotatedArrayType otherATM = (AnnotatedArrayType) otherArray.getAnnotatedType();
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> otherIgnored =
        ignoredPositions(otherArray, otherATM, qh);
    AbstractType component = array.getComponentType();
    AbstractType otherComponent = otherArray.getComponentType();
    if (component == null
        || otherComponent == null
        || !component.isProper()
        || !otherComponent.isProper()) {
      // The component types cannot be aligned.
      if (!types.isSameType(
          types.erasure(array.getJavaType()), types.erasure(otherArray.getJavaType()))) {
        return false;
      }
      return allCorrespondingPositionsMatch(
          atm,
          otherATM,
          (position, otherPosition) ->
              ignoredHierarchies(otherIgnored, otherPosition)
                  .containsAll(ignoredHierarchies(ignored, position)));
    }
    if (!ignoredHierarchies(otherIgnored, otherATM)
            .containsAll(ignoredHierarchies(ignored, atm))
        || !ignoredHierarchies(otherIgnored, otherATM.getComponentType())
            .containsAll(ignoredHierarchies(ignored, atm.getComponentType()))) {
      return false;
    }
    return ignoredPositionsCorrespondToIgnored(
        withoutIgnoreAnnotations(component),
        withoutIgnoreAnnotations(otherComponent),
        resultComponentType,
        qh,
        types);
  }

  /**
   * Returns true unless {@code type1} and {@code type2} are both intersection types whose bounds do
   * not correspond one-to-one, in order and by erasure.
   *
   * @param type1 a type
   * @param type2 a type
   * @param types the type utilities
   * @return false if {@code type1} and {@code type2} are intersection types whose bounds do not
   *     correspond one-to-one, in order and by erasure; true otherwise
   */
  private static boolean boundsCorrespondInOrder(
      AnnotatedTypeMirror type1, AnnotatedTypeMirror type2, Types types) {
    if (!(type1 instanceof AnnotatedIntersectionType intersection1
        && type2 instanceof AnnotatedIntersectionType intersection2)) {
      return true;
    }
    List<AnnotatedTypeMirror> bounds1 = intersection1.getBounds();
    List<AnnotatedTypeMirror> bounds2 = intersection2.getBounds();
    if (bounds1.size() != bounds2.size()) {
      return false;
    }
    for (int i = 0; i < bounds1.size(); i++) {
      if (!types.isSameType(
          types.erasure(bounds1.get(i).getUnderlyingType()),
          types.erasure(bounds2.get(i).getUnderlyingType()))) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if the annotations of {@code type1} and {@code type2} cannot make an annotation
   * subtype or equality check between them fail (see {@link AbstractType#checkAnnotationSubtype}
   * and {@link ProperType#checkAnnotationEquality}). That is the case when the only annotations of
   * either type that are compared are its primary annotations, and at least one of the types
   * ignores its primary annotations. A type has annotations that are compared other than its
   * primary annotations if it has an origin (see {@link ProperType#getOrigin}) or if {@link
   * #onlyPrimaryAnnotationsAreCompared} is false for it.
   *
   * @param type1 a type
   * @param type2 a type
   * @return true if the annotations of {@code type1} and {@code type2} cannot make an annotation
   *     subtype or equality check between them fail
   */
  static boolean noAnnotationsToCompare(AbstractType type1, AbstractType type2) {
    return (type1.ignoreAnnotations || type2.ignoreAnnotations)
        && type1.getOrigin() == null
        && type2.getOrigin() == null
        && onlyPrimaryAnnotationsAreCompared(type1.getAnnotatedType())
        && onlyPrimaryAnnotationsAreCompared(type2.getAnnotatedType());
  }

  /**
   * Gives {@code target} the primary annotations of {@code source}.
   *
   * <p>If both are type variables, then each qualifier hierarchy is handled separately, because a
   * type variable can have a primary annotation in one hierarchy and get its qualifiers in another
   * from its bounds. In a hierarchy in which {@code source} has a primary annotation, {@code
   * target} gets it, and so do its bounds. In a hierarchy in which {@code source} has none, {@code
   * target}'s primary annotation is removed, and its bounds get the annotations of {@code source}'s
   * bounds in the same way.
   *
   * @param source a type whose primary annotations to copy
   * @param target the type whose primary annotations to replace; side-effected by this method
   * @param qh the qualifier hierarchy
   */
  static void copyPrimaryAnnotations(
      AnnotatedTypeMirror source, AnnotatedTypeMirror target, QualifierHierarchy qh) {
    copyPrimaryAnnotationsInHierarchies(source, target, qh.getTopAnnotations());
  }

  /**
   * Returns the upper bound of {@code type} if it is a type variable, following the bounds of type
   * variables whose upper bound is a type variable; otherwise, returns {@code type} itself.
   *
   * @param type a type
   * @return the upper bound of {@code type} if it is a type variable, otherwise {@code type}
   */
  static AbstractType upperBoundIfTypeVariable(AbstractType type) {
    AbstractType result = type;
    while (isTypeVariable(result)) {
      result = result.getTypeVarUpperBound();
    }
    return result;
  }

  // //////////////////////////////////////////////////////////////////////////
  // Private methods appear below; package-protected methods appear above
  //

  /**
   * Returns true if {@code type} is a type variable whose annotated type is an {@link
   * AnnotatedTypeVariable}.
   *
   * @param type a type
   * @return true if {@code type} is a type variable whose annotated type is an {@link
   *     AnnotatedTypeVariable}
   */
  private static boolean isTypeVariable(AbstractType type) {
    return type.getTypeKind() == TypeKind.TYPEVAR
        && type.getAnnotatedType() instanceof AnnotatedTypeVariable;
  }

  /**
   * Returns {@code type} brought up to date with the current instantiations.
   *
   * <ul>
   *   <li>If {@code type} has no origin (see {@link ProperType#getOrigin}), returns {@code type}.
   *   <li>Otherwise, returns its origin with the current instantiations applied and with the
   *       primary annotations of {@code type}. That is {@code type} itself if no instantiation of a
   *       variable that the origin contains has changed since {@code type} was made, or if one of
   *       those variables no longer has an instantiation.
   * </ul>
   *
   * @param type a type
   * @return {@code type} brought up to date
   */
  private static AbstractType upToDate(AbstractType type) {
    // The ignored positions of a type are found from the current instantiations, so its annotated
    // type must be made from them too.
    return type.getOrigin() != null ? type.applyInstantiations() : type;
  }

  /**
   * Returns the supertype of {@code type} whose class is that of {@code superType} (see {@link
   * AbstractType#asSuper}); for example, the supertype of {@code ArrayList<String>} whose class is
   * {@code List} is {@code List<String>}. If {@code type} is an intersection type, then the result
   * is that supertype of the declared component of {@code type} whose class is a subtype of that of
   * {@code superType}, with the primary annotations of {@code type}. Returns {@code type} itself if
   * {@code type} is neither a declared type nor an intersection type, if {@code superType} is not a
   * declared type, if both are declared types of the same class, if {@code type} is an intersection
   * type with no such declared component (for example, if only a type-variable component is a
   * subtype of {@code superType}) or whose origin (see {@link ProperType#getOrigin}) has no such
   * declared component, or if {@code type} has no such supertype that is a proper type.
   *
   * @param type a type
   * @param superType a type; need not be a supertype of {@code type}
   * @param types the type utilities
   * @return the supertype of {@code type} whose class is that of {@code superType}, or {@code type}
   */
  private static AbstractType asSuper(AbstractType type, TypeMirror superType, Types types) {
    TypeKind kind = type.getTypeKind();
    // The erasure of an intersection type is that of its first component, so the test of the class
    // applies only to a declared type.
    if (superType.getKind() != TypeKind.DECLARED
        || (kind != TypeKind.DECLARED && kind != TypeKind.INTERSECTION)
        || (kind == TypeKind.DECLARED
            && types.isSameType(types.erasure(type.getJavaType()), types.erasure(superType)))) {
      return type;
    }
    if (kind == TypeKind.INTERSECTION) {
      // AsSuperVisitor projects an intersection type only through a declared component, and
      // throws BugInCF if none is a subtype of `superType`, even if a type-variable component is.
      // ProperType#asSuper projects the origin of `type` if it has one, and a component of the
      // origin can be a use of an inference variable where `type` has a declared component, so
      // test the origin too.
      if (!hasDeclaredComponentThatIsSubtype(type, superType, types)) {
        return type;
      }
      InferenceType origin = type.getOrigin();
      if (origin != null && !hasDeclaredComponentThatIsSubtype(origin, superType, types)) {
        return type;
      }
    }
    AbstractType asSuper = type.asSuper(superType);
    return asSuper != null && asSuper.isProper() ? asSuper : type;
  }

  /**
   * Returns true if {@code type} is an intersection type with a declared component whose erasure is
   * a subtype of the erasure of {@code superType}.
   *
   * @param type a type
   * @param superType a type
   * @param types the type utilities
   * @return true if {@code type} is an intersection type with a declared component whose erasure is
   *     a subtype of the erasure of {@code superType}
   */
  private static boolean hasDeclaredComponentThatIsSubtype(
      AbstractType type, TypeMirror superType, Types types) {
    if (!(type.getAnnotatedType() instanceof AnnotatedIntersectionType intersection)) {
      return false;
    }
    for (AnnotatedTypeMirror bound : intersection.getBounds()) {
      if (bound.getKind() == TypeKind.DECLARED
          && TypesUtils.isErasedSubtype(bound.getUnderlyingType(), superType, types)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns true if a subtype or equality check of {@code type} compares only its primary
   * annotations. That is the case if {@code type} is a primitive type, the null type, or a declared
   * type with no type arguments and no enclosing type.
   *
   * <p>Returns false for every other kind of type. A check of an array compares the annotations of
   * its component type, even if the component type satisfies this condition, and a check of a
   * wildcard or a type variable compares the annotations of its bounds. An equality check of a
   * declared type compares the primary annotations of its enclosing type (see {@link
   * ProperType#checkAnnotationEquality}), which a type that ignores its own primary annotations
   * does not ignore.
   *
   * @param type an annotated type
   * @return true if a subtype or equality check of {@code type} compares only its primary
   *     annotations
   */
  private static boolean onlyPrimaryAnnotationsAreCompared(AnnotatedTypeMirror type) {
    switch (type.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType declared = (AnnotatedDeclaredType) type;
        return declared.getTypeArguments().isEmpty() && declared.getEnclosingType() == null;
      }
      case NULL -> {
        return true;
      }
      default -> {
        return type.getKind().isPrimitive();
      }
    }
  }

  /**
   * Returns the ignored positions of {@code atm}, each mapped to the top annotations of the
   * hierarchies in which its annotations are ignored. The map is an identity map, because distinct
   * positions can hold equal types. Each set in it is non-empty.
   *
   * @param type a type
   * @param atm an annotated type with the same structure as {@code type}'s annotated type, such as
   *     a deep copy of it; not modified
   * @param qh the qualifier hierarchy
   * @return the types within {@code atm} that are at its ignored positions, each mapped to the top
   *     annotations of the hierarchies in which its annotations are ignored
   */
  private static Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignoredPositions(
      AbstractType type, AnnotatedTypeMirror atm, QualifierHierarchy qh) {
    InferenceType origin = type.getOrigin();
    if (origin == null) {
      return Collections.emptyMap();
    }
    IdentityHashMap<AnnotatedTypeMirror, AnnotationMirrorSet> result = new IdentityHashMap<>();
    collectIgnoredPositions(
        origin.getAnnotatedType(),
        atm,
        origin.getMap(),
        qh,
        new HashSet<>(),
        new IdentityHashMap<>(),
        result);
    return result;
  }

  /**
   * Returns the top annotations of the hierarchies in which the annotations at {@code position} are
   * ignored, according to {@code ignored}.
   *
   * @param ignored ignored positions, as returned by {@link #ignoredPositions}
   * @param position a position
   * @return the top annotations of the hierarchies in which the annotations at {@code position} are
   *     ignored; empty if {@code position} is not an ignored position
   */
  private static AnnotationMirrorSet ignoredHierarchies(
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored, AnnotatedTypeMirror position) {
    AnnotationMirrorSet result = ignored.get(position);
    return result != null ? result : AnnotationMirrorSet.emptySet();
  }

  /**
   * Returns the top annotations of the hierarchies in which the primary annotations of {@code type}
   * are ignored because of {@link AbstractType#ignoreAnnotations}: all of them if it is true, and
   * none otherwise.
   *
   * @param type a type
   * @param qh the qualifier hierarchy
   * @return the top annotations of the hierarchies in which the primary annotations of {@code type}
   *     are ignored
   */
  private static AnnotationMirrorSet ignoredPrimaryHierarchies(
      AbstractType type, QualifierHierarchy qh) {
    return type.ignoreAnnotations ? qh.getTopAnnotations() : AnnotationMirrorSet.emptySet();
  }

  /**
   * Returns {@code type}, but with {@link AbstractType#ignoreAnnotations} false. The result keeps
   * the origin of {@code type}, so its ignored positions are unchanged.
   *
   * @param type a proper type
   * @return {@code type}, but with {@link AbstractType#ignoreAnnotations} false
   */
  private static AbstractType withoutIgnoreAnnotations(AbstractType type) {
    if (type.ignoreAnnotations && type instanceof ProperType proper) {
      return proper.withAnnotatedType(proper.getAnnotatedType(), false);
    }
    return type;
  }

  /**
   * Replaces the ignored primary annotations of {@code subATM} and {@code supATM} for a subtype
   * check, as {@link #replaceIgnoredForSubtype} does: in each hierarchy in which the primary
   * annotation of {@code subATM} is ignored, it is replaced with bottom, and in each hierarchy in
   * which that of {@code supATM} is ignored, it is replaced with top. In a hierarchy in which both
   * types have a class qualifier parameter, an ignored primary annotation is instead replaced as by
   * {@link #replaceIgnoredPrimaryForEquality}.
   *
   * @param subATM a potential subtype; side-effected by this method
   * @param supATM the potential supertype; side-effected by this method
   * @param subIgnored the top annotations of the hierarchies in which the primary annotations of
   *     {@code subATM} are ignored
   * @param supIgnored the top annotations of the hierarchies in which the primary annotations of
   *     {@code supATM} are ignored
   * @param atypeFactory the type factory
   */
  private static void replaceIgnoredPrimaryForSubtype(
      AnnotatedTypeMirror subATM,
      AnnotatedTypeMirror supATM,
      AnnotationMirrorSet subIgnored,
      AnnotationMirrorSet supIgnored,
      AnnotatedTypeFactory atypeFactory) {
    if (subIgnored.isEmpty() && supIgnored.isEmpty()) {
      return;
    }
    QualifierHierarchy qh = atypeFactory.getQualifierHierarchy();
    for (AnnotationMirror top : qh.getTopAnnotations()) {
      boolean subIgnoredHere = subIgnored.contains(top);
      boolean supIgnoredHere = supIgnored.contains(top);
      if (!subIgnoredHere && !supIgnoredHere) {
        continue;
      }
      if (atypeFactory.hasQualifierParameterInHierarchy(subATM, top)
          && atypeFactory.hasQualifierParameterInHierarchy(supATM, top)) {
        // The type hierarchy requires the primary annotations to be equivalent.
        if (subIgnoredHere) {
          copyPrimaryAnnotationInHierarchy(supATM, subATM, top);
        } else {
          copyPrimaryAnnotationInHierarchy(subATM, supATM, top);
        }
      } else {
        if (subIgnoredHere) {
          subATM.replaceAnnotation(qh.getBottomAnnotation(top));
        }
        if (supIgnoredHere) {
          supATM.replaceAnnotation(top);
        }
      }
    }
  }

  /**
   * Replaces the ignored primary annotations of {@code atm1} and {@code atm2} for an equality
   * check, as {@link #replaceIgnoredForEquality} does: in each hierarchy in which the primary
   * annotation of {@code atm1} is ignored, it is replaced by that of {@code atm2}, even if that is
   * ignored too; in each other hierarchy in which that of {@code atm2} is ignored, it is replaced
   * by that of {@code atm1}.
   *
   * @param atm1 a type; side-effected by this method
   * @param atm2 a type; side-effected by this method
   * @param ignored1 the top annotations of the hierarchies in which the primary annotations of
   *     {@code atm1} are ignored
   * @param ignored2 the top annotations of the hierarchies in which the primary annotations of
   *     {@code atm2} are ignored
   */
  private static void replaceIgnoredPrimaryForEquality(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      AnnotationMirrorSet ignored1,
      AnnotationMirrorSet ignored2) {
    AnnotationMirrorSet into2 = new AnnotationMirrorSet(ignored2);
    into2.removeAll(ignored1);
    copyPrimaryAnnotationsInHierarchies(atm2, atm1, ignored1);
    copyPrimaryAnnotationsInHierarchies(atm1, atm2, into2);
  }

  /**
   * Adds to {@code result} each ignored position (see {@link IgnoredAnnotations}) of {@code
   * applied}, mapped to the top annotations of the hierarchies in which its annotations are
   * ignored. Ignored positions are found where the corresponding position of {@code origin} is a
   * use of an inference variable.
   *
   * @param origin a type that may contain uses of the inference variables in {@code map}
   * @param applied {@code origin} with the current instantiations of those variables applied, apart
   *     from primary annotations; it contains no inference variables. If one of those variables no
   *     longer has an instantiation, then no ignored positions are found within its uses.
   * @param map the inference variables of {@code origin}
   * @param qh the qualifier hierarchy
   * @param visiting the variables whose instantiations are being scanned
   * @param visitedWildcards the pairs of wildcards of {@code origin} and {@code applied} that have
   *     been scanned (see {@link #addPair})
   * @param result the map to which to add ignored positions
   */
  private static void collectIgnoredPositions(
      AnnotatedTypeMirror origin,
      AnnotatedTypeMirror applied,
      Theta map,
      QualifierHierarchy qh,
      Set<Variable> visiting,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> result) {
    if (origin.getKind() == TypeKind.TYPEVAR) {
      Variable variable = map.get(origin.getUnderlyingType());
      if (variable != null) {
        ProperType instantiation = variable.getInstantiation();
        if (instantiation == null) {
          return;
        }
        // In a hierarchy in which the use has a non-polymorphic primary annotation, that annotation
        // replaces the instantiation's, so the annotation at `applied` is not ignored.
        AnnotationMirrorSet unannotated = hierarchiesWithoutNonPolymorphicAnnotation(origin, qh);
        if (instantiation.ignoreAnnotations) {
          addIgnored(result, applied, unannotated);
        }
        InferenceType instantiationOrigin = instantiation.getOrigin();
        // An F-bounded variable's instantiation can contain the variable itself.
        if (instantiationOrigin != null && visiting.add(variable)) {
          IdentityHashMap<AnnotatedTypeMirror, AnnotationMirrorSet> nested =
              new IdentityHashMap<>();
          collectIgnoredPositions(
              instantiationOrigin.getAnnotatedType(),
              applied,
              instantiationOrigin.getMap(),
              qh,
              visiting,
              visitedWildcards,
              nested);
          visiting.remove(variable);
          for (Map.Entry<AnnotatedTypeMirror, AnnotationMirrorSet> entry : nested.entrySet()) {
            AnnotationMirrorSet hierarchies = entry.getValue();
            @SuppressWarnings("interning:not.interned") // Checking for exact object.
            boolean isApplied = entry.getKey() == applied;
            if (isApplied) {
              // The use's primary annotations apply to `applied` itself, not to nested positions.
              hierarchies = new AnnotationMirrorSet(hierarchies);
              hierarchies.retainAll(unannotated);
            }
            addIgnored(result, entry.getKey(), hierarchies);
          }
        }
      }
      return;
    }
    if (origin.getKind() != applied.getKind()) {
      return;
    }
    switch (origin.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType originDT = (AnnotatedDeclaredType) origin;
        AnnotatedDeclaredType appliedDT = (AnnotatedDeclaredType) applied;
        collectPairwise(
            originDT.getTypeArguments(),
            appliedDT.getTypeArguments(),
            map,
            qh,
            visiting,
            visitedWildcards,
            result);
        AnnotatedDeclaredType originEnclosing = originDT.getEnclosingType();
        AnnotatedDeclaredType appliedEnclosing = appliedDT.getEnclosingType();
        if (originEnclosing != null && appliedEnclosing != null) {
          collectIgnoredPositions(
              originEnclosing, appliedEnclosing, map, qh, visiting, visitedWildcards, result);
        }
      }
      case ARRAY ->
          collectIgnoredPositions(
              ((AnnotatedArrayType) origin).getComponentType(),
              ((AnnotatedArrayType) applied).getComponentType(),
              map,
              qh,
              visiting,
              visitedWildcards,
              result);
      case WILDCARD -> {
        AnnotatedWildcardType originWT = (AnnotatedWildcardType) origin;
        AnnotatedWildcardType appliedWT = (AnnotatedWildcardType) applied;
        // The type argument of a raw type can be a wildcard that is reachable from its own bound
        // (see BoundsInitializer).  Every cycle that this method traverses passes through a
        // wildcard, so stopping at a repeated pair of wildcards ensures termination.
        if (!addPair(visitedWildcards, originWT, appliedWT)) {
          return;
        }
        collectIgnoredPositions(
            originWT.getExtendsBound(),
            appliedWT.getExtendsBound(),
            map,
            qh,
            visiting,
            visitedWildcards,
            result);
        collectIgnoredPositions(
            originWT.getSuperBound(),
            appliedWT.getSuperBound(),
            map,
            qh,
            visiting,
            visitedWildcards,
            result);
      }
      case INTERSECTION ->
          collectPairwise(
              ((AnnotatedIntersectionType) origin).getBounds(),
              ((AnnotatedIntersectionType) applied).getBounds(),
              map,
              qh,
              visiting,
              visitedWildcards,
              result);
      default -> {}
    }
  }

  /**
   * Records in {@code result} that the annotations at {@code position} are ignored in the
   * hierarchies of {@code hierarchies}, in addition to any hierarchies already recorded for it.
   * Does nothing if {@code hierarchies} is empty.
   *
   * @param result ignored positions; side-effected by this method
   * @param position a position
   * @param hierarchies top annotations of the hierarchies in which the annotations at {@code
   *     position} are ignored
   */
  private static void addIgnored(
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> result,
      AnnotatedTypeMirror position,
      AnnotationMirrorSet hierarchies) {
    if (!hierarchies.isEmpty()) {
      result.computeIfAbsent(position, k -> new AnnotationMirrorSet()).addAll(hierarchies);
    }
  }

  /**
   * Calls {@link #collectIgnoredPositions} on corresponding elements of the two lists. Throws
   * {@link BugInCF} if the lists have different lengths.
   *
   * @param origins types that may contain uses of the inference variables in {@code map}
   * @param appliedTypes {@code origins} with the current instantiations of those variables applied
   * @param map the inference variables of {@code origins}
   * @param qh the qualifier hierarchy
   * @param visiting the variables whose instantiations are being scanned
   * @param visitedWildcards the pairs of wildcards that have been scanned (see {@link #addPair})
   * @param result the map to which to add ignored positions
   */
  private static void collectPairwise(
      List<? extends AnnotatedTypeMirror> origins,
      List<? extends AnnotatedTypeMirror> appliedTypes,
      Theta map,
      QualifierHierarchy qh,
      Set<Variable> visiting,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> result) {
    if (origins.size() != appliedTypes.size()) {
      throw new BugInCF(
          "origins %s and appliedTypes %s have different lengths", origins, appliedTypes);
    }
    Iterator<? extends AnnotatedTypeMirror> appliedIter = appliedTypes.iterator();
    for (AnnotatedTypeMirror origin : origins) {
      collectIgnoredPositions(
          origin, appliedIter.next(), map, qh, visiting, visitedWildcards, result);
    }
  }

  /**
   * Returns the top annotations of the hierarchies in which {@code type} has no primary annotation
   * that is not polymorphic.
   *
   * @param type a type
   * @param qh the qualifier hierarchy
   * @return the top annotations of the hierarchies in which {@code type} has no non-polymorphic
   *     primary annotation
   */
  private static AnnotationMirrorSet hierarchiesWithoutNonPolymorphicAnnotation(
      AnnotatedTypeMirror type, QualifierHierarchy qh) {
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    for (AnnotationMirror top : qh.getTopAnnotations()) {
      AnnotationMirror anno = qh.findAnnotationInHierarchy(type.getPrimaryAnnotations(), top);
      if (anno == null || qh.isPolymorphicQualifier(anno)) {
        result.add(top);
      }
    }
    return result;
  }

  /**
   * Gives {@code target} the primary annotations of {@code source} in the hierarchies of {@code
   * hierarchies}, as {@link #copyPrimaryAnnotations(AnnotatedTypeMirror, AnnotatedTypeMirror,
   * QualifierHierarchy)} does in every hierarchy; its annotations in other hierarchies are
   * unchanged.
   *
   * @param source a type whose primary annotations to copy
   * @param target the type whose primary annotations to replace; side-effected by this method
   * @param hierarchies the top annotations of the hierarchies in which to copy annotations
   */
  static void copyPrimaryAnnotationsInHierarchies(
      AnnotatedTypeMirror source,
      AnnotatedTypeMirror target,
      Set<? extends AnnotationMirror> hierarchies) {
    // Do not look up the annotations on `source.getErased()` to avoid erasing `source` once per
    // hierarchy:  getAnnotationInHierarchy passes the receiver's Java type to
    // AnnotatedTypeFactory#canonicalAnnotation(AnnotationMirror, TypeMirror), which a checker can
    // override, so the lookup must use the Java type of `source`, not its erasure.
    for (AnnotationMirror top : hierarchies) {
      copyPrimaryAnnotationInHierarchy(source, target, top);
    }
  }

  /**
   * Gives {@code target} the primary annotation of {@code source} in the hierarchy of {@code top},
   * as {@link #copyPrimaryAnnotations(AnnotatedTypeMirror, AnnotatedTypeMirror,
   * QualifierHierarchy)} does. If they are not both type variables, then {@code target} gets the
   * effective annotation of {@code source}, if {@code source} has one.
   *
   * @param source a type whose primary annotation to copy
   * @param target the type whose primary annotation to replace; side-effected by this method
   * @param top the top annotation of the hierarchy
   */
  private static void copyPrimaryAnnotationInHierarchy(
      AnnotatedTypeMirror source, AnnotatedTypeMirror target, AnnotationMirror top) {
    if (source instanceof AnnotatedTypeVariable sourceTV
        && target instanceof AnnotatedTypeVariable targetTV) {
      AnnotationMirror anno = sourceTV.getPrimaryAnnotationInHierarchy(top);
      if (anno != null) {
        // Adding a primary annotation to a type variable also gives it to the bounds.
        targetTV.replaceAnnotation(anno);
      } else {
        targetTV.removePrimaryAnnotationInHierarchy(top);
        copyPrimaryAnnotationInHierarchy(sourceTV.getUpperBound(), targetTV.getUpperBound(), top);
        copyPrimaryAnnotationInHierarchy(sourceTV.getLowerBound(), targetTV.getLowerBound(), top);
      }
    } else {
      AnnotationMirror anno = source.getAnnotationInHierarchy(top);
      if (anno != null) {
        target.replaceAnnotation(anno);
      }
    }
  }

  /**
   * Gives each ignored position of {@code atm1} or {@code atm2} the annotations of the
   * corresponding position of the other type, in each hierarchy in which its annotations are
   * ignored. In each hierarchy:
   *
   * <ul>
   *   <li>If the annotation at a position of {@code atm1} is ignored, it gets the annotation of the
   *       corresponding position of {@code atm2}, even if that is ignored too, unless {@code
   *       keepBothIgnored} is true.
   *   <li>Otherwise, if the annotation at the corresponding position of {@code atm2} is ignored, it
   *       gets the annotation of the position of {@code atm1}.
   * </ul>
   *
   * <p>If the position that annotations are copied from is a wildcard, the annotations of its bound
   * are copied (see {@link #boundOf}).
   *
   * <p>Positions correspond only where the two types have the same structure; elsewhere, nothing is
   * replaced. Where one type has a wildcard and the other does not, the wildcard's bound
   * corresponds to the other type (see {@link #allCorrespondingPositionsMatch}), so whether the
   * annotations there are ignored is decided by the bound, not by the wildcard.
   *
   * @param atm1 a type; side-effected by this method
   * @param atm2 a type; side-effected by this method
   * @param ignored1 the ignored positions of {@code atm1}
   * @param ignored2 the ignored positions of {@code atm2}
   * @param keepBothIgnored true if, in a hierarchy in which the annotations at both of two
   *     corresponding positions are ignored, neither should be replaced. This is appropriate for a
   *     least upper bound or greatest lower bound, which should combine both annotations. If false,
   *     both positions get the annotation of {@code atm2}, which is appropriate for an equality or
   *     subtype check.
   */
  private static void replaceIgnoredWithCorresponding(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
      boolean keepBothIgnored) {
    allCorrespondingPositionsMatch(
        atm1,
        atm2,
        (position1, position2) -> {
          AnnotationMirrorSet hierarchies1 = ignoredHierarchies(ignored1, position1);
          AnnotationMirrorSet hierarchies2 = ignoredHierarchies(ignored2, position2);
          if (hierarchies1.isEmpty() && hierarchies2.isEmpty()) {
            return true;
          }
          AnnotationMirrorSet into1 = new AnnotationMirrorSet(hierarchies1);
          if (keepBothIgnored) {
            into1.removeAll(hierarchies2);
          }
          AnnotationMirrorSet into2 = new AnnotationMirrorSet(hierarchies2);
          into2.removeAll(hierarchies1);
          copyPrimaryAnnotationsInHierarchies(boundOf(position2), position1, into1);
          copyPrimaryAnnotationsInHierarchies(boundOf(position1), position2, into2);
          return true;
        });
  }

  /**
   * Gives each pair of corresponding positions of {@code atm1} and {@code atm2} the greatest lower
   * bound of their annotations, in each hierarchy in which the annotations at both positions are
   * ignored. Positions correspond as in {@link #replaceIgnoredWithCorresponding}. If either
   * position is a wildcard, the annotations of its bound are used (see {@link #boundOf}). Nothing
   * is replaced at a pair of positions of which either is a type variable, because a type
   * variable's annotations are not a single qualifier. Such a pair keeps its annotations, so the
   * greatest lower bound takes the annotations there from one of its arguments (see {@link
   * #replaceIgnoredForLubOrGlb}).
   *
   * @param atm1 a type; side-effected by this method
   * @param atm2 a type; side-effected by this method
   * @param ignored1 the ignored positions of {@code atm1}
   * @param ignored2 the ignored positions of {@code atm2}
   * @param qh the qualifier hierarchy
   */
  private static void replaceBothIgnoredWithGlb(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
      QualifierHierarchy qh) {
    allCorrespondingPositionsMatch(
        atm1,
        atm2,
        (position1, position2) -> {
          AnnotationMirrorSet bothIgnored =
              new AnnotationMirrorSet(ignoredHierarchies(ignored1, position1));
          bothIgnored.retainAll(ignoredHierarchies(ignored2, position2));
          AnnotatedTypeMirror bound1 = boundOf(position1);
          AnnotatedTypeMirror bound2 = boundOf(position2);
          if (bothIgnored.isEmpty()
              || bound1.getKind() == TypeKind.TYPEVAR
              || bound2.getKind() == TypeKind.TYPEVAR) {
            return true;
          }
          for (AnnotationMirror top : bothIgnored) {
            AnnotationMirror anno1 = bound1.getAnnotationInHierarchy(top);
            AnnotationMirror anno2 = bound2.getAnnotationInHierarchy(top);
            if (anno1 == null || anno2 == null) {
              continue;
            }
            AnnotationMirror glb =
                qh.greatestLowerBoundShallow(
                    anno1, bound1.getUnderlyingType(), anno2, bound2.getUnderlyingType());
            if (glb != null) {
              position1.replaceAnnotation(glb);
              position2.replaceAnnotation(glb);
            }
          }
          return true;
        });
  }

  /**
   * Returns true if {@code test} holds for each pair of corresponding positions of {@code atm1} and
   * {@code atm2}, starting with {@code atm1} and {@code atm2} themselves. A position is tested
   * before the positions nested in it, and no position is tested after {@code test} returns false.
   * Positions correspond only where the two types have the same structure, so the type arguments of
   * declared types of different classes do not correspond, even if there are equally many of them
   * (as in {@code Reversed<A, B> extends Pair<B, A>}). There is one exception: where one type has a
   * wildcard and the other does not, the wildcard's bound (see {@link #boundOf}), rather than the
   * wildcard itself, corresponds to the other type, so the positions nested in the bound correspond
   * to those nested in the other type. For example, in {@code List<? extends Box<@A String>>} and
   * {@code List<Box<@B String>>}, {@code Box<@A String>} corresponds to {@code Box<@B String>}, and
   * {@code @A String} corresponds to {@code @B String}; the wildcard {@code ? extends Box<@A
   * String>} corresponds to nothing.
   *
   * @param atm1 a type
   * @param atm2 a type
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @return true if {@code test} holds for each pair of corresponding positions
   */
  private static boolean allCorrespondingPositionsMatch(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      BiPredicate<AnnotatedTypeMirror, AnnotatedTypeMirror> test) {
    return allCorrespondingPositionsMatch(atm1, atm2, test, new IdentityHashMap<>());
  }

  /**
   * Returns true if {@code test} holds for each pair of corresponding positions of {@code atm1} and
   * {@code atm2}; see {@link #allCorrespondingPositionsMatch(AnnotatedTypeMirror,
   * AnnotatedTypeMirror, BiPredicate)}. A pair of positions at least one of which is a wildcard is
   * visited at most once.
   *
   * @param atm1 a type
   * @param atm2 a type
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been visited (see {@link #addPair})
   * @return true if {@code test} holds for each pair of corresponding positions
   */
  private static boolean allCorrespondingPositionsMatch(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      BiPredicate<AnnotatedTypeMirror, AnnotatedTypeMirror> test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards) {
    // The type argument of a raw type can be a wildcard that is reachable from its own bound (see
    // BoundsInitializer).  Every cycle that this method traverses passes through a wildcard, so
    // stopping at a repeated pair that includes a wildcard ensures termination.  The pair was
    // already visited, so it does not make the result false.
    if ((atm1.getKind() == TypeKind.WILDCARD || atm2.getKind() == TypeKind.WILDCARD)
        && !addPair(visitedWildcards, atm1, atm2)) {
      return true;
    }
    if (atm1.getKind() != atm2.getKind()) {
      // A type argument corresponds to a wildcard's bound, not to the wildcard itself; see
      // #boundOf.  The pair of the wildcard and the type argument is not tested: the test would see
      // the wildcard's ignored hierarchies, not those of the bound that supplies its annotations.
      if (atm1.getKind() == TypeKind.WILDCARD) {
        return allCorrespondingPositionsMatch(boundOf(atm1), atm2, test, visitedWildcards);
      } else if (atm2.getKind() == TypeKind.WILDCARD) {
        return allCorrespondingPositionsMatch(atm1, boundOf(atm2), test, visitedWildcards);
      }
    }
    if (!test.test(atm1, atm2)) {
      return false;
    }
    if (atm1.getKind() != atm2.getKind()) {
      return true;
    }
    switch (atm1.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType dt1 = (AnnotatedDeclaredType) atm1;
        AnnotatedDeclaredType dt2 = (AnnotatedDeclaredType) atm2;
        if (!dt1.getUnderlyingType().asElement().equals(dt2.getUnderlyingType().asElement())) {
          // TODO: For a subtype check, the type hierarchy views a nested declared type as the
          // class of its counterpart, as replaceIgnoredForSubtype does at the top level.  For
          // example, it compares `Swap<A, String>` (where `Swap<X, Y> extends Pair<Y, X>`) with
          // `? extends Pair<String, @NonNull String>` by viewing it as `Pair<String, A>`.  If `A`
          // is ignored, then its annotations are not replaced here, so the check can fail
          // spuriously.  Viewing a nested type as another class (AnnotatedTypes#asSuper) copies its
          // type arguments, so the ignored positions, which are identified by object identity,
          // would have to be found again in the copy.
          return true;
        }
        if (!allCorrespondingPositionsMatchPairwise(
            dt1.getTypeArguments(), dt2.getTypeArguments(), test, visitedWildcards)) {
          return false;
        }
        AnnotatedDeclaredType enclosing1 = dt1.getEnclosingType();
        AnnotatedDeclaredType enclosing2 = dt2.getEnclosingType();
        return enclosing1 == null
            || enclosing2 == null
            || allCorrespondingPositionsMatch(enclosing1, enclosing2, test, visitedWildcards);
      }
      case ARRAY -> {
        return allCorrespondingPositionsMatch(
            ((AnnotatedArrayType) atm1).getComponentType(),
            ((AnnotatedArrayType) atm2).getComponentType(),
            test,
            visitedWildcards);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wt1 = (AnnotatedWildcardType) atm1;
        AnnotatedWildcardType wt2 = (AnnotatedWildcardType) atm2;
        return allCorrespondingPositionsMatch(
                wt1.getExtendsBound(), wt2.getExtendsBound(), test, visitedWildcards)
            && allCorrespondingPositionsMatch(
                wt1.getSuperBound(), wt2.getSuperBound(), test, visitedWildcards);
      }
      case INTERSECTION -> {
        return allCorrespondingPositionsMatchPairwise(
            ((AnnotatedIntersectionType) atm1).getBounds(),
            ((AnnotatedIntersectionType) atm2).getBounds(),
            test,
            visitedWildcards);
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   * elements of the two lists. If the lists have different lengths, no positions correspond, so
   * returns true without testing any. That is not an error: the lists can be the bounds of
   * intersection types that have different numbers of bounds.
   *
   * @param types1 a list of types
   * @param types2 a list of types
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     elements
   */
  private static boolean allCorrespondingPositionsMatchPairwise(
      List<? extends AnnotatedTypeMirror> types1,
      List<? extends AnnotatedTypeMirror> types2,
      BiPredicate<AnnotatedTypeMirror, AnnotatedTypeMirror> test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards) {
    if (types1.size() != types2.size()) {
      return true;
    }
    Iterator<? extends AnnotatedTypeMirror> iter2 = types2.iterator();
    for (AnnotatedTypeMirror type1 : types1) {
      if (!allCorrespondingPositionsMatch(type1, iter2.next(), test, visitedWildcards)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Adds the pair of {@code atm1} and {@code atm2} to {@code visited}. Types are compared by
   * identity, because distinct positions can hold equal types.
   *
   * @param visited the pairs visited so far, as a map from a type to the types with which it has
   *     been paired; side-effected by this method
   * @param atm1 the first type of the pair
   * @param atm2 the second type of the pair
   * @return true if the pair was not already in {@code visited}
   */
  private static boolean addPair(
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visited,
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2) {
    return visited
        .computeIfAbsent(atm1, k -> Collections.newSetFromMap(new IdentityHashMap<>()))
        .add(atm2);
  }

  /**
   * Returns the lower bound of {@code type} if it is a wildcard that has a lower bound, its upper
   * bound if it is a wildcard that does not have a lower bound, and {@code type} itself otherwise.
   *
   * @param type a type
   * @return the lower or upper bound of {@code type} if it is a wildcard, otherwise {@code type}
   */
  private static AnnotatedTypeMirror boundOf(AnnotatedTypeMirror type) {
    if (type instanceof AnnotatedWildcardType wildcard) {
      AnnotatedTypeMirror superBound = wildcard.getSuperBound();
      return superBound.getKind() == TypeKind.NULL ? wildcard.getExtendsBound() : superBound;
    }
    return type;
  }
}
