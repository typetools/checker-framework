package org.checkerframework.framework.util;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Attribute;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Type;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.MonotonicNonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.CanonicalName;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.type.AsSuperVisitor;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.framework.type.SyntheticArrays;
import org.checkerframework.framework.util.TypeArgumentMapper.TypeParameterMapping;
import org.checkerframework.framework.util.typeinference8.InferenceResult;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.StringsP;

/**
 * Utility methods for operating on {@code AnnotatedTypeMirror}. This class mimics the class {@link
 * Types}.
 */
public final class AnnotatedTypes {
  /** Class cannot be instantiated. */
  private AnnotatedTypes() {
    throw new AssertionError("Class AnnotatedTypes cannot be instantiated.");
  }

  /** Implements {@code asSuper}. */
  private static @MonotonicNonNull AsSuperVisitor asSuperVisitor;

  /**
   * Copies annotations from {@code type} to a copy of {@code superType} where the type variables of
   * {@code superType} have been substituted. How the annotations are copied depends on the kinds of
   * AnnotatedTypeMirrors given. Generally, if {@code type} and {@code superType} are both declared
   * types, asSuper is called recursively on the direct supertypes (see {@link
   * AnnotatedTypeMirror#directSupertypes()}) of {@code type} until {@code type}'s erased Java type
   * is the same as {@code superType}'s erased super type. Then {@code type} is returned. For
   * compound types, asSuper is called recursively on components.
   *
   * <p>Preconditions:<br>
   * {@code superType} can have annotations, but they are ignored. <br>
   * {@code type} must not be an instance of AnnotatedNullType, because if {@code superType} is a
   * compound type, the annotations on the component types are undefined.<br>
   * The underlying type (i.e., the Java type) of {@code type} should be a subtype (or the same
   * type) of the underlying type of {@code superType}, except in these cases:
   *
   * <ul>
   *   <li>If {@code type} is a primitive, then the boxed type of {@code type} must be a subtype of
   *       {@code superType}.
   *   <li>If {@code superType} is a primitive, then {@code type} must be convertible to {@code
   *       superType}.
   *   <li>If {@code superType} is a type variable or wildcard without a lower bound, then {@code
   *       type} must be a subtype of the upper bound of {@code superType}. (This relaxed rule is
   *       used during type argument inference where the type variable or wildcard is the type
   *       argument that was inferred.)
   *   <li>If {@code superType} is a wildcard with a lower bound, then {@code type} must be a
   *       subtype of the lower bound of {@code superType}.
   * </ul>
   *
   * <p>Postconditions: {@code type} and {@code superType} are not modified.
   *
   * @param atypeFactory {@link AnnotatedTypeFactory}
   * @param type type from which to copy annotations
   * @param superType a type whose erased Java type is a supertype of {@code type}'s erased Java
   *     type
   * @return {@code superType} with annotations copied from {@code type} and type variables
   *     substituted from {@code type}
   */
  public static <T extends AnnotatedTypeMirror> T asSuper(
      AnnotatedTypeFactory atypeFactory, AnnotatedTypeMirror type, T superType) {
    if (asSuperVisitor == null || !asSuperVisitor.sameAnnotatedTypeFactory(atypeFactory)) {
      asSuperVisitor = new AsSuperVisitor(atypeFactory);
    }
    return asSuperVisitor.asSuper(type, superType);
  }

  /**
   * Calls asSuper and casts the result to the same type as the input supertype.
   *
   * @param <T> the type of supertype and return type
   * @param atypeFactory the type factory
   * @param subtype subtype to be transformed to supertype
   * @param supertype supertype that subtype is transformed to
   * @return subtype as an instance of supertype
   */
  public static <T extends AnnotatedTypeMirror> T castedAsSuper(
      AnnotatedTypeFactory atypeFactory, AnnotatedTypeMirror subtype, T supertype) {
    Types types = atypeFactory.getProcessingEnv().getTypeUtils();

    if (subtype.getKind() == TypeKind.NULL) {
      // Make a copy of the supertype so that if supertype is a composite type, the
      // returned type will be fully annotated.  (For example, if sub is @C null and super is
      // @A List<@B String>, then the returned type is @C List<@B String>.)
      @SuppressWarnings("unchecked")
      T copy = (T) supertype.deepCopy();
      copy.replaceAnnotations(subtype.getPrimaryAnnotations());
      return copy;
    }

    Elements elements = atypeFactory.getProcessingEnv().getElementUtils();
    if (supertype != null
        && isEnum(supertype)
        && isDeclarationOfJavaLangEnum(types, elements, supertype)) {
      // Don't return the asSuper result because it causes an infinite loop.
      @SuppressWarnings("unchecked")
      T result = (T) supertype.deepCopy();
      return result;
    }

    T asSuperType = asSuper(atypeFactory, subtype, supertype);

    fixUpRawTypes(subtype, asSuperType, supertype, types);
    return asSuperType;
  }

  /**
   * Sometimes we create type arguments for types that were raw. When we do an asSuper we lose these
   * arguments. If the converted type (i.e., the subtype as super) is missing type arguments AND
   * those type arguments should come from the original subtype's type arguments, then we copy the
   * original type arguments to the converted type. For example, suppose we have a type W that
   * "wasRaw": {@code ArrayList<? extends Object>}. When W is converted to type A, List, using
   * asSuper, it no longer has its type argument. But since the type argument to List should be the
   * same as that to ArrayList, we copy over the type argument of W to A. A becomes {@code List<?
   * extends Object>}.
   *
   * @param originalSubtype the subtype before being converted by asSuper
   * @param asSuperType the subtype after being converted by asSuper
   * @param supertype the supertype for which asSuperType should have the same underlying type
   * @param types the types utility
   */
  private static void fixUpRawTypes(
      AnnotatedTypeMirror originalSubtype,
      AnnotatedTypeMirror asSuperType,
      AnnotatedTypeMirror supertype,
      Types types) {
    if (asSuperType == null
        || asSuperType.getKind() != TypeKind.DECLARED
        || originalSubtype.getKind() != TypeKind.DECLARED) {
      return;
    }

    AnnotatedDeclaredType declaredAsSuper = (AnnotatedDeclaredType) asSuperType;
    AnnotatedDeclaredType declaredSubtype = (AnnotatedDeclaredType) originalSubtype;

    if (!declaredAsSuper.isUnderlyingTypeRaw()
        || !declaredAsSuper.getTypeArguments().isEmpty()
        || declaredSubtype.getTypeArguments().isEmpty()) {
      return;
    }

    Set<TypeParameterMapping> typeArgMap =
        TypeArgumentMapper.mapTypeArgumentIndices(
            (TypeElement) declaredSubtype.getUnderlyingType().asElement(),
            (TypeElement) declaredAsSuper.getUnderlyingType().asElement(),
            types);

    if (typeArgMap.size() != declaredSubtype.getTypeArguments().size()) {
      return;
    }

    List<TypeParameterMapping> orderedByDestination = new ArrayList<>(typeArgMap);
    orderedByDestination.sort(Comparator.comparingInt(TypeParameterMapping::supertypeIndex));

    if (typeArgMap.size() == ((AnnotatedDeclaredType) supertype).getTypeArguments().size()) {
      List<? extends AnnotatedTypeMirror> subTypeArgs = declaredSubtype.getTypeArguments();
      List<AnnotatedTypeMirror> newTypeArgs =
          CollectionsP.mapList(
              mapping -> subTypeArgs.get(mapping.subtypeIndex()).deepCopy(), orderedByDestination);
      declaredAsSuper.setTypeArguments(newTypeArgs);
    } else {
      declaredAsSuper.setTypeArguments(Collections.emptyList());
    }
  }

  /**
   * Returns the result of calling {@link #asSuper(AnnotatedTypeFactory, AnnotatedTypeMirror,
   * AnnotatedTypeMirror)} on {@code type} and {@code superType} or an enclosing type of {@code
   * type}.
   *
   * <p>If the underlying type of {@code type} is a subtype of the underlying type of {@code
   * superType}, then this method returns the result of calling {@code asSuper(atypeFactory, type,
   * superType)}.
   *
   * <p>If the underlying type of an enclosing type of {@code type} is a subtype of the underlying
   * type of {@code superType}, then this method returns the result of calling {@code
   * asSuper(atypeFactory, type.getEnclosingType(), superType)}.
   *
   * <p>Otherwise, this method returns null.
   *
   * @param types types utils
   * @param atypeFactory the type factory
   * @param type a type
   * @param superType a supertype of {@code type} or a supertype of an enclosing type of {@code
   *     type}
   * @return {@code type} or an enclosing type of {@code type} as {@code superType}, or null if
   *     neither {@code type} nor a type that encloses it is a subtype of {@code superType}
   */
  private static @Nullable AnnotatedTypeMirror asOuterSuper(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror type,
      AnnotatedTypeMirror superType) {
    if (type.getKind() == TypeKind.DECLARED) {
      AnnotatedDeclaredType dt = (AnnotatedDeclaredType) type;
      AnnotatedDeclaredType enclosingType = dt;
      while (enclosingType != null) {
        if (TypesUtils.isErasedSubtype(
            enclosingType.getUnderlyingType(), superType.getUnderlyingType(), types)) {
          dt = enclosingType;
          break;
        }
        enclosingType = enclosingType.getEnclosingType();
      }
      if (enclosingType == null) {
        return null;
      }
      return asSuper(atypeFactory, dt, superType);
    }
    return asSuper(atypeFactory, type, superType);
  }

  /**
   * Specialization of {@link #asMemberOf(Types, AnnotatedTypeFactory, AnnotatedTypeMirror,
   * Element)} with a more precise return type.
   *
   * @see #asMemberOf(Types, AnnotatedTypeFactory, AnnotatedTypeMirror, Element)
   * @param types the Types instance to use
   * @param atypeFactory the type factory to use
   * @param t the receiver type
   * @param elem the element that should be viewed as member of t
   * @return the type of elem as member of t
   */
  public static AnnotatedExecutableType asMemberOf(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror t,
      ExecutableElement elem) {
    return (AnnotatedExecutableType) asMemberOf(types, atypeFactory, t, (Element) elem);
  }

  /**
   * Specialization of {@link #asMemberOf(Types, AnnotatedTypeFactory, AnnotatedTypeMirror, Element,
   * AnnotatedTypeMirror)} with a more precise return type.
   *
   * @see #asMemberOf(Types, AnnotatedTypeFactory, AnnotatedTypeMirror, Element,
   *     AnnotatedTypeMirror)
   * @param types the Types instance to use
   * @param atypeFactory the type factory to use
   * @param t the receiver type
   * @param elem the element that should be viewed as member of t
   * @param type unsubstituted type of member
   * @return the type of {@code elem} as a member of {@code t}, with initial type {@code type}; can
   *     be an alias to {@code type}
   */
  public static AnnotatedExecutableType asMemberOf(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror t,
      ExecutableElement elem,
      AnnotatedExecutableType type) {
    return (AnnotatedExecutableType) asMemberOf(types, atypeFactory, t, (Element) elem, type);
  }

  /**
   * Returns the type of an element when that element is viewed as a member of, or otherwise
   * directly contained by, a given type.
   *
   * <p>For example, when viewed as a member of the parameterized type {@code Set<@NonNull String>},
   * the {@code Set.add} method is an {@code ExecutableType} whose parameter is of type
   * {@code @NonNull String}.
   *
   * <p>Before returning the result, this method adjusts it by calling {@link
   * AnnotatedTypeFactory#postAsMemberOf(AnnotatedTypeMirror, AnnotatedTypeMirror, Element)}.
   *
   * @param types the Types instance to use
   * @param atypeFactory the type factory to use
   * @param t the receiver type
   * @param elem the element that should be viewed as member of t
   * @return the type of elem as member of t
   */
  public static AnnotatedTypeMirror asMemberOf(
      Types types, AnnotatedTypeFactory atypeFactory, AnnotatedTypeMirror t, Element elem) {
    AnnotatedTypeMirror memberType = atypeFactory.getAnnotatedType(elem);
    return asMemberOf(types, atypeFactory, t, elem, memberType);
  }

  /**
   * Returns the type of an element when that element is viewed as a member of, or otherwise
   * directly contained by, a given type. An initial type for the member is provided, to allow for
   * earlier changes to the declared type of elem. For example, polymorphic qualifiers must be
   * substituted before type variables are substituted.
   *
   * @param types the Types instance to use
   * @param atypeFactory the type factory to use
   * @param t the receiver type
   * @param elem the element that should be viewed as member of t
   * @param elemType unsubstituted type of elem
   * @return the type of elem as member of t
   * @see #asMemberOf(Types, AnnotatedTypeFactory, AnnotatedTypeMirror, Element)
   */
  public static AnnotatedTypeMirror asMemberOf(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      @Nullable AnnotatedTypeMirror t,
      Element elem,
      AnnotatedTypeMirror elemType) {
    // asMemberOf is only for fields, variables, and methods!
    // Otherwise, simply use fromElement.
    switch (elem.getKind()) {
      case PACKAGE, INSTANCE_INIT, OTHER, STATIC_INIT, TYPE_PARAMETER -> {
        return elemType;
      }
      default -> {
        if (t == null || ElementUtils.isStatic(elem)) {
          return elemType;
        }
        AnnotatedTypeMirror res = asMemberOfImpl(types, atypeFactory, t, elem, elemType);
        atypeFactory.postAsMemberOf(res, t, elem);
        return res;
      }
    }
  }

  /**
   * Helper for {@link AnnotatedTypes#asMemberOf(Types, AnnotatedTypeFactory, AnnotatedTypeMirror,
   * Element)}.
   *
   * @param types the Types instance to use
   * @param atypeFactory the type factory to use
   * @param receiverType the receiver type
   * @param member the element that should be viewed as member of receiverType
   * @param memberType unsubstituted type of member
   * @return the type of member as a member of receiverType; can be an alias to memberType
   */
  private static AnnotatedTypeMirror asMemberOfImpl(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror receiverType,
      Element member,
      AnnotatedTypeMirror memberType) {
    switch (receiverType.getKind()) {
      case ARRAY -> {
        // Method references like String[]::clone should have a return type of String[]
        // rather than Object.
        if (SyntheticArrays.isArrayClone(receiverType, member)) {
          return SyntheticArrays.replaceReturnType(member, (AnnotatedArrayType) receiverType);
        }
        return memberType;
      }
      case TYPEVAR -> {
        return asMemberOf(
            types,
            atypeFactory,
            atypeFactory.applyCaptureConversion(
                ((AnnotatedTypeVariable) receiverType).getUpperBound()),
            member,
            memberType);
      }
      case WILDCARD -> {
        if (isTypeArgOfRawType(receiverType)) {
          return substituteTypeArgsFromRawTypes(atypeFactory, member, memberType);
        }
        return asMemberOf(
            types,
            atypeFactory,
            ((AnnotatedWildcardType) receiverType).getExtendsBound().deepCopy(),
            member,
            memberType);
      }
      case INTERSECTION -> {
        AnnotatedTypeMirror result = memberType;
        TypeMirror enclosingElementType = member.getEnclosingElement().asType();
        for (AnnotatedTypeMirror bound : ((AnnotatedIntersectionType) receiverType).getBounds()) {
          if (TypesUtils.isErasedSubtype(bound.getUnderlyingType(), enclosingElementType, types)) {
            if (isRawCall(bound, member, types, atypeFactory.getProcessingEnv())) {
              return memberType.getErased();
            }
            result =
                substituteTypeVariables(
                    types,
                    atypeFactory,
                    atypeFactory.applyCaptureConversion(bound),
                    member,
                    result);
          }
        }
        return result;
      }
      case UNION -> {
        return substituteTypeVariables(types, atypeFactory, receiverType, member, memberType);
      }
      case DECLARED -> {
        AnnotatedDeclaredType receiverTypeDT = (AnnotatedDeclaredType) receiverType;
        if (isRawCall(receiverTypeDT, member, types, atypeFactory.getProcessingEnv())) {
          return memberType.getErased();
        }
        return substituteTypeVariables(types, atypeFactory, receiverType, member, memberType);
      }
      default -> throw new BugInCF("asMemberOf called on unexpected type.%nt: %s", receiverType);
    }
  }

  /**
   * Returns true if the access to {@code member} through a receiver of type {@code receiver} is an
   * access on a raw type.
   *
   * @param receiver the type of the receiver of the access
   * @param member the method, constructor, or field being accessed
   * @param types the type utilities
   * @param env the processing environment
   * @return true if accessing {@code member} through {@code receiver} is an access on a raw type
   */
  private static boolean isRawCall(
      AnnotatedTypeMirror receiver, Element member, Types types, ProcessingEnvironment env) {
    // SupertypeFinder sets isUnderlyingTypeRaw() on the supertypes of a raw type, whose
    // underlying types still have their type arguments; TypesUtils.isRawCall cannot detect that
    // case, because it looks only at underlying types.
    if (receiver instanceof AnnotatedDeclaredType declaredReceiver
        && declaredReceiver.isUnderlyingTypeRaw()
        && !ElementUtils.isStatic(member)) {
      // The supertypes of a raw type are erased, so a member that `receiver` inherits is erased
      // just like a member that `receiver` declares.  A member inherited from a declaration in
      // which no type parameter is in scope keeps its type arguments, though (JLS 4.8).
      TypeElement declaringClass = ElementUtils.enclosingTypeElement(member);
      if (declaringClass != null
          && TypesUtils.isGenericOrEnclosedByGeneric(declaringClass)
          && TypesUtils.isErasedSubtype(
              receiver.getUnderlyingType(), declaringClass.asType(), types)) {
        return true;
      }
    }
    return TypesUtils.isRawCall(receiver.getUnderlyingType(), member, env);
  }

  /**
   * Substitutes type variables.
   *
   * @param types type utilities
   * @param atypeFactory the type factory
   * @param receiverType the type of the class that contains member (or a subtype of it)
   * @param member a type member, such as a method or field
   * @param memberType the type of {@code member}
   * @return {@code memberType}, substituted
   */
  private static AnnotatedTypeMirror substituteTypeVariables(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror receiverType,
      Element member,
      AnnotatedTypeMirror memberType) {

    // Basic Algorithm:
    // 1. Find the enclosingClassOfMember of the element
    // 2. Find the base type of enclosingClassOfMember (e.g. type of enclosingClassOfMember as
    //      supertype of passed type)
    // 3. Substitute for type variables if any exist
    TypeElement enclosingClassOfMember = ElementUtils.enclosingTypeElement(member);
    if (!TypesUtils.isGenericOrEnclosedByGeneric(enclosingClassOfMember)) {
      // No type variable is in scope in member's declaration, so there is nothing to substitute.
      // Testing this first avoids searching the supertypes of `receiverType` for a member of a
      // non-generic declaration, such as any member of Object.
      return memberType;
    }
    DeclaredType enclosingType = (DeclaredType) enclosingClassOfMember.asType();
    Map<TypeVariable, AnnotatedTypeMirror> mappings = new HashMap<>();

    // Per JLS 4.5.2, the type of an inherited member comes from the supertype that corresponds to
    // the class that declares it, so the type variables in scope in member's declaration are
    // instantiated by that supertype and by the types that enclose it.  Those are not always the
    // types that enclose `receiverType`: a class may extend an inner class of a class that does
    // not enclose it, as in `class Sub extends Gen<String>.Inner`.  Even when both are possible,
    // the supertype wins; see `Issue8168.java` in checker/tests/nullness.
    AnnotatedTypeMirror searchRoot =
        asOuterSuper(
            types,
            atypeFactory,
            receiverType,
            atypeFactory.getAnnotatedType(enclosingClassOfMember));
    if (searchRoot == null) {
      // `receiverType` is not a subtype of member's declaring class, so no supertype of it
      // instantiates the type variables that member's declaration uses.  Search `receiverType`
      // itself, which at least instantiates the type variables of the classes that enclose it.
      // Callers that view a constructor as a member of a type pass the type being constructed,
      // not the enclosing instance, so that the type variables of the constructor's own class
      // are instantiated; see `constructorFromUse` and `methodFromUse` in
      // `AnnotatedTypeFactory`.
      searchRoot = receiverType;
    }

    // Look for all enclosing types that have type variables
    // and collect type to be substituted for those type variables
    while (enclosingType != null) {
      TypeElement enclosingTypeElement = (TypeElement) enclosingType.asElement();
      addTypeVarMappings(types, atypeFactory, searchRoot, enclosingTypeElement, mappings);
      TypeMirror enclosingOfEnclosing = enclosingType.getEnclosingType();
      if (enclosingOfEnclosing != null && enclosingOfEnclosing.getKind() == TypeKind.DECLARED) {
        enclosingType = (DeclaredType) enclosingOfEnclosing;
      } else {
        enclosingType = null;
      }
    }

    if (!mappings.isEmpty()) {
      memberType = atypeFactory.getTypeVarSubstitutor().substitute(mappings, memberType);
    }

    return memberType;
  }

  private static void addTypeVarMappings(
      Types types,
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror t,
      TypeElement enclosingClassOfElem,
      Map<TypeVariable, AnnotatedTypeMirror> mappings) {
    if (enclosingClassOfElem.getTypeParameters().isEmpty()) {
      return;
    }
    AnnotatedDeclaredType enclosingType = atypeFactory.getAnnotatedType(enclosingClassOfElem);
    AnnotatedDeclaredType base =
        (AnnotatedDeclaredType) asOuterSuper(types, atypeFactory, t, enclosingType);
    if (base == null) {
      throw new BugInCF("Enclosing type not found: type: %s supertype: %s", t, enclosingType);
    }
    base = (AnnotatedDeclaredType) atypeFactory.applyCaptureConversion(base);

    List<AnnotatedTypeVariable> ownerParams =
        new ArrayList<>(enclosingType.getTypeArguments().size());
    for (AnnotatedTypeMirror typeParam : enclosingType.getTypeArguments()) {
      if (typeParam.getKind() != TypeKind.TYPEVAR) {
        throw new BugInCF(
            StringsP.joinLines(
                "Type arguments of a declaration should be type variables.",
                "  enclosingClassOfElem=" + enclosingClassOfElem,
                "  enclosingType=" + enclosingType,
                "  typeMirror=" + t));
      }
      ownerParams.add((AnnotatedTypeVariable) typeParam);
    }

    List<AnnotatedTypeMirror> baseParams = base.getTypeArguments();
    if (ownerParams.size() != baseParams.size() && !base.isUnderlyingTypeRaw()) {
      throw new BugInCF(
          StringsP.joinLines(
              "Unexpected number of parameters.",
              "enclosingType=" + enclosingType,
              "baseType=" + base));
    }
    if (!ownerParams.isEmpty() && baseParams.isEmpty() && base.isUnderlyingTypeRaw()) {
      // If base type was raw and the type arguments are missing, set them to the erased
      // type of the type variable (which is the erased type of the upper bound).
      baseParams = CollectionsP.mapList(AnnotatedTypeVariable::getErased, ownerParams);
    }

    for (int i = 0; i < ownerParams.size(); ++i) {
      mappings.put(ownerParams.get(i).getUnderlyingType(), baseParams.get(i).asUse());
    }
  }

  /**
   * Substitutes type arguments from raw types for type variables in {@code memberType}.
   *
   * @param atypeFactory the type factory
   * @param member the element with type {@code memberType}; used to obtain the enclosing type
   * @param memberType the type to side-effect
   * @return memberType, with type arguments substituted for type variables
   */
  private static AnnotatedTypeMirror substituteTypeArgsFromRawTypes(
      AnnotatedTypeFactory atypeFactory, Element member, AnnotatedTypeMirror memberType) {
    TypeElement enclosingClassOfMember = ElementUtils.enclosingTypeElement(member);
    Map<TypeVariable, AnnotatedTypeMirror> mappings = new HashMap<>();

    while (enclosingClassOfMember != null) {
      if (!enclosingClassOfMember.getTypeParameters().isEmpty()) {
        AnnotatedDeclaredType enclosingType = atypeFactory.getAnnotatedType(enclosingClassOfMember);
        AnnotatedDeclaredType erasedEnclosingType =
            atypeFactory.getAnnotatedType(enclosingClassOfMember);
        List<AnnotatedTypeMirror> typeArguments = enclosingType.getTypeArguments();
        for (int i = 0; i < typeArguments.size(); i++) {
          AnnotatedTypeMirror type = typeArguments.get(i);
          AnnotatedTypeMirror enclosedTypeArg = erasedEnclosingType.getTypeArguments().get(i);
          AnnotatedTypeVariable typeParameter = (AnnotatedTypeVariable) type;
          mappings.put(typeParameter.getUnderlyingType(), enclosedTypeArg);
        }
      }
      enclosingClassOfMember =
          ElementUtils.enclosingTypeElement(enclosingClassOfMember.getEnclosingElement());
    }

    if (!mappings.isEmpty()) {
      return atypeFactory.getTypeVarSubstitutor().substitute(mappings, memberType);
    }

    return memberType;
  }

  /**
   * Returns all the supertypes (direct or indirect) of the given declared type.
   *
   * @param type a declared type
   * @return all the supertypes of the given type
   */
  public static Set<AnnotatedDeclaredType> getSuperTypes(AnnotatedDeclaredType type) {

    Set<AnnotatedDeclaredType> supertypes = new LinkedHashSet<>();
    if (type == null) {
      return supertypes;
    }

    // Set up a stack containing the type mirror of subtype, which
    // is our starting point.
    Deque<AnnotatedDeclaredType> stack = new ArrayDeque<>();
    stack.push(type);

    while (!stack.isEmpty()) {
      AnnotatedDeclaredType current = stack.pop();

      // For each direct supertype of the current type, if it
      // hasn't already been visited, push it onto the stack and
      // add it to our supertypes set.
      for (AnnotatedDeclaredType supertype : current.directSupertypes()) {
        if (!supertypes.contains(supertype)) {
          stack.push(supertype);
          supertypes.add(supertype);
        }
      }
    }

    return Collections.unmodifiableSet(supertypes);
  }

  /**
   * Given a method, returns the methods that it overrides.
   *
   * @param method the overriding method
   * @return a map from types to methods that {@code method} overrides
   */
  public static Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods(
      Elements elements, AnnotatedTypeFactory atypeFactory, ExecutableElement method) {
    TypeElement elem = (TypeElement) method.getEnclosingElement();
    AnnotatedDeclaredType type = atypeFactory.getAnnotatedType(elem);
    Collection<AnnotatedDeclaredType> supertypes = getSuperTypes(type);
    return overriddenMethods(elements, method, supertypes);
  }

  /**
   * Given a method and all supertypes (recursively) of the method's enclosing class, returns the
   * methods that the method overrides.
   *
   * @param method the overriding method
   * @param supertypes the set of supertypes to check for methods that are overridden by {@code
   *     method}
   * @return a map from types to methods that {@code method} overrides
   */
  public static Map<AnnotatedDeclaredType, ExecutableElement> overriddenMethods(
      Elements elements, ExecutableElement method, Collection<AnnotatedDeclaredType> supertypes) {

    Map<AnnotatedDeclaredType, ExecutableElement> overrides = new LinkedHashMap<>();

    for (AnnotatedDeclaredType supertype : supertypes) {
      TypeElement superElement = (TypeElement) supertype.getUnderlyingType().asElement();
      assert superElement != null;
      // For all method in the supertype, add it to the set if
      // it overrides the given method.
      for (ExecutableElement supermethod :
          ElementFilter.methodsIn(superElement.getEnclosedElements())) {
        if (elements.overrides(method, supermethod, superElement)) {
          overrides.put(supertype, supermethod);
          break;
        }
      }
    }

    return Collections.unmodifiableMap(overrides);
  }

  /**
   * A pair of an empty map and false. Used in {@link #findTypeArguments(AnnotatedTypeFactory,
   * ExpressionTree, ExecutableElement, AnnotatedExecutableType, boolean)}.
   */
  private static final TypeArguments emptyFalsePair =
      new TypeArguments(Collections.emptyMap(), false, false);

  /**
   * Given a method or constructor invocation, returns a mapping of the type variables to their type
   * arguments, if any exist.
   *
   * <p>It uses the method or constructor invocation type arguments if they were specified and
   * otherwise it infers them based on the passed arguments or the return type context, according to
   * JLS 15.12.2.
   *
   * @param atypeFactory the annotated type factory
   * @param expr the method or constructor invocation tree; the passed argument has to be a subtype
   *     of MethodInvocationTree or NewClassTree
   * @param elt the element corresponding to the tree
   * @param preType the (partially annotated) type corresponding to the tree - the result of
   *     AnnotatedTypes.asMemberOf with the receiver and elt
   * @param inferTypeArgs true if the type arguments should be inferred
   * @return the mapping of type variables to type arguments for this method or constructor
   *     invocation, and whether unchecked conversion was required to infer the type arguments, and
   *     whether type argument inference crashed
   */
  public static TypeArguments findTypeArguments(
      AnnotatedTypeFactory atypeFactory,
      ExpressionTree expr,
      ExecutableElement elt,
      AnnotatedExecutableType preType,
      boolean inferTypeArgs) {

    if (!(expr instanceof MemberReferenceTree)
        && elt.getTypeParameters().isEmpty()
        && !TreeUtils.isDiamondTree(expr)) {
      return emptyFalsePair;
    }

    List<? extends Tree> targs;
    if (expr instanceof MethodInvocationTree mit) {
      targs = mit.getTypeArguments();
    } else if (expr instanceof NewClassTree nct) {
      targs = nct.getTypeArguments();
    } else if (expr instanceof MemberReferenceTree memRef) {
      targs = memRef.getTypeArguments();
      if (inferTypeArgs && TreeUtils.needsTypeArgInference(memRef)) {
        InferenceResult inferenceResult =
            atypeFactory.getTypeArgumentInference().inferTypeArgs(atypeFactory, expr, preType);
        Map<TypeVariable, AnnotatedTypeMirror> typeArguments =
            inferenceResult.getTypeArgumentsForExpression(expr);
        if (targs != null && !targs.isEmpty()) {
          // For a raw ReferenceType, as in `List::<String>m`, inference infers only the type
          // arguments of ReferenceType.  The method's type arguments are explicit.
          typeArguments = new HashMap<>(typeArguments);
          typeArguments.putAll(explicitTypeArguments(atypeFactory, preType, targs));
        }
        return new TypeArguments(
            typeArguments,
            inferenceResult.needsUncheckedConversion(expr),
            inferenceResult.inferenceCrashed());
      }
      if (targs == null) {
        return emptyFalsePair;
      }
    } else {
      // This case should never happen.
      throw new BugInCF("AnnotatedTypes.findTypeArguments: unexpected tree: " + expr);
    }

    if (preType.getReceiverType() != null) {
      DeclaredType receiverTypeMirror = preType.getReceiverType().getUnderlyingType();
      if (TypesUtils.isRaw(receiverTypeMirror)
          && elt.getEnclosingElement().equals(receiverTypeMirror.asElement())) {
        return emptyFalsePair;
      }
    }

    // Has the user supplied type arguments?
    if (!targs.isEmpty() && !TreeUtils.isDiamondTree(expr)) {
      List<? extends AnnotatedTypeVariable> tvars = preType.getTypeVariables();
      if (tvars.isEmpty()) {
        // This happens when the method is invoked with a raw receiver.
        return emptyFalsePair;
      }

      return new TypeArguments(explicitTypeArguments(atypeFactory, preType, targs), false, false);
    } else {
      if (inferTypeArgs) {
        InferenceResult inferenceResult =
            atypeFactory.getTypeArgumentInference().inferTypeArgs(atypeFactory, expr, preType);
        return new TypeArguments(
            inferenceResult.getTypeArgumentsForExpression(expr),
            inferenceResult.needsUncheckedConversion(expr),
            inferenceResult.inferenceCrashed());
      } else {
        return emptyFalsePair;
      }
    }
  }

  /**
   * Returns a mapping from the type variables of {@code methodType} to the explicit type arguments
   * {@code targs}.
   *
   * @param atypeFactory the annotated type factory
   * @param methodType the type of the method or constructor whose type arguments are {@code targs}
   * @param targs the explicit type arguments, one per type variable of {@code methodType}
   * @return a mapping from the type variables of {@code methodType} to the explicit type arguments
   */
  private static Map<TypeVariable, AnnotatedTypeMirror> explicitTypeArguments(
      AnnotatedTypeFactory atypeFactory,
      AnnotatedExecutableType methodType,
      List<? extends Tree> targs) {
    List<? extends AnnotatedTypeVariable> tvars = methodType.getTypeVariables();
    Map<TypeVariable, AnnotatedTypeMirror> typeArguments = new HashMap<>();
    for (int i = 0; i < tvars.size(); ++i) {
      AnnotatedTypeVariable typeVar = tvars.get(i);
      AnnotatedTypeMirror typeArg = atypeFactory.getAnnotatedTypeFromTypeTree(targs.get(i));
      // TODO: the call to getTypeParameterDeclaration shouldn't be necessary - typeVar
      // already should be a declaration.
      typeArguments.put(typeVar.getUnderlyingType(), typeArg);
    }
    return typeArguments;
  }

  /**
   * Class representing type arguments for a method, constructor, or method reference expression.
   *
   * @param typeArguments a mapping from {@link TypeVariable} to its annotated type argument
   * @param uncheckedConversion true if unchecked conversion was needed for inference
   * @param inferenceCrash true if type argument inference crashed
   */
  public record TypeArguments(
      Map<TypeVariable, AnnotatedTypeMirror> typeArguments,
      boolean uncheckedConversion,
      boolean inferenceCrash) {}

  /**
   * Returns the lub of two annotated types.
   *
   * @param atypeFactory the type factory
   * @param type1 a type
   * @param type2 another type
   * @return the lub of {@code type1} and {@code type2}
   */
  public static AnnotatedTypeMirror leastUpperBound(
      AnnotatedTypeFactory atypeFactory, AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    TypeMirror lub =
        TypesUtils.leastUpperBound(
            type1.getUnderlyingType(), type2.getUnderlyingType(), atypeFactory.getProcessingEnv());
    return leastUpperBound(atypeFactory, type1, type2, lub);
  }

  /**
   * Returns the lub of two annotated types; the lub's underlying type is {@code lubTypeMirror}.
   *
   * @param atypeFactory a type factory
   * @param type1 annotated type whose underlying type must be a subtype of or convertible to
   *     lubTypeMirror
   * @param type2 annotated type whose underlying type must be a subtype of or convertible to
   *     lubTypeMirror
   * @param lubTypeMirror underlying type of the returned lub
   * @return the lub of type1 and type2 with underlying type lubTypeMirror
   */
  public static AnnotatedTypeMirror leastUpperBound(
      AnnotatedTypeFactory atypeFactory,
      AnnotatedTypeMirror type1,
      AnnotatedTypeMirror type2,
      TypeMirror lubTypeMirror) {
    return new AtmLubVisitor(atypeFactory).lub(type1, type2, lubTypeMirror);
  }

  /**
   * Returns the "annotated greatest lower bound" of {@code type1} and {@code type2}.
   *
   * <p>Suppose that there is an expression e with annotated type T. The underlying type of T must
   * be the same as javac's type for e. (This is a requirement of the Checker Framework.) As a
   * corollary, when computing a glb of atype1 and atype2, it is required that
   * underlyingType(cfGLB(atype1, atype2)) == javacGLB(underlyingType(atype1),
   * underlyingType(atype2)). Because of this requirement, the return value of this method (the
   * "annotated GLB") might not be a subtype of one of the types.
   *
   * <p>The "annotated greatest lower bound" is defined as follows:
   *
   * <ol>
   *   <li>If the underlying types of {@code type1} and {@code type2} are the same, then return a
   *       copy of {@code type1} whose primary annotations are the greatest lower bound of the
   *       primary annotations on {@code type1} and {@code type2}.
   *   <li>If the underlying type of {@code type1} is a subtype of the underlying type of {@code
   *       type2}, then return a copy of {@code type1} whose primary annotations are the greatest
   *       lower bound of the primary annotations on {@code type1} and {@code type2}.
   *   <li>If the underlying type of {@code type1} is a supertype of the underlying type of {@code
   *       type2}, then return a copy of {@code type2} whose primary annotations are the greatest
   *       lower bound of the primary annotations on {@code type1} and {@code type2}.
   *   <li>If javac's glb of the underlying types is computed by replacing each captured type
   *       variable by its lower bound, then return the annotated glb of the types with those
   *       replacements.
   *   <li>If the underlying types of {@code type1} and {@code type2} are not in a subtyping
   *       relationship, then return an annotated intersection type whose bounds are {@code type1}
   *       and {@code type2}.
   * </ol>
   *
   * @param atypeFactory the AnnotatedTypeFactory
   * @param type1 annotated type
   * @param type2 annotated type
   * @return the annotated glb of type1 and type2
   */
  public static AnnotatedTypeMirror annotatedGLB(
      AnnotatedTypeFactory atypeFactory, AnnotatedTypeMirror type1, AnnotatedTypeMirror type2) {
    TypeMirror tm1 = type1.getUnderlyingType();
    TypeMirror tm2 = type2.getUnderlyingType();
    TypeMirror glbJava = TypesUtils.greatestLowerBound(tm1, tm2, atypeFactory.getProcessingEnv());
    if (glbJava.getKind() == TypeKind.ERROR) {
      if (type1.getKind() == TypeKind.TYPEVAR) {
        return type1;
      }
      if (type2.getKind() == TypeKind.TYPEVAR) {
        return type2;
      }
      // I think the only way error happens is when one of the types is a typevarible, but
      // just in case, just return type1.
      return type1;
    }
    Types types = atypeFactory.types;
    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();
    if (types.isSubtype(tm1, tm2)) {
      return glbSubtype(qualHierarchy, type1, type2);
    } else if (types.isSubtype(tm2, tm1)) {
      return glbSubtype(qualHierarchy, type2, type1);
    }

    if (types.isSameType(tm1, glbJava)) {
      return glbSubtype(qualHierarchy, type1, type2);
    } else if (types.isSameType(tm2, glbJava)) {
      return glbSubtype(qualHierarchy, type2, type1);
    }

    if (glbJava.getKind() != TypeKind.INTERSECTION) {
      // When javac's glb would contain more than one class type, javac retries with each captured
      // type variable replaced by its lower bound.  See
      // com.sun.tools.javac.code.Types#glbFlattened.
      boolean replace1 = hasCapturedLowerBound(type1);
      boolean replace2 = hasCapturedLowerBound(type2);
      if (replace1 || replace2) {
        return annotatedGLB(
            atypeFactory,
            replace1 ? ((AnnotatedTypeVariable) type1).getLowerBound() : type1,
            replace2 ? ((AnnotatedTypeVariable) type2).getLowerBound() : type2);
      }
      // If one type isn't a subtype of the other, then GLB must be an intersection.
      throw new BugInCF(
          "AnnotatedTypes#annotatedGLB: expected intersection, got [%s] %s. "
              + "type1: %s, type2: %s",
          glbJava.getKind(), glbJava, type1, type2);
    }
    AnnotationMirrorSet set1 = findEffectiveLowerBoundAnnotations(qualHierarchy, type1);
    AnnotationMirrorSet set2 = findEffectiveLowerBoundAnnotations(qualHierarchy, type2);
    Set<? extends AnnotationMirror> glbAnno =
        qualHierarchy.greatestLowerBoundsShallow(set1, tm1, set2, tm2);

    AnnotatedIntersectionType glb =
        (AnnotatedIntersectionType) AnnotatedTypeMirror.createType(glbJava, atypeFactory, false);

    List<AnnotatedTypeMirror> newBounds = new ArrayList<>(2);
    for (AnnotatedTypeMirror bound : glb.getBounds()) {
      if (types.isSameType(bound.getUnderlyingType(), tm1)) {
        newBounds.add(type1.deepCopy());
      } else if (types.isSameType(bound.getUnderlyingType(), tm2)) {
        newBounds.add(type2.deepCopy());
      } else if (type1.getKind() == TypeKind.INTERSECTION) {
        AnnotatedIntersectionType intertype1 = (AnnotatedIntersectionType) type1;
        for (AnnotatedTypeMirror otherBound : intertype1.getBounds()) {
          if (types.isSameType(bound.getUnderlyingType(), otherBound.getUnderlyingType())) {
            newBounds.add(otherBound.deepCopy());
          }
        }
      } else if (type2.getKind() == TypeKind.INTERSECTION) {
        AnnotatedIntersectionType intertype2 = (AnnotatedIntersectionType) type2;
        for (AnnotatedTypeMirror otherBound : intertype2.getBounds()) {
          if (types.isSameType(bound.getUnderlyingType(), otherBound.getUnderlyingType())) {
            newBounds.add(otherBound.deepCopy());
          }
        }
      } else {
        throw new BugInCF(
            "Neither %s nor %s is one of the intersection bounds in %s. Bound: %s",
            type1, type2, bound, glb);
      }
    }

    glb.setBounds(newBounds);
    glb.addAnnotations(glbAnno);
    return glb;
  }

  /**
   * Returns true if {@code type} is a captured type variable whose lower bound is not the null
   * type.
   *
   * @param type an annotated type
   * @return true if {@code type} is a captured type variable with a lower bound
   */
  private static boolean hasCapturedLowerBound(AnnotatedTypeMirror type) {
    return type.getKind() == TypeKind.TYPEVAR
        && TypesUtils.isCapturedTypeVariable(type.getUnderlyingType())
        && ((AnnotatedTypeVariable) type).getLowerBound().getKind() != TypeKind.NULL;
  }

  /**
   * Returns the annotated greatest lower bound of {@code subtype} and {@code supertype}, where the
   * underlying Java type of {@code subtype} is a subtype of the underlying Java type of {@code
   * supertype}.
   *
   * <p>This handles cases 1, 2, and 3 mentioned in the Javadoc of {@link
   * #annotatedGLB(AnnotatedTypeFactory, AnnotatedTypeMirror, AnnotatedTypeMirror)}.
   *
   * @param qualHierarchy the qualifier hierarchy
   * @param subtype annotated type whose underlying type is a subtype of {@code supertype}
   * @param supertype annotated type whose underlying type is a supertype of {@code subtype}
   * @return the annotated greatest lower bound of {@code subtype} and {@code supertype}
   */
  private static AnnotatedTypeMirror glbSubtype(
      QualifierHierarchy qualHierarchy,
      AnnotatedTypeMirror subtype,
      AnnotatedTypeMirror supertype) {
    AnnotatedTypeMirror glb = subtype.deepCopy();
    glb.clearPrimaryAnnotations();

    TypeMirror subTM = subtype.getUnderlyingType();
    TypeMirror superTM = supertype.getUnderlyingType();
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror subAnno = subtype.getPrimaryAnnotationInHierarchy(top);
      AnnotationMirror superAnno = supertype.getPrimaryAnnotationInHierarchy(top);
      if (subAnno != null && superAnno != null) {
        glb.addAnnotation(
            qualHierarchy.greatestLowerBoundShallow(subAnno, subTM, superAnno, superTM));
      } else if (subAnno == null && superAnno == null) {
        if (subtype.getKind() != TypeKind.TYPEVAR || supertype.getKind() != TypeKind.TYPEVAR) {
          throw new BugInCF(
              "Missing primary annotations: subtype: %s, supertype: %s", subtype, supertype);
        }
      } else if (subAnno == null) {
        if (subtype.getKind() != TypeKind.TYPEVAR) {
          throw new BugInCF("Missing primary annotations: subtype: %s", subtype);
        }
        AnnotationMirrorSet lb = findEffectiveLowerBoundAnnotations(qualHierarchy, subtype);
        AnnotationMirror lbAnno = qualHierarchy.findAnnotationInHierarchy(lb, top);
        if (lbAnno != null && !qualHierarchy.isSubtypeShallow(lbAnno, subTM, superAnno, superTM)) {
          // The superAnno is lower than the lower bound annotation, so add it.
          glb.addAnnotation(superAnno);
        } // else don't add any annotation.
      } else { // superAnno == null && subAnno != null
        if (supertype.getKind() != TypeKind.TYPEVAR) {
          throw new BugInCF("Missing primary annotations: supertype: %s", supertype);
        }

        // The supertype is a type variable with no primary annotation, so it stands for the
        // range of its bounds.  Its greatest possible annotation is its effective upper bound
        // annotation, so the result is the greatest lower bound of that and subAnno.  (The two
        // are not necessarily comparable; the underlying Java types are in a subtyping
        // relationship, but their annotations need not be.)
        AnnotationMirrorSet ub = findEffectiveAnnotations(qualHierarchy, supertype);
        AnnotationMirror superUBAnno = qualHierarchy.findAnnotationInHierarchy(ub, top);
        if (superUBAnno == null) {
          glb.addAnnotation(subAnno);
        } else {
          glb.addAnnotation(
              qualHierarchy.greatestLowerBoundShallow(subAnno, subTM, superUBAnno, superTM));
        }
      }
    }
    return glb;
  }

  /**
   * Returns the parameter types of {@code methodType}, the declared type of a method or
   * constructor, that correspond to the arguments that the CFG passes in a call to it.
   *
   * <p>Usually, the result is the parameter types of {@code methodType}, because the CFG passes the
   * trailing arguments of a call in variable-arity mode as a single array. For a signature
   * polymorphic method (JLS 15.12.3), such as {@code MethodHandle.invokeExact}, each argument
   * corresponds to its own parameter, and the result consists of {@code numArgs} distinct copies of
   * the component type of the declared varargs parameter.
   *
   * @param methodType the declared type of a method or constructor
   * @param numArgs the number of arguments that the CFG passes in a call to the method or
   *     constructor
   * @return the parameter types of {@code methodType} that correspond to the arguments that the CFG
   *     passes in a call to it
   */
  public static List<AnnotatedTypeMirror> parameterTypesForCfgArguments(
      AnnotatedExecutableType methodType, int numArgs) {
    List<AnnotatedTypeMirror> paramTypes = methodType.getParameterTypes();
    if (ElementUtils.isSignaturePolymorphic(methodType.getElement())) {
      return expandVarargsParameters(paramTypes, numArgs);
    }
    return paramTypes;
  }

  /**
   * Returns the method parameters for the invoked method (or constructor), with the same number of
   * arguments as passed to the invocation tree.
   *
   * @param atypeFactory the type factory; unused
   * @param method the method or constructor's type
   * @param args the arguments to the method or constructor invocation
   * @param invok the method or constructor invocation
   * @return a list of the types that the invocation arguments need to be subtypes of; has the same
   *     length as {@code args}
   * @deprecated use {@link #adaptParameters(AnnotatedExecutableType, List, Tree)}
   */
  @Deprecated // 2026-12-05
  public static List<AnnotatedTypeMirror> adaptParameters(
      AnnotatedTypeFactory atypeFactory,
      AnnotatedExecutableType method,
      List<? extends ExpressionTree> args,
      Tree invok) {
    return adaptParameters(method, args, invok);
  }

  /**
   * Returns the method parameters for the invoked method (or constructor), with the same number of
   * arguments as passed to the invocation tree.
   *
   * <p>This expands the parameters if javac applies the method in variable-arity mode, and it omits
   * the enclosing-instance parameter if the call creates an anonymous class with an explicit
   * enclosing expression, as in {@code outer.new Inner(...) {...}} (see {@link
   * TreeUtils#parametersForArguments}). If the call is neither of these, then the parameters are
   * returned unchanged. For example, String.format is declared to take {@code (String, Object...)}.
   * Given {@code String.format(a, b, c, d)}, this returns (String, Object, Object, Object). Given
   * {@code String.format(a, new int[0])}, this returns (String, Object), because {@code int[]} is
   * not a subtype of {@code Object[]}.
   *
   * @param method the method or constructor's type
   * @param args the arguments to the method or constructor invocation
   * @param invok the method or constructor invocation
   * @return a list of the types that the invocation arguments need to be subtypes of; has the same
   *     length as {@code args}
   */
  public static List<AnnotatedTypeMirror> adaptParameters(
      AnnotatedExecutableType method, List<? extends ExpressionTree> args, Tree invok) {
    List<AnnotatedTypeMirror> parameters =
        TreeUtils.parametersForArguments(method.getElement(), invok, method.getParameterTypes());
    if (!TreeUtils.isVarargsCall(invok)) {
      return parameters;
    }
    // In variable-arity mode, each argument at or after the position of the varargs parameter
    // corresponds to the component type of the varargs parameter, even an argument that is an
    // array.
    return expandVarargsParameters(parameters, args.size());
  }

  /**
   * Returns a new list that contains the elements of {@code params}, except that the last element
   * (the varargs parameter) is replaced by a copy of its component type for each of the {@code
   * numArgs} arguments beyond the fixed ones. There might be no such argument. This method does not
   * modify {@code params}.
   *
   * @param params the declared parameter types of a varargs method that is applied in
   *     variable-arity mode or that is signature polymorphic; its last element is the varargs
   *     parameter
   * @param numArgs the number of arguments to which the method is applied
   * @return the parameter types that the {@code numArgs} arguments correspond to
   * @throws BugInCF if the last element of {@code params} is not an array type, or {@code numArgs}
   *     is less than the number of fixed parameters
   */
  public static List<AnnotatedTypeMirror> expandVarargsParameters(
      List<AnnotatedTypeMirror> params, int numArgs) {
    int numFixed = params.size() - 1;
    // javac applies a method in variable-arity mode only if it has a varargs parameter and at least
    // one argument for each fixed parameter (JLS 15.12.2.4).
    if (numFixed < 0
        || numArgs < numFixed
        || !(params.get(numFixed) instanceof AnnotatedArrayType varargs)) {
      throw new BugInCF(
          "expandVarargsParameters: %d arguments cannot be passed in variable-arity mode to %s",
          numArgs, params);
    }
    List<AnnotatedTypeMirror> result = new ArrayList<>(numArgs);
    result.addAll(params.subList(0, numFixed));
    AnnotatedTypeMirror component = varargs.getComponentType();
    // Use a distinct copy for each argument, because clients such as the PolyCollector in
    // AbstractQualifierPolymorphism visit each type only once, as determined by object identity.
    while (result.size() < numArgs) {
      result.add(component.deepCopy());
    }
    return result;
  }

  /**
   * Given an AnnotatedExecutableType of a method or constructor declaration, returns the parameter
   * type expected at the {@code index}th position (unwrapping varargs if necessary).
   *
   * @param methodType the type of a method or constructor containing the parameter to return
   * @param index position of the parameter type to return
   * @return the type of the parameter in the index position. If that parameter is a varargs
   *     parameter, return the component type of the varargs and NOT the array type.
   */
  public static AnnotatedTypeMirror getAnnotatedTypeMirrorOfParameter(
      AnnotatedExecutableType methodType, int index) {
    return getAnnotatedTypeMirrorOfParameter(methodType, methodType.getParameterTypes(), index);
  }

  /**
   * Given the type of the method or constructor invoked by {@code invocation}, returns the
   * parameter type expected for the {@code index}th argument of {@code invocation} (unwrapping
   * varargs if necessary). Unlike {@link
   * #getAnnotatedTypeMirrorOfParameter(AnnotatedExecutableType, int)}, this skips any parameter
   * that does not correspond to an argument; see {@link TreeUtils#parametersForArguments}.
   *
   * @param methodType the type of the method or constructor invoked by {@code invocation}
   * @param invocation a method or constructor invocation
   * @param index the position of an argument of {@code invocation}
   * @return the type of the parameter for the argument in the index position. If that parameter is
   *     a varargs parameter, return the component type of the varargs and NOT the array type.
   */
  public static AnnotatedTypeMirror getAnnotatedTypeMirrorOfParameter(
      AnnotatedExecutableType methodType, Tree invocation, int index) {
    return getAnnotatedTypeMirrorOfParameter(
        methodType,
        TreeUtils.parametersForArguments(
            methodType.getElement(), invocation, methodType.getParameterTypes()),
        index);
  }

  /**
   * Returns the parameter type expected at the {@code index}th position of {@code parameterTypes}
   * (unwrapping varargs if necessary).
   *
   * @param methodType the type of a method or constructor
   * @param parameterTypes the types of the parameters of {@code methodType}, possibly without some
   *     leading parameters that do not correspond to arguments
   * @param index position of the parameter type to return
   * @return the type of the parameter in the index position. If that parameter is a varargs
   *     parameter, return the component type of the varargs and NOT the array type.
   */
  private static AnnotatedTypeMirror getAnnotatedTypeMirrorOfParameter(
      AnnotatedExecutableType methodType, List<AnnotatedTypeMirror> parameterTypes, int index) {
    boolean hasVarargs = methodType.getElement().isVarArgs();

    int lastIndex = parameterTypes.size() - 1;
    AnnotatedTypeMirror lastType = parameterTypes.get(lastIndex);
    boolean parameterBeforeVarargs = index < lastIndex;
    if (!parameterBeforeVarargs && lastType instanceof AnnotatedArrayType arrayType) {
      if (hasVarargs) {
        return arrayType.getComponentType();
      }
    }
    return parameterTypes.get(index);
  }

  /**
   * Returns the depth of the array type of the provided array.
   *
   * @param arrayType the type of the array
   * @return the depth of the provided array
   */
  public static int getArrayDepth(AnnotatedArrayType arrayType) {
    int counter = 0;
    AnnotatedTypeMirror componentType = arrayType;
    while (componentType.getKind() == TypeKind.ARRAY) {
      counter++;
      componentType = ((AnnotatedArrayType) componentType).getComponentType();
    }
    return counter;
  }

  /**
   * Returns the innermost component type of {@code type}, which is also called the "element type"
   * of {@code type}. Returns {@code type} itself if {@code type} is not an array type.
   *
   * @param type a type
   * @return the innermost component type of {@code type}, or {@code type} if it is not an array
   *     type
   */
  public static AnnotatedTypeMirror innermostComponentType(AnnotatedTypeMirror type) {
    AnnotatedTypeMirror componentType = type;
    while (componentType.getKind() == TypeKind.ARRAY) {
      componentType = ((AnnotatedArrayType) componentType).getComponentType();
    }
    return componentType;
  }

  /**
   * Returns true if type contains the given modifier, also recursively in type arguments and
   * arrays. This method might be easier to implement directly as an instance method in
   * AnnotatedTypeMirror; it corresponds to a "deep" version of {@link
   * AnnotatedTypeMirror#hasPrimaryAnnotation(AnnotationMirror)}.
   *
   * @param type the type to search
   * @param modifier the modifier to search for
   * @return true if the type contains the modifier
   */
  public static boolean containsModifier(AnnotatedTypeMirror type, AnnotationMirror modifier) {
    return containsModifierImpl(type, modifier, new ArrayList<>());
  }

  /*
   * For type variables we might hit the same type again. We keep a list of visited types.
   */
  private static boolean containsModifierImpl(
      AnnotatedTypeMirror type, AnnotationMirror modifier, List<AnnotatedTypeMirror> visited) {
    boolean found = type.hasPrimaryAnnotation(modifier);
    boolean vis = visited.contains(type);
    visited.add(type);

    if (!found && !vis) {
      TypeKind kind = type.getKind();
      if (kind == TypeKind.DECLARED) {
        AnnotatedDeclaredType declaredType = (AnnotatedDeclaredType) type;
        for (AnnotatedTypeMirror typeMirror : declaredType.getTypeArguments()) {
          found |= containsModifierImpl(typeMirror, modifier, visited);
          if (found) {
            break;
          }
        }
      } else if (kind == TypeKind.ARRAY) {
        AnnotatedArrayType arrayType = (AnnotatedArrayType) type;
        found = containsModifierImpl(arrayType.getComponentType(), modifier, visited);
      } else if (kind == TypeKind.TYPEVAR) {
        AnnotatedTypeVariable atv = (AnnotatedTypeVariable) type;
        AnnotatedTypeMirror upperBound = atv.getUpperBound();
        if (upperBound != null) {
          found = containsModifierImpl(upperBound, modifier, visited);
        }
        if (!found && atv.getLowerBound() != null) {
          found = containsModifierImpl(atv.getLowerBound(), modifier, visited);
        }
      } else if (kind == TypeKind.WILDCARD) {
        AnnotatedWildcardType awc = (AnnotatedWildcardType) type;
        AnnotatedTypeMirror extendsBound = awc.getExtendsBound();
        if (extendsBound != null) {
          found = containsModifierImpl(extendsBound, modifier, visited);
        }
        if (!found && awc.getSuperBound() != null) {
          found = containsModifierImpl(awc.getSuperBound(), modifier, visited);
        }
      }
    }

    return found;
  }

  /** java.lang.annotation.Annotation.class canonical name. */
  private static final @CanonicalName String annotationClassName =
      java.lang.annotation.Annotation.class.getCanonicalName();

  /**
   * Returns true if the underlying type of this atm is a java.lang.annotation.Annotation.
   *
   * @return true if the underlying type of this atm is a java.lang.annotation.Annotation
   */
  public static boolean isJavaLangAnnotation(AnnotatedTypeMirror atm) {
    return TypesUtils.isDeclaredOfName(atm.getUnderlyingType(), annotationClassName);
  }

  /**
   * Returns true if atm is an Annotation interface, i.e., an implementation of
   * java.lang.annotation.Annotation. Given {@code @interface MyAnno}, a call to {@code
   * implementsAnnotation} returns true when called on an AnnotatedDeclaredType representing a use
   * of MyAnno.
   *
   * @return true if atm is an Annotation interface
   */
  public static boolean implementsAnnotation(AnnotatedTypeMirror atm) {
    if (atm.getKind() != TypeKind.DECLARED) {
      return false;
    }
    AnnotatedTypeMirror.AnnotatedDeclaredType declaredType =
        (AnnotatedTypeMirror.AnnotatedDeclaredType) atm;

    Symbol.ClassSymbol classSymbol =
        (Symbol.ClassSymbol) declaredType.getUnderlyingType().asElement();
    for (Type iface : classSymbol.getInterfaces()) {
      if (TypesUtils.isDeclaredOfName(iface, annotationClassName)) {
        return true;
      }
    }

    return false;
  }

  public static boolean isEnum(AnnotatedTypeMirror typeMirror) {
    if (typeMirror.getKind() == TypeKind.DECLARED) {
      AnnotatedDeclaredType adt = (AnnotatedDeclaredType) typeMirror;
      return TypesUtils.isDeclaredOfName(adt.getUnderlyingType(), java.lang.Enum.class.getName());
    }

    return false;
  }

  public static boolean isDeclarationOfJavaLangEnum(
      Types types, Elements elements, AnnotatedTypeMirror typeMirror) {
    if (isEnum(typeMirror)) {
      return elements
          .getTypeElement(Enum.class.getCanonicalName())
          .equals(((AnnotatedDeclaredType) typeMirror).getUnderlyingType().asElement());
    }

    return false;
  }

  /**
   * Returns true if typeVar1 and typeVar2 are two uses of the same type variable.
   *
   * @param types type utils
   * @param typeVar1 a type variable
   * @param typeVar2 a type variable
   * @return true if typeVar1 and typeVar2 are two uses of the same type variable
   */
  @SuppressWarnings({
    "interning:not.interned", // This is an equals method but @EqualsMethod can't be used
    // because this method has 3 arguments.
    "TypeEquals" // early exit from equals method
  })
  public static boolean haveSameDeclaration(
      Types types, AnnotatedTypeVariable typeVar1, AnnotatedTypeVariable typeVar2) {

    if (typeVar1.getUnderlyingType() == typeVar2.getUnderlyingType()) {
      return true;
    }
    return types.isSameType(typeVar1.getUnderlyingType(), typeVar2.getUnderlyingType());
  }

  /**
   * When overriding a method, you must include the same number of type parameters as the base
   * method. By index, these parameters are considered equivalent to the type parameters of the
   * overridden method.
   *
   * <p>Necessary conditions:
   *
   * <ul>
   *   <li>Both type variables are defined in methods.
   *   <li>One of the two methods overrides the other.
   *   <li>Within their method declaration, both types have the same type parameter index.
   * </ul>
   *
   * @param elements the element utilities
   * @param type1 a type variable
   * @param type2 a type variable
   * @return true if type1 and type2 are corresponding type variables (that is, either one
   *     "overrides" the other)
   * @deprecated To compare the signatures of an overriding method and an overridden method, express
   *     both signatures in terms of the same type variables; see {@link
   *     org.checkerframework.common.basetype.OverrideChecker#adaptToOverridden}.
   */
  @Deprecated(forRemoval = true, since = "4.4.0") // 2026-10-22
  public static boolean areCorrespondingTypeVariables(
      Elements elements, AnnotatedTypeVariable type1, AnnotatedTypeVariable type2) {
    TypeParameterElement type1ParamElem =
        (TypeParameterElement) type1.getUnderlyingType().asElement();
    TypeParameterElement type2ParamElem =
        (TypeParameterElement) type2.getUnderlyingType().asElement();

    if (type1ParamElem.getGenericElement() instanceof ExecutableElement type1Executable
        && type2ParamElem.getGenericElement() instanceof ExecutableElement type2Executable) {

      TypeElement type1Class = (TypeElement) type1Executable.getEnclosingElement();
      TypeElement type2Class = (TypeElement) type2Executable.getEnclosingElement();

      boolean methodIsOverridden =
          elements.overrides(type1Executable, type2Executable, type1Class)
              || elements.overrides(type2Executable, type1Executable, type2Class);
      if (methodIsOverridden) {
        boolean haveSameIndex =
            type1Executable.getTypeParameters().indexOf(type1ParamElem)
                == type2Executable.getTypeParameters().indexOf(type2ParamElem);
        return haveSameIndex;
      }
    }

    return false;
  }

  /**
   * When comparing types against the bounds of a type variable, we might encounter other type
   * variables, wildcards, and intersections in those bounds. This method traverses the bounds until
   * it finds a concrete type from which it can pull an annotation.
   *
   * @param top the top of the hierarchy for which you are searching
   * @return the AnnotationMirror that represents the type of toSearch in the hierarchy of top
   */
  public static AnnotationMirror findEffectiveAnnotationInHierarchy(
      QualifierHierarchy qualHierarchy, AnnotatedTypeMirror toSearch, AnnotationMirror top) {
    return findEffectiveAnnotationInHierarchy(qualHierarchy, toSearch, top, false);
  }

  /**
   * When comparing types against the bounds of a type variable, we might encounter other type
   * variables, wildcards, and intersections in those bounds. This method traverses the bounds until
   * it finds a concrete type from which it can pull an annotation.
   *
   * @param top the top of the hierarchy for which you are searching
   * @param canBeEmpty true if the effective type can have NO annotation in the hierarchy specified
   *     by top. If this param is false, an exception will be thrown if no annotation is found.
   *     Otherwise the result is null.
   * @return the AnnotationMirror that represents the type of {@code toSearch} in the hierarchy of
   *     {@code top}
   */
  public static @Nullable AnnotationMirror findEffectiveAnnotationInHierarchy(
      QualifierHierarchy qualHierarchy,
      AnnotatedTypeMirror toSearch,
      AnnotationMirror top,
      boolean canBeEmpty) {
    AnnotatedTypeMirror source = toSearch;
    while (source.getPrimaryAnnotationInHierarchy(top) == null) {

      switch (source.getKind()) {
        case TYPEVAR -> source = ((AnnotatedTypeVariable) source).getUpperBound();
        case WILDCARD -> source = ((AnnotatedWildcardType) source).getExtendsBound();
        case INTERSECTION -> {
          // if there are multiple conflicting annotations, choose the lowest
          AnnotationMirror glb =
              glbOfBoundsInHierarchy((AnnotatedIntersectionType) source, top, qualHierarchy);
          if (glb == null) {
            throw new BugInCF(
                "AnnotatedIntersectionType has no annotation in hierarchy "
                    + "on any of its supertypes."
                    + System.lineSeparator()
                    + "intersectionType="
                    + source);
          }
          return glb;
        }
        default -> {
          if (canBeEmpty) {
            return null;
          }
          throw new BugInCF(
              StringsP.joinLines(
                  "Unexpected AnnotatedTypeMirror with no primary annotation.",
                  "toSearch=" + toSearch,
                  "top=" + top,
                  "source=" + source));
        }
      }
    }

    return source.getPrimaryAnnotationInHierarchy(top);
  }

  /**
   * Returns the effective annotations on the lower bound of a type, or on the type itself if the
   * type has no lower bound (it is not a type variable, wildcard, or intersection).
   *
   * @param qualHierarchy the qualifier hierarchy
   * @param toSearch the type whose lower bound to examine
   * @return the set of effective annotation mirrors in all hierarchies
   */
  public static AnnotationMirrorSet findEffectiveLowerBoundAnnotations(
      QualifierHierarchy qualHierarchy, AnnotatedTypeMirror toSearch) {
    AnnotatedTypeMirror source = toSearch;
    TypeKind kind = source.getKind();
    while (kind == TypeKind.TYPEVAR || kind == TypeKind.WILDCARD || kind == TypeKind.INTERSECTION) {

      switch (source.getKind()) {
        case TYPEVAR -> source = ((AnnotatedTypeVariable) source).getLowerBound();
        case WILDCARD -> source = ((AnnotatedWildcardType) source).getSuperBound();
        case INTERSECTION -> {
          // if there are multiple conflicting annotations, choose the lowest
          AnnotationMirrorSet glb = glbOfBounds((AnnotatedIntersectionType) source, qualHierarchy);
          return glb;
        }
        default ->
            throw new BugInCF(
                "Unexpected AnnotatedTypeMirror with no primary annotation;"
                    + " toSearch="
                    + toSearch
                    + " source="
                    + source);
      }

      kind = source.getKind();
    }

    return source.getPrimaryAnnotations();
  }

  /**
   * When comparing types against the bounds of a type variable, we might encounter other type
   * variables, wildcards, and intersections in those bounds. This method traverses the bounds until
   * it finds a concrete type from which it can pull an annotation. This occurs for every hierarchy
   * in QualifierHierarchy.
   *
   * @param qualHierarchy the qualifier hierarchy
   * @param toSearch the type whose effective annotations to determine
   * @return the set of effective annotation mirrors in all hierarchies
   */
  public static AnnotationMirrorSet findEffectiveAnnotations(
      QualifierHierarchy qualHierarchy, AnnotatedTypeMirror toSearch) {
    AnnotatedTypeMirror source = toSearch;
    TypeKind kind = source.getKind();
    while (kind == TypeKind.TYPEVAR || kind == TypeKind.WILDCARD || kind == TypeKind.INTERSECTION) {

      switch (source.getKind()) {
        case TYPEVAR -> source = ((AnnotatedTypeVariable) source).getUpperBound();
        case WILDCARD -> source = ((AnnotatedWildcardType) source).getExtendsBound();
        case INTERSECTION -> {
          // if there are multiple conflicting annotations, choose the lowest
          AnnotationMirrorSet glb = glbOfBounds((AnnotatedIntersectionType) source, qualHierarchy);
          return glb;
        }
        default ->
            throw new BugInCF(
                "Unexpected AnnotatedTypeMirror with no primary annotation;"
                    + " toSearch="
                    + toSearch
                    + " source="
                    + source);
      }

      kind = source.getKind();
    }

    return source.getPrimaryAnnotations();
  }

  private static AnnotationMirror glbOfBoundsInHierarchy(
      AnnotatedIntersectionType isect, AnnotationMirror top, QualifierHierarchy qualHierarchy) {
    AnnotationMirror anno = isect.getPrimaryAnnotationInHierarchy(top);
    for (AnnotatedTypeMirror bound : isect.getBounds()) {
      AnnotationMirror boundAnno = bound.getPrimaryAnnotationInHierarchy(top);
      if (boundAnno != null
          && (anno == null
              || qualHierarchy.isSubtypeShallow(
                  boundAnno, bound.getUnderlyingType(), anno, isect.getUnderlyingType()))) {
        anno = boundAnno;
      }
    }

    return anno;
  }

  /**
   * Returns the lowest primary annotations of all bounds in the intersection.
   *
   * @param isect the intersection for which we are glbing bounds
   * @param qualHierarchy the qualifier hierarchy used to get the hierarchies in which to glb
   * @return a set of annotations representing the glb of the intersection's bounds
   */
  public static AnnotationMirrorSet glbOfBounds(
      AnnotatedIntersectionType isect, QualifierHierarchy qualHierarchy) {
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror glbAnno = glbOfBoundsInHierarchy(isect, top, qualHierarchy);
      if (glbAnno != null) {
        result.add(glbAnno);
      }
    }

    return result;
  }

  // For Wildcards, isSuperBound() and isExtendsBound() will return true if isUnbound() does.
  // But don't use isUnbound(), because as of Java 18, it returns true for "? extends Object".

  /**
   * Returns true if the given type is an unbounded wildcard.
   *
   * @param wildcard the type to check
   * @return true if the given type is an unbounded wildcard
   */
  public static boolean hasNoExplicitBound(AnnotatedTypeMirror wildcard) {
    return TypesUtils.hasNoExplicitBound(wildcard.getUnderlyingType());
  }

  /**
   * Returns true if wildcard type has an explicit super bound.
   *
   * @param wildcard the wildcard type to test
   * @return true if wildcard type is explicitly super bounded
   */
  public static boolean hasExplicitSuperBound(AnnotatedTypeMirror wildcard) {
    return TypesUtils.hasExplicitSuperBound(wildcard.getUnderlyingType());
  }

  /**
   * Returns true if wildcard type has an explicit extends bound.
   *
   * @param wildcard the wildcard type to test
   * @return true if wildcard type is explicitly extends bounded
   */
  public static boolean hasExplicitExtendsBound(AnnotatedTypeMirror wildcard) {
    return TypesUtils.hasExplicitExtendsBound(wildcard.getUnderlyingType());
  }

  /**
   * Returns the type parameter that {@code wildcard} instantiates.
   *
   * <p>If {@code wildcard} is a type argument of {@code enclosingType}, the result is the
   * corresponding type parameter of {@code enclosingType}'s class. Otherwise, the result is the
   * type parameter that javac recorded for the wildcard, which is less reliable: javac overwrites
   * that record whenever it substitutes the wildcard for a type variable, so it may be a type
   * parameter of a different class. Which type parameter it is depends on which computations have
   * already been performed on the wildcard.
   *
   * @param wildcard a wildcard type
   * @param enclosingType a declared type of which {@code wildcard} might be a type argument, or
   *     null
   * @return the type parameter that {@code wildcard} instantiates, or null if it is not known
   */
  public static @Nullable TypeParameterElement wildcardToTypeParam(
      @FindDistinct AnnotatedWildcardType wildcard, @Nullable AnnotatedDeclaredType enclosingType) {
    if (enclosingType != null) {
      TypeElement typeElement = TypesUtils.getTypeElement(enclosingType.getUnderlyingType());
      if (typeElement != null) {
        List<AnnotatedTypeMirror> typeArgs = enclosingType.getTypeArguments();
        List<? extends TypeParameterElement> typeParams = typeElement.getTypeParameters();
        for (int i = 0; i < typeArgs.size() && i < typeParams.size(); i++) {
          if (typeArgs.get(i) == wildcard) {
            return typeParams.get(i);
          }
        }
      }
    }
    return TypesUtils.wildcardToTypeParam(wildcard.getUnderlyingType());
  }

  /**
   * Returns true if this type is super bounded or unbounded.
   *
   * @param wildcard the wildcard type to test
   * @return true if this type is super bounded or unbounded
   */
  public static boolean isUnboundedOrSuperBounded(AnnotatedWildcardType wildcard) {
    return TypesUtils.isUnboundedOrSuperBounded(wildcard.getUnderlyingType());
  }

  /**
   * Returns true if this type is extends bounded or unbounded.
   *
   * @param wildcard the wildcard type to test
   * @return true if this type is extends bounded or unbounded
   */
  public static boolean isUnboundedOrExtendsBounded(AnnotatedWildcardType wildcard) {
    return TypesUtils.isUnboundedOrExtendsBounded(wildcard.getUnderlyingType());
  }

  /**
   * Copies explicit annotations and annotations resulting from resolution of polymorphic qualifiers
   * from {@code constructor} to {@code returnType}. If {@code returnType} has an annotation in the
   * same hierarchy of an annotation to be copied, that annotation is not copied.
   *
   * @param atypeFactory type factory
   * @param returnType return type to copy annotations to
   * @param constructor the ATM for the constructor
   */
  public static void copyOnlyExplicitConstructorAnnotations(
      AnnotatedTypeFactory atypeFactory,
      AnnotatedDeclaredType returnType,
      AnnotatedExecutableType constructor) {

    // TODO: There will be a nicer way to access this in 308 soon.
    List<Attribute.TypeCompound> decall =
        ((Symbol) constructor.getElement()).getRawTypeAttributes();
    AnnotationMirrorSet decret = new AnnotationMirrorSet();
    for (Attribute.TypeCompound da : decall) {
      if (da.position.type == com.sun.tools.javac.code.TargetType.METHOD_RETURN) {
        decret.add(da);
      }
    }

    QualifierHierarchy qualHierarchy = atypeFactory.getQualifierHierarchy();

    // Collect all polymorphic qualifiers; we should substitute them.
    AnnotationMirrorSet polys = new AnnotationMirrorSet();
    for (AnnotationMirror anno : returnType.getPrimaryAnnotations()) {
      if (qualHierarchy.isPolymorphicQualifier(anno)) {
        polys.add(anno);
      }
    }

    for (AnnotationMirror cta : constructor.getReturnType().getPrimaryAnnotations()) {
      AnnotationMirror ctatop = qualHierarchy.getTopAnnotation(cta);
      if (returnType.hasPrimaryAnnotationInHierarchy(cta)) {
        continue;
      }
      if (atypeFactory.isSupportedQualifier(cta)
          && !returnType.hasPrimaryAnnotationInHierarchy(cta)) {
        for (AnnotationMirror fromDecl : decret) {
          if (atypeFactory.isSupportedQualifier(fromDecl)
              && AnnotationUtils.areSame(ctatop, qualHierarchy.getTopAnnotation(fromDecl))) {
            returnType.addAnnotation(cta);
            break;
          }
        }
      }

      // Go through the polymorphic qualifiers and see whether
      // there is anything left to replace.
      for (AnnotationMirror pa : polys) {
        if (AnnotationUtils.areSame(ctatop, qualHierarchy.getTopAnnotation(pa))) {
          returnType.replaceAnnotation(cta);
          break;
        }
      }
    }
  }

  /**
   * Adds all the annotations in {@code declaredType} to {@code annotatedDeclaredType}.
   *
   * <p>(The {@code TypeMirror} returned by {@code annotatedDeclaredType#getUnderlyingType} might
   * not have all the annotations on the type, so allow the user to specify a different one.)
   *
   * @param annotatedDeclaredType annotated type to which annotations are added
   * @param declaredType a type that might have annotations
   */
  public static void applyAnnotationsFromDeclaredType(
      AnnotatedDeclaredType annotatedDeclaredType, DeclaredType declaredType) {
    TypeMirror underlyingTypeMirror = declaredType;
    while (annotatedDeclaredType != null) {
      List<? extends AnnotationMirror> annosOnTypeMirror =
          underlyingTypeMirror.getAnnotationMirrors();
      annotatedDeclaredType.addAnnotations(annosOnTypeMirror);
      annotatedDeclaredType = annotatedDeclaredType.getEnclosingType();
      underlyingTypeMirror = ((DeclaredType) underlyingTypeMirror).getEnclosingType();
    }
  }

  /**
   * Returns true if {@code type} is a type argument to a type whose {@code #underlyingType} is raw.
   * The Checker Framework gives raw types wildcard type arguments so that the annotated type can be
   * used as if the annotated type were not raw.
   *
   * @param type an annotated type
   * @return true if this is a type argument to a type whose {@code #underlyingType} is raw
   */
  public static boolean isTypeArgOfRawType(AnnotatedTypeMirror type) {
    return type.getKind() == TypeKind.WILDCARD
        && ((AnnotatedWildcardType) type).isTypeArgOfRawType();
  }
}
