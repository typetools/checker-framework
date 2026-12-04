package org.checkerframework.checker.randomsetseed;

import java.util.Random;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import org.checkerframework.checker.randomsetseed.qual.MaybeSettableSeed;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.TreeUtils;

/** The annotated type factory for the {@link RandomSetSeedChecker}. */
public class RandomSetSeedAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /** The {@code @MaybeSettableSeed} annotation. */
  public final AnnotationMirror MAYBE_SETTABLE_SEED =
      AnnotationBuilder.fromClass(elements, MaybeSettableSeed.class);

  /** The {@code @SettableSeed} annotation. */
  public final AnnotationMirror SETTABLE_SEED =
      AnnotationBuilder.fromClass(elements, SettableSeed.class);

  /** The {@code Random.setSeed(long)} method. */
  private final ExecutableElement randomSetSeed;

  /**
   * Creates a RandomSetSeedAnnotatedTypeFactory.
   *
   * @param checker the associated type-checker
   */
  @SuppressWarnings("this-escape")
  public RandomSetSeedAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    randomSetSeed = TreeUtils.getMethod(Random.class, "setSeed", 1, processingEnv);
    postInit();
  }

  /**
   * Returns true if {@code method} is {@code Random.setSeed(long)} or overrides it.
   *
   * @param method a method
   * @return true if {@code method} is {@code Random.setSeed(long)} or overrides it
   */
  public boolean isSetSeed(ExecutableElement method) {
    if (!method.getSimpleName().contentEquals("setSeed")
        || method.getParameters().size() != 1
        || method.getParameters().get(0).asType().getKind() != TypeKind.LONG) {
      return false;
    }
    if (method.equals(randomSetSeed)) {
      return true;
    }
    Element enclosing = method.getEnclosingElement();
    return enclosing instanceof TypeElement enclosingType
        && elements.overrides(method, randomSetSeed, enclosingType);
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation adds a type annotator that gives a {@code @SettableSeed} receiver to
   * {@code Random.setSeed(long)} and to each method that overrides it.
   */
  @Override
  protected TypeAnnotator createTypeAnnotator() {
    return new ListTypeAnnotator(
        new SetSeedReceiverTypeAnnotator(this), super.createTypeAnnotator());
  }

  /**
   * Gives a {@code @SettableSeed} receiver to {@code Random.setSeed(long)} and to each method that
   * overrides it, unless the receiver is explicitly annotated.
   *
   * <p>javac resolves a call such as {@code ThreadLocalRandom.current().setSeed(1)} to the
   * overriding method, and the receiver check of the framework uses the receiver type of that
   * overriding method. Without this annotator, the receiver of an override would default to
   * {@code @MaybeSettableSeed}, so the checker would accept every call to the override. This
   * annotator also handles an override in a library that the checker reads only as bytecode.
   */
  private class SetSeedReceiverTypeAnnotator extends TypeAnnotator {

    /**
     * Creates a SetSeedReceiverTypeAnnotator.
     *
     * @param atypeFactory the type factory
     */
    SetSeedReceiverTypeAnnotator(RandomSetSeedAnnotatedTypeFactory atypeFactory) {
      super(atypeFactory);
    }

    @Override
    public Void visitExecutable(AnnotatedExecutableType method, Void aVoid) {
      ExecutableElement element = method.getElement();
      if (isSetSeed(element)) {
        AnnotatedDeclaredType receiver = method.getReceiverType();
        if (receiver != null && !receiver.hasPrimaryAnnotationInHierarchy(MAYBE_SETTABLE_SEED)) {
          receiver.addAnnotation(SETTABLE_SEED);
        }
      }
      return super.visitExecutable(method, aVoid);
    }
  }
}
