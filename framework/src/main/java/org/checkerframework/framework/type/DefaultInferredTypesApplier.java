package org.checkerframework.framework.type;

import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationMirrorSet;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;

/** Utility class for applying the annotations inferred by dataflow to a given type. */
public class DefaultInferredTypesApplier {

  // At the moment, only Inference uses the omitSubtypingCheck option.
  // In actuality the subtyping check should be unnecessary since inferred
  // types should be subtypes of their declaration.
  private final boolean omitSubtypingCheck;

  private final QualifierHierarchy hierarchy;
  private final AnnotatedTypeFactory factory;

  public DefaultInferredTypesApplier(QualifierHierarchy hierarchy, AnnotatedTypeFactory factory) {
    this(false, hierarchy, factory);
  }

  public DefaultInferredTypesApplier(
      boolean omitSubtypingCheck, QualifierHierarchy hierarchy, AnnotatedTypeFactory factory) {
    this.omitSubtypingCheck = omitSubtypingCheck;
    this.hierarchy = hierarchy;
    this.factory = factory;
  }

  /**
   * For each top in the qualifier hierarchy, traverses inferred and copies the required annotations
   * over to type. An inferred annotation is copied if it is a subtype of the annotation of {@code
   * type}, or if the only common subtype of the two is the bottom qualifier.
   *
   * @param type the type to which annotations are being applied
   * @param inferredSet the type inferred by dataflow
   * @param inferredTypeMirror underlying inferred type
   */
  public void applyInferredType(
      AnnotatedTypeMirror type, AnnotationMirrorSet inferredSet, TypeMirror inferredTypeMirror) {
    if (inferredSet == null) {
      return;
    }
    while (true) {
      // Dataflow might infer a wildcard that extends a type variable for types that are actually
      // type variables.  Use the type variable instead.
      if (inferredTypeMirror.getKind() == TypeKind.WILDCARD
          && ((WildcardType) inferredTypeMirror).getExtendsBound() != null) {
        inferredTypeMirror = ((WildcardType) inferredTypeMirror).getExtendsBound();
        continue;
      }
      // Use the type variable that bounds the wildcard of a captured type variable, such as `U`
      // for the type of `list.get(0)` where `list` is a `List<? extends U>`, because a captured
      // type variable has no declaration from which to read the upper bound's annotations.
      if (inferredTypeMirror.getKind() == TypeKind.TYPEVAR) {
        WildcardType capturedWildcard =
            TypesUtils.getCapturedWildcard((TypeVariable) inferredTypeMirror);
        if (capturedWildcard != null
            && capturedWildcard.getExtendsBound() != null
            && capturedWildcard.getExtendsBound().getKind() == TypeKind.TYPEVAR) {
          inferredTypeMirror = capturedWildcard.getExtendsBound();
          continue;
        }
      }
      break;
    }
    for (AnnotationMirror top : hierarchy.getTopAnnotations()) {
      AnnotationMirror inferred = hierarchy.findAnnotationInHierarchy(inferredSet, top);

      apply(type, inferred, inferredTypeMirror, top);
    }
  }

  private void apply(
      AnnotatedTypeMirror type,
      AnnotationMirror inferred,
      TypeMirror inferredTypeMirror,
      AnnotationMirror top) {
    AnnotationMirror primary = type.getPrimaryAnnotationInHierarchy(top);
    if (inferred != null
        && primary != null
        && hierarchy.onlyCommonSubtypeIsBottom(inferred, primary)) {
      // Both annotations are true facts.  Dataflow has already determined that the inferred one
      // takes precedence.
      type.replaceAnnotation(hierarchy.combineFacts(inferred, primary));
      return;
    }
    if (inferred == null) {

      if (primary == null) {
        // Type doesn't have a primary either, nothing to remove
      } else if (type.getKind() == TypeKind.TYPEVAR) {
        removePrimaryAnnotationTypeVar(
            (AnnotatedTypeVariable) type, inferredTypeMirror, top, primary);
      } else {
        removePrimaryTypeVarApplyUpperBound(type, inferredTypeMirror, top, primary);
      }
    } else {
      if (primary == null) {
        AnnotationMirrorSet lowerbounds =
            AnnotatedTypes.findEffectiveLowerBoundAnnotations(hierarchy, type);
        primary = hierarchy.findAnnotationInHierarchy(lowerbounds, top);
      }
      if ((omitSubtypingCheck
          || hierarchy.isSubtypeShallow(
              inferred, inferredTypeMirror, primary, type.getUnderlyingType()))) {
        type.replaceAnnotation(inferred);
      }
    }
  }

  private void removePrimaryTypeVarApplyUpperBound(
      AnnotatedTypeMirror type,
      TypeMirror inferredTypeMirror,
      AnnotationMirror top,
      AnnotationMirror notInferred) {
    if (inferredTypeMirror.getKind() != TypeKind.TYPEVAR) {
      throw new BugInCF("Inferred value should not be missing annotations: " + inferredTypeMirror);
    }
    if (TypesUtils.isCapturedTypeVariable(inferredTypeMirror)) {
      return;
    }

    TypeVariable typeVar = (TypeVariable) inferredTypeMirror;
    AnnotatedTypeVariable typeVariableDecl =
        (AnnotatedTypeVariable) factory.getAnnotatedType(typeVar.asElement());
    AnnotationMirror upperBound = typeVariableDecl.getAnnotationInHierarchy(top);

    if (omitSubtypingCheck
        || hierarchy.isSubtypeShallow(upperBound, typeVar, notInferred, type.getUnderlyingType())) {
      type.replaceAnnotation(upperBound);
    }
  }

  private void removePrimaryAnnotationTypeVar(
      AnnotatedTypeVariable annotatedTypeVariable,
      TypeMirror inferredTypeMirror,
      AnnotationMirror top,
      AnnotationMirror previousAnnotation) {
    if (inferredTypeMirror.getKind() != TypeKind.TYPEVAR) {
      throw new BugInCF("Missing annos");
    }
    TypeVariable typeVar = (TypeVariable) inferredTypeMirror;
    AnnotatedTypeVariable typeVariableDecl =
        (AnnotatedTypeVariable) factory.getAnnotatedType(typeVar.asElement());
    AnnotationMirror upperBound = typeVariableDecl.getAnnotationInHierarchy(top);
    if (omitSubtypingCheck
        || hierarchy.isSubtypeShallow(
            upperBound,
            typeVariableDecl.getUnderlyingType(),
            previousAnnotation,
            annotatedTypeVariable.getUnderlyingType())) {
      annotatedTypeVariable.removePrimaryAnnotationInHierarchy(top);
      AnnotationMirror ub = typeVariableDecl.getUpperBound().getPrimaryAnnotationInHierarchy(top);
      apply(annotatedTypeVariable.getUpperBound(), ub, typeVar.getUpperBound(), top);
      AnnotationMirror lb = typeVariableDecl.getLowerBound().getPrimaryAnnotationInHierarchy(top);
      apply(annotatedTypeVariable.getLowerBound(), lb, typeVar.getLowerBound(), top);
    }
  }
}
