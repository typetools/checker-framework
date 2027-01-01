package org.checkerframework.checker.nullness;

import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.MethodInvocationTree;
import java.io.File;
import java.lang.annotation.Annotation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.nullness.qual.HasName;
import org.checkerframework.checker.nullness.qual.HasParent;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.nullness.qual.PathShapeBottom;
import org.checkerframework.checker.nullness.qual.PolyPathShape;
import org.checkerframework.checker.nullness.qual.UnknownPathShape;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.flow.CFAbstractAnalysis;
import org.checkerframework.framework.flow.CFStore;
import org.checkerframework.framework.flow.CFTransfer;
import org.checkerframework.framework.flow.CFValue;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.treeannotator.ListTreeAnnotator;
import org.checkerframework.framework.type.treeannotator.TreeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/** The type factory for the Path Shape Checker. */
public class PathShapeAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The @{@link UnknownPathShape} annotation. */
  /*package-private*/ final AnnotationMirror UNKNOWN_PATH_SHAPE =
      AnnotationBuilder.fromClass(elements, UnknownPathShape.class);

  /** The @{@link HasName} annotation. */
  /*package-private*/ final AnnotationMirror HAS_NAME =
      AnnotationBuilder.fromClass(elements, HasName.class);

  /** The @{@link HasParent} annotation. */
  /*package-private*/ final AnnotationMirror HAS_PARENT =
      AnnotationBuilder.fromClass(elements, HasParent.class);

  /** The @{@link PathShapeBottom} annotation. */
  /*package-private*/ final AnnotationMirror PATH_SHAPE_BOTTOM =
      AnnotationBuilder.fromClass(elements, PathShapeBottom.class);

  /** The {@code java.nio.file.Path} interface. */
  /*package-private*/ final TypeElement pathElement =
      ElementUtils.getTypeElement(processingEnv, Path.class);

  /** The {@code java.nio.file.Paths} class. */
  /*package-private*/ final TypeElement pathsElement =
      ElementUtils.getTypeElement(processingEnv, Paths.class);

  /** The {@code java.io.File} class. */
  /*package-private*/ final TypeElement fileElement =
      ElementUtils.getTypeElement(processingEnv, File.class);

  /** The {@code Path.getParent()} method. */
  private final ExecutableElement pathGetParent =
      TreeUtils.getMethod(Path.class, "getParent", 0, processingEnv);

  /** The {@code Path.getFileName()} method. */
  private final ExecutableElement pathGetFileName =
      TreeUtils.getMethod(Path.class, "getFileName", 0, processingEnv);

  /** The {@code File.getParent()} method. */
  private final ExecutableElement fileGetParent =
      TreeUtils.getMethod(File.class, "getParent", 0, processingEnv);

  /** The {@code File.getParentFile()} method. */
  private final ExecutableElement fileGetParentFile =
      TreeUtils.getMethod(File.class, "getParentFile", 0, processingEnv);

  /** The {@code Files.isRegularFile(Path, LinkOption...)} method. */
  /*package-private*/ final ExecutableElement filesIsRegularFile =
      TreeUtils.getMethod(Files.class, "isRegularFile", 2, processingEnv);

  /** The {@code File.isFile()} method. */
  /*package-private*/ final ExecutableElement fileIsFile =
      TreeUtils.getMethod(File.class, "isFile", 0, processingEnv);

  /**
   * Creates a new PathShapeAnnotatedTypeFactory.
   *
   * @param checker the associated checker
   */
  @SuppressWarnings("this-escape")
  public PathShapeAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    this.postInit();
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return new LinkedHashSet<>(
        Arrays.asList(
            UnknownPathShape.class,
            HasName.class,
            HasParent.class,
            PathShapeBottom.class,
            PolyPathShape.class));
  }

  /** Returns false. Redundancy in the path shape hierarchy is not worth warning about. */
  @Override
  public boolean shouldWarnIfStubRedundantWithBytecode() {
    return false;
  }

  @Override
  protected TreeAnnotator createTreeAnnotator() {
    return new ListTreeAnnotator(super.createTreeAnnotator(), new PathShapeTreeAnnotator(this));
  }

  @Override
  public CFTransfer createFlowTransferFunction(
      CFAbstractAnalysis<CFValue, CFStore, CFTransfer> analysis) {
    return new PathShapeTransfer(analysis);
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Conversions between qualifiers and path shapes
  //

  /**
   * Returns the qualifier that corresponds to the given path shape.
   *
   * @param shape a path shape
   * @return the qualifier that corresponds to {@code shape}
   */
  /*package-private*/ AnnotationMirror toQualifier(PathShape shape) {
    return switch (shape) {
      case UNKNOWN -> UNKNOWN_PATH_SHAPE;
      case HAS_NAME -> HAS_NAME;
      case HAS_PARENT -> HAS_PARENT;
      case BOTTOM -> PATH_SHAPE_BOTTOM;
    };
  }

  /**
   * Returns the path shape that the given qualifier guarantees.
   *
   * @param qualifier a qualifier in the Path Shape hierarchy, or null
   * @return the path shape that {@code qualifier} guarantees
   */
  private PathShape toPathShape(@Nullable AnnotationMirror qualifier) {
    if (qualifier == null) {
      return PathShape.UNKNOWN;
    } else if (qualHierarchy.isSubtypeQualifiersOnly(qualifier, HAS_PARENT)) {
      return PathShape.HAS_PARENT;
    } else if (qualHierarchy.isSubtypeQualifiersOnly(qualifier, HAS_NAME)) {
      return PathShape.HAS_NAME;
    } else {
      return PathShape.UNKNOWN;
    }
  }

  /**
   * Returns the path shape of the given type.
   *
   * @param type the type of a {@code Path} or {@code File} expression
   * @return the path shape of {@code type}
   */
  /*package-private*/ PathShape getPathShape(AnnotatedTypeMirror type) {
    return toPathShape(type.getAnnotationInHierarchy(UNKNOWN_PATH_SHAPE));
  }

  /**
   * Returns the path shape of the given expression.
   *
   * @param tree a {@code Path} or {@code File} expression
   * @return the path shape of {@code tree}
   */
  /*package-private*/ PathShape getPathShape(ExpressionTree tree) {
    return getPathShape(getAnnotatedType(tree));
  }

  /**
   * Returns the path shape of the given expression, which is a {@code Path} or a {@code String}
   * that is converted to a {@code Path}. A {@code String} has a known path shape only if it is a
   * compile-time constant.
   *
   * @param tree a {@code Path} or {@code String} expression
   * @return the path shape of {@code tree}, or of the {@code Path} that is made from it
   */
  /*package-private*/ PathShape getPathShapeOfPathOrString(ExpressionTree tree) {
    if (TypesUtils.isString(TreeUtils.typeOf(tree))) {
      String constant = TreeUtils.stringConstantValue(tree);
      return constant == null ? PathShape.UNKNOWN : PathStringToPathShape.forPath(constant);
    }
    return getPathShape(tree);
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Refinement
  //

  /**
   * Refines the given type to the given path shape, if that is more specific than its current
   * qualifier.
   *
   * @param type a type; is side-effected by this method
   * @param shape a path shape
   */
  /*package-private*/ void refine(AnnotatedTypeMirror type, PathShape shape) {
    if (shape == PathShape.UNKNOWN) {
      return;
    }
    AnnotationMirror qualifier = toQualifier(shape);
    AnnotationMirror existing = type.getPrimaryAnnotationInHierarchy(qualifier);
    if (existing == null || qualHierarchy.isSubtypeQualifiersOnly(qualifier, existing)) {
      type.replaceAnnotation(qualifier);
    }
  }

  // ///////////////////////////////////////////////////////////////////////////
  // Method identification
  //

  /**
   * If the method that the given invocation invokes overrides a method in {@code Path} or {@code
   * File}, returns the overridden method. Otherwise, returns the invoked method. Thus, an override
   * is treated like the method that it overrides, whose specification it must satisfy.
   *
   * @param tree a method invocation
   * @return the method in {@code Path} or {@code File} that the invoked method overrides, or the
   *     invoked method itself
   */
  /*package-private*/ ExecutableElement getPathOrFileMethod(MethodInvocationTree tree) {
    ExecutableElement method = TreeUtils.elementFromUse(tree);
    if (method.getModifiers().contains(Modifier.STATIC)) {
      return method;
    }
    AnnotatedTypeMirror receiverType = getReceiverType(tree);
    return getPathOrFileMethod(
        method, receiverType == null ? null : receiverType.getUnderlyingType());
  }

  /**
   * If the given method overrides a method in {@code Path} or {@code File}, returns the overridden
   * method. Otherwise, returns the given method. Thus, an override is treated like the method that
   * it overrides, whose specification it must satisfy.
   *
   * <p>The override is determined in the context of the receiver type. A method can implement a
   * {@code Path} method in a subtype of {@code Path} even if the method is declared in (and
   * inherited from) a class that is not a subtype of {@code Path}.
   *
   * @param method a method
   * @param receiverType the type of the receiver of an invocation of {@code method}, or null if
   *     unknown
   * @return the method in {@code Path} or {@code File} that {@code method} overrides, or {@code
   *     method} itself
   */
  /*package-private*/ ExecutableElement getPathOrFileMethod(
      ExecutableElement method, @Nullable TypeMirror receiverType) {
    if (method.getModifiers().contains(Modifier.STATIC)) {
      return method;
    }
    TypeElement declaringClass = (TypeElement) method.getEnclosingElement();
    if (declaringClass.equals(pathElement) || declaringClass.equals(fileElement)) {
      return method;
    }
    // The type in which to check for overriding:  the receiver's type if it is known, otherwise
    // the class that declares the method.  A type variable is replaced by its upper bound, which
    // might be an intersection type.  An intersection type is not erased, because erasure would
    // discard all but its first bound.
    TypeMirror receiver = receiverType;
    while (receiver != null && receiver.getKind() == TypeKind.TYPEVAR) {
      receiver = ((TypeVariable) receiver).getUpperBound();
    }
    TypeElement clazz = null;
    if (receiver != null) {
      if (receiver.getKind() != TypeKind.INTERSECTION) {
        receiver = types.erasure(receiver);
      }
      clazz = TypesUtils.getTypeElement(receiver);
    }
    if (clazz == null) {
      clazz = declaringClass;
      receiver = types.erasure(clazz.asType());
    }
    for (TypeElement jdkClass : Arrays.asList(pathElement, fileElement)) {
      if (!isErasedSubtype(receiver, types.erasure(jdkClass.asType()))) {
        continue;
      }
      for (ExecutableElement jdkMethod : ElementFilter.methodsIn(jdkClass.getEnclosedElements())) {
        if (jdkMethod.getSimpleName().equals(method.getSimpleName())
            && elements.overrides(method, jdkMethod, clazz)) {
          return jdkMethod;
        }
      }
    }
    return method;
  }

  /**
   * Returns true if the erasure of the given type is a subtype of the given erased type. An
   * intersection type is a subtype if any of its bounds is.
   *
   * @param type a type
   * @param erasedSupertype an erased type
   * @return true if the erasure of {@code type}, or of any of its bounds if it is an intersection
   *     type, is a subtype of {@code erasedSupertype}
   */
  private boolean isErasedSubtype(TypeMirror type, TypeMirror erasedSupertype) {
    if (type.getKind() == TypeKind.INTERSECTION) {
      for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
        if (isErasedSubtype(bound, erasedSupertype)) {
          return true;
        }
      }
      return false;
    }
    return types.isSubtype(types.erasure(type), erasedSupertype);
  }

  /**
   * Returns true if the given method invocation returns a non-null value because of the path shape
   * of its receiver. That is, it is an invocation of {@code Path.getParent()}, {@code
   * File.getParent()}, or {@code File.getParentFile()} on a {@code @HasParent} receiver, or of
   * {@code Path.getFileName()} on a {@code @HasName} receiver.
   *
   * @param tree a method invocation
   * @return true if {@code tree} returns a non-null value because of the path shape of its receiver
   */
  public boolean returnsNonNullPathComponent(MethodInvocationTree tree) {
    ExecutableElement method = getPathOrFileMethod(tree);
    PathShape required;
    if (method.equals(pathGetParent)
        || method.equals(fileGetParent)
        || method.equals(fileGetParentFile)) {
      required = PathShape.HAS_PARENT;
    } else if (method.equals(pathGetFileName)) {
      required = PathShape.HAS_NAME;
    } else {
      return false;
    }
    AnnotatedTypeMirror receiverType = getReceiverType(tree);
    return receiverType != null && getPathShape(receiverType).compareTo(required) >= 0;
  }
}
