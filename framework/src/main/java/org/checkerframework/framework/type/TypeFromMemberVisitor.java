package org.checkerframework.framework.type;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Types;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.util.AnnotatedTypeProjection;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Converts a field or method tree into an AnnotatedTypeMirror.
 *
 * @see org.checkerframework.framework.type.TypeFromTree
 */
class TypeFromMemberVisitor extends TypeFromTreeVisitor {

  @Override
  public AnnotatedTypeMirror visitVariable(VariableTree variableTree, AnnotatedTypeFactory f) {
    Element elt = TreeUtils.elementFromDeclaration(variableTree);

    // Create the ATM and add non-primary annotations
    AnnotatedTypeMirror result;
    // Propagate initializer annotated type to variable if declared using var.
    // Skip propagation of annotations when initializer can be null.
    // E.g.
    // for (var i : list) {}
    if (TreeUtils.isVariableTreeDeclaredUsingVar(variableTree)
        && variableTree.getInitializer() != null) {
      result = f.getAnnotatedType(variableTree.getInitializer());
      // Let normal defaulting happen for the primary annotation.
      result.clearPrimaryAnnotations();
    } else if (TreeUtils.isVariableTreeDeclaredUsingVar(variableTree)
        || variableTree.getType() == null) {
      // VariableTree#getType returns null for binding variables from a
      // DeconstructionPatternTree.
      if (elt != null && elt.getKind() == ElementKind.BINDING_VARIABLE) {
        result = varPatternType(variableTree, f);
        // As for a local variable declared using var, let normal defaulting happen for the
        // primary annotation.  Dataflow refines the binding variable to the qualifiers of its
        // record component.
        result.clearPrimaryAnnotations();
      } else {
        result = f.type(variableTree);
      }
    } else {
      // (variableTree.getType() does not include the annotation before the type, so those
      // are added to the type below).
      result = TypeFromTree.fromTypeTree(f, variableTree.getType());
    }

    // Handle any annotations in variableTree.getModifiers().
    List<AnnotationMirror> modifierAnnos;
    List<? extends AnnotationTree> annoTrees = variableTree.getModifiers().getAnnotations();
    if (annoTrees != null && !annoTrees.isEmpty()) {
      modifierAnnos = TreeUtils.annotationsFromTypeAnnotationTrees(annoTrees);
    } else {
      modifierAnnos = Collections.emptyList();
    }

    if (result.getKind() == TypeKind.DECLARED
        &&
        // Annotations on enum constants are not in the TypeMirror and always apply to the
        // innermost type, so handle them in the else block.
        elt.getKind() != ElementKind.ENUM_CONSTANT) {

      // Decode the annotations from the type mirror because the annotations are already in
      // the correct place for enclosing types.  The annotations in
      // variableTree.getModifiers()
      // might apply to the enclosing type or the type itself. For example, @Tainted
      // Outer.Inner y and @Tainted
      // Inner x.  @Tainted is stored in variableTree.getModifiers() of the variable tree
      // corresponding to both x and y, but @Tainted applies to different types.
      AnnotatedDeclaredType annotatedDeclaredType = (AnnotatedDeclaredType) result;
      // The underlying type of result does not have all annotations, but the TypeMirror of
      // variableTree.getType() does.
      // VariableTree#getType returns null for binding variables from a
      // DeconstructionPatternTree.
      if (variableTree.getType() != null
          && !TreeUtils.isVariableTreeDeclaredUsingVar(variableTree)) {
        DeclaredType declaredType = (DeclaredType) TreeUtils.typeOf(variableTree.getType());
        AnnotatedTypes.applyAnnotationsFromDeclaredType(annotatedDeclaredType, declaredType);
      }

      // Handle declaration annotations
      for (AnnotationMirror anno : modifierAnnos) {
        if (AnnotationUtils.isDeclarationAnnotation(anno)) {
          // This does not treat Checker Framework compatqual annotations differently,
          // because it's not clear whether the annotation should apply to the outermost
          // enclosing type or the innermost.
          result.addAnnotation(anno);
        }
        // If anno is not a declaration annotation, it should have been applied in the call
        // to applyAnnotationsFromDeclaredType above.
      }
    } else {
      // Add the primary annotation from the variableTree.getModifiers();
      AnnotatedTypeMirror innerType = AnnotatedTypes.innermostComponentType(result);
      for (AnnotationMirror anno : modifierAnnos) {
        // The code here is similar to
        // org.checkerframework.framework.util.element.ElementAnnotationUtil.addDeclarationAnnotationsFromElement.
        if (AnnotationUtils.isDeclarationAnnotation(anno)
            // Always treat Checker Framework annotations as type annotations.
            && !AnnotationUtils.annotationName(anno).startsWith("org.checkerframework")) {
          // Declaration annotations apply to the outer type.
          result.addAnnotation(anno);
        } else {
          // Type annotations apply to the innermost type.
          innerType.addAnnotation(anno);
        }
      }
    }

    AnnotatedTypeMirror lambdaParamType = inferLambdaParamAnnotations(f, result, elt);
    if (lambdaParamType != null) {
      return lambdaParamType;
    }
    return result;
  }

  /**
   * Returns the type of the binding variable declared by a {@code var} pattern. If {@code
   * bindingVariable} is not in the current compilation unit, the result is the Java type of {@code
   * bindingVariable}, without annotations. Otherwise, let P be the upward projection of the type of
   * the record component that the pattern is matched against (JLS 14.30.1). The result is the Java
   * type of {@code bindingVariable} with the qualifiers of P, as computed by {@link
   * #copyQualifiers}. If {@code copyQualifiers} does not handle the two types, the result is P if P
   * has the same erasure as the Java type of {@code bindingVariable} and P is not a type variable
   * or both types are type variables; otherwise, the result is the supertype of P that {@link
   * AnnotatedTypes#asSuper} computes.
   *
   * @param bindingVariable a binding variable declared by a {@code var} pattern
   * @param f the annotated type factory
   * @return the type of {@code bindingVariable}
   * @throws BugInCF if P is not a subtype of the Java type of {@code bindingVariable}, ignoring
   *     type arguments
   */
  private static AnnotatedTypeMirror varPatternType(
      VariableTree bindingVariable, AnnotatedTypeFactory f) {
    AnnotatedTypeMirror recordComponentType =
        f.getRecordComponentTypeOfBindingVariable(bindingVariable);
    if (recordComponentType == null) {
      return f.type(bindingVariable);
    }
    AnnotatedTypeMirror projectedType = AnnotatedTypeProjection.upward(f, recordComponentType);
    TypeMirror javacType = TreeUtils.typeOf(bindingVariable);
    // The qualified type that `RecordPatternTypeInference` infers for the record pattern can be
    // more specific than the record pattern's Java type, such as Box<String> for Box<? extends
    // CharSequence>(var x).  A `var` pattern matches every value of the record component, so its
    // binding variable takes the qualifiers of the type arguments of the component's type.
    boolean sameErasure =
        TypesUtils.isErasedSameType(projectedType.getUnderlyingType(), javacType, f.types);
    if (!sameErasure
        && !isErasedSubtypeOfEachBound(projectedType.getUnderlyingType(), javacType, f.types)) {
      throw new BugInCF(
          "The type %s of `var` binding variable %s is not a subtype of its Java type %s",
          projectedType, TreeUtils.toStringTruncated(bindingVariable, 65), javacType);
    }
    // Even when the erasures are the same, the types can differ.  For `record Box<T>(T t)
    // implements Supplier<T>`, if Box<? extends List<? extends CharSequence>>(var x) is matched
    // against a Supplier<List<@Nullable String>>, the Java type of x is List<? extends
    // CharSequence> and P is List<@Nullable String>.  x gets the type
    // List<? extends @Nullable CharSequence>, so a client can assign an ArrayList<StringBuilder> to
    // x.  (`AnnotatedTypes.asSuper` cannot compute this type: its result has the type arguments of
    // P.)
    AnnotatedTypeMirror result = f.type(bindingVariable);
    VariableElement bindingVariableElt = TreeUtils.elementFromDeclaration(bindingVariable);
    if (copyQualifiers(projectedType, result, bindingVariableElt, f)) {
      return result;
    }
    // javac does not always project the type of a `var` pattern: its type can mention a captured
    // type variable, which `copyQualifiers` does not handle.  A type variable is not a substitute
    // for a declared type or an array type, even if the erasures are the same.
    return sameErasure
            && (projectedType.getKind() != TypeKind.TYPEVAR
                || javacType.getKind() == TypeKind.TYPEVAR)
        ? projectedType
        : AnnotatedTypes.asSuper(f, projectedType, f.type(bindingVariable));
  }

  /**
   * Replaces the qualifiers of {@code javacType} by those of {@code projected}, without changing
   * the Java type of {@code javacType}. The Java type of {@code projected} must be a subtype of
   * that of {@code javacType}. If {@code projected} is a type variable or has a different erasure
   * than {@code javacType}, this method copies the qualifiers of the supertype of {@code projected}
   * that has the erasure of {@code javacType}.
   *
   * <p>This method returns false, after possibly side-effecting {@code javacType}, if {@code
   * javacType} has a part that this method does not handle: a lower-bounded wildcard that
   * corresponds to an upper-bounded wildcard in {@code projected} and whose lower bound is not a
   * declared type without type arguments, a wildcard whose lower bound with the copied qualifiers
   * is not a subtype of the corresponding declared type in {@code projected} (because a supertype
   * of the lower bound has other type arguments), a captured type variable, or any other part that
   * differs from the corresponding part of {@code projected} and is not a declared type, an array
   * type, or a wildcard.
   *
   * @param projected a type whose qualifiers to copy
   * @param javacType the type into which to copy the qualifiers; side-effected by this method
   * @param bindingVariable the binding variable whose type is being computed; its declaration
   *     determines which default qualifiers apply
   * @param f the annotated type factory
   * @return true if this method copied the qualifiers, false if it does not handle the two types
   */
  private static boolean copyQualifiers(
      AnnotatedTypeMirror projected,
      AnnotatedTypeMirror javacType,
      VariableElement bindingVariable,
      AnnotatedTypeFactory f) {
    if (f.types.isSameType(projected.getUnderlyingType(), javacType.getUnderlyingType())) {
      f.replaceAnnotations(projected, javacType);
      return true;
    }
    if (projected.getKind() == TypeKind.ARRAY && javacType.getKind() == TypeKind.ARRAY) {
      // Array types are covariant, so the component types can have different erasures, as for V[]
      // and Runnable[], where V is declared as `V extends Number & Runnable`.  Recurse into the
      // component types, rather than comparing the erasures of the array types and calling
      // `AnnotatedTypes.asSuper` on them:  the erasure of V[] uses only the leftmost bound of V,
      // but V[] is also a subtype of the arrays of V's other bounds.
      if (!copyQualifiers(
          ((AnnotatedArrayType) projected).getComponentType(),
          ((AnnotatedArrayType) javacType).getComponentType(),
          bindingVariable,
          f)) {
        return false;
      }
      javacType.replaceAnnotations(projected.getPrimaryAnnotations());
      return true;
    }
    if (javacType.getKind() != TypeKind.DECLARED && javacType.getKind() != TypeKind.ARRAY) {
      return false;
    }
    // `projected` can be a type variable whose erasure is that of `javacType`:  for example, V and
    // List<? extends Number>, where V is declared as `V extends List<Integer>`.
    if (projected.getKind() != javacType.getKind()
        || !TypesUtils.isErasedSameType(
            projected.getUnderlyingType(), javacType.getUnderlyingType(), f.types)) {
      if (!isErasedSubtypeOfEachBound(
          projected.getUnderlyingType(), javacType.getUnderlyingType(), f.types)) {
        return false;
      }
      projected = AnnotatedTypes.asSuper(f, projected, javacType);
    }
    if (projected.getKind() == TypeKind.DECLARED && javacType.getKind() == TypeKind.DECLARED) {
      AnnotatedDeclaredType projectedDeclared = (AnnotatedDeclaredType) projected;
      AnnotatedDeclaredType javacDeclared = (AnnotatedDeclaredType) javacType;
      List<AnnotatedTypeMirror> projectedArgs = projectedDeclared.getTypeArguments();
      List<AnnotatedTypeMirror> javacArgs = javacDeclared.getTypeArguments();
      if (projectedArgs.size() != javacArgs.size()) {
        return false;
      }
      AnnotatedDeclaredType projectedEnclosing = projectedDeclared.getEnclosingType();
      AnnotatedDeclaredType javacEnclosing = javacDeclared.getEnclosingType();
      if (projectedEnclosing == null || javacEnclosing == null) {
        if ((projectedEnclosing == null) != (javacEnclosing == null)) {
          return false;
        }
      } else if (!copyQualifiers(projectedEnclosing, javacEnclosing, bindingVariable, f)) {
        return false;
      }
      for (int i = 0; i < projectedArgs.size(); i++) {
        if (!copyQualifiersToTypeArgument(
            projectedArgs.get(i), javacArgs.get(i), bindingVariable, f)) {
          return false;
        }
      }
      javacType.replaceAnnotations(projected.getPrimaryAnnotations());
      return true;
    }
    return false;
  }

  /**
   * Replaces the qualifiers of {@code javacTypeArg} by those of {@code projectedTypeArg}, without
   * changing the Java type of {@code javacTypeArg}. Like {@link #copyQualifiers}, but {@code
   * javacTypeArg} is a type argument, which can be a wildcard that contains {@code
   * projectedTypeArg}. A wildcard with a lower bound is handled by {@link
   * #copyQualifiersToLowerBoundedWildcard} if possible. Otherwise, the upper bound of such a
   * wildcard gets the qualifiers of the upper bound of {@code projectedTypeArg}. If the wildcard
   * has an explicit lower bound, that lower bound gets the qualifiers of the lower bound of {@code
   * projectedTypeArg}; otherwise, its lower bound gets the bottom qualifiers. For example, if
   * {@code projectedTypeArg} is {@code @Nullable Object} and {@code javacTypeArg} is {@code ? super
   * String}, the result is {@code ? super @Nullable String extends @Nullable Object}. The lower
   * bound of a type that is not a wildcard or a type variable is the type itself. Every value whose
   * qualifiers are those of the lower bound of {@code projectedTypeArg} can be stored in a
   * container whose type argument is {@code projectedTypeArg}. If the wildcard's lower bound, with
   * those qualifiers, is not a subtype of the lower bound of {@code projectedTypeArg}, which
   * happens if a supertype of the wildcard's lower bound has type arguments with other qualifiers,
   * this method returns false.
   *
   * @param projectedTypeArg a type argument whose qualifiers to copy
   * @param javacTypeArg the type argument into which to copy the qualifiers; side-effected by this
   *     method
   * @param bindingVariable the binding variable whose type is being computed; its declaration
   *     determines which default qualifiers apply
   * @param f the annotated type factory
   * @return true if this method copied the qualifiers, false if it does not handle the two types
   */
  private static boolean copyQualifiersToTypeArgument(
      AnnotatedTypeMirror projectedTypeArg,
      AnnotatedTypeMirror javacTypeArg,
      VariableElement bindingVariable,
      AnnotatedTypeFactory f) {
    if (javacTypeArg.getKind() != TypeKind.WILDCARD) {
      return copyQualifiers(projectedTypeArg, javacTypeArg, bindingVariable, f);
    }
    AnnotatedWildcardType javacWildcard = (AnnotatedWildcardType) javacTypeArg;
    TypeMirror javacLowerJava = javacWildcard.getUnderlyingType().getSuperBound();
    if (javacLowerJava != null) {
      if (copyQualifiersToLowerBoundedWildcard(
          projectedTypeArg, javacWildcard, bindingVariable, f)) {
        return true;
      }
      // Otherwise, copy primary qualifiers to the lower bound, as below.  Copying primary
      // qualifiers to a lower bound such as the `List<String>` of `? super List<String>` would not
      // make it a subtype of `projectedTypeArg`, because its type arguments are invariant.  Handle
      // only a lower bound whose qualifiers are its primary qualifiers.  For the same reason, do
      // not handle a lower bound such as `Strings` (declared as `Strings extends
      // ArrayList<String>`) whose supertype has fixed type arguments that might be compared
      // against those of `projectedTypeArg`.
      // Test the Java type before creating the annotated lower bound:  javac's type for a `var`
      // binding can have a lower bound such as `Outer<CAP#1>.In` whose enclosing type has kind
      // NULL, and the Checker Framework cannot create an annotated type for it.
      if (javacLowerJava.getKind() != TypeKind.DECLARED
          // A raw type has no type arguments, but its annotated type has wildcard type arguments.
          || !((TypeElement) ((DeclaredType) javacLowerJava).asElement())
              .getTypeParameters()
              .isEmpty()
          || ((DeclaredType) javacLowerJava).getEnclosingType().getKind() != TypeKind.NONE
          || hasGenericSupertype(javacLowerJava, projectedTypeArg.getUnderlyingType(), f.types)) {
        return false;
      }
    }
    AnnotatedTypeMirror javacLower = javacWildcard.getSuperBound();
    AnnotatedTypeMirror projectedUpper =
        projectedTypeArg.getKind() == TypeKind.WILDCARD
            ? ((AnnotatedWildcardType) projectedTypeArg).getExtendsBound()
            : projectedTypeArg;
    AnnotatedTypeMirror javacUpper = javacWildcard.getExtendsBound();
    if (!copyQualifiers(projectedUpper, javacUpper, bindingVariable, f)) {
      return false;
    }
    javacLower.replaceAnnotations(f.getQualifierHierarchy().getBottomAnnotations());
    if (javacLowerJava == null) {
      return true;
    }
    AnnotatedTypeMirror projectedLower = projectedTypeArg;
    while (true) {
      if (projectedLower.getKind() == TypeKind.WILDCARD) {
        projectedLower = ((AnnotatedWildcardType) projectedLower).getSuperBound();
      } else if (projectedLower.getKind() == TypeKind.TYPEVAR) {
        projectedLower = ((AnnotatedTypeVariable) projectedLower).getLowerBound();
      } else {
        break;
      }
    }
    // A hierarchy in which `projectedLower` has no primary qualifier keeps the bottom qualifier.
    javacLower.replaceAnnotations(projectedLower.getPrimaryAnnotations());
    // The primary qualifiers do not suffice if a supertype of the lower bound has type arguments
    // whose qualifiers differ from those of `projectedLower`.  For example, if `projectedLower` is
    // `List<@NonNull String>` and the lower bound is `NullableStrings`, declared as
    // `NullableStrings extends ArrayList<@Nullable String>`, then a value of the lower bound cannot
    // be stored in a container whose type argument is `projectedLower`.
    if (projectedLower.getKind() == TypeKind.DECLARED
        && !f.getTypeHierarchy().isSubtype(javacLower, projectedLower)) {
      return false;
    }
    return true;
  }

  /**
   * Replaces the qualifiers of the lower-bounded wildcard {@code javacWildcard} by those of {@code
   * projectedTypeArg}, which it contains, without changing the Java type of {@code javacWildcard}.
   * The lower bound of {@code javacWildcard} gets the qualifiers of the lower bound of {@code
   * projectedTypeArg} (which is {@code projectedTypeArg} itself if it is not a wildcard); see
   * {@link #copyQualifiersToLowerBound}. If {@code projectedTypeArg} is a wildcard, the upper bound
   * of {@code javacWildcard} gets the qualifiers of its upper bound; otherwise, the upper bound of
   * {@code javacWildcard} keeps its default qualifiers, so that {@code javacWildcard} contains
   * every type argument that its Java type contains and whose qualifiers are within those bounds.
   *
   * @param projectedTypeArg a type argument whose qualifiers to copy
   * @param javacWildcard the lower-bounded wildcard into which to copy the qualifiers;
   *     side-effected by this method
   * @param bindingVariable the binding variable whose type is being computed; its declaration
   *     determines which default qualifiers apply
   * @param f the annotated type factory
   * @return true if this method copied the qualifiers, false if it does not handle the two types
   */
  private static boolean copyQualifiersToLowerBoundedWildcard(
      AnnotatedTypeMirror projectedTypeArg,
      AnnotatedWildcardType javacWildcard,
      VariableElement bindingVariable,
      AnnotatedTypeFactory f) {
    // Make this test before accessing the bounds of `javacWildcard`.  When the downward projection
    // of a lower bound is undefined, javac can create a lower bound that is not a valid type, such
    // as a member type whose enclosing type is the null type.  `AnnotatedTypeMirror` cannot
    // represent such a type.
    if (projectedTypeArg.getKind() == TypeKind.WILDCARD
        && ((AnnotatedWildcardType) projectedTypeArg).getUnderlyingType().getSuperBound() == null) {
      return false;
    }

    // Compute the defaults for the whole wildcard, so that a default whose location is a lower
    // bound applies to the types nested in the lower bound.  Use a copy because the defaults for
    // the upper bound can depend on the type parameter that the wildcard instantiates, which is
    // not known here; the upper bound is defaulted later, as part of the binding variable's type.
    AnnotatedWildcardType defaultedWildcard = javacWildcard.deepCopy();
    f.addDefaultAnnotations(defaultedWildcard, bindingVariable);
    f.replaceAnnotations(defaultedWildcard.getSuperBound(), javacWildcard.getSuperBound());

    if (projectedTypeArg.getKind() != TypeKind.WILDCARD) {
      return copyQualifiersToLowerBound(
          projectedTypeArg, javacWildcard.getSuperBound(), bindingVariable, f);
    }
    AnnotatedWildcardType projectedWildcard = (AnnotatedWildcardType) projectedTypeArg;
    return copyQualifiersToLowerBound(
            projectedWildcard.getSuperBound(), javacWildcard.getSuperBound(), bindingVariable, f)
        && copyQualifiers(
            projectedWildcard.getExtendsBound(),
            javacWildcard.getExtendsBound(),
            bindingVariable,
            f);
  }

  /**
   * Returns true if some proper supertype of {@code type} has type arguments and might be compared
   * against {@code target} when checking that {@code type} is a subtype of {@code target}. If
   * {@code target} is a declared type, such a supertype is one with the erasure of {@code target};
   * otherwise, it is any supertype.
   *
   * @param type a type
   * @param target a type
   * @param types the type utilities
   * @return true if some supertype of {@code type} that might be compared against {@code target}
   *     has type arguments
   */
  private static boolean hasGenericSupertype(TypeMirror type, TypeMirror target, Types types) {
    return hasGenericSupertype(type, target, types, new ArrayList<>());
  }

  /**
   * Returns true if some proper supertype of {@code type} has type arguments and might be compared
   * against {@code target}; see {@link #hasGenericSupertype(TypeMirror, TypeMirror, Types)}. Does
   * not inspect a supertype that is in {@code visited}, so that a supertype that is reachable along
   * several inheritance paths is inspected only once.
   *
   * @param type a type
   * @param target a type
   * @param types the type utilities
   * @param visited the supertypes that have already been inspected; this method adds to it
   * @return true if some supertype of {@code type} that might be compared against {@code target}
   *     has type arguments
   */
  private static boolean hasGenericSupertype(
      TypeMirror type, TypeMirror target, Types types, List<TypeMirror> visited) {
    for (TypeMirror supertype : types.directSupertypes(type)) {
      if (visited.stream().anyMatch(v -> types.isSameType(v, supertype))) {
        continue;
      }
      visited.add(supertype);
      if (supertype.getKind() == TypeKind.DECLARED
          && !((DeclaredType) supertype).getTypeArguments().isEmpty()
          && (target.getKind() != TypeKind.DECLARED
              || TypesUtils.isErasedSameType(supertype, target, types))) {
        return true;
      }
      if (hasGenericSupertype(supertype, target, types, visited)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Replaces the qualifiers of {@code javacLowerBound}, the lower bound of a wildcard, by those of
   * {@code projectedLowerBound}, without changing the Java type of {@code javacLowerBound}. The
   * Java type of {@code javacLowerBound} is a subtype of that of {@code projectedLowerBound}. If
   * their erasures differ, as for {@code Object} and {@code String} when {@code List<Object>} is
   * matched against {@code List<? super String>}, {@link #copyQualifiers} cannot copy the
   * qualifiers, so {@code javacLowerBound} gets the primary qualifiers of {@code
   * projectedLowerBound}, and each type nested in {@code javacLowerBound} keeps its default
   * qualifiers. The wildcard then keeps its Java shape, so that a client can assign to the binding
   * variable every value that its Java type permits.
   *
   * <p>A client can store a value of type {@code javacLowerBound} in the matched container, so
   * those qualifiers do not suffice if {@code javacLowerBound} with those qualifiers is not a
   * subtype of {@code projectedLowerBound}. If both are array types, this method then copies the
   * qualifiers of the component type in the same way: for {@code @Untainted Object[]} and {@code
   * String[]}, the lower bound is {@code @Untainted String[]}. Otherwise, this method returns
   * false. For example, {@code ArrayList<@Tainted String>} is not a subtype of {@code
   * List<@Untainted String>}.
   *
   * @param projectedLowerBound a lower bound whose qualifiers to copy
   * @param javacLowerBound the lower bound into which to copy the qualifiers; it must already have
   *     its default qualifiers; side-effected by this method
   * @param bindingVariable the binding variable whose type is being computed; its declaration
   *     determines which default qualifiers apply
   * @param f the annotated type factory
   * @return true if this method copied the qualifiers, false if it does not handle the two types
   */
  private static boolean copyQualifiersToLowerBound(
      AnnotatedTypeMirror projectedLowerBound,
      AnnotatedTypeMirror javacLowerBound,
      VariableElement bindingVariable,
      AnnotatedTypeFactory f) {
    TypeMirror projectedJavaType = projectedLowerBound.getUnderlyingType();
    TypeMirror javacJavaType = javacLowerBound.getUnderlyingType();
    if ((javacLowerBound.getKind() == TypeKind.DECLARED
            || javacLowerBound.getKind() == TypeKind.ARRAY)
        && (projectedLowerBound.getKind() == TypeKind.DECLARED
            || projectedLowerBound.getKind() == TypeKind.ARRAY)
        && !TypesUtils.isErasedSameType(projectedJavaType, javacJavaType, f.types)) {
      javacLowerBound.replaceAnnotations(projectedLowerBound.getPrimaryAnnotations());
      // `isSubtype` requires that every nested type, such as an array component type or a type
      // argument, has qualifiers.  The caller has already added the default qualifiers.
      if (f.getTypeHierarchy().isSubtype(javacLowerBound, projectedLowerBound)) {
        return true;
      }
      // The default qualifier of an array component type might not be a subtype of the qualifier of
      // the matched component type.  Use the latter qualifier instead.
      return javacLowerBound.getKind() == TypeKind.ARRAY
          && projectedLowerBound.getKind() == TypeKind.ARRAY
          && copyQualifiersToLowerBound(
              ((AnnotatedArrayType) projectedLowerBound).getComponentType(),
              ((AnnotatedArrayType) javacLowerBound).getComponentType(),
              bindingVariable,
              f)
          && f.getTypeHierarchy().isSubtype(javacLowerBound, projectedLowerBound);
    }
    return copyQualifiers(projectedLowerBound, javacLowerBound, bindingVariable, f);
  }

  /**
   * Returns true if, for each bound B of {@code supertype}, some bound of {@code subtype} has an
   * erasure that is a subtype of the erasure of B. The bounds of a type are as computed by {@link
   * #bounds}. If both types are arrays of reference types, this method compares their component
   * types instead, because the erasure of a component type can lose the bound that relates them.
   * Thus, V[] is a subtype of each array of a bound of V.
   *
   * @param subtype a type
   * @param supertype a type
   * @param types the type utilities
   * @return true if, for each bound of {@code supertype}, some bound of {@code subtype} is an
   *     erased subtype of it
   */
  private static boolean isErasedSubtypeOfEachBound(
      TypeMirror subtype, TypeMirror supertype, Types types) {
    // Arrays of reference types are covariant.  For V[] and Runnable[], where V is declared as
    // `V extends Number & Runnable`, the erasure of V[] is Number[], which is not a subtype of
    // Runnable[].
    if (subtype.getKind() == TypeKind.ARRAY && supertype.getKind() == TypeKind.ARRAY) {
      TypeMirror subComponent = ((ArrayType) subtype).getComponentType();
      TypeMirror superComponent = ((ArrayType) supertype).getComponentType();
      if (!subComponent.getKind().isPrimitive() && !superComponent.getKind().isPrimitive()) {
        return isErasedSubtypeOfEachBound(subComponent, superComponent, types);
      }
    }
    // The erasure of an intersection type is the erasure of its leftmost bound (JLS 4.6), so
    // `TypesUtils.isErasedSubtype` depends on the order of the bounds and ignores all but the
    // first.
    List<? extends TypeMirror> subtypeBounds = bounds(subtype);
    for (TypeMirror superBound : bounds(supertype)) {
      boolean found = false;
      for (TypeMirror subBound : subtypeBounds) {
        if (TypesUtils.isErasedSubtype(subBound, superBound, types)) {
          found = true;
          break;
        }
      }
      if (!found) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns the bounds of {@code type}: the bounds of an intersection type are the bounds of its
   * members; the bounds of a type variable are the bounds of its upper bound; the only bound of any
   * other type is the type itself.
   *
   * @param type a type
   * @return the bounds of {@code type}
   */
  private static List<? extends TypeMirror> bounds(TypeMirror type) {
    return switch (type.getKind()) {
      case INTERSECTION -> {
        List<TypeMirror> result = new ArrayList<>();
        for (TypeMirror member : ((IntersectionType) type).getBounds()) {
          result.addAll(bounds(member));
        }
        yield result;
      }
      case TYPEVAR -> bounds(((TypeVariable) type).getUpperBound());
      default -> List.of(type);
    };
  }

  // This method has no effect on the result of ((MethodSymbol) elt).getRawTypeAttributes().  That
  // is affected elsewhere.
  @Override
  public AnnotatedTypeMirror visitMethod(MethodTree tree, AnnotatedTypeFactory f) {
    ExecutableElement elt = TreeUtils.elementFromDeclaration(tree);

    AnnotatedExecutableType result =
        (AnnotatedExecutableType) f.toAnnotatedType(elt.asType(), false);
    result.setElement(elt);
    f.initializeAtm(result);

    // Make sure the return type field gets initialized... otherwise
    // some code throws NPE. This should be cleaned up.
    result.getReturnType();

    // TODO: Needed to visit parameter types, etc.
    // It would be nicer if this didn't decode the information from the Element and
    // instead also used the Tree. If this is implemented, then care needs to be taken to put
    // any alias declaration annotations in the correct place for return types that are arrays.
    // This would be similar to
    // org.checkerframework.framework.util.element.ElementAnnotationUtil.addDeclarationAnnotationsFromElement.
    ElementAnnotationApplier.apply(result, elt, f);
    return result;
  }

  /**
   * Returns the type of the lambda parameter, or null if paramElement is not a lambda parameter.
   *
   * @param f the annotated type factory
   * @param lambdaParam the type built from {@code paramElement}, which is javac's type for the
   *     parameter plus default qualifiers; used to check that the type derived from the lambda's
   *     function type is consistent with the type javac assigned
   * @param paramElement an element that might be a lambda parameter
   * @return the type of the lambda parameter, or null if paramElement is not a lambda parameter
   */
  private static @Nullable AnnotatedTypeMirror inferLambdaParamAnnotations(
      AnnotatedTypeFactory f, AnnotatedTypeMirror lambdaParam, Element paramElement) {
    if (paramElement.getKind() != ElementKind.PARAMETER
        || f.declarationFromElement(paramElement) == null
        || f.getPath(f.declarationFromElement(paramElement)) == null
        || f.getPath(f.declarationFromElement(paramElement)).getParentPath() == null) {

      return null;
    }
    Tree declaredInTree =
        f.getPath(f.declarationFromElement(paramElement)).getParentPath().getLeaf();
    if (declaredInTree instanceof LambdaExpressionTree lambdaDecl
        && TreeUtils.isImplicitlyTypedLambda(declaredInTree)) {
      int index = lambdaDecl.getParameters().indexOf(f.declarationFromElement(paramElement));
      // If an inference that is currently running has already determined this parameter's type,
      // use it.  (Otherwise, inference would start again.)
      AnnotatedTypeMirror funcTypeParam =
          f.getTypeArgumentInference().getLambdaParameterType((VariableElement) paramElement);
      if (funcTypeParam == null) {
        // No inference is running, or none that is running determined this parameter's type.  An
        // inference that has already finished may have.
        funcTypeParam = f.getRecordedLambdaParameterType((VariableElement) paramElement);
      }
      if (funcTypeParam == null) {
        AnnotatedExecutableType functionType = f.getFunctionTypeFromTree(lambdaDecl);
        funcTypeParam = functionType.getParameterTypes().get(index);
      }
      // During type argument inference, the type of the parameters is assumed to be the
      // same as the function parameter
      // (https://docs.oracle.com/javase/specs/jls/se25/html/jls-18.html#jls-18.2.1).  So if
      // the underlying types are not the same type, then assume the lambda parameter is the
      // same as the function type. (Use the erased types because the type arguments are not
      // substituted when the annotated type arguments are.)
      if (TypesUtils.isErasedSubtype(
          funcTypeParam.underlyingType, lambdaParam.underlyingType, f.types)) {
        return AnnotatedTypes.asSuper(f, funcTypeParam, lambdaParam);
      }
      return funcTypeParam;
    }
    return null;
  }
}
