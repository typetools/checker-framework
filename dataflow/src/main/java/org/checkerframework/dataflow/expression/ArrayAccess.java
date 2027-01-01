package org.checkerframework.dataflow.expression;

import java.util.Collections;
import java.util.Objects;
import javax.lang.model.type.TypeKind;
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

  /**
   * If the array is an {@link ArrayCreation} whose initializers include the accessed element,
   * returns that initializer, which denotes the same value. Otherwise, returns this. For example,
   * the result for {@code new Object[] {x, y}[1]} is {@code y}.
   *
   * <p>This is useful after viewpoint adaptation: a call that passes the arguments {@code x} and
   * {@code y} to a varargs formal parameter creates such an array, so {@code #1[1]} becomes such an
   * array access.
   *
   * <p>The two denote the same value only until the array element is assigned. In particular, a
   * postcondition about {@code #1[1]} says nothing about {@code y}, because the callee might have
   * assigned to the array element.
   *
   * <p>Returns this if creating the array converts the initializer to a different primitive type,
   * because the initializer might not denote the converted value. For example, if {@code i} is an
   * {@code int}, then {@code new float[] {i}[0]} is not resolved: its value might differ from that
   * of {@code i}. By contrast, an initializer that is boxed is returned: a boxed value cannot be
   * modified, so the difference does not matter for determining side effects.
   *
   * @return the initializer that this array access denotes, or this if there is none
   */
  public JavaExpression resolveInitializer() {
    if (array instanceof ArrayCreation arrayCreation
        && index instanceof ValueLiteral literal
        && literal.getValue() instanceof Integer i
        && i >= 0
        && i < arrayCreation.getInitializers().size()) {
      JavaExpression initializer = arrayCreation.getInitializers().get(i);
      TypeKind elementKind = getType().getKind();
      if (!elementKind.isPrimitive() || initializer.getType().getKind() == elementKind) {
        return initializer;
      }
    }
    return this;
  }

  /**
   * Returns the given expression, with each array access in it replaced by the result of {@link
   * #resolveInitializer}. For example, the result for {@code new Object[] {x, y}[1].f} is {@code
   * y.f}.
   *
   * @param expr an expression
   * @return the expression, with each access to a known element of an array creation expression
   *     replaced by that element
   */
  public static JavaExpression resolveInitializers(JavaExpression expr) {
    return new JavaExpressionConverter() {
      @Override
      protected JavaExpression visitArrayAccess(ArrayAccess arrayAccessExpr, Void unused) {
        return ((ArrayAccess) super.visitArrayAccess(arrayAccessExpr, unused)).resolveInitializer();
      }
    }.convert(expr);
  }

  /**
   * Returns an expression that denotes the same location as {@code expr}, with each array access
   * within the location's array, index, or receiver replaced by the result of {@link
   * #resolveInitializer}. For example, the result for {@code new Object[] {x, y}[1].f} is {@code
   * y.f}.
   *
   * <p>This method differs from {@link #resolveInitializers} only if {@code expr} itself is an
   * access to a known element of an array creation expression. The element of the fresh array holds
   * the same value as the initializer, but the two are different locations: assigning to the
   * element does not change the initializer. For such an {@code expr}, the result is an element of
   * a fresh array that has only that initializer. For example, the result for {@code new Object[]
   * {x, y}[1]} is {@code new Object[] {y}[0]}, not {@code y}. The result does not mention the other
   * initializers, because an assignment to the location, or to the object that it holds, does not
   * affect them.
   *
   * @param expr an expression that code might assign to, or whose value code might modify
   * @return an expression for the same location, which mentions an initializer of an array creation
   *     expression only if the location holds it or is reached through it
   */
  public static JavaExpression resolveInitializersInLocation(JavaExpression expr) {
    if (!(expr instanceof ArrayAccess arrayAccess)) {
      return resolveInitializers(expr);
    }
    JavaExpression array = resolveInitializers(arrayAccess.getArray());
    JavaExpression index = resolveInitializers(arrayAccess.getIndex());
    ArrayAccess result = new ArrayAccess(arrayAccess.getType(), array, index);
    JavaExpression initializer = result.resolveInitializer();
    if (initializer.equals(result)) {
      return result;
    }
    return new ArrayAccess(
        arrayAccess.getType(),
        new ArrayCreation(
            array.getType(), Collections.emptyList(), Collections.singletonList(initializer)),
        new ValueLiteral(index.getType(), 0));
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
  public boolean containsAsReceiver(AnnotationProvider provider, JavaExpression other) {
    // The index is not consulted: `a[i]` is reached through `a`, but not through `i`.
    return syntacticEquals(other) || array.containsAsReceiver(provider, other);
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
