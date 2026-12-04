package org.checkerframework.checker.seed;

import com.sun.source.tree.ClassTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.TreeScanner;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.seed.qual.Seedable;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.common.basetype.BaseTypeVisitor;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

/**
 * The visitor for the Seed Checker.
 *
 * <p>The call {@code r.setSeed(...)} is checked by the framework's ordinary receiver rule, because
 * the receiver of {@link java.util.Random#setSeed(long)} and of every override of it is
 * {@code @Seedable}. This visitor adds the checks that concern a user-defined subclass of {@link
 * java.util.Random}:
 *
 * <ul>
 *   <li>A constructor may declare a {@code @Seedable} result. The framework still requires the
 *       {@code super()} or {@code this()} call within it to be {@code @Seedable}.
 *   <li>A class whose {@code setSeed} implementation creates an {@link
 *       UnsupportedOperationException} may not have a {@code @Seedable} constructor.
 * </ul>
 *
 * <p>Limitations:
 *
 * <ul>
 *   <li>The second check is syntactic. It does not notice a {@code setSeed} implementation that
 *       throws an exception that was created elsewhere, such as in a helper method.
 *   <li>The constructors of {@link java.util.Random} call {@code setSeed} when the object is an
 *       instance of a subclass. The checker does not verify that the {@code setSeed} implementation
 *       of a subclass that is not {@code @Seedable} tolerates that call.
 * </ul>
 */
public class SeedVisitor extends BaseTypeVisitor<SeedAnnotatedTypeFactory> {

  /** The {@code @}{@link Seedable} annotation. */
  private final AnnotationMirror SEEDABLE;

  /** The type {@link UnsupportedOperationException}. */
  private final TypeMirror unsupportedOperationException;

  /**
   * Creates a SeedVisitor.
   *
   * @param checker the checker that uses this visitor
   */
  public SeedVisitor(BaseTypeChecker checker) {
    super(checker);
    SEEDABLE = AnnotationBuilder.fromClass(elements, Seedable.class);
    unsupportedOperationException =
        TypesUtils.typeFromClass(UnsupportedOperationException.class, types, elements);
  }

  /**
   * Does nothing, which permits a constructor to declare a {@code @Seedable} result. The
   * framework's rule that the {@code super()} or {@code this()} call must be a subtype of the
   * constructor result remains in force.
   */
  @Override
  protected void checkConstructorResult(
      AnnotatedExecutableType constructorType, ExecutableElement constructorElement) {}

  @Override
  public void processClassTree(ClassTree tree) {
    super.processClassTree(tree);
    if (!setSeedMayThrowUoe(tree)) {
      return;
    }
    for (Tree member : tree.getMembers()) {
      if (member instanceof MethodTree constructor
          && TreeUtils.isConstructor(constructor)
          && atypeFactory
              .getAnnotatedType(constructor)
              .getReturnType()
              .hasPrimaryAnnotation(SEEDABLE)) {
        checker.reportError(constructor, "seedable.setseed.uoe");
      }
    }
  }

  /**
   * Returns true if the class declares an implementation of {@link java.util.Random#setSeed(long)}
   * whose body creates an {@link UnsupportedOperationException}.
   *
   * <p>Any creation counts, not only an unconditional {@code throw}. A subclass of {@link
   * java.util.Random} cannot throw unconditionally, because the constructors of {@link
   * java.util.Random} call {@code setSeed}; for example, {@code ThreadLocalRandom.setSeed} throws
   * only after the object is initialized.
   *
   * @param tree a class declaration
   * @return true if the class's own {@code setSeed} implementation might throw {@link
   *     UnsupportedOperationException}
   */
  private boolean setSeedMayThrowUoe(ClassTree tree) {
    for (Tree member : tree.getMembers()) {
      if (member instanceof MethodTree method
          && method.getBody() != null
          && atypeFactory.isSetSeed(TreeUtils.elementFromDeclaration(method))) {
        return createsUoe(method.getBody());
      }
    }
    return false;
  }

  /**
   * Returns true if the tree contains a {@code new} expression whose type is {@link
   * UnsupportedOperationException} or a subclass of it.
   *
   * @param tree a tree
   * @return true if the tree creates an {@link UnsupportedOperationException}
   */
  private boolean createsUoe(Tree tree) {
    Boolean result =
        new TreeScanner<Boolean, Void>() {
          @Override
          public Boolean visitNewClass(NewClassTree newClass, Void p) {
            // Compare the type rather than the name, so that a class that shadows
            // java.lang.UnsupportedOperationException does not count, but a subclass of it does.
            return TypesUtils.isErasedSubtype(
                    TreeUtils.typeOf(newClass), unsupportedOperationException, types)
                || Boolean.TRUE.equals(super.visitNewClass(newClass, p));
          }

          @Override
          public Boolean reduce(@Nullable Boolean r1, @Nullable Boolean r2) {
            return Boolean.TRUE.equals(r1) || Boolean.TRUE.equals(r2);
          }
        }.scan(tree, null);
    return Boolean.TRUE.equals(result);
  }
}
