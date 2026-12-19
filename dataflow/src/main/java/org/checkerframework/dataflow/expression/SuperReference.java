package org.checkerframework.dataflow.expression;

import java.util.List;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.Name;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.TypesUtils;

/** A use of {@code super}. */
public class SuperReference extends JavaExpression {

  /**
   * Creates a new {@link SuperReference}.
   *
   * @param type the type of the {@code super} reference
   */
  public SuperReference(TypeMirror type) {
    super(type);
  }

  @SuppressWarnings("unchecked") // generic cast
  @Override
  public <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz) {
    return getClass() == clazz ? (T) this : null;
  }

  @Override
  public boolean isDeterministic(AnnotationProvider provider) {
    return true;
  }

  @Override
  public boolean isAssignableByOtherCode() {
    return false;
  }

  @Override
  public boolean isModifiableByOtherCode() {
    return !TypesUtils.isImmutableTypeInJdk(type);
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    return obj instanceof SuperReference;
  }

  @Override
  public int hashCode() {
    return 0;
  }

  @Override
  public boolean syntacticEquals(JavaExpression je) {
    return je instanceof SuperReference;
  }

  @Override
  public boolean containsSyntacticEqualJavaExpression(JavaExpression other) {
    return this.syntacticEquals(other);
  }

  /**
   * {@inheritDoc}
   *
   * <p>{@code super} denotes the same object as {@code this}, so this method returns true if {@code
   * reachers} contains {@code super} or {@code this}.
   */
  @Override
  public boolean isDefinitelyReachedThrough(
      AnnotationProvider provider, List<? extends JavaExpression> reachers) {
    for (JavaExpression reacher : reachers) {
      if (reacher instanceof SuperReference || reacher instanceof ThisReference) {
        return true;
      }
    }
    return false;
  }

  @Override
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    return false;
  }

  @Override
  public <R, P> R accept(JavaExpressionVisitor<R, P> visitor, P p) {
    return visitor.visitSuperReference(this, p);
  }

  /**
   * {@inheritDoc}
   *
   * <p>A {@code super} that is qualified by an interface, such as {@code I.super}, retains its
   * qualifier. Some clients compare expressions by their printed forms, and {@code I.super.m()}
   * and {@code J.super.m()} might invoke different methods. An unqualified {@code super} has a
   * class type, and it prints as {@code super}.
   */
  @Override
  public String toString() {
    if (type.getKind() == TypeKind.DECLARED
        && ((DeclaredType) type).asElement() instanceof TypeElement typeElement
        && typeElement.getKind() == ElementKind.INTERFACE) {
      // The qualified name is empty for a local interface.
      Name qualifiedName = typeElement.getQualifiedName();
      return (qualifiedName.length() == 0 ? typeElement.getSimpleName() : qualifiedName) + ".super";
    }
    return "super";
  }
}
