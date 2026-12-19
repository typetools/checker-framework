package org.checkerframework.dataflow.expression;

import java.util.List;
import java.util.Objects;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.javacutil.AnnotationProvider;

/** An array access. */
public class ArrayAccess extends JavaExpression {

  /** The array being accessed. */
  protected final JavaExpression array;

  /** The index; an expression of type int. */
  protected final JavaExpression index;

  /**
   * Creates a new ArrayAccess.
   *
   * @param type the type of the array access
   * @param array the array being accessed
   * @param index the index; an expression of type int
   */
  public ArrayAccess(TypeMirror type, JavaExpression array, JavaExpression index) {
    super(type);
    this.array = array;
    this.index = index;
  }

  @SuppressWarnings("unchecked") // generic cast
  @Override
  public <T extends JavaExpression> @Nullable T containedOfClass(Class<T> clazz) {
    if (getClass() == clazz) {
      return (T) this;
    }
    T result = array.containedOfClass(clazz);
    if (result != null) {
      return result;
    }
    return index.containedOfClass(clazz);
  }

  @Override
  public boolean isDeterministic(AnnotationProvider provider) {
    return array.isDeterministic(provider) && index.isDeterministic(provider);
  }

  /**
   * Returns the array being accessed.
   *
   * @return the array being accessed
   */
  public JavaExpression getArray() {
    return array;
  }

  public JavaExpression getIndex() {
    return index;
  }

  @Override
  public boolean isAssignableByOtherCode() {
    return true;
  }

  @Override
  public boolean isModifiableByOtherCode() {
    return true;
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (!(obj instanceof ArrayAccess other)) {
      return false;
    }
    return array.equals(other.array) && index.equals(other.index);
  }

  @Override
  public int hashCode() {
    return Objects.hash(array, index);
  }

  @Override
  public boolean syntacticEquals(JavaExpression je) {
    if (!(je instanceof ArrayAccess other)) {
      return false;
    }
    return array.syntacticEquals(other.array) && index.syntacticEquals(other.index);
  }

  @Override
  public boolean containsSyntacticEqualJavaExpression(JavaExpression other) {
    return syntacticEquals(other)
        || array.containsSyntacticEqualJavaExpression(other)
        || index.containsSyntacticEqualJavaExpression(other);
  }

  @Override
  public boolean isDefinitelyReachedThrough(
      AnnotationProvider provider, List<? extends JavaExpression> reachers) {
    // The index is not consulted: `a[i]` is reached through `a`, but not through `i`.
    return syntacticEqualsAny(reachers) || array.isDefinitelyReachedThrough(provider, reachers);
  }

  @Override
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    // `other` might denote the same location as this array access if it accesses an element of an
    // array that might be the same array.
    // `Store.canAlias` might return false for two arrays that can be the same array, such as a
    // `C[]` and a `Serializable[]`, which are the same array if it is a `D[]` where `D extends C
    // implements Serializable`.
    return (other instanceof ArrayAccess otherArrayAccess
            && store.canAliasConservatively(array, otherArrayAccess.array))
        || array.containsModifiableAliasOf(store, other)
        || index.containsModifiableAliasOf(store, other);
  }

  @Override
  public String toString() {
    StringBuilder result = new StringBuilder();
    result.append(array.toStringAsPostfixOperand());
    result.append('[');
    result.append(index.toString());
    result.append(']');
    return result.toString();
  }

  @Override
  public <R, P> R accept(JavaExpressionVisitor<R, P> visitor, P p) {
    return visitor.visitArrayAccess(this, p);
  }
}
