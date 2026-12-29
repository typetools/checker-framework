package org.checkerframework.framework.type.treeannotator;

import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BinaryTree;
import com.sun.source.tree.CompoundAssignmentTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.UnaryTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.TreePath;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.util.Warner;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeFactory.BinaryArgTypes;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedPrimitiveType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.InternalUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypeKindUtils;
import org.checkerframework.javacutil.TypesUtils;
import org.plumelib.util.MapsP;

/**
 * {@link PropagationTreeAnnotator} adds qualifiers to types where the resulting type is a function
 * of an input type.
 *
 * <p>By default, it applies LUBs, e.g., the result of a binary operation is a LUB of the type of
 * expressions in the binary operation, and likewise for compound operations. It also handles unary
 * expressions, array creation, and casts.
 *
 * <p>{@link PropagationTreeAnnotator} is generally run first by {@link ListTreeAnnotator} since the
 * trees it handles are not usually targets of {@code @DefaultFor}.
 *
 * <p>{@link PropagationTreeAnnotator} does not traverse trees deeply by default.
 *
 * @see TreeAnnotator
 */
public class PropagationTreeAnnotator extends TreeAnnotator {

  private final QualifierHierarchy qualHierarchy;

  /** Creates a {@link PropagationTreeAnnotator} for the given {@code atypeFactory}. */
  public PropagationTreeAnnotator(AnnotatedTypeFactory atypeFactory) {
    super(atypeFactory);
    this.qualHierarchy = atypeFactory.getQualifierHierarchy();
  }

  /**
   * If true, use the assignment context when computing the type of a new array expression. This is
   * a hack to prevent infinite recursion if computing the type of the assignment context includes
   * computing the type of the right-hand side of the assignment. This happens when the assignment
   * is the pseudo-assignment of a method argument to a formal parameter.
   */
  private boolean useAssignmentContext = true;

  /**
   * A mapping from {@code MethodInvocationTree} to the type of its declaration adapted to the call
   * site. This is a cache used when getting the type of a new array expression that is an argument
   * to a method. Getting the call-site-adapted type of a method also gets the type of all the
   * arguments at the call site. (This happens both for resolving polymorphic methods and for method
   * type argument inference.) {@link #useAssignmentContext} is used to prevent infinite recursion
   * and this cache is used to improve performance.
   */
  private final Map<MethodInvocationTree, AnnotatedExecutableType> methodInvocationToType =
      MapsP.createLruCache(300);

  @Override
  public Void visitNewArray(NewArrayTree arrayTree, AnnotatedTypeMirror arrayType) {
    assert arrayType.getKind() == TypeKind.ARRAY
        : "PropagationTreeAnnotator.visitNewArray: should be an array type";

    AnnotatedTypeMirror componentType = ((AnnotatedArrayType) arrayType).getComponentType();
    TypeMirror componentTM = componentType.getUnderlyingType();

    // prev is the lub of the initializers if they exist, otherwise the current component type.
    Set<? extends AnnotationMirror> prev = null;
    if (arrayTree.getInitializers() != null && !arrayTree.getInitializers().isEmpty()) {
      // We have initializers, either with or without an array type.
      // The types of the converted initializers.
      List<AnnotatedTypeMirror> initTypes = new ArrayList<>();

      // TODO (issue #599): This only works at the top level.  It should work at all levels of
      // the array.
      for (ExpressionTree init : arrayTree.getInitializers()) {
        AnnotatedTypeMirror initType = atypeFactory.getAnnotatedType(init);
        // initType might be a typeVariable, so use effectiveAnnotations.
        AnnotationMirrorSet annos = initType.getAnnotations();

        // The type that `annos` describes.
        TypeMirror annosTM = initType.getUnderlyingType();
        // This code may modify `annos` and `annosTM` to account for the conversion of the
        // initializer to the component type.
        boolean initIsPrimitive = TypesUtils.isPrimitive(annosTM);
        if (initIsPrimitive != TypesUtils.isPrimitive(componentTM)) {
          // The initializer is boxed or unboxed (JLS 5.2).
          if (initIsPrimitive) {
            // A primitive initializer is boxed to the component type if that is a boxed
            // primitive, as in `new Integer[] {anInt}`.  A constant initializer might first be
            // narrowed or widened to the component type's primitive type, as in `new Byte[] {1}`
            // and `new Short[] {(byte) 1}` (JLS 5.2).
            TypeKind initKind = annosTM.getKind();
            TypeKind boxedKind =
                TypesUtils.isBoxedPrimitive(componentTM)
                    ? atypeFactory.types.unboxedType(componentTM).getKind()
                    : initKind;
            AnnotatedPrimitiveType converted =
                (AnnotatedPrimitiveType)
                    AnnotatedTypeMirror.createType(
                        atypeFactory.types.getPrimitiveType(boxedKind), atypeFactory, false);
            converted.addAnnotations(convertPrimitive(annos, initKind, boxedKind));
            // `getBoxedType` keeps the boxed class's declared qualifier in each hierarchy that
            // `getBoxedAnnotations` omits.
            AnnotatedDeclaredType boxed = atypeFactory.getBoxedType(converted);
            annos = boxed.getPrimaryAnnotations();
            // `annos` describes the boxed type, such as `Integer`, even if the component type is a
            // supertype of it, such as `Object`.
            annosTM = boxed.getUnderlyingType();
          } else {
            // The initializer is unboxed and might then be widened to the component type, as in
            // `new long[] {anInteger}`.
            annos = unboxAndConvert(initType, componentTM.getKind());
            annosTM = componentTM;
          }
        } else if (initIsPrimitive) {
          // A primitive initializer might be widened or narrowed to the component type, as in
          // `new long[] {aByte}` and `new byte[] {1}` (JLS 5.2).
          annos = convertPrimitive(annos, annosTM.getKind(), componentTM.getKind());
          annosTM = componentTM;
        }

        AnnotatedTypeMirror convertedType =
            AnnotatedTypeMirror.createType(annosTM, atypeFactory, false);
        convertedType.addAnnotations(annos);
        initTypes.add(convertedType);
      }

      // If the component type is relevant, then every initializer contributes to the join, because
      // a read of any element yields a value of a relevant type.  If the component type is
      // irrelevant, such as `Appendable` for the Regex Checker, then an initializer that cannot
      // hold a relevant value contributes only if no initializer can hold one.  Otherwise, its
      // qualifier, which is usually top, would hide those of the other initializers.  An
      // initializer of irrelevant type that can hold a relevant value does contribute:  an
      // `Appendable` might be a `StringBuilder` that is not a regular expression.
      if (!isRelevant(componentTM)
          && initTypes.stream().anyMatch(t -> canHoldRelevantValue(t.getUnderlyingType()))) {
        initTypes.removeIf(t -> !canHoldRelevantValue(t.getUnderlyingType()));
      }
      prev = lubPerHierarchy(initTypes, componentTM);
    } else {
      prev = componentType.getPrimaryAnnotations();
    }

    assert prev != null
        : "PropagationTreeAnnotator.visitNewArray: violated assumption about qualifiers";

    TreePath path = atypeFactory.getPath(arrayTree);
    AnnotatedTypeMirror contextType = null;
    if (path != null && path.getParentPath() != null) {
      Tree parentTree = path.getParentPath().getLeaf();
      if (parentTree instanceof AssignmentTree at) {
        Tree var = at.getVariable();
        contextType = atypeFactory.getAnnotatedType(var);
      } else if (parentTree instanceof VariableTree vt) {
        if (!TreeUtils.isVariableTreeDeclaredUsingVar(vt)) {
          contextType = atypeFactory.getAnnotatedType(parentTree);
        }
      } else if (parentTree instanceof CompoundAssignmentTree cat) {
        Tree var = cat.getVariable();
        contextType = atypeFactory.getAnnotatedType(var);
      } else if (parentTree instanceof ReturnTree) {
        Tree methodTree = TreePathUtil.enclosingMethodOrLambda(path.getParentPath());
        if (methodTree instanceof MethodTree mt) {
          AnnotatedExecutableType methodType = atypeFactory.getAnnotatedType(mt);
          contextType = methodType.getReturnType();
        }
      } else if (parentTree instanceof MethodInvocationTree methodInvocationTree
          && useAssignmentContext) {
        useAssignmentContext = false;
        AnnotatedExecutableType m;
        try {
          if (atypeFactory.shouldCache
              && methodInvocationToType.containsKey(methodInvocationTree)) {
            m = methodInvocationToType.get(methodInvocationTree);
          } else {
            m = atypeFactory.methodFromUse(methodInvocationTree).executableType();
            if (atypeFactory.shouldCache) {
              methodInvocationToType.put(methodInvocationTree, m);
            }
          }
        } finally {
          useAssignmentContext = true;
        }
        for (int i = 0; i < m.getParameterTypes().size(); i++) {
          @SuppressWarnings("interning") // Tree must be exactly the same.
          boolean foundArgument = methodInvocationTree.getArguments().get(i) == arrayTree;
          if (foundArgument) {
            contextType = m.getParameterTypes().get(i);
            break;
          }
        }
      }
    }
    Set<? extends AnnotationMirror> post;

    if (contextType instanceof AnnotatedArrayType) {
      AnnotatedTypeMirror contextComponentType =
          ((AnnotatedArrayType) contextType).getComponentType();
      // Only compare the qualifiers that existed in the array type.
      // Defaulting wasn't performed yet, so prev might have fewer qualifiers than
      // contextComponentType, which would cause a failure.
      // TODO: better solution?
      TypeMirror contextCTM = contextComponentType.getUnderlyingType();
      boolean prevIsSubtype = true;
      for (AnnotationMirror am : prev) {
        if (contextComponentType.hasPrimaryAnnotationInHierarchy(am)
            && !this.qualHierarchy.isSubtypeShallow(
                am,
                contextCTM,
                contextComponentType.getPrimaryAnnotationInHierarchy(am),
                contextCTM)) {
          prevIsSubtype = false;
        }
      }
      // TODO: checking conformance of component kinds is a basic sanity check
      // It fails for array initializer expressions. Those should be handled nicer.
      if (contextComponentType.getKind() == componentType.getKind()
          && (prev.isEmpty()
              || (!contextComponentType.getPrimaryAnnotations().isEmpty() && prevIsSubtype))) {
        post = contextComponentType.getPrimaryAnnotations();
      } else {
        // The type of the array initializers is incompatible with the context type!
        // Somebody else will complain.
        post = prev;
      }
    } else {
      // No context is available - simply use what we have.
      post = prev;
    }
    // TODO (issue #599): This only works at the top level.  It should work at all levels of
    // the array.
    addAnnoOrBound(componentType, post);

    return null;
  }

  /**
   * Returns true if {@code tm} is relevant to the type-checker. If the type factory does not define
   * relevance, then every type is relevant.
   *
   * @param tm a type
   * @return true if {@code tm} is relevant to the type-checker
   */
  private boolean isRelevant(TypeMirror tm) {
    return !(atypeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf)
        || gatf.isRelevant(tm);
  }

  /**
   * Returns true if an expression of type {@code tm} might evaluate to a value of a relevant type.
   *
   * <p>This is true if {@code tm} is relevant or can be cast to a relevant type. For example,
   * {@code Appendable} is irrelevant to the Regex Checker, but its subtype {@code StringBuilder} is
   * relevant.
   *
   * @param tm a type
   * @return true if an expression of type {@code tm} might evaluate to a value of a relevant type
   */
  private boolean canHoldRelevantValue(TypeMirror tm) {
    if (isRelevant(tm)) {
      return true;
    }
    // `tm` is irrelevant, so the type factory defines relevance.
    GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf =
        (GenericAnnotatedTypeFactory<?, ?, ?, ?>) atypeFactory;
    if (gatf.arrayTypesAreRelevant()
        && (TypesUtils.isDeclaredOfName(tm, "java.lang.Cloneable")
            || TypesUtils.isDeclaredOfName(tm, "java.io.Serializable"))) {
      // Other than Object, these are the only non-array supertypes of an array type (JLS 4.10.3).
      return true;
    }
    if (gatf.relevantJavaTypes == null) {
      return false;
    }
    Types javacTypes =
        Types.instance(InternalUtils.getJavacContext(atypeFactory.getProcessingEnv()));
    for (TypeMirror relevantJavaType : gatf.relevantJavaTypes) {
      if (javacTypes.isCastable((Type) tm, (Type) relevantJavaType, new Warner())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the least upper bound, hierarchy by hierarchy, of the primary qualifiers of some types,
   * each of which might lack a qualifier in some hierarchies. Such a type can arise because a
   * conversion hook such as {@link AnnotatedTypeFactory#getUnboxedAnnotations} may omit a
   * hierarchy.
   *
   * <p>In a hierarchy in which at least one type has a qualifier, each type that lacks one
   * contributes the default qualifier for its own type (see {@link
   * AnnotatedTypeFactory#addDefaultAnnotations}), so that the omission does not discard the other
   * types' qualifiers. If no type has a qualifier in a hierarchy, the result also lacks a qualifier
   * in that hierarchy, which is left for the assignment context or for defaulting to supply. A type
   * that lacks a qualifier in a hierarchy, and for which the factory supplies no default, does not
   * contribute to the least upper bound in that hierarchy. The result does not depend on the order
   * of {@code types}, except in a hierarchy whose least upper bound depends on the Java types.
   *
   * <p>Every type contributes to the result, even if some of {@code types} are relevant to the
   * type-checker and others are not.
   *
   * @param types the types whose qualifiers to join, at least one; is not side-effected
   * @param componentTM the array component type, which is the type of the result
   * @return the least upper bound of the qualifiers in the hierarchies where any type has one
   */
  private AnnotationMirrorSet lubPerHierarchy(
      List<AnnotatedTypeMirror> types, TypeMirror componentTM) {
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    boolean componentIsRelevant = isRelevant(componentTM);
    // The types completed with defaults, computed only when needed.
    @Nullable AnnotatedTypeMirror[] completed = new AnnotatedTypeMirror[types.size()];
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      boolean anyHasQualifier = false;
      for (AnnotatedTypeMirror type : types) {
        if (type.hasPrimaryAnnotationInHierarchy(top)) {
          anyHasQualifier = true;
          break;
        }
      }
      if (!anyHasQualifier) {
        continue;
      }
      AnnotationMirror lub = null;
      for (int i = 0; i < types.size(); i++) {
        AnnotatedTypeMirror type = types.get(i);
        AnnotationMirror anno = type.getPrimaryAnnotationInHierarchy(top);
        if (anno == null) {
          AnnotatedTypeMirror completedType = completed[i];
          if (completedType == null) {
            completedType = type.deepCopy();
            atypeFactory.addDefaultAnnotations(completedType);
            completed[i] = completedType;
          }
          anno = completedType.getPrimaryAnnotationInHierarchy(top);
          if (anno == null) {
            continue;
          }
        }
        if (lub == null) {
          lub = anno;
        } else {
          // `lub` describes an array component, not any one initializer, so its type is the
          // component type.  For a hierarchy whose qualifiers depend on the Java type, using an
          // initializer's type, such as `String`, could discard another initializer's qualifier.
          TypeMirror typeTM = type.getUnderlyingType();
          // If the two types passed to `leastUpperBoundShallow` differ in relevance, it returns the
          // qualifier of the relevant one and discards the other.  To join the qualifiers, pass
          // the component type twice in that case.
          TypeMirror annoTM = isRelevant(typeTM) == componentIsRelevant ? typeTM : componentTM;
          lub = qualHierarchy.leastUpperBoundShallow(lub, componentTM, anno, annoTM);
        }
      }
      if (lub != null) {
        result.add(lub);
      }
    }
    return result;
  }

  /**
   * Returns the annotations of the value that results from unboxing a value of type {@code type}
   * (JLS 5.1.8) and then converting it to {@code toKind}.
   *
   * <p>If unboxing conversion applies to {@code type}, then the value unboxes to its own primitive
   * type before any primitive conversion, as when converting an {@code Integer}, or a {@code T
   * extends Integer}, to {@code long}. Otherwise, the value unboxes directly to {@code toKind}.
   * This happens for a cast such as {@code (int) anObject}. It also happens for an array
   * initializer that is a generic method call, such as {@code Collections.max(List.of(1, 2))} in
   * {@code new int[] {Collections.max(List.of(1, 2))}}: while type argument inference for the call
   * is in progress, the type of the call is the method's declared return type, such as {@code T}.
   *
   * @param type a non-primitive type
   * @param toKind the primitive type to convert to, such as {@code long}
   * @return the annotations of the converted value
   */
  private AnnotationMirrorSet unboxAndConvert(AnnotatedTypeMirror type, TypeKind toKind) {
    if (!TypesUtils.isUnboxable(type.getUnderlyingType(), atypeFactory.types)) {
      return atypeFactory.getUnboxedAnnotations(type.getAnnotations(), toKind);
    }
    // `applyUnboxing` takes each hierarchy that `getUnboxedAnnotations` omits from the return type
    // of the unboxing method, such as `Integer.intValue()`.
    AnnotatedPrimitiveType unboxed = atypeFactory.applyUnboxing(type);
    return convertPrimitive(unboxed.getAnnotations(), unboxed.getKind(), toKind);
  }

  /**
   * Returns the annotations that a widening or narrowing primitive conversion (JLS 5.1.2, 5.1.3)
   * from {@code fromKind} to {@code toKind} gives a value whose annotations are {@code annos}, as
   * computed by {@link AnnotatedTypeFactory#getWidenedAnnotations} or {@link
   * AnnotatedTypeFactory#getNarrowedAnnotations}. Returns {@code annos} if the two kinds are the
   * same or if either is not numeric.
   *
   * @param annos the annotations of a value of primitive type {@code fromKind}
   * @param fromKind the primitive type to convert from, such as {@code int}
   * @param toKind the primitive type to convert to, such as {@code long}
   * @return the annotations of the converted value
   */
  private AnnotationMirrorSet convertPrimitive(
      AnnotationMirrorSet annos, TypeKind fromKind, TypeKind toKind) {
    if (fromKind == toKind
        || !TypeKindUtils.isNumericPrimitive(fromKind)
        || !TypeKindUtils.isNumericPrimitive(toKind)) {
      return annos;
    }
    return switch (TypeKindUtils.getPrimitiveConversionKind(fromKind, toKind)) {
      case WIDENING -> atypeFactory.getWidenedAnnotations(annos, fromKind, toKind);
      case NARROWING -> atypeFactory.getNarrowedAnnotations(annos, fromKind, toKind);
      case SAME -> annos;
    };
  }

  @Override
  public Void visitCompoundAssignment(CompoundAssignmentTree tree, AnnotatedTypeMirror type) {
    if (hasPrimaryAnnotationInAllHierarchies(type)) {
      // If the type already has a primary annotation in all hierarchies, then the
      // propagated annotations won't be applied.  So don't compute them.
      return null;
    }
    AnnotatedTypeMirror rhs = atypeFactory.getAnnotatedType(tree.getExpression());
    AnnotatedTypeMirror lhs = atypeFactory.getAnnotatedType(tree.getVariable());
    Set<? extends AnnotationMirror> lubs =
        qualHierarchy.leastUpperBoundsShallow(
            rhs.getAnnotations(),
            rhs.getUnderlyingType(),
            lhs.getAnnotations(),
            lhs.getUnderlyingType());
    type.addMissingAnnotations(lubs);
    return null;
  }

  @Override
  public Void visitBinary(BinaryTree tree, AnnotatedTypeMirror type) {
    if (hasPrimaryAnnotationInAllHierarchies(type)) {
      // If the type already has a primary annotation in all hierarchies, then the
      // propagated annotations won't be applied.  So don't compute them.
      // Also, calling getAnnotatedType on the left and right operands is potentially
      // expensive.
      return null;
    }

    if (!((GenericAnnotatedTypeFactory) atypeFactory).isRelevant(type)) {
      return null;
    }

    BinaryArgTypes argTypes = atypeFactory.binaryTreeArgTypes(tree);
    AnnotatedTypeMirror type1 = argTypes.left();
    AnnotatedTypeMirror type2 = argTypes.right();
    Set<? extends AnnotationMirror> lubs =
        qualHierarchy.leastUpperBoundsShallow(
            type1.getAnnotations(),
            type1.getUnderlyingType(),
            type2.getAnnotations(),
            type2.getUnderlyingType());
    log(
        "%s PTA.visitBinary(%s, %s)%n  argTypes=%s%n  lubs=%s%n",
        atypeFactory.getClass().getSimpleName(), tree, type, argTypes, lubs);
    type.addMissingAnnotations(lubs);
    log("PTA.visitBinary(%s, ...): final type = %s%n", tree, type);

    return null;
  }

  @Override
  public Void visitUnary(UnaryTree tree, AnnotatedTypeMirror type) {
    if (hasPrimaryAnnotationInAllHierarchies(type)) {
      // If the type already has a primary annotation in all hierarchies, then the
      // propagated annotations won't be applied.  So don't compute them.
      return null;
    }

    AnnotatedTypeMirror exp = atypeFactory.getAnnotatedType(tree.getExpression());
    type.addMissingAnnotations(exp.getPrimaryAnnotations());
    return null;
  }

  /*
   * TODO: would this make sense in general?
  @Override
  public Void visitConditionalExpression(ConditionalExpressionTree tree, AnnotatedTypeMirror type) {
      if (!type.isAnnotated()) {
          AnnotatedTypeMirror a = typeFactory.getAnnotatedType(tree.getTrueExpression());
          AnnotatedTypeMirror b = typeFactory.getAnnotatedType(tree.getFalseExpression());
          AnnotationMirrorSet lubs = qualHierarchy.leastUpperBounds(a.getAnnotations(), b.getAnnotations());
          type.replaceAnnotations(lubs);
      }
      return super.visitConditionalExpression(tree, type);
  }*/

  @Override
  public Void visitTypeCast(TypeCastTree tree, AnnotatedTypeMirror type) {
    if (!((GenericAnnotatedTypeFactory) atypeFactory).isRelevant(type)) {
      return null;
    }

    if (hasPrimaryAnnotationInAllHierarchies(type)) {
      // If the type is already has a primary annotation in all hierarchies, then the
      // propagated annotations won't be applied.  So don't compute them.
      log("PTA.visitTypeCast(%s, %s): hasPrimaryAnnotationInAllHierarchies%n", tree, type);
      return null;
    }

    AnnotatedTypeMirror exprType = atypeFactory.getAnnotatedType(tree.getExpression());
    if (type.getKind() == TypeKind.TYPEVAR) {
      if (exprType.getKind() == TypeKind.TYPEVAR) {
        // If both types are type variables, take the direct annotations.
        type.addMissingAnnotations(exprType.getPrimaryAnnotations());
      }
      // else do nothing.
    } else {
      // Use effective annotations from the expression, to get upper bound of type variables.
      AnnotationMirrorSet expressionAnnos = exprType.getAnnotations();
      log(
          "PTA.visitTypeCast(%s, %s): getAnnotations(%s) = %s%n",
          tree, type, exprType, expressionAnnos);

      TypeKind castKind = type.getPrimitiveKind();
      // Unboxing conversion applies to a type variable whose bound is a boxed primitive.
      TypeKind exprKind =
          TypeKindUtils.primitiveOrBoxedToTypeKind(
              TypesUtils.unboxedTypeOrSelf(
                  exprType.getUnderlyingType(), atypeFactory.getProcessingEnv().getTypeUtils()));
      boolean exprIsPrimitive = TypesUtils.isPrimitive(exprType.getUnderlyingType());
      boolean castIsPrimitive = TypesUtils.isPrimitive(type.getUnderlyingType());
      if (castIsPrimitive && !exprIsPrimitive) {
        // A cast of a reference to a primitive type unboxes the expression before any primitive
        // conversion (JLS 5.5).
        expressionAnnos = unboxAndConvert(exprType, type.getKind());
      } else if (castKind != null && exprKind != null) {
        expressionAnnos = convertPrimitive(expressionAnnos, exprKind, castKind);
      }
      // A cast of a primitive to a reference type, such as `(Integer) anInt` or `(Object) anInt`,
      // boxes the primitive (JLS 5.5).  If a primitive conversion preceded the boxing, as in the
      // synthetic cast `(Byte) (b + 1)` that the CFG creates for `b += 1` where `b` is a `Byte`,
      // then the boxed value has the cast's primitive kind.  A cast to a type that is not a boxed
      // primitive, such as `(Object) anInt`, boxes to the expression's primitive kind.
      if (exprIsPrimitive && !castIsPrimitive) {
        TypeKind boxedKind = castKind != null ? castKind : exprType.getKind();
        AnnotatedPrimitiveType converted =
            (AnnotatedPrimitiveType)
                AnnotatedTypeMirror.createType(
                    atypeFactory.types.getPrimitiveType(boxedKind), atypeFactory, false);
        converted.addAnnotations(expressionAnnos);
        // `getBoxedType` keeps the boxed class's declared qualifier in each hierarchy that
        // `getBoxedAnnotations` omits, before the cast type's bound is applied below.
        expressionAnnos = atypeFactory.getBoxedType(converted).getPrimaryAnnotations();
      }

      // If the qualifier on the expression type is a supertype of the qualifier upper bound
      // of the cast type, then apply the bound as the default qualifier rather than the
      // expression qualifier.
      addAnnoOrBound(type, expressionAnnos);
    }

    return null;
  }

  private boolean hasPrimaryAnnotationInAllHierarchies(AnnotatedTypeMirror type) {
    boolean annotated = true;
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      if (type.getAnnotationInHierarchy(top) == null) {
        annotated = false;
      }
    }
    return annotated;
  }

  /**
   * Adds the qualifiers in {@code annos} to {@code type} that are below the qualifier upper bound
   * of type and for which type does not already have an annotation in the same hierarchy. If a
   * qualifier in {@code annos} is above the bound, then the bound is added to {@code type} instead.
   *
   * @param type annotations are added to this type
   * @param annos annotations to add to type
   */
  private void addAnnoOrBound(AnnotatedTypeMirror type, Set<? extends AnnotationMirror> annos) {
    log("addAnnoOrBound(%s, %s)%n", type, annos);
    type.addMissingAnnotations(
        atypeFactory.getQualifierUpperBounds().limitToBound(type.getUnderlyingType(), annos));
    log("addAnnoOrBound#2(%s, %s)%n", type, annos);
  }
}
