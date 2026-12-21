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
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Type.TypeVar;
import com.sun.tools.javac.code.Type.WildcardType;
import com.sun.tools.javac.tree.JCTree.JCWildcard;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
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
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.Types;
import org.checkerframework.checker.interning.qual.FindDistinct;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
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

  /**
   * The prefix trees of member selects whose type {@link #asSuperOfPrefix} is currently viewing as
   * an instance of the class of the enclosing type. Viewing {@code Sub<T>} as a supertype requires
   * the direct supertypes of {@code Sub<T>}, so it can visit the extends clause of {@code Sub},
   * which can contain the same member select, as in {@code class Sub<T> extends
   * Super<Sub<T>.Inner>}. This set prevents infinite recursion in that case.
   */
  private final Set<ExpressionTree> prefixTreesBeingProjected =
      Collections.newSetFromMap(new IdentityHashMap<>());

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
    // `Outer<@Nullable String>.Inner`, has them (see visitMemberSelect).  If the prefix is not the
    // enclosing type, as for `Sub<@Nullable String>.Inner<T>` where `Inner` is a member of
    // `Super`, a superclass of `Sub`, then visitMemberSelect set the enclosing type of `atype` to
    // the prefix viewed as an instance of `Super`, such as `Super<@Nullable String>`.  The type of
    // the base type tree can have a raw enclosing type, so view that enclosing type of `atype` as
    // an instance of the enclosing type of `result`, such as `Super<String>`.  If visitMemberSelect
    // did not set the enclosing type of `atype`, keep the enclosing type of `result`.
    Tree baseTypeTree = tree.getType();
    if (baseTypeTree instanceof AnnotatedTypeTree annotatedBaseTypeTree) {
      baseTypeTree = annotatedBaseTypeTree.getUnderlyingType();
    }
    if (baseTypeTree instanceof MemberSelectTree memberSelectTree
        && result instanceof AnnotatedDeclaredType adt
        && atype instanceof AnnotatedDeclaredType baseDeclaredType) {
      AnnotatedDeclaredType baseEnclosingType = baseDeclaredType.getEnclosingType();
      AnnotatedDeclaredType resultEnclosingType = adt.getEnclosingType();
      ExpressionTree prefixTree = memberSelectTree.getExpression();
      if (baseEnclosingType != null && resultEnclosingType != null) {
        TypeMirror resultEnclosingTM = resultEnclosingType.getUnderlyingType();
        if (TreeUtils.prefixIsEnclosingType(prefixTree, resultEnclosingTM, f.types)) {
          adt.setEnclosingType(baseEnclosingType);
        } else if (prefixIsSubtypeOfEnclosingType(prefixTree, resultEnclosingTM, f.types)) {
          AnnotatedDeclaredType projected =
              asSuperOfPrefix(prefixTree, baseEnclosingType, resultEnclosingType, f);
          if (projected != null) {
            adt.setEnclosingType(projected);
          }
        }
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

      // This method is called for Identifier, MemberSelect and UnionType trees,
      // none of which are declarations.  But `cls.getTypeParameters()` returns a list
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
   * Replaces each type variable that is a type argument of an enclosing type of {@code type} by the
   * type variable that {@link #getTypeVariableFromDeclaration} returns, which has the annotations
   * written on the bounds in the type variable's declaration.
   *
   * <p>A tree that does not write the enclosing type, such as {@code Inner} within the body of
   * {@code class Outer<T extends @Nullable Object>}, denotes a type whose enclosing type, {@code
   * Outer<T>}, comes from javac rather than from a tree. Without this method, the bounds of {@code
   * T} in that enclosing type would lack {@code @Nullable} and would receive default annotations
   * instead, so subtyping would find {@code Outer<T>.Inner} incompatible with itself.
   *
   * @param type a type that a tree denotes without writing its enclosing type
   * @param f a type factory
   */
  private void useDeclaredBoundsInEnclosingTypes(
      AnnotatedDeclaredType type, AnnotatedTypeFactory f) {
    for (AnnotatedDeclaredType enclosingType = type.getEnclosingType();
        enclosingType != null;
        enclosingType = enclosingType.getEnclosingType()) {
      List<AnnotatedTypeMirror> typeArgs = enclosingType.getTypeArguments();
      if (typeArgs.stream().noneMatch(ta -> ta.getKind() == TypeKind.TYPEVAR)) {
        continue;
      }
      List<AnnotatedTypeMirror> newTypeArgs =
          CollectionsP.mapList(
              (AnnotatedTypeMirror ta) ->
                  ta.getKind() == TypeKind.TYPEVAR
                      ? getTypeVariableFromDeclaration((AnnotatedTypeVariable) ta, f)
                      : ta,
              typeArgs);
      enclosingType.setTypeArguments(newTypeArgs);
    }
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
   * <p>If the member class is inherited, then {@code prefixTree} is not the enclosing type. For
   * example, if {@code Inner} is a member of {@code Super} and {@code Sub<T>} extends {@code
   * Super<T>}, then the enclosing type of {@code Sub<@Nullable String>.Inner} is {@code
   * Super<@Nullable String>}. In that case, this method replaces the enclosing type of {@code type}
   * by the type that {@code prefixTree} denotes, viewed as an instance of the class of the
   * enclosing type (see {@link #prefixIsSubtypeOfEnclosingType}).
   *
   * <p>Does nothing if {@code type} has no enclosing type, as for {@code Outer.StaticNested} where
   * {@code StaticNested} is a static nested class, or if {@code prefixTree} is neither the
   * enclosing type (see {@link TreeUtils#prefixIsEnclosingType}) nor a non-raw subtype of it, as
   * for the package name {@code java.util} in {@code java.util.List}.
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
    if (enclosingType == null) {
      return;
    }
    TypeMirror enclosingTM = enclosingType.getUnderlyingType();
    boolean prefixIsEnclosingType =
        TreeUtils.prefixIsEnclosingType(prefixTree, enclosingTM, f.types);
    if (!prefixIsEnclosingType
        && !prefixIsSubtypeOfEnclosingType(prefixTree, enclosingTM, f.types)) {
      return;
    }
    AnnotatedTypeMirror annotatedPrefixType = visit(prefixTree, f);
    if (annotatedPrefixType.getKind() != TypeKind.DECLARED) {
      return;
    }
    if (prefixIsEnclosingType) {
      type.setEnclosingType((AnnotatedDeclaredType) annotatedPrefixType);
    } else {
      // Viewing the prefix as an instance of the class of the enclosing type applies the defaults
      // of that class (see GenericAnnotatedTypeFactory#postDirectSuperTypes) to the type arguments
      // that the prefix writes without annotations.  Those type arguments should instead receive
      // the defaults at the use site, as they do in the direct form, such as `Super<String>.Inner`.
      // So, apply the use-site defaults to a copy of the prefix type first.  The defaults of the
      // class of the enclosing type add annotations only where none are present.  Before the
      // factory sets its current compilation unit, as while it parses ajava files, the prefix has
      // no lexical scope, and the factory applies no defaults (see
      // GenericAnnotatedTypeFactory#addComputedTypeAnnotations).
      AnnotatedTypeMirror prefixWithDefaults = annotatedPrefixType;
      if (f instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf
          && gatf.defaults != null
          && gatf.root != null) {
        prefixWithDefaults = annotatedPrefixType.deepCopy();
        gatf.defaults.annotateTypeTreeInLexicalScope(prefixTree, prefixWithDefaults);
      }
      AnnotatedDeclaredType projected =
          asSuperOfPrefix(prefixTree, prefixWithDefaults, enclosingType, f);
      if (projected != null) {
        // The primary annotations of the enclosing type are those written in the prefix; the
        // defaults for them are applied later, as for any enclosing type.
        projected.clearPrimaryAnnotations();
        projected.addAnnotations(annotatedPrefixType.getPrimaryAnnotations());
        type.setEnclosingType(projected);
      }
    }
  }

  /**
   * Returns {@code prefixType}, the type of {@code prefixTree}, viewed as an instance of the class
   * of {@code enclosingType}. Returns null if this method is already computing that for {@code
   * prefixTree}, which happens when the extends clause of the prefix's class contains the member
   * select itself, as in {@code class Sub<T> extends Super<Sub<T>.Inner>}. In that case, the caller
   * should keep the enclosing type that it has.
   *
   * @param prefixTree the prefix of a member select, such as {@code Sub<String>} in {@code
   *     Sub<String>.Inner}
   * @param prefixType the type of {@code prefixTree}, or a type computed from it
   * @param enclosingType the enclosing type of the member class that the member select denotes
   * @param f a type factory
   * @return {@code prefixType} viewed as an instance of the class of {@code enclosingType}, or null
   *     on re-entry for {@code prefixTree}
   */
  private @Nullable AnnotatedDeclaredType asSuperOfPrefix(
      ExpressionTree prefixTree,
      AnnotatedTypeMirror prefixType,
      AnnotatedDeclaredType enclosingType,
      AnnotatedTypeFactory f) {
    if (!prefixTreesBeingProjected.add(prefixTree)) {
      return null;
    }
    try {
      return AnnotatedTypes.asSuper(f, prefixType, enclosingType);
    } finally {
      prefixTreesBeingProjected.remove(prefixTree);
    }
  }

  /**
   * Returns true if {@code prefixTree} denotes a non-raw declared type whose erasure is a proper
   * subtype of the erasure of {@code enclosingType}. This is the case if the member class that the
   * member select denotes is inherited: for example, if {@code Inner} is a member of {@code Super}
   * and {@code Sub<T>} extends {@code Super<T>}, then the prefix {@code Sub<String>} of {@code
   * Sub<String>.Inner} is a subtype of the enclosing type {@code Super<String>}. The type that the
   * prefix denotes, viewed as an instance of the class of {@code enclosingType}, is the enclosing
   * type.
   *
   * <p>If the prefix is raw, as is {@code Sub} in {@code Sub.Inner}, then the enclosing type is raw
   * and the prefix has no type arguments to contribute, so this method returns false.
   *
   * @param prefixTree the prefix of a member select, such as {@code Sub<String>} in {@code
   *     Sub<String>.Inner}
   * @param enclosingType the enclosing type of the member class that the member select denotes,
   *     such as {@code Super<String>}
   * @param types the type utilities
   * @return true if {@code prefixTree} denotes a non-raw declared type whose erasure is a proper
   *     subtype of the erasure of {@code enclosingType}
   */
  private static boolean prefixIsSubtypeOfEnclosingType(
      ExpressionTree prefixTree, TypeMirror enclosingType, Types types) {
    TypeMirror prefixType = TreeUtils.typeOf(prefixTree);
    return prefixType != null
        && prefixType.getKind() == TypeKind.DECLARED
        && !((Type) prefixType).isRaw()
        && !TypesUtils.isErasedSameType(prefixType, enclosingType, types)
        && TypesUtils.isErasedSubtype(prefixType, enclosingType, types);
  }

  @Override
  public AnnotatedTypeMirror visitUnionType(UnionTypeTree tree, AnnotatedTypeFactory f) {
    AnnotatedTypeMirror type = f.type(tree);

    if (type.getKind() == TypeKind.TYPEVAR) {
      return getTypeVariableFromDeclaration((AnnotatedTypeVariable) type, f);
    }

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
