package org.checkerframework.checker.pathtofile;

import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.pathtofile.qual.MaybeToFileSupported;
import org.checkerframework.checker.pathtofile.qual.ToFileSupported;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedIntersectionType;
import org.checkerframework.framework.type.typeannotator.DefaultForTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/** The annotated type factory for the {@link PathToFileChecker}. */
public class PathToFileAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The {@code @}{@link MaybeToFileSupported} annotation. */
  protected final AnnotationMirror MAYBE_TO_FILE_SUPPORTED =
      AnnotationBuilder.fromClass(elements, MaybeToFileSupported.class);

  /** The {@code @}{@link ToFileSupported} annotation. */
  protected final AnnotationMirror TO_FILE_SUPPORTED =
      AnnotationBuilder.fromClass(elements, ToFileSupported.class);

  /** The erased {@code java.nio.file.Path} type. */
  private final TypeMirror pathErasure;

  /**
   * Creates a PathToFileAnnotatedTypeFactory.
   *
   * @param checker the associated type-checker
   */
  @SuppressWarnings("this-escape")
  public PathToFileAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    pathErasure = types.erasure(TypesUtils.typeFromClass(Path.class, types, elements));
    postInit();
  }

  /**
   * Returns the {@code @}{@link ToFileSupported} annotation.
   *
   * @return the {@code @}{@link ToFileSupported} annotation
   */
  public AnnotationMirror toFileSupported() {
    return TO_FILE_SUPPORTED;
  }

  /**
   * Returns the {@code @}{@link MaybeToFileSupported} annotation.
   *
   * @return the {@code @}{@link MaybeToFileSupported} annotation
   */
  public AnnotationMirror maybeToFileSupported() {
    return MAYBE_TO_FILE_SUPPORTED;
  }

  /**
   * Returns true if {@code type} is {@code java.nio.file.Path} or a subtype of it.
   *
   * @param type a type
   * @return true if {@code type} is {@code java.nio.file.Path} or a subtype of it
   */
  public boolean isPath(TypeMirror type) {
    return type.getKind() == TypeKind.DECLARED
        && TypesUtils.isErasedSubtype(type, pathErasure, types);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also gives {@code @MaybeToFileSupported} to each strict supertype of
   * {@code Path} and to {@code FileSystem} and each of its subtypes; see {@link
   * PathToFileDefaultForTypeAnnotator}.
   */
  @Override
  protected DefaultForTypeAnnotator createDefaultForTypeAnnotator() {
    // This method is called by the superclass constructor, before the fields of this class are
    // initialized, so the annotator must not use them.
    return new PathToFileDefaultForTypeAnnotator(this);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation also gives {@code @ToFileSupported} to the receiver of each method that
   * overrides {@link Path#toFile()}; see {@link ToFileReceiverTypeAnnotator}.
   */
  @Override
  protected TypeAnnotator createTypeAnnotator() {
    // This method is called by the superclass constructor, before the fields of this class are
    // initialized, so the annotator must not use them.
    return new ListTypeAnnotator(
        new ToFileReceiverTypeAnnotator(this), super.createTypeAnnotator());
  }

  /**
   * {@inheritDoc}
   *
   * <p>For {@code Path}, this implementation also gives the type argument of the supertypes {@code
   * Comparable<Path>} and {@code Iterable<Path>} the qualifier of {@code type}. That is, a
   * {@code @ToFileSupported Path} is an {@code Iterable<@ToFileSupported Path>}, and a
   * {@code @MaybeToFileSupported Path} is an {@code Iterable<@MaybeToFileSupported Path>}, because
   * each element of a path is on the same file system as the path. Java has no syntax for this
   * relationship, and annotations on the supertypes of a class in the annotated JDK have no effect.
   */
  @Override
  protected void postDirectSuperTypes(
      AnnotatedTypeMirror type, List<? extends AnnotatedTypeMirror> supertypes) {
    super.postDirectSuperTypes(type, supertypes);
    if (!TypesUtils.isDeclaredOfName(type.getUnderlyingType(), "java.nio.file.Path")) {
      return;
    }
    AnnotationMirror pathAnno = type.getPrimaryAnnotationInHierarchy(MAYBE_TO_FILE_SUPPORTED);
    if (pathAnno == null) {
      return;
    }
    for (AnnotatedTypeMirror supertype : supertypes) {
      if (supertype instanceof AnnotatedDeclaredType declaredSupertype) {
        for (AnnotatedTypeMirror typeArg : declaredSupertype.getTypeArguments()) {
          if (isPath(typeArg.getUnderlyingType())) {
            typeArg.replaceAnnotation(pathAnno);
          }
        }
      }
    }
  }

  /**
   * A {@link TypeAnnotator} that gives {@code @ToFileSupported} to the receiver of each method that
   * overrides {@link Path#toFile()}, unless the receiver already has a qualifier. Without it, the
   * receiver would default to {@code @MaybeToFileSupported}, and a call such as {@code
   * myPath.toFile()} would type-check even if {@code myPath} is {@code @MaybeToFileSupported}.
   */
  protected static class ToFileReceiverTypeAnnotator extends TypeAnnotator {

    /** The {@code @}{@link ToFileSupported} annotation. */
    private final AnnotationMirror toFileSupported;

    /** The {@link Path#toFile()} method. */
    private final ExecutableElement pathToFile;

    /** The element utilities. */
    private final Elements elements;

    /**
     * Creates a ToFileReceiverTypeAnnotator.
     *
     * @param typeFactory the type factory
     */
    public ToFileReceiverTypeAnnotator(AnnotatedTypeFactory typeFactory) {
      super(typeFactory);
      this.elements = typeFactory.getElementUtils();
      this.toFileSupported = AnnotationBuilder.fromClass(elements, ToFileSupported.class);
      this.pathToFile =
          TreeUtils.getMethod(Path.class, "toFile", 0, typeFactory.getProcessingEnv());
    }

    @Override
    public Void visitExecutable(AnnotatedExecutableType method, Void p) {
      ExecutableElement methodElement = method.getElement();
      if (methodElement.getSimpleName().contentEquals("toFile")
          && methodElement.getParameters().isEmpty()
          && elements.overrides(
              methodElement, pathToFile, ElementUtils.enclosingTypeElement(methodElement))) {
        AnnotatedDeclaredType receiver = method.getReceiverType();
        if (receiver != null) {
          receiver.addMissingAnnotations(Set.of(toFileSupported));
        }
      }
      return super.visitExecutable(method, p);
    }
  }

  /**
   * A {@link DefaultForTypeAnnotator} that also gives {@code @MaybeToFileSupported} to each
   * occurrence of a strict supertype of {@code Path} and of {@code FileSystem} or a subtype of
   * {@code FileSystem}, unless the occurrence already has a qualifier. Like the superclass, it does
   * not apply to the primary location of a local variable's type, which flow-sensitive type
   * refinement handles.
   *
   * <p>A {@code @DefaultFor(types = ...)} meta-annotation would not suffice: it matches only the
   * exact types listed, not their subtypes, so a subclass of {@code FileSystem} would default to
   * {@code @ToFileSupported}. Listing the strict supertypes of {@code Path} here, rather than in
   * the meta-annotation on {@link MaybeToFileSupported}, keeps {@code checker-qual} free of
   * references to {@code java.nio.file}.
   */
  protected static class PathToFileDefaultForTypeAnnotator extends DefaultForTypeAnnotator {

    /** The {@code @}{@link MaybeToFileSupported} annotation. */
    private final AnnotationMirror maybeToFileSupported;

    /** The type utilities. */
    private final Types types;

    /** The erased {@code java.nio.file.FileSystem} type. */
    private final TypeMirror fileSystemErasure;

    /**
     * The fully-qualified names of the strict supertypes of {@code Path}, such as {@code
     * java.lang.Object} and {@code java.lang.Iterable}.
     */
    private final Set<String> pathStrictSupertypes;

    /**
     * Creates a PathToFileDefaultForTypeAnnotator.
     *
     * @param typeFactory the type factory
     */
    @SuppressWarnings("this-escape")
    public PathToFileDefaultForTypeAnnotator(AnnotatedTypeFactory typeFactory) {
      super(typeFactory);
      this.types = typeFactory.getProcessingEnv().getTypeUtils();
      this.maybeToFileSupported =
          AnnotationBuilder.fromClass(typeFactory.getElementUtils(), MaybeToFileSupported.class);
      this.fileSystemErasure =
          types.erasure(
              TypesUtils.typeFromClass(FileSystem.class, types, typeFactory.getElementUtils()));
      this.pathStrictSupertypes = new HashSet<>();
      Deque<TypeMirror> worklist = new ArrayDeque<>();
      worklist.addAll(
          types.directSupertypes(
              TypesUtils.typeFromClass(Path.class, types, typeFactory.getElementUtils())));
      while (!worklist.isEmpty()) {
        TypeMirror supertype = worklist.remove();
        if (pathStrictSupertypes.add(
            TypesUtils.getQualifiedName((DeclaredType) types.erasure(supertype)))) {
          worklist.addAll(types.directSupertypes(supertype));
        }
      }
    }

    @Override
    protected Void scan(AnnotatedTypeMirror type, Void p) {
      if (needsMaybeToFileSupported(type)) {
        type.addMissingAnnotations(Set.of(maybeToFileSupported));
      }
      return super.scan(type, p);
    }

    /**
     * Returns true if {@code type} is a strict supertype of {@code Path}, or is {@code FileSystem}
     * or a subtype of it, or is an intersection type with such a bound and with no qualifier on any
     * bound. An intersection type has one qualifier, which applies to each of its bounds, so giving
     * {@code @MaybeToFileSupported} to only some of the bounds would be inconsistent.
     *
     * @param type a type
     * @return true if {@code type} defaults to {@code @MaybeToFileSupported}
     */
    private boolean needsMaybeToFileSupported(AnnotatedTypeMirror type) {
      switch (type.getKind()) {
        case DECLARED -> {
          DeclaredType underlying = (DeclaredType) type.getUnderlyingType();
          TypeElement element = (TypeElement) underlying.asElement();
          return pathStrictSupertypes.contains(element.getQualifiedName().toString())
              || TypesUtils.isErasedSubtype(underlying, fileSystemErasure, types);
        }
        case INTERSECTION -> {
          List<AnnotatedTypeMirror> bounds = ((AnnotatedIntersectionType) type).getBounds();
          return bounds.stream()
                  .noneMatch(b -> b.hasPrimaryAnnotationInHierarchy(maybeToFileSupported))
              && bounds.stream().anyMatch(this::needsMaybeToFileSupported);
        }
        default -> {
          return false;
        }
      }
    }
  }
}
