package org.checkerframework.dataflow.expression;

import java.util.List;
import java.util.Objects;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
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
    return (other instanceof ArrayAccess otherArrayAccess
            && (store.canAlias(array, otherArrayAccess.array)
                || mightBeSameArrayViaNonClassElementType(
                    array.getType(), otherArrayAccess.array.getType())))
        || array.containsModifiableAliasOf(store, other)
        || index.containsModifiableAliasOf(store, other);
  }

  /**
   * Returns true if {@code a} and {@code b} are array types of reference elements, and the element
   * type (the component type, after removing every array dimension) of one of them is not a class
   * type: it is an interface, type variable, wildcard, intersection, or union type. Two such arrays
   * might be the same array even if neither type is a subtype of the other, which {@link
   * Store#canAlias} might not account for. For example, if {@code D extends C implements
   * Serializable}, then one {@code D[]} can be both a {@code C[]} and a {@code Serializable[]}.
   *
   * <p>This is conservative: it does not determine whether some class can have both element types.
   *
   * @param a a type
   * @param b a type
   * @return true if {@code a} and {@code b} are arrays of reference elements, and the element type
   *     of one of them is not a class type
   */
  private static boolean mightBeSameArrayViaNonClassElementType(TypeMirror a, TypeMirror b) {
    @Nullable TypeMirror elementA = referenceElementType(a);
    @Nullable TypeMirror elementB = referenceElementType(b);
    if (elementA == null || elementB == null) {
      return false;
    }
    return !isClassType(elementA) || !isClassType(elementB);
  }

  /**
   * Returns the element type of the given type -- its component type, after removing every array
   * dimension -- if the given type is an array type and its element type is a reference type.
   * Otherwise, returns null.
   *
   * @param type a type
   * @return the element type of {@code type} if it is an array of references, or null
   */
  private static @Nullable TypeMirror referenceElementType(TypeMirror type) {
    if (type.getKind() != TypeKind.ARRAY) {
      return null;
    }
    TypeMirror elementType = type;
    while (elementType.getKind() == TypeKind.ARRAY) {
      elementType = ((ArrayType) elementType).getComponentType();
    }
    return elementType.getKind().isPrimitive() ? null : elementType;
  }

  /**
   * Returns true if the given type is a class (or enum or record) type, not an interface, type
   * variable, wildcard, intersection, or union type.
   *
   * @param type a reference type
   * @return true if {@code type} is a class type
   */
  private static boolean isClassType(TypeMirror type) {
    return type.getKind() == TypeKind.DECLARED
        && !((DeclaredType) type).asElement().getKind().isInterface();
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
