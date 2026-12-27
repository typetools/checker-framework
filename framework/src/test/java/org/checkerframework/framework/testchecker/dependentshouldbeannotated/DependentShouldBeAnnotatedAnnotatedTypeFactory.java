package org.checkerframework.framework.testchecker.dependentshouldbeannotated;

import java.lang.annotation.Annotation;
import java.util.Set;
import javax.lang.model.element.Element;
import javax.lang.model.type.TypeKind;
import javax.lang.model.util.Elements;
import org.checkerframework.common.basetype.BaseAnnotatedTypeFactory;
import org.checkerframework.common.basetype.BaseTypeChecker;
import org.checkerframework.framework.qual.TypeUseLocation;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Bot;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Invalid;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1S2;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H1Top;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2Bot;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2S1;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2S2;
import org.checkerframework.framework.testchecker.h1h2checker.quals.H2Top;
import org.checkerframework.framework.type.AnnotatedTypeFactory;
import org.checkerframework.framework.type.AnnotatedTypeMirror;
import org.checkerframework.framework.util.defaults.QualifierDefaults;
import org.checkerframework.javacutil.AnnotationBuilder;

/**
 * Adds a checked code default of {@code @H1Bot} for {@link TypeUseLocation#RETURN}, and uses an
 * applier that applies a RETURN default only to a return type that is already annotated with
 * {@code @H2S1}.
 *
 * <p>Two RETURN defaults in the H1 hierarchy might therefore not be redundant: if a default for
 * {@code @H2S1} comes between them, then the first one does not apply but the second one does.
 */
public class DependentShouldBeAnnotatedAnnotatedTypeFactory extends BaseAnnotatedTypeFactory {

  /**
   * Creates a DependentShouldBeAnnotatedAnnotatedTypeFactory.
   *
   * @param checker the checker
   */
  @SuppressWarnings("this-escape")
  public DependentShouldBeAnnotatedAnnotatedTypeFactory(BaseTypeChecker checker) {
    super(checker);
    this.postInit();
  }

  @Override
  protected Set<Class<? extends Annotation>> createSupportedTypeQualifiers() {
    return Set.of(
        H1Top.class,
        H1S1.class,
        H1S2.class,
        H1Invalid.class,
        H1Bot.class,
        H2Top.class,
        H2S1.class,
        H2S2.class,
        H2Bot.class);
  }

  @Override
  protected void addCheckedCodeDefaults(QualifierDefaults defs) {
    super.addCheckedCodeDefaults(defs);
    defs.addCheckedCodeDefault(
        AnnotationBuilder.fromClass(getElementUtils(), H1Bot.class), TypeUseLocation.RETURN);
  }

  @Override
  protected QualifierDefaults createQualifierDefaults() {
    return new DependentQualifierDefaults(elements, this);
  }

  /** QualifierDefaults whose applier is a {@link DependentApplier}. */
  private static class DependentQualifierDefaults extends QualifierDefaults {

    /**
     * Creates a DependentQualifierDefaults.
     *
     * @param elements the element utilities
     * @param atypeFactory the type factory
     */
    public DependentQualifierDefaults(Elements elements, AnnotatedTypeFactory atypeFactory) {
      super(elements, atypeFactory);
    }

    @Override
    protected DefaultApplierElement createDefaultApplierElement(
        AnnotatedTypeFactory atypeFactory,
        Element annotationScope,
        AnnotatedTypeMirror type,
        boolean applyToTypeVar) {
      return new DependentApplier(atypeFactory, annotationScope, type, applyToTypeVar);
    }

    /**
     * An applier that applies a RETURN default only to a return type that is already annotated with
     * {@code @H2S1}, and applies every other default as usual.
     */
    private class DependentApplier extends DefaultApplierElement {

      /**
       * Creates a DependentApplier.
       *
       * @param atypeFactory the type factory
       * @param scope the element whose defaults are being applied
       * @param type the type to which to apply defaults
       * @param applyToTypeVar true if the default should be applied to the primary annotation of a
       *     local variable whose type is a type variable
       */
      public DependentApplier(
          AnnotatedTypeFactory atypeFactory,
          Element scope,
          AnnotatedTypeMirror type,
          boolean applyToTypeVar) {
        super(atypeFactory, scope, type, applyToTypeVar);
      }

      @Override
      protected boolean shouldBeAnnotated(AnnotatedTypeMirror type, boolean applyToTypeVar) {
        if (!super.shouldBeAnnotated(type, applyToTypeVar)) {
          return false;
        }
        // The executable type itself must be accepted, or else its return type is not considered.
        return location != TypeUseLocation.RETURN
            || type.getKind() == TypeKind.EXECUTABLE
            || type.hasAnnotation(H2S1.class);
      }
    }
  }
}
