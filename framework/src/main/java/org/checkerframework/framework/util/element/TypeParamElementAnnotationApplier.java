package org.checkerframework.framework.util.element;

import com.sun.tools.javac.code.Attribute.TypeCompound;
import com.sun.tools.javac.code.TargetType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.type.TypeKind;
import org.checkerframework.framework.type.AnnotatedTypeCopier;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedTypeVariable;
import org.checkerframework.framework.util.element.ElementAnnotationUtil.UnexpectedAnnotationLocationException;
import org.checkerframework.javacutil.BugInCF;
import org.checkerframework.javacutil.TypesUtils;

/**
 * Applies Element annotations to a single AnnotatedTypeVariable representing a type parameter. Note
 * that the index of IndexedElementAnnotationApplier refers to the type parameter's index in the
 * list that encloses it.
 */
abstract class TypeParamElementAnnotationApplier extends IndexedElementAnnotationApplier {

  /**
   * Returns true if element is a TYPE_PARAMETER.
   *
   * @param typeMirror ignored
   * @param element the element that might be a TYPE_PARAMETER
   * @return true if element is a TYPE_PARAMETER
   */
  public static boolean accepts(AnnotatedTypeMirror typeMirror, Element element) {
    return element.getKind() == ElementKind.TYPE_PARAMETER;
  }

  /**
   * The type variables whose annotations are being applied. While applying the annotations of a
   * type parameter, {@link #setBounds} applies those of the type variables in its bound, whose
   * bounds can refer back to the type parameter.
   */
  private static final Set<AnnotatedTypeVariable> inProgress =
      Collections.newSetFromMap(new IdentityHashMap<>());

  /** The type parameter to whose bounds this object applies annotations. */
  protected final AnnotatedTypeVariable typeParam;

  /** The type factory, which determines the supported qualifiers and creates annotated types. */
  protected final AnnotatedTypeFactory typeFactory;

  /**
   * Returns target type that represents the location of the lower bound of element.
   *
   * @return target type that represents the location of the lower bound of element
   */
  protected abstract TargetType lowerBoundTarget();

  /**
   * Returns target type that represents the location of the upper bound of element.
   *
   * @return target type that represents the location of the upper bound of element
   */
  protected abstract TargetType upperBoundTarget();

  TypeParamElementAnnotationApplier(
      AnnotatedTypeVariable type, Element element, AnnotatedTypeFactory typeFactory) {
    super(type, element);
    this.typeParam = type;
    this.typeFactory = typeFactory;
  }

  /**
   * Returns the lower bound and upper bound targets.
   *
   * @return the lower bound and upper bound targets
   */
  @Override
  protected TargetType[] annotatedTargets() {
    return new TargetType[] {lowerBoundTarget(), upperBoundTarget()};
  }

  /**
   * Returns the parameter_index of anno's TypeAnnotationPosition which will actually point to the
   * type parameter's index in its enclosing type parameter list.
   *
   * @return the parameter_index of anno's TypeAnnotationPosition which will actually point to the
   *     type parameter's index in its enclosing type parameter list
   */
  @Override
  public int getTypeCompoundIndex(TypeCompound anno) {
    return anno.getPosition().parameter_index;
  }

  /**
   * @param targeted the list of annotations that were on the lower/upper bounds of the type
   *     parameter
   *     <p>Note: When handling type parameters we NEVER add primary annotations to the type
   *     parameter. Primary annotations are reserved for the use of a type parameter (e.g. @Nullable
   *     T t; )
   *     <p>If an annotation is present on the type parameter itself, it represents the lower-bound
   *     annotation of that type parameter. Any annotation on the extends bound of a type parameter
   *     is placed on that bound.
   */
  @Override
  protected void handleTargeted(List<TypeCompound> targeted)
      throws UnexpectedAnnotationLocationException {
    int paramIndex = getElementIndex();
    List<TypeCompound> componentAnnos = new ArrayList<>();
    List<TypeCompound> upperBoundAnnos = new ArrayList<>();
    List<TypeCompound> lowerBoundAnnos = new ArrayList<>();

    for (TypeCompound annoTC : targeted) {
      AnnotationMirror canonicalAnno = typeFactory.canonicalAnnotation(annoTC);

      if (annoTC.position.parameter_index != paramIndex
          || !typeFactory.isSupportedQualifier(canonicalAnno)) {
        continue;
      }

      if (ElementAnnotationUtil.isOnComponentType(annoTC)) {
        componentAnnos.add(annoTC);

      } else if (annoTC.position.type == upperBoundTarget()) {
        upperBoundAnnos.add(annoTC);

      } else {
        lowerBoundAnnos.add(annoTC);
      }
    }

    if (typeParam.getUpperBound() instanceof AnnotatedTypeVariable shared
        && !upperBoundAnnos.isEmpty()) {
      // The bounds of `shared` can contain `shared` itself, as in `C extends Box<C>, B extends
      // @Nullable C`.  The annotations apply only to the upper bound of `typeParam`, so annotate a
      // new object.  Its bounds are not set until after it is annotated.
      AnnotatedTypeVariable separate = createUseWithoutBounds(shared);
      separate.addAnnotations(shared.getPrimaryAnnotations());
      typeParam.setUpperBound(separate);
      inProgress.add(typeParam);
      try {
        applyAnnotations(componentAnnos, lowerBoundAnnos, upperBoundAnnos);
        setBounds(separate, shared);
      } finally {
        inProgress.remove(typeParam);
      }
    } else if (componentAnnos.isEmpty()
        || typeParam.getUpperBound() instanceof AnnotatedTypeVariable) {
      applyAnnotations(componentAnnos, lowerBoundAnnos, upperBoundAnnos);
    } else {
      IdentityHashMap<AnnotatedTypeVariable, AnnotatedTypeVariable> separateToShared =
          separateTypeVariableUses();
      inProgress.add(typeParam);
      try {
        applyAnnotations(componentAnnos, lowerBoundAnnos, upperBoundAnnos);
      } finally {
        try {
          restoreUnannotatedTypeVariableUses(separateToShared);
        } finally {
          inProgress.remove(typeParam);
        }
      }
    }
  }

  /**
   * Applies annotations to the bounds of the type parameter.
   *
   * @param componentAnnos the annotations on types within a bound
   * @param lowerBoundAnnos the annotations on the lower bound
   * @param upperBoundAnnos the annotations on the upper bound
   * @throws UnexpectedAnnotationLocationException if the location of an annotation is invalid
   */
  private void applyAnnotations(
      List<TypeCompound> componentAnnos,
      List<TypeCompound> lowerBoundAnnos,
      List<TypeCompound> upperBoundAnnos)
      throws UnexpectedAnnotationLocationException {
    for (TypeCompound anno : componentAnnos) {
      applyComponentAnnotation(anno);
    }
    applyLowerBounds(lowerBoundAnnos);
    applyUpperBounds(upperBoundAnnos);
  }

  /**
   * Replaces each use of a type variable that is written in the upper bound of the type parameter
   * by a new object, so that an annotation can be added to one use without affecting any other. For
   * example, in {@code S extends Pair<@Untainted S, S>}, a single object represents the type
   * parameter and both uses, but {@code @Untainted} applies only to the first use.
   *
   * <p>The bounds of the new objects are not set. The caller must call {@link
   * #restoreUnannotatedTypeVariableUses} after it adds the annotations.
   *
   * @return a map from each new object to the object that it replaced
   */
  private IdentityHashMap<AnnotatedTypeVariable, AnnotatedTypeVariable> separateTypeVariableUses() {
    IdentityHashMap<AnnotatedTypeVariable, AnnotatedTypeVariable> separateToShared =
        new IdentityHashMap<>();
    AnnotatedTypeCopier copier =
        new AnnotatedTypeCopier() {
          @Override
          public AnnotatedTypeMirror visitTypeVariable(
              AnnotatedTypeVariable original,
              IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> originalToCopy) {
            AnnotatedTypeVariable separate = createUseWithoutBounds(original);
            separate.addAnnotations(original.getPrimaryAnnotations());
            separateToShared.put(separate, original);
            return separate;
          }
        };
    typeParam.setUpperBound(copier.visit(typeParam.getUpperBound()));
    return separateToShared;
  }

  /**
   * In the upper bound of the type parameter, replaces each unannotated type variable that {@link
   * #separateTypeVariableUses} created by the object that it replaced, and sets the bounds of each
   * annotated one.
   *
   * @param separateToShared the result of {@link #separateTypeVariableUses}
   * @throws UnexpectedAnnotationLocationException if the location of an annotation is invalid
   */
  private void restoreUnannotatedTypeVariableUses(
      IdentityHashMap<AnnotatedTypeVariable, AnnotatedTypeVariable> separateToShared)
      throws UnexpectedAnnotationLocationException {
    AnnotatedTypeCopier copier =
        new AnnotatedTypeCopier() {
          @Override
          public AnnotatedTypeMirror visitTypeVariable(
              AnnotatedTypeVariable original,
              IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> originalToCopy) {
            return original.getPrimaryAnnotations().isEmpty()
                ? separateToShared.getOrDefault(original, original)
                : original;
          }
        };
    typeParam.setUpperBound(copier.visit(typeParam.getUpperBound()));

    for (Map.Entry<AnnotatedTypeVariable, AnnotatedTypeVariable> entry :
        separateToShared.entrySet()) {
      AnnotatedTypeVariable separate = entry.getKey();
      if (!separate.getPrimaryAnnotations().isEmpty()) {
        setBounds(separate, entry.getValue());
      }
    }
  }

  /**
   * Sets the bounds of {@code use} to copies of the bounds of {@code shared}. The copies contain
   * the same type variable objects as the bounds of {@code shared} do. Copying the type variables
   * would create unannotated type variables, and annotating their bounds would lead to further
   * copies, without end.
   *
   * @param use an annotated use of a type variable
   * @param shared a use of the same type variable, which represents its unannotated uses
   * @throws UnexpectedAnnotationLocationException if the location of an annotation is invalid
   */
  private void setBounds(AnnotatedTypeVariable use, AnnotatedTypeVariable shared)
      throws UnexpectedAnnotationLocationException {
    applyDeclarationAnnotations(shared);
    // The bounds of `typeParam` have annotations that the bounds of `shared` might lack.
    AnnotatedTypeVariable boundsSource =
        TypesUtils.areSame(shared.getUnderlyingType(), typeParam.getUnderlyingType())
            ? typeParam
            : shared;
    use.setLowerBound(copyExceptTypeVariables(boundsSource.getLowerBound()));
    if (boundsSource.getUpperBound() instanceof AnnotatedTypeVariable upperBound) {
      // Setting the upper bound adds the annotations of `use` to it, so it must not be shared.
      AnnotatedTypeVariable upperBoundUse = createUseWithoutBounds(upperBound);
      // `use` might not have an annotation in every hierarchy, so retain those of `upperBound`.
      upperBoundUse.addAnnotations(upperBound.getPrimaryAnnotations());
      use.setUpperBound(upperBoundUse);
      setBounds(upperBoundUse, upperBound);
    } else {
      use.setUpperBound(copyExceptTypeVariables(boundsSource.getUpperBound()));
    }
  }

  /**
   * Applies, to the bounds of {@code typeVar}, the annotations on the declaration of {@code
   * typeVar}. Does nothing if the bounds are already annotated or are being annotated.
   *
   * @param typeVar a use of a type variable
   * @throws UnexpectedAnnotationLocationException if the location of an annotation is invalid
   */
  private void applyDeclarationAnnotations(AnnotatedTypeVariable typeVar)
      throws UnexpectedAnnotationLocationException {
    if (inProgress.contains(typeVar)
        || !typeVar.getPrimaryAnnotations().isEmpty()
        || !typeVar.getUpperBound().getPrimaryAnnotations().isEmpty()) {
      return;
    }
    Element declaration = typeVar.getUnderlyingType().asElement();
    if (ClassTypeParamApplier.accepts(typeVar, declaration)) {
      ClassTypeParamApplier.apply(typeVar, declaration, typeFactory);
    } else if (MethodTypeParamApplier.accepts(typeVar, declaration)) {
      MethodTypeParamApplier.apply(typeVar, declaration, typeFactory);
    }
  }

  /**
   * Returns a use of the type variable {@code typeVar} that has no annotations and whose bounds are
   * not set.
   *
   * @param typeVar a type variable
   * @return a new use of {@code typeVar}
   */
  private AnnotatedTypeVariable createUseWithoutBounds(AnnotatedTypeVariable typeVar) {
    return (AnnotatedTypeVariable)
        AnnotatedTypeMirror.createType(typeVar.getUnderlyingType(), typeFactory, false);
  }

  /**
   * Returns a copy of {@code type} that contains the same type variable objects as {@code type}.
   *
   * @param type the type to copy
   * @return a copy of {@code type} that shares its type variables
   */
  private static AnnotatedTypeMirror copyExceptTypeVariables(AnnotatedTypeMirror type) {
    return new AnnotatedTypeCopier() {
      @Override
      public AnnotatedTypeMirror visitTypeVariable(
          AnnotatedTypeVariable original,
          IdentityHashMap<AnnotatedTypeMirror, AnnotatedTypeMirror> originalToCopy) {
        return original;
      }
    }.visit(type);
  }

  /**
   * Applies a list of annotations to the upperBound of the type parameter. If the type of the upper
   * bound is an intersection, we must first find the correct location for each annotation.
   *
   * @param upperBounds the annotations that target the upper bound of the type parameter
   */
  private void applyUpperBounds(List<TypeCompound> upperBounds) {
    if (!upperBounds.isEmpty()) {
      AnnotatedTypeMirror upperBoundType = typeParam.getUpperBound();

      if (upperBoundType.getKind() == TypeKind.INTERSECTION) {

        List<AnnotatedTypeMirror> bounds = ((AnnotatedIntersectionType) upperBoundType).getBounds();
        int boundIndexOffset = ElementAnnotationUtil.getBoundIndexOffset(bounds);

        for (TypeCompound anno : upperBounds) {
          int boundIndex = anno.position.bound_index + boundIndexOffset;

          if (boundIndex < 0 || boundIndex > bounds.size()) {
            throw new BugInCF(
                "Invalid bound index on element annotation ( "
                    + anno
                    + " ) "
                    + "for type ( "
                    + typeParam
                    + " ) with "
                    + "upper bound ( "
                    + typeParam.getUpperBound()
                    + " ) "
                    + "and boundIndex( "
                    + boundIndex
                    + " ) ");
          }

          bounds.get(boundIndex).replaceAnnotation(anno); // TODO: WHY NOT ADD?
        }
        ((AnnotatedIntersectionType) upperBoundType).copyIntersectionBoundAnnotations();

      } else {
        upperBoundType.addAnnotations(upperBounds);
      }
    }
  }

  /**
   * In the event of multiple annotations on an AnnotatedNullType lower bound, we want to preserve
   * the multiple annotations so that a type.invalid error is issued later.
   *
   * @param annos the annotations to add to the lower bound
   */
  private void applyLowerBounds(List<? extends AnnotationMirror> annos) {
    if (!annos.isEmpty()) {
      AnnotatedTypeMirror lowerBound = typeParam.getLowerBound();

      for (AnnotationMirror anno : annos) {
        lowerBound.addAnnotation(anno);
      }
    }
  }

  private void addAnnotationToMap(
      AnnotatedTypeMirror type,
      TypeCompound anno,
      Map<AnnotatedTypeMirror, List<TypeCompound>> typeToAnnos) {
    List<TypeCompound> annoList = typeToAnnos.computeIfAbsent(type, __ -> new ArrayList<>());
    annoList.add(anno);
  }

  private void applyComponentAnnotation(TypeCompound anno)
      throws UnexpectedAnnotationLocationException {
    AnnotatedTypeMirror upperBoundType = typeParam.getUpperBound();

    Map<AnnotatedTypeMirror, List<TypeCompound>> typeToAnnotations = new HashMap<>();

    if (anno.position.type == upperBoundTarget()) {

      if (upperBoundType.getKind() == TypeKind.INTERSECTION) {
        List<AnnotatedTypeMirror> bounds = ((AnnotatedIntersectionType) upperBoundType).getBounds();
        int boundIndex =
            anno.position.bound_index + ElementAnnotationUtil.getBoundIndexOffset(bounds);

        if (boundIndex < 0 || boundIndex > bounds.size()) {
          throw new BugInCF(
              "Invalid bound index on element annotation ( "
                  + anno
                  + " ) "
                  + "for type ( "
                  + typeParam
                  + " ) with upper bound ( "
                  + typeParam.getUpperBound()
                  + " )");
        }
        addAnnotationToMap(bounds.get(boundIndex), anno, typeToAnnotations);

      } else {
        addAnnotationToMap(upperBoundType, anno, typeToAnnotations);
      }

    } else {
      addAnnotationToMap(typeParam.getLowerBound(), anno, typeToAnnotations);
    }

    for (Map.Entry<AnnotatedTypeMirror, List<TypeCompound>> typeToAnno :
        typeToAnnotations.entrySet()) {
      ElementAnnotationUtil.annotateViaTypeAnnoPosition(typeToAnno.getKey(), typeToAnno.getValue());
    }
  }
}
