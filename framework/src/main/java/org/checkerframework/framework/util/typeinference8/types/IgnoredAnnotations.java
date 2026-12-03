package org.checkerframework.framework.util.typeinference8.types;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.WildcardType;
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
   *   <li>Exception: if both types are arrays and the {@code -AinvariantArrays} command-line option
   *       is given, then the type hierarchy requires the component types to be equal, so ignored
   *       annotations in the component types are replaced as by {@link #replaceIgnoredForEquality},
   *       after the component type of {@code sub} is viewed as the class of that of {@code sup}.
   *   <li>Ignored annotations elsewhere in either type are replaced with the annotations at the
   *       corresponding position in the other type. Positions correspond after {@code sub}, or its
   *       component type if both types are arrays, is viewed as the class of {@code sup} or of its
   *       component type; an intersection type is viewed as that class through its component whose
   *       class is a subtype of that class. If {@code sub} is a type variable and {@code sup} is a
   *       declared type, then the upper bound of {@code sub} is viewed that way, and the result
   *       holds it rather than {@code sub} itself.
   * </ul>
   *
   * <p>If {@code sup} is an intersection type, then no class corresponds to all of its bounds, so
   * the positions of a declared type or a type variable {@code sub} do not correspond to those of
   * {@code sup}. {@link AbstractType#checkAnnotationSubtype} calls this method on each bound of
   * {@code sup} instead.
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
    if (mayHaveIgnoredPositions
        && upToDateSub.getTypeKind() == TypeKind.ARRAY
        && upToDateSup.getTypeKind() == TypeKind.ARRAY
        && !types.isSameType(
            types.erasure(upToDateSub.getJavaType()), types.erasure(upToDateSup.getJavaType()))) {
      ReplacedTypes result =
          replaceIgnoredForSubtypeArrays(upToDateSub, upToDateSup, atypeFactory, types);
      if (result != null) {
        return result;
      }
    }
    if (mayHaveIgnoredPositions
        && isTypeVariable(upToDateSub)
        && upToDateSup.getTypeKind() == TypeKind.DECLARED) {
      // The type hierarchy compares a type variable with a declared type by the type variable's
      // upper bound, so pair the positions of that bound.
      AbstractType bound = upperBoundIfTypeVariable(upToDateSub);
      if (bound.isProper()) {
        return replaceIgnoredForSubtype(bound, upToDateSup, atypeFactory, types);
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
          false,
          qh,
          types);
    }
    if (upToDateSub.ignoreAnnotations || upToDateSup.ignoreAnnotations) {
      for (AnnotationMirror top : qh.getTopAnnotations()) {
        if (atypeFactory.hasQualifierParameterInHierarchy(subATM, top)
            && atypeFactory.hasQualifierParameterInHierarchy(supATM, top)) {
          // The type hierarchy requires the primary annotations to be equivalent.
          if (upToDateSub.ignoreAnnotations) {
            copyPrimaryAnnotationInHierarchy(supATM, subATM, top);
          } else {
            copyPrimaryAnnotationInHierarchy(subATM, supATM, top);
          }
        } else {
          if (upToDateSub.ignoreAnnotations) {
            subATM.replaceAnnotation(qh.getBottomAnnotation(top));
          }
          if (upToDateSup.ignoreAnnotations) {
            supATM.replaceAnnotation(top);
          }
        }
      }
    }
    return new ReplacedTypes(subATM, supATM);
  }

  /**
   * Returns the annotated types of the arrays {@code sub} and {@code sup} with their ignored
   * annotations replaced, as {@link #replaceIgnoredForSubtype} does, or null if either component
   * type is not available.
   *
   * <p>The component types of arrays of different classes, such as {@code ArrayList<A>[]} and
   * {@code List<B>[]}, are of different classes too, so their positions do not line up. The type
   * hierarchy compares the component types, and it views the component type of {@code sub} as a
   * supertype of the class of that of {@code sup}. So this method replaces the ignored annotations
   * of the component types, by calling {@link #replaceIgnoredForSubtype} on them; that call finds
   * the supertype of the component type of {@code sub}.
   *
   * <p>If array components are invariant (the {@code -AinvariantArrays} command-line option), then
   * the type hierarchy compares the component types for equality rather than for subtyping. Then
   * this method replaces their ignored annotations as {@link #replaceIgnoredForEquality} does,
   * after finding the supertype of the component type of {@code sub}, so that an ignored annotation
   * is replaced by the corresponding annotation of the other component type rather than by bottom
   * or top.
   *
   * @param sub a potential subtype, which is an up-to-date array type (see {@link #upToDate})
   * @param sup the potential supertype, which is an up-to-date array type
   * @param atypeFactory the type factory
   * @param types the type utilities
   * @return a pair of annotated types: {@code sub} and {@code sup}, with ignored annotations
   *     replaced; or null
   */
  private static @Nullable ReplacedTypes replaceIgnoredForSubtypeArrays(
      AbstractType sub, AbstractType sup, AnnotatedTypeFactory atypeFactory, Types types) {
    QualifierHierarchy qh = atypeFactory.getQualifierHierarchy();
    // ProperType#getComponentType computes the component type from the origin, if any, so its
    // ignored positions can be found.
    AbstractType subComponent = sub.getComponentType();
    AbstractType supComponent = sup.getComponentType();
    if (subComponent == null || supComponent == null) {
      return null;
    }
    ReplacedTypes components;
    if (sub.typeFactory.getChecker().hasOption("invariantArrays")) {
      // DefaultTypeHierarchy compares invariant components for equality.  Bottom or top would
      // not equal the other component's annotation, so copy that annotation instead.
      AbstractType subComponentAsSuper =
          asSuper(upToDate(subComponent), upToDate(supComponent).getJavaType(), types);
      components = replaceIgnoredForEquality(subComponentAsSuper, supComponent, qh, types);
    } else {
      components = replaceIgnoredForSubtype(subComponent, supComponent, atypeFactory, types);
    }
    AnnotatedArrayType subATM =
        arrayWithComponent(sub.getAnnotatedType(), components.type1(), atypeFactory, types);
    AnnotatedArrayType supATM =
        arrayWithComponent(sup.getAnnotatedType(), components.type2(), atypeFactory, types);
    if (sub.ignoreAnnotations) {
      subATM.replaceAnnotations(qh.getBottomAnnotations());
    }
    if (sup.ignoreAnnotations) {
      supATM.replaceAnnotations(qh.getTopAnnotations());
    }
    return new ReplacedTypes(subATM, supATM);
  }

  /**
   * Returns an array type whose component type is {@code component} and whose primary annotations
   * are those of {@code array}. Its Java type is the array of the Java type of {@code component},
   * which can differ from the Java type of {@code array}: for example, if {@code array} is {@code
   * ArrayList<A>[]} and {@code component} is {@code List<A>}, then the result is {@code List<A>[]}.
   *
   * @param array an array type
   * @param component the component type of the result
   * @param atypeFactory the type factory
   * @param types the type utilities
   * @return an array type whose component type is {@code component} and whose primary annotations
   *     are those of {@code array}
   */
  private static AnnotatedArrayType arrayWithComponent(
      AnnotatedTypeMirror array,
      AnnotatedTypeMirror component,
      AnnotatedTypeFactory atypeFactory,
      Types types) {
    TypeMirror componentJava = component.getUnderlyingType();
    AnnotatedArrayType result;
    if (types.isSameType(
        ((ArrayType) array.getUnderlyingType()).getComponentType(), componentJava)) {
      result = (AnnotatedArrayType) array.shallowCopy();
    } else {
      result =
          (AnnotatedArrayType)
              AnnotatedTypeMirror.createType(
                  types.getArrayType(componentJava), atypeFactory, false);
      result.addAnnotations(array.getPrimaryAnnotations());
    }
    result.setComponentType(component);
    return result;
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
   * @param types the type utilities
   * @return a pair of annotated types: {@code type1} and {@code type2}, with ignored annotations
   *     replaced from the other type
   */
  static ReplacedTypes replaceIgnoredForEquality(
      AbstractType type1, AbstractType type2, QualifierHierarchy qh, Types types) {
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
          false,
          qh,
          types);
    }
    if (upToDate1.ignoreAnnotations) {
      copyPrimaryAnnotations(atm2, atm1, qh);
    } else if (upToDate2.ignoreAnnotations) {
      copyPrimaryAnnotations(atm1, atm2, qh);
    }
    return new ReplacedTypes(atm1, atm2);
  }

  /**
   * Returns the annotated types of {@code type1} and {@code type2}, with the annotations at their
   * ignored positions replaced. The steps are:
   *
   * <ol>
   *   <li>If neither type has an origin (see {@link ProperType#getOrigin}), then neither has
   *       ignored positions, so return the types' own annotated types.
   *   <li>If both types and {@code resultType} are arrays, then return copies of the two types in
   *       which the component types are replaced by applying these steps to them, with the
   *       component type of {@code resultType}, and the arrays themselves are replaced as in the
   *       last step. Thus the component types are viewed as the class of the result's component
   *       type even if the arrays are of different classes. The primary annotations of the
   *       component types are replaced as positions of the arrays (see {@link
   *       #replaceIgnoredAtComponents}).
   *   <li>Find the supertype whose class is that of {@code resultType} (see {@link #asSuper}) of
   *       each type, or of its upper bound if it is a type variable. If the positions of the two
   *       supertypes cannot correspond (see {@link #positionsCanCorrespond}), as for unrelated
   *       classes, then return the types' own annotated types. Supertypes of different classes, one
   *       a subclass of the other, can correspond, as for a greatest lower bound of {@code
   *       ArrayList<T>} and {@code List<@NonNull String>}; then positions correspond as described
   *       in {@link #allCorrespondingPositionsMatch}. If one supertype is an intersection type and
   *       the other is a declared type, then the positions of each bound of the intersection type
   *       that can correspond to the declared type do; see {@link #correspondingParts}.
   *   <li>Otherwise, return copies of the two supertypes in which each ignored position of one gets
   *       the annotations of the corresponding position of the other, in each hierarchy in which
   *       the annotations of only one of the two positions are ignored (see {@link
   *       #replaceIgnoredWithCorresponding}), except that a type variable is returned itself, with
   *       no annotations replaced. In a hierarchy in which the annotations of both positions are
   *       ignored:
   *       <ul>
   *         <li>for a least upper bound, both are kept, so that the least upper bound combines them
   *             and does not depend on the order of {@code type1} and {@code type2}.
   *         <li>for a greatest lower bound, both get the greatest lower bound of their annotations,
   *             except that a position that gets an annotation from a position whose annotation is
   *             not ignored keeps that annotation (see {@link Replacements}). {@link
   *             org.checkerframework.framework.util.AnnotatedTypes#annotatedGLB} combines only the
   *             primary annotations and takes the rest from one of its arguments, so without this
   *             replacement its result would depend on the order of {@code type1} and {@code
   *             type2}. Exception: if either position is a type variable, then neither is replaced,
   *             because a type variable's annotations are not a single qualifier (see {@link
   *             Replacements}). The greatest lower bound then takes the annotations at that
   *             position from one of its arguments, so they depend on the order of {@code type1}
   *             and {@code type2}.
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
    if (upToDate1.getTypeKind() == TypeKind.ARRAY
        && upToDate2.getTypeKind() == TypeKind.ARRAY
        && resultType.getKind() == TypeKind.ARRAY) {
      AbstractType component1 = upToDate1.getComponentType();
      AbstractType component2 = upToDate2.getComponentType();
      if (component1 != null
          && component2 != null
          && component1.isProper()
          && component2.isProper()) {
        // Replace within the component types, so that each is viewed as the class of the result's
        // component type as below, even if the arrays are of different classes.
        ReplacedTypes components =
            replaceIgnoredForLubOrGlb(
                component1,
                component2,
                ((ArrayType) resultType).getComponentType(),
                forGlb,
                qh,
                types);
        AnnotatedArrayType array1 = (AnnotatedArrayType) upToDate1.getAnnotatedType().deepCopy();
        AnnotatedArrayType array2 = (AnnotatedArrayType) upToDate2.getAnnotatedType().deepCopy();
        // Replace at the arrays themselves before their component types are replaced, because
        // ignoredPositions requires an annotated type with the structure of the type.
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1 =
            ignoredPositions(upToDate1, array1, qh);
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2 =
            ignoredPositions(upToDate2, array2, qh);
        components =
            replaceIgnoredAtComponents(
                components,
                ignoredHierarchies(ignored1, array1.getComponentType()),
                ignoredHierarchies(ignored2, array2.getComponentType()),
                forGlb,
                qh);
        replaceIgnoredWithCorrespondingAt(array1, array2, ignored1, ignored2, true);
        if (forGlb) {
          replaceBothIgnoredWithGlbAt(array1, array2, ignored1, ignored2, qh);
        }
        // The component types can be of a different class than those of the arrays, so the
        // results get the Java types of their component types.
        return new ReplacedTypes(
            arrayWithComponent(array1, components.type1(), upToDate1.typeFactory, types),
            arrayWithComponent(array2, components.type2(), upToDate2.typeFactory, types));
      }
    }
    // The least upper bound or greatest lower bound of a type variable is computed from its upper
    // bound, so the positions of a type variable are those of its upper bound.
    AbstractType bound1 = upperBoundIfTypeVariable(upToDate1);
    AbstractType bound2 = upperBoundIfTypeVariable(upToDate2);
    AbstractType asSuper1 = asSuper(bound1, resultType, types);
    AbstractType asSuper2 = asSuper(bound2, resultType, types);
    // The two supertypes can be of different classes: for example, the greatest lower bound of
    // `ArrayList<T>` and `List<@NonNull String>` is of class ArrayList, which is not a supertype of
    // List.  Their positions still correspond if one class is a subclass of the other (see
    // #allCorrespondingPositionsMatch).  The ignored positions must be replaced in that case too:
    // AnnotatedTypes#annotatedGLB takes all but the primary annotations from the `ArrayList`
    // argument, so an ignored position there would otherwise discard the annotations of `List`.
    AnnotatedTypeMirror atm1 = asSuper1.getAnnotatedType().deepCopy();
    AnnotatedTypeMirror atm2 = asSuper2.getAnnotatedType().deepCopy();
    List<PartPair> parts = correspondingParts(atm1, atm2, types);
    if (parts.isEmpty()) {
      return new ReplacedTypes(upToDate1.getAnnotatedType(), upToDate2.getAnnotatedType());
    }
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1 = ignoredPositions(asSuper1, atm1, qh);
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2 = ignoredPositions(asSuper2, atm2, qh);
    Replacements replacements = new Replacements(true, forGlb);
    for (PartPair part : parts) {
      replacements.collect(part.part1(), part.part2(), ignored1, ignored2, types);
    }
    replacements.apply(qh);
    // A type variable is returned itself, because the least upper bound or greatest lower bound
    // needs it rather than its upper bound.  TODO: Replace the ignored positions within the upper
    // bound of a type variable too.
    return new ReplacedTypes(
        isTypeVariable(upToDate1) ? upToDate1.getAnnotatedType() : atm1,
        isTypeVariable(upToDate2) ? upToDate2.getAnnotatedType() : atm2);
  }

  /**
   * Returns {@code components} with their primary annotations replaced as {@link
   * #replaceIgnoredForLubOrGlb} replaces the annotations at a pair of corresponding positions: in a
   * hierarchy in which the annotations of only one of the two component types are ignored, it gets
   * those of the other; in a hierarchy in which both are ignored, if {@code forGlb} is true, then
   * both get the greatest lower bound of their annotations.
   *
   * <p>The primary annotations of the component type of an array are ignored at an ignored position
   * of the array, as for the component type {@code T} of {@code T[]} if the instantiation of {@code
   * T} ignores annotations. The component type itself does not record that position (see {@link
   * ProperType#getOrigin}), so the recursive call of {@link #replaceIgnoredForLubOrGlb} on the
   * component types does not replace its annotations.
   *
   * @param components the component types of two arrays, with the annotations at their ignored
   *     positions replaced; not modified
   * @param hierarchies1 the top annotations of the hierarchies in which the primary annotations of
   *     the first component type are ignored
   * @param hierarchies2 the top annotations of the hierarchies in which the primary annotations of
   *     the second component type are ignored
   * @param forGlb true if the caller computes a greatest lower bound, false if it computes a least
   *     upper bound
   * @param qh the qualifier hierarchy
   * @return copies of the types of {@code components} with their ignored primary annotations
   *     replaced, or {@code components} itself if neither has ignored primary annotations
   */
  private static ReplacedTypes replaceIgnoredAtComponents(
      ReplacedTypes components,
      AnnotationMirrorSet hierarchies1,
      AnnotationMirrorSet hierarchies2,
      boolean forGlb,
      QualifierHierarchy qh) {
    if (hierarchies1.isEmpty() && hierarchies2.isEmpty()) {
      return components;
    }
    AnnotatedTypeMirror atm1 = components.type1().deepCopy();
    AnnotatedTypeMirror atm2 = components.type2().deepCopy();
    IdentityHashMap<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1 = new IdentityHashMap<>();
    IdentityHashMap<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2 = new IdentityHashMap<>();
    addIgnored(ignored1, atm1, hierarchies1);
    addIgnored(ignored2, atm2, hierarchies2);
    replaceIgnoredWithCorrespondingAt(atm1, atm2, ignored1, ignored2, true);
    if (forGlb) {
      replaceBothIgnoredWithGlbAt(atm1, atm2, ignored1, ignored2, qh);
    }
    return new ReplacedTypes(atm1, atm2);
  }

  /**
   * Returns true if no ignored position of {@code type} corresponds to a position of {@code other}
   * at which the annotations of some hierarchy are not ignored, but are ignored at the position of
   * {@code type}. Positions correspond as in {@link #replaceIgnoredForLubOrGlb}, which gives each
   * such ignored position of {@code type} the annotations of that position of {@code other} in
   * those hierarchies, except that if {@code other} is a type variable, then the positions of its
   * upper bound are used.
   *
   * <p>This method is not commutative: it tests only the ignored positions of {@code type}, and
   * only {@code other} is replaced by its upper bound. For example, if {@code type} has an ignored
   * position and {@code other} has no origin, then {@code ignoredPositionsCorrespondToIgnored(type,
   * other)} may be false, but {@code ignoredPositionsCorrespondToIgnored(other, type)} is true.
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
    AbstractType upToDateOther = upperBoundIfTypeVariable(upToDate(other));
    if (upToDate.getTypeKind() == TypeKind.ARRAY
        && upToDateOther.getTypeKind() == TypeKind.ARRAY
        && resultType.getKind() == TypeKind.ARRAY) {
      AbstractType component = upToDate.getComponentType();
      AbstractType otherComponent = upToDateOther.getComponentType();
      if (component != null
          && otherComponent != null
          && component.isProper()
          && otherComponent.isProper()) {
        // Compare the component types as replaceIgnoredForLubOrGlb replaces them.  The arrays
        // record whether the primary annotations of their component types are ignored (see
        // #replaceIgnoredAtComponents).
        AnnotatedArrayType atm = (AnnotatedArrayType) upToDate.getAnnotatedType();
        AnnotatedArrayType otherATM = (AnnotatedArrayType) upToDateOther.getAnnotatedType();
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored = ignoredPositions(upToDate, atm, qh);
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> otherIgnored =
            ignoredPositions(upToDateOther, otherATM, qh);
        return ignoredHierarchies(otherIgnored, otherATM)
                .containsAll(ignoredHierarchies(ignored, atm))
            && ignoredHierarchies(otherIgnored, otherATM.getComponentType())
                .containsAll(ignoredHierarchies(ignored, atm.getComponentType()))
            && ignoredPositionsCorrespondToIgnored(
                component, otherComponent, ((ArrayType) resultType).getComponentType(), qh, types);
      }
    }
    AbstractType typeAsSuper = asSuper(upToDate, resultType, types);
    // The least upper bound or greatest lower bound of a type variable is computed from its upper
    // bound, so compare the positions of that bound.
    AbstractType otherAsSuper = asSuper(upToDateOther, resultType, types);
    // As in #replaceIgnoredForLubOrGlb, the supertypes can be of different classes, and their
    // positions still correspond if one class is a subclass of the other, or if one is an
    // intersection type that has such a bound.
    AnnotatedTypeMirror atm = typeAsSuper.getAnnotatedType();
    AnnotatedTypeMirror otherATM = otherAsSuper.getAnnotatedType();
    List<PartPair> parts = correspondingParts(atm, otherATM, types);
    if (parts.isEmpty()) {
      return true;
    }
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored = ignoredPositions(typeAsSuper, atm, qh);
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> otherIgnored =
        ignoredPositions(otherAsSuper, otherATM, qh);
    for (PartPair part : parts) {
      if (!allCorrespondingPositionsMatch(
          part.part1(),
          part.part2(),
          (position, otherPosition, unwrapped, otherUnwrapped) ->
              ignoredHierarchies(otherIgnored, otherPosition)
                  .containsAll(ignoredHierarchies(ignored, position)),
          types)) {
        return false;
      }
    }
    return true;
  }

  /**
   * A part of each of two types, whose positions correspond; see {@link #correspondingParts}.
   *
   * @param part1 a part of the first type
   * @param part2 a part of the second type
   */
  private record PartPair(AnnotatedTypeMirror part1, AnnotatedTypeMirror part2) {}

  /**
   * Returns the parts of {@code atm1} and {@code atm2} whose positions correspond, for a least
   * upper bound or greatest lower bound:
   *
   * <ul>
   *   <li>{@code atm1} and {@code atm2} themselves, if their positions can correspond (see {@link
   *       #positionsCanCorrespond});
   *   <li>otherwise, if one is an intersection type and the other is a declared type, each bound of
   *       the intersection type whose positions can correspond to those of the declared type,
   *       paired with the declared type. For example, the greatest lower bound of {@code I &
   *       Holder<@NonNull String>} and {@code Impl<T>}, where {@code class Impl<T> implements I,
   *       Holder<T>}, is of class {@code Impl}, which neither type can be viewed as; but the type
   *       argument of {@code Impl<T>} corresponds to that of the bound {@code Holder<@NonNull
   *       String>}.
   *   <li>otherwise, nothing.
   * </ul>
   *
   * @param atm1 a type
   * @param atm2 a type
   * @param types the type utilities
   * @return the pairs of parts of {@code atm1} and {@code atm2} whose positions correspond
   */
  private static List<PartPair> correspondingParts(
      AnnotatedTypeMirror atm1, AnnotatedTypeMirror atm2, Types types) {
    TypeMirror type1 = atm1.getUnderlyingType();
    TypeMirror type2 = atm2.getUnderlyingType();
    if (positionsCanCorrespond(type1, type2, types)) {
      return Collections.singletonList(new PartPair(atm1, atm2));
    }
    List<PartPair> result = new ArrayList<>();
    if (atm1 instanceof AnnotatedIntersectionType intersection1
        && atm2.getKind() == TypeKind.DECLARED) {
      for (AnnotatedTypeMirror bound : intersection1.getBounds()) {
        if (positionsCanCorrespond(bound.getUnderlyingType(), type2, types)) {
          result.add(new PartPair(bound, atm2));
        }
      }
    } else if (atm2 instanceof AnnotatedIntersectionType intersection2
        && atm1.getKind() == TypeKind.DECLARED) {
      for (AnnotatedTypeMirror bound : intersection2.getBounds()) {
        if (positionsCanCorrespond(type1, bound.getUnderlyingType(), types)) {
          result.add(new PartPair(atm1, bound));
        }
      }
    }
    return result;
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
   * bounds in the same way. For example, resolution can change the lower bound of a type variable
   * that has no primary annotation (see {@code Resolution#lubOfLowerBounds}), and {@link
   * ProperType#applyInstantiations} keeps that change.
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
   * Returns the supertype of {@code type} whose class is that of {@code superType} (see {@link
   * AbstractType#asSuper}); for example, the supertype of {@code ArrayList<String>} whose class is
   * {@code List} is {@code List<String>}. If both are array types, the same is done for their
   * component types; for example, the supertype of {@code ArrayList<String>[]} whose class is
   * {@code List[]} is {@code List<String>[]}. If {@code type} is an intersection type and {@code
   * superType} is a declared type, then the result is that supertype of the component of {@code
   * type} whose class is a subtype of that of {@code superType}, with the primary annotations of
   * {@code type}. Returns {@code type} itself if they are not both declared types or both array
   * types and {@code type} is not such an intersection type, if they are both declared types or
   * both array types and their erasures are the same, if {@code type} has no such supertype that is
   * a proper type, or if {@code type} is an array type that has an origin (see {@link
   * ProperType#getOrigin}) but the supertype does not, because then the supertype has lost the
   * record of the ignored positions of {@code type}.
   *
   * @param type a type
   * @param superType a type; need not be a supertype of {@code type}
   * @param types the type utilities
   * @return the supertype of {@code type} whose class is that of {@code superType}, or {@code type}
   */
  static AbstractType asSuper(AbstractType type, TypeMirror superType, Types types) {
    TypeKind kind = type.getTypeKind();
    // The erasure of an intersection type is that of its first component, so the test of the
    // erasures applies only to declared and array types.
    boolean intersectionAsDeclared =
        kind == TypeKind.INTERSECTION && superType.getKind() == TypeKind.DECLARED;
    if (!intersectionAsDeclared
        && ((kind != TypeKind.DECLARED && kind != TypeKind.ARRAY)
            || superType.getKind() != kind
            || types.isSameType(types.erasure(type.getJavaType()), types.erasure(superType)))) {
      return type;
    }
    AbstractType asSuper = type.asSuper(superType);
    if (asSuper == null || !asSuper.isProper()) {
      return type;
    }
    if (kind == TypeKind.ARRAY && type.getOrigin() != null && asSuper.getOrigin() == null) {
      // The origin could not be viewed as `superType` -- for example, `T[]` cannot be viewed as
      // `CharSequence[]` if T's bound is Object -- so `asSuper` was computed from the annotated
      // type alone and has lost the record of its ignored positions.  Return `type` itself, whose
      // ignored positions are known; #allCorrespondingPositionsMatch aligns component types of
      // different classes.
      return type;
    }
    return asSuper;
  }

  // //////////////////////////////////////////////////////////////////////////
  // Private methods appear below; package-protected methods appear above
  //

  /**
   * Returns the upper bound of {@code type} if it is a type variable, following the bounds of type
   * variables whose upper bound is a type variable; otherwise, returns {@code type} itself.
   *
   * @param type a type
   * @return the upper bound of {@code type} if it is a type variable, otherwise {@code type}
   */
  private static AbstractType upperBoundIfTypeVariable(AbstractType type) {
    AbstractType result = type;
    while (isTypeVariable(result)) {
      result = result.getTypeVarUpperBound();
    }
    return result;
  }

  /**
   * Returns true if the positions of types whose Java types are {@code type1} and {@code type2} can
   * correspond (see {@link #allCorrespondingPositionsMatch}): their erasures are the same, or they
   * are declared types one of whose classes is a subclass of the other, or one is an array type and
   * the other is a declared supertype of it, or they are array types whose component types satisfy
   * this condition. For example, the type argument of {@code ArrayList<String>} corresponds to that
   * of {@code List<String>}, but no position of {@code ArrayList<String>} corresponds to one of
   * {@code LinkedList<String>}. Only the primary annotations of an array type and of a declared
   * supertype of it, such as {@code String[]} and {@code Object}, correspond.
   *
   * <p>A least upper bound or greatest lower bound of declared types of different classes, one a
   * subclass of the other, is the subclass type; for example, the greatest lower bound of {@code
   * ArrayList<String>} and {@code List<String>} is {@code ArrayList<String>}. Its type arguments
   * come from the subclass type only, so the annotations of the superclass type must be copied into
   * the ignored positions of the subclass type.
   *
   * @param type1 a Java type
   * @param type2 a Java type
   * @param types the type utilities
   * @return true if the positions of types whose Java types are {@code type1} and {@code type2} can
   *     correspond
   */
  private static boolean positionsCanCorrespond(TypeMirror type1, TypeMirror type2, Types types) {
    if (type1.getKind() == TypeKind.ARRAY && type2.getKind() == TypeKind.ARRAY) {
      return positionsCanCorrespond(
          ((ArrayType) type1).getComponentType(), ((ArrayType) type2).getComponentType(), types);
    }
    TypeMirror erasure1 = types.erasure(type1);
    TypeMirror erasure2 = types.erasure(type2);
    if (types.isSameType(erasure1, erasure2)) {
      return true;
    }
    TypeKind kind1 = type1.getKind();
    TypeKind kind2 = type2.getKind();
    if (kind1 == TypeKind.DECLARED && kind2 == TypeKind.DECLARED) {
      return types.isSubtype(erasure1, erasure2) || types.isSubtype(erasure2, erasure1);
    }
    return (kind1 == TypeKind.ARRAY
            && kind2 == TypeKind.DECLARED
            && types.isSubtype(erasure1, erasure2))
        || (kind2 == TypeKind.ARRAY
            && kind1 == TypeKind.DECLARED
            && types.isSubtype(erasure2, erasure1));
  }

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
   * replaced. See {@link #allCorrespondingPositionsMatch}. Where one type has a wildcard and the
   * other does not, the wildcard's bound corresponds to the other type, so whether the annotations
   * there are ignored is decided by the bound, not by the wildcard.
   *
   * <p>A position can correspond to several positions of the other type: for example, given {@code
   * interface Repeat<A> extends Pair<A, A>}, the type argument of {@code Repeat<T>} corresponds to
   * both type arguments of {@code Pair<? extends @NonNull String, ? extends @Nullable String>}. If
   * such a position gets annotations from several distinct positions, the result does not depend on
   * their order; see {@link #combineCopies}. All annotations are read from the types before any is
   * replaced.
   *
   * <p>An ignored annotation does not override an annotation that is not ignored. If {@code
   * keepBothIgnored} is false, then two corresponding positions whose annotations are both ignored
   * in a hierarchy get the same annotation in it, so in that hierarchy the positions that are
   * connected by such pairs form a group (see {@link Replacements#apply}). If any position of a
   * group gets annotations from a position whose annotations are not ignored, then every position
   * of the group gets annotations from those positions only. For example, given {@code interface
   * Repeat<A> extends Pair<A, A>}, if the annotations of the type argument of {@code Repeat<T>} and
   * of the second type argument of {@code Pair<@NonNull String, U>} are ignored, then both get
   * {@code @NonNull}.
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
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   */
  private static void replaceIgnoredWithCorresponding(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
      boolean keepBothIgnored,
      QualifierHierarchy qh,
      Types types) {
    Replacements replacements = new Replacements(keepBothIgnored, false);
    replacements.collect(atm1, atm2, ignored1, ignored2, types);
    replacements.apply(qh);
  }

  /**
   * Gives {@code position1} or {@code position2} the annotations of the other, in each hierarchy in
   * which its annotations are ignored, as {@link #replaceIgnoredWithCorresponding} does at each
   * pair of corresponding positions. Positions nested in them are not changed.
   *
   * @param position1 a position; side-effected by this method
   * @param position2 the corresponding position of the other type; side-effected by this method
   * @param ignored1 the ignored positions of the type that contains {@code position1}
   * @param ignored2 the ignored positions of the type that contains {@code position2}
   * @param keepBothIgnored true if, in a hierarchy in which the annotations at both positions are
   *     ignored, neither should be replaced; see {@link #replaceIgnoredWithCorresponding}
   */
  private static void replaceIgnoredWithCorrespondingAt(
      AnnotatedTypeMirror position1,
      AnnotatedTypeMirror position2,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
      boolean keepBothIgnored) {
    AnnotationMirrorSet hierarchies1 = ignoredHierarchies(ignored1, position1);
    AnnotationMirrorSet hierarchies2 = ignoredHierarchies(ignored2, position2);
    if (hierarchies1.isEmpty() && hierarchies2.isEmpty()) {
      return;
    }
    AnnotationMirrorSet into1 = new AnnotationMirrorSet(hierarchies1);
    if (keepBothIgnored) {
      into1.removeAll(hierarchies2);
    }
    AnnotationMirrorSet into2 = new AnnotationMirrorSet(hierarchies2);
    into2.removeAll(hierarchies1);
    copyPrimaryAnnotationsInHierarchies(boundOf(position2), position1, into1);
    copyPrimaryAnnotationsInHierarchies(boundOf(position1), position2, into2);
  }

  /**
   * The replacements of the annotations at ignored positions of two types, collected from one or
   * more pairs of parts of the two types (see {@link #collect}) and then applied together (see
   * {@link #apply}). Nothing is replaced until all are collected, so the result does not depend on
   * the order in which positions are visited.
   *
   * <p>There are two kinds of replacement:
   *
   * <ul>
   *   <li>A <em>copy</em> into an ignored position, from a corresponding position of the other type
   *       whose annotations are not ignored in a hierarchy (or, if {@link #keepBothIgnored} is
   *       false, from any corresponding position); see {@link #replaceIgnoredWithCorresponding}. A
   *       copy from a position whose annotations are ignored too also makes the two positions a
   *       {@link Link}: then a copy from a position whose annotations are not ignored, into either
   *       position, takes precedence (see {@link #apply}).
   *   <li>A <em>meet</em>, if {@link #forGlb} is true: in a hierarchy in which the annotations at
   *       both of two corresponding positions are ignored, each gets the greatest lower bound of
   *       their annotations. A meet applies to a position only in a hierarchy in which no copy
   *       does: an ignored annotation must not override an annotation that is not ignored. Nothing
   *       is met at a pair of positions of which either is a type variable, because a type
   *       variable's annotations are not a single qualifier. Such a pair keeps its annotations, so
   *       the greatest lower bound takes the annotations there from one of its arguments (see
   *       {@link #replaceIgnoredForLubOrGlb}).
   * </ul>
   */
  private static final class Replacements {

    /**
     * True if, in a hierarchy in which the annotations at both of two corresponding positions are
     * ignored, neither is copied into the other; see {@link #replaceIgnoredWithCorresponding}.
     */
    private final boolean keepBothIgnored;

    /** True if the replacements include meets; implies {@link #keepBothIgnored}. */
    private final boolean forGlb;

    /** The copies into each position. */
    private final IdentityHashMap<AnnotatedTypeMirror, List<Copy>> copies = new IdentityHashMap<>();

    /** The meets of each position. */
    private final IdentityHashMap<AnnotatedTypeMirror, List<Meet>> meets = new IdentityHashMap<>();

    /** The pairs of positions that must get the same annotations; see {@link Link}. */
    private final List<Link> links = new ArrayList<>();

    /**
     * A snapshot of each position that is read, taken before any annotation is replaced. A position
     * that is read can itself be an ignored position that is replaced.
     */
    private final IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> snapshots =
        new IdentityHashMap<>();

    /**
     * Creates an empty set of replacements.
     *
     * @param keepBothIgnored true if, in a hierarchy in which the annotations at both of two
     *     corresponding positions are ignored, neither is copied into the other
     * @param forGlb true if the replacements include meets; requires {@code keepBothIgnored}
     */
    Replacements(boolean keepBothIgnored, boolean forGlb) {
      this.keepBothIgnored = keepBothIgnored;
      this.forGlb = forGlb;
    }

    /**
     * Collects the replacements at the corresponding positions of {@code atm1} and {@code atm2}
     * (see {@link #allCorrespondingPositionsMatch}). Replaces nothing.
     *
     * @param atm1 part of the first type
     * @param atm2 part of the second type
     * @param ignored1 the ignored positions of the first type
     * @param ignored2 the ignored positions of the second type
     * @param types the type utilities
     */
    void collect(
        AnnotatedTypeMirror atm1,
        AnnotatedTypeMirror atm2,
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
        Types types) {
      allCorrespondingPositionsMatch(
          atm1,
          atm2,
          (position1, position2, unwrapped1, unwrapped2) -> {
            // Whether a position is ignored is decided by the position itself, which is a
            // wildcard's bound if the other position corresponds to that bound.  But a copy from a
            // wildcard's bound is told the wildcard, so that the copy keeps the wildcard's
            // direction.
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
            if (!into1.isEmpty()) {
              // `into1` includes a hierarchy in which the annotations of `position2` are ignored
              // too only if `keepBothIgnored` is false.
              AnnotationMirrorSet fromIgnored = new AnnotationMirrorSet(into1);
              fromIgnored.retainAll(hierarchies2);
              copies
                  .computeIfAbsent(position1, k -> new ArrayList<>())
                  .add(Copy.from(position2, unwrapped2, into1, fromIgnored, snapshots));
              if (!fromIgnored.isEmpty()) {
                links.add(new Link(position1, position2, fromIgnored));
              }
            }
            if (!into2.isEmpty()) {
              // `into2` excludes every hierarchy in which the annotations of `position1` are
              // ignored.
              copies
                  .computeIfAbsent(position2, k -> new ArrayList<>())
                  .add(
                      Copy.from(
                          position1, unwrapped1, into2, AnnotationMirrorSet.emptySet(), snapshots));
            }
            if (forGlb) {
              AnnotationMirrorSet bothIgnored = new AnnotationMirrorSet(hierarchies1);
              bothIgnored.retainAll(hierarchies2);
              AnnotatedTypeMirror bound1 = boundOf(position1);
              AnnotatedTypeMirror bound2 = boundOf(position2);
              if (!bothIgnored.isEmpty()
                  && bound1.getKind() != TypeKind.TYPEVAR
                  && bound2.getKind() != TypeKind.TYPEVAR) {
                AnnotatedTypeMirror snapshot1 = snapshot(bound1);
                AnnotatedTypeMirror snapshot2 = snapshot(bound2);
                meets
                    .computeIfAbsent(position1, k -> new ArrayList<>())
                    .add(new Meet(snapshot1, snapshot2, bothIgnored));
                meets
                    .computeIfAbsent(position2, k -> new ArrayList<>())
                    .add(new Meet(snapshot2, snapshot1, bothIgnored));
              }
            }
            return true;
          },
          types);
    }

    /**
     * Returns the snapshot of {@code position}, taking it if it has not been taken.
     *
     * @param position a position
     * @return the snapshot of {@code position}
     */
    private AnnotatedTypeMirror snapshot(AnnotatedTypeMirror position) {
      return snapshots.computeIfAbsent(position, AnnotatedTypeMirror::deepCopy);
    }

    /**
     * Applies the collected replacements.
     *
     * <p>In each hierarchy, the positions that {@link #links} in that hierarchy connect, directly
     * or through other positions, form groups. If some position of a group gets a copy from a
     * position whose annotations are not ignored in the hierarchy, then each position of the group
     * gets the annotations of all such copies into the group, combined by {@link #combineCopies},
     * and no copy from a position whose annotations are ignored. Thus an ignored annotation does
     * not override an annotation that is not ignored, and the linked positions get the same
     * annotation. Every other position gets its own copies, or, if it has none in the hierarchy,
     * its meets.
     *
     * @param qh the qualifier hierarchy
     */
    void apply(QualifierHierarchy qh) {
      Set<AnnotatedTypeMirror> targets = Collections.newSetFromMap(new IdentityHashMap<>());
      targets.addAll(copies.keySet());
      targets.addAll(meets.keySet());
      for (Link link : links) {
        targets.add(link.position1());
        targets.add(link.position2());
      }
      for (AnnotationMirror top : qh.getTopAnnotations()) {
        IdentityHashMap<AnnotatedTypeMirror, List<Copy>> groupCopies =
            copiesFromNotIgnoredIntoGroup(top);
        for (AnnotatedTypeMirror target : targets) {
          List<Copy> targetCopies = groupCopies.get(target);
          if (targetCopies == null) {
            targetCopies = copies.getOrDefault(target, Collections.emptyList());
          }
          if (!combineCopies(target, targetCopies, top, qh)) {
            applyMeets(target, meets.getOrDefault(target, Collections.emptyList()), top, qh);
          }
        }
      }
    }

    /**
     * Returns a map from each position of a group of linked positions (see {@link #apply}) to the
     * copies, in the hierarchy of {@code top}, from a position whose annotations are not ignored in
     * that hierarchy into any position of the group. A position is absent if it is in no group or
     * if no such copy is into its group.
     *
     * @param top the top annotation of a hierarchy
     * @return a map from each position of a group of linked positions to the copies from positions
     *     whose annotations are not ignored into the group
     */
    private IdentityHashMap<AnnotatedTypeMirror, List<Copy>> copiesFromNotIgnoredIntoGroup(
        AnnotationMirror top) {
      // A union-find structure: each position of a group maps to another position of the group,
      // and following the map from any position of a group reaches the same position, its root,
      // which maps to itself.
      IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> parent = new IdentityHashMap<>();
      for (Link link : links) {
        if (link.hierarchies().contains(top)) {
          parent.putIfAbsent(link.position1(), link.position1());
          parent.putIfAbsent(link.position2(), link.position2());
          AnnotatedTypeMirror root1 = root(parent, link.position1());
          AnnotatedTypeMirror root2 = root(parent, link.position2());
          @SuppressWarnings("interning:not.interned") // Positions are compared by identity.
          boolean sameGroup = root1 == root2;
          if (!sameGroup) {
            parent.put(root1, root2);
          }
        }
      }
      if (parent.isEmpty()) {
        return new IdentityHashMap<>();
      }
      IdentityHashMap<AnnotatedTypeMirror, List<Copy>> copiesOfRoot = new IdentityHashMap<>();
      for (AnnotatedTypeMirror position : parent.keySet()) {
        for (Copy copy : copies.getOrDefault(position, Collections.emptyList())) {
          if (copy.hierarchies().contains(top) && !copy.ignoredHierarchies().contains(top)) {
            copiesOfRoot.computeIfAbsent(root(parent, position), k -> new ArrayList<>()).add(copy);
          }
        }
      }
      IdentityHashMap<AnnotatedTypeMirror, List<Copy>> result = new IdentityHashMap<>();
      for (AnnotatedTypeMirror position : parent.keySet()) {
        List<Copy> groupCopies = copiesOfRoot.get(root(parent, position));
        if (groupCopies != null) {
          result.put(position, groupCopies);
        }
      }
      return result;
    }

    /**
     * Returns the root of the group of {@code position} in {@code parent}; see {@link
     * #copiesFromNotIgnoredIntoGroup}.
     *
     * @param parent a map from each position of a group to another position of the group
     * @param position a key of {@code parent}
     * @return the root of the group of {@code position}
     */
    @SuppressWarnings("interning:not.interned") // Positions are compared by identity.
    private static AnnotatedTypeMirror root(
        IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> parent,
        AnnotatedTypeMirror position) {
      AnnotatedTypeMirror result = position;
      AnnotatedTypeMirror next = parent.get(result);
      while (next != null && next != result) {
        result = next;
        next = parent.get(result);
      }
      return result;
    }
  }

  /**
   * Two corresponding positions whose annotations are both ignored and must get the same
   * annotations, because one gets a copy from the other; see {@link Replacements#apply}.
   *
   * @param position1 a position that gets a copy from {@code position2}
   * @param position2 the corresponding position of the other type
   * @param hierarchies the top annotations of the hierarchies in which the annotations at both
   *     positions are ignored and {@code position1} gets a copy from {@code position2}
   */
  private record Link(
      AnnotatedTypeMirror position1,
      AnnotatedTypeMirror position2,
      AnnotationMirrorSet hierarchies) {}

  /**
   * A meet of an ignored position with a corresponding ignored position of the other type; see
   * {@link Replacements}.
   *
   * @param own a snapshot of the position, or of its bound (see {@link #boundOf}) if it is a
   *     wildcard
   * @param other a snapshot of the corresponding position of the other type, or of its bound
   * @param hierarchies the top annotations of the hierarchies in which the annotations at both
   *     positions are ignored
   */
  private record Meet(
      AnnotatedTypeMirror own, AnnotatedTypeMirror other, AnnotationMirrorSet hierarchies) {}

  /**
   * Gives {@code target} the greatest lower bound of its annotation and the annotations of the
   * other positions of {@code meets}, in the hierarchy of {@code top}. Does nothing if no meet is
   * in that hierarchy, or if a greatest lower bound cannot be computed.
   *
   * @param target an ignored position; side-effected by this method
   * @param meets the meets of {@code target}
   * @param top the top annotation of the hierarchy
   * @param qh the qualifier hierarchy
   */
  private static void applyMeets(
      AnnotatedTypeMirror target, List<Meet> meets, AnnotationMirror top, QualifierHierarchy qh) {
    AnnotationMirror glb = null;
    for (Meet meet : meets) {
      if (!meet.hierarchies().contains(top)) {
        continue;
      }
      // `meet.own()` is the same snapshot for every meet of `target`.
      AnnotatedTypeMirror own = meet.own();
      if (glb == null) {
        glb = own.getAnnotationInHierarchy(top);
        if (glb == null) {
          return;
        }
      }
      AnnotationMirror other = meet.other().getAnnotationInHierarchy(top);
      if (other == null) {
        return;
      }
      glb =
          qh.greatestLowerBoundShallow(
              glb, own.getUnderlyingType(), other, meet.other().getUnderlyingType());
      if (glb == null) {
        return;
      }
    }
    if (glb != null) {
      target.replaceAnnotation(glb);
    }
  }

  /**
   * How the annotation copied into an ignored position must relate to the annotation of the source
   * of a {@link Copy}.
   */
  private enum Direction {
    /** The annotation must be that of the source, which is not a wildcard's bound. */
    EQUAL,
    /** The annotation must be above that of the source, which is a wildcard's lower bound. */
    ABOVE,
    /** The annotation must be below that of the source, which is a wildcard's upper bound. */
    BELOW
  }

  /**
   * A copy of annotations into an ignored position, from a corresponding position of the other
   * type.
   *
   * @param source a snapshot of the position whose annotations are copied, or of its bound (see
   *     {@link #boundOf}) if it is a wildcard; it is not modified when annotations are replaced
   * @param direction how the copied annotation relates to that of {@code source}
   * @param hierarchies the top annotations of the hierarchies in which to copy annotations
   * @param ignoredHierarchies the elements of {@code hierarchies} in which the annotations of the
   *     position that {@code source} is a snapshot of are ignored
   */
  private record Copy(
      AnnotatedTypeMirror source,
      Direction direction,
      AnnotationMirrorSet hierarchies,
      AnnotationMirrorSet ignoredHierarchies) {

    /**
     * Returns a copy of annotations from {@code from}, in the hierarchies of {@code hierarchies}.
     *
     * @param from the position whose annotations are copied; if it is a wildcard, the annotations
     *     of its bound are copied (see {@link #boundOf})
     * @param unwrapped the wildcard whose bound {@code from} is, if {@code from} corresponds to the
     *     target only because that wildcard was replaced by its bound (see {@link
     *     PositionTest#test}); otherwise null. If non-null, the copy has that wildcard's direction.
     * @param hierarchies the top annotations of the hierarchies in which to copy annotations
     * @param ignoredHierarchies the elements of {@code hierarchies} in which the annotations of
     *     {@code from} are ignored
     * @param snapshots a map from each position that is copied from to its snapshot, which is
     *     shared by all copies from that position; side-effected by this method
     * @return a copy of annotations from {@code from}
     */
    static Copy from(
        AnnotatedTypeMirror from,
        @Nullable AnnotatedWildcardType unwrapped,
        AnnotationMirrorSet hierarchies,
        AnnotationMirrorSet ignoredHierarchies,
        Map<AnnotatedTypeMirror, AnnotatedTypeMirror> snapshots) {
      Direction direction;
      AnnotatedTypeMirror directionSource = unwrapped != null ? unwrapped : from;
      if (directionSource instanceof AnnotatedWildcardType wildcard) {
        direction =
            wildcard.getSuperBound().getKind() != TypeKind.NULL ? Direction.ABOVE : Direction.BELOW;
      } else {
        direction = Direction.EQUAL;
      }
      AnnotatedTypeMirror source =
          snapshots.computeIfAbsent(boundOf(from), AnnotatedTypeMirror::deepCopy);
      return new Copy(source, direction, hierarchies, ignoredHierarchies);
    }
  }

  /**
   * Gives {@code target} the annotations of the sources of {@code copies}, in the hierarchy of
   * {@code top}. The result does not depend on the order of {@code copies}.
   *
   * <p>A wildcard and its bound both correspond to the same position (see {@link
   * #allCorrespondingPositionsMatch}), so {@code target} can get two copies from the same source:
   * one from the wildcard and one from its bound. Then the wildcard's direction is used, so the
   * bound does not become a requirement that the annotation equal that of the bound.
   *
   * <p>In a hierarchy in which every copy is from the same source, {@code target} gets its primary
   * annotation as by {@link #copyPrimaryAnnotationInHierarchy}. Otherwise, the annotations that are
   * copied are combined so that {@code target} satisfies every source, if possible, according to
   * its {@link Direction}:
   *
   * <ul>
   *   <li>the bound of a wildcard with a lower bound requires the annotation to be above that of
   *       the bound;
   *   <li>the bound of any other wildcard requires the annotation to be below that of the bound;
   *   <li>any other source requires the annotation to be that of the source.
   * </ul>
   *
   * <p>{@code target} gets the least upper bound of the annotations that it must be above, if there
   * are any; otherwise, the greatest lower bound of the annotations that it must be below. For
   * example, if the copies are from {@code ? extends @NonNull String} and {@code ?
   * extends @Nullable String}, then {@code target} gets {@code @NonNull}, which satisfies both.
   *
   * @param target an ignored position; side-effected by this method
   * @param copies the copies into {@code target}
   * @param top the top annotation of the hierarchy in which to combine the copies
   * @param qh the qualifier hierarchy
   * @return true if some copy into {@code target} is in the hierarchy of {@code top}
   */
  private static boolean combineCopies(
      AnnotatedTypeMirror target, List<Copy> copies, AnnotationMirror top, QualifierHierarchy qh) {
    // The direction of each source.  A wildcard's direction overrides the EQUAL direction of a
    // copy from its bound.
    IdentityHashMap<AnnotatedTypeMirror, Direction> sources = new IdentityHashMap<>();
    for (Copy copy : copies) {
      if (copy.hierarchies().contains(top)) {
        sources.merge(copy.source(), copy.direction(), (d1, d2) -> d1 == Direction.EQUAL ? d2 : d1);
      }
    }
    if (sources.isEmpty()) {
      return false;
    }
    if (sources.size() == 1) {
      copyPrimaryAnnotationInHierarchy(sources.keySet().iterator().next(), target, top);
      return true;
    }
    AnnotationMirror lower = null;
    AnnotationMirror upper = null;
    for (Map.Entry<AnnotatedTypeMirror, Direction> entry : sources.entrySet()) {
      AnnotationMirror anno = entry.getKey().getAnnotationInHierarchy(top);
      if (anno == null) {
        continue;
      }
      Direction direction = entry.getValue();
      if (direction != Direction.BELOW) {
        lower = lower == null ? anno : qh.leastUpperBoundQualifiersOnly(lower, anno);
      }
      if (direction != Direction.ABOVE) {
        upper = upper == null ? anno : qh.greatestLowerBoundQualifiersOnly(upper, anno);
      }
    }
    if (lower != null) {
      target.replaceAnnotation(lower);
    } else if (upper != null) {
      target.replaceAnnotation(upper);
    }
    return true;
  }

  /** A test of a pair of corresponding positions; see {@link #allCorrespondingPositionsMatch}. */
  @FunctionalInterface
  private interface PositionTest {
    /**
     * Returns true if the test holds for {@code position1} and {@code position2}. The test can
     * side-effect them.
     *
     * <p>Where one type has a wildcard and the other does not, the wildcard's bound, rather than
     * the wildcard, corresponds to the other type. Then the wildcard is passed as well, because the
     * bound constrains an annotation only in one direction: for example, the type argument {@code ?
     * extends @NonNull String} is satisfied by anything below {@code @NonNull}.
     *
     * @param position1 a position of the first type
     * @param position2 the corresponding position of the second type
     * @param unwrapped1 the wildcard whose bound is {@code position1}, if {@code position1}
     *     corresponds to {@code position2} only because that wildcard was replaced by its bound;
     *     otherwise null
     * @param unwrapped2 the wildcard whose bound is {@code position2}, if {@code position2}
     *     corresponds to {@code position1} only because that wildcard was replaced by its bound;
     *     otherwise null
     * @return true if the test holds for {@code position1} and {@code position2}
     */
    boolean test(
        AnnotatedTypeMirror position1,
        AnnotatedTypeMirror position2,
        @Nullable AnnotatedWildcardType unwrapped1,
        @Nullable AnnotatedWildcardType unwrapped2);
  }

  /**
   * Gives {@code position1} and {@code position2} the greatest lower bound of their annotations, in
   * each hierarchy in which the annotations at both are ignored, as a meet of {@link Replacements}
   * does at each pair of corresponding positions. Positions nested in them are not changed.
   *
   * @param position1 a position; side-effected by this method
   * @param position2 the corresponding position of the other type; side-effected by this method
   * @param ignored1 the ignored positions of the type that contains {@code position1}
   * @param ignored2 the ignored positions of the type that contains {@code position2}
   * @param qh the qualifier hierarchy
   */
  private static void replaceBothIgnoredWithGlbAt(
      AnnotatedTypeMirror position1,
      AnnotatedTypeMirror position2,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
      QualifierHierarchy qh) {
    AnnotationMirrorSet bothIgnored =
        new AnnotationMirrorSet(ignoredHierarchies(ignored1, position1));
    bothIgnored.retainAll(ignoredHierarchies(ignored2, position2));
    AnnotatedTypeMirror bound1 = boundOf(position1);
    AnnotatedTypeMirror bound2 = boundOf(position2);
    if (bothIgnored.isEmpty()
        || bound1.getKind() == TypeKind.TYPEVAR
        || bound2.getKind() == TypeKind.TYPEVAR) {
      return;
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
  }

  /**
   * Returns true if {@code test} holds for each pair of corresponding positions of {@code atm1} and
   * {@code atm2}, starting with {@code atm1} and {@code atm2} themselves. A position is tested
   * before the positions nested in it, and no position is tested after {@code test} returns false.
   * Positions correspond only where the two types have the same structure, with two exceptions:
   *
   * <ul>
   *   <li>Where one type has a wildcard and the other does not, the wildcard's bound (see {@link
   *       #boundOf}), rather than the wildcard itself, corresponds to the other type, so the
   *       positions nested in the bound correspond to those nested in the other type. For example,
   *       in {@code List<? extends Box<@A String>>} and {@code List<Box<@B String>>}, {@code Box<@A
   *       String>} corresponds to {@code Box<@B String>}, and {@code @A String} corresponds to
   *       {@code @B String}; the wildcard {@code ? extends Box<@A String>} corresponds to nothing.
   *       When the test is applied to the bound, it is also given the wildcard (see {@link
   *       PositionTest#test}).
   *   <li>Where the two types are declared types of different classes, one a subclass of the other,
   *       a type argument of the subclass corresponds to each position of the superclass's type
   *       arguments at which the subclass's declaration of its supertype uses that type parameter
   *       (see {@link #alignedTypeArgumentsMatch}). For example, given {@code class Flip<A, B>
   *       implements Pair<B, A>}, in {@code Flip<@A String, @B String>} and {@code Pair<@C
   *       String, @D String>}, {@code @A String} corresponds to {@code @D String}; and given {@code
   *       class Wrap<A> implements Parent<List<A>>}, in {@code Wrap<@A String>} and {@code
   *       Parent<List<@B String>>}, {@code @A String} corresponds to {@code @B String}.
   * </ul>
   *
   * @param atm1 a type
   * @param atm2 a type
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @param types the type utilities
   * @return true if {@code test} holds for each pair of corresponding positions
   */
  private static boolean allCorrespondingPositionsMatch(
      AnnotatedTypeMirror atm1, AnnotatedTypeMirror atm2, PositionTest test, Types types) {
    return allCorrespondingPositionsMatch(atm1, atm2, test, new IdentityHashMap<>(), types);
  }

  /**
   * Returns true if {@code test} holds for each pair of corresponding positions of {@code atm1} and
   * {@code atm2}; see {@link #allCorrespondingPositionsMatch(AnnotatedTypeMirror,
   * AnnotatedTypeMirror, PositionTest, Types)}. A pair of positions at least one of which is a
   * wildcard is visited at most once.
   *
   * @param atm1 a type
   * @param atm2 a type
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been visited (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@code test} holds for each pair of corresponding positions
   */
  private static boolean allCorrespondingPositionsMatch(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    // The type argument of a raw type can be a wildcard that is reachable from its own bound (see
    // BoundsInitializer).  Every cycle that this method traverses passes through a wildcard, so
    // stopping at a repeated pair that includes a wildcard ensures termination.  The pair was
    // already visited, so it does not make the result false.
    if ((atm1.getKind() == TypeKind.WILDCARD || atm2.getKind() == TypeKind.WILDCARD)
        && !addPair(visitedWildcards, atm1, atm2)) {
      return true;
    }
    AnnotatedWildcardType unwrapped1 = null;
    AnnotatedWildcardType unwrapped2 = null;
    if (atm1.getKind() != atm2.getKind()) {
      // A type argument corresponds to a wildcard's bound, not to the wildcard itself; see
      // #boundOf.  The pair of the wildcard and the type argument is not tested: the test would see
      // the wildcard's ignored hierarchies, not those of the bound that supplies its annotations.
      // The test is told about the wildcard, though, because the bound constrains the annotation
      // only in the wildcard's direction.
      if (atm1 instanceof AnnotatedWildcardType wildcard) {
        unwrapped1 = wildcard;
        atm1 = boundOf(wildcard);
      } else if (atm2 instanceof AnnotatedWildcardType wildcard) {
        unwrapped2 = wildcard;
        atm2 = boundOf(wildcard);
      }
    }
    if (!test.test(atm1, atm2, unwrapped1, unwrapped2)) {
      return false;
    }
    if (atm1.getKind() != atm2.getKind()) {
      return true;
    }
    switch (atm1.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType dt1 = (AnnotatedDeclaredType) atm1;
        AnnotatedDeclaredType dt2 = (AnnotatedDeclaredType) atm2;
        if (!types.isSameType(
            types.erasure(dt1.getUnderlyingType()), types.erasure(dt2.getUnderlyingType()))) {
          return alignedTypeArgumentsMatch(dt1, dt2, test, visitedWildcards, types);
        }
        if (!allCorrespondingPositionsMatchPairwise(
            dt1.getTypeArguments(), dt2.getTypeArguments(), test, visitedWildcards, types)) {
          return false;
        }
        AnnotatedDeclaredType enclosing1 = dt1.getEnclosingType();
        AnnotatedDeclaredType enclosing2 = dt2.getEnclosingType();
        return enclosing1 == null
            || enclosing2 == null
            || allCorrespondingPositionsMatch(
                enclosing1, enclosing2, test, visitedWildcards, types);
      }
      case ARRAY -> {
        return allCorrespondingPositionsMatch(
            ((AnnotatedArrayType) atm1).getComponentType(),
            ((AnnotatedArrayType) atm2).getComponentType(),
            test,
            visitedWildcards,
            types);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wt1 = (AnnotatedWildcardType) atm1;
        AnnotatedWildcardType wt2 = (AnnotatedWildcardType) atm2;
        return allCorrespondingPositionsMatch(
                wt1.getExtendsBound(), wt2.getExtendsBound(), test, visitedWildcards, types)
            && allCorrespondingPositionsMatch(
                wt1.getSuperBound(), wt2.getSuperBound(), test, visitedWildcards, types);
      }
      case INTERSECTION -> {
        return allCorrespondingPositionsMatchPairwise(
            ((AnnotatedIntersectionType) atm1).getBounds(),
            ((AnnotatedIntersectionType) atm2).getBounds(),
            test,
            visitedWildcards,
            types);
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   * type arguments of {@code dt1} and {@code dt2}, which are declared types of different classes.
   * If one class is a subclass of the other, then a type argument of the subclass corresponds to
   * each position of the superclass's type arguments at which the subclass's declaration of its
   * supertype uses that type parameter of the subclass, at any depth; see {@link
   * #occurrencesMatch}. For example, given {@code class Flip<A, B> implements Pair<B, A>}, the
   * first type argument of {@code Flip} corresponds to the second type argument of {@code Pair};
   * and given {@code class Wrap<A> implements Parent<List<A>>}, the type argument of {@code Wrap}
   * corresponds to the type argument of the type argument of {@code Parent}. A type argument of an
   * enclosing type of the subclass type corresponds in the same way to each position at which the
   * declaration uses that enclosing class's type parameter (see {@link SubclassArguments}).
   * Otherwise, no type arguments correspond. Enclosing types never correspond to each other.
   *
   * @param dt1 a declared type
   * @param dt2 a declared type of a different class than {@code dt1}
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     type arguments
   */
  private static boolean alignedTypeArgumentsMatch(
      AnnotatedDeclaredType dt1,
      AnnotatedDeclaredType dt2,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    TypeElement element1 = (TypeElement) dt1.getUnderlyingType().asElement();
    TypeElement element2 = (TypeElement) dt2.getUnderlyingType().asElement();
    List<? extends AnnotatedTypeMirror> args1 = dt1.getTypeArguments();
    List<? extends AnnotatedTypeMirror> args2 = dt2.getTypeArguments();
    if (args1.size() != element1.getTypeParameters().size()
        || args2.size() != element2.getTypeParameters().size()) {
      // A raw type.
      return true;
    }
    DeclaredType supertype = supertypeOfClass((DeclaredType) element1.asType(), element2, types);
    boolean firstIsSubclass = supertype != null;
    if (supertype == null) {
      supertype = supertypeOfClass((DeclaredType) element2.asType(), element1, types);
      if (supertype == null) {
        return true;
      }
    }
    List<? extends AnnotatedTypeMirror> superArgs = firstIsSubclass ? args2 : args1;
    List<? extends TypeMirror> patterns = supertype.getTypeArguments();
    if (patterns.size() != superArgs.size()) {
      // The subclass's declaration of its supertype is raw.
      return true;
    }
    SubclassArguments sub = SubclassArguments.of(firstIsSubclass ? dt1 : dt2, firstIsSubclass);
    Iterator<? extends AnnotatedTypeMirror> superIter = superArgs.iterator();
    for (TypeMirror pattern : patterns) {
      if (!occurrencesMatch(pattern, superIter.next(), sub, test, visitedWildcards, types)) {
        return false;
      }
    }
    return true;
  }

  /**
   * The type arguments of the subclass in {@link #alignedTypeArgumentsMatch}, or of the class of
   * the lower bound in {@link #lowerBoundOccurrencesMatch}, together with those of its enclosing
   * types. The declaration of the class's supertype can use the type parameters of the classes that
   * enclose it: for example, given {@code class Outer<A> { class Inner implements Parent<A> {} }},
   * in {@code Outer<@A String>.Inner} and {@code Parent<@B String>}, {@code @A String} corresponds
   * to {@code @B String}.
   *
   * @param params the type parameters of the class and of the classes that enclose it
   * @param args the type arguments of the class and of its enclosing types, one per element of
   *     {@code params}
   * @param isFirst true if the class's type is part of the first of the two types being compared,
   *     so that its positions are passed first to the test
   */
  private record SubclassArguments(
      List<? extends TypeParameterElement> params,
      List<? extends AnnotatedTypeMirror> args,
      boolean isFirst) {

    /**
     * Returns the type arguments of {@code type} and of its enclosing types. The type arguments of
     * a raw enclosing type, and of the types that enclose it, are omitted.
     *
     * @param type a declared type that is not raw
     * @param isFirst true if {@code type} is part of the first of the two types being compared
     * @return the type arguments of {@code type} and of its enclosing types
     */
    static SubclassArguments of(AnnotatedDeclaredType type, boolean isFirst) {
      List<TypeParameterElement> params = new ArrayList<>();
      List<AnnotatedTypeMirror> args = new ArrayList<>();
      for (AnnotatedDeclaredType t = type; t != null; t = t.getEnclosingType()) {
        List<? extends TypeParameterElement> tParams =
            ((TypeElement) t.getUnderlyingType().asElement()).getTypeParameters();
        List<? extends AnnotatedTypeMirror> tArgs = t.getTypeArguments();
        if (tArgs.size() != tParams.size()) {
          // A raw type.
          break;
        }
        params.addAll(tParams);
        args.addAll(tArgs);
      }
      return new SubclassArguments(params, args, isFirst);
    }
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each type argument of the
   * subclass and each position of {@code superPart} at which {@code pattern} uses the subclass's
   * type parameter for that argument. {@code pattern} is part of the subclass's declaration of its
   * supertype, such as {@code List<A>} in {@code class Wrap<A> implements Parent<List<A>>}, and
   * {@code superPart} is the same part of the supertype being compared. Only positions where {@code
   * pattern} and {@code superPart} have the same structure are matched; if {@code superPart} is a
   * wildcard where {@code pattern} is not, its bound (see {@link #boundOf}) is used.
   *
   * <p>Where that bound is a declared type of a different class than {@code pattern}, positions
   * correspond as in the type hierarchy, which compares the bound with a type that {@code pattern}
   * describes through the supertype of the subclass type:
   *
   * <ul>
   *   <li>An upper bound of a superclass of {@code pattern}'s class is matched against the
   *       supertype of {@code pattern} whose class is that of the bound. For example, given {@code
   *       class Wrap<A> implements Parent<ArrayList<A>>}, in {@code Wrap<@A String>} and {@code
   *       Parent<? extends List<@B String>>}, {@code @A String} corresponds to {@code @B String},
   *       because {@code ArrayList<A>} is viewed as {@code List<A>}.
   *   <li>A lower bound of a subclass of {@code pattern}'s class is viewed as {@code pattern}'s
   *       class; see {@link #lowerBoundOccurrencesMatch}.
   * </ul>
   *
   * @param pattern part of the subclass's declaration of its supertype
   * @param superPart the corresponding part of the supertype being compared
   * @param sub the type arguments of the subclass
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean occurrencesMatch(
      TypeMirror pattern,
      AnnotatedTypeMirror superPart,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    switch (pattern.getKind()) {
      case TYPEVAR -> {
        AnnotatedTypeMirror subArg = argumentFor(pattern, sub, types);
        if (subArg == null) {
          // A type variable that is neither a type parameter of the subclass nor one of an
          // enclosing class whose type argument is known, such as one of an enclosing method.
          return true;
        }
        return sub.isFirst()
            ? allCorrespondingPositionsMatch(subArg, superPart, test, visitedWildcards, types)
            : allCorrespondingPositionsMatch(superPart, subArg, test, visitedWildcards, types);
      }
      case DECLARED -> {
        AnnotatedTypeMirror part = boundOf(superPart);
        if (part.getKind() != TypeKind.DECLARED) {
          return true;
        }
        DeclaredType patternDT = (DeclaredType) pattern;
        AnnotatedDeclaredType partDT = (AnnotatedDeclaredType) part;
        if (!types.isSameType(
            types.erasure(patternDT), types.erasure(partDT.getUnderlyingType()))) {
          if (!(superPart instanceof AnnotatedWildcardType wildcard)) {
            // The type hierarchy requires a type argument that is not a wildcard to have the class
            // of the other type argument.
            return true;
          }
          TypeElement partElement = (TypeElement) partDT.getUnderlyingType().asElement();
          if (wildcard.getSuperBound().getKind() == TypeKind.NULL) {
            DeclaredType patternAsPart = supertypeOfClass(patternDT, partElement, types);
            // Pass the wildcard rather than its bound, so that the type arguments of
            // `patternAsPart` are known to be compared for containment.
            return patternAsPart == null
                || occurrencesMatch(patternAsPart, wildcard, sub, test, visitedWildcards, types);
          }
          return lowerBoundOccurrencesMatch(patternDT, partDT, sub, test, visitedWildcards, types);
        }
        // The type hierarchy compares the type arguments for containment if `part` is the upper
        // bound of a wildcard, and for equality if `part` is not a wildcard's bound.  (If `part` is
        // a lower bound, then containment is in the other direction, which a wildcard of
        // `superPart` cannot express, so the type arguments are matched as for equality.)
        boolean keepDirection =
            superPart instanceof AnnotatedWildcardType partWildcard
                && partWildcard.getSuperBound().getKind() == TypeKind.NULL;
        List<? extends TypeMirror> patternArgs = patternDT.getTypeArguments();
        List<? extends AnnotatedTypeMirror> partArgs = partDT.getTypeArguments();
        if (patternArgs.size() == partArgs.size()) {
          Iterator<? extends AnnotatedTypeMirror> partIter = partArgs.iterator();
          for (TypeMirror patternArg : patternArgs) {
            AnnotatedTypeMirror partArg = partIter.next();
            boolean argsMatch =
                patternArg.getKind() == TypeKind.WILDCARD
                    ? wildcardOccurrencesMatch(
                        (WildcardType) patternArg,
                        partArg,
                        keepDirection,
                        sub,
                        test,
                        visitedWildcards,
                        types)
                    : occurrencesMatch(patternArg, partArg, sub, test, visitedWildcards, types);
            if (!argsMatch) {
              return false;
            }
          }
        }
        TypeMirror patternEnclosing = patternDT.getEnclosingType();
        AnnotatedDeclaredType partEnclosing = partDT.getEnclosingType();
        return patternEnclosing.getKind() != TypeKind.DECLARED
            || partEnclosing == null
            || occurrencesMatch(
                patternEnclosing, partEnclosing, sub, test, visitedWildcards, types);
      }
      case ARRAY -> {
        AnnotatedTypeMirror part = boundOf(superPart);
        return part.getKind() != TypeKind.ARRAY
            || occurrencesMatch(
                ((ArrayType) pattern).getComponentType(),
                ((AnnotatedArrayType) part).getComponentType(),
                sub,
                test,
                visitedWildcards,
                types);
      }
      case WILDCARD -> {
        return wildcardOccurrencesMatch(
            (WildcardType) pattern, superPart, false, sub, test, visitedWildcards, types);
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns true if {@link #occurrencesMatch} holds for {@code pattern}, a wildcard in the
   * subclass's declaration of its supertype, and {@code superPart}, the corresponding part of the
   * supertype being compared. Only the bounds of two wildcards that both have a lower bound or both
   * have none are matched.
   *
   * <p>If {@code keepDirection} is true and the bound of {@code pattern} is a use of the subclass's
   * type parameter whose type argument is not a wildcard, then that type argument is matched
   * against the wildcard {@code superPart} itself, which {@link #allCorrespondingPositionsMatch}
   * replaces by its bound and passes to the test. The test then knows that the bound constrains the
   * type argument in only one direction. For example, given {@code class Wrap<X> implements
   * Parent<List<? extends X>>}, in {@code Wrap<@A String>} and {@code Parent<? extends List<?
   * extends @B String>>}, the type hierarchy requires only that {@code @A} be below {@code @B}.
   * Positions nested in the bound, such as {@code @A String} in {@code List<? extends List<X>>},
   * are invariant, so they are matched as usual.
   *
   * @param pattern a wildcard in the subclass's declaration of its supertype
   * @param superPart the corresponding part of the supertype being compared
   * @param keepDirection true if the type hierarchy compares the containment of the wildcards
   *     rather than their equality: that is, the declared type of which {@code pattern} is a type
   *     argument corresponds to the upper bound of a wildcard
   * @param sub the type arguments of the subclass
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean wildcardOccurrencesMatch(
      WildcardType pattern,
      AnnotatedTypeMirror superPart,
      boolean keepDirection,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (!(superPart instanceof AnnotatedWildcardType partWT)) {
      return true;
    }
    TypeMirror patternExtends = pattern.getExtendsBound();
    TypeMirror patternSuper = pattern.getSuperBound();
    if ((patternSuper != null) != (partWT.getSuperBound().getKind() != TypeKind.NULL)) {
      // One wildcard has a lower bound and the other does not.
      return true;
    }
    // At most one of the bounds is non-null.  The bound of `partWT` that #boundOf returns is the
    // one that corresponds to it.
    TypeMirror patternBound = patternSuper != null ? patternSuper : patternExtends;
    if (patternBound == null) {
      return true;
    }
    AnnotatedTypeMirror subArg = keepDirection ? argumentFor(patternBound, sub, types) : null;
    if (subArg != null && subArg.getKind() != TypeKind.WILDCARD) {
      return sub.isFirst()
          ? allCorrespondingPositionsMatch(subArg, partWT, test, visitedWildcards, types)
          : allCorrespondingPositionsMatch(partWT, subArg, test, visitedWildcards, types);
    }
    return occurrencesMatch(patternBound, boundOf(partWT), sub, test, visitedWildcards, types);
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each type argument of the
   * subclass and each position of {@code lowerBound} that corresponds to a position of {@code
   * pattern} at which {@code pattern} uses the subclass's type parameter for that argument; see
   * {@link #occurrencesMatch}. {@code lowerBound} is the lower bound of a wildcard that corresponds
   * to {@code pattern}, and its class is a subclass of that of {@code pattern}. The type hierarchy
   * compares {@code lowerBound} with the type that {@code pattern} describes by viewing {@code
   * lowerBound} as {@code pattern}'s class, so the positions of {@code lowerBound} correspond
   * through its class's declaration of its supertype. For example, given {@code class Wrap<A>
   * implements Parent<List<A>>}, in {@code Wrap<@A String>} and {@code Parent<? super ArrayList<@B
   * String>>}, {@code @A String} corresponds to {@code @B String}, because the declaration of
   * {@code ArrayList<E>} gives {@code List<E>} as its supertype. If {@code lowerBound} is raw, or
   * its class is not a subclass of that of {@code pattern}, then no positions correspond.
   *
   * <p>A part of that declaration that uses no type parameter, such as {@code @NonNull String} in
   * {@code class NonNullStrings extends ArrayList<@NonNull String>}, has annotations of its own,
   * which the type hierarchy compares. Where {@code pattern} uses a type parameter of the subclass
   * and the declaration has such a part, that type argument corresponds to the part, in the
   * supertype of {@code lowerBound} whose class is that of {@code pattern}. For example, in {@code
   * Wrap<@A String>} and {@code Parent<? super NonNullStrings>}, {@code @A String} corresponds to
   * the {@code @NonNull String} of {@code List<@NonNull String>}.
   *
   * @param pattern part of the subclass's declaration of its supertype
   * @param lowerBound the lower bound of the wildcard that corresponds to {@code pattern}
   * @param sub the type arguments of the subclass
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean lowerBoundOccurrencesMatch(
      DeclaredType pattern,
      AnnotatedDeclaredType lowerBound,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    TypeElement lowerBoundElement = (TypeElement) lowerBound.getUnderlyingType().asElement();
    List<? extends AnnotatedTypeMirror> lowerBoundArgs = lowerBound.getTypeArguments();
    if (lowerBoundArgs.size() != lowerBoundElement.getTypeParameters().size()) {
      // A raw type.
      return true;
    }
    TypeElement patternElement = (TypeElement) pattern.asElement();
    DeclaredType lowerBoundPattern =
        supertypeOfClass((DeclaredType) lowerBoundElement.asType(), patternElement, types);
    if (lowerBoundPattern == null) {
      return true;
    }
    // The type arguments of the class of `lowerBound` are on the other side of the comparison
    // from those of the subclass.
    SubclassArguments lowerBoundSub = SubclassArguments.of(lowerBound, !sub.isFirst());
    return patternsMatch(
        pattern,
        lowerBoundPattern,
        sub,
        lowerBoundSub,
        annotatedSupertypeOfClass(lowerBound, patternElement, types),
        test,
        visitedWildcards,
        types);
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   * positions of the types that {@code pattern1} and {@code pattern2} describe. {@code pattern1} is
   * written in terms of the type parameters of {@code args1}, and each of its uses of one of those
   * type parameters stands for the corresponding type argument; likewise {@code pattern2} and
   * {@code args2}. Where {@code pattern1} uses a type parameter of {@code args1}, that type
   * argument corresponds to the part of the type that {@code pattern2} describes at the same
   * position (see {@link #occurrencesMatch}), and vice versa. Elsewhere, only positions where
   * {@code pattern1} and {@code pattern2} have the same structure are matched.
   *
   * <p>Where {@code pattern1} uses a type parameter of {@code args1} and the corresponding part of
   * {@code pattern2} uses no type parameter of {@code args2}, the annotations of that part are
   * those of {@code projected2}, the annotated type that {@code pattern2} describes; then the type
   * argument corresponds to the part of {@code projected2} at the same position.
   *
   * @param pattern1 a type written in terms of the type parameters of {@code args1}
   * @param pattern2 a type written in terms of the type parameters of {@code args2}
   * @param args1 the type arguments for the type parameters that {@code pattern1} uses
   * @param args2 the type arguments for the type parameters that {@code pattern2} uses
   * @param projected2 the annotated type that {@code pattern2} describes, or null if it is not
   *     known; its positions are not positions of either type being compared, so annotations copied
   *     into them are discarded
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean patternsMatch(
      TypeMirror pattern1,
      TypeMirror pattern2,
      SubclassArguments args1,
      SubclassArguments args2,
      @Nullable AnnotatedTypeMirror projected2,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    AnnotatedTypeMirror arg1 = argumentFor(pattern1, args1, types);
    if (arg1 != null) {
      if (projected2 != null && !usesTypeParameter(pattern2, args2, types)) {
        return args1.isFirst()
            ? allCorrespondingPositionsMatch(arg1, projected2, test, visitedWildcards, types)
            : allCorrespondingPositionsMatch(projected2, arg1, test, visitedWildcards, types);
      }
      // TODO: Where `pattern2` uses a type parameter of `args2` in some parts and not in others,
      // such as `Map<E, String>`, match the other parts against `projected2` too.
      return occurrencesMatch(pattern2, arg1, args2, test, visitedWildcards, types);
    }
    AnnotatedTypeMirror arg2 = argumentFor(pattern2, args2, types);
    if (arg2 != null) {
      return occurrencesMatch(pattern1, arg2, args1, test, visitedWildcards, types);
    }
    if (pattern1.getKind() != pattern2.getKind()) {
      return true;
    }
    switch (pattern1.getKind()) {
      case DECLARED -> {
        DeclaredType dt1 = (DeclaredType) pattern1;
        DeclaredType dt2 = (DeclaredType) pattern2;
        if (!types.isSameType(types.erasure(dt1), types.erasure(dt2))) {
          return true;
        }
        AnnotatedDeclaredType projectedDT =
            projected2 instanceof AnnotatedDeclaredType adt ? adt : null;
        List<? extends TypeMirror> typeArgs1 = dt1.getTypeArguments();
        List<? extends TypeMirror> typeArgs2 = dt2.getTypeArguments();
        if (typeArgs1.size() == typeArgs2.size()) {
          List<? extends AnnotatedTypeMirror> projectedArgs =
              projectedDT != null && projectedDT.getTypeArguments().size() == typeArgs2.size()
                  ? projectedDT.getTypeArguments()
                  : null;
          for (int i = 0; i < typeArgs1.size(); i++) {
            if (!patternsMatch(
                typeArgs1.get(i),
                typeArgs2.get(i),
                args1,
                args2,
                projectedArgs != null ? projectedArgs.get(i) : null,
                test,
                visitedWildcards,
                types)) {
              return false;
            }
          }
        }
        TypeMirror enclosing1 = dt1.getEnclosingType();
        TypeMirror enclosing2 = dt2.getEnclosingType();
        return enclosing1.getKind() != TypeKind.DECLARED
            || enclosing2.getKind() != TypeKind.DECLARED
            || patternsMatch(
                enclosing1,
                enclosing2,
                args1,
                args2,
                projectedDT != null ? projectedDT.getEnclosingType() : null,
                test,
                visitedWildcards,
                types);
      }
      case ARRAY -> {
        return patternsMatch(
            ((ArrayType) pattern1).getComponentType(),
            ((ArrayType) pattern2).getComponentType(),
            args1,
            args2,
            projected2 instanceof AnnotatedArrayType aat ? aat.getComponentType() : null,
            test,
            visitedWildcards,
            types);
      }
      case WILDCARD -> {
        WildcardType wt1 = (WildcardType) pattern1;
        WildcardType wt2 = (WildcardType) pattern2;
        TypeMirror extends1 = wt1.getExtendsBound();
        TypeMirror extends2 = wt2.getExtendsBound();
        TypeMirror super1 = wt1.getSuperBound();
        TypeMirror super2 = wt2.getSuperBound();
        AnnotatedWildcardType projectedWT =
            projected2 instanceof AnnotatedWildcardType awt ? awt : null;
        return (extends1 == null
                || extends2 == null
                || patternsMatch(
                    extends1,
                    extends2,
                    args1,
                    args2,
                    projectedWT != null ? projectedWT.getExtendsBound() : null,
                    test,
                    visitedWildcards,
                    types))
            && (super1 == null
                || super2 == null
                || patternsMatch(
                    super1,
                    super2,
                    args1,
                    args2,
                    projectedWT != null ? projectedWT.getSuperBound() : null,
                    test,
                    visitedWildcards,
                    types));
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns true if {@code type} uses one of the type parameters of {@code args}, at any depth.
   *
   * @param type a type
   * @param args the type arguments of a class
   * @param types the type utilities
   * @return true if {@code type} uses one of the type parameters of {@code args}
   */
  private static boolean usesTypeParameter(TypeMirror type, SubclassArguments args, Types types) {
    switch (type.getKind()) {
      case TYPEVAR -> {
        return argumentFor(type, args, types) != null;
      }
      case DECLARED -> {
        DeclaredType dt = (DeclaredType) type;
        for (TypeMirror typeArg : dt.getTypeArguments()) {
          if (usesTypeParameter(typeArg, args, types)) {
            return true;
          }
        }
        return usesTypeParameter(dt.getEnclosingType(), args, types);
      }
      case ARRAY -> {
        return usesTypeParameter(((ArrayType) type).getComponentType(), args, types);
      }
      case WILDCARD -> {
        WildcardType wt = (WildcardType) type;
        TypeMirror extendsBound = wt.getExtendsBound();
        TypeMirror superBound = wt.getSuperBound();
        return (extendsBound != null && usesTypeParameter(extendsBound, args, types))
            || (superBound != null && usesTypeParameter(superBound, args, types));
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns a copy of the supertype of {@code type} whose class is {@code superclass}, or null if
   * there is none. This is the annotated counterpart of {@link #supertypeOfClass}: for example,
   * given {@code class NonNullStrings extends ArrayList<@NonNull String>}, the supertype of {@code
   * NonNullStrings} whose class is {@code List} is {@code List<@NonNull String>}.
   *
   * @param type a declared type
   * @param superclass a class
   * @param types the type utilities
   * @return a copy of the supertype of {@code type} whose class is {@code superclass}, or null
   */
  private static @Nullable AnnotatedDeclaredType annotatedSupertypeOfClass(
      AnnotatedDeclaredType type, TypeElement superclass, Types types) {
    TypeMirror superErasure = types.erasure(superclass.asType());
    Queue<AnnotatedDeclaredType> worklist = new ArrayDeque<>();
    worklist.add(type);
    Set<TypeElement> visited = new HashSet<>();
    while (!worklist.isEmpty()) {
      AnnotatedDeclaredType supertype = worklist.remove();
      if (!visited.add((TypeElement) supertype.getUnderlyingType().asElement())) {
        continue;
      }
      if (types.isSameType(types.erasure(supertype.getUnderlyingType()), superErasure)) {
        return supertype.deepCopy();
      }
      worklist.addAll(supertype.directSupertypes());
    }
    return null;
  }

  /**
   * Returns the type argument in {@code args} for {@code type} if {@code type} is one of the type
   * parameters of {@code args}, or null otherwise.
   *
   * @param type a type
   * @param args the type arguments of a class
   * @param types the type utilities
   * @return the type argument in {@code args} for {@code type}, or null
   */
  private static @Nullable AnnotatedTypeMirror argumentFor(
      TypeMirror type, SubclassArguments args, Types types) {
    if (type.getKind() != TypeKind.TYPEVAR) {
      return null;
    }
    List<? extends TypeParameterElement> params = args.params();
    for (int i = 0; i < params.size(); i++) {
      if (types.isSameType(type, params.get(i).asType())) {
        return args.args().get(i);
      }
    }
    return null;
  }

  /**
   * Returns the supertype of {@code type} whose class is {@code superclass}, or null if there is
   * none. For example, given {@code class Flip<A, B> implements Pair<B, A>}, the supertype of the
   * generic declaration {@code Flip<A, B>} whose class is {@code Pair} is {@code Pair<B, A>}, and
   * the supertype of {@code ArrayList<A>} whose class is {@code List} is {@code List<A>}.
   *
   * @param type a declared type
   * @param superclass a class
   * @param types the type utilities
   * @return the supertype of {@code type} whose class is {@code superclass}, or null
   */
  private static @Nullable DeclaredType supertypeOfClass(
      DeclaredType type, TypeElement superclass, Types types) {
    TypeMirror superErasure = types.erasure(superclass.asType());
    Queue<TypeMirror> worklist = new ArrayDeque<>();
    worklist.add(type);
    Set<TypeElement> visited = new HashSet<>();
    while (!worklist.isEmpty()) {
      TypeMirror supertype = worklist.remove();
      if (supertype.getKind() != TypeKind.DECLARED
          || !visited.add((TypeElement) ((DeclaredType) supertype).asElement())) {
        continue;
      }
      if (types.isSameType(types.erasure(supertype), superErasure)) {
        return (DeclaredType) supertype;
      }
      worklist.addAll(types.directSupertypes(supertype));
    }
    return null;
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   * elements of the two lists. If the lists have different lengths, no positions correspond, so
   * returns true without testing any. That is not an error: the lists can be the type arguments of
   * declared types of the same class, one of them raw, or the bounds of intersection types that
   * have different numbers of bounds.
   *
   * @param types1 a list of types
   * @param types2 a list of types
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     elements
   */
  private static boolean allCorrespondingPositionsMatchPairwise(
      List<? extends AnnotatedTypeMirror> types1,
      List<? extends AnnotatedTypeMirror> types2,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (types1.size() != types2.size()) {
      return true;
    }
    Iterator<? extends AnnotatedTypeMirror> iter2 = types2.iterator();
    for (AnnotatedTypeMirror type1 : types1) {
      if (!allCorrespondingPositionsMatch(type1, iter2.next(), test, visitedWildcards, types)) {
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
