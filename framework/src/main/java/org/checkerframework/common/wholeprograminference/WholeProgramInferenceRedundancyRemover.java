package org.checkerframework.common.wholeprograminference;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.modifiability.qual.Modifiable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedArrayType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.GenericAnnotatedTypeFactory;
import org.checkerframework.javacutil.AnnotationUtils;

/**
 * Removes inferred qualifiers that are redundant: a qualifier is redundant at a location if the
 * location has that qualifier even when no annotation is written there. Whole-program inference
 * omits redundant qualifiers from the files that it writes.
 */
/*package*/ final class WholeProgramInferenceRedundancyRemover {

  /** The type factory whose qualifiers and defaults are used. */
  private final AnnotatedTypeFactory atypeFactory;

  /**
   * Maps a declaration to the type that it has when no annotation is written on it, or to null if
   * that type is not known. The defaults do not change during a compilation, so each type is
   * computed only once.
   */
  private final @Modifiable Map<Element, @Nullable AnnotatedTypeMirror> defaultedTypes =
      new HashMap<>();

  /**
   * Creates a new WholeProgramInferenceRedundancyRemover.
   *
   * @param atypeFactory a type factory, whose qualifiers and defaults are used
   */
  /*package*/ WholeProgramInferenceRedundancyRemover(AnnotatedTypeFactory atypeFactory) {
    this.atypeFactory = atypeFactory;
  }

  /**
   * Removes from {@code atm}, the inferred type of {@code elt}, each primary annotation, and each
   * annotation on an array component type at any depth, that would be redundant.
   *
   * @param atm the inferred type of {@code elt}, which this method side-effects
   * @param elt a field or formal parameter
   * @param declarationAnnotations the declaration annotations that whole-program inference inferred
   *     for {@code elt}, or null if there are none
   */
  /*package*/ void removeRedundantAnnotations(
      AnnotatedTypeMirror atm,
      Element elt,
      @Nullable Collection<? extends AnnotationMirror> declarationAnnotations) {
    removeRedundantAnnotationsUsingDefaulted(atm, defaultedType(elt), declarationAnnotations);
  }

  /**
   * Removes from {@code returnType}, the inferred return type of {@code methodElt}, each primary
   * annotation, and each annotation on an array component type at any depth, that would be
   * redundant.
   *
   * @param returnType the inferred return type of {@code methodElt}, which this method side-effects
   * @param methodElt a method
   * @param declarationAnnotations the declaration annotations that whole-program inference inferred
   *     for {@code methodElt}, or null if there are none
   */
  /*package*/ void removeRedundantReturnTypeAnnotations(
      AnnotatedTypeMirror returnType,
      ExecutableElement methodElt,
      @Nullable Collection<? extends AnnotationMirror> declarationAnnotations) {
    removeRedundantAnnotationsUsingDefaulted(
        returnType, defaultedReturnType(methodElt), declarationAnnotations);
  }

  /**
   * Removes from {@code receiverType}, the inferred receiver type of {@code methodElt}, each
   * primary annotation that would be redundant.
   *
   * @param receiverType the inferred receiver type of {@code methodElt}, which this method
   *     side-effects
   * @param methodElt a method or constructor
   */
  /*package*/ void removeRedundantReceiverAnnotations(
      AnnotatedTypeMirror receiverType, ExecutableElement methodElt) {
    removeRedundantAnnotationsUsingDefaulted(receiverType, defaultedReceiverType(methodElt), null);
  }

  /**
   * Returns true if {@code anno} is an alias for a type qualifier of the type factory.
   *
   * @param anno a declaration annotation that whole-program inference has inferred
   * @return true if {@code anno} is an alias for a type qualifier
   */
  /*package*/ boolean isAliasForTypeQualifier(AnnotationMirror anno) {
    AnnotationMirror canonical = atypeFactory.canonicalAnnotation(anno);
    return !AnnotationUtils.areSameByName(canonical, anno)
        && atypeFactory.isSupportedQualifier(canonical);
  }

  /**
   * Returns the type that {@code elt} has when no annotation is written on it: its Java type, with
   * the annotations that the type factory computes for it, such as the defaults that
   * {@code @DefaultQualifier} and {@code @DefaultFor} annotations specify. The result must not be
   * side-effected.
   *
   * <p>Returns null if conservative defaults for unchecked code apply to {@code elt}. Whole-program
   * inference annotates the files that it writes as checked code (for example, it writes
   * {@code @AnnotatedFor} in an ajava file), so different defaults apply when the files are read.
   *
   * @param elt a field, method, constructor, or formal parameter
   * @return the type that {@code elt} has when no annotation is written on it, or null if that type
   *     is not known
   */
  /*package*/ @Nullable AnnotatedTypeMirror defaultedType(Element elt) {
    if (defaultedTypes.containsKey(elt)) {
      return defaultedTypes.get(elt);
    }
    AnnotatedTypeMirror result;
    if (atypeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> gatf
        && gatf.applyConservativeDefaults(elt)) {
      result = null;
    } else {
      result = AnnotatedTypeMirror.createType(elt.asType(), atypeFactory, false);
      if (result instanceof AnnotatedExecutableType methodType) {
        methodType.setElement((ExecutableElement) elt);
      }
      if (elt.getKind() == ElementKind.PARAMETER
          && atypeFactory instanceof GenericAnnotatedTypeFactory<?, ?, ?, ?> genericFactory) {
        // When the type of a method is read, DefaultForTypeAnnotator#visitExecutable applies the
        // name-based defaults (@DefaultFor(names=...)) to each formal parameter before the
        // type-based defaults, so a name-based default takes precedence.  Reading the type of the
        // parameter element applies them in the opposite order.  Callers of the method see the
        // method's type, so apply the name-based default first here as well.  The remaining
        // defaults, including any @DefaultQualifier written on the parameter declaration, are
        // applied below and do not override it.
        genericFactory
            .getDefaultForTypeAnnotator()
            .defaultTypeFromName(result, elt.getSimpleName().toString());
      }
      atypeFactory.addComputedTypeAnnotations(elt, result);
    }
    defaultedTypes.put(elt, result);
    return result;
  }

  /**
   * Returns the type that the return type of {@code methodElt} has when no annotation is written on
   * it. The result must not be side-effected.
   *
   * @param methodElt a method
   * @return the type that the return type of {@code methodElt} has when no annotation is written on
   *     it, or null if that type is not known
   */
  /*package*/ @Nullable AnnotatedTypeMirror defaultedReturnType(ExecutableElement methodElt) {
    AnnotatedExecutableType methodType = (AnnotatedExecutableType) defaultedType(methodElt);
    return methodType == null ? null : methodType.getReturnType();
  }

  /**
   * Returns the type that the receiver of {@code methodElt} has when no annotation is written on
   * it. The result must not be side-effected.
   *
   * @param methodElt a method or constructor
   * @return the type that the receiver of {@code methodElt} has when no annotation is written on
   *     it, or null if that type is not known or {@code methodElt} has no receiver
   */
  /*package*/ @Nullable AnnotatedTypeMirror defaultedReceiverType(ExecutableElement methodElt) {
    AnnotatedExecutableType methodType = (AnnotatedExecutableType) defaultedType(methodElt);
    return methodType == null ? null : methodType.getReceiverType();
  }

  /**
   * Removes from {@code atm} each primary annotation, and each annotation on an array component
   * type at any depth, that would be redundant (see {@link #isRedundant}).
   *
   * <p>A declaration annotation that is an alias for a type qualifier gives part of the type the
   * aliased type qualifier: the innermost component type if the alias is a Checker Framework
   * annotation, and otherwise the outermost type (see {@code
   * ElementAnnotationUtil.addDeclarationAnnotationsFromElement}). No annotation on that part is
   * redundant, even one that the part has when no annotation is written on it, so this method does
   * not remove any annotation from that part.
   *
   * @param atm the inferred type of a location, which this method side-effects
   * @param defaulted the type that the location has when no annotation is written there, or null if
   *     that type is not known
   * @param declarationAnnotations the declaration annotations that whole-program inference inferred
   *     for the location's declaration, or null if there are none
   */
  private void removeRedundantAnnotationsUsingDefaulted(
      AnnotatedTypeMirror atm,
      @Nullable AnnotatedTypeMirror defaulted,
      @Nullable Collection<? extends AnnotationMirror> declarationAnnotations) {
    // True if some element of declarationAnnotations is an alias for a type qualifier and is not a
    // Checker Framework annotation (for example, javax.annotation.Nonnull), so the alias gives the
    // outermost type the aliased qualifier.  For a declaration of type String[][], the outermost
    // type is String[][].
    boolean aliasOnOutermost = false;
    // True if some element of declarationAnnotations is an alias for a type qualifier and is a
    // Checker Framework annotation (its name starts with "org.checkerframework"), so the alias
    // gives the innermost component type the aliased qualifier.  For a declaration of type
    // String[][], the innermost component type is String.
    boolean aliasOnInnermost = false;
    if (declarationAnnotations != null) {
      for (AnnotationMirror anno : declarationAnnotations) {
        if (isAliasForTypeQualifier(anno)) {
          if (AnnotationUtils.annotationName(anno).startsWith("org.checkerframework")) {
            aliasOnInnermost = true;
          } else {
            aliasOnOutermost = true;
          }
        }
      }
    }
    removeRedundantAnnotationsUsingDefaulted(atm, defaulted, aliasOnOutermost, aliasOnInnermost);
  }

  /**
   * Removes from {@code atm} each primary annotation, and each annotation on an array component
   * type at any depth, that would be redundant (see {@link #isRedundant}), except on the parts of
   * {@code atm} that the boolean arguments specify.
   *
   * @param atm the inferred type of a location, or an array component type within it, which this
   *     method side-effects
   * @param defaulted the type that {@code atm} has when no annotation is written there, or null if
   *     that type is not known
   * @param keepPrimary true if this method keeps the primary annotations of {@code atm}
   * @param keepInnermost true if this method keeps the primary annotations of the innermost
   *     component type of {@code atm}, which is {@code atm} itself if it is not an array type
   */
  private void removeRedundantAnnotationsUsingDefaulted(
      AnnotatedTypeMirror atm,
      @Nullable AnnotatedTypeMirror defaulted,
      boolean keepPrimary,
      boolean keepInnermost) {
    boolean isArray = atm instanceof AnnotatedArrayType;
    if (!keepPrimary && !(keepInnermost && !isArray)) {
      for (AnnotationMirror anno : new ArrayList<>(atm.getPrimaryAnnotations())) {
        if (isRedundant(anno, defaulted)) {
          atm.removePrimaryAnnotation(anno);
        }
      }
    }
    if (atm instanceof AnnotatedArrayType array
        && defaulted instanceof AnnotatedArrayType defaultedArray) {
      removeRedundantAnnotationsUsingDefaulted(
          array.getComponentType(), defaultedArray.getComponentType(), false, keepInnermost);
    }
  }

  /**
   * Returns true if writing {@code anno} at a location would be redundant, because the location has
   * that qualifier even when no annotation is written there.
   *
   * <p>Returns false if the location's type is a type variable or a wildcard. A primary annotation
   * on a use of a type variable or wildcard overrides its bounds, so it is never redundant. The
   * location's type, not the inferred type, determines this: for example, a type-variable argument
   * can be passed to a formal parameter of type {@code Object}.
   *
   * @param anno a qualifier that whole-program inference inferred for a location
   * @param defaulted the type that the location has when no annotation is written there, or null if
   *     that type is not known
   * @return true if writing {@code anno} at the location would be redundant
   */
  /*package*/ boolean isRedundant(AnnotationMirror anno, @Nullable AnnotatedTypeMirror defaulted) {
    if (defaulted == null
        || defaulted.getKind() == TypeKind.TYPEVAR
        || defaulted.getKind() == TypeKind.WILDCARD) {
      return false;
    }
    AnnotationMirror defaultedAnno = defaulted.getPrimaryAnnotationInHierarchy(anno);
    return defaultedAnno != null && AnnotationUtils.areSame(anno, defaultedAnno);
  }
}
