package org.checkerframework.framework.type;

import com.sun.source.tree.AnnotatedTypeTree;
import com.sun.source.tree.ArrayTypeTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.IntersectionTypeTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.ParameterizedTypeTree;
import com.sun.source.tree.PrimitiveTypeTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeParameterTree;
import com.sun.source.tree.UnionTypeTree;
import com.sun.source.tree.WildcardTree;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Symbol.TypeVariableSymbol;
import com.sun.tools.javac.code.Type.TypeVar;
import com.sun.tools.javac.code.Type.WildcardType;
import com.sun.tools.javac.tree.JCTree.JCWildcard;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedUnionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedWildcardType;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.CollectionsP;

/**
 * Converts type trees into AnnotatedTypeMirrors.
 *
 * @see org.checkerframework.framework.type.TypeFromTree
 */
class TypeFromTypeTreeVisitor extends TypeFromTreeVisitor {

  /** Creates a TypeFromTypeTreeVisitor. */
  public TypeFromTypeTreeVisitor() {}

  /**
   * A mapping from TypeParameterTree to its type. This is used to correctly initialize recursive
   * type variables.
   */
  private final Map<TypeParameterTree, AnnotatedTypeVariable> visitedTypeParameter =
      new HashMap<>();

  @Override
  public AnnotatedTypeMirror visitAnnotatedType(AnnotatedTypeTree tree, AnnotatedTypeFactory f) {
    AnnotatedTypeMirror type = visit(tree.getUnderlyingType(), f);
    if (type == null) { // e.g., for receiver type
      type = f.toAnnotatedType(f.types.getNoType(TypeKind.NONE), false);
    }
    assert AnnotatedTypeFactory.validAnnotatedType(type);
    List<? extends AnnotationMirror> annos = TreeUtils.annotationsFromTree(tree);

    if (type.getKind() == TypeKind.WILDCARD) {
      // Work-around for https://github.com/eisop/checker-framework/issues/17
      // For an annotated wildcard tree tree, the type attached to the
      // tree is a WildcardType with a correct bound (set to the type
      // variable which the wildcard instantiates). The underlying type is
      // also a WildcardType but with a bound of null. Here we update the
      // bound of the underlying WildcardType to be consistent.
      WildcardType wildcardAttachedToNode = (WildcardType) TreeUtils.typeOf(tree);
      WildcardType underlyingWildcard = (WildcardType) type.getUnderlyingType();
      underlyingWildcard.withTypeVar(wildcardAttachedToNode.bound);
      // End of work-around

      AnnotatedWildcardType wctype = ((AnnotatedWildcardType) type);
      ExpressionTree underlyingTree = tree.getUnderlyingType();

      if (underlyingTree.getKind() == Tree.Kind.UNBOUNDED_WILDCARD) {
        // primary annotations on unbounded wildcard types apply to both bounds
        wctype.getExtendsBound().addAnnotations(annos);
        wctype.getSuperBound().addAnnotations(annos);
      } else if (underlyingTree.getKind() == Tree.Kind.EXTENDS_WILDCARD) {
        wctype.getSuperBound().addAnnotations(annos);
      } else if (underlyingTree.getKind() == Tree.Kind.SUPER_WILDCARD) {
        wctype.getExtendsBound().addAnnotations(annos);
      } else {
        throw new BugInCF(
            "Unexpected kind for type.  tree="
                + tree
                + " type="
                + type
                + " kind="
                + underlyingTree.getKind());
      }
    } else {
      type.addAnnotations(annos);
    }

    return type;
  }

  @Override
  public AnnotatedTypeMirror visitArrayType(ArrayTypeTree tree, AnnotatedTypeFactory f) {
    AnnotatedTypeMirror component = visit(tree.getType(), f);

    AnnotatedTypeMirror result = f.type(tree);
    assert result instanceof AnnotatedArrayType;
    ((AnnotatedArrayType) result).setComponentType(component);
    return result;
  }

  @Override
  public AnnotatedTypeMirror visitParameterizedType(
      ParameterizedTypeTree tree, AnnotatedTypeFactory f) {

    ClassSymbol baseType = (ClassSymbol) TreeUtils.elementFromTree(tree.getType());
    updateWildcardBounds(tree.getTypeArguments(), baseType.getTypeParameters());

    List<AnnotatedTypeMirror> args =
        CollectionsP.mapList((Tree t) -> visit(t, f), tree.getTypeArguments());

    AnnotatedTypeMirror result = f.type(tree); // use creator?
    AnnotatedTypeMirror atype = visit(tree.getType(), f);
    result.addAnnotations(atype.getPrimaryAnnotations());
    // The enclosing type of `result` lacks the annotations written in the tree, such as the
    // `@Nullable` in `Outer<@Nullable String>.Inner<T>` or `Outer<@Nullable String>.@A Inner<T>`.
    // The enclosing type of `atype`, the type of the base type tree
    // `Outer<@Nullable String>.Inner`, has them (see visitMemberSelect).  If the prefix is a
    // subtype of the enclosing type, as for `Sub<@Nullable String>.Inner<T>` where `Inner` is a
    // member of `Super`, a superclass of `Sub`, then visitMemberSelect set the enclosing type of
    // `atype` to the corresponding supertype, `Super<@Nullable String>`.  If the prefix is neither,
    // as for a package name, then visitMemberSelect did not set the enclosing type of `atype`.
    // Keep the enclosing type of `result`.
    Tree baseTypeTree = tree.getType();
    if (baseTypeTree instanceof AnnotatedTypeTree annotatedBaseTypeTree) {
      baseTypeTree = annotatedBaseTypeTree.getUnderlyingType();
    }
    if (baseTypeTree instanceof MemberSelectTree memberSelectTree
        && result instanceof AnnotatedDeclaredType adt
        && atype instanceof AnnotatedDeclaredType baseDeclaredType) {
      AnnotatedDeclaredType baseEnclosingType = baseDeclaredType.getEnclosingType();
      AnnotatedDeclaredType resultEnclosingType = adt.getEnclosingType();
      if (baseEnclosingType != null
          && resultEnclosingType != null
          && TreeUtils.prefixIsEnclosingTypeOrSubtype(
              memberSelectTree.getExpression(), resultEnclosingType.getUnderlyingType(), f.types)) {
        adt.setEnclosingType(baseEnclosingType);
      }
    }
    if (baseTypeTree instanceof IdentifierTree && result instanceof AnnotatedDeclaredType adt) {
      useDeclaredBoundsInEnclosingTypes(adt, f);
    }
    // new ArrayList<>() type is AnnotatedExecutableType for some reason

    // Don't initialize the type arguments if they are empty. The type arguments might be a
    // diamond which should be inferred.
    if (result instanceof AnnotatedDeclaredType adt && !args.isEmpty()) {
      adt.setTypeArguments(args);
    }
    return result;
  }

  /**
   * Works around a bug in javac 9 where sometimes the bound field is set to the transitive
   * supertype's type parameter instead of the type parameter which the wildcard directly
   * instantiates. See https://github.com/eisop/checker-framework/issues/18
   *
   * <p>Sets each wildcard type argument's bound from typeArgs to the corresponding type parameter
   * from typeParams.
   *
   * <p>If typeArgs.isEmpty(), the method does nothing and returns. Otherwise, typeArgs.size() has
   * to be equal to typeParams.size().
   *
   * <p>For each wildcard type argument and corresponding type parameter, sets the
   * WildcardType.bound field to the corresponding type parameter, if and only if the owners of the
   * existing bound and the type parameter are different.
   *
   * <p>In scenarios where the bound's owner is the same, we don't want to replace a
   * capture-converted bound in the wildcard type with a non-capture-converted bound given by the
   * type parameter declaration.
   *
   * @param typeArgs the type of the arguments (e.g., at the call site)
   * @param typeParams the type of the formal parameters (e.g., at the method declaration)
   */
  @SuppressWarnings("interning:not.interned") // workaround for javac bug
  private void updateWildcardBounds(
      List<? extends Tree> typeArgs, List<TypeVariableSymbol> typeParams) {
    if (typeArgs.isEmpty()) {
      // Nothing to do for empty type arguments.
      return;
    }
    assert typeArgs.size() == typeParams.size();

    Iterator<? extends Tree> typeArgsItr = typeArgs.iterator();
    Iterator<TypeVariableSymbol> typeParamsItr = typeParams.iterator();
    while (typeArgsItr.hasNext()) {
      Tree typeArg = typeArgsItr.next();
      TypeVariableSymbol typeParam = typeParamsItr.next();
      if (typeArg instanceof WildcardTree) {
        TypeVar typeVar = (TypeVar) typeParam.asType();
        WildcardType wcType = (WildcardType) ((JCWildcard) typeArg).type;
        if (wcType.bound != null
            && wcType.bound.tsym != null
            && typeVar.tsym != null
            && wcType.bound.tsym.owner != typeVar.tsym.owner) {
          wcType.withTypeVar(typeVar);
        }
      }
    }
  }

  @Override
  public AnnotatedTypeMirror visitPrimitiveType(PrimitiveTypeTree tree, AnnotatedTypeFactory f) {
    return f.type(tree);
  }

  @Override
  public AnnotatedTypeVariable visitTypeParameter(
      TypeParameterTree tree, @FindDistinct AnnotatedTypeFactory f) {
    if (visitedTypeParameter.containsKey(tree)) {
      return visitedTypeParameter.get(tree);
    }

    AnnotatedTypeVariable result = (AnnotatedTypeVariable) f.type(tree);
    // If this type parameter is recursive and it is found again while visiting the bounds, then
    // use the same AnnotateTypeVariable object.
    visitedTypeParameter.put(tree, result);

    List<AnnotatedTypeMirror> bounds = new ArrayList<>(tree.getBounds().size());
    for (Tree t : tree.getBounds()) {
      bounds.add(visit(t, f));
    }
    visitedTypeParameter.remove(tree);

    List<? extends AnnotationMirror> annotations = TreeUtils.annotationsFromTree(tree);
    result.getLowerBound().addAnnotations(annotations);

    switch (bounds.size()) {
      case 0 -> {}
      case 1 -> result.setUpperBound(bounds.get(0));
      default -> {
        AnnotatedIntersectionType intersection = (AnnotatedIntersectionType) result.getUpperBound();
        intersection.setBounds(bounds);
        intersection.copyIntersectionBoundAnnotations();
      }
    }

    return result;
  }

  @Override
  public AnnotatedTypeMirror visitWildcard(WildcardTree tree, AnnotatedTypeFactory f) {

    AnnotatedTypeMirror bound = visit(tree.getBound(), f);

    AnnotatedTypeMirror result = f.type(tree);
    assert result instanceof AnnotatedWildcardType;
    f.initializeAtm(result);

    // for wildcards unlike type variables there are bounds that differ in type from
    // result.  These occur for RAW types.  In this case, use the newly created bound
    // rather than merging into result
    if (tree.getKind() == Tree.Kind.SUPER_WILDCARD) {
      ((AnnotatedWildcardType) result).setSuperBound(bound);

    } else if (tree.getKind() == Tree.Kind.EXTENDS_WILDCARD) {
      ((AnnotatedWildcardType) result).setExtendsBound(bound);
    }
    return result;
  }

  /**
   * If a tree can be found for the declaration of the type variable {@code type}, then an {@link
   * AnnotatedTypeVariable} is returned with explicit annotations from the type variable's declared
   * bounds. If a tree cannot be found, then {@code type}, converted to a use, is returned.
   *
   * @param type type variable used to find declaration tree
   * @param f annotated type factory
   * @return the AnnotatedTypeVariable from the declaration of {@code type} or {@code type} if no
   *     tree is found
   */
  private AnnotatedTypeVariable getTypeVariableFromDeclaration(
      AnnotatedTypeVariable type, AnnotatedTypeFactory f) {
    TypeVariable typeVar = type.getUnderlyingType();
    TypeParameterElement tpe = (TypeParameterElement) typeVar.asElement();
    Element elt = tpe.getGenericElement();
    if (elt instanceof TypeElement typeElt) {
      int idx = typeElt.getTypeParameters().indexOf(tpe);
      if (idx == -1) {
        idx = findIndex(typeElt.getTypeParameters(), tpe);
      }
      ClassTree cls = (ClassTree) f.declarationFromElement(typeElt);
      if (cls == null || cls.getTypeParameters().isEmpty()) {
        // The type parameters in the source tree were already erased. The element already
        // contains all necessary information and we can return that.
        return type.asUse();
      }

      // This method is called for Identifier and MemberSelect trees,
      // neither of which is a declaration.  But `cls.getTypeParameters()` returns a list
      // of type parameter declarations (`TypeParameterTree`), so this call
      // will return a declaration ATV.  So change it to a use.
      return visitTypeParameter(cls.getTypeParameters().get(idx), f).asUse();
    } else if (elt instanceof ExecutableElement exElt) {
      int idx = exElt.getTypeParameters().indexOf(tpe);
      if (idx == -1) {
        idx = findIndex(exElt.getTypeParameters(), tpe);
      }
      MethodTree meth = (MethodTree) f.declarationFromElement(exElt);
      if (meth == null) {
        // meth can be null when no source code was found for it.
        return type.asUse();
      }
      // This works the same as the case above.  Even though `meth` itself is not a
      // type declaration tree, the elements of `meth.getTypeParameters()` still are.
      AnnotatedTypeVariable result =
          visitTypeParameter(meth.getTypeParameters().get(idx), f).shallowCopy();
      result.setDeclaration(false);
      return result;
    } else if (TypesUtils.isCapturedTypeVariable(typeVar)) {
      // Captured type variables can have a generic element (owner) that is
      // not an element at all, namely Symtab.noSymbol.
      return type.asUse();
    } else {
      throw new BugInCF("getTypeVariableFromDeclaration: not a supported element: " + elt);
    }
  }

  /**
   * Finds the index of {@code type} in {@code typeParameters} using {@link
   * TypesUtils#areSame(TypeVariable, TypeVariable)} instead of {@link Object#equals(Object)}.
   *
   * @param typeParameters a list of type parameters
   * @param type a type parameter
   * @return the index of {@code type} in {@code typeParameters} using {@link
   *     TypesUtils#areSame(TypeVariable, TypeVariable)} or -1 if it does not exist
   */
  private int findIndex(
      List<? extends TypeParameterElement> typeParameters, TypeParameterElement type) {

    TypeVariable typeVariable = (TypeVariable) type.asType();

    for (int i = 0; i < typeParameters.size(); i++) {
      TypeVariable typeVariable1 = (TypeVariable) typeParameters.get(i).asType();
      if (TypesUtils.areSame(typeVariable1, typeVariable)) {
        return i;
      }
    }
    return -1;
  }

  @Override
  public AnnotatedTypeMirror visitIdentifier(IdentifierTree tree, AnnotatedTypeFactory f) {

    AnnotatedTypeMirror type = f.type(tree);

    if (type.getKind() == TypeKind.TYPEVAR) {
      return getTypeVariableFromDeclaration((AnnotatedTypeVariable) type, f);
    }

    if (type.getKind() == TypeKind.DECLARED) {
      useDeclaredBoundsInEnclosingTypes((AnnotatedDeclaredType) type, f);
    }

    return type;
  }

  /**
   * Replaces each type variable within a type argument of an enclosing type of {@code type}, at any
   * depth, by the type variable that {@link #getTypeVariableFromDeclaration} returns, which has the
   * annotations written on the bounds in the type variable's declaration.
   *
   * <p>A tree that does not write the enclosing type, such as {@code Inner} within the body of
   * {@code class Outer<T extends @Nullable Object>}, denotes a type whose enclosing type, {@code
   * Outer<T>}, comes from javac rather than from a tree. Without this method, the bounds of {@code
   * T} in that enclosing type would lack {@code @Nullable} and would receive default annotations
   * instead, so subtyping would find {@code Outer<T>.Inner} incompatible with itself.
   *
   * <p>TODO: This method does not handle annotations that are written in an {@code extends} or
   * {@code implements} clause. Within the body of {@code class Child extends Parent<@Nullable
   * String>}, where {@code Inner} is a member of {@code Parent}, the enclosing type of {@code
   * Inner} should be {@code Parent<@Nullable String>}, but it is {@code Parent<String>}, whose type
   * argument receives a default annotation. Therefore, subtyping finds {@code Inner} incompatible
   * with {@code Parent<@Nullable String>.Inner}. A fix must also change the types of methods, which
   * {@link TypeFromMemberVisitor#visitMethod} obtains from elements rather than from type trees;
   * otherwise, a field of type {@code Inner} would be incompatible with a method return type or
   * formal parameter type {@code Inner} in the same class.
   *
   * @param type a type that a tree denotes without writing its enclosing type
   * @param f a type factory
   */
  private void useDeclaredBoundsInEnclosingTypes(
      AnnotatedDeclaredType type, AnnotatedTypeFactory f) {
    AnnotatedDeclaredType enclosingType = type.getEnclosingType();
    if (enclosingType != null) {
      withDeclaredBounds(enclosingType, f);
    }
  }

  /**
   * Replaces each type variable within {@code type} by the type variable that {@link
   * #getTypeVariableFromDeclaration} returns. If {@code type} is itself a type variable, returns
   * its replacement. Otherwise, side-effects {@code type} and returns it.
   *
   * <p>For example, if {@code type} is {@code Parent<List<T>>}, this method replaces {@code T}.
   * This method examines type arguments, including those of enclosing types; array component types;
   * and the explicit bounds of wildcards. Those are the positions at which a type tree can write a
   * type variable, so the result is consistent with the type that this visitor creates for such a
   * tree.
   *
   * @param type a type that comes from javac rather than from a tree
   * @param f a type factory
   * @return {@code type}, with the declared bounds for each type variable within it
   */
  private AnnotatedTypeMirror withDeclaredBounds(AnnotatedTypeMirror type, AnnotatedTypeFactory f) {
    switch (type.getKind()) {
      case TYPEVAR -> {
        return getTypeVariableFromDeclaration((AnnotatedTypeVariable) type, f);
      }
      case DECLARED -> {
        for (AnnotatedDeclaredType level = (AnnotatedDeclaredType) type;
            level != null;
            level = level.getEnclosingType()) {
          // The type arguments of a raw type are not written, and they can be recursive.
          if (level.isUnderlyingTypeRaw() || level.getTypeArguments().isEmpty()) {
            continue;
          }
          level.setTypeArguments(
              CollectionsP.mapList(
                  (AnnotatedTypeMirror typeArg) -> withDeclaredBounds(typeArg, f),
                  level.getTypeArguments()));
        }
      }
      case ARRAY -> {
        AnnotatedArrayType arrayType = (AnnotatedArrayType) type;
        arrayType.setComponentType(withDeclaredBounds(arrayType.getComponentType(), f));
      }
      case WILDCARD -> {
        AnnotatedWildcardType wildcardType = (AnnotatedWildcardType) type;
        // An implicit bound comes from the declaration of a type parameter, and it can be
        // recursive.  Do not examine it.
        if (wildcardType.getUnderlyingType().getExtendsBound() != null) {
          wildcardType.setExtendsBound(withDeclaredBounds(wildcardType.getExtendsBound(), f));
        }
        if (wildcardType.getUnderlyingType().getSuperBound() != null) {
          wildcardType.setSuperBound(withDeclaredBounds(wildcardType.getSuperBound(), f));
        }
      }
      default -> {
        // Another type contains no type variable.
      }
    }
    return type;
  }

  @Override
  public AnnotatedTypeMirror visitMemberSelect(MemberSelectTree tree, AnnotatedTypeFactory f) {

    AnnotatedTypeMirror type = f.type(tree);

    if (type.getKind() == TypeKind.TYPEVAR) {
      return getTypeVariableFromDeclaration((AnnotatedTypeVariable) type, f);
    }

    // In a type such as `Outer<@Nullable String>.Inner` or `Outer<@Nullable String>.Middle.Deeper`,
    // the expression of `tree` writes the enclosing type, including the annotations on the type
    // arguments of the enclosing type and of the types that enclose it, which `type` lacks.
    if (type.getKind() == TypeKind.DECLARED) {
      setEnclosingTypeFromTree((AnnotatedDeclaredType) type, tree.getExpression(), f);
    }

    return type;
  }

  /**
   * Replaces the enclosing type of {@code type} by the type that {@code prefixTree} denotes,
   * including the annotations written in {@code prefixTree}. {@link #visitMemberSelect} obtains
   * {@code type} from {@link AnnotatedTypeFactory#type}, which returns a type with no annotations,
   * not even in its enclosing type. Without this method, the enclosing type of {@code
   * Outer<@Nullable String>.Inner} would be {@code Outer<String>}, which lacks {@code @Nullable}.
   *
   * <p>If the inner class is inherited, as in {@code Sub<@Nullable String>.Inner} where {@code
   * Inner} is a member of {@code Super}, a superclass of {@code Sub}, then the enclosing type is
   * the corresponding supertype, {@code Super<@Nullable String>}.
   *
   * <p>Does nothing if {@code type} has no enclosing type, as for {@code Outer.StaticNested} where
   * {@code StaticNested} is a static nested class; if {@code prefixTree} is neither the enclosing
   * type nor a subtype of it (see {@link TreeUtils#prefixIsEnclosingTypeOrSubtype}), as for {@code
   * java.util} in {@code java.util.List}; or if {@link #inheritedEnclosingType} returns null.
   *
   * @param type the type of a member select tree, such as {@code Outer<@Nullable String>.Inner}
   * @param prefixTree the prefix of the member select, that is, the part before the last dot, such
   *     as {@code Outer<@Nullable String>} in {@code Outer<@Nullable String>.Inner}, {@code Outer}
   *     in {@code Outer.StaticNested}, or {@code java.util} in {@code java.util.List}
   * @param f a type factory
   */
  private void setEnclosingTypeFromTree(
      AnnotatedDeclaredType type, ExpressionTree prefixTree, AnnotatedTypeFactory f) {
    AnnotatedDeclaredType enclosingType = type.getEnclosingType();
    if (enclosingType == null
        || !TreeUtils.prefixIsEnclosingTypeOrSubtype(
            prefixTree, enclosingType.getUnderlyingType(), f.types)) {
      return;
    }
    AnnotatedTypeMirror annotatedPrefixType = visit(prefixTree, f);
    if (annotatedPrefixType.getKind() != TypeKind.DECLARED) {
      return;
    }
    AnnotatedDeclaredType prefixType = (AnnotatedDeclaredType) annotatedPrefixType;
    if (TypesUtils.isErasedSameType(
        prefixType.getUnderlyingType(), enclosingType.getUnderlyingType(), f.types)) {
      type.setEnclosingType(prefixType);
    } else {
      AnnotatedDeclaredType inheritedEnclosingType =
          inheritedEnclosingType(prefixType, enclosingType, f);
      if (inheritedEnclosingType != null) {
        type.setEnclosingType(inheritedEnclosingType);
      }
    }
  }

  /**
   * A type factory and a class, for which {@link #inheritedEnclosingType} or {@link
   * #superclassFromExtendsClause} is computing a supertype.
   *
   * @param factory a type factory
   * @param prefixElement the class of the prefix of a member select
   */
  private record FactoryAndClass(AnnotatedTypeFactory factory, TypeElement prefixElement) {}

  /**
   * The calls of {@link #inheritedEnclosingType} that have not yet returned. Such a call computes
   * the supertypes of a class, which can lead to a call for the same class, as for {@code
   * Sub<S>.Inner} in {@code class Sub<S> extends Super<S> implements Comparable<Sub<S>.Inner>}. The
   * nested call returns null rather than recursing forever.
   */
  private final Set<FactoryAndClass> inheritedEnclosingTypeInProgress = new HashSet<>();

  /**
   * The calls of {@link #superclassFromExtendsClause} that have not yet returned. Such a call
   * visits the {@code extends} clause of a class, which can lead to a call for the same class if a
   * type argument in the clause is an inherited member of the class. The nested call returns null
   * rather than recursing forever.
   *
   * <p>This set is distinct from {@link #inheritedEnclosingTypeInProgress} because computing the
   * supertypes of a class can visit the bounds of the type parameters of the class, which can
   * require its {@code extends} clause.
   */
  private final Set<FactoryAndClass> superclassFromExtendsClauseInProgress = new HashSet<>();

  /**
   * The number of times that {@link #inheritedEnclosingType} has returned null because computing
   * its result requires the type of a class that this visitor is already computing. The type of a
   * type tree that is computed while this count increases can lack qualifiers that are written in
   * the tree, so {@link AnnotatedTypeFactory#fromTypeTree} does not cache it. For example, for
   * {@code class Sub<S> extends Super<S> implements Supplier<Sub<@Nullable String>.Inner>}, the
   * enclosing type of {@code Sub<@Nullable String>.Inner} lacks {@code @Nullable} if it is computed
   * while the supertypes of {@code Sub} are being computed for another use of {@code Sub}.
   */
  private int truncatedEnclosingTypeCount = 0;

  /**
   * Returns the number of times that {@link #inheritedEnclosingType} has returned null because
   * computing its result requires the type of a class that this visitor is already computing.
   *
   * @return the number of times that {@link #inheritedEnclosingType} has returned null
   */
  /*package-private*/ int getTruncatedEnclosingTypeCount() {
    return truncatedEnclosingTypeCount;
  }

  /**
   * Returns {@code prefixType} as an instance of {@code enclosingType}, a supertype of it, such as
   * {@code Super<@Nullable String>} for {@code Sub<@Nullable String>} where {@code class Sub<S>
   * extends Super<S>}. A type argument of the result that comes from a type argument of {@code
   * prefixType} has the same annotations, or none if that type argument has none.
   *
   * <p>{@link AnnotatedTypes#asSuper} is not suitable, because it applies the defaults of the
   * supertype's class declaration to the unannotated type arguments of {@code prefixType}. They
   * have no annotations yet because this visitor runs before defaulting. For example, {@code
   * AnnotatedTypes.asSuper} converts {@code Sub<String>} to {@code Super<@NonNull String>}, so a
   * later default such as {@code @DefaultQualifier(Nullable.class)} would not reach the {@code
   * String} type argument.
   *
   * <p>If a type parameter of the class of {@code prefixType} is being visited, as for {@code
   * Sub<@Nullable String, U>.Inner} in {@code class Sub<S, U extends Sub<@Nullable String,
   * U>.Inner> extends Super<S>}, then the type of the class is not yet available. In that case,
   * this method uses the superclass that the {@code extends} clause writes; see {@link
   * #superclassFromExtendsClause}.
   *
   * <p>Returns null if computing the result requires a supertype that this visitor is already
   * computing, as for {@code Sub<S>.Inner} in {@code class Sub<S> extends Super<S> implements
   * Comparable<Sub<S>.Inner>}. Also returns null if a type parameter of the class of {@code
   * prefixType} is being visited and {@code prefixType} is raw. When this method returns null, the
   * enclosing type lacks the qualifiers that are written on the type arguments of the prefix, so a
   * checker can miss an error.
   *
   * @param prefixType the type of the prefix of a member select (the part before the last dot),
   *     such as {@code Sub<@Nullable String>} in {@code Sub<@Nullable String>.Inner}; it is not yet
   *     defaulted
   * @param enclosingType a supertype of {@code prefixType}, such as {@code Super<T>}
   * @param f a type factory
   * @return {@code prefixType} as an instance of {@code enclosingType}, or null if computing it
   *     requires a type that this visitor is already computing
   */
  private @Nullable AnnotatedDeclaredType inheritedEnclosingType(
      AnnotatedDeclaredType prefixType,
      AnnotatedDeclaredType enclosingType,
      AnnotatedTypeFactory f) {
    TypeElement prefixElement = (TypeElement) prefixType.getUnderlyingType().asElement();
    if (f.declarationFromElement(prefixElement) instanceof ClassTree classTree) {
      for (TypeParameterTree typeParameterTree : classTree.getTypeParameters()) {
        if (visitedTypeParameter.containsKey(typeParameterTree)) {
          AnnotatedDeclaredType superclass = superclassFromExtendsClause(prefixType, classTree, f);
          if (superclass == null) {
            truncatedEnclosingTypeCount++;
            return null;
          }
          // The enclosing type of an inner class is a class rather than an interface, so
          // `enclosingType` is `superclass` or a superclass of it.
          return TypesUtils.isErasedSameType(
                  superclass.getUnderlyingType(), enclosingType.getUnderlyingType(), f.types)
              ? superclass
              : inheritedEnclosingType(superclass, enclosingType, f);
        }
      }
    }
    FactoryAndClass inProgress = new FactoryAndClass(f, prefixElement);
    if (!inheritedEnclosingTypeInProgress.add(inProgress)) {
      truncatedEnclosingTypeCount++;
      return null;
    }
    try {
      Map<TypeVariable, AnnotatedTypeMirror> typeVarToTypeArg = typeVarToTypeArg(prefixType);
      if (typeVarToTypeArg == null) {
        // `prefixType` is raw or erroneous.  `AnnotatedTypes.asSuper` preserves the rawness.
        return AnnotatedTypes.asSuper(f, prefixType, enclosingType);
      }
      // The supertype as declared, in terms of the type parameters of the class of `prefixType`,
      // such as `Super<S>`.
      AnnotatedDeclaredType declaredSuper =
          AnnotatedTypes.asSuper(f, f.getAnnotatedType(prefixElement), enclosingType);
      return substituteInSupertype(declaredSuper, typeVarToTypeArg, prefixType, f);
    } finally {
      inheritedEnclosingTypeInProgress.remove(inProgress);
    }
  }

  /**
   * Returns the direct superclass of {@code type}, computed from the {@code extends} clause of its
   * class. For example, returns {@code Super<@Nullable String>} for {@code Sub<@Nullable String>}
   * where {@code class Sub<S> extends Super<S>}.
   *
   * <p>Unlike {@link AnnotatedTypes#asSuper}, this method does not require the type of the class,
   * so it can be called while a type parameter of the class is being visited. A type argument that
   * the {@code extends} clause writes without a qualifier, such as {@code String} in {@code extends
   * Super<String>}, has no qualifier in the result.
   *
   * @param type a declared type that is not yet defaulted
   * @param classTree the declaration of the class of {@code type}
   * @param f a type factory
   * @return the direct superclass of {@code type}, or null if {@code type} is raw, if {@code
   *     classTree} has no {@code extends} clause, or if this method is already computing the
   *     superclass of the class
   */
  private @Nullable AnnotatedDeclaredType superclassFromExtendsClause(
      AnnotatedDeclaredType type, ClassTree classTree, AnnotatedTypeFactory f) {
    Tree extendsClause = classTree.getExtendsClause();
    Map<TypeVariable, AnnotatedTypeMirror> typeVarToTypeArg = typeVarToTypeArg(type);
    if (extendsClause == null || typeVarToTypeArg == null) {
      return null;
    }
    FactoryAndClass inProgress =
        new FactoryAndClass(f, (TypeElement) type.getUnderlyingType().asElement());
    if (!superclassFromExtendsClauseInProgress.add(inProgress)) {
      return null;
    }
    try {
      return visit(extendsClause, f) instanceof AnnotatedDeclaredType declaredSuper
          ? substituteInSupertype(declaredSuper, typeVarToTypeArg, type, f)
          : null;
    } finally {
      superclassFromExtendsClauseInProgress.remove(inProgress);
    }
  }

  /**
   * Returns a map from the type parameters of the class of {@code type}, and of each class that
   * encloses it, to the type arguments of {@code type} and of its enclosing types.
   *
   * @param type a declared type
   * @return a map from type parameters to type arguments, or null if {@code type} or one of its
   *     enclosing types is raw or erroneous
   */
  private static @Nullable Map<TypeVariable, AnnotatedTypeMirror> typeVarToTypeArg(
      AnnotatedDeclaredType type) {
    Map<TypeVariable, AnnotatedTypeMirror> result = new HashMap<>();
    for (AnnotatedDeclaredType t = type; t != null; t = t.getEnclosingType()) {
      List<? extends TypeParameterElement> typeParameters =
          ((TypeElement) t.getUnderlyingType().asElement()).getTypeParameters();
      // For a raw type, `getTypeArguments()` returns a wildcard for each type parameter.
      List<AnnotatedTypeMirror> typeArguments = t.getTypeArguments();
      if (t.isUnderlyingTypeRaw() || typeArguments.size() != typeParameters.size()) {
        return null;
      }
      for (int i = 0; i < typeParameters.size(); i++) {
        result.put((TypeVariable) typeParameters.get(i).asType(), typeArguments.get(i));
      }
    }
    return result;
  }

  /**
   * Returns {@code declaredSuper} with its type variables replaced by type arguments, and with the
   * primary annotations of {@code subtype}.
   *
   * @param declaredSuper a supertype of the class of {@code subtype}, in terms of the type
   *     parameters of that class, such as {@code Super<S>}
   * @param typeVarToTypeArg the result of calling {@link #typeVarToTypeArg} on {@code subtype}
   * @param subtype a use of the class, such as {@code Sub<@Nullable String>}
   * @param f a type factory
   * @return {@code subtype} as an instance of {@code declaredSuper}, such as {@code Super<@Nullable
   *     String>}
   */
  private static AnnotatedDeclaredType substituteInSupertype(
      AnnotatedDeclaredType declaredSuper,
      Map<TypeVariable, AnnotatedTypeMirror> typeVarToTypeArg,
      AnnotatedDeclaredType subtype,
      AnnotatedTypeFactory f) {
    AnnotatedDeclaredType result =
        (AnnotatedDeclaredType)
            f.getTypeVarSubstitutor().substitute(typeVarToTypeArg, declaredSuper);
    result.clearPrimaryAnnotations();
    result.addAnnotations(subtype.getPrimaryAnnotations());
    return result;
  }

  @Override
  public AnnotatedTypeMirror visitUnionType(UnionTypeTree tree, AnnotatedTypeFactory f) {
    AnnotatedUnionType type = (AnnotatedUnionType) f.type(tree);
    // Visit each alternative to obtain the annotations that are written on it.
    List<AnnotatedDeclaredType> alternatives =
        CollectionsP.mapList(
            (Tree alternative) -> (AnnotatedDeclaredType) visit(alternative, f),
            tree.getTypeAlternatives());
    type.alternatives = Collections.unmodifiableList(alternatives);
    return type;
  }

  @Override
  public AnnotatedTypeMirror visitIntersectionType(
      IntersectionTypeTree tree, AnnotatedTypeFactory f) {
    // This method is only called for IntersectionTypes in casts.  There is no
    // IntersectionTypeTree
    // for a type variable bound that is an intersection.  See #visitTypeParameter.
    AnnotatedIntersectionType type = (AnnotatedIntersectionType) f.type(tree);
    List<AnnotatedTypeMirror> bounds =
        CollectionsP.mapList((Tree boundTree) -> visit(boundTree, f), tree.getBounds());
    type.setBounds(bounds);
    type.copyIntersectionBoundAnnotations();
    return type;
  }
}
