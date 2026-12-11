package org.checkerframework.checker.pathtofile;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Symbol.TypeSymbol;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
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
import org.checkerframework.framework.util.AnnotatedTypes;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreePathUtil;
import org.checkerframework.javacutil.TreeUtils;

/**
 * The visitor for the {@link PathToFileChecker}. In addition to the standard errors, it issues
 * {@code tofile.implementation.is.uoe} or {@code tofile.implementation.inherited} for a concrete
 * class that implements {@link Path}, has a constructor that can return a {@code @ToFileSupported}
 * object, and implements {@link Path#toFile()} in a way that throws {@link
 * UnsupportedOperationException}; see {@link #checkPathImplementation}.
 */
public class PathToFileVisitor extends BaseTypeVisitor<PathToFileAnnotatedTypeFactory> {

  /** The {@link Path#toFile()} method. */
  private final ExecutableElement pathToFile;

  /** The {@link Path#getFileSystem()} method. */
  private final ExecutableElement pathGetFileSystem;

  /** The javac type utilities. */
  private final com.sun.tools.javac.code.Types javacTypes;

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
    this.javacTypes =
        com.sun.tools.javac.code.Types.instance(
            ((JavacProcessingEnvironment) checker.getProcessingEnvironment()).getContext());
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation issues no warning for a constructor of a class that implements {@link
   * Path}. By default, the result of each constructor is {@code @ToFileSupported}, and {@link
   * #checkPathImplementation} issues an error if such a class implements {@code toFile()} as {@code
   * throw new UnsupportedOperationException(...)}.
   */
  @Override
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {
    TypeElement classElement = ElementUtils.enclosingTypeElement(constructorElement);
    if (classElement != null && atypeFactory.isPath(classElement.asType())) {
      return;
    }
    super.checkConstructorResult(constructorType, constructorElement);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation issues no error in a class that implements {@link Path} and either
   * declares {@code toFile()} itself or inherits the default implementation of {@link
   * Path#toFile()}. Whether such a class supports {@code toFile()} depends on that implementation
   * of {@code toFile()} (and on {@code getFileSystem()}), not on the superclass. For example, a
   * subclass of a class whose constructor returns {@code @MaybeToFileSupported} can implement
   * {@code toFile()}, and its constructor can return {@code @ToFileSupported}. For such a class,
   * {@link #checkPathImplementation} issues an error if the implementation of {@code toFile()}
   * throws {@link UnsupportedOperationException} in a way that it can detect.
   */
  @Override
  protected void checkThisOrSuperConstructorCall(
      MethodInvocationTree call, @CompilerMessageKey String errorKey) {
    ClassTree enclosingClass = TreePathUtil.enclosingClass(atypeFactory.getPath(call));
    TypeElement classElement =
        enclosingClass == null ? null : TreeUtils.elementFromDeclaration(enclosingClass);
    if (classElement != null
        && atypeFactory.isPath(classElement.asType())
        && declaresOrInheritsDefaultToFile(classElement)) {
      return;
    }
    super.checkThisOrSuperConstructorCall(call, errorKey);
  }

  /**
   * Returns true if {@code classElement} declares {@code toFile()} or inherits the default
   * implementation of {@link Path#toFile()}.
   *
   * @param classElement a class that implements {@link Path}
   * @return true if the implementation of {@code toFile()} in {@code classElement} is declared in
   *     {@code classElement} or in {@link Path}
   */
  private boolean declaresOrInheritsDefaultToFile(TypeElement classElement) {
    ExecutableElement toFile = implementation(classElement, pathToFile);
    if (toFile == null) {
      return false;
    }
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(toFile);
    return classElement.equals(declaringClass)
        || ElementUtils.enclosingTypeElement(pathToFile).equals(declaringClass);
  }

  @Override
  public void processClassTree(ClassTree tree) {
    super.processClassTree(tree);
    checkPathImplementation(tree);
  }

  /**
   * If {@code tree} is a concrete class that implements {@link Path}, and some constructor of it
   * returns {@code @ToFileSupported} or {@code @PolyToFileSupported}, then issues an error if the
   * class's implementation of {@link Path#toFile()} throws {@link UnsupportedOperationException}:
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
   * <p>This method issues no error for an abstract class. It issues the error for each concrete
   * subclass instead.
   *
   * @param tree a class declaration
   */
  private void checkPathImplementation(ClassTree tree) {
    TypeElement classElement = TreeUtils.elementFromDeclaration(tree);
    if (classElement == null
        || !classElement.getKind().isClass()
        || classElement.getModifiers().contains(Modifier.ABSTRACT)
        || !atypeFactory.isPath(classElement.asType())
        || !someConstructorCanReturnToFileSupported(classElement)) {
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
   * Returns true if some constructor of {@code classElement} can return a {@code @ToFileSupported}
   * object. That is, the constructor's result is {@code @ToFileSupported} or
   * {@code @PolyToFileSupported}. A {@code @PolyToFileSupported} constructor returns a
   * {@code @ToFileSupported} object when its arguments are {@code @ToFileSupported}.
   *
   * @param classElement a class
   * @return true if the result of some constructor of {@code classElement} is not
   *     {@code @MaybeToFileSupported}
   */
  private boolean someConstructorCanReturnToFileSupported(TypeElement classElement) {
    for (ExecutableElement constructor :
        ElementFilter.constructorsIn(classElement.getEnclosedElements())) {
      AnnotationMirror resultAnno =
          atypeFactory
              .getAnnotatedType(constructor)
              .getReturnType()
              .getPrimaryAnnotationInHierarchy(atypeFactory.maybeToFileSupported());
      if (resultAnno != null
          && !AnnotationUtils.areSame(resultAnno, atypeFactory.maybeToFileSupported())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Returns the implementation of {@code method} that {@code classElement} declares or inherits.
   * The implementation can be declared in a superclass that does not itself implement the interface
   * that declares {@code method}, as in {@code class Child extends Base implements Path}.
   *
   * @param classElement a class
   * @param method a method that {@code classElement} declares or inherits
   * @return the implementation of {@code method} in {@code classElement}, or null if none is found
   */
  private @Nullable ExecutableElement implementation(
      TypeElement classElement, ExecutableElement method) {
    // MethodSymbol.implementation() determines overriding in the context of classElement, so it
    // finds an implementation in a superclass that does not implement the interface that declares
    // `method`.  If it finds none, search all members, which include default methods of interfaces.
    MethodSymbol classImplementation =
        ((MethodSymbol) method).implementation((TypeSymbol) classElement, javacTypes, true);
    if (classImplementation != null) {
      return classImplementation;
    }
    for (ExecutableElement member : ElementFilter.methodsIn(elements.getAllMembers(classElement))) {
      if (ElementUtils.isMethod(member, method, checker.getProcessingEnvironment())) {
        return member;
      }
    }
    return null;
  }

  /**
   * Returns the qualifier on the result of {@code classElement}'s {@code getFileSystem()} method,
   * when its receiver is {@code @ToFileSupported}. The result type is viewed as a member of {@code
   * classElement}, so a type argument that {@code classElement} supplies to a generic superclass
   * determines the qualifier.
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
    // View getFileSystem() as a member of classElement, so that the type arguments that
    // classElement supplies to its supertypes are substituted into the result type.
    AnnotatedExecutableType getFileSystemType =
        AnnotatedTypes.asMemberOf(
            types, atypeFactory, atypeFactory.getAnnotatedType(classElement), getFileSystem);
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
