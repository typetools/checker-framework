package org.checkerframework.checker.seed;

import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import java.util.Random;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import org.checkerframework.checker.seed.qual.Seedable;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.ElementUtils;
import org.checkerframework.javacutil.TreeUtils;

/**
 * The annotated type factory for the Seed Checker.
 *
 * <p>It makes every override of {@link Random#setSeed(long)} require a {@code @Seedable} receiver,
 * as {@code jdk.astub} declares for {@link Random#setSeed(long)} itself. Without this, an override
 * with an unannotated receiver would accept any receiver, and the call {@code
 * ThreadLocalRandom.current().setSeed(0)} would type-check because it resolves to the override in
 * {@code ThreadLocalRandom}. The rule also applies to an override in an unannotated library.
 */
public class SeedAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The {@code @}{@link Seedable} annotation. */
  private final AnnotationMirror SEEDABLE =
      AnnotationBuilder.fromClass(getElementUtils(), Seedable.class);

  /** The {@link Random#setSeed(long)} method. */
  private final ExecutableElement randomSetSeed =
      TreeUtils.getMethod(Random.class, "setSeed", 1, getProcessingEnv());

  /**
   * Creates a SeedAnnotatedTypeFactory.
   *
   * @param checker the checker that uses this type factory
   */
  @SuppressWarnings("this-escape")
  public SeedAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    postInit();
  }

  /**
   * Returns true if the element is {@link Random#setSeed(long)} or a method that overrides it.
   *
   * @param elt an element
   * @return true if the element is {@link Random#setSeed(long)} or a method that overrides it
   */
  public boolean isSetSeed(Element elt) {
    return elt.getKind() == ElementKind.METHOD
        && ElementUtils.isMethod((ExecutableElement) elt, randomSetSeed, getProcessingEnv());
  }

  @Override
  public void addComputedTypeAnnotations(Element elt, AnnotatedTypeMirror type) {
    super.addComputedTypeAnnotations(elt, type);
    requireSeedableReceiver(elt, type);
  }

  @Override
  protected void addComputedTypeAnnotations(Tree tree, AnnotatedTypeMirror type, boolean iUseFlow) {
    super.addComputedTypeAnnotations(tree, type, iUseFlow);
    if (tree instanceof MethodTree method) {
      requireSeedableReceiver(TreeUtils.elementFromDeclaration(method), type);
    }
  }

  /**
   * If the element is {@link Random#setSeed(long)} or a method that overrides it, makes its
   * receiver {@code @Seedable}.
   *
   * @param elt an element
   * @param type the type of the element; is side-effected by this method
   */
  private void requireSeedableReceiver(Element elt, AnnotatedTypeMirror type) {
    if (type instanceof AnnotatedExecutableType methodType && isSetSeed(elt)) {
      AnnotatedDeclaredType receiver = methodType.getReceiverType();
      if (receiver != null) {
        receiver.replaceAnnotation(SEEDABLE);
      }
    }
  }
}
