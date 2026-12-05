package org.checkerframework.checker.pathtofile;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import java.nio.file.Path;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.util.ElementFilter;
import org.checkerframework.checker.compilermsgs.qual.CompilerMessageKey;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * The visitor for the {@link PathToFileChecker}. In addition to the standard checks, it checks each
 * concrete class that implements {@link Path} and whose constructors return
 * {@code @ToFileSupported}: such a class must implement {@link Path#toFile()} without throwing
 * {@link UnsupportedOperationException}.
 */
public class PathToFileVisitor extends BaseTypeVisitor<PathToFileAnnotatedTypeFactory> {

  /** The {@link Path#toFile()} method. */
  private final ExecutableElement pathToFile;

  /** The {@link Path#getFileSystem()} method. */
  private final ExecutableElement pathGetFileSystem;

  /**
   * Creates a PathToFileVisitor.
   *
   * @param checker the checker that uses this visitor
   */
  public PathToFileVisitor(BaseTypeChecker checker) {
    super(checker);
    this.pathToFile =
        TreeUtils.getMethod(Path.class, "toFile", 0, checker.getProcessingEnvironment());
    this.pathGetFileSystem =
        TreeUtils.getMethod(Path.class, "getFileSystem", 0, checker.getProcessingEnvironment());
  }

  /**
   * Does not issue {@code inconsistent.constructor.type} for a constructor whose result is not top.
   * By default, the result of each constructor is {@code @ToFileSupported}. Instead, {@link
   * #checkPathImplementation} verifies that a class whose constructors return
   * {@code @ToFileSupported} implements {@code toFile()}.
   */
  @Override
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {}

  /**
   * Does not require the result of a constructor to be a supertype of the result of its {@code
   * super()} or {@code this()} call. Whether a class supports {@code toFile()} depends on the
   * class's own implementation of {@code toFile()} (and {@code getFileSystem()}), which a subclass
   * can override. For example, a subclass of a class whose constructor returns
   * {@code @MaybeToFileSupported} can implement {@code toFile()} and return
   * {@code @ToFileSupported}. {@link #checkPathImplementation} verifies the constructor result
   * instead.
   */
  @Override
  protected void checkThisOrSuperConstructorCall(
      MethodInvocationTree call, @CompilerMessageKey String errorKey) {}

  @Override
  public void processClassTree(ClassTree tree) {
    super.processClassTree(tree);
    checkPathImplementation(tree);
  }

  /**
   * If {@code tree} is a concrete class that implements {@link Path}, and some constructor of it
   * returns {@code @ToFileSupported}, then issues an error if the class's implementation of {@link
   * Path#toFile()} throws {@link UnsupportedOperationException}:
   *
   * <ul>
   *   <li>{@code tofile.implementation.is.uoe}, at the method, if the class (or a superclass whose
   *       source code is available) implements {@code toFile()} as {@code throw new
   *       UnsupportedOperationException(...)}.
   *   <li>{@code tofile.implementation.inherited}, at the class, if the class inherits the default
   *       implementation of {@link Path#toFile()}, and the return type of the class's {@code
   *       getFileSystem()} method is not {@code @ToFileSupported} for a {@code @ToFileSupported}
   *       receiver. The default implementation throws unless {@code getFileSystem()} returns the
   *       default file system.
   * </ul>
   *
   * <p>An abstract class is not checked, because each concrete subclass is.
   *
   * @param tree a class declaration
   */
  private void checkPathImplementation(ClassTree tree) {
    TypeElement classElement = TreeUtils.elementFromDeclaration(tree);
    if (classElement == null
        || !classElement.getKind().isClass()
        || classElement.getModifiers().contains(Modifier.ABSTRACT)
        || !atypeFactory.isPath(classElement.asType())
        || !someConstructorReturnsToFileSupported(classElement)) {
      return;
    }

    ExecutableElement toFile = implementation(classElement, pathToFile);
    if (toFile == null) {
      return;
    }
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(toFile);
    if (declaringClass != null
        && declaringClass.equals(ElementUtils.enclosingTypeElement(pathToFile))) {
      // The class inherits the default implementation of Path.toFile().
      AnnotationMirror fileSystemAnno = getFileSystemResultForToFileSupportedReceiver(classElement);
      if (!AnnotationUtils.areSame(fileSystemAnno, atypeFactory.toFileSupported())) {
        checker.reportError(
            tree,
            "tofile.implementation.inherited",
            declaringClass.getSimpleName(),
            fileSystemAnno.getAnnotationType().asElement().getSimpleName());
      }
      return;
    }

    Tree toFileTree = atypeFactory.declarationFromElement(toFile);
    if (toFileTree instanceof MethodTree toFileMethod
        && TreeUtils.bodyIsThrowNew(
            toFileMethod,
            UnsupportedOperationException.class,
            checker.getProcessingEnvironment())) {
      checker.reportError(
          declaringClass != null && declaringClass.equals(classElement) ? toFileMethod : tree,
          "tofile.implementation.is.uoe");
    }
  }

  /**
   * Returns true if some constructor of {@code classElement} returns {@code @ToFileSupported}.
   *
   * @param classElement a class
   * @return true if some constructor of {@code classElement} returns {@code @ToFileSupported}
   */
  private boolean someConstructorReturnsToFileSupported(TypeElement classElement) {
    for (ExecutableElement constructor :
        ElementFilter.constructorsIn(classElement.getEnclosedElements())) {
      AnnotationMirror resultAnno =
          atypeFactory
              .getAnnotatedType(constructor)
              .getReturnType()
              .getPrimaryAnnotationInHierarchy(atypeFactory.maybeToFileSupported());
      if (resultAnno != null
          && AnnotationUtils.areSame(resultAnno, atypeFactory.toFileSupported())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the implementation of {@code method} that {@code classElement} declares or inherits.
   *
   * @param classElement a class
   * @param method a method that {@code classElement} declares or inherits
   * @return the implementation of {@code method} in {@code classElement}, or null if none is found
   */
  private @Nullable ExecutableElement implementation(
      TypeElement classElement, ExecutableElement method) {
    for (ExecutableElement member : ElementFilter.methodsIn(elements.getAllMembers(classElement))) {
      if (ElementUtils.isMethod(member, method, checker.getProcessingEnvironment())) {
        return member;
      }
    }
    return null;
  }

  /**
   * Returns the qualifier on the result of {@code classElement}'s {@code getFileSystem()} method,
   * when its receiver is {@code @ToFileSupported}.
   *
   * @param classElement a class that implements {@link Path}
   * @return the qualifier on the result of {@code getFileSystem()} for a {@code @ToFileSupported}
   *     receiver
   */
  private AnnotationMirror getFileSystemResultForToFileSupportedReceiver(TypeElement classElement) {
    ExecutableElement getFileSystem = implementation(classElement, pathGetFileSystem);
    if (getFileSystem == null) {
      return atypeFactory.maybeToFileSupported();
    }
    AnnotatedExecutableType getFileSystemType = atypeFactory.getAnnotatedType(getFileSystem);
    AnnotationMirror resultAnno =
        getFileSystemType
            .getReturnType()
            .getAnnotationInHierarchy(atypeFactory.maybeToFileSupported());
    if (resultAnno == null) {
      return atypeFactory.maybeToFileSupported();
    }
    if (atypeFactory.getQualifierHierarchy().isPolymorphicQualifier(resultAnno)) {
      // A polymorphic result is @ToFileSupported for a @ToFileSupported receiver, if the receiver
      // is polymorphic too.
      AnnotationMirror receiverAnno =
          getFileSystemType.getReceiverType() == null
              ? null
              : getFileSystemType
                  .getReceiverType()
                  .getPrimaryAnnotationInHierarchy(atypeFactory.maybeToFileSupported());
      if (receiverAnno != null
          && atypeFactory.getQualifierHierarchy().isPolymorphicQualifier(receiverAnno)) {
        return atypeFactory.toFileSupported();
      }
      return atypeFactory.maybeToFileSupported();
    }
    return resultAnno;
  }
}
