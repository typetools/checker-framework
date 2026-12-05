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
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.framework.type.QualifierHierarchy;
import org.checkerframework.javacutil.AnnotationMirrorSet;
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
      // Only a GenericAnnotatedTypeFactory can determine whether a type is relevant.  For any
      // other factory, every initializer is equally relevant.
      @Nullable GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf =
          atypeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> g ? g : null;
      // The type that `prev` describes:  a relevant type if any initializer so far has one.  The
      // first initializer sets it.
      TypeMirror prevTM = componentTM;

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
            // narrowed to the component type's primitive type, as in `new Byte[] {1}` (JLS 5.2).
            TypeKind initKind = annosTM.getKind();
            TypeKind boxedKind =
                TypesUtils.isBoxedPrimitive(componentTM)
                    ? atypeFactory.types.unboxedType(componentTM).getKind()
                    : initKind;
            annos =
                atypeFactory.getBoxedAnnotations(
                    convertPrimitive(annos, initKind, boxedKind), boxedKind);
            // `annos` describes the boxed type, such as `Integer`, even if the component type is a
            // supertype of it, such as `Object`.
            annosTM =
                atypeFactory
                    .types
                    .boxedClass(atypeFactory.types.getPrimitiveType(boxedKind))
                    .asType();
          } else {
            // A boxed initializer is unboxed to its own primitive type, which might then be
            // widened to the component type, as in `new long[] {anInteger}` (JLS 5.1.8, 5.1.2).
            TypeKind unboxedKind = unboxedKind(annosTM, componentTM);
            annos =
                convertPrimitive(
                    atypeFactory.getUnboxedAnnotations(annos, unboxedKind),
                    unboxedKind,
                    componentTM.getKind());
            annosTM = componentTM;
          }
        } else if (initIsPrimitive) {
          // A primitive initializer might be widened or narrowed to the component type, as in
          // `new long[] {aByte}` and `new byte[] {1}` (JLS 5.2).
          annos = convertPrimitive(annos, annosTM.getKind(), componentTM.getKind());
          annosTM = componentTM;
        }

        // The join is independent of the order of the initializers:  if any initializer has a
        // relevant type, the join is the LUB of the initializers that have relevant types (an
        // initializer that has an irrelevant type, such as a boxed `Integer` for a checker that
        // ignores `Integer`, contributes nothing, not even a hierarchy that its qualifiers lack).
        // Otherwise, it is the LUB of all initializers.
        if (prev == null) {
          prev = annos;
          prevTM = annosTM;
        } else {
          boolean prevIsRelevant = gatf == null || gatf.isRelevant(prevTM);
          boolean annosIsRelevant = gatf == null || gatf.isRelevant(annosTM);
          if (prevIsRelevant == annosIsRelevant) {
            prev = lubPerHierarchy(prev, prevTM, annos, annosTM);
          } else if (annosIsRelevant) {
            prev = annos;
            prevTM = annosTM;
          }
        }
      }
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
   * Returns the least upper bound, hierarchy by hierarchy, of two sets of qualifiers that might
   * each lack a qualifier in some hierarchies. Such a set can arise because a conversion hook such
   * as {@link AnnotatedTypeFactory#getBoxedAnnotations} may omit a hierarchy.
   *
   * <p>If one set lacks a qualifier in a hierarchy in which the other set has one, the missing
   * qualifier is the default for its type (see {@link AnnotatedTypeFactory#addDefaultAnnotations}),
   * so that the omission does not discard the other set's qualifier. If both sets lack a qualifier
   * in a hierarchy, or if the factory supplies no default, the result also lacks a qualifier in
   * that hierarchy. Thus, the qualifier in that hierarchy is left for the assignment context or for
   * defaulting to supply, just as {@link AnnotatedTypeFactory#getBoxedType} leaves an omitted
   * hierarchy unannotated. When both sets are complete, the result is the same as that of {@link
   * QualifierHierarchy#leastUpperBoundsShallow}.
   *
   * @param annos1 a set of qualifiers, at most one per hierarchy
   * @param tm1 the type on which {@code annos1} appear
   * @param annos2 a set of qualifiers, at most one per hierarchy
   * @param tm2 the type on which {@code annos2} appear
   * @return the least upper bound of the qualifiers in the hierarchies where either set has one
   */
  private AnnotationMirrorSet lubPerHierarchy(
      Set<? extends AnnotationMirror> annos1,
      TypeMirror tm1,
      Set<? extends AnnotationMirror> annos2,
      TypeMirror tm2) {
    AnnotationMirrorSet result = new AnnotationMirrorSet();
    // The sets completed with defaults, computed only when needed.
    Set<? extends AnnotationMirror> completed1 = null;
    Set<? extends AnnotationMirror> completed2 = null;
    for (AnnotationMirror top : qualHierarchy.getTopAnnotations()) {
      AnnotationMirror a1 = qualHierarchy.findAnnotationInHierarchy(annos1, top);
      AnnotationMirror a2 = qualHierarchy.findAnnotationInHierarchy(annos2, top);
      if (a1 == null && a2 != null) {
        if (completed1 == null) {
          completed1 = completeWithDefaults(annos1, tm1);
        }
        a1 = qualHierarchy.findAnnotationInHierarchy(completed1, top);
      } else if (a2 == null && a1 != null) {
        if (completed2 == null) {
          completed2 = completeWithDefaults(annos2, tm2);
        }
        a2 = qualHierarchy.findAnnotationInHierarchy(completed2, top);
      }
      if (a1 != null && a2 != null) {
        AnnotationMirror lub = qualHierarchy.leastUpperBoundShallow(a1, tm1, a2, tm2);
        if (lub != null) {
          result.add(lub);
        }
      }
    }
    return result;
  }

  /**
   * Returns {@code annos}, plus the default qualifier for {@code tm} in each hierarchy in which
   * {@code annos} lacks a qualifier (see {@link AnnotatedTypeFactory#addDefaultAnnotations}). The
   * result still lacks a qualifier in a hierarchy for which the factory supplies no default.
   *
   * @param annos a set of qualifiers, at most one per hierarchy; is not side-effected
   * @param tm the type on which {@code annos} appear
   * @return {@code annos} completed with the defaults for {@code tm}
   */
  private Set<? extends AnnotationMirror> completeWithDefaults(
      Set<? extends AnnotationMirror> annos, TypeMirror tm) {
    AnnotatedTypeMirror type = AnnotatedTypeMirror.createType(tm, atypeFactory, false);
    type.addAnnotations(annos);
    atypeFactory.addDefaultAnnotations(type);
    return type.getPrimaryAnnotations();
  }

  /**
   * Returns the kind of the primitive type that a value of type {@code type} unboxes to when it is
   * converted to {@code primitiveTarget}. If {@code type} is not a boxed primitive, nor a type
   * variable or intersection type whose bound is one, returns the kind of {@code primitiveTarget}.
   * For example, for {@code Object} and {@code int}, returns {@code int}: the cast {@code (int)
   * anObject} casts its operand to {@code Integer} and then unboxes it (JLS 5.5).
   *
   * @param type a non-primitive type, such as {@code Integer} or a type variable whose bound is a
   *     boxed primitive
   * @param primitiveTarget the primitive type that the value is converted to, such as the component
   *     type of an array being created or the type of a cast
   * @return the kind of the primitive type that {@code type} unboxes to
   */
  private TypeKind unboxedKind(TypeMirror type, TypeMirror primitiveTarget) {
    // Erase `type` so that a type variable or intersection type unboxes to the primitive type of
    // its boxed-primitive bound.
    TypeMirror erased = atypeFactory.types.erasure(type);
    return TypesUtils.isBoxedPrimitive(erased)
        ? atypeFactory.types.unboxedType(erased).getKind()
        : primitiveTarget.getKind();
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
      TypeKind exprKind = exprType.getPrimitiveKind();
      boolean exprIsPrimitive = TypesUtils.isPrimitive(exprType.getUnderlyingType());
      boolean castIsPrimitive = TypesUtils.isPrimitive(type.getUnderlyingType());
      if (castIsPrimitive && !exprIsPrimitive) {
        // A cast of a reference to a primitive type unboxes the expression before any primitive
        // conversion (JLS 5.5).  The expression unboxes to its own primitive type, as in
        // `(long) anInteger` or `(long) t` where `T extends Integer`, or, if its type is not a
        // boxed primitive, to the cast type, as in `(int) anObject`.
        exprKind = unboxedKind(exprType.getUnderlyingType(), type.getUnderlyingType());
        expressionAnnos = atypeFactory.getUnboxedAnnotations(expressionAnnos, exprKind);
      }
      if (castKind != null && exprKind != null) {
        expressionAnnos = convertPrimitive(expressionAnnos, exprKind, castKind);
      }
      // A cast of a primitive to a reference type, such as `(Integer) anInt` or `(Object) anInt`,
      // boxes the primitive (JLS 5.5).  If a primitive conversion preceded the boxing, as in the
      // synthetic cast `(Byte) (b + 1)` that the CFG creates for `b += 1` where `b` is a `Byte`,
      // then the boxed value has the cast's primitive kind.  A cast to a type that is not a boxed
      // primitive, such as `(Object) anInt`, boxes to the expression's primitive kind.
      if (exprIsPrimitive && !castIsPrimitive) {
        TypeKind boxedKind = castKind != null ? castKind : exprType.getKind();
        expressionAnnos = atypeFactory.getBoxedAnnotations(expressionAnnos, boxedKind);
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
