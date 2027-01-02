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
import java.util.function.Predicate;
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
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.TypeHierarchy;
import org.checkerframework.framework.type.visitor.SimpleAnnotatedTypeScanner;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.framework.util.typeinference8.util.Java8InferenceContext;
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
   *   <li>Exception: if both types are arrays and the {@code -AinvariantArrays} command-line option
   *       is given, then the type hierarchy requires the component types to be equal, so ignored
   *       annotations in the component types, including their primary annotations, are replaced as
   *       by {@link #replaceIgnoredForEquality}, after the component type of {@code sub} is viewed
   *       as the class of that of {@code sup}.
   *   <li>If both types are arrays, then the primary annotations of each component type are ignored
   *       only in the hierarchies in which the component type is an ignored position of the array.
   *   <li>Ignored annotations elsewhere in either type are replaced with the annotations at the
   *       corresponding position in the other type. Positions correspond after {@code sub}, or its
   *       component type if both types are arrays, is viewed as the class of {@code sup} or of its
   *       component type. If {@code sub} is a type variable and {@code sup} is a declared type,
   *       then the result holds the upper bound of {@code sub} rather than {@code sub} itself. No
   *       position nested in an intersection type corresponds to a position nested in a declared
   *       type; see {@code AbstractType#checkAnnotationSubtypeOfIntersectionSubtypeBounds}.
   * </ul>
   *
   * <p>If {@code sup} is an intersection type, then no class corresponds to all of its bounds, so
   * the positions of a declared type or a type variable {@code sub} do not correspond to those of
   * {@code sup}.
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
        && componentsNeedAlignment(
            upToDateSub.getJavaType(), upToDateSup.getJavaType(), atypeFactory, types)) {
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
      // The type hierarchy compares a covariant type argument of `supATM` by subtyping, so the
      // annotation of the corresponding position of `subATM` need only be below it.
      Set<AnnotatedTypeMirror> covariantSup =
          covariantPositions(
              supATM, atypeFactory.getTypeHierarchy(), arrayComponentsAreCovariant(atypeFactory));
      replaceIgnoredWithCorresponding(
          subATM,
          supATM,
          ignoredPositions(subAsSuper, subATM, qh),
          ignoredPositions(upToDateSup, supATM, qh),
          false,
          covariantSup,
          atypeFactory,
          types);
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
   * Returns, for each element of {@code bounds}, the annotated types of {@code sub} and of that
   * element with their ignored annotations replaced, for checking that {@code sub} is a subtype of
   * each element. {@code bounds} are bounds of an intersection type, each of whose erasure is a
   * supertype of {@code sub}. Returns null if {@code sub} is not a declared type with an origin
   * (see {@link ProperType#getOrigin}) or some element of {@code bounds} is not a declared type;
   * then the caller should call {@link #replaceIgnoredForSubtype} on each bound instead.
   *
   * <p>Calling {@link #replaceIgnoredForSubtype} on each bound would replace an ignored position of
   * {@code sub} separately for each bound, so it could get one annotation for one bound and a
   * conflicting one for another. For example, given {@code class Repeat<X> implements Left<X>,
   * Right<X>}, the type argument of {@code Repeat<T>} would get {@code @NonNull} for {@code
   * Left<@NonNull String>} and {@code @Nullable} for {@code Right<@Nullable String>}, so that
   * {@code Repeat<T>} would be found to be a subtype of {@code Left<@NonNull String> &
   * Right<@Nullable String>}, though no single annotation of its type argument makes it one.
   * Instead, this method gives each ignored position of {@code sub} one replacement that combines
   * the corresponding annotations of all the bounds (see {@link #combineCopies}), and the same
   * replacement is used for each bound. The positions of {@code sub} correspond to those of a bound
   * of a different class as described in {@link #allCorrespondingPositionsMatch}.
   *
   * <p>The primary annotations of {@code sub} are replaced separately for each bound, as by {@link
   * #replaceIgnoredForSubtype}, because they need only be below those of each bound; so the result
   * holds a separate copy of the annotated type of {@code sub} for each bound.
   *
   * <p>The annotation of a bound at a covariant type argument (see {@link
   * org.checkerframework.framework.qual.Covariant}) need only be above the replacement, as for the
   * upper bound of a wildcard. For example, if {@code Left} and {@code Right} are
   * {@code @Covariant(0)}, then for {@code Left<@NonNull String> & Right<@Nullable String>} the
   * type argument of {@code Repeat<T>} gets {@code @NonNull}, which satisfies both bounds. A type
   * argument nested in a covariant type argument is covariant too if its own class marks it so: for
   * example, given {@code class Repeat<X> implements Left<Wrap<X>>, Right<Wrap<X>>}, where {@code
   * Wrap} is also {@code @Covariant(0)}, the same holds for {@code Left<Wrap<@NonNull String>> &
   * Right<Wrap<@Nullable String>>}.
   *
   * <p>TODO: An ignored position of {@code sub} and an ignored position of a bound that correspond
   * are linked: the type hierarchy compares them for equality, so they need one annotation, but
   * each is a source of a copy into the other. If the ignored position of the bound holds an
   * annotation that conflicts with a concrete annotation of another bound, then the combined copy
   * can fail where a shared assignment would succeed. For example, for {@code Repeat<T>} and {@code
   * Left<U> & Right<@NonNull String>}, where {@code T} and {@code U} are ignored and {@code U}
   * holds {@code @Nullable String}, {@code T} gets {@code @Nullable} and the {@code Right} bound
   * fails, though {@code @NonNull} for both {@code T} and {@code U} satisfies both bounds. Fixing
   * this requires assigning linked ignored positions together, constrained only by the concrete
   * annotations that correspond to them.
   *
   * @param sub a potential subtype
   * @param bounds bounds of the potential supertype, an intersection type
   * @param atypeFactory the type factory
   * @param types the type utilities
   * @return for each element of {@code bounds}, in order, a pair of the annotated types of {@code
   *     sub} and of the element, with ignored annotations replaced; or null
   */
  static @Nullable List<ReplacedTypes> replaceIgnoredForSubtypeOfBounds(
      AbstractType sub, List<ProperType> bounds, AnnotatedTypeFactory atypeFactory, Types types) {
    AbstractType upToDateSub = upToDate(sub);
    if (upToDateSub.getOrigin() == null || upToDateSub.getTypeKind() != TypeKind.DECLARED) {
      return null;
    }
    List<AbstractType> upToDateBounds = new ArrayList<>(bounds.size());
    for (ProperType bound : bounds) {
      AbstractType upToDateBound = upToDate(bound);
      if (upToDateBound.getTypeKind() != TypeKind.DECLARED) {
        return null;
      }
      upToDateBounds.add(upToDateBound);
    }
    QualifierHierarchy qh = atypeFactory.getQualifierHierarchy();
    AnnotatedTypeMirror subATM = upToDateSub.getAnnotatedType().deepCopy();
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> subIgnored =
        ignoredPositions(upToDateSub, subATM, qh);
    List<AnnotatedTypeMirror> boundATMs = new ArrayList<>(upToDateBounds.size());
    Replacements replacements =
        new Replacements(false, CombinationKind.NONE, arrayComponentsAreCovariant(atypeFactory));
    TypeHierarchy typeHierarchy = atypeFactory.getTypeHierarchy();
    for (AbstractType bound : upToDateBounds) {
      AnnotatedDeclaredType boundATM = (AnnotatedDeclaredType) bound.getAnnotatedType().deepCopy();
      boundATMs.add(boundATM);
      replacements.collect(
          subATM,
          boundATM,
          subIgnored,
          ignoredPositions(bound, boundATM, qh),
          covariantTypeArguments(boundATM, typeHierarchy, replacements.covariantArrays),
          types);
    }
    replacements.apply(atypeFactory);
    // The primary annotations of `sub` need only be below those of each bound, rather than equal
    // to them, so if they are at an ignored position, they are replaced separately for each bound,
    // as by #replaceIgnoredForSubtype, rather than by the combination of those of all the bounds.
    AnnotationMirrorSet subRootIgnored = ignoredHierarchies(subIgnored, subATM);
    List<ReplacedTypes> result = new ArrayList<>(boundATMs.size());
    for (int i = 0; i < boundATMs.size(); i++) {
      AnnotatedTypeMirror subCopy = subATM.deepCopy();
      AnnotatedTypeMirror boundATM = boundATMs.get(i);
      for (AnnotationMirror top : subRootIgnored) {
        copyPrimaryAnnotationInHierarchy(boundATM, subCopy, top);
      }
      replaceIgnoredPrimaryForSubtype(
          subCopy,
          boundATM,
          ignoredPrimaryHierarchies(upToDateSub, qh),
          ignoredPrimaryHierarchies(upToDateBounds.get(i), qh),
          atypeFactory);
      result.add(new ReplacedTypes(subCopy, boundATM));
    }
    return result;
  }

  /**
   * Returns the positions of {@code sup} that the type hierarchy compares by subtyping rather than
   * for equality when it checks that a type is a subtype of {@code sup}, other than {@code sup}
   * itself, as a set compared by identity.
   *
   * <p>If {@code sup} is a declared type, these are its covariant type arguments (see {@link
   * #covariantTypeArguments}). If {@code sup} is an array type and array component types are
   * covariant (the {@code -AinvariantArrays} command-line option is not given), then the type
   * hierarchy compares the component types by subtyping, so these are the component types of {@code
   * sup}, nested to any depth, and the covariant type arguments of the innermost component type if
   * it is a declared type. For example, given {@code Pair<@NonNull String, @Nullable String>[]},
   * where {@code Pair} is {@code @Covariant({0, 1})}, they include both type arguments of {@code
   * Pair}.
   *
   * @param sup a potential supertype
   * @param typeHierarchy the type hierarchy
   * @param covariantArrays true if the type hierarchy compares array component types covariantly
   * @return the positions of {@code sup} that the type hierarchy compares by subtyping
   */
  private static Set<AnnotatedTypeMirror> covariantPositions(
      AnnotatedTypeMirror sup, TypeHierarchy typeHierarchy, boolean covariantArrays) {
    Set<AnnotatedTypeMirror> components = Collections.newSetFromMap(new IdentityHashMap<>());
    AnnotatedTypeMirror inner = sup;
    while (covariantArrays && inner instanceof AnnotatedArrayType array) {
      inner = array.getComponentType();
      components.add(inner);
    }
    if (!(inner instanceof AnnotatedDeclaredType declaredInner)) {
      return components;
    }
    Set<AnnotatedTypeMirror> result =
        covariantTypeArguments(declaredInner, typeHierarchy, covariantArrays);
    result.addAll(components);
    return result;
  }

  /**
   * Returns the type arguments of {@code type} that the type hierarchy compares covariantly (see
   * {@link org.checkerframework.framework.qual.Covariant}), including those nested in them (see
   * {@link #addCovariantTypeArguments}), as a set compared by identity.
   *
   * @param type a declared type
   * @param typeHierarchy the type hierarchy
   * @param covariantArrays true if the type hierarchy compares array component types covariantly
   * @return the covariant type arguments of {@code type}, and those nested in them
   */
  private static Set<AnnotatedTypeMirror> covariantTypeArguments(
      AnnotatedDeclaredType type, TypeHierarchy typeHierarchy, boolean covariantArrays) {
    Set<AnnotatedTypeMirror> result = Collections.newSetFromMap(new IdentityHashMap<>());
    Set<AnnotatedDeclaredType> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    addCovariantTypeArguments(type, typeHierarchy, covariantArrays, result, visited);
    return result;
  }

  /**
   * Adds to {@code result} the type arguments of {@code type} that the type hierarchy compares
   * covariantly (see {@link org.checkerframework.framework.qual.Covariant}), and recursively the
   * covariant type arguments of each of them that is a declared type. The type hierarchy compares a
   * covariant type argument by subtyping, which compares the covariant type arguments nested in it
   * by subtyping too; it compares the other type arguments nested in it for equality.
   *
   * <p>If array component types are covariant (the {@code -AinvariantArrays} command-line option is
   * not given), then the type hierarchy compares the component type of a covariant array type
   * argument by subtyping too. So this method also adds the component types of such an array,
   * nested to any depth, and recursively the covariant type arguments of the innermost component
   * type if it is a declared type.
   *
   * <p>The type hierarchy compares a type argument of {@code type} that is a wildcard with only an
   * upper bound by containment, which compares the corresponding type (or the upper bound of the
   * corresponding wildcard) with that bound by subtyping, and so compares the covariant type
   * arguments of the bound by subtyping too. So this method also adds such a bound; if array
   * component types are covariant and the bound is an array, its component types, nested to any
   * depth; and, recursively, the covariant type arguments of the bound or of that innermost
   * component type if it is a declared type. For example, given {@code Pair<@NonNull
   * String, @Nullable String>}, where {@code Pair} is {@code @Covariant({0, 1})}, this method adds
   * both type arguments of {@code Pair} for {@code List<? extends Pair<@NonNull String, @Nullable
   * String>>}. It does not descend into a lower bound, which the type hierarchy compares in the
   * other direction, or into a type argument that is neither covariant nor a wildcard, which it
   * compares for equality. The same holds for a covariant type argument that is a wildcard: this
   * method adds the wildcard, and descends into its upper bound if it has no lower bound.
   *
   * <p>The bound of a wildcard can lead back to a type that encloses it: for example, the raw type
   * {@code Recursive} of {@code class Recursive<E extends Recursive>} has a wildcard type argument
   * whose upper bound is {@code Recursive} itself. So this method does not descend into a declared
   * type that it has visited.
   *
   * @param type a declared type
   * @param typeHierarchy the type hierarchy
   * @param covariantArrays true if the type hierarchy compares array component types covariantly
   * @param result the set to add to, compared by identity
   * @param visited the declared types whose type arguments this method has added, compared by
   *     identity
   */
  private static void addCovariantTypeArguments(
      AnnotatedDeclaredType type,
      TypeHierarchy typeHierarchy,
      boolean covariantArrays,
      Set<AnnotatedTypeMirror> result,
      Set<AnnotatedDeclaredType> visited) {
    if (!visited.add(type)) {
      return;
    }
    List<Integer> indexes = typeHierarchy.getCovariantArgIndexes(type);
    List<? extends AnnotatedTypeMirror> args = type.getTypeArguments();
    // Test membership for each index of `args`, as DefaultTypeHierarchy#isContainedMany does, so
    // that an out-of-range index in a @Covariant annotation is ignored rather than dereferenced.
    for (int i = 0; i < args.size(); i++) {
      AnnotatedTypeMirror arg = args.get(i);
      boolean covariant = indexes.contains(i);
      if (covariant) {
        result.add(arg);
      }
      AnnotatedTypeMirror inner;
      if (arg instanceof AnnotatedWildcardType wildcard
          && wildcard.getSuperBound().getKind() == TypeKind.NULL) {
        inner = wildcard.getExtendsBound();
        result.add(inner);
        while (covariantArrays && inner instanceof AnnotatedArrayType array) {
          inner = array.getComponentType();
          result.add(inner);
        }
      } else if (covariant) {
        inner = arg;
        while (covariantArrays && inner instanceof AnnotatedArrayType array) {
          inner = array.getComponentType();
          result.add(inner);
        }
      } else {
        continue;
      }
      if (inner instanceof AnnotatedDeclaredType declaredInner) {
        addCovariantTypeArguments(declaredInner, typeHierarchy, covariantArrays, result, visited);
      }
    }
  }

  /**
   * Returns the annotated types of the arrays {@code sub} and {@code sup} with their ignored
   * annotations replaced, as {@link #replaceIgnoredForSubtype} does. Returns null if either
   * component type is not available, or if the component type of {@code sub} is a type variable
   * whose upper bound is an intersection type, unless array components are invariant.
   *
   * <p>The component types of arrays of different classes, such as {@code ArrayList<A>[]} and
   * {@code List<B>[]}, are of different classes too, so their positions do not line up. The type
   * hierarchy compares the component types, and it views the component type of {@code sub} as a
   * supertype of the class of that of {@code sup}. So this method replaces the ignored annotations
   * of the component types, by calling {@link #replaceIgnoredForSubtype} on them; that call finds
   * the supertype of the component type of {@code sub}. Likewise, the positions of a type-variable
   * component type of {@code sub} are those of its upper bound; see {@link
   * #componentsNeedAlignment}.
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
    // A component type that is a use of a variable with an explicit annotation in some but not all
    // hierarchies ignores its primary annotations in every hierarchy (see
    // ProperType#withPrimaryAnnotationsReplaced).  The ignored positions of the arrays record the
    // hierarchies precisely, so use them for the primary annotations of the component types
    // instead.
    AnnotatedArrayType subArray = (AnnotatedArrayType) sub.getAnnotatedType().deepCopy();
    AnnotatedArrayType supArray = (AnnotatedArrayType) sup.getAnnotatedType().deepCopy();
    AnnotationMirrorSet subComponentIgnored =
        ignoredHierarchies(ignoredPositions(sub, subArray, qh), subArray.getComponentType());
    AnnotationMirrorSet supComponentIgnored =
        ignoredHierarchies(ignoredPositions(sup, supArray, qh), supArray.getComponentType());
    boolean invariantArrays = sub.typeFactory.getTypeHierarchy().hasInvariantArrayComponents();
    ReplacedTypes components;
    if (invariantArrays) {
      // DefaultTypeHierarchy compares invariant components for equality.  Bottom or top would
      // not equal the other component's annotation, so copy that annotation instead.
      AbstractType subComponentAsSuper =
          asSuper(
              withoutIgnoreAnnotations(upToDate(subComponent)),
              upToDate(supComponent).getJavaType(),
              types);
      components =
          replaceIgnoredForEquality(
              subComponentAsSuper, withoutIgnoreAnnotations(supComponent), qh, types);
    } else {
      components =
          replaceIgnoredForSubtype(
              withoutIgnoreAnnotations(subComponent),
              withoutIgnoreAnnotations(supComponent),
              atypeFactory,
              types);
    }
    if (components.type1().getKind() == TypeKind.INTERSECTION) {
      // `components.type1()` is the upper bound of the component type of `sub`.  It cannot replace
      // that component type, because Java has no array of an intersection type.
      return null;
    }
    AnnotatedTypeMirror subComponentATM = components.type1().deepCopy();
    AnnotatedTypeMirror supComponentATM = components.type2().deepCopy();
    if (invariantArrays) {
      // The type hierarchy compares the primary annotations of the component types for equality.
      replaceIgnoredPrimaryForEquality(
          subComponentATM, supComponentATM, subComponentIgnored, supComponentIgnored);
    } else {
      replaceIgnoredPrimaryForSubtype(
          subComponentATM, supComponentATM, subComponentIgnored, supComponentIgnored, atypeFactory);
    }
    AnnotatedArrayType subATM =
        arrayWithComponent(sub.getAnnotatedType(), subComponentATM, atypeFactory, types);
    AnnotatedArrayType supATM =
        arrayWithComponent(sup.getAnnotatedType(), supComponentATM, atypeFactory, types);
    if (sub.ignoreAnnotations) {
      subATM.replaceAnnotations(qh.getBottomAnnotations());
    }
    if (sup.ignoreAnnotations) {
      supATM.replaceAnnotations(qh.getTopAnnotations());
    }
    return new ReplacedTypes(subATM, supATM);
  }

  /**
   * Returns true if the positions of the component types of the arrays {@code sub} and {@code sup}
   * do not line up, so that {@link #replaceIgnoredForSubtype} must compare the component types
   * themselves (see {@link #replaceIgnoredForSubtypeArrays}) rather than the arrays. That is the
   * case if the arrays are of different classes, such as {@code ArrayList<A>[]} and {@code
   * List<B>[]}.
   *
   * <p>Unless array components are invariant (the {@code -AinvariantArrays} command-line option),
   * it is also the case if the innermost component type of {@code sub} is a type variable and that
   * of {@code sup} is a declared type, even if their erasures are the same. For example, if {@code
   * H} extends {@code List<@NonNull String>}, then {@code H[]} and {@code List<T>[]} have the same
   * erasure, but the type hierarchy compares {@code H} with {@code List<T>} by the upper bound of
   * {@code H}, whose type argument corresponds to that of {@code List<T>}.
   *
   * @param sub the Java type of a potential subtype, which is an array type
   * @param sup the Java type of the potential supertype, which is an array type
   * @param atypeFactory the type factory
   * @param types the type utilities
   * @return true if {@link #replaceIgnoredForSubtype} must compare the component types of {@code
   *     sub} and {@code sup} themselves
   */
  private static boolean componentsNeedAlignment(
      TypeMirror sub, TypeMirror sup, AnnotatedTypeFactory atypeFactory, Types types) {
    if (!types.isSameType(types.erasure(sub), types.erasure(sup))) {
      return true;
    }
    if (atypeFactory.getTypeHierarchy().hasInvariantArrayComponents()) {
      return false;
    }
    TypeMirror subComponent = sub;
    TypeMirror supComponent = sup;
    while (subComponent.getKind() == TypeKind.ARRAY && supComponent.getKind() == TypeKind.ARRAY) {
      subComponent = ((ArrayType) subComponent).getComponentType();
      supComponent = ((ArrayType) supComponent).getComponentType();
    }
    return subComponent.getKind() == TypeKind.TYPEVAR
        && supComponent.getKind() == TypeKind.DECLARED;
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
          Collections.emptySet(),
          upToDate1.typeFactory,
          types);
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
   *   <li>Find the supertype whose class is that of {@code resultType} (see {@link #asSuper}) of
   *       each type, or of its upper bound if it is a type variable. If the positions of the two
   *       supertypes cannot correspond (see {@link #positionsCanCorrespond}), as for unrelated
   *       classes, then return the types' own annotated types. Supertypes of different classes, one
   *       a subclass of the other, can correspond, as for a greatest lower bound of {@code
   *       ArrayList<T>} and {@code List<@NonNull String>}; then positions correspond as described
   *       in {@link #allCorrespondingPositionsMatch}. If one supertype is an intersection type and
   *       the other is a declared type, then the positions of each bound of the intersection type
   *       that can correspond to the declared type do, and if both are intersection types, then the
   *       positions of each pair of bounds that can correspond do; see {@link #correspondingParts}.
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
    Replacements replacements =
        new Replacements(
            true,
            forGlb ? CombinationKind.GLB : CombinationKind.NONE,
            arrayComponentsAreCovariant(upToDate1.typeFactory));
    for (PartPair part : parts) {
      replacements.collect(part.part1(), part.part2(), ignored1, ignored2, types);
    }
    replacements.apply(upToDate1.typeFactory);
    // A type variable is returned itself, because the least upper bound or greatest lower bound
    // needs it rather than its upper bound.  TODO: Replace the ignored positions within the upper
    // bound of a type variable too.
    return new ReplacedTypes(
        isTypeVariable(upToDate1) ? upToDate1.getAnnotatedType() : atm1,
        isTypeVariable(upToDate2) ? upToDate2.getAnnotatedType() : atm2);
  }

  /**
   * Returns the annotated type of {@code type}, in which each ignored position that corresponds to
   * an ignored position of {@code other} has the greatest lower bound or least upper bound of the
   * annotations of the two positions, in each hierarchy in which the annotations of both are
   * ignored. Other annotations are unchanged. See {@link Replacements} for exceptions.
   *
   * <p>Positions correspond as in {@link #replaceIgnoredForLubOrGlb}, where the class of the result
   * is that of {@code type}: {@code other}, or its upper bound if it is a type variable, is viewed
   * as the class of {@code type} if possible, and otherwise its positions can still correspond, as
   * when {@code type} is an {@code ArrayList} and {@code other} is a {@code List}. No annotations
   * are combined if the positions cannot correspond, as for unrelated classes, or if {@code type}
   * is a type variable.
   *
   * @param type a type
   * @param other a type
   * @param forGlb true to use the greatest lower bound, false to use the least upper bound
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   * @return the annotated type of {@code type}, with the annotations that both types ignore
   *     combined
   */
  static AnnotatedTypeMirror combineBothIgnored(
      AbstractType type, AbstractType other, boolean forGlb, QualifierHierarchy qh, Types types) {
    AbstractType upToDate = upToDate(type);
    AbstractType upToDateOther = upToDate(other);
    if (upToDate.getOrigin() == null
        || upToDateOther.getOrigin() == null
        || isTypeVariable(upToDate)) {
      return upToDate.getAnnotatedType();
    }
    AbstractType otherAsSuper =
        asSuper(upperBoundIfTypeVariable(upToDateOther), upToDate.getJavaType(), types);
    AnnotatedTypeMirror atm = upToDate.getAnnotatedType().deepCopy();
    AnnotatedTypeMirror otherATM = otherAsSuper.getAnnotatedType().deepCopy();
    List<PartPair> parts = correspondingParts(atm, otherATM, types);
    if (parts.isEmpty()) {
      return upToDate.getAnnotatedType();
    }
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored = ignoredPositions(upToDate, atm, qh);
    Map<AnnotatedTypeMirror, AnnotationMirrorSet> otherIgnored =
        ignoredPositions(otherAsSuper, otherATM, qh);
    Replacements replacements =
        new Replacements(
            true,
            forGlb ? CombinationKind.GLB : CombinationKind.LUB,
            arrayComponentsAreCovariant(upToDate.typeFactory));
    for (PartPair part : parts) {
      replacements.collect(part.part1(), part.part2(), ignored, otherIgnored, types);
    }
    replacements.applyCombinationsOnly(upToDate.typeFactory);
    return atm;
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
    AbstractType typeAsSuper = asSuper(upToDate, resultType, types);
    // The least upper bound or greatest lower bound of a type variable is computed from its upper
    // bound, so compare the positions of that bound.
    AbstractType otherAsSuper =
        asSuper(upperBoundIfTypeVariable(upToDate(other)), resultType, types);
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
    PerHierarchyTest test =
        (position, otherPosition, direction, otherDirection, isCompared) ->
            ignoredHierarchies(otherIgnored, otherPosition)
                .containsAll(ignoredHierarchies(ignored, position, isCompared));
    for (PartPair part : parts) {
      if (!allCorrespondingPositionsMatch(part.part1(), part.part2(), test, types)) {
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
   *   <li>if both are intersection types, {@code atm1} and {@code atm2} themselves; their bounds
   *       correspond as described in {@link #allCorrespondingPositionsMatch}.
   *   <li>if one is an intersection type and the other is a declared type, each bound of the
   *       intersection type whose positions can correspond to those of the declared type (see
   *       {@link #positionsCanCorrespond}), paired with the declared type. For example, the
   *       greatest lower bound of {@code I & Holder<@NonNull String>} and {@code Impl<T>}, where
   *       {@code class Impl<T> implements I, Holder<T>}, is of class {@code Impl}, which neither
   *       type can be viewed as; but the type argument of {@code Impl<T>} corresponds to that of
   *       the bound {@code Holder<@NonNull String>}. This holds even if the erasure of the
   *       intersection type, which is that of its first bound, is the class of the declared type:
   *       the positions of the bounds are not compared if the intersection type itself is paired
   *       with the declared type, because the two are of different kinds.
   *   <li>otherwise, {@code atm1} and {@code atm2} themselves, if their positions can correspond;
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
    if (atm1 instanceof AnnotatedIntersectionType && atm2 instanceof AnnotatedIntersectionType) {
      return Collections.singletonList(new PartPair(atm1, atm2));
    }
    // An intersection type is handled before the test of the whole types:  positionsCanCorrespond
    // accepts an intersection type and a declared type that have the same erasure, but
    // allCorrespondingPositionsMatch compares no positions within two types of different kinds.
    if (atm1 instanceof AnnotatedIntersectionType intersection1
        && atm2.getKind() == TypeKind.DECLARED) {
      List<PartPair> result = new ArrayList<>();
      for (AnnotatedTypeMirror bound : intersection1.getBounds()) {
        if (positionsCanCorrespond(bound.getUnderlyingType(), type2, types)) {
          result.add(new PartPair(bound, atm2));
        }
      }
      return result;
    }
    if (atm2 instanceof AnnotatedIntersectionType intersection2
        && atm1.getKind() == TypeKind.DECLARED) {
      List<PartPair> result = new ArrayList<>();
      for (AnnotatedTypeMirror bound : intersection2.getBounds()) {
        if (positionsCanCorrespond(type1, bound.getUnderlyingType(), types)) {
          result.add(new PartPair(atm1, bound));
        }
      }
      return result;
    }
    if (positionsCanCorrespond(type1, type2, types)) {
      return Collections.singletonList(new PartPair(atm1, atm2));
    }
    return Collections.emptyList();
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
   * Returns true if, at each pair of corresponding positions of {@code atm1} and {@code atm2} and
   * in each qualifier hierarchy, either neither position has a primary annotation, or both do and
   * each is a subtype of the other.
   *
   * <p>Unlike a comparison by the type hierarchy, this compares the positions in enclosing types,
   * such as the type argument {@code A} of {@code Outer<A>.Inner<B>}.
   *
   * <p>A bound of an intersection type corresponds only to the bound of the other intersection type
   * that has the same erasure (see {@link SameErasureBoundsTest}): the two types have the same Java
   * type, so those two bounds are the same position. For example, in two copies of {@code
   * Child<@NonNull String> & Parent<@Nullable String>}, where {@code Child<X> extends Parent<X>},
   * the {@code Child} bound of one copy is not compared with the {@code Parent} bound of the other.
   *
   * @param atm1 a type
   * @param atm2 a type with the same Java type as {@code atm1}
   * @param qh the qualifier hierarchy
   * @param types the type utilities
   * @return true if the corresponding positions of {@code atm1} and {@code atm2} have the same
   *     primary annotations, according to {@code qh}
   */
  static boolean samePrimaryAnnotationsAtEveryPosition(
      AnnotatedTypeMirror atm1, AnnotatedTypeMirror atm2, QualifierHierarchy qh, Types types) {
    SameErasureBoundsTest samePrimaryAnnotations =
        (a1, a2, unwrapped1, unwrapped2) -> {
          AnnotationMirrorSet annos1 = a1.getPrimaryAnnotations();
          AnnotationMirrorSet annos2 = a2.getPrimaryAnnotations();
          // Compare one hierarchy at a time: the two positions can have primary annotations in
          // different hierarchies, such as two uses of a type variable.
          for (AnnotationMirror top : qh.getTopAnnotations()) {
            AnnotationMirror anno1 = qh.findAnnotationInHierarchy(annos1, top);
            AnnotationMirror anno2 = qh.findAnnotationInHierarchy(annos2, top);
            if (anno1 == null && anno2 == null) {
              continue;
            }
            if (anno1 == null
                || anno2 == null
                || !qh.isSubtypeQualifiersOnly(anno1, anno2)
                || !qh.isSubtypeQualifiersOnly(anno2, anno1)) {
              return false;
            }
          }
          return true;
        };
    return allCorrespondingPositionsMatch(atm1, atm2, samePrimaryAnnotations, types);
  }

  /**
   * A {@link PositionTest} for which, where both types are intersection types, a bound of one
   * corresponds only to the bound of the other with the same erasure, rather than to each bound of
   * the other whose positions can correspond to it (see {@link #allCorrespondingPositionsMatch}).
   * Use it to compare two types with the same Java type position by position.
   */
  @FunctionalInterface
  private interface SameErasureBoundsTest extends PositionTest {}

  /**
   * Returns the supertype of {@code type} whose class is that of {@code superType} (see {@link
   * AbstractType#asSuper}); for example, the supertype of {@code ArrayList<String>} whose class is
   * {@code List} is {@code List<String>}. If both are array types, the same is done for their
   * component types; for example, the supertype of {@code ArrayList<String>[]} whose class is
   * {@code List[]} is {@code List<String>[]}. Returns {@code type} itself if they are not both
   * declared types or both array types, if their erasures are the same, if {@code type} has no such
   * supertype that is a proper type, or if {@code type} is an array type that has an origin (see
   * {@link ProperType#getOrigin}) but the supertype does not, because then the supertype has lost
   * the record of the ignored positions of {@code type}.
   *
   * @param type a type
   * @param superType a type; need not be a supertype of {@code type}
   * @param types the type utilities
   * @return the supertype of {@code type} whose class is that of {@code superType}, or {@code type}
   */
  static AbstractType asSuper(AbstractType type, TypeMirror superType, Types types) {
    TypeKind kind = type.getTypeKind();
    if ((kind != TypeKind.DECLARED && kind != TypeKind.ARRAY)
        || superType.getKind() != kind
        || types.isSameType(types.erasure(type.getJavaType()), types.erasure(superType))) {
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

  /**
   * Returns true if the enclosing types within {@code sub} and {@code sup} permit {@code sub} to be
   * a subtype of {@code sup}. The type hierarchy does not compare enclosing types, so a caller that
   * needs {@code sub} to be a subtype of {@code sup} must call both this method and the type
   * hierarchy.
   *
   * <p>If {@code sub} and {@code sup} are declared types, then {@code sub} is first viewed as the
   * class of {@code sup}. Its enclosing type must be a subtype of that of {@code sup}, ignoring the
   * primary annotations of the enclosing types, and the enclosing types within each type argument
   * of {@code sup} must permit it to contain the corresponding type argument of {@code sub}:
   *
   * <ul>
   *   <li>{@code ? extends T} requires subtyping, so {@code ? extends Outer<? extends @Nullable
   *       Object>.Inner} can contain {@code Outer<@NonNull String>.Inner}.
   *   <li>{@code ? super T} requires subtyping in the opposite direction.
   *   <li>Any other type argument requires {@link
   *       Java8InferenceContext#enclosingTypesAndWildcardBoundsAreMutualSubtypes}.
   * </ul>
   *
   * <p>Array types are compared by their component types. This method does not examine the type
   * arguments of raw types, nor types of any other kind, such as type variables; it returns true
   * for them.
   *
   * @param sub a potential subtype
   * @param sup the potential supertype
   * @param context the context
   * @return true if the enclosing types within {@code sub} and {@code sup} permit {@code sub} to be
   *     a subtype of {@code sup}
   */
  static boolean enclosingTypesAreSubtypes(
      AnnotatedTypeMirror sub, AnnotatedTypeMirror sup, Java8InferenceContext context) {
    if (sub instanceof AnnotatedArrayType subArray && sup instanceof AnnotatedArrayType supArray) {
      return enclosingTypesAreSubtypes(
          subArray.getComponentType(), supArray.getComponentType(), context);
    }
    if (!(sub instanceof AnnotatedDeclaredType)
        || !(sup instanceof AnnotatedDeclaredType supDeclared)
        || !TypesUtils.isErasedSubtype(
            sub.getUnderlyingType(), sup.getUnderlyingType(), context.modelTypes)) {
      return true;
    }
    // View the subtype as the class of the supertype, so that their type arguments and enclosing
    // types correspond.
    AnnotatedDeclaredType subAsSuper =
        AnnotatedTypes.asSuper(context.typeFactory, sub, supDeclared);
    AnnotatedDeclaredType subEnclosing = subAsSuper.getEnclosingType();
    AnnotatedDeclaredType supEnclosing = supDeclared.getEnclosingType();
    if (subEnclosing != null && supEnclosing != null) {
      // Ignore the primary annotations of the enclosing types, but not the annotations within their
      // type arguments.
      AnnotatedDeclaredType subWithSupPrimaries = subEnclosing.shallowCopy();
      subWithSupPrimaries.replaceAnnotations(supEnclosing.getPrimaryAnnotations());
      if (!(context.typeFactory.getTypeHierarchy().isSubtype(subWithSupPrimaries, supEnclosing)
          && enclosingTypesAreSubtypes(subEnclosing, supEnclosing, context))) {
        return false;
      }
    }
    List<AnnotatedTypeMirror> subArgs = subAsSuper.getTypeArguments();
    List<AnnotatedTypeMirror> supArgs = supDeclared.getTypeArguments();
    if (subArgs.size() != supArgs.size()) {
      return true;
    }
    Iterator<AnnotatedTypeMirror> supArgsIter = supArgs.iterator();
    for (AnnotatedTypeMirror subArg : subArgs) {
      if (!enclosingTypesPermitContainment(subArg, supArgsIter.next(), context)) {
        return false;
      }
    }
    return true;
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
   * Returns true if the type hierarchy of {@code atypeFactory} compares array component types
   * covariantly, that is, if the {@code -AinvariantArrays} command-line option is not given.
   *
   * @param atypeFactory the type factory
   * @return true if array component types are covariant
   */
  private static boolean arrayComponentsAreCovariant(AnnotatedTypeFactory atypeFactory) {
    return !atypeFactory.getTypeHierarchy().hasInvariantArrayComponents();
  }

  /**
   * Returns true if no positions of types whose Java types are {@code type1} and {@code type2}
   * correspond (see {@link #allCorrespondingPositionsMatch}), because they are:
   *
   * <ul>
   *   <li>declared types of unrelated classes (see {@link #positionsCanCorrespond});
   *   <li>an array type and a declared type that is not a supertype of it, such as {@code String[]}
   *       and {@code List<String>} (but not {@code String[]} and {@code Object}); or
   *   <li>array types whose component types, after removing the dimensions that both have, are one
   *       of the above, or are different primitive types, or are a primitive type and a declared
   *       type or an array type, such as {@code int[]} and {@code long[]}, or {@code int[]} and
   *       {@code Integer[]}.
   * </ul>
   *
   * Types of other kinds, such as type variables, are never unrelated.
   *
   * @param type1 a Java type
   * @param type2 a Java type
   * @param types the type utilities
   * @return true if no positions of types whose Java types are {@code type1} and {@code type2}
   *     correspond
   */
  private static boolean areUnrelatedClasses(TypeMirror type1, TypeMirror type2, Types types) {
    boolean inArray = false;
    while (type1.getKind() == TypeKind.ARRAY && type2.getKind() == TypeKind.ARRAY) {
      type1 = ((ArrayType) type1).getComponentType();
      type2 = ((ArrayType) type2).getComponentType();
      inArray = true;
    }
    TypeKind kind1 = type1.getKind();
    TypeKind kind2 = type2.getKind();
    if (kind1 == TypeKind.DECLARED && kind2 == TypeKind.DECLARED) {
      return !positionsCanCorrespond(type1, type2, types);
    }
    if (!inArray && kind1 != TypeKind.ARRAY && kind2 != TypeKind.ARRAY) {
      // Neither is an array, so at least one is neither a declared type nor an array type.
      return false;
    }
    return isDeclaredArrayOrPrimitive(kind1)
        && isDeclaredArrayOrPrimitive(kind2)
        && !positionsCanCorrespond(type1, type2, types);
  }

  /**
   * Returns true if {@code kind} is the kind of a declared type, an array type, or a primitive
   * type.
   *
   * @param kind a type kind
   * @return true if {@code kind} is the kind of a declared type, an array type, or a primitive type
   */
  private static boolean isDeclaredArrayOrPrimitive(TypeKind kind) {
    return kind == TypeKind.DECLARED || kind == TypeKind.ARRAY || kind.isPrimitive();
  }

  /**
   * Returns true if the enclosing types within {@code subArg} and {@code supArg} permit {@code
   * supArg} to contain {@code subArg}; see {@link #enclosingTypesAreSubtypes}. Returns true if
   * either is a type argument of a raw type.
   *
   * @param subArg a type argument of a potential subtype
   * @param supArg the corresponding type argument of the potential supertype
   * @param context the context
   * @return true if the enclosing types within {@code subArg} and {@code supArg} permit {@code
   *     supArg} to contain {@code subArg}
   */
  private static boolean enclosingTypesPermitContainment(
      AnnotatedTypeMirror subArg, AnnotatedTypeMirror supArg, Java8InferenceContext context) {
    // The type argument of a raw type can be a wildcard that is reachable from its own bound (see
    // BoundsInitializer), so comparing its bound might not terminate.  Recording the visited
    // wildcards would not help, because enclosingTypesAreSubtypes copies types.  The type hierarchy
    // determines whether the type arguments of raw types are acceptable.
    if (AnnotatedTypes.isTypeArgOfRawType(subArg) || AnnotatedTypes.isTypeArgOfRawType(supArg)) {
      return true;
    }
    if (!(supArg instanceof AnnotatedWildcardType supWildcard)) {
      return context.enclosingTypesAndWildcardBoundsAreMutualSubtypes(subArg, supArg);
    }
    if (supWildcard.getSuperBound().getKind() == TypeKind.NULL) {
      AnnotatedTypeMirror subBound =
          subArg instanceof AnnotatedWildcardType subWildcard
              ? subWildcard.getExtendsBound()
              : subArg;
      return enclosingTypesAreSubtypes(subBound, supWildcard.getExtendsBound(), context);
    }
    // If subArg is a wildcard with no lower bound, then boundOf returns its upper bound.  But then
    // supArg does not contain subArg, which the type hierarchy reports.
    return enclosingTypesAreSubtypes(supWildcard.getSuperBound(), boundOf(subArg), context);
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
   * type with no type arguments whose enclosing type, if any, also satisfies this condition.
   *
   * <p>Returns false for every other kind of type. A check of an array compares the annotations of
   * its component type, even if the component type satisfies this condition, and a check of a
   * wildcard or a type variable compares the annotations of its bounds.
   *
   * @param type an annotated type
   * @return true if a subtype or equality check of {@code type} compares only its primary
   *     annotations
   */
  private static boolean onlyPrimaryAnnotationsAreCompared(AnnotatedTypeMirror type) {
    switch (type.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType declared = (AnnotatedDeclaredType) type;
        AnnotatedDeclaredType enclosing = declared.getEnclosingType();
        return declared.getTypeArguments().isEmpty()
            && (enclosing == null || onlyPrimaryAnnotationsAreCompared(enclosing));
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
   * Returns the top annotations of the hierarchies that satisfy {@code isCompared} and in which the
   * annotations at {@code position} are ignored, according to {@code ignored}.
   *
   * @param ignored ignored positions, as returned by {@link #ignoredPositions}
   * @param position a position
   * @param isCompared a predicate on the top annotation of a hierarchy
   * @return the top annotations of the hierarchies that satisfy {@code isCompared} and in which the
   *     annotations at {@code position} are ignored
   */
  private static AnnotationMirrorSet ignoredHierarchies(
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored,
      AnnotatedTypeMirror position,
      Predicate<AnnotationMirror> isCompared) {
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    for (AnnotationMirror top : ignoredHierarchies(ignored, position)) {
      if (isCompared.test(top)) {
        result.add(top);
      }
    }
    return result;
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
    if (source instanceof AnnotatedTypeVariable && target instanceof AnnotatedTypeVariable) {
      for (AnnotationMirror top : hierarchies) {
        copyPrimaryAnnotationInHierarchy(source, target, top);
      }
      return;
    }
    if (hierarchies.isEmpty()) {
      return;
    }
    // The effective annotations of `source` are the primary annotations of its erasure (see
    // AnnotatedTypeMirror#getAnnotations).  getAnnotationInHierarchy computes that erasure on each
    // call, and erasing an array type copies its component types, so compute it once.
    AnnotatedTypeMirror erasedSource = source.getErased();
    for (AnnotationMirror top : hierarchies) {
      AnnotationMirror anno = erasedSource.getPrimaryAnnotationInHierarchy(top);
      if (anno != null) {
        target.replaceAnnotation(anno);
      }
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
   * <p>TODO: If {@code keepBothIgnored} is false and the annotations at a position and at all the
   * positions it corresponds to are ignored, then the position gets a combination of their
   * annotations, but they keep their own. A comparison can then relate two of those positions to
   * each other and fail, although all their annotations are ignored. For example, the type
   * hierarchy compares {@code Repeat<T>} with {@code Pair<U, V>} by comparing the invariant type
   * arguments of {@code Pair<T, T>} and {@code Pair<U, V>}, which fails if the ignored annotations
   * of {@code U} and {@code V} differ. Likewise, a position can get copies both from a position
   * whose annotation is not ignored and from an ignored one, and {@link #combineCopies} combines
   * them as equals: in {@code Repeat<T>} and {@code Pair<@NonNull String, U>}, where the ignored
   * annotations of {@code T} and {@code U} are {@code @Nullable}, {@code T} gets {@code @Nullable},
   * the least upper bound, and the comparison of the invariant first type arguments fails, although
   * giving {@code @NonNull} to both {@code T} and {@code U} would satisfy it. Fixing this requires
   * choosing one annotation for all the linked ignored positions, constrained by the annotations
   * that are not ignored.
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
   * @param covariant2 positions of {@code atm2} that the type hierarchy compares by subtyping
   *     rather than for equality, because {@code atm1} is compared as a subtype of {@code atm2} and
   *     they are covariant type arguments (see {@link #covariantTypeArguments}); compared by
   *     identity. Empty unless {@code atm1} is compared as a subtype of {@code atm2}.
   * @param atypeFactory the type factory
   * @param types the type utilities
   */
  private static void replaceIgnoredWithCorresponding(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
      Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
      boolean keepBothIgnored,
      Set<AnnotatedTypeMirror> covariant2,
      AnnotatedTypeFactory atypeFactory,
      Types types) {
    Replacements replacements =
        new Replacements(
            keepBothIgnored, CombinationKind.NONE, arrayComponentsAreCovariant(atypeFactory));
    replacements.collect(atm1, atm2, ignored1, ignored2, covariant2, types);
    replacements.apply(atypeFactory);
  }

  /**
   * How {@link Replacements} combines the annotations at two corresponding positions, in a
   * hierarchy in which the annotations at both are ignored.
   */
  private enum CombinationKind {
    /** The annotations are not combined. */
    NONE,
    /** Each position gets the greatest lower bound of the annotations. */
    GLB,
    /**
     * Each position gets the least upper bound of the annotations, or their greatest lower bound if
     * either position is the lower bound of a wildcard.
     */
    LUB
  }

  /**
   * The replacements of the annotations at ignored positions of two types, collected from one or
   * more pairs of parts of the two types (see {@link #collect}) and then applied together (see
   * {@link #apply}). Nothing is replaced until all are collected, so the result does not depend on
   * the order in which positions are visited. Nor does it depend on the order in which positions
   * are replaced, because replacing the annotations of one position changes those of no other
   * position that gets a replacement. Replacing an annotation of a wildcard would also replace the
   * annotations of its bounds, but a wildcard is never an ignored position: an ignored position
   * holds the instantiation of an inference variable, and an instantiation is never a wildcard. (In
   * case one is, {@link #apply} replaces the annotations of wildcards before those of other
   * positions, so a bound that gets a replacement of its own ends with it.) Replacing an annotation
   * of a type variable also replaces the annotations of its bounds, but {@link
   * #allCorrespondingPositionsMatch} never visits the bounds of a type variable.
   *
   * <p>There are two kinds of replacement:
   *
   * <ul>
   *   <li>A <em>copy</em> into an ignored position, from a corresponding position of the other type
   *       whose annotations are not ignored in a hierarchy (or, if {@link #keepBothIgnored} is
   *       false, from any corresponding position); see {@link #replaceIgnoredWithCorresponding}.
   *   <li>A <em>combination</em>, if {@link #combinationKind} is not {@link CombinationKind#NONE}:
   *       in a hierarchy in which the annotations at both of two corresponding positions are
   *       ignored, each gets the greatest lower bound or least upper bound of their annotations. A
   *       combination applies to a position only in a hierarchy in which no copy does: an ignored
   *       annotation must not override an annotation that is not ignored. Nothing is combined at a
   *       pair of positions of which either is a type variable, because a type variable's
   *       annotations are not a single qualifier. Such a pair keeps its annotations, so the
   *       greatest lower bound takes the annotations there from one of its arguments (see {@link
   *       #replaceIgnoredForLubOrGlb}). For a least upper bound, if either position is the lower
   *       bound of a wildcard, then both get the greatest lower bound of their annotations. {@link
   *       org.checkerframework.framework.util.AtmLubVisitor} combines the lower bounds of wildcards
   *       that are type arguments in the same way.
   * </ul>
   */
  private static final class Replacements {

    /**
     * True if, in a hierarchy in which the annotations at both of two corresponding positions are
     * ignored, neither is copied into the other; see {@link #replaceIgnoredWithCorresponding}.
     */
    private final boolean keepBothIgnored;

    /**
     * How to combine annotations that are ignored at both of two corresponding positions. If it is
     * not {@link CombinationKind#NONE}, then {@link #keepBothIgnored} is true.
     */
    private final CombinationKind combinationKind;

    /**
     * True if the type hierarchy compares array component types covariantly, that is, if the {@code
     * -AinvariantArrays} command-line option is not given; see {@link
     * PositionTest#arrayComponentsAreCovariant}.
     */
    private final boolean covariantArrays;

    /** The copies into each position. */
    private final IdentityHashMap<AnnotatedTypeMirror, List<Copy>> copies = new IdentityHashMap<>();

    /** The combinations of each position. */
    private final IdentityHashMap<AnnotatedTypeMirror, List<Combination>> combinations =
        new IdentityHashMap<>();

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
     * @param combinationKind how to combine annotations that are ignored at both of two
     *     corresponding positions; a value other than {@link CombinationKind#NONE} requires {@code
     *     keepBothIgnored}
     * @param covariantArrays true if the type hierarchy compares array component types covariantly
     */
    Replacements(
        boolean keepBothIgnored, CombinationKind combinationKind, boolean covariantArrays) {
      this.keepBothIgnored = keepBothIgnored;
      this.combinationKind = combinationKind;
      this.covariantArrays = covariantArrays;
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
      collect(atm1, atm2, ignored1, ignored2, Collections.emptySet(), types);
    }

    /**
     * Collects the replacements at the corresponding positions of {@code atm1} and {@code atm2}
     * (see {@link #allCorrespondingPositionsMatch}), where {@code atm1} is compared as a subtype of
     * {@code atm2}, whose type arguments {@code covariant2} are covariant (see {@link
     * org.checkerframework.framework.qual.Covariant}). Replaces nothing.
     *
     * <p>The type hierarchy requires the annotation at a position of {@code atm1} that corresponds
     * to an element of {@code covariant2} only to be below the annotation of that element, rather
     * than equal to it, so a copy between them has that direction.
     *
     * <p>If an element of {@code covariant2} is a wildcard with a lower bound, then the type
     * hierarchy requires the corresponding type argument of {@code atm1} to be below the wildcard's
     * upper bound, and does not compare it with the lower bound. So the copy into a position that
     * corresponds to the lower bound is from the upper bound instead, and nothing is copied between
     * positions nested in the lower bound and the corresponding positions of {@code atm1}.
     *
     * @param atm1 part of the first type
     * @param atm2 part of the second type
     * @param ignored1 the ignored positions of the first type
     * @param ignored2 the ignored positions of the second type
     * @param covariant2 type arguments of {@code atm2} that are covariant, compared by identity
     * @param types the type utilities
     */
    void collect(
        AnnotatedTypeMirror atm1,
        AnnotatedTypeMirror atm2,
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored1,
        Map<AnnotatedTypeMirror, AnnotationMirrorSet> ignored2,
        Set<AnnotatedTypeMirror> covariant2,
        Types types) {
      // Maps the lower bound of each covariant wildcard to its upper bound.
      IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> covariantLowerToUpper =
          new IdentityHashMap<>();
      // The positions nested in those lower bounds.
      Set<AnnotatedTypeMirror> withinCovariantLower =
          Collections.newSetFromMap(new IdentityHashMap<>());
      for (AnnotatedTypeMirror covariant : covariant2) {
        if (covariant instanceof AnnotatedWildcardType wildcard) {
          AnnotatedTypeMirror lowerBound = wildcard.getSuperBound();
          if (lowerBound.getKind() != TypeKind.NULL) {
            covariantLowerToUpper.put(lowerBound, wildcard.getExtendsBound());
            new SimpleAnnotatedTypeScanner<Void, Set<AnnotatedTypeMirror>>(
                    (type, positions) -> {
                      positions.add(type);
                      return null;
                    })
                .visit(lowerBound, withinCovariantLower);
            withinCovariantLower.remove(lowerBound);
          }
        }
      }
      // The lower bounds of wildcards, which a least upper bound combines by greatest lower bound.
      Set<AnnotatedTypeMirror> lowerBounds = Collections.newSetFromMap(new IdentityHashMap<>());
      if (combinationKind == CombinationKind.LUB) {
        addWildcardLowerBounds(atm1, lowerBounds);
        addWildcardLowerBounds(atm2, lowerBounds);
      }
      PerHierarchyTest test =
          (position1, position2, into1, into2, isCompared) -> {
            if (withinCovariantLower.contains(position2)) {
              return true;
            }
            // Whether a position is ignored is decided by the position itself, which is a
            // wildcard's bound if the other position corresponds to that bound.  A copy from a
            // wildcard's bound has the wildcard's direction, which the directions express.
            AnnotationMirrorSet hierarchies1 = ignoredHierarchies(ignored1, position1, isCompared);
            AnnotationMirrorSet hierarchies2 = ignoredHierarchies(ignored2, position2, isCompared);
            if (hierarchies1.isEmpty() && hierarchies2.isEmpty()) {
              return true;
            }
            Direction direction1 = into1;
            Direction direction2 = into2;
            // The position whose annotations are copied into `position1`.
            AnnotatedTypeMirror source1 = position2;
            AnnotatedTypeMirror covariantUpper = covariantLowerToUpper.get(position2);
            if (covariantUpper != null) {
              source1 = covariantUpper;
              direction1 = Direction.BELOW;
            } else if (direction1 == Direction.EQUAL && covariant2.contains(position2)) {
              direction1 = Direction.BELOW;
              direction2 = Direction.ABOVE;
            }
            AnnotationMirrorSet hierarchiesInto1 = new AnnotationMirrorSet(hierarchies1);
            if (keepBothIgnored) {
              hierarchiesInto1.removeAll(hierarchies2);
            }
            AnnotationMirrorSet hierarchiesInto2 = new AnnotationMirrorSet(hierarchies2);
            hierarchiesInto2.removeAll(hierarchies1);
            if (!hierarchiesInto1.isEmpty()) {
              copies
                  .computeIfAbsent(position1, k -> new ArrayList<>())
                  .add(Copy.from(source1, direction1, hierarchiesInto1, snapshots));
            }
            if (!hierarchiesInto2.isEmpty()) {
              copies
                  .computeIfAbsent(position2, k -> new ArrayList<>())
                  .add(Copy.from(position1, direction2, hierarchiesInto2, snapshots));
            }
            if (combinationKind != CombinationKind.NONE) {
              AnnotationMirrorSet bothIgnored = new AnnotationMirrorSet(hierarchies1);
              bothIgnored.retainAll(hierarchies2);
              AnnotatedTypeMirror bound1 = boundOf(position1);
              AnnotatedTypeMirror bound2 = boundOf(position2);
              if (!bothIgnored.isEmpty()
                  && bound1.getKind() != TypeKind.TYPEVAR
                  && bound2.getKind() != TypeKind.TYPEVAR) {
                AnnotatedTypeMirror snapshot1 = snapshot(bound1);
                AnnotatedTypeMirror snapshot2 = snapshot(bound2);
                boolean useGlb =
                    combinationKind == CombinationKind.GLB
                        || lowerBounds.contains(position1)
                        || lowerBounds.contains(position2);
                combinations
                    .computeIfAbsent(position1, k -> new ArrayList<>())
                    .add(new Combination(snapshot1, snapshot2, bothIgnored, useGlb));
                combinations
                    .computeIfAbsent(position2, k -> new ArrayList<>())
                    .add(new Combination(snapshot2, snapshot1, bothIgnored, useGlb));
              }
            }
            return true;
          };
      allCorrespondingPositionsMatch(
          atm1, atm2, covariantArrays ? PositionTest.withCovariantArrays(test) : test, types);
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
     * @param atypeFactory the type factory
     */
    void apply(AnnotatedTypeFactory atypeFactory) {
      apply(atypeFactory, true);
    }

    /**
     * Applies the collected combinations, but not the collected copies. As in {@link
     * #apply(AnnotatedTypeFactory)}, a combination does not apply to a position in a hierarchy in
     * which there is a copy into that position.
     *
     * @param atypeFactory the type factory
     */
    void applyCombinationsOnly(AnnotatedTypeFactory atypeFactory) {
      apply(atypeFactory, false);
    }

    /**
     * Applies the collected combinations, and the collected copies if {@code applyCopies} is true.
     *
     * @param atypeFactory the type factory
     * @param applyCopies true to apply the copies; if false, a position keeps its annotation in a
     *     hierarchy in which there is a copy into it
     */
    private void apply(AnnotatedTypeFactory atypeFactory, boolean applyCopies) {
      QualifierHierarchy qh = atypeFactory.getQualifierHierarchy();
      Set<AnnotatedTypeMirror> targetSet = Collections.newSetFromMap(new IdentityHashMap<>());
      targetSet.addAll(copies.keySet());
      targetSet.addAll(combinations.keySet());
      // Replacing an annotation of a wildcard also replaces the annotations of its bounds (see
      // AnnotatedWildcardType#fixupBoundAnnotations).  So that the result does not depend on the
      // order of the targets, replace those of wildcards first:  then a bound that is itself a
      // target always ends with its own replacement.
      List<AnnotatedTypeMirror> targets = new ArrayList<>(targetSet.size());
      for (AnnotatedTypeMirror target : targetSet) {
        if (target.getKind() == TypeKind.WILDCARD) {
          targets.add(target);
        }
      }
      for (AnnotatedTypeMirror target : targetSet) {
        if (target.getKind() != TypeKind.WILDCARD) {
          targets.add(target);
        }
      }
      for (AnnotatedTypeMirror target : targets) {
        List<Copy> targetCopies = copies.getOrDefault(target, Collections.emptyList());
        List<Combination> targetCombinations =
            combinations.getOrDefault(target, Collections.emptyList());
        for (AnnotationMirror top : qh.getTopAnnotations()) {
          boolean hasCopy =
              applyCopies
                  ? combineCopies(target, targetCopies, top, qh)
                  : targetCopies.stream().anyMatch(copy -> copy.hierarchies().contains(top));
          if (!hasCopy) {
            applyCombinations(target, targetCombinations, top, atypeFactory);
          }
        }
      }
    }
  }

  /**
   * A combination of the annotations of an ignored position with those of a corresponding ignored
   * position of the other type; see {@link Replacements}.
   *
   * @param own a snapshot of the position, or of its bound (see {@link #boundOf}) if it is a
   *     wildcard
   * @param other a snapshot of the corresponding position of the other type, or of its bound
   * @param hierarchies the top annotations of the hierarchies in which the annotations at both
   *     positions are ignored
   * @param useGlb true to use the greatest lower bound, false to use the least upper bound
   */
  private record Combination(
      AnnotatedTypeMirror own,
      AnnotatedTypeMirror other,
      AnnotationMirrorSet hierarchies,
      boolean useGlb) {}

  /**
   * Gives {@code target} the greatest lower bound or least upper bound of its annotation and the
   * annotations of the other positions of {@code combinations}, in the hierarchy of {@code top}.
   * Uses the greatest lower bound if any of the combinations in that hierarchy does, so that the
   * result does not depend on the order of {@code combinations}. Does nothing if no combination is
   * in that hierarchy, or if the bound cannot be computed.
   *
   * <p>{@link QualifierHierarchy#greatestLowerBoundShallow} and {@link
   * QualifierHierarchy#leastUpperBoundShallow} keep only the qualifier on a Java type that is
   * relevant to the checker (see {@code GenericAnnotatedTypeFactory#isRelevant}) when the other
   * Java type is not relevant. So the bound accumulated so far is passed with the Java type of a
   * relevant position that contributed to it, if any; otherwise, if {@code target}'s Java type were
   * not relevant, each relevant position would replace the accumulated qualifier rather than
   * combine with it, and the result would depend on the order of {@code combinations}.
   *
   * @param target an ignored position; side-effected by this method
   * @param combinations the combinations of {@code target}
   * @param top the top annotation of the hierarchy
   * @param atypeFactory the type factory
   */
  private static void applyCombinations(
      AnnotatedTypeMirror target,
      List<Combination> combinations,
      AnnotationMirror top,
      AnnotatedTypeFactory atypeFactory) {
    QualifierHierarchy qh = atypeFactory.getQualifierHierarchy();
    boolean useGlb =
        combinations.stream().anyMatch(c -> c.useGlb() && c.hierarchies().contains(top));
    AnnotationMirror combined = null;
    // The Java type that `combined` is on, for the purpose of relevance.
    TypeMirror combinedType = null;
    for (Combination combination : combinations) {
      if (!combination.hierarchies().contains(top)) {
        continue;
      }
      if (combined == null || combinedType == null) {
        // `combination.own()` is the same snapshot for every combination of `target`.
        AnnotatedTypeMirror own = combination.own();
        combined = own.getAnnotationInHierarchy(top);
        combinedType = own.getUnderlyingType();
        if (combined == null) {
          return;
        }
      }
      AnnotationMirror other = combination.other().getAnnotationInHierarchy(top);
      if (other == null) {
        return;
      }
      TypeMirror otherType = combination.other().getUnderlyingType();
      combined =
          useGlb
              ? qh.greatestLowerBoundShallow(combined, combinedType, other, otherType)
              : qh.leastUpperBoundShallow(combined, combinedType, other, otherType);
      if (combined == null) {
        return;
      }
      if (!isRelevant(atypeFactory, combinedType) && isRelevant(atypeFactory, otherType)) {
        combinedType = otherType;
      }
    }
    if (combined != null) {
      target.replaceAnnotation(combined);
    }
  }

  /**
   * Returns true if {@code tm} is relevant to the checker (see {@link
   * GenericAnnotatedTypeFactory#isRelevant(TypeMirror)}). Every type is relevant to a type factory
   * that is not a {@link GenericAnnotatedTypeFactory}.
   *
   * @param atypeFactory the type factory
   * @param tm a Java type
   * @return true if {@code tm} is relevant to the checker
   */
  private static boolean isRelevant(AnnotatedTypeFactory atypeFactory, TypeMirror tm) {
    return !(atypeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> genericFactory)
        || genericFactory.isRelevant(tm);
  }

  /**
   * How the annotation copied into an ignored position must relate to the annotation of the source
   * of a {@link Copy}, or more generally how the annotation at one position must relate to that at
   * a corresponding position (see {@link PositionTest#test}).
   */
  private enum Direction {
    /** The annotation must be that of the source. */
    EQUAL,
    /**
     * The annotation must be above that of the source: for example, the source is a wildcard's
     * lower bound.
     */
    ABOVE,
    /**
     * The annotation must be below that of the source: for example, the source is a wildcard's
     * upper bound, or a covariant type argument of a supertype.
     */
    BELOW;

    /**
     * Returns the direction in which an annotation must relate to that of {@code wildcard}'s bound
     * (see {@link #boundOf}), for a position that corresponds to that bound, or {@code
     * defaultDirection} if {@code wildcard} is null.
     *
     * @param wildcard a wildcard, or null
     * @param defaultDirection the direction to return if {@code wildcard} is null
     * @return {@link #ABOVE} if {@code wildcard} has a lower bound, {@link #BELOW} if it has none,
     *     or {@code defaultDirection} if {@code wildcard} is null
     */
    static Direction toBoundOf(
        @Nullable AnnotatedWildcardType wildcard, Direction defaultDirection) {
      if (wildcard == null) {
        return defaultDirection;
      }
      return wildcard.getSuperBound().getKind() != TypeKind.NULL ? ABOVE : BELOW;
    }

    /**
     * Returns the converse of this direction: if an annotation {@code a} must relate to {@code b}
     * in this direction, then {@code b} must relate to {@code a} in the converse direction.
     *
     * @return the converse of this direction
     */
    Direction converse() {
      return switch (this) {
        case EQUAL -> EQUAL;
        case ABOVE -> BELOW;
        case BELOW -> ABOVE;
      };
    }
  }

  /**
   * A copy of annotations into an ignored position, from a corresponding position of the other
   * type.
   *
   * @param source a snapshot of the position whose annotations are copied, or of its bound (see
   *     {@link #boundOf}) if it is a wildcard; it is not modified when annotations are replaced
   * @param direction how the copied annotation relates to that of {@code source}
   * @param hierarchies the top annotations of the hierarchies in which to copy annotations
   */
  private record Copy(
      AnnotatedTypeMirror source, Direction direction, AnnotationMirrorSet hierarchies) {

    /**
     * Returns a copy of annotations from {@code from}, in the hierarchies of {@code hierarchies}.
     *
     * @param from the position whose annotations are copied; if it is a wildcard, the annotations
     *     of its bound are copied (see {@link #boundOf}), and the copy has the wildcard's direction
     * @param direction how the copied annotation must relate to that of {@code from}, if {@code
     *     from} is not a wildcard (see {@link PositionTest#test})
     * @param hierarchies the top annotations of the hierarchies in which to copy annotations
     * @param snapshots a map from each position that is copied from to its snapshot, which is
     *     shared by all copies from that position; side-effected by this method
     * @return a copy of annotations from {@code from}
     */
    static Copy from(
        AnnotatedTypeMirror from,
        Direction direction,
        AnnotationMirrorSet hierarchies,
        Map<AnnotatedTypeMirror, AnnotatedTypeMirror> snapshots) {
      Direction copyDirection =
          from instanceof AnnotatedWildcardType wildcard
              ? Direction.toBoundOf(wildcard, direction)
              : direction;
      AnnotatedTypeMirror source =
          snapshots.computeIfAbsent(boundOf(from), AnnotatedTypeMirror::deepCopy);
      return new Copy(source, copyDirection, hierarchies);
    }
  }

  /**
   * Gives {@code target} the annotations of the sources of {@code copies}, in the hierarchy of
   * {@code top}. The result does not depend on the order of {@code copies}.
   *
   * <p>{@code target} can get several copies from the same source, if both types use a type
   * parameter more than once. For example, given {@code class Wrap<X> implements Parent<Pair<?
   * super X, X>>} and {@code class Repeat<S> extends Pair<S, S>}, the type arguments of {@code
   * Wrap<T>} and {@code Parent<? super Repeat<@A String>>} correspond twice: {@code T} must be
   * below {@code @A} and must equal it. If the directions of the copies from a source differ, then
   * the annotation must equal that of the source: either some direction is {@link Direction#EQUAL},
   * or the annotation must be both above and below that of the source.
   *
   * <p>In a hierarchy in which every copy is from the same source, {@code target} gets its primary
   * annotation as by {@link #copyPrimaryAnnotationInHierarchy}. The same is true if one source is a
   * use of the same type variable as {@code target}, has no primary annotation, and satisfies every
   * other source (see {@link #unannotatedSourceSatisfyingAll}); for example, if the copies are from
   * {@code T} and {@code T}, or from {@code T} and {@code ? extends @Nullable T}, then {@code
   * target} becomes {@code T}, which is not the same type as {@code @Nullable T}, even if the upper
   * bound of {@code T} is {@code @Nullable}. Otherwise, the annotations that are copied are
   * combined so that {@code target} satisfies every source, if possible, according to its {@link
   * Direction}:
   *
   * <ul>
   *   <li>the bound of a wildcard with a lower bound requires the annotation to be above that of
   *       the bound;
   *   <li>the bound of any other wildcard, or a covariant type argument of a supertype (see {@link
   *       org.checkerframework.framework.qual.Covariant}), requires the annotation to be below that
   *       of the source;
   *   <li>any other source requires the annotation to be that of the source, except where the type
   *       hierarchy compares the two positions in one direction only (see {@link
   *       PositionTest#test}).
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
    // The direction of each source.  If the copies from one source have different directions, then
    // together they require equality.
    IdentityHashMap<AnnotatedTypeMirror, Direction> sources = new IdentityHashMap<>();
    for (Copy copy : copies) {
      if (copy.hierarchies().contains(top)) {
        sources.merge(copy.source(), copy.direction(), (d1, d2) -> d1 == d2 ? d1 : Direction.EQUAL);
      }
    }
    if (sources.isEmpty()) {
      return false;
    }
    if (sources.size() == 1) {
      copyPrimaryAnnotationInHierarchy(sources.keySet().iterator().next(), target, top);
      return true;
    }
    AnnotatedTypeMirror unannotated = unannotatedSourceSatisfyingAll(target, sources, top, qh);
    if (unannotated != null) {
      copyPrimaryAnnotationInHierarchy(unannotated, target, top);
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

  /**
   * Returns a source that is a use of the same type variable as {@code target}, that has no primary
   * annotation in the hierarchy of {@code top}, and that relates to every other source in that
   * source's direction; or null if there is none. All such sources are the same in the hierarchy of
   * {@code top}, so the result does not depend on the order of {@code sources}.
   *
   * @param target an ignored position
   * @param sources a map from each source of a copy into {@code target} to its direction
   * @param top the top annotation of the hierarchy in which to compare annotations
   * @param qh the qualifier hierarchy
   * @return a source without a primary annotation that satisfies every source, or null
   */
  private static @Nullable AnnotatedTypeMirror unannotatedSourceSatisfyingAll(
      AnnotatedTypeMirror target,
      Map<AnnotatedTypeMirror, Direction> sources,
      AnnotationMirror top,
      QualifierHierarchy qh) {
    if (!(target instanceof AnnotatedTypeVariable targetTV)) {
      return null;
    }
    AnnotatedTypeVariable result = null;
    for (AnnotatedTypeMirror source : sources.keySet()) {
      if (isUnannotatedUse(source, targetTV, top)) {
        result = (AnnotatedTypeVariable) source;
        break;
      }
    }
    if (result == null) {
      return null;
    }
    AnnotationMirror upper = result.getUpperBound().getAnnotationInHierarchy(top);
    AnnotationMirror lower = result.getLowerBound().getAnnotationInHierarchy(top);
    if (upper == null || lower == null) {
      return null;
    }
    for (Map.Entry<AnnotatedTypeMirror, Direction> entry : sources.entrySet()) {
      AnnotatedTypeMirror source = entry.getKey();
      if (isUnannotatedUse(source, targetTV, top)) {
        // `source` is the same as `result`, which satisfies every direction.
        continue;
      }
      AnnotationMirror anno = source.getAnnotationInHierarchy(top);
      if (anno == null) {
        continue;
      }
      Direction direction = entry.getValue();
      if ((direction != Direction.BELOW && !qh.isSubtypeQualifiersOnly(anno, lower))
          || (direction != Direction.ABOVE && !qh.isSubtypeQualifiersOnly(upper, anno))) {
        return null;
      }
    }
    return result;
  }

  /**
   * Returns true if {@code type} is a use of the same type variable as {@code typeVariable} and has
   * no primary annotation in the hierarchy of {@code top}.
   *
   * @param type a type
   * @param typeVariable a type variable
   * @param top the top annotation of a hierarchy
   * @return true if {@code type} is a use of the same type variable as {@code typeVariable} and has
   *     no primary annotation in the hierarchy of {@code top}
   */
  private static boolean isUnannotatedUse(
      AnnotatedTypeMirror type, AnnotatedTypeVariable typeVariable, AnnotationMirror top) {
    return type instanceof AnnotatedTypeVariable typeTV
        && typeTV
            .getUnderlyingType()
            .asElement()
            .equals(typeVariable.getUnderlyingType().asElement())
        && type.getPrimaryAnnotationInHierarchy(top) == null;
  }

  /** A test of a pair of corresponding positions; see {@link #allCorrespondingPositionsMatch}. */
  @FunctionalInterface
  private interface PositionTest {
    /**
     * Returns true if the test holds for {@code position1} and {@code position2}. The test can
     * side-effect them.
     *
     * <p>The type hierarchy can compare the annotations of two corresponding positions in one
     * direction only. For example, where one type has a wildcard and the other does not, the
     * wildcard's bound, rather than the wildcard, corresponds to the other type, and the bound
     * constrains an annotation only in one direction: the type argument {@code ? extends @NonNull
     * String} is satisfied by anything below {@code @NonNull}. So the test is also told how an
     * annotation at each position must relate to the annotation at the other position.
     *
     * @param position1 a position of the first type
     * @param position2 the corresponding position of the second type
     * @param into1 how an annotation at {@code position1} must relate to the annotation at {@code
     *     position2}
     * @param into2 how an annotation at {@code position2} must relate to the annotation at {@code
     *     position1}
     * @return true if the test holds for {@code position1} and {@code position2}
     */
    boolean test(
        AnnotatedTypeMirror position1,
        AnnotatedTypeMirror position2,
        Direction into1,
        Direction into2);

    /**
     * Returns true if the test holds for {@code position1} and {@code position2} in the hierarchies
     * that satisfy {@code isCompared}. The type hierarchy does not compare the annotations of the
     * two positions in the other hierarchies (see {@link #forAnnotatedUses}).
     *
     * <p>This implementation tests every hierarchy. A test that can be applied to types of
     * different classes should be a {@link PerHierarchyTest}, which does not.
     *
     * @param position1 a position of the first type
     * @param position2 the corresponding position of the second type
     * @param into1 how an annotation at {@code position1} must relate to the annotation at {@code
     *     position2}
     * @param into2 how an annotation at {@code position2} must relate to the annotation at {@code
     *     position1}
     * @param isCompared a predicate on the top annotation of a hierarchy
     * @return true if the test holds for {@code position1} and {@code position2}
     */
    default boolean test(
        AnnotatedTypeMirror position1,
        AnnotatedTypeMirror position2,
        Direction into1,
        Direction into2,
        Predicate<AnnotationMirror> isCompared) {
      return test(position1, position2, into1, into2);
    }

    /**
     * Returns true if the type hierarchy compares array component types covariantly, that is, if
     * the {@code -AinvariantArrays} command-line option is not given. Then the component types of
     * an array that is the bound of a wildcard are compared in the wildcard's direction (see {@link
     * IgnoredAnnotations#covariantComponentOccurrencesMatch}); otherwise, they are compared for
     * equality. A test that ignores the directions it is given need not override this method.
     *
     * @return true if array component types are covariant
     */
    default boolean arrayComponentsAreCovariant() {
      return false;
    }

    /**
     * Returns a test that is {@code test}, except that {@link #arrayComponentsAreCovariant} returns
     * true.
     *
     * @param test a test
     * @return {@code test}, with array component types covariant
     */
    static PositionTest withCovariantArrays(PositionTest test) {
      return new PerHierarchyTest() {
        @Override
        public boolean test(
            AnnotatedTypeMirror position1,
            AnnotatedTypeMirror position2,
            Direction into1,
            Direction into2,
            Predicate<AnnotationMirror> isCompared) {
          return test.test(position1, position2, into1, into2, isCompared);
        }

        @Override
        public boolean arrayComponentsAreCovariant() {
          return true;
        }
      };
    }

    /**
     * Returns a test that applies {@code test} only to the annotations that a subclass's
     * declaration of its supertype writes on uses of type parameters, or only to all other
     * annotations. Where the declaration annotates a use of a type parameter, such as
     * {@code @Nullable X} in {@code class Child<X> implements Parent<@Nullable X>}, the type
     * hierarchy uses that annotation in its hierarchy, and it uses the annotation of the subclass's
     * type argument in each other hierarchy.
     *
     * @param test a test
     * @param annotatedUses a map from each position of the superclass type at which the declaration
     *     annotates a use of a type parameter to that use, whose primary annotations are only those
     *     of the declaration; compared by identity
     * @param superIsFirst true if the superclass type is part of the first of the two types being
     *     compared
     * @param fromDeclaration if true, the result applies {@code test} only at the positions in
     *     {@code annotatedUses}, in the hierarchies in which the declaration annotates the use; if
     *     false, it applies {@code test} everywhere except there
     * @return a test that applies {@code test} to some positions and hierarchies
     */
    static PositionTest forAnnotatedUses(
        PositionTest test,
        Map<AnnotatedTypeMirror, AnnotatedTypeMirror> annotatedUses,
        boolean superIsFirst,
        boolean fromDeclaration) {
      return new PerHierarchyTest() {
        @Override
        public boolean test(
            AnnotatedTypeMirror position1,
            AnnotatedTypeMirror position2,
            Direction into1,
            Direction into2,
            Predicate<AnnotationMirror> isCompared) {
          AnnotatedTypeMirror use = annotatedUses.get(superIsFirst ? position1 : position2);
          if (use == null) {
            return fromDeclaration || test.test(position1, position2, into1, into2, isCompared);
          }
          Predicate<AnnotationMirror> isTested =
              top ->
                  isCompared.test(top)
                      && (use.getPrimaryAnnotationInHierarchy(top) != null) == fromDeclaration;
          return test.test(position1, position2, into1, into2, isTested);
        }

        @Override
        public boolean arrayComponentsAreCovariant() {
          return test.arrayComponentsAreCovariant();
        }
      };
    }
  }

  /** A {@link PositionTest} that can be restricted to some hierarchies. */
  @FunctionalInterface
  private interface PerHierarchyTest extends PositionTest {
    @Override
    default boolean test(
        AnnotatedTypeMirror position1,
        AnnotatedTypeMirror position2,
        Direction into1,
        Direction into2) {
      return test(position1, position2, into1, into2, top -> true);
    }

    @Override
    boolean test(
        AnnotatedTypeMirror position1,
        AnnotatedTypeMirror position2,
        Direction into1,
        Direction into2,
        Predicate<AnnotationMirror> isCompared);
  }

  /**
   * Adds to {@code result} the lower bound of each wildcard that {@code type} contains.
   *
   * @param type a type
   * @param result the identity set to which to add the lower bounds; side-effected by this method
   */
  private static void addWildcardLowerBounds(
      AnnotatedTypeMirror type, Set<AnnotatedTypeMirror> result) {
    new SimpleAnnotatedTypeScanner<Void, Set<AnnotatedTypeMirror>>(
            (t, lowerBounds) -> {
              if (t instanceof AnnotatedWildcardType wildcard) {
                lowerBounds.add(wildcard.getSuperBound());
              }
              return null;
            })
        .visit(type, result);
  }

  /**
   * Returns true if {@code test} holds for each pair of corresponding positions of {@code atm1} and
   * {@code atm2}, starting with {@code atm1} and {@code atm2} themselves. A position is tested
   * before the positions nested in it, and no position is tested after {@code test} returns false.
   * Positions correspond only where the two types have the same structure, with three exceptions:
   *
   * <ul>
   *   <li>Where one type has a wildcard and the other does not, the wildcard's bound (see {@link
   *       #boundOf}), rather than the wildcard itself, corresponds to the other type, so the
   *       positions nested in the bound correspond to those nested in the other type. For example,
   *       in {@code List<? extends Box<@A String>>} and {@code List<Box<@B String>>}, {@code Box<@A
   *       String>} corresponds to {@code Box<@B String>}, and {@code @A String} corresponds to
   *       {@code @B String}; the wildcard {@code ? extends Box<@A String>} corresponds to nothing.
   *       When the test is applied to the bound, it is also given the wildcard's direction (see
   *       {@link PositionTest#test}).
   *   <li>Where the two types are declared types of different classes, one a subclass of the other,
   *       a type argument of the subclass corresponds to each position of the superclass's type
   *       arguments at which the subclass's declaration of its supertype uses that type parameter
   *       (see {@link #alignedTypeArgumentsMatch}). For example, given {@code class Flip<A, B>
   *       implements Pair<B, A>}, in {@code Flip<@A String, @B String>} and {@code Pair<@C
   *       String, @D String>}, {@code @A String} corresponds to {@code @D String}; and given {@code
   *       class Wrap<A> implements Parent<List<A>>}, in {@code Wrap<@A String>} and {@code
   *       Parent<List<@B String>>}, {@code @A String} corresponds to {@code @B String}.
   *   <li>Where both types are intersection types, each bound of one corresponds to each bound of
   *       the other whose positions can correspond to it (see {@link #positionsCanCorrespond}),
   *       wherever the two appear in the lists of bounds; or, if the test is a {@link
   *       SameErasureBoundsTest}, only to each bound of the other with the same erasure. For
   *       example, in {@code Child<@A String> & I} and {@code I & J & Parent<@B String>}, where
   *       {@code Child<X> extends Parent<X>}, the two bounds {@code I} correspond, and {@code @A
   *       String} corresponds to {@code @B String}.
   * </ul>
   *
   * <p>No positions of two declared types of unrelated classes correspond, not even the two types
   * themselves (see {@link #positionsCanCorrespond}); the test is not applied to them. For example,
   * in {@code Box<Left>} and {@code Box<Right>}, where neither of {@code Left} and {@code Right} is
   * a subclass of the other, only the two {@code Box} types correspond. Likewise, no positions of
   * arrays of unrelated classes correspond: in {@code Box<Left[]>} and {@code Box<Right[]>}, only
   * the two {@code Box} types correspond. The same holds for arrays of different primitive types,
   * and for an array and a declared type that is not a supertype of it; see {@link
   * #areUnrelatedClasses}.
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
    return allCorrespondingPositionsMatch(
        atm1, atm2, Direction.EQUAL, test, visitedWildcards, types);
  }

  /**
   * Returns true if {@code test} holds for each pair of corresponding positions of {@code atm1} and
   * {@code atm2}; see {@link #allCorrespondingPositionsMatch(AnnotatedTypeMirror,
   * AnnotatedTypeMirror, PositionTest, Types)}. The type hierarchy compares the annotations of
   * {@code atm1} and {@code atm2} themselves in direction {@code into1}, which the test of that
   * pair is given unless one of them is a wildcard that is replaced by its bound.
   *
   * <p>If the type hierarchy compares two declared types of the same class by subtyping, such as a
   * type and the bound of a wildcard, then it compares each pair of corresponding wildcard type
   * arguments for containment. So the bounds of the two wildcards are compared in one direction,
   * which each lower bound reverses. For example, in {@code Box<List<? super List<? super @A
   * String>>>} and {@code Box<? extends List<? super List<? super @B String>>>}, the type hierarchy
   * requires only that {@code @A} be below {@code @B}. Other positions nested in {@code atm1} and
   * {@code atm2} are compared as usual.
   *
   * @param atm1 a type
   * @param atm2 a type
   * @param into1 how the annotation of {@code atm1} must relate to that of {@code atm2}; if both
   *     are wildcards, {@link Direction#BELOW} if {@code atm1} must be contained in {@code atm2},
   *     {@link Direction#ABOVE} if it must contain {@code atm2}, or {@link Direction#EQUAL} if they
   *     are compared for equality
   * @param test the test to apply to each pair of corresponding positions; it may side-effect them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been visited (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@code test} holds for each pair of corresponding positions
   */
  private static boolean allCorrespondingPositionsMatch(
      AnnotatedTypeMirror atm1,
      AnnotatedTypeMirror atm2,
      Direction into1,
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
      // The test is told the wildcard's direction, though, because the bound constrains the
      // annotation only in that direction.
      if (atm1 instanceof AnnotatedWildcardType wildcard) {
        unwrapped1 = wildcard;
        atm1 = boundOf(wildcard);
      } else if (atm2 instanceof AnnotatedWildcardType wildcard) {
        unwrapped2 = wildcard;
        atm2 = boundOf(wildcard);
      }
    }
    if (areUnrelatedClasses(atm1.getUnderlyingType(), atm2.getUnderlyingType(), types)) {
      // Unrelated classes, such as the type arguments of `Box<Left>` and `Box<Right>`, or arrays of
      // them, such as the type arguments of `Box<Left[]>` and `Box<Right[]>`, or of `Box<int[]>`
      // and
      // `Box<long[]>`.  The test is not applied to them, because a copy that it collected could not
      // be undone.
      return true;
    }
    // If a wildcard was replaced by its bound, then the annotation of the other position must
    // relate to that of the bound in the wildcard's direction, and the bound is treated as though
    // it had to equal the other position.  Otherwise, the two are compared in direction `into1`.
    Direction direction1;
    Direction direction2;
    if (unwrapped1 != null) {
      direction1 = Direction.EQUAL;
      direction2 = Direction.toBoundOf(unwrapped1, Direction.EQUAL);
    } else if (unwrapped2 != null) {
      direction1 = Direction.toBoundOf(unwrapped2, Direction.EQUAL);
      direction2 = Direction.EQUAL;
    } else {
      direction1 = into1;
      direction2 = into1.converse();
    }
    if (!test.test(atm1, atm2, direction1, direction2)) {
      return false;
    }
    if (atm1.getKind() != atm2.getKind()) {
      return true;
    }
    // The direction in which the type hierarchy compares `atm1` with `atm2`, such as that of a
    // wildcard whose bound is one of them.
    Direction comparison = unwrapped1 != null ? direction2.converse() : direction1;
    switch (atm1.getKind()) {
      case DECLARED -> {
        AnnotatedDeclaredType dt1 = (AnnotatedDeclaredType) atm1;
        AnnotatedDeclaredType dt2 = (AnnotatedDeclaredType) atm2;
        if (!types.isSameType(
            types.erasure(dt1.getUnderlyingType()), types.erasure(dt2.getUnderlyingType()))) {
          return alignedTypeArgumentsMatch(dt1, dt2, test, visitedWildcards, types);
        }
        if (!allCorrespondingPositionsMatchPairwise(
            dt1.getTypeArguments(),
            dt2.getTypeArguments(),
            comparison,
            test,
            visitedWildcards,
            types)) {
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
        // If array components are covariant, then the type hierarchy compares the component types
        // in the direction in which it compares the arrays.  Otherwise, it compares them for
        // equality.
        Direction componentInto1 =
            test.arrayComponentsAreCovariant() ? comparison : Direction.EQUAL;
        return allCorrespondingPositionsMatch(
            ((AnnotatedArrayType) atm1).getComponentType(),
            ((AnnotatedArrayType) atm2).getComponentType(),
            componentInto1,
            test,
            visitedWildcards,
            types);
      }
      case WILDCARD -> {
        AnnotatedWildcardType wt1 = (AnnotatedWildcardType) atm1;
        AnnotatedWildcardType wt2 = (AnnotatedWildcardType) atm2;
        // A wildcard `? extends A` is contained in `? extends B` if `A` is below `B`, and
        // `? super A` is contained in `? super B` if `A` is above `B`.
        return allCorrespondingPositionsMatch(
                wt1.getExtendsBound(),
                wt2.getExtendsBound(),
                comparison,
                test,
                visitedWildcards,
                types)
            && allCorrespondingPositionsMatch(
                wt1.getSuperBound(),
                wt2.getSuperBound(),
                comparison.converse(),
                test,
                visitedWildcards,
                types);
      }
      case INTERSECTION -> {
        for (AnnotatedTypeMirror bound1 : ((AnnotatedIntersectionType) atm1).getBounds()) {
          for (AnnotatedTypeMirror bound2 : ((AnnotatedIntersectionType) atm2).getBounds()) {
            boolean boundsCorrespond =
                test instanceof SameErasureBoundsTest
                    ? types.isSameType(
                        types.erasure(bound1.getUnderlyingType()),
                        types.erasure(bound2.getUnderlyingType()))
                    : positionsCanCorrespond(
                        bound1.getUnderlyingType(), bound2.getUnderlyingType(), types);
            if (boundsCorrespond
                && !allCorrespondingPositionsMatch(bound1, bound2, test, visitedWildcards, types)) {
              return false;
            }
          }
        }
        return true;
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
   * declaration uses that enclosing class's type parameter (see {@link SubclassArguments}). The
   * positions of the enclosing type of the superclass type correspond in the same way to those of
   * the enclosing type in the declaration: for example, given {@code class Outer<X> { class Parent
   * {} class Child extends Parent {} }}, in {@code Outer<@A String>.Child} and {@code Outer<@B
   * String>.Parent}, {@code @A String} corresponds to {@code @B String}, because the declaration
   * gives {@code Outer<X>.Parent} as the supertype of {@code Child}. A part of that declaration
   * that uses no type parameter, such as {@code @NonNull String} in {@code class Fixed implements
   * Parent<@NonNull String>}, has annotations of its own, which correspond to the same position of
   * the superclass type's type arguments; see {@link #fixedPartsMatch}. So does an annotation that
   * the declaration writes on a use of a type parameter, such as {@code @Nullable X} in {@code
   * class Child<X> implements Parent<@Nullable X>}: in the hierarchy of that annotation, it, rather
   * than the annotation of the type argument, corresponds to the position of the superclass type.
   * Otherwise, no type arguments correspond.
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
    if (isRaw(dt1) || isRaw(dt2)) {
      // A raw type supplies no type arguments, so no type arguments correspond.
      return true;
    }
    TypeElement element1 = (TypeElement) dt1.getUnderlyingType().asElement();
    TypeElement element2 = (TypeElement) dt2.getUnderlyingType().asElement();
    DeclaredType supertype = supertypeOfClass((DeclaredType) element1.asType(), element2, types);
    boolean firstIsSubclass = supertype != null;
    if (supertype == null) {
      supertype = supertypeOfClass((DeclaredType) element2.asType(), element1, types);
      if (supertype == null) {
        return true;
      }
    }
    AnnotatedDeclaredType subDT = firstIsSubclass ? dt1 : dt2;
    AnnotatedDeclaredType superDT = firstIsSubclass ? dt2 : dt1;
    SubclassArguments sub = SubclassArguments.of(subDT, firstIsSubclass);
    // The parts of `supertype` that use no type parameter have annotations of their own, and so do
    // the annotated uses of type parameters.  `projected` holds them.
    AnnotatedDeclaredType projected =
        annotatedSupertypeOfClass(
            withoutArgumentAnnotations(subDT), firstIsSubclass ? element2 : element1, types);
    IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> annotatedUses =
        new IdentityHashMap<>();
    if (projected != null
        && !fixedArgumentsMatch(
            supertype,
            projected,
            superDT,
            Direction.EQUAL,
            sub,
            annotatedUses,
            test,
            visitedWildcards,
            types)) {
      return false;
    }
    PositionTest argumentTest =
        annotatedUses.isEmpty()
            ? test
            : PositionTest.forAnnotatedUses(test, annotatedUses, !firstIsSubclass, false);
    // This matches the type arguments of `supertype` (unless the declaration of the supertype is
    // raw) and then its enclosing type with those of the superclass type.
    return occurrencesMatch(supertype, superDT, sub, argumentTest, visitedWildcards, types);
  }

  /**
   * Returns a copy of {@code type} in which its type arguments, and those of its enclosing types,
   * have no primary annotations. In a supertype of the result, a position at which the declaration
   * of the supertype uses a type parameter has a primary annotation only in the hierarchies in
   * which the declaration annotates that use.
   *
   * @param type a declared type that is not raw
   * @return a copy of {@code type} whose type arguments have no primary annotations
   */
  private static AnnotatedDeclaredType withoutArgumentAnnotations(AnnotatedDeclaredType type) {
    AnnotatedDeclaredType result = type.deepCopy();
    for (AnnotatedTypeMirror arg : SubclassArguments.of(result, true).args()) {
      arg.clearPrimaryAnnotations();
    }
    return result;
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each part of the type
   * arguments of {@code pattern}, and of those of its enclosing type, that uses no type parameter
   * of {@code sub}, and the corresponding position of {@code part}; see {@link #fixedPartsMatch}.
   * The primary annotations of {@code pattern} itself are not tested.
   *
   * <p>A type argument of {@code pattern} that is not a wildcard must be contained in the
   * corresponding type argument of {@code part}: it must equal it, or, if that is a wildcard,
   * relate to its bound in the wildcard's direction. A wildcard type argument of {@code pattern}
   * that uses a type parameter of {@code sub} is matched by {@link #fixedWildcardMatches}, in
   * direction {@code containment}.
   *
   * @param pattern part of the subclass's declaration of its supertype, a declared type
   * @param projected the annotated type that {@code pattern} describes; its positions are not
   *     positions of either type being compared, so annotations copied into them are discarded
   * @param part the corresponding part of the supertype being compared
   * @param containment how the type hierarchy compares {@code projected} with {@code part}: {@link
   *     Direction#BELOW} if {@code projected} must be below {@code part}, so that each wildcard
   *     type argument of {@code projected} must be contained in that of {@code part}; {@link
   *     Direction#ABOVE} if it must be above {@code part}, so that each must contain that of {@code
   *     part}; or {@link Direction#EQUAL} if they are compared for equality
   * @param sub the type arguments of the subclass
   * @param annotatedUses a map from positions of the supertype being compared to the annotated uses
   *     of type parameters that correspond to them (see {@link PositionTest#forAnnotatedUses});
   *     side-effected by this method
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean fixedArgumentsMatch(
      DeclaredType pattern,
      AnnotatedDeclaredType projected,
      AnnotatedDeclaredType part,
      Direction containment,
      SubclassArguments sub,
      Map<AnnotatedTypeMirror, AnnotatedTypeMirror> annotatedUses,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    TypeMirror erasure = types.erasure(pattern);
    if (isRaw(projected)
        || isRaw(part)
        || !types.isSameType(erasure, types.erasure(projected.getUnderlyingType()))
        || !types.isSameType(erasure, types.erasure(part.getUnderlyingType()))) {
      return true;
    }
    List<? extends TypeMirror> patternArgs = pattern.getTypeArguments();
    List<? extends AnnotatedTypeMirror> projectedArgs = projected.getTypeArguments();
    List<? extends AnnotatedTypeMirror> partArgs = part.getTypeArguments();
    if (patternArgs.size() == projectedArgs.size() && patternArgs.size() == partArgs.size()) {
      for (int i = 0; i < patternArgs.size(); i++) {
        TypeMirror patternArg = patternArgs.get(i);
        AnnotatedTypeMirror projectedArg = projectedArgs.get(i);
        AnnotatedTypeMirror partArg = partArgs.get(i);
        boolean argsMatch;
        if (patternArg.getKind() == TypeKind.WILDCARD
            && usesTypeParameter(patternArg, sub, types)) {
          argsMatch =
              fixedWildcardMatches(
                  (WildcardType) patternArg,
                  projectedArg,
                  partArg,
                  containment,
                  sub,
                  annotatedUses,
                  test,
                  visitedWildcards,
                  types);
        } else {
          Direction intoArg =
              partArg instanceof AnnotatedWildcardType wildcard
                  ? Direction.toBoundOf(wildcard, Direction.EQUAL)
                  : Direction.EQUAL;
          argsMatch =
              fixedPartsMatch(
                  patternArg,
                  projectedArg,
                  partArg,
                  intoArg,
                  sub,
                  annotatedUses,
                  test,
                  visitedWildcards,
                  types);
        }
        if (!argsMatch) {
          return false;
        }
      }
    }
    TypeMirror patternEnclosing = pattern.getEnclosingType();
    AnnotatedDeclaredType projectedEnclosing = projected.getEnclosingType();
    AnnotatedDeclaredType partEnclosing = part.getEnclosingType();
    return patternEnclosing.getKind() != TypeKind.DECLARED
        || projectedEnclosing == null
        || partEnclosing == null
        || fixedArgumentsMatch(
            (DeclaredType) patternEnclosing,
            projectedEnclosing,
            partEnclosing,
            containment,
            sub,
            annotatedUses,
            test,
            visitedWildcards,
            types);
  }

  /**
   * Returns true if {@link #fixedPartsMatch} holds for the bound of {@code pattern}, a wildcard in
   * the subclass's declaration of its supertype whose bound uses a type parameter of {@code sub},
   * and {@code part}, the corresponding part of the supertype being compared. The bound is matched
   * in the direction in which the type hierarchy compares it:
   *
   * <ul>
   *   <li>If {@code part} is not a wildcard, then the type hierarchy checks that {@code pattern}
   *       contains {@code part}, so that the bound of {@code pattern} is above {@code part} if it
   *       is an upper bound and below it if it is a lower bound.
   *   <li>If {@code part} is a wildcard of the same kind, then the bound of {@code pattern} is
   *       matched against that of {@code part} in direction {@code containment}, reversed for lower
   *       bounds: a wildcard {@code ? extends A} is contained in {@code ? extends B} if {@code A}
   *       is below {@code B}, and {@code ? super A} is contained in {@code ? super B} if {@code A}
   *       is above {@code B}.
   *   <li>Otherwise, no positions correspond.
   * </ul>
   *
   * For example, given {@code class Child<X> extends Parent<List<? extends Pair<X, @NonNull
   * String>>>}, in {@code Child<Integer>} and {@code Parent<? extends List<? extends Pair<Integer,
   * T>>>}, {@code @NonNull String} corresponds to {@code T}.
   *
   * @param pattern a wildcard in the subclass's declaration of its supertype that uses a type
   *     parameter of {@code sub}
   * @param projected the annotated type that {@code pattern} describes; its positions are not
   *     positions of either type being compared, so annotations copied into them are discarded
   * @param part the corresponding part of the supertype being compared
   * @param containment how the type hierarchy compares the declared type of which {@code pattern}
   *     is a type argument with the corresponding part of the supertype; see {@link
   *     #fixedArgumentsMatch}
   * @param sub the type arguments of the subclass
   * @param annotatedUses a map from positions of the supertype being compared to the annotated uses
   *     of type parameters that correspond to them (see {@link PositionTest#forAnnotatedUses});
   *     side-effected by this method
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean fixedWildcardMatches(
      WildcardType pattern,
      AnnotatedTypeMirror projected,
      AnnotatedTypeMirror part,
      Direction containment,
      SubclassArguments sub,
      Map<AnnotatedTypeMirror, AnnotatedTypeMirror> annotatedUses,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (!(projected instanceof AnnotatedWildcardType projectedWT)) {
      return true;
    }
    TypeMirror patternSuper = pattern.getSuperBound();
    TypeMirror patternBound = patternSuper != null ? patternSuper : pattern.getExtendsBound();
    if (patternBound == null) {
      return true;
    }
    AnnotatedTypeMirror projectedBound =
        patternSuper != null ? projectedWT.getSuperBound() : projectedWT.getExtendsBound();
    if (!(part instanceof AnnotatedWildcardType partWT)) {
      Direction intoPart = patternSuper != null ? Direction.BELOW : Direction.ABOVE;
      return fixedPartsMatch(
          patternBound,
          projectedBound,
          part,
          intoPart,
          sub,
          annotatedUses,
          test,
          visitedWildcards,
          types);
    }
    if ((patternSuper != null) != (partWT.getSuperBound().getKind() != TypeKind.NULL)) {
      // One wildcard has a lower bound and the other does not.
      return true;
    }
    Direction boundDirection = patternSuper != null ? containment.converse() : containment;
    return fixedPartsMatch(
        patternBound,
        projectedBound,
        boundOf(partWT),
        boundDirection,
        sub,
        annotatedUses,
        test,
        visitedWildcards,
        types);
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each part of {@code pattern}
   * that uses no type parameter of {@code sub} and the corresponding position of {@code part}.
   * {@code pattern} is part of the subclass's declaration of its supertype, and {@code part} is the
   * same part of the supertype being compared. Such a part of {@code pattern} has the annotations
   * of the subclass's declaration, which are those of the same part of {@code projected}, and the
   * type hierarchy compares them with {@code part}. For example, given {@code class Fixed
   * implements Parent<@NonNull String>}, in {@code Fixed} and {@code Parent<@B String>}, {@code
   * Parent}'s {@code @NonNull String} corresponds to {@code @B String}.
   *
   * <p>Where {@code pattern} is a use of a type parameter of {@code sub} that the declaration
   * annotates, such as {@code @Nullable X}, this method matches its primary annotations, only in
   * the hierarchies in which the declaration annotates it, and adds it to {@code annotatedUses}.
   * Otherwise, uses of type parameters are matched by {@link #occurrencesMatch}.
   *
   * <p>Where {@code pattern} is a declared type or an array type that uses a type parameter of
   * {@code sub} in some parts and not in others, such as {@code Map<X, @NonNull String>}, its
   * primary annotations are its own, and its type arguments or component type are matched in the
   * same way. The type hierarchy compares that declared type or array type with {@code part}, or
   * with the bound of {@code part} if it is a wildcard, in direction {@code intoPart}; so its
   * primary annotations are matched in that direction, and so is the component type of an array if
   * array component types are covariant. The type arguments of a declared type are matched as by
   * {@link #fixedArgumentsMatch}. If the type hierarchy compares a declared type with one of a
   * superclass of its class, such as the bound of a wildcard, then it views the declared type as
   * that superclass, so {@code pattern} and {@code projected} are viewed the same way. No positions
   * of types of unrelated classes correspond (see {@link #areUnrelatedClasses}).
   *
   * <p>TODO: If the type hierarchy compares a declared type with one of a subclass of its class, as
   * for the lower bound of a wildcard, then it views the type of the subclass as the class of
   * {@code pattern}. The fixed parts of the type arguments are then not matched, because the
   * positions of that view are not positions of {@code part}.
   *
   * @param pattern part of the subclass's declaration of its supertype
   * @param projected the annotated type that {@code pattern} describes; its positions are not
   *     positions of either type being compared, so annotations copied into them are discarded
   * @param part the corresponding part of the supertype being compared
   * @param intoPart how the type hierarchy requires {@code projected} to relate to {@code part}, or
   *     to its bound if {@code part} is a wildcard; this is the wildcard's direction (see {@link
   *     Direction#toBoundOf}) if {@code part} is a wildcard
   * @param sub the type arguments of the subclass
   * @param annotatedUses a map from positions of the supertype being compared to the annotated uses
   *     of type parameters that correspond to them (see {@link PositionTest#forAnnotatedUses});
   *     side-effected by this method
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean fixedPartsMatch(
      TypeMirror pattern,
      AnnotatedTypeMirror projected,
      AnnotatedTypeMirror part,
      Direction intoPart,
      SubclassArguments sub,
      Map<AnnotatedTypeMirror, AnnotatedTypeMirror> annotatedUses,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (!usesTypeParameter(pattern, sub, types)) {
      // If `part` is a wildcard, then allCorrespondingPositionsMatch replaces it by its bound and
      // gives the test the wildcard's direction.
      Direction into = part.getKind() == TypeKind.WILDCARD ? Direction.EQUAL : intoPart;
      return sub.isFirst()
          ? allCorrespondingPositionsMatch(projected, part, into, test, visitedWildcards, types)
          : allCorrespondingPositionsMatch(
              part, projected, into.converse(), test, visitedWildcards, types);
    }
    if (pattern.getKind() == TypeKind.TYPEVAR) {
      if (projected.getPrimaryAnnotations().isEmpty()) {
        // The declaration does not annotate this use of a type parameter.
        return true;
      }
      annotatedUses.put(part, projected);
      if (part instanceof AnnotatedWildcardType partWT) {
        // The test is applied to the bounds of a wildcard, not only to the wildcard itself.
        annotatedUses.put(partWT.getExtendsBound(), projected);
        annotatedUses.put(partWT.getSuperBound(), projected);
      }
      PositionTest declarationTest =
          PositionTest.forAnnotatedUses(test, annotatedUses, !sub.isFirst(), true);
      Direction into = part.getKind() == TypeKind.WILDCARD ? Direction.EQUAL : intoPart;
      return sub.isFirst()
          ? allCorrespondingPositionsMatch(
              projected, part, into, declarationTest, visitedWildcards, types)
          : allCorrespondingPositionsMatch(
              part, projected, into.converse(), declarationTest, visitedWildcards, types);
    }
    AnnotatedTypeMirror bound = boundOf(part);
    switch (pattern.getKind()) {
      case DECLARED -> {
        if (!(projected instanceof AnnotatedDeclaredType projectedDT)
            || !(bound instanceof AnnotatedDeclaredType boundDT)
            || areUnrelatedClasses(
                projectedDT.getUnderlyingType(), boundDT.getUnderlyingType(), types)) {
          return true;
        }
        if (!primaryAnnotationsMatch(projectedDT, part, intoPart, sub, test)) {
          return false;
        }
        DeclaredType patternView = (DeclaredType) pattern;
        AnnotatedDeclaredType projectedView = projectedDT;
        if (!types.isSameType(
            types.erasure(patternView), types.erasure(boundDT.getUnderlyingType()))) {
          if (intoPart != Direction.BELOW) {
            // The type hierarchy compares type arguments that are not wildcards for equality, so
            // it requires them to have the same class.  For a lower bound, see the TODO above.
            return true;
          }
          // The type hierarchy views the type that `pattern` describes as the class of `boundDT`.
          TypeElement boundElement = (TypeElement) boundDT.getUnderlyingType().asElement();
          DeclaredType patternAsBound = supertypeOfClass(patternView, boundElement, types);
          AnnotatedDeclaredType projectedAsBound =
              annotatedSupertypeOfClass(projectedDT, boundElement, types);
          if (patternAsBound == null || projectedAsBound == null) {
            return true;
          }
          patternView = patternAsBound;
          projectedView = projectedAsBound;
        }
        return fixedArgumentsMatch(
            patternView,
            projectedView,
            boundDT,
            intoPart,
            sub,
            annotatedUses,
            test,
            visitedWildcards,
            types);
      }
      case ARRAY -> {
        // `bound` can be a declared type that is a supertype of every array, such as Object.
        if (!(projected instanceof AnnotatedArrayType projectedArray)
            || (bound.getKind() != TypeKind.ARRAY && bound.getKind() != TypeKind.DECLARED)
            || areUnrelatedClasses(
                projectedArray.getUnderlyingType(), bound.getUnderlyingType(), types)) {
          return true;
        }
        if (!primaryAnnotationsMatch(projectedArray, part, intoPart, sub, test)) {
          return false;
        }
        if (!(bound instanceof AnnotatedArrayType boundArray)) {
          // A declared type has no component type.
          return true;
        }
        // If array components are covariant, then the type hierarchy compares the component types
        // in the direction in which it compares the arrays.  Otherwise, it compares them for
        // equality.
        Direction componentInto = test.arrayComponentsAreCovariant() ? intoPart : Direction.EQUAL;
        return fixedPartsMatch(
            ((ArrayType) pattern).getComponentType(),
            projectedArray.getComponentType(),
            boundArray.getComponentType(),
            componentInto,
            sub,
            annotatedUses,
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
   * Returns true if {@code test} holds for the primary annotations of {@code projected} and {@code
   * part}, or of {@code projected} and the bound of {@code part} if it is a wildcard. See {@link
   * #fixedPartsMatch}.
   *
   * @param projected part of the annotated type that the subclass's declaration of its supertype
   *     describes
   * @param part the corresponding part of the supertype being compared
   * @param intoPart how the type hierarchy requires the annotation of {@code projected} to relate
   *     to that of {@code part}, or to that of its bound if {@code part} is a wildcard
   * @param sub the type arguments of the subclass
   * @param test the test to apply to the two positions; it might side-effect them
   * @return true if {@code test} holds for the primary annotations of {@code projected} and {@code
   *     part} or its bound
   */
  private static boolean primaryAnnotationsMatch(
      AnnotatedTypeMirror projected,
      AnnotatedTypeMirror part,
      Direction intoPart,
      SubclassArguments sub,
      PositionTest test) {
    // As in allCorrespondingPositionsMatch, a wildcard's bound is treated as though it had to equal
    // the other position.
    AnnotatedTypeMirror bound = boundOf(part);
    Direction intoProjected =
        part.getKind() == TypeKind.WILDCARD ? Direction.EQUAL : intoPart.converse();
    return sub.isFirst()
        ? test.test(projected, bound, intoPart, intoProjected)
        : test.test(bound, projected, intoProjected, intoPart);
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
        if (isRaw(t)) {
          break;
        }
        params.addAll(((TypeElement) t.getUnderlyingType().asElement()).getTypeParameters());
        args.addAll(t.getTypeArguments());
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
   * <p>A position of {@code pattern} that is not a use of a type parameter, such as {@code String}
   * in {@code class Fixed implements Parent<String>}, has the annotations of the subclass's
   * declaration. This method does not test it; {@link #alignedTypeArgumentsMatch} tests it, using
   * the annotated supertype of the subclass type (see {@link #fixedPartsMatch}).
   *
   * <p>Where the declaration annotates a use of a type parameter, such as {@code @NonNull X} in
   * {@code class Child<X> extends Parent<@NonNull X>}, the type hierarchy uses that annotation,
   * rather than that of the subclass's type argument, in each hierarchy that it is in. {@link
   * #alignedTypeArgumentsMatch} passes a test that ignores the type argument's annotation there
   * (see {@link PositionTest#forAnnotatedUses}), and {@link #fixedPartsMatch} tests the
   * declaration's.
   *
   * <p>Where {@code pattern} has a wildcard and {@code superPart} has a type argument that is not a
   * wildcard, the type hierarchy compares them for containment, so the bound of the wildcard
   * constrains the type argument in one direction only; see {@link
   * #nonWildcardInWildcardOccurrencesMatch}.
   *
   * <p>Where {@code superPart} is a wildcard whose bound is an array and array components are
   * covariant (the {@code -AinvariantArrays} command-line option is not given), the type hierarchy
   * compares the component types in the wildcard's direction only; see {@link
   * #covariantComponentOccurrencesMatch}.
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
    Direction intoPart =
        superPart instanceof AnnotatedWildcardType wildcard
            ? Direction.toBoundOf(wildcard, Direction.EQUAL)
            : Direction.EQUAL;
    return occurrencesMatch(pattern, superPart, intoPart, sub, test, visitedWildcards, types);
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each type argument of the
   * subclass and each position of {@code superPart} at which {@code pattern} uses the subclass's
   * type parameter for that argument; see {@link #occurrencesMatch(TypeMirror, AnnotatedTypeMirror,
   * SubclassArguments, PositionTest, Map, Types)}. If {@code superPart} is a wildcard, then the
   * type hierarchy compares the type that {@code pattern} describes with its bound (see {@link
   * #boundOf}) in direction {@code intoPart}, which need not be the wildcard's own direction: a
   * lower bound nested in a lower bound reverses the comparison twice. For example, given {@code
   * class Wrap<X> implements Parent<List<? super List<? super X>>>}, in {@code Wrap<@A String>} and
   * {@code Parent<? extends List<? super List<? super @B String>>>}, the type hierarchy requires
   * only that {@code @A} be below {@code @B}.
   *
   * @param pattern part of the subclass's declaration of its supertype
   * @param superPart the corresponding part of the supertype being compared
   * @param intoPart how the type that {@code pattern} describes must relate to the bound of {@code
   *     superPart}, if {@code superPart} is a wildcard, or to {@code superPart}, if the type
   *     hierarchy compares them by subtyping, as it does covariant array component types; {@link
   *     Direction#EQUAL} if the type hierarchy compares them for equality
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
      Direction intoPart,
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
        return argumentMatches(subArg, superPart, intoPart, sub, test, visitedWildcards, types);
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
          if (intoPart == Direction.EQUAL) {
            // The type hierarchy requires a type argument that is not a wildcard to have the class
            // of the other type argument.
            return true;
          }
          TypeElement partElement = (TypeElement) partDT.getUnderlyingType().asElement();
          if (intoPart == Direction.BELOW) {
            DeclaredType patternAsPart = supertypeOfClass(patternDT, partElement, types);
            // Pass `superPart` rather than `part`, so that if `superPart` is a wildcard, the type
            // arguments of `patternAsPart` are known to be compared for containment.
            return patternAsPart == null
                || occurrencesMatch(
                    patternAsPart, superPart, intoPart, sub, test, visitedWildcards, types);
          }
          return lowerBoundOccurrencesMatch(patternDT, partDT, sub, test, visitedWildcards, types);
        }
        // The type hierarchy compares the type arguments for containment if it compares `pattern`
        // and `part` by subtyping (as when `part` is the bound of a wildcard), and for equality
        // otherwise.  If the type that `pattern` describes must be below `part`, then each wildcard
        // type argument of `pattern` is contained in that of `part`; if it must be above `part`,
        // then each contains that of `part`.
        Direction containment = intoPart;
        List<? extends TypeMirror> patternArgs = patternDT.getTypeArguments();
        List<? extends AnnotatedTypeMirror> partArgs = partDT.getTypeArguments();
        // A raw type supplies no type arguments: those of its annotated type are not written in the
        // program (see #isRaw), so nothing corresponds to them.
        if (!isRaw(partDT) && patternArgs.size() == partArgs.size()) {
          Iterator<? extends AnnotatedTypeMirror> partIter = partArgs.iterator();
          for (TypeMirror patternArg : patternArgs) {
            AnnotatedTypeMirror partArg = partIter.next();
            boolean argsMatch =
                patternArg.getKind() == TypeKind.WILDCARD
                    ? wildcardOccurrencesMatch(
                        (WildcardType) patternArg,
                        partArg,
                        containment,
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
        if (part.getKind() != TypeKind.ARRAY) {
          return true;
        }
        TypeMirror patternComponent = ((ArrayType) pattern).getComponentType();
        AnnotatedTypeMirror partComponent = ((AnnotatedArrayType) part).getComponentType();
        if (intoPart != Direction.EQUAL && test.arrayComponentsAreCovariant()) {
          return covariantComponentOccurrencesMatch(
              patternComponent, partComponent, intoPart, sub, test, visitedWildcards, types);
        }
        return occurrencesMatch(
            patternComponent, partComponent, sub, test, visitedWildcards, types);
      }
      case WILDCARD -> {
        return wildcardOccurrencesMatch(
            (WildcardType) pattern, superPart, Direction.EQUAL, sub, test, visitedWildcards, types);
      }
      default -> {
        return true;
      }
    }
  }

  /**
   * Returns true if {@link #occurrencesMatch} holds for {@code patternComponent}, the component
   * type of an array in the subclass's declaration of its supertype, and {@code partComponent}, the
   * component type of the corresponding array of the supertype being compared, which is the bound
   * of a wildcard. Array components are covariant, so the type hierarchy compares the component
   * types in the wildcard's direction, as it compares the arrays: for example, given {@code class
   * Wrap<X> implements Pair<X[], X[]>}, in {@code Wrap<@A String>} and {@code Pair<? extends @B
   * String[], ? extends @C String[]>}, the type hierarchy requires only that {@code @A} be below
   * {@code @B} and {@code @C}.
   *
   * <p>If {@code patternComponent} is a use of the subclass's type parameter whose type argument is
   * not a wildcard, then that type argument corresponds to {@code partComponent} in that direction.
   * If both are arrays, their component types are compared the same way. Otherwise, the two are
   * matched as by {@link #occurrencesMatch}, in direction {@code intoPattern}: the type hierarchy
   * compares declared component types by subtyping, so it compares their wildcard type arguments
   * for containment in that direction, and their other type arguments for equality. For example,
   * given {@code class Wrap<X> implements Parent<List<? super X>[]>}, in {@code Wrap<@A String>}
   * and {@code Parent<? extends List<? super @B String>[]>}, the type hierarchy requires only that
   * {@code @A} be above {@code @B}.
   *
   * @param patternComponent the component type of an array in the subclass's declaration of its
   *     supertype
   * @param partComponent the component type of the corresponding array of the supertype being
   *     compared
   * @param intoPattern how the annotation of {@code patternComponent} must relate to that of {@code
   *     partComponent}
   * @param sub the type arguments of the subclass
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean covariantComponentOccurrencesMatch(
      TypeMirror patternComponent,
      AnnotatedTypeMirror partComponent,
      Direction intoPattern,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    while (patternComponent.getKind() == TypeKind.ARRAY
        && partComponent.getKind() == TypeKind.ARRAY) {
      patternComponent = ((ArrayType) patternComponent).getComponentType();
      partComponent = ((AnnotatedArrayType) partComponent).getComponentType();
    }
    if (patternComponent.getKind() == TypeKind.TYPEVAR) {
      AnnotatedTypeMirror subArg = argumentFor(patternComponent, sub, types);
      if (subArg != null && subArg.getKind() != TypeKind.WILDCARD) {
        return sub.isFirst()
            ? allCorrespondingPositionsMatch(
                subArg, partComponent, intoPattern, test, visitedWildcards, types)
            : allCorrespondingPositionsMatch(
                partComponent, subArg, intoPattern.converse(), test, visitedWildcards, types);
      }
    }
    // The type hierarchy compares the component types by subtyping in direction `intoPattern`, so
    // if they are declared types, it compares their wildcard type arguments for containment in that
    // direction.
    return occurrencesMatch(
        patternComponent, partComponent, intoPattern, sub, test, visitedWildcards, types);
  }

  /**
   * Returns true if {@link #occurrencesMatch} holds for {@code pattern}, a wildcard in the
   * subclass's declaration of its supertype, and {@code superPart}, the corresponding part of the
   * supertype being compared. If {@code superPart} is a wildcard, only the bounds of two wildcards
   * that both have a lower bound or both have none are matched. If it is not, see {@link
   * #nonWildcardInWildcardOccurrencesMatch}.
   *
   * <p>If {@code containment} is not {@link Direction#EQUAL} and the bound of {@code pattern} is a
   * use of the subclass's type parameter whose type argument is not a wildcard, then that type
   * argument is matched against the bound of {@code superPart} in the direction in which the type
   * hierarchy compares the bounds (see {@link #argumentMatches}). The test then knows that the
   * bound constrains the type argument in only one direction. For example, given {@code class
   * Wrap<X> implements Parent<List<? extends X>>}, in {@code Wrap<@A String>} and {@code Parent<?
   * extends List<? extends @B String>>}, the type hierarchy requires only that {@code @A} be below
   * {@code @B}; and in {@code Parent<? super List<? extends @B String>>}, only that {@code @A} be
   * above {@code @B}. Positions nested in the bound, such as {@code @A String} in {@code List<?
   * extends List<X>>}, are invariant, so they are matched as usual.
   *
   * @param pattern a wildcard in the subclass's declaration of its supertype
   * @param superPart the corresponding part of the supertype being compared
   * @param containment how the type hierarchy compares the declared type of which {@code pattern}
   *     is a type argument with the corresponding part of the supertype: {@link Direction#BELOW} if
   *     it must be below the bound of a wildcard, so that {@code pattern} must be contained in
   *     {@code superPart}; {@link Direction#ABOVE} if it must be above the bound of a wildcard, so
   *     that {@code pattern} must contain {@code superPart}; or {@link Direction#EQUAL} if that
   *     part is not the bound of a wildcard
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
      Direction containment,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    TypeMirror patternExtends = pattern.getExtendsBound();
    TypeMirror patternSuper = pattern.getSuperBound();
    if (!(superPart instanceof AnnotatedWildcardType partWT)) {
      return nonWildcardInWildcardOccurrencesMatch(
          patternExtends, patternSuper, superPart, sub, test, visitedWildcards, types);
    }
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
    // How `patternBound` must relate to the bound of `partWT`.  A wildcard `? extends A` is
    // contained in `? extends B` if `A` is below `B`, and `? super A` is contained in `? super B`
    // if `A` is above `B`.
    Direction boundDirection = patternSuper != null ? containment.converse() : containment;
    AnnotatedTypeMirror subArg =
        boundDirection != Direction.EQUAL ? argumentFor(patternBound, sub, types) : null;
    if (subArg != null && subArg.getKind() != TypeKind.WILDCARD) {
      return argumentMatches(subArg, partWT, boundDirection, sub, test, visitedWildcards, types);
    }
    AnnotatedTypeMirror partBound = boundOf(partWT);
    if (patternBound.getKind() == TypeKind.DECLARED
        && partBound.getKind() == TypeKind.DECLARED
        && !types.isSameType(
            types.erasure(patternBound),
            types.erasure(((AnnotatedDeclaredType) partBound).getUnderlyingType()))) {
      // Pass the wildcard rather than its bound, so that #occurrencesMatch views `patternBound` as
      // the class of the bound, or the bound as the class of `patternBound`, as the type hierarchy
      // does when it checks the containment of the two wildcards.
      Direction intoPartBound =
          boundDirection != Direction.EQUAL
              ? boundDirection
              : Direction.toBoundOf(partWT, Direction.EQUAL);
      return occurrencesMatch(
          patternBound, partWT, intoPartBound, sub, test, visitedWildcards, types);
    }
    if (boundDirection != Direction.EQUAL
        && ((patternBound.getKind() == TypeKind.DECLARED
                && partBound.getKind() == TypeKind.DECLARED)
            || (patternBound.getKind() == TypeKind.ARRAY
                && partBound.getKind() == TypeKind.ARRAY
                && test.arrayComponentsAreCovariant()))) {
      // The type hierarchy checks the containment of the two wildcards by subtyping their bounds,
      // which compares the wildcard type arguments of declared bounds for containment, and the
      // component types of array bounds in the wildcard's direction if array components are
      // covariant.  Pass the wildcard rather than its bound, so that #occurrencesMatch does the
      // same.  For example, given `class Wrap<X> implements Parent<List<? extends List<? extends
      // X>>>`, in `Wrap<@A String>` and `Parent<? extends List<? extends List<? extends @B
      // String>>>`, the type hierarchy requires only that `@A` be below `@B`.  Each lower bound
      // reverses the direction, so given `class Wrap<X> implements Parent<List<? super List<?
      // super X>>>`, in `Wrap<@A String>` and `Parent<? extends List<? super List<? super @B
      // String>>>`, the type hierarchy also requires only that `@A` be below `@B`.
      return occurrencesMatch(
          patternBound, partWT, boundDirection, sub, test, visitedWildcards, types);
    }
    return occurrencesMatch(patternBound, partBound, sub, test, visitedWildcards, types);
  }

  /**
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for {@code subArg}, a type
   * argument of the subclass, and {@code superPart}, the part of the supertype being compared at a
   * position at which the subclass's declaration of its supertype uses the type parameter for
   * {@code subArg}.
   *
   * <p>If {@code superPart} is a wildcard, then {@link #allCorrespondingPositionsMatch} replaces it
   * by its bound and tells the test the wildcard's direction. If the type hierarchy compares {@code
   * subArg} with the bound in the other direction, such as for a lower bound nested in a lower
   * bound, then {@code subArg} is instead matched against the bound in direction {@code intoPart}.
   *
   * @param subArg a type argument of the subclass
   * @param superPart the corresponding part of the supertype being compared
   * @param intoPart how {@code subArg} must relate to the bound of {@code superPart}, if {@code
   *     superPart} is a wildcard
   * @param sub the type arguments of the subclass
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean argumentMatches(
      AnnotatedTypeMirror subArg,
      AnnotatedTypeMirror superPart,
      Direction intoPart,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (superPart instanceof AnnotatedWildcardType wildcard
        && intoPart != Direction.EQUAL
        && intoPart != Direction.toBoundOf(wildcard, Direction.EQUAL)) {
      AnnotatedTypeMirror bound = boundOf(wildcard);
      return sub.isFirst()
          ? allCorrespondingPositionsMatch(subArg, bound, intoPart, test, visitedWildcards, types)
          : allCorrespondingPositionsMatch(
              bound, subArg, intoPart.converse(), test, visitedWildcards, types);
    }
    return sub.isFirst()
        ? allCorrespondingPositionsMatch(subArg, superPart, test, visitedWildcards, types)
        : allCorrespondingPositionsMatch(superPart, subArg, test, visitedWildcards, types);
  }

  /**
   * Returns true if {@link #occurrencesMatch} holds for the bound of a wildcard in the subclass's
   * declaration of its supertype and {@code superPart}, the corresponding type argument of the
   * supertype being compared, which is not a wildcard. The type hierarchy checks that the wildcard
   * contains {@code superPart}; that is, that {@code superPart} is below the wildcard's upper bound
   * or above its lower bound. For example, given {@code class Wrap<X> implements Parent<List<?
   * extends X>>}, in {@code Wrap<@A String>} and {@code Parent<? super List<@B String>>}, the type
   * hierarchy requires {@code @A} to be above {@code @B}.
   *
   * <p>If the wildcard's bound is a use of the subclass's type parameter whose type argument is not
   * a wildcard, then that type argument corresponds to {@code superPart} in that direction.
   * Positions nested in them are invariant, so they are matched as usual. Otherwise, the bound is
   * matched against {@code superPart} as by {@link #occurrencesMatch}, in the direction in which
   * the type hierarchy compares them: for example, given {@code class Wrap<X> implements
   * Parent<List<? super X[]>>}, if array components are covariant (the {@code -AinvariantArrays}
   * command-line option is not given), then in {@code Wrap<@A String>} and {@code Parent<? super
   * List<@B String[]>>}, the type hierarchy requires only that {@code @A} be below {@code @B}.
   *
   * @param patternExtends the upper bound of the wildcard, or null
   * @param patternSuper the lower bound of the wildcard, or null
   * @param superPart the corresponding part of the supertype being compared, which is not a
   *     wildcard
   * @param sub the type arguments of the subclass
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean nonWildcardInWildcardOccurrencesMatch(
      @Nullable TypeMirror patternExtends,
      @Nullable TypeMirror patternSuper,
      AnnotatedTypeMirror superPart,
      SubclassArguments sub,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    TypeMirror patternBound = patternSuper != null ? patternSuper : patternExtends;
    if (patternBound == null) {
      return true;
    }
    // The wildcard's bound is above `superPart` if it is an upper bound, and below it if it is a
    // lower bound.
    Direction intoSuperPart = patternSuper != null ? Direction.BELOW : Direction.ABOVE;
    AnnotatedTypeMirror subArg = argumentFor(patternBound, sub, types);
    if (subArg == null) {
      return occurrencesMatch(
          patternBound, superPart, intoSuperPart, sub, test, visitedWildcards, types);
    }
    if (subArg.getKind() == TypeKind.WILDCARD) {
      return true;
    }
    // The type argument of the subclass is the wildcard's bound.
    return sub.isFirst()
        ? allCorrespondingPositionsMatch(
            subArg, superPart, intoSuperPart, test, visitedWildcards, types)
        : allCorrespondingPositionsMatch(
            superPart, subArg, intoSuperPart.converse(), test, visitedWildcards, types);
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
    if (isRaw(lowerBound)) {
      return true;
    }
    TypeElement lowerBoundElement = (TypeElement) lowerBound.getUnderlyingType().asElement();
    TypeElement patternElement = (TypeElement) pattern.asElement();
    DeclaredType lowerBoundPattern =
        supertypeOfClass((DeclaredType) lowerBoundElement.asType(), patternElement, types);
    if (lowerBoundPattern == null) {
      return true;
    }
    // The type arguments of the class of `lowerBound` are on the other side of the comparison
    // from those of the subclass.
    SubclassArguments lowerBoundSub = SubclassArguments.of(lowerBound, !sub.isFirst());
    // The type that `pattern` describes must be above the lower bound.
    return patternsMatch(
        pattern,
        lowerBoundPattern,
        Direction.ABOVE,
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
   * argument corresponds to the part of {@code projected2} at the same position. If that part of
   * {@code pattern2} uses a type parameter of {@code args2} in some of its parts and not in others,
   * such as {@code Map<E, @NonNull String>}, then the type argument is matched against each of them
   * accordingly; see {@link #mixedPatternMatches}.
   *
   * <p>If the type hierarchy compares the two types by subtyping, as {@code into} says, then it
   * compares their wildcard type arguments for containment in the same direction, and the bounds of
   * two wildcards in the direction that containment implies. Where one pattern has a wildcard and
   * the other uses a type parameter whose type argument is a wildcard, the two wildcards are
   * matched in that direction too (see {@link #wildcardOccurrencesMatch}). For example, given
   * {@code class Derived<E> extends Base<E>}, {@code Base<? super X>} must be above {@code
   * Derived<? super @B String>}, so {@code ? super @B String} must be contained in {@code ? super
   * X}, which requires only that {@code X} be below {@code @B}.
   *
   * @param pattern1 a type written in terms of the type parameters of {@code args1}
   * @param pattern2 a type written in terms of the type parameters of {@code args2}
   * @param into how the type that {@code pattern1} describes must relate to the type that {@code
   *     pattern2} describes: {@link Direction#BELOW} or {@link Direction#ABOVE} if the type
   *     hierarchy compares them by subtyping (if they are declared or array types) or by
   *     containment (if they are wildcards), or {@link Direction#EQUAL} if it compares them for
   *     equality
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
      Direction into,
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
      if (projected2 != null && into == Direction.EQUAL) {
        // `pattern2` uses a type parameter of `args2` in some parts, and perhaps not in others,
        // such as `Map<E, @NonNull String>`.
        return mixedPatternMatches(
            pattern2, arg1, projected2, args1, args2, test, visitedWildcards, types);
      }
      if (pattern2.getKind() == TypeKind.WILDCARD && into != Direction.EQUAL) {
        // If the type argument `arg1` must be contained in `pattern2`, then `pattern2` must
        // contain it, and vice versa.
        return wildcardOccurrencesMatch(
            (WildcardType) pattern2, arg1, into.converse(), args2, test, visitedWildcards, types);
      }
      return occurrencesMatch(pattern2, arg1, args2, test, visitedWildcards, types);
    }
    AnnotatedTypeMirror arg2 = argumentFor(pattern2, args2, types);
    if (arg2 != null) {
      if (pattern1.getKind() == TypeKind.WILDCARD && into != Direction.EQUAL) {
        return wildcardOccurrencesMatch(
            (WildcardType) pattern1, arg2, into, args1, test, visitedWildcards, types);
      }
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
            TypeMirror typeArg1 = typeArgs1.get(i);
            TypeMirror typeArg2 = typeArgs2.get(i);
            // The type hierarchy compares the type arguments of two types that it compares by
            // subtyping for containment, which for type arguments that are not wildcards is
            // equality.
            Direction argInto =
                typeArg1.getKind() == TypeKind.WILDCARD || typeArg2.getKind() == TypeKind.WILDCARD
                    ? into
                    : Direction.EQUAL;
            if (!patternsMatch(
                typeArg1,
                typeArg2,
                argInto,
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
                Direction.EQUAL,
                args1,
                args2,
                projectedDT != null ? projectedDT.getEnclosingType() : null,
                test,
                visitedWildcards,
                types);
      }
      case ARRAY -> {
        // The type hierarchy compares covariant array component types in the direction in which
        // it compares the arrays.
        Direction componentInto = test.arrayComponentsAreCovariant() ? into : Direction.EQUAL;
        return patternsMatch(
            ((ArrayType) pattern1).getComponentType(),
            ((ArrayType) pattern2).getComponentType(),
            componentInto,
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
        // A wildcard `? extends A` is contained in `? extends B` if `A` is below `B`, and `? super
        // A` is contained in `? super B` if `A` is above `B`.
        return (extends1 == null
                || extends2 == null
                || patternsMatch(
                    extends1,
                    extends2,
                    into,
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
                    into.converse(),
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
   * Returns true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   * positions of {@code arg1} and the type that {@code pattern2} describes, which the type
   * hierarchy compares for equality. {@code arg1} is a type argument for a type parameter of {@code
   * args1}, and {@code pattern2} is written in terms of the type parameters of {@code args2}.
   *
   * <p>Where a part of {@code pattern2} uses no type parameter of {@code args2}, it has annotations
   * of its own, those of the same part of {@code projected2}, so the part of {@code arg1} at the
   * same position is matched against that part of {@code projected2}. Where a part of {@code
   * pattern2} is a declared type or an array type that uses a type parameter of {@code args2}, its
   * primary annotations are its own too, and its type arguments or component type are matched in
   * the same way. Where a part of {@code pattern2} is a wildcard that uses a type parameter of
   * {@code args2}, and the part of {@code arg1} is a wildcard of the same kind, their bounds are
   * matched in the same way. Otherwise, the part of {@code arg1} is matched against that part of
   * {@code pattern2} as by {@link #occurrencesMatch}. For example, given {@code class Wrap<A>
   * implements Parent<List<A>>} and {@code class Mixed<E> extends ArrayList<Map<E, @NonNull
   * String>>}, in the types {@code Wrap<Map<Integer, @A String>>} and {@code Parent<? super
   * Mixed<Integer>>}, {@code @A String} corresponds to the {@code @NonNull String} of the
   * declaration of {@code Mixed}.
   *
   * @param pattern2 a type written in terms of the type parameters of {@code args2}
   * @param arg1 the part of a type argument for a type parameter of {@code args1} that corresponds
   *     to {@code pattern2}
   * @param projected2 the annotated type that {@code pattern2} describes; its positions are not
   *     positions of either type being compared, so annotations copied into them are discarded
   * @param args1 the type arguments of the class whose type argument {@code arg1} is part of
   * @param args2 the type arguments for the type parameters that {@code pattern2} uses
   * @param test the test to apply to each pair of corresponding positions; it might side-effect
   *     them
   * @param visitedWildcards the pairs of positions, at least one of which is a wildcard, that have
   *     been tested (see {@link #addPair})
   * @param types the type utilities
   * @return true if {@link #allCorrespondingPositionsMatch} holds for each pair of corresponding
   *     positions
   */
  private static boolean mixedPatternMatches(
      TypeMirror pattern2,
      AnnotatedTypeMirror arg1,
      AnnotatedTypeMirror projected2,
      SubclassArguments args1,
      SubclassArguments args2,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (!usesTypeParameter(pattern2, args2, types)) {
      return args1.isFirst()
          ? allCorrespondingPositionsMatch(arg1, projected2, test, visitedWildcards, types)
          : allCorrespondingPositionsMatch(projected2, arg1, test, visitedWildcards, types);
    }
    if (pattern2.getKind() == TypeKind.ARRAY
        && arg1 instanceof AnnotatedArrayType argArray
        && projected2 instanceof AnnotatedArrayType projectedArray) {
      if (areUnrelatedClasses(
          argArray.getUnderlyingType(), projectedArray.getUnderlyingType(), types)) {
        // No positions of the two arrays correspond, so the test is not applied to them, because a
        // copy that it collected could not be undone.
        return true;
      }
      // The primary annotations of this part of `pattern2` are those of the declaration.  The type
      // hierarchy compares two arrays that it compares for equality component by component.
      boolean primaryMatches =
          args1.isFirst()
              ? test.test(argArray, projectedArray, Direction.EQUAL, Direction.EQUAL)
              : test.test(projectedArray, argArray, Direction.EQUAL, Direction.EQUAL);
      return primaryMatches
          && mixedPatternMatches(
              ((ArrayType) pattern2).getComponentType(),
              argArray.getComponentType(),
              projectedArray.getComponentType(),
              args1,
              args2,
              test,
              visitedWildcards,
              types);
    }
    if (pattern2.getKind() == TypeKind.WILDCARD
        && arg1 instanceof AnnotatedWildcardType argWT
        && projected2 instanceof AnnotatedWildcardType projectedWT) {
      WildcardType patternWT = (WildcardType) pattern2;
      TypeMirror patternSuper = patternWT.getSuperBound();
      // At most one of the bounds is non-null, and the bound that #boundOf returns corresponds to
      // it.  `pattern2` uses a type parameter, so it has a bound.
      TypeMirror patternBound = patternSuper != null ? patternSuper : patternWT.getExtendsBound();
      AnnotatedTypeMirror argBound = boundOf(argWT);
      if (patternBound != null
          && (patternSuper != null) == (argWT.getSuperBound().getKind() != TypeKind.NULL)
          && (patternBound.getKind() != TypeKind.DECLARED
              || types.isSameType(
                  types.erasure(patternBound), types.erasure(argBound.getUnderlyingType())))) {
        // The type hierarchy compares two wildcards that it compares for equality by comparing
        // their bounds for equality.
        return mixedPatternMatches(
            patternBound,
            argBound,
            boundOf(projectedWT),
            args1,
            args2,
            test,
            visitedWildcards,
            types);
      }
    }
    if (pattern2.getKind() != TypeKind.DECLARED
        || !(arg1 instanceof AnnotatedDeclaredType argDT)
        || !(projected2 instanceof AnnotatedDeclaredType projectedDT)) {
      return occurrencesMatch(pattern2, arg1, args2, test, visitedWildcards, types);
    }
    DeclaredType patternDT = (DeclaredType) pattern2;
    TypeMirror patternErasure = types.erasure(patternDT);
    List<? extends TypeMirror> patternArgs = patternDT.getTypeArguments();
    List<? extends AnnotatedTypeMirror> argArgs = argDT.getTypeArguments();
    List<? extends AnnotatedTypeMirror> projectedArgs = projectedDT.getTypeArguments();
    if (isRaw(argDT)
        || isRaw(projectedDT)
        || !types.isSameType(patternErasure, types.erasure(argDT.getUnderlyingType()))
        || !types.isSameType(patternErasure, types.erasure(projectedDT.getUnderlyingType()))
        || patternArgs.size() != argArgs.size()
        || patternArgs.size() != projectedArgs.size()) {
      return occurrencesMatch(pattern2, arg1, args2, test, visitedWildcards, types);
    }
    // The primary annotations of this part of `pattern2` are those of the declaration.
    boolean primaryMatches =
        args1.isFirst()
            ? test.test(argDT, projectedDT, Direction.EQUAL, Direction.EQUAL)
            : test.test(projectedDT, argDT, Direction.EQUAL, Direction.EQUAL);
    if (!primaryMatches) {
      return false;
    }
    for (int i = 0; i < patternArgs.size(); i++) {
      if (!mixedPatternMatches(
          patternArgs.get(i),
          argArgs.get(i),
          projectedArgs.get(i),
          args1,
          args2,
          test,
          visitedWildcards,
          types)) {
        return false;
      }
    }
    TypeMirror patternEnclosing = patternDT.getEnclosingType();
    AnnotatedDeclaredType argEnclosing = argDT.getEnclosingType();
    AnnotatedDeclaredType projectedEnclosing = projectedDT.getEnclosingType();
    return patternEnclosing.getKind() != TypeKind.DECLARED
        || argEnclosing == null
        || projectedEnclosing == null
        || mixedPatternMatches(
            patternEnclosing,
            argEnclosing,
            projectedEnclosing,
            args1,
            args2,
            test,
            visitedWildcards,
            types);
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
   * Returns true if {@code type} is a raw type. The type arguments of the annotated type of a raw
   * type are not written in the program: each one is a wildcard made from the bounds of the
   * corresponding type parameter, so they have as many type arguments as the class has type
   * parameters.
   *
   * @param type a declared type
   * @return true if {@code type} is a raw type
   */
  private static boolean isRaw(AnnotatedDeclaredType type) {
    return type.isUnderlyingTypeRaw()
        || type.getTypeArguments().size()
            != ((TypeElement) type.getUnderlyingType().asElement()).getTypeParameters().size();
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
   * elements of the two lists, which are the type arguments of two declared types of the same
   * class. If the lists have different lengths, no positions correspond, so returns true without
   * testing any. That is not an error: one of the declared types can be raw.
   *
   * @param types1 the type arguments of a declared type
   * @param types2 the type arguments of a declared type of the same class
   * @param containment how the type hierarchy compares two corresponding wildcards: {@link
   *     Direction#BELOW} if that of {@code types1} must be contained in that of {@code types2},
   *     {@link Direction#ABOVE} if it must contain that of {@code types2}, or {@link
   *     Direction#EQUAL} if they are compared for equality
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
      Direction containment,
      PositionTest test,
      Map<AnnotatedTypeMirror, Set<AnnotatedTypeMirror>> visitedWildcards,
      Types types) {
    if (types1.size() != types2.size()) {
      return true;
    }
    Iterator<? extends AnnotatedTypeMirror> iter2 = types2.iterator();
    for (AnnotatedTypeMirror type1 : types1) {
      AnnotatedTypeMirror type2 = iter2.next();
      // Type arguments that are not wildcards are compared for equality.  If exactly one is a
      // wildcard, then #allCorrespondingPositionsMatch uses the wildcard's direction.
      Direction into1 =
          type1.getKind() == TypeKind.WILDCARD && type2.getKind() == TypeKind.WILDCARD
              ? containment
              : Direction.EQUAL;
      if (!allCorrespondingPositionsMatch(type1, type2, into1, test, visitedWildcards, types)) {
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
