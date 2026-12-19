package org.checkerframework.dataflow.expression;

import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.analysis.Store;
import org.checkerframework.javacutil.AnnotationProvider;
import org.checkerframework.javacutil.TypeAnnotationUtils;

/**
 * A ClassName represents either a class literal or the occurrence of a class as part of a static
 * field access or static method invocation.
 */
public class ClassName extends JavaExpression {
  /**
   * The string representation of the raw type of this, without type annotations, such as {@code
   * java.util.List}.
   */
  private final String typeString;

  /**
   * Creates a new ClassName object for the given type.
   *
   * @param type the type for the new ClassName. If it will represent a class literal, the type is
   *     declared, primitive, void, or array of one of them. If it represents part of a static field
   *     access or static method invocation, the type is declared, type variable, or array
   *     (including array of primitive).
   */
  public ClassName(TypeMirror type) {
    super(type);
    // A type that javac gives an expression can carry type annotations, as when the qualifier of a
    // static method call is a variable whose declared type is `@Nullable C`. They do not change the
    // class that the qualifier names.
    this.typeString = withoutTypeArguments(unannotatedTypeString(type));
  }

  /**
   * Returns the printed form of the given type, without type annotations and possibly without type
   * arguments. Unlike printing {@link TypeAnnotationUtils#unannotatedType}, this removes the
   * annotations from a declared type such as {@code java.util.@A List<String>} and from the
   * component type of an array of a primitive type, such as {@code @A int[]}, which {@code
   * Type.stripMetadata()} does not remove on some JDKs. It does so by printing a declared type or
   * type variable from the names of its elements.
   *
   * @param type a type
   * @return the printed form of {@code type}, without type annotations
   */
  private static String unannotatedTypeString(TypeMirror type) {
    switch (type.getKind()) {
      case ARRAY -> {
        return unannotatedTypeString(((ArrayType) type).getComponentType()) + "[]";
      }
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        TypeElement element = (TypeElement) declaredType.asElement();
        TypeMirror enclosingType = declaredType.getEnclosingType();
        // As in javac's printing of a type, the enclosing type is printed for an inner class, as in
        // `java.util.HashMap<K,V>.KeySet`.
        if (enclosingType.getKind() == TypeKind.DECLARED
            && element.getNestingKind() == NestingKind.MEMBER) {
          return unannotatedTypeString(enclosingType) + "." + element.getSimpleName();
        }
        String qualifiedName = element.getQualifiedName().toString();
        if (!qualifiedName.isEmpty()) {
          return qualifiedName;
        }
        // An anonymous class has no qualified name.
        return TypeAnnotationUtils.unannotatedType(type).toString();
      }
      case TYPEVAR -> {
        return ((TypeVariable) type).asElement().getSimpleName().toString();
      }
      default -> {
        return TypeAnnotationUtils.unannotatedType(type).toString();
      }
    }
  }

  /**
   * Returns the given printed type, without its type arguments. For example, returns {@code
   * java.util.HashMap.KeySet} for {@code java.util.HashMap<K,V>.KeySet}.
   *
   * @param typeString a printed type
   * @return the printed type without its type arguments
   */
  private static String withoutTypeArguments(String typeString) {
    if (typeString.indexOf('<') == -1) {
      return typeString;
    }
    StringBuilder result = new StringBuilder(typeString.length());
    int depth = 0;
    for (int i = 0; i < typeString.length(); i++) {
      char c = typeString.charAt(i);
      if (c == '<') {
        depth++;
      } else if (c == '>') {
        depth--;
      } else if (depth == 0) {
        result.append(c);
      }
    }
    return result.toString();
  }

  /**
   * Returns the printed form of the raw type of this, such as {@code java.util.List}. Unlike {@link
   * #toString}, the result does not end with {@code .class}; it is the form that a static field
   * access or static method invocation uses.
   *
   * @return the printed form of the raw type of this
   */
  public String getTypeString() {
    return typeString;
  }

  @Override
  public String toString() {
    return typeString + ".class";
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
    return false;
  }

  @Override
  public boolean equals(@Nullable Object obj) {
    if (!(obj instanceof ClassName other)) {
      return false;
    }
    return typeString.equals(other.typeString);
  }

  @Override
  public int hashCode() {
    return typeString.hashCode();
  }

  @Override
  public boolean syntacticEquals(JavaExpression je) {
    if (!(je instanceof ClassName other)) {
      return false;
    }
    return typeString.equals(other.typeString);
  }

  @Override
  public boolean containsSyntacticEqualJavaExpression(JavaExpression other) {
    return this.syntacticEquals(other);
  }

  @Override
  public boolean containsModifiableAliasOf(Store<?> store, JavaExpression other) {
    return false; // not modifiable
  }

  @Override
  public <R, P> R accept(JavaExpressionVisitor<R, P> visitor, P p) {
    return visitor.visitClassName(this, p);
  }
}
