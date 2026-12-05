package org.checkerframework.checker.randomsetseed;

import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import java.util.Random;
import javax.lang.model.element.AnnotationMirror;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.randomsetseed.qual.MaybeSettableSeed;
import org.checkerframework.checker.randomsetseed.qual.SettableSeed;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedDeclaredType;
import org.checkerframework.framework.type.AnnotatedTypeMirror.AnnotatedExecutableType;
import org.checkerframework.framework.type.typeannotator.ListTypeAnnotator;
import org.checkerframework.framework.type.typeannotator.TypeAnnotator;
import org.checkerframework.javacutil.AnnotationBuilder;
import org.checkerframework.javacutil.AnnotationUtils;
import org.checkerframework.javacutil.TreeUtils;
import org.checkerframework.javacutil.TypesUtils;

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
   * @param checker a checker that uses this type factory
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
   * Returns true if the declaration of the class {@code type} is annotated {@code @SettableSeed},
   * in source code or in a stub file.
   *
   * @param type a class type
   * @return true if the declaration of the class {@code type} is annotated {@code @SettableSeed}
   */
  public boolean isDeclaredSettableSeed(TypeMirror type) {
    return AnnotationUtils.containsSame(getTypeDeclarationBounds(type), SETTABLE_SEED);
  }

  /**
   * {@inheritDoc}
   *
   * <p>In a constructor or initializer of a class that is neither final nor anonymous, this
   * implementation returns a {@code @MaybeSettableSeed} type in place of a {@code @SettableSeed} or
   * {@code @PolySettableSeed} type. There, {@code this} can be an instance of a subclass whose
   * constructor is not {@code @SettableSeed} and whose {@code setSeed} throws {@link
   * UnsupportedOperationException}. The checker does not examine the {@code setSeed} of such a
   * subclass. A {@code @SettableSeed} type for {@code this} would permit the constructor to call
   * {@code setSeed} or to store {@code this} in a {@code @SettableSeed} variable. Likewise, a
   * {@code @PolySettableSeed} type for {@code this} would permit a polymorphic constructor to store
   * {@code this} in a {@code @PolySettableSeed} variable, which the {@code super()} call of such a
   * subclass can resolve to {@code @SettableSeed}.
   *
   * <p>The exception is a class whose declaration is annotated {@code @SettableSeed}. Each named
   * subclass of such a class must be declared {@code @SettableSeed} too, so each of its
   * constructors is {@code @SettableSeed} and the checker examines its {@code setSeed}. The checker
   * also examines the {@code setSeed} of each anonymous subclass. There, {@code this} keeps its
   * {@code @SettableSeed} type.
   */
  @Override
  public @Nullable AnnotatedDeclaredType getSelfType(Tree tree) {
    AnnotatedDeclaredType selfType = super.getSelfType(tree);
    // Downgrade a @PolySettableSeed self type too.  Otherwise, a polymorphic constructor could
    // store
    // `this` where a caller, such as the super() call of an unannotated subclass, resolves the
    // polymorphic qualifier to @SettableSeed.
    if (selfType == null || selfType.hasPrimaryAnnotation(MAYBE_SETTABLE_SEED)) {
      return selfType;
    }
    Tree enclosing = TreeUtils.isClassTree(tree) ? tree : getEnclosingClassOrMethod(tree);
    if (enclosing instanceof MethodTree method && !TreeUtils.isConstructor(method)) {
      // In a method, `this` has the type of the method's receiver, which each caller supplies.
      return selfType;
    }
    TypeElement classElement = TypesUtils.getTypeElement(selfType.getUnderlyingType());
    if (classElement == null
        || classElement.getModifiers().contains(Modifier.FINAL)
        || classElement.getNestingKind() == NestingKind.ANONYMOUS
        || isDeclaredSettableSeed(classElement.asType())) {
      return selfType;
    }
    AnnotatedDeclaredType result = selfType.deepCopy();
    result.replaceAnnotation(MAYBE_SETTABLE_SEED);
    return result;
  }

  /**
   * {@inheritDoc}
   *
   * <p>This implementation adds a type annotator that gives a {@code @SettableSeed} receiver to
   * {@code Random.setSeed(long)} and to each method that overrides it.
   */
  @Override
  protected TypeAnnotator createTypeAnnotator() {
    return new ListTypeAnnotator(new SetSeedReceiverTypeAnnotator(), super.createTypeAnnotator());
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

    /** Creates a SetSeedReceiverTypeAnnotator. */
    SetSeedReceiverTypeAnnotator() {
      super(RandomSetSeedAnnotatedTypeFactory.this);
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
