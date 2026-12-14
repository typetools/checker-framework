package org.checkerframework.framework.type;

import com.sun.source.tree.AnnotationTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import java.util.Collections;
import java.util.List;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationUtils;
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
      result = f.type(variableTree);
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
      // The other function types are found from the lambda's target type, which for an argument
      // is determined by inference, so do not look for them while an inference is running.
      boolean inferenceIsRunning = funcTypeParam != null;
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
      AnnotatedTypeMirror result;
      if (TypesUtils.isErasedSubtype(
          funcTypeParam.underlyingType, lambdaParam.underlyingType, f.types)) {
        result = AnnotatedTypes.asSuper(f, funcTypeParam, lambdaParam);
      } else {
        result = funcTypeParam;
      }
      if (inferenceIsRunning) {
        return result;
      }
      return lubWithOtherFunctionTypes(f, result, lambdaDecl, index);
    }
    return null;
  }

  /**
   * Returns the least upper bound of {@code paramType} and the types of the corresponding
   * parameters of the other methods through which a call can run {@code lambda}, as {@link
   * AnnotatedTypeFactory#getOtherFunctionTypes} returns them. A call through any of those methods
   * runs the lambda, so the parameter must accept the argument of each of them. For example, for
   * {@code (Wide & Narrow) s -> ""}, or for {@code Both b = s -> ""} where {@code interface Both
   * extends Wide, Narrow {}}, if {@code Wide.get} takes a {@code @Nullable String} and {@code
   * Narrow.get} takes a {@code String}, then the type of {@code s} is {@code @Nullable String}.
   *
   * <p>TODO: The least upper bound of two wildcards with lower bounds takes the greatest lower
   * bound of only the primary qualifiers of the lower bounds, not of their type arguments. So for
   * parameter types {@code List<? super View<String>>} and {@code List<? super View<@Nullable
   * String>>}, where {@code View} is covariant, the result is {@code List<? super View<@Nullable
   * String>>} rather than {@code List<? super View<String>>}, and the lambda can be reported to be
   * incompatible with the first parameter type. That is a limitation of {@link
   * AnnotatedTypes#leastUpperBound}, not specific to lambda parameters.
   *
   * <p>TODO: Likewise, the least upper bound of two parameter types whose invariant type arguments
   * have different qualifiers combines those type arguments in place. So for parameter types {@code
   * List<String>} and {@code List<@Nullable String>}, the result is {@code List<@Nullable String>},
   * which is not a supertype of {@code List<String>}, and the lambda is reported to be incompatible
   * with the first parameter type ({@code lambda.param}) even if it ignores its argument. No type
   * that has the Java type of the parameter accepts both arguments, so avoiding this requires a
   * parameter type with a wildcard type argument, such as {@code List<? extends @Nullable String>},
   * or checking the lambda's body once for each function type.
   *
   * @param f the annotated type factory
   * @param paramType the type of the lambda parameter, derived from the function type of the lambda
   * @param lambda an implicitly typed lambda
   * @param index the index of the parameter in {@code lambda}
   * @return the type of the lambda parameter, accounting for every method through which a call can
   *     run {@code lambda}
   */
  private static AnnotatedTypeMirror lubWithOtherFunctionTypes(
      AnnotatedTypeFactory f,
      AnnotatedTypeMirror paramType,
      LambdaExpressionTree lambda,
      int index) {
    AnnotatedTypeMirror result = paramType;
    for (AnnotatedTypeFactory.FnInterfaceAndType other : f.getOtherFunctionTypes(lambda)) {
      AnnotatedTypeMirror otherParam = other.functionType().getParameterTypes().get(index);
      if (!TypesUtils.isErasedSubtype(
          otherParam.getUnderlyingType(), result.getUnderlyingType(), f.types)) {
        continue;
      }
      otherParam = AnnotatedTypes.asSuper(f, otherParam, result);
      result = AnnotatedTypes.leastUpperBound(f, result, otherParam, result.getUnderlyingType());
    }
    return result;
  }
}
