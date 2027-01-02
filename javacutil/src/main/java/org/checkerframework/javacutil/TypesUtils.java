package org.checkerframework.javacutil;

import com.sun.tools.javac.code.BoundKind;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Lint.LintCategory;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symtab;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Type.CapturedType;
import com.sun.tools.javac.code.Type.ClassType;
import com.sun.tools.javac.code.Type.IntersectionClassType;
import com.sun.tools.javac.code.TypeTag;
import com.sun.tools.javac.code.Types.FunctionDescriptorLookupError;
import com.sun.tools.javac.model.JavacTypes;
import com.sun.tools.javac.processing.JavacProcessingEnvironment;
import com.sun.tools.javac.util.Context;
import com.sun.tools.javac.util.ListBuffer;
import com.sun.tools.javac.util.Names;
import com.sun.tools.javac.util.Warner;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import javax.annotation.processing.ProcessingEnvironment;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Name;
import javax.lang.model.element.NestingKind;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.ExecutableType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.PrimitiveType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.UnionType;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.Elements;
import javax.lang.model.util.Types;
import org.checkerframework.checker.interning.qual.EqualsMethod;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.checker.signature.qual.BinaryName;
import org.checkerframework.checker.signature.qual.CanonicalNameOrEmpty;
import org.checkerframework.checker.signature.qual.FullyQualifiedName;
import org.plumelib.util.CollectionsP;
import org.plumelib.util.ImmutableTypes;
import org.plumelib.util.StringsP;

/**
 * A utility class that helps with {@link TypeMirror}s. It complements {@link Types}, providing
 * methods that {@link Types} does not.
 */
public final class TypesUtils {

  /** Class cannot be instantiated. */
  private TypesUtils() {
    throw new AssertionError("Class TypesUtils cannot be instantiated.");
  }

  // Creating types

  /**
   * Returns the {@link TypeMirror} for a given {@link Class}.
   *
   * @param clazz a class
   * @param types the type utilities
   * @param elements the element utilities
   * @return the TypeMirror for {@code clazz}
   */
  public static TypeMirror typeFromClass(Class<?> clazz, Types types, Elements elements) {
    if (clazz == void.class) {
      return types.getNoType(TypeKind.VOID);
    } else if (clazz.isPrimitive()) {
      String primitiveName = clazz.getName().toUpperCase(Locale.getDefault());
      TypeKind primitiveKind = TypeKind.valueOf(primitiveName);
      return types.getPrimitiveType(primitiveKind);
    } else if (clazz.isArray()) {
      TypeMirror componentType = typeFromClass(clazz.getComponentType(), types, elements);
      return types.getArrayType(componentType);
    } else {
      String name = clazz.getCanonicalName();
      assert name != null : "@AssumeAssertion(nullness): assumption";
      TypeElement element = elements.getTypeElement(name);
      if (element == null) {
        throw new BugInCF("No element for: " + clazz);
      }
      return element.asType();
    }
  }

  /**
   * Returns an {@link ArrayType} with elements of type {@code componentType}.
   *
   * @param componentType the component type of the created array type
   * @param types the type utilities
   * @return an {@link ArrayType} whose elements have type {@code componentType}
   */
  public static ArrayType createArrayType(TypeMirror componentType, Types types) {
    JavacTypes t = (JavacTypes) types;
    return t.getArrayType(componentType);
  }

  // Creating a Class<?>

  /**
   * Returns the {@link Class} for a given {@link TypeMirror}. For a type variable or intersection
   * type, returns the class of its erasure. Returns {@code Object.class} if it cannot determine
   * anything more specific. Does not initialize the returned class, so does not run its static
   * initializer.
   *
   * @param typeMirror a TypeMirror
   * @return the class for {@code typeMirror}
   */
  @SuppressWarnings(
      "StatementSwitchToExpressionSwitch") // Task :javacutil:javadoc fails under JDK 17
  public static Class<?> getClassFromType(TypeMirror typeMirror) {

    switch (typeMirror.getKind()) {
      case INT:
        return int.class;
      case LONG:
        return long.class;
      case SHORT:
        return short.class;
      case BYTE:
        return byte.class;
      case CHAR:
        return char.class;
      case DOUBLE:
        return double.class;
      case FLOAT:
        return float.class;
      case BOOLEAN:
        return boolean.class;

      case ARRAY:
        Class<?> componentClass = getClassFromType(((ArrayType) typeMirror).getComponentType());
        return componentClass.arrayType();

      case TYPEVAR:
        return getClassFromType(((TypeVariable) typeMirror).getUpperBound());

      case INTERSECTION:
        return getClassFromType(((IntersectionType) typeMirror).getBounds().get(0));

      case DECLARED:
        // Class.forName requires a binary name, such as "java.util.Map$Entry", not a canonical
        // name, such as "java.util.Map.Entry".
        @BinaryName String typeString = binaryName(typeMirror);
        try {
          // Do not initialize the class:  its static initializer could have side effects within
          // the compiler, or could throw an exception.
          return Class.forName(typeString, false, TypesUtils.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
          return Object.class;
        }

      default:
        return Object.class;
    }
  }

  // Getters

  /**
   * Gets the fully qualified name for a provided type. It returns an empty name if type is an
   * anonymous type.
   *
   * @param type the declared type
   * @return the name corresponding to that type
   */
  @SuppressWarnings("signature:return") // todo: add fake override of Name.toString.
  public static @CanonicalNameOrEmpty String getQualifiedName(DeclaredType type) {
    TypeElement element = (TypeElement) type.asElement();
    @CanonicalNameOrEmpty Name name = element.getQualifiedName();
    return name.toString();
  }

  /**
   * Returns the simple type name, without annotations but including array brackets.
   *
   * @param type a type
   * @return the simple type name
   */
  public static String simpleTypeName(TypeMirror type) {
    return switch (type.getKind()) {
      case ARRAY -> simpleTypeName(((ArrayType) type).getComponentType()) + "[]";
      case TYPEVAR -> ((TypeVariable) type).asElement().getSimpleName().toString();
      case DECLARED -> ((DeclaredType) type).asElement().getSimpleName().toString();
      case INTERSECTION -> {
        StringJoiner sjI = new StringJoiner(" & ");
        for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
          sjI.add(simpleTypeName(bound));
        }
        yield sjI.toString();
      }
      case NULL -> "<nulltype>";
      case VOID -> "void";
      case WILDCARD -> {
        WildcardType wildcard = (WildcardType) type;
        TypeMirror extendsBound = wildcard.getExtendsBound();
        TypeMirror superBound = wildcard.getSuperBound();
        yield "?"
            + (extendsBound != null ? " extends " + simpleTypeName(extendsBound) : "")
            + (superBound != null ? " super " + simpleTypeName(superBound) : "");
      }
      case UNION -> {
        StringJoiner sj = new StringJoiner(" | ");
        for (TypeMirror alternative : ((UnionType) type).getAlternatives()) {
          sj.add(simpleTypeName(alternative));
        }
        yield sj.toString();
      }
      case PACKAGE -> "PACKAGE:" + type;
      default -> {
        if (type.getKind().isPrimitive()) {
          yield TypeAnnotationUtils.unannotatedType(type).toString();
        } else {
          throw new BugInCF(
              "simpleTypeName: unhandled type kind: %s, type: %s", type.getKind(), type);
        }
      }
    };
  }

  /**
   * Returns the binary name of a type.
   *
   * @param type a type
   * @return its binary name
   */
  public static @BinaryName String binaryName(TypeMirror type) {
    if (type.getKind() != TypeKind.DECLARED) {
      throw new BugInCF("Only declared types have a binary name");
    }
    return ElementUtils.getBinaryName((TypeElement) ((DeclaredType) type).asElement());
  }

  /**
   * Returns the type element for {@code type} if {@code type} is a class, interface, annotation
   * type, or enum. Otherwise, returns null.
   *
   * @param type whose element is returned
   * @return the type element for {@code type} if {@code type} is a class, interface, annotation
   *     type, or enum; otherwise, returns {@code null}
   */
  public static @Nullable TypeElement getTypeElement(TypeMirror type) {
    Element element = ((Type) type).asElement();
    if (element == null) {
      return null;
    }
    if (ElementUtils.isTypeElement(element)) {
      return (TypeElement) element;
    }
    return null;
  }

  /**
   * Returns the depth of an array type.
   *
   * @param arrayType an array type
   * @return the depth of {@code arrayType}
   */
  public static int getArrayDepth(TypeMirror arrayType) {
    int counter = 0;
    TypeMirror componentType = arrayType;
    while (componentType.getKind() == TypeKind.ARRAY) {
      counter++;
      componentType = ((ArrayType) componentType).getComponentType();
    }
    return counter;
  }

  /**
   * Given an array type, returns the type with all array levels stripped off.
   *
   * @param arrayType an array type
   * @return the type with all array levels stripped off
   */
  public static TypeMirror getInnermostComponentType(ArrayType arrayType) {
    TypeMirror componentType = arrayType;
    while (componentType.getKind() == TypeKind.ARRAY) {
      componentType = ((ArrayType) componentType).getComponentType();
    }
    return componentType;
  }

  // Equality

  /**
   * Returns true iff the arguments are both the same declared types.
   *
   * <p>This is needed because class {@code Type.ClassType} does not override equals.
   *
   * @param t1 the first type to test
   * @param t2 the second type to test
   * @return true if the arguments are the same declared types
   */
  public static boolean areSameDeclaredTypes(Type.ClassType t1, Type.ClassType t2) {
    // Do a cheaper test first
    if (t1.tsym.name != t2.tsym.name) {
      return false;
    }
    return t1.toString().equals(t2.toString());
  }

  /**
   * Returns true iff the arguments are both the same primitive type.
   *
   * @param left a type
   * @param right a type
   * @return true if the arguments are the same primitive type
   */
  public static boolean areSamePrimitiveTypes(TypeMirror left, TypeMirror right) {
    if (!isPrimitive(left) || !isPrimitive(right)) {
      return false;
    }

    return (left.getKind() == right.getKind());
  }

  // Predicates

  /**
   * Checks if the type represents a java.lang.Object declared type.
   *
   * @param type the type
   * @return true iff type represents java.lang.Object
   */
  public static boolean isObject(TypeMirror type) {
    return isDeclaredOfName(type, "java.lang.Object");
  }

  /**
   * Checks if the type represents the java.lang.Class declared type.
   *
   * @param type the type
   * @return true iff type represents java.lang.Class
   */
  public static boolean isClass(TypeMirror type) {
    return isDeclaredOfName(type, "java.lang.Class");
  }

  /**
   * Checks if the type represents a java.lang.String declared type.
   *
   * @param type the type
   * @return true iff type represents java.lang.String
   */
  public static boolean isString(TypeMirror type) {
    return isDeclaredOfName(type, "java.lang.String");
  }

  /**
   * Returns true if the type is either {@code boolean} (primitive type) or {@code
   * java.lang.Boolean}.
   *
   * @param type the type to test
   * @return true iff type represents a boolean type
   */
  public static boolean isBooleanType(TypeMirror type) {
    return type.getKind() == TypeKind.BOOLEAN || isDeclaredOfName(type, "java.lang.Boolean");
  }

  /**
   * Returns true if the type is {@code char} or {@code Character}.
   *
   * @param type a type
   * @return true if the type is {@code char} or {@code Character}
   */
  public static boolean isCharOrCharacter(TypeMirror type) {
    return type.getKind() == TypeKind.CHAR || isDeclaredOfName(type, "java.lang.Character");
  }

  /**
   * Returns true if the type represents a declared type of the given qualified name.
   *
   * @param type the type
   * @param qualifiedName the name to check {@code type} against
   * @return true iff type represents a declared type of the qualified name
   */
  public static boolean isDeclaredOfName(TypeMirror type, CharSequence qualifiedName) {
    return type.getKind() == TypeKind.DECLARED
        && getQualifiedName((DeclaredType) type).contentEquals(qualifiedName);
  }

  /**
   * Returns true if the type represents a declared type whose fully-qualified name is any of the
   * given names.
   *
   * @param type the type
   * @param qualifiedNames fully-qualified type names to check for
   * @return true iff type represents a declared type whose fully-qualified name is one of the given
   *     names
   */
  public static boolean isDeclaredOfName(TypeMirror type, Collection<String> qualifiedNames) {
    return type.getKind() == TypeKind.DECLARED
        && qualifiedNames.contains(getQualifiedName((DeclaredType) type));
  }

  /** The fully-qualified names of the boxed types. */
  private static Set<String> fqBoxedTypes =
      new HashSet<>(
          Arrays.asList(
              "java.lang.Boolean",
              "java.lang.Byte",
              "java.lang.Character",
              "java.lang.Short",
              "java.lang.Integer",
              "java.lang.Long",
              "java.lang.Double",
              "java.lang.Float"));

  /**
   * Returns true if the {@code type} represents a boxed primitive type.
   *
   * @param type the type to check
   * @return true iff type represents a boxed primitive type
   */
  public static boolean isBoxedPrimitive(TypeMirror type) {
    return isDeclaredOfName(type, fqBoxedTypes);
  }

  /**
   * Returns the boxed primitive type that unboxing conversion (JLS 5.1.8) unboxes when applied to
   * the given type, or null if unboxing conversion does not apply to the given type. The result is
   * the given type itself if it is a boxed primitive, or the erasure of the given type if it is a
   * type variable or intersection type whose erasure is a boxed primitive. A wildcard is treated as
   * its extends bound.
   *
   * <p>Javac's unboxing API accepts wrapper classes, such as {@code Integer}, but rejects type
   * variables. For example, erasing {@code T} when {@code T extends Integer} produces {@code
   * Integer}, which the API can unbox to {@code int}. Erasure handles both ordinary and captured
   * type variables.
   *
   * <p>This agrees with javac's own rule ({@code com.sun.tools.javac.code.Types.unboxedType}),
   * which unboxes any type that has a boxed primitive as a supertype. Every boxed primitive is a
   * final class, and a class bound of a type variable or intersection type precedes its interface
   * bounds, so the erasure is the boxed primitive whenever any bound is.
   *
   * @param type a type
   * @param types the type utilities
   * @return the boxed primitive type that unboxing conversion unboxes, or null
   */
  public static @Nullable TypeMirror boxedPrimitiveForUnboxing(TypeMirror type, Types types) {
    if (type.getKind() == TypeKind.WILDCARD) {
      TypeMirror extendsBound = ((WildcardType) type).getExtendsBound();
      if (extendsBound == null) {
        return null;
      }
      type = extendsBound;
    }
    TypeKind kind = type.getKind();
    if (kind == TypeKind.TYPEVAR || kind == TypeKind.INTERSECTION) {
      type = types.erasure(type);
    }
    return isBoxedPrimitive(type) ? type : null;
  }

  /**
   * Returns true if unboxing conversion (JLS 5.1.8) applies to the given type. See {@link
   * #boxedPrimitiveForUnboxing} for the types to which unboxing conversion applies.
   *
   * @param type a type
   * @param types the type utilities
   * @return true if unboxing conversion applies to the given type
   */
  public static boolean isUnboxable(TypeMirror type, Types types) {
    return boxedPrimitiveForUnboxing(type, types) != null;
  }

  /**
   * If unboxing conversion (JLS 5.1.8) applies to the given type, returns the resulting primitive
   * type; otherwise returns the given type.
   *
   * @param type a type
   * @param types the type utilities
   * @return the unboxed version of the given type, or the given type itself
   */
  public static TypeMirror unboxedTypeOrSelf(TypeMirror type, Types types) {
    TypeMirror boxed = boxedPrimitiveForUnboxing(type, types);
    return boxed == null ? type : types.unboxedType(boxed);
  }

  /**
   * Returns true if the given type is a numeric primitive, or if unboxing conversion (JLS 5.1.8)
   * converts it to a numeric primitive.
   *
   * @param type a type
   * @param types the type utilities
   * @return true if the given type is a numeric primitive or can be unboxed to one
   */
  public static boolean isNumericAfterUnboxing(TypeMirror type, Types types) {
    return isNumericPrimitive(unboxedTypeOrSelf(type, types));
  }

  /**
   * Returns true if the given type is boolean, or if unboxing conversion (JLS 5.1.8) converts it to
   * boolean.
   *
   * @param type a type
   * @param types the type utilities
   * @return true if the given type is boolean or can be unboxed to boolean
   */
  public static boolean isBooleanAfterUnboxing(TypeMirror type, Types types) {
    return isBooleanType(unboxedTypeOrSelf(type, types));
  }

  /**
   * Returns true if this is an immutable type in the JDK.
   *
   * <p>This does not use immutability annotations and always returns false for user-defined
   * classes.
   */
  public static boolean isImmutableTypeInJdk(TypeMirror type) {
    return isPrimitive(type)
        || (type.getKind() == TypeKind.DECLARED
            && ImmutableTypes.isImmutable(getQualifiedName((DeclaredType) type)));
  }

  /**
   * Returns true if type represents a Throwable type (e.g. Exception, Error).
   *
   * @return true if type represents a Throwable type (e.g. Exception, Error)
   */
  public static boolean isThrowable(TypeMirror type) {
    while (type != null && type.getKind() == TypeKind.DECLARED) {
      DeclaredType dt = (DeclaredType) type;
      TypeElement elem = (TypeElement) dt.asElement();
      Name name = elem.getQualifiedName();
      if ("java.lang.Throwable".contentEquals(name)) {
        return true;
      }
      type = elem.getSuperclass();
    }
    return false;
  }

  /**
   * Returns true iff the argument is an anonymous type.
   *
   * @return true if the argument is an anonymous type
   */
  public static boolean isAnonymous(TypeMirror type) {
    return (type instanceof DeclaredType dt)
        && ((TypeElement) dt.asElement()).getNestingKind() == NestingKind.ANONYMOUS;
  }

  /**
   * Returns true iff the argument is a primitive type.
   *
   * @param type a type
   * @return true if the argument is a primitive type
   */
  public static boolean isPrimitive(TypeMirror type) {
    return switch (type.getKind()) {
      case BOOLEAN, BYTE, CHAR, DOUBLE, FLOAT, INT, LONG, SHORT -> true;
      default -> false;
    };
  }

  /**
   * Returns true iff the argument is a primitive type or a boxed primitive type.
   *
   * @param type a type
   * @return true if the argument is a primitive type or a boxed primitive type
   */
  public static boolean isPrimitiveOrBoxed(TypeMirror type) {
    return switch (type.getKind()) {
      case BOOLEAN, BYTE, CHAR, DOUBLE, FLOAT, INT, LONG, SHORT -> true;
      case DECLARED -> {
        String qualifiedName = getQualifiedName((DeclaredType) type);
        yield (qualifiedName.equals("java.lang.Boolean")
            || qualifiedName.equals("java.lang.Byte")
            || qualifiedName.equals("java.lang.Character")
            || qualifiedName.equals("java.lang.Short")
            || qualifiedName.equals("java.lang.Integer")
            || qualifiedName.equals("java.lang.Long")
            || qualifiedName.equals("java.lang.Double")
            || qualifiedName.equals("java.lang.Float"));
      }
      default -> false;
    };
  }

  /**
   * Returns true iff the argument is a primitive numeric type.
   *
   * @param type a type
   * @return true if the argument is a primitive numeric type
   * @deprecated use {@link #isNumericPrimitive}
   */
  @Deprecated(forRemoval = true, since = "4.5.0") // 2026-11-22
  public static boolean isNumeric(TypeMirror type) {
    return isNumericPrimitive(type);
  }

  /**
   * Returns true iff the argument is a primitive numeric type.
   *
   * @param type a type
   * @return true if the argument is a primitive numeric type
   */
  public static boolean isNumericPrimitive(TypeMirror type) {
    return TypeKindUtils.isNumericPrimitive(type.getKind());
  }

  /** The fully-qualified names of the numeric boxed types. */
  static final Set<@FullyQualifiedName String> numericBoxedTypes =
      new HashSet<>(
          Arrays.asList(
              "java.lang.Byte",
              "java.lang.Character",
              "java.lang.Short",
              "java.lang.Integer",
              "java.lang.Long",
              "java.lang.Double",
              "java.lang.Float"));

  /**
   * Returns true iff the argument is a boxed numeric type.
   *
   * @param type a type
   * @return true if the argument is a boxed numeric type
   */
  public static boolean isNumericBoxed(TypeMirror type) {
    return type.getKind() == TypeKind.DECLARED
        && numericBoxedTypes.contains(getQualifiedName((DeclaredType) type));
  }

  /**
   * Returns true iff the argument is an integral primitive type.
   *
   * @param type a type
   * @return true if the argument is an integral primitive type
   */
  public static boolean isIntegralPrimitive(TypeMirror type) {
    return TypeKindUtils.isIntegral(type.getKind());
  }

  /**
   * Returns true if the argument TypeMirror is a (possibly boxed) integral type.
   *
   * @param type the type to inspect
   * @return true if type is an integral type
   */
  public static boolean isIntegralPrimitiveOrBoxed(TypeMirror type) {
    TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    return kind != null && TypeKindUtils.isIntegral(kind);
  }

  /**
   * Returns true iff the argument is an integral primitive type.
   *
   * @param type a type
   * @return true if the argument is an integral primitive type
   */
  public static boolean isIntegralNumericPrimitive(TypeMirror type) {
    return TypeKindUtils.isIntegralNumeric(type.getKind());
  }

  /**
   * Returns true if the argument TypeMirror is a (possibly boxed) integral type, excluding char and
   * Character which do not print as numbers.
   *
   * @param type the type to inspect
   * @return true if type is an integral numeric type
   */
  public static boolean isIntegralNumericOrBoxed(TypeMirror type) {
    TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    return kind != null && TypeKindUtils.isIntegralNumeric(kind);
  }

  /**
   * Returns true if declaredType is a Class that is used to box primitive type primitiveType (e.g.,
   * declaredType=java.lang.Double and primitiveType=double).
   *
   * @param declaredType a type that might be a boxed type
   * @param primitiveType a type that might be a primitive type
   * @return true if {@code declaredType} is a box of {@code primitiveType}
   */
  public static boolean isBoxOf(TypeMirror declaredType, TypeMirror primitiveType) {
    if (declaredType.getKind() != TypeKind.DECLARED) {
      return false;
    }

    String qualifiedName = getQualifiedName((DeclaredType) declaredType);
    return switch (primitiveType.getKind()) {
      case BOOLEAN -> qualifiedName.equals("java.lang.Boolean");
      case BYTE -> qualifiedName.equals("java.lang.Byte");
      case CHAR -> qualifiedName.equals("java.lang.Character");
      case DOUBLE -> qualifiedName.equals("java.lang.Double");
      case FLOAT -> qualifiedName.equals("java.lang.Float");
      case INT -> qualifiedName.equals("java.lang.Integer");
      case LONG -> qualifiedName.equals("java.lang.Long");
      case SHORT -> qualifiedName.equals("java.lang.Short");
      default -> false;
    };
  }

  /**
   * Returns true iff the argument is a boxed floating point type.
   *
   * @param type type to test
   * @return true if the argument is a boxed floating point type
   */
  public static boolean isBoxedFloating(TypeMirror type) {
    if (type.getKind() != TypeKind.DECLARED) {
      return false;
    }

    String qualifiedName = getQualifiedName((DeclaredType) type);
    return qualifiedName.equals("java.lang.Double") || qualifiedName.equals("java.lang.Float");
  }

  /**
   * Returns true iff the argument is a primitive floating point type.
   *
   * @param type type mirror
   * @return true if the argument is a primitive floating point type
   */
  public static boolean isFloatingPrimitive(TypeMirror type) {
    return switch (type.getKind()) {
      case DOUBLE, FLOAT -> true;
      default -> false;
    };
  }

  /**
   * Returns true if the argument TypeMirror is a (possibly boxed) floating point type.
   *
   * @param type the type to inspect
   * @return true if type is a floating point type
   */
  public static boolean isFloatingPoint(TypeMirror type) {
    TypeKind kind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    return kind != null && TypeKindUtils.isFloatingPoint(kind);
  }

  /**
   * Returns true if a TypeMirror represents a class type.
   *
   * @param type a type that might be a class type
   * @return true if {@code type} is a class type
   */
  public static boolean isClassType(TypeMirror type) {
    return (type instanceof Type.ClassType);
  }

  /**
   * Returns true if {@code type} is a functional interface type (as defined in JLS 9.9). This
   * includes an intersection type that induces a notional functional interface, such as {@code
   * Runnable & java.io.Serializable}.
   *
   * @param type possible functional interface type
   * @param env the processing environment
   * @return true if {@code type} is a functional interface type (as defined in JLS 9.9)
   */
  public static boolean isFunctionalInterface(TypeMirror type, ProcessingEnvironment env) {
    Context ctx = ((JavacProcessingEnvironment) env).getContext();
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    Type javaType = (Type) type;
    if (javaType.isIntersection()) {
      javaType = notionalInterface((IntersectionClassType) javaType, javacTypes);
    }
    return javacTypes.isFunctionalInterface(javaType);
  }

  /**
   * Returns the notional interface induced by the intersection type {@code type} (<a
   * href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-4.html#jls-4.9">JLS 4.9</a>). Per
   * <a href="https://docs.oracle.com/javase/specs/jls/se25/html/jls-9.html#jls-9.9">JLS 9.9</a>,
   * the function type of an intersection type that induces a notional functional interface is the
   * function type of that notional interface. If {@code type} has a component that is a class, then
   * it induces a notional class rather than a notional interface, and {@code type} is returned
   * unchanged.
   *
   * <p>javac does not represent the notional interface directly: the symbol of an intersection type
   * is a synthetic compound class symbol that is never marked as an interface, so javac's function
   * descriptor lookup rejects it. This method builds the notional interface the same way that
   * {@code Attr.getTargetInfo} does when attributing a lambda expression or a method reference
   * whose target type is an intersection type: it creates a fresh intersection of the non-wildcard
   * parameterizations (JLS 9.9) of the components and marks its symbol as an interface. {@code
   * type} itself is not modified.
   *
   * @param type an intersection type
   * @param javacTypes the javac Types instance
   * @return the notional interface induced by {@code type}, or {@code type} if it does not induce a
   *     notional interface
   */
  private static Type notionalInterface(
      IntersectionClassType type, com.sun.tools.javac.code.Types javacTypes) {
    if (!type.allInterfaces) {
      // The intersection induces a notional class, which is not a functional interface.
      return type;
    }
    com.sun.tools.javac.util.List<Type> components =
        type.getExplicitComponents().map(javacTypes::removeWildcards);
    IntersectionClassType notionalInterface = javacTypes.makeIntersectionType(components);
    notionalInterface.tsym.flags_field |= Flags.INTERFACE;
    return notionalInterface;
  }

  /**
   * Returns true if the given type is a compound type.
   *
   * @param type a type
   * @return true if the given type is a compound type
   */
  public static boolean isCompoundType(TypeMirror type) {
    return switch (type.getKind()) {
      case ARRAY, EXECUTABLE, INTERSECTION, UNION, TYPEVAR, WILDCARD -> true;
      case DECLARED -> {
        DeclaredType declaredType = (DeclaredType) type;
        yield !declaredType.getTypeArguments().isEmpty();
      }
      default -> false;
    };
  }

  /**
   * Returns true if {@code type} has an enclosing type.
   *
   * @param type type to check
   * @return true if {@code type} has an enclosing type
   */
  public static boolean hasEnclosingType(TypeMirror type) {
    Type e = ((Type) type).getEnclosingType();
    return e.getKind() != TypeKind.NONE;
  }

  // Type variables and wildcards

  /**
   * If the argument is a bounded TypeVariable or WildcardType, returns its non-variable,
   * non-wildcard upper bound. Otherwise, returns the type itself.
   *
   * @param type a type
   * @return the non-variable, non-wildcard upper bound of a type, if it has one, or itself if it
   *     has no bounds
   */
  public static TypeMirror upperBound(TypeMirror type) {
    while (true) {
      if (type instanceof TypeVariable tvar) {
        if (tvar.getUpperBound() != null) {
          type = tvar.getUpperBound();
        } else {
          break;
        }
      } else if (type instanceof WildcardType wc) {
        if (wc.getExtendsBound() != null) {
          type = wc.getExtendsBound();
        } else {
          break;
        }
      } else {
        break;
      }
    }
    return type;
  }

  /**
   * Returns the type whose members are the members of an expression of the given type: its upper
   * bound (see {@link #upperBound}), or if that is a union type, the least upper bound of the
   * union's alternatives. A multi-catch parameter, such as {@code e} in {@code catch (A | B e)},
   * has a union type, whose members are those of the least upper bound of the alternatives (JLS
   * 14.20).
   *
   * <p>The result is not captured.
   *
   * @param type the type of an expression, such as the receiver of a method call
   * @return the type whose members are the members of an expression of type {@code type}
   */
  public static TypeMirror upperBoundForMemberLookup(TypeMirror type) {
    TypeMirror result = upperBound(type);
    if (result.getKind() == TypeKind.UNION) {
      result = ((Type.UnionClassType) result).getLub();
    }
    return result;
  }

  /**
   * Returns the type parameter for this wildcard from the underlying type's bound field. This field
   * is sometimes null; in that case, this method returns null.
   *
   * <p>The result may be a type parameter of a class other than the one that the wildcard is a type
   * argument of. javac overwrites the bound field whenever it substitutes the wildcard for a type
   * variable, so the result depends on which computations have already been performed on the
   * wildcard. When the declared type that has the wildcard as a type argument is known, use it to
   * determine the type parameter instead.
   *
   * @param wildcard wildcard type
   * @return the TypeParameterElement the wildcard is an argument to, {@code null} otherwise
   */
  public static @Nullable TypeParameterElement wildcardToTypeParam(WildcardType wildcard) {
    return wildcardToTypeParam((Type.WildcardType) wildcard);
  }

  /**
   * Returns the type parameter for this wildcard from the underlying type's bound field. This field
   * is sometimes null; in that case, this method returns null.
   *
   * <p>The result may be a type parameter of a class other than the one that the wildcard is a type
   * argument of. javac overwrites the bound field whenever it substitutes the wildcard for a type
   * variable, so the result depends on which computations have already been performed on the
   * wildcard. When the declared type that has the wildcard as a type argument is known, use it to
   * determine the type parameter instead.
   *
   * @param wildcard wildcard type
   * @return the TypeParameterElement the wildcard is an argument to, {@code null} otherwise
   */
  public static @Nullable TypeParameterElement wildcardToTypeParam(Type.WildcardType wildcard) {

    final Element typeParamElement;
    if (wildcard.bound != null) {
      typeParamElement = wildcard.bound.asElement();
    } else {
      typeParamElement = null;
    }

    return (TypeParameterElement) typeParamElement;
  }

  /**
   * Version of com.sun.tools.javac.code.Types.wildUpperBound(Type) that works with both jdk8
   * (called upperBound there) and jdk8u.
   */
  // TODO: contrast to upperBound.
  public static Type wildUpperBound(TypeMirror tm, ProcessingEnvironment env) {
    Type t = (Type) tm;
    if (t.hasTag(TypeTag.WILDCARD)) {
      Context context = ((JavacProcessingEnvironment) env).getContext();
      Type.WildcardType w = (Type.WildcardType) TypeAnnotationUtils.unannotatedType(t);
      if (w.isSuperBound()) { // returns true if w is unbound
        Symtab syms = Symtab.instance(context);
        // w.bound is null if the wildcard is from bytecode.
        return w.bound == null ? syms.objectType : w.bound.getUpperBound();
      } else {
        return wildUpperBound(w.type, env);
      }
    } else {
      return TypeAnnotationUtils.unannotatedType(t);
    }
  }

  /**
   * Returns the {@code DeclaredType} for {@code java.lang.Object}.
   *
   * @param env {@link ProcessingEnvironment}
   * @return the {@code DeclaredType} for {@code java.lang.Object}
   */
  public static DeclaredType getObjectTypeMirror(ProcessingEnvironment env) {
    Context context = ((JavacProcessingEnvironment) env).getContext();
    Symtab syms = Symtab.instance(context);
    return (DeclaredType) syms.objectType;
  }

  /**
   * Returns the lower bound of {@code typeVariable}. If it does not have a lower bound, returns the
   * null type.
   *
   * @param typeVariable a type variable
   * @param env the ProcessingEnvironment
   * @return the lower bound of {@code typeVariable} or the null type
   */
  public static TypeMirror getTypeVariableLowerBound(
      TypeVariable typeVariable, ProcessingEnvironment env) {
    TypeMirror lb = typeVariable.getLowerBound();
    if (lb != null) {
      return lb;
    }

    // Use bottom type to ensure there is a lower bound.
    Context context = ((JavacProcessingEnvironment) env).getContext();
    Symtab syms = Symtab.instance(context);
    return syms.botType;
  }

  /**
   * Version of com.sun.tools.javac.code.Types.wildLowerBound(Type) that works with both jdk8
   * (called upperBound there) and jdk8u.
   */
  public static Type wildLowerBound(TypeMirror tm, ProcessingEnvironment env) {
    Type t = (Type) tm;
    if (t.hasTag(TypeTag.WILDCARD)) {
      Context context = ((JavacProcessingEnvironment) env).getContext();
      Symtab syms = Symtab.instance(context);
      Type.WildcardType w = (Type.WildcardType) TypeAnnotationUtils.unannotatedType(t);
      return w.isExtendsBound() ? syms.botType : wildLowerBound(w.type, env);
    } else {
      return TypeAnnotationUtils.unannotatedType(t);
    }
  }

  /**
   * Given a bounded type (wildcard or typevar), returns the concrete type of its upper bound. If
   * the bounded type extends other bounded types, this method will iterate through their bounds
   * until a class, interface, or intersection is found.
   *
   * @return a type that is not a wildcard or typevar, or {@code null} if this type is an unbounded
   *     wildcard
   */
  public static @Nullable TypeMirror findConcreteUpperBound(TypeMirror boundedType) {
    TypeMirror effectiveUpper = boundedType;
    outerLoop:
    while (true) {
      switch (effectiveUpper.getKind()) {
        case WILDCARD -> {
          effectiveUpper = ((WildcardType) effectiveUpper).getExtendsBound();
          if (effectiveUpper == null) {
            return null;
          }
        }
        case TYPEVAR -> effectiveUpper = ((TypeVariable) effectiveUpper).getUpperBound();
        default -> {
          break outerLoop;
        }
      }
    }
    return effectiveUpper;
  }

  // For Wildcards, isSuperBound() and isExtendsBound() will return true if isUnbound() does.
  // But don't use isUnbound(), because as of Java 18, it returns true for "? extends Object".

  /**
   * Returns true if {@code type} is an unbounded wildcard.
   *
   * @param type the type to check
   * @return true if the given type is an unbounded wildcard
   */
  public static boolean hasNoExplicitBound(TypeMirror type) {
    return type.getKind() == TypeKind.WILDCARD
        && ((Type.WildcardType) type).kind == BoundKind.UNBOUND;
  }

  /**
   * Returns true if {@code type} is a wildcard with an explicit super bound.
   *
   * @param type the {@code type} to test
   * @return true if {@code type} is explicitly super bounded
   */
  public static boolean hasExplicitSuperBound(TypeMirror type) {
    return type.getKind() == TypeKind.WILDCARD
        && !hasNoExplicitBound(type)
        && ((Type.WildcardType) type).isSuperBound();
  }

  /**
   * Returns true if {@code type} is a wildcard with an explicit extends bound.
   *
   * @param type the type to test
   * @return true if {@code type} is a wildcard with an explicit extends bound
   */
  public static boolean hasExplicitExtendsBound(TypeMirror type) {
    return type.getKind() == TypeKind.WILDCARD
        && !hasNoExplicitBound(type)
        && ((Type.WildcardType) type).isExtendsBound();
  }

  /**
   * Returns true if this type is super bounded or unbounded.
   *
   * @param wildcardType the wildcard type to test
   * @return true if this type is super bounded or unbounded
   */
  public static boolean isUnboundedOrSuperBounded(WildcardType wildcardType) {
    return ((Type.WildcardType) wildcardType).isSuperBound();
  }

  /**
   * Returns true if this type is extends bounded or unbounded.
   *
   * @param wildcardType the wildcard type to test
   * @return true if this type is extends bounded or unbounded
   */
  public static boolean isUnboundedOrExtendsBounded(WildcardType wildcardType) {
    return ((Type.WildcardType) wildcardType).isExtendsBound();
  }

  /**
   * Returns true if the erased type of {@code subtype} is a subtype of the erased type of {@code
   * supertype}.
   *
   * @param subtype possible subtype
   * @param supertype possible supertype
   * @param types a Types object
   * @return true if the erased type of subtype is a subtype of the erased type of supertype
   */
  public static boolean isErasedSubtype(TypeMirror subtype, TypeMirror supertype, Types types) {
    return types.isSubtype(types.erasure(subtype), types.erasure(supertype));
  }

  /**
   * Returns true if an expression of type {@code a} and an expression of type {@code b} might
   * evaluate to the same object, judging by the types: that is, true if some erased bound of {@code
   * a} is a subtype or a supertype of some erased bound of {@code b}, and every class bound of
   * {@code a} is a subtype or a supertype of every class bound of {@code b} (see {@link
   * #isClassBound}). It returns true even for a final class that does not implement an interface
   * bound of the other type, because a generic array creation can make an expression whose type is
   * a type variable, or an array of a type variable, evaluate to an object of such a class. For a
   * union type, this method considers each alternative separately; for a union type that is nested
   * in another type, such as the component type of an array type, it uses the alternatives' least
   * upper bound.
   *
   * <p>This method compares the erasures of the types, because two parameterizations of a generic
   * type, such as {@code List<? extends Number>} and {@code List<? super Integer>}, can denote the
   * same object even if neither is a subtype of the other. For example, an object of type {@code
   * List<Integer>} has both of those types, so the method returns true for them. Their erasures are
   * both {@code List}.
   *
   * <p>See {@link #erasedBounds} for the definition of erased bounds.
   *
   * <p>The answer is not conservative when an interface type is involved. This method returns false
   * for two types if no erased bound of one is related by subtyping to an erased bound of the
   * other, but one object can have two such types if at least one of them is an interface type. For
   * example, this method returns false for {@code Number} and {@code Comparable}, but an object of
   * type {@code Integer} is both a {@code Number} and a {@code Comparable}. Likewise, it returns
   * false for {@code Runnable} and {@code Serializable}, but an object of a class that implements
   * both interfaces has both types. The same holds for arrays whose component types are such types:
   * it returns false for {@code Number[]} and {@code Comparable[]}, but one {@code Integer[]} is
   * both. See https://github.com/typetools/checker-framework/issues/8558.
   *
   * <p>This method compares the bounds of the type parameter that a wildcard is a type argument
   * for, because a value of the wildcard has those types too. For example, if {@code Box} is
   * declared as {@code class Box<T extends Number & Runnable>} and {@code TaskNumber} is declared
   * as {@code abstract class TaskNumber extends Number implements Runnable}, then the {@code ?} in
   * {@code Box<?>} or in {@code Box<? super TaskNumber>} can be the same object as a {@code
   * Runnable}. It determines that type parameter as {@link #wildcardToTypeParam(Type.WildcardType)}
   * does, so if javac has substituted the wildcard for a type parameter {@code U} of another class,
   * this method uses the bounds of {@code U} instead. When javac performs that substitution while
   * type-checking well-formed code, the result can be false for types that can denote the same
   * object, but only because of an interface type, as described above. The reason is that the type
   * parameter that the wildcard is a type argument for is then a subtype of every bound of {@code
   * U}. If a bound of {@code U} is a class, then the type parameter's class bound is a subclass of
   * that bound, so any class that is related to the type parameter's class bound is also related to
   * that bound of {@code U}. An unrestricted substitution, such as by {@link #substitute}, can
   * substitute a wildcard for a type parameter {@code U} whose bounds the wildcard's type parameter
   * does not satisfy, as when it substitutes the {@code ?} of {@code Box<?>}, where {@code Box}'s
   * type parameter is bounded by {@code Object}, for {@code U extends Number}. Then the result can
   * be false for types that can denote the same object even if no interface type is involved.
   *
   * @param a the type of an expression
   * @param b the type of another expression
   * @param types the type utilities
   * @return true if an expression of type {@code a} and an expression of type {@code b} might
   *     evaluate to the same object
   */
  public static boolean canAlias(TypeMirror a, TypeMirror b, Types types) {
    if (hasOneErasedBound(a) && hasOneErasedBound(b)) {
      // This is the common case. It is equivalent to the general case below, but faster.
      TypeMirror erasureA = types.erasure(a);
      TypeMirror erasureB = types.erasure(b);
      return types.isSubtype(erasureA, erasureB) || types.isSubtype(erasureB, erasureA);
    }

    // Use `erasedBounds()` rather than `erasure()`, because the `erasure()` of a type is the
    // erasure of only its first bound (for a type variable, wildcard, or intersection type, or an
    // array of such a type), or of the alternatives' least upper bound (for a union type).
    //
    // For a type variable, wildcard, or intersection type, using `erasure()` would make this
    // method unsound: it would return false for some types that can denote the same object. For
    // example, a `T[]` where `T extends Number & Comparable<T>` can be the same array as a
    // `Comparable<T>[]`, though `Number[]` and `Comparable[]` are unrelated.
    //
    // For a union type, using `erasure()` would make this method imprecise: it would return true
    // for some types that cannot denote the same object. For example, if `E1`, `E2`, and `E3` are
    // unrelated subclasses of `Base`, then the exception parameter `e` of `catch (E1 | E2 e)`
    // cannot be the same object as an expression of type `E3`, though the erasure of the type of
    // `e` is `Base`. When the alternatives' least upper bound is an intersection type, using
    // `erasure()` would also make this method unsound, as for an intersection type. For example,
    // the erasure of `Integer | Long` is `Number`, which is unrelated to `Comparable`, but a value
    // of type `Integer | Long` is a `Comparable`.
    //
    // A value of a union type has the erased bounds of at least one alternative, whereas a value of
    // any other type has every erased bound of the type.  So consider each alternative separately.
    if (a.getKind() == TypeKind.UNION) {
      for (TypeMirror alternative : ((UnionType) a).getAlternatives()) {
        if (canAlias(alternative, b, types)) {
          return true;
        }
      }
      return false;
    }
    if (b.getKind() == TypeKind.UNION) {
      return canAlias(b, a, types);
    }
    List<TypeMirror> boundsA = erasedBounds(a, types);
    List<TypeMirror> boundsB = erasedBounds(b, types);
    if (!classBoundsAreRelated(boundsA, boundsB, types)) {
      return false;
    }
    // Do not reject two types merely because a final class bound of one does not satisfy an
    // interface bound of the other.  A generic array creation, such as for a varargs parameter of
    // type `U...`, creates an array whose run-time class is the erasure of the array type, and the
    // run-time class of that erasure need not implement the interface bounds of `U`.  For example,
    // if `T extends Number & Runnable` and `U extends Integer & Runnable`, then a `U[]` is a `T[]`
    // whose run-time class is `Integer[]`, though `Integer` is not a `Runnable`.  Storing an
    // `Integer` into that array through an expression of type `Integer[]` makes an element of the
    // `T[]` an `Integer`, so even an expression of type `T` can evaluate to an `Integer`.
    for (TypeMirror boundA : boundsA) {
      for (TypeMirror boundB : boundsB) {
        if (types.isSubtype(boundA, boundB) || types.isSubtype(boundB, boundA)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Returns true if every class bound of {@code a} is a subtype or a supertype of every class bound
   * of {@code b}, where the class bounds of a type are its erased bounds (see {@link
   * #erasedBounds}) that are class types or arrays of class types (see {@link #isClassBound}). If
   * {@code a} or {@code b} is a union type, returns true if that holds for at least one of its
   * alternatives. For example, if {@code E1}, {@code E2}, and {@code E3} are unrelated subclasses
   * of {@code Base}, this method returns false for {@code E1 | E2} and {@code E3}.
   *
   * <p>If this method returns false, then an expression of type {@code a} and an expression of type
   * {@code b} never evaluate to the same object. That is, unlike {@link #canAlias}, this method is
   * conservative even when an interface type is involved. It is less precise than {@link
   * #canAlias}: for example, it returns true for {@code Integer} and {@code Runnable}, and for
   * {@code Integer[]} and {@code Runnable[]}, because it does not consider interface bounds. It
   * returns false for {@code T[]} and {@code Thread[]}, if {@code T extends Number & Runnable},
   * because no class is a subclass of both {@code Number} and {@code Thread}.
   *
   * @param a the type of an expression
   * @param b the type of another expression
   * @param types the type utilities
   * @return true if every class bound of {@code a} (or of one of its alternatives, if it is a union
   *     type) is related by subtyping to every class bound of {@code b} (or of one of its
   *     alternatives, if it is a union type)
   */
  public static boolean classBoundsAreRelated(TypeMirror a, TypeMirror b, Types types) {
    // As in `canAlias()`, consider each alternative of a union type separately, because the erased
    // bounds of a union type are those of the alternatives' least upper bound, which is imprecise.
    if (a.getKind() == TypeKind.UNION) {
      for (TypeMirror alternative : ((UnionType) a).getAlternatives()) {
        if (classBoundsAreRelated(alternative, b, types)) {
          return true;
        }
      }
      return false;
    }
    if (b.getKind() == TypeKind.UNION) {
      return classBoundsAreRelated(b, a, types);
    }
    return classBoundsAreRelated(erasedBounds(a, types), erasedBounds(b, types), types);
  }

  /**
   * Returns true if every class bound in {@code boundsA} is a subtype or a supertype of every class
   * bound in {@code boundsB} (see {@link #isClassBound}).
   *
   * @param boundsA the erased bounds of a type
   * @param boundsB the erased bounds of another type
   * @param types the type utilities
   * @return true if every class bound in {@code boundsA} is related by subtyping to every class
   *     bound in {@code boundsB}
   */
  private static boolean classBoundsAreRelated(
      List<TypeMirror> boundsA, List<TypeMirror> boundsB, Types types) {
    // An object that has both types has every erased bound of each.  The run-time class of the
    // object is a subtype of each class bound (see `isClassBound()`), and the supertypes of a class
    // that are classes are related by subtyping.  So if two class bounds are unrelated, no object
    // has both types, even if an interface bound of one is related to a bound of the other.  For
    // example, if `T extends Number & Runnable`, no object is both a `T[]` and a `Thread[]`, even
    // though `Thread[]` is a subtype of `Runnable[]`.
    for (TypeMirror boundA : boundsA) {
      if (isClassBound(boundA)) {
        for (TypeMirror boundB : boundsB) {
          if (isClassBound(boundB)
              && !types.isSubtype(boundA, boundB)
              && !types.isSubtype(boundB, boundA)) {
            return false;
          }
        }
      }
    }
    return true;
  }

  /**
   * Returns true if the given erased bound (see {@link #erasedBounds}) is a class bound: a class
   * type (not an interface type), or an array type whose component type is a primitive type or a
   * class bound. If an object has two class bounds as types, one of them is a subtype of the other.
   *
   * @param erasedBound an erased bound of a type
   * @return true if {@code erasedBound} is a class type, or an array of primitives or of a class
   *     bound
   */
  private static boolean isClassBound(TypeMirror erasedBound) {
    switch (erasedBound.getKind()) {
      case DECLARED -> {
        return !((DeclaredType) erasedBound).asElement().getKind().isInterface();
      }
      case ARRAY -> {
        TypeMirror componentType = ((ArrayType) erasedBound).getComponentType();
        return componentType.getKind().isPrimitive() || isClassBound(componentType);
      }
      default -> {
        return false;
      }
    }
  }

  /**
   * Returns the erased bounds of the given type. The erased bounds of a type variable are those of
   * its upper bound; of a wildcard, those of its extends bound and those of the type parameter that
   * it is a type argument for (or {@code Object}, if neither is known); of an intersection type,
   * those of each of its bounds; of a union type, those of the least upper bound of its
   * alternatives; of an array type, an array of each erased bound of its component type; and of any
   * other type, its erasure. For example, the erased bounds of {@code Number & Comparable<T>} are
   * {@code Number} and {@code Comparable}, and those of {@code (IOException | SQLException)[]} are
   * {@code Exception[]}.
   *
   * <p>{@link #canAlias} uses the erased bounds to judge whether two expressions might evaluate to
   * the same object.
   *
   * <p>Every value of the type has each of the returned types.
   *
   * @param type a type
   * @param types the type utilities
   * @return the erased bounds of {@code type}
   */
  private static List<TypeMirror> erasedBounds(TypeMirror type, Types types) {
    switch (type.getKind()) {
      case TYPEVAR -> {
        TypeMirror upperBound = ((TypeVariable) type).getUpperBound();
        if (upperBound == null) {
          return List.of(types.erasure(type));
        }
        return erasedBounds(upperBound, types);
      }
      case WILDCARD -> {
        List<TypeMirror> result = new ArrayList<>();
        TypeMirror extendsBound = ((WildcardType) type).getExtendsBound();
        if (extendsBound != null) {
          result.addAll(erasedBounds(extendsBound, types));
        }
        // The type parameter is null if the wildcard is from bytecode. It may be a type parameter
        // of a class other than the one that the wildcard is a type argument of; see
        // `wildcardToTypeParam()`. A wildcard has no reference to the declared type that it is a
        // type argument of, so this method cannot do better. The expression types that clients
        // pass to `canAlias()` are not wildcards (javac captures them), so this rarely matters.
        // When it does, `canAlias()` can miss an alias; see its Javadoc for when that happens.
        TypeVariable typeParameter = ((Type.WildcardType) type).bound;
        if (typeParameter != null) {
          result.addAll(erasedBounds(typeParameter, types));
        }
        if (result.isEmpty()) {
          result.add(types.erasure(type));
        }
        return result;
      }
      case INTERSECTION -> {
        List<TypeMirror> result = new ArrayList<>();
        for (TypeMirror bound : ((IntersectionType) type).getBounds()) {
          result.addAll(erasedBounds(bound, types));
        }
        return result;
      }
      case UNION -> {
        // A value of a union type has the erased bounds of at least one alternative, but not
        // necessarily of every alternative, so the alternatives' erased bounds are not erased
        // bounds of the union type.  (`canAlias()` considers each alternative of a top-level union
        // type separately, but a union type can also be nested, as in an array whose component
        // type javac inferred from a multi-catch exception parameter.)  Use the erased bounds of
        // the alternatives' least upper bound, which every value of the union type has.
        if (type instanceof Type.UnionClassType unionType) {
          return erasedBounds(unionType.getLub(), types);
        }
        return List.of(types.erasure(type));
      }
      case ARRAY -> {
        List<TypeMirror> componentBounds =
            erasedBounds(((ArrayType) type).getComponentType(), types);
        List<TypeMirror> result = new ArrayList<>(componentBounds.size());
        for (TypeMirror componentBound : componentBounds) {
          result.add(types.getArrayType(componentBound));
        }
        return result;
      }
      default -> {
        return List.of(types.erasure(type));
      }
    }
  }

  /**
   * Returns true if {@link #erasedBounds} returns a singleton list containing only the erasure of
   * the given type. A false result means that it might return something else.
   *
   * @param type a type
   * @return true if {@link #erasedBounds} returns only the erasure of {@code type}
   */
  private static boolean hasOneErasedBound(TypeMirror type) {
    while (true) {
      switch (type.getKind()) {
        case TYPEVAR -> {
          TypeMirror upperBound = ((TypeVariable) type).getUpperBound();
          if (upperBound == null) {
            return true;
          }
          type = upperBound;
        }
        case ARRAY -> type = ((ArrayType) type).getComponentType();
        case WILDCARD, INTERSECTION, UNION -> {
          return false;
        }
        default -> {
          return true;
        }
      }
    }
  }

  /**
   * Returns true if unchecked conversion is necessary for {@code source} to be compatible with
   * {@code target} in a loose invocation context (JLS 5.3). Ignores annotations.
   *
   * @param source the source type
   * @param target the target type
   * @param processingEnv the processing environment
   * @return true if unchecked conversion is necessary for {@code source} to be compatible with
   *     {@code target}
   */
  public static boolean needsUncheckedConversion(
      TypeMirror source, TypeMirror target, ProcessingEnvironment processingEnv) {
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(processingEnv));
    // isConvertible records, in the javac Warner, any lint warnings that the conversion would need.
    Warner lintRecorder = new Warner();
    javacTypes.isConvertible((Type) source, (Type) target, lintRecorder);
    return lintRecorder.hasNonSilentLint(LintCategory.UNCHECKED);
  }

  /**
   * Returns true if the javac that runs the Checker Framework accepts a cast from {@code exprType}
   * to {@code castType} and records non-silent {@code UNCHECKED} lint for it. This is javac's lint
   * result, which usually coincides with the JLS's classification of the cast as unchecked (JLS
   * 5.1.6.2), but not always. For example, for {@code T extends List<String> & Runnable}, JDK 17's
   * javac records unchecked lint for a cast from {@code T} to {@code List<String>}, even though
   * {@code List<String>} is a bound of {@code T}. Ignores annotations. Returns false if the cast is
   * not legal.
   *
   * <p>This method asks javac about {@code castType} with each type argument {@code ? extends
   * Object} replaced by {@code ?}, which is equivalent to it (JLS 4.5.1). Otherwise, the result
   * would depend on the JDK: JDK 17's javac records unchecked lint for a cast from {@code Runnable}
   * to {@code List<? extends Object>}, but not for a cast to {@code List<?>}, and JDK 21's javac
   * records it for neither. The replacement covers the type arguments of {@code castType}, of its
   * enclosing types, and of its innermost array component type, but not those nested within type
   * arguments: in {@code List<List<? extends Object>>}, the inner wildcard is not replaced.
   *
   * @param exprType the type of an expression that is cast
   * @param castType the type that the expression is cast to
   * @param processingEnv the processing environment
   * @return true if javac accepts a cast from {@code exprType} to {@code castType} and records
   *     non-silent unchecked lint for it
   */
  public static boolean isUncheckedCast(
      TypeMirror exprType, TypeMirror castType, ProcessingEnvironment processingEnv) {
    Context context = InternalUtils.getJavacContext(processingEnv);
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(context);
    Type castTypeWithUnboundedWildcards =
        replaceExtendsObjectWildcards((Type) castType, Symtab.instance(context));
    // isCastable records, in the javac Warner, any lint warnings that the cast would need.
    Warner lintRecorder = new Warner();
    return javacTypes.isCastable((Type) exprType, castTypeWithUnboundedWildcards, lintRecorder)
        && lintRecorder.hasNonSilentLint(LintCategory.UNCHECKED);
  }

  /**
   * Returns {@code type}, with each type argument {@code ? extends Object} replaced by the
   * unbounded wildcard {@code ?}, which is equivalent to it (JLS 4.5.1). This method replaces the
   * type arguments of {@code type}, of its enclosing types, and of its innermost array component
   * type, but not those that are nested within type arguments. It returns {@code type} itself if it
   * replaces nothing.
   *
   * @param type a type
   * @param syms the javac symbol table
   * @return {@code type}, with each type argument {@code ? extends Object} replaced by {@code ?}
   */
  @SuppressWarnings({
    "interning:not.interned", // tests whether a call replaced anything
    "TypeEquals"
  })
  private static Type replaceExtendsObjectWildcards(Type type, Symtab syms) {
    if (type.hasTag(TypeTag.ARRAY)) {
      Type.ArrayType arrayType = (Type.ArrayType) type;
      Type component = replaceExtendsObjectWildcards(arrayType.elemtype, syms);
      return component == arrayType.elemtype ? type : new Type.ArrayType(component, type.tsym);
    }
    if (!type.hasTag(TypeTag.CLASS)) {
      return type;
    }
    ClassType classType = (ClassType) type;
    Type enclosingType = replaceExtendsObjectWildcards(classType.getEnclosingType(), syms);
    boolean changed = enclosingType != classType.getEnclosingType();
    ListBuffer<Type> typeArgs = new ListBuffer<>();
    for (Type typeArg : classType.getTypeArguments()) {
      if (typeArg.hasTag(TypeTag.WILDCARD)) {
        Type.WildcardType wildcard = (Type.WildcardType) typeArg;
        if (wildcard.kind == BoundKind.EXTENDS && wildcard.type.tsym == syms.objectType.tsym) {
          typeArgs.append(
              new Type.WildcardType(
                  syms.objectType, BoundKind.UNBOUND, wildcard.tsym, wildcard.bound));
          changed = true;
          continue;
        }
      }
      typeArgs.append(typeArg);
    }
    return changed ? new ClassType(enclosingType, typeArgs.toList(), classType.tsym) : type;
  }

  /**
   * Returns true if the erased type of {@code type1} is the same type as the erased type of {@code
   * type2}.
   *
   * @param type1 a type
   * @param type2 a type
   * @param types a Types object
   * @return true if the erased type of {@code type1} is the same type as the erased type of {@code
   *     type2}
   */
  public static boolean isErasedSameType(TypeMirror type1, TypeMirror type2, Types types) {
    return types.isSameType(types.erasure(type1), types.erasure(type2));
  }

  /**
   * Returns true if {@code type} is a type variable created during capture conversion.
   *
   * @param type a type mirror
   * @return true if {@code type} is a type variable created during capture conversion
   */
  public static boolean isCapturedTypeVariable(TypeMirror type) {
    if (type.getKind() != TypeKind.TYPEVAR) {
      return false;
    }
    return ((Type.TypeVar) TypeAnnotationUtils.unannotatedType(type)).isCaptured();
  }

  /**
   * Returns true if {@code type} is a type variable that the compiler created rather than one that
   * is declared in source code: either a captured type variable, or a fresh type variable that
   * javac's type inference creates for an inference variable whose bounds mention itself.
   *
   * @param type a type mirror
   * @return true if {@code type} is a captured or synthetic type variable
   */
  public static boolean isCapturedOrSyntheticTypeVariable(TypeMirror type) {
    if (isCapturedTypeVariable(type)) {
      return true;
    }
    return type.getKind() == TypeKind.TYPEVAR
        && (((Type.TypeVar) TypeAnnotationUtils.unannotatedType(type)).tsym.flags()
                & Flags.SYNTHETIC)
            != 0;
  }

  /**
   * If {@code typeVar} is a captured type variable, then returns its underlying wildcard; otherwise
   * returns {@code null}.
   *
   * @param typeVar a type variable that might be a captured type variable
   * @return if {@code typeVar} is a captured type variable, its underlying wildcard; otherwise
   *     {@code null}
   */
  public static @Nullable WildcardType getCapturedWildcard(TypeVariable typeVar) {
    if (isCapturedTypeVariable(typeVar)) {
      return ((CapturedType) TypeAnnotationUtils.unannotatedType(typeVar)).wildcard;
    }
    return null;
  }

  // Least upper bound and greatest lower bound

  /**
   * Returns the least upper bound of two {@link TypeMirror}s, ignoring any annotations on the
   * types.
   *
   * <p>Wrapper around Types.lub to add special handling for null types, primitives, and wildcards.
   *
   * @param tm1 a {@link TypeMirror}
   * @param tm2 a {@link TypeMirror}
   * @param processingEnv the {@link ProcessingEnvironment} to use
   * @return the least upper bound of {@code tm1} and {@code tm2}
   */
  public static TypeMirror leastUpperBound(
      TypeMirror tm1, TypeMirror tm2, ProcessingEnvironment processingEnv) {
    Type t1 = TypeAnnotationUtils.unannotatedType(tm1);
    Type t2 = TypeAnnotationUtils.unannotatedType(tm2);
    // Handle the 'null' type manually (not done by types.lub).
    if (t1.getKind() == TypeKind.NULL) {
      return t2;
    }
    if (t2.getKind() == TypeKind.NULL) {
      return t1;
    }
    if (t1.getKind() == TypeKind.WILDCARD) {
      WildcardType wc1 = (WildcardType) t1;
      t1 = (Type) wc1.getExtendsBound();
      if (t1 == null) {
        // Implicit upper bound of java.lang.Object
        Elements elements = processingEnv.getElementUtils();
        return elements.getTypeElement("java.lang.Object").asType();
      }
    }
    if (t2.getKind() == TypeKind.WILDCARD) {
      WildcardType wc2 = (WildcardType) t2;
      t2 = (Type) wc2.getExtendsBound();
      if (t2 == null) {
        // Implicit upper bound of java.lang.Object
        Elements elements = processingEnv.getElementUtils();
        return elements.getTypeElement("java.lang.Object").asType();
      }
    }
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) processingEnv;
    com.sun.tools.javac.code.Types types =
        com.sun.tools.javac.code.Types.instance(javacEnv.getContext());
    if (types.isSameType(t1, t2)) {
      // Special case if the two types are equal.
      return t1;
    }
    // Special case for primitives.
    if (isPrimitive(t1) || isPrimitive(t2)) {
      // NOTE: we need to know which type is primitive because e.g. int and Integer
      // are assignable to each other.
      if (isPrimitive(t1) && types.isAssignable(t1, t2)) {
        return t2;
      } else if (isPrimitive(t2) && types.isAssignable(t2, t1)) {
        return t1;
      } else {
        Elements elements = processingEnv.getElementUtils();
        return elements.getTypeElement("java.lang.Object").asType();
      }
    }
    try {
      return types.lub(t1, t2);
    } catch (Exception e) {
      // typetools issue #3025: In at least Java 8/9, types.lub throws an NPE
      // on capture/wildcard combinations, see test case
      // checker/tests/nullness/generics/Issue3025.java.
      // Using j.l.Object is too coarse in case the type actually matters.
      // This problem doesn't exist anymore in Java 11+, so let's
      // see whether this is a problem for anyone in practice.
      Elements elements = processingEnv.getElementUtils();
      return elements.getTypeElement("java.lang.Object").asType();
    }
  }

  /**
   * Returns the greatest lower bound of two {@link TypeMirror}s, ignoring any annotations on the
   * types.
   *
   * <p>Wrapper around Types.glb to add special handling for null types, primitives, and wildcards.
   *
   * @param tm1 a {@link TypeMirror}
   * @param tm2 a {@link TypeMirror}
   * @param processingEnv the {@link ProcessingEnvironment} to use
   * @return the greatest lower bound of {@code tm1} and {@code tm2}
   */
  public static TypeMirror greatestLowerBound(
      TypeMirror tm1, TypeMirror tm2, ProcessingEnvironment processingEnv) {
    Type t1 = TypeAnnotationUtils.unannotatedType(tm1);
    Type t2 = TypeAnnotationUtils.unannotatedType(tm2);
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) processingEnv;
    com.sun.tools.javac.code.Types types =
        com.sun.tools.javac.code.Types.instance(javacEnv.getContext());
    if (types.isSameType(t1, t2)) {
      // Special case if the two types are equal.
      return t1;
    }
    // Handle the 'null' type manually.
    if (t1.getKind() == TypeKind.NULL) {
      return t1;
    }
    if (t2.getKind() == TypeKind.NULL) {
      return t2;
    }
    // Special case for primitives.
    if (isPrimitive(t1) || isPrimitive(t2)) {
      if (types.isAssignable(t1, t2)) {
        return t1;
      } else if (types.isAssignable(t2, t1)) {
        return t2;
      } else {
        // Javac types.glb returns TypeKind.Error when the GLB does
        // not exist, but we can't create one.  Use TypeKind.NONE
        // instead.
        return processingEnv.getTypeUtils().getNoType(TypeKind.NONE);
      }
    }
    if (t1.getKind() == TypeKind.WILDCARD) {
      return t2;
    }
    if (t2.getKind() == TypeKind.WILDCARD) {
      return t1;
    }

    // If neither type is a primitive type, null type, or wildcard
    // and if the types are not the same, use javac types.glb
    return types.glb(t1, t2);
  }

  /**
   * Returns the most specific type from the list, or null if none exists.
   *
   * @param typeMirrors a list of types
   * @param processingEnv the {@link ProcessingEnvironment} to use
   * @return the most specific of the types, or null if none exists
   */
  public static @Nullable TypeMirror mostSpecific(
      List<TypeMirror> typeMirrors, ProcessingEnvironment processingEnv) {
    if (typeMirrors.size() == 1) {
      return typeMirrors.get(0);
    } else {
      JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) processingEnv;
      com.sun.tools.javac.code.Types types =
          com.sun.tools.javac.code.Types.instance(javacEnv.getContext());
      com.sun.tools.javac.util.List<Type> typeList = typeMirrorListToTypeList(typeMirrors);
      Type glb = types.glb(typeList);
      for (Type candidate : typeList) {
        if (types.isSameType(glb, candidate)) {
          return candidate;
        }
      }
      return null;
    }
  }

  /**
   * Given a list of TypeMirror, returns a list of Type.
   *
   * @param typeMirrors a list of TypeMirrors
   * @return the argument, converted to a javac list
   */
  private static com.sun.tools.javac.util.List<Type> typeMirrorListToTypeList(
      List<TypeMirror> typeMirrors) {
    @SuppressWarnings("nullness:type.arguments.not.inferred") // Poly + inference bug.
    List<Type> typeList = CollectionsP.mapList(Type.class::cast, typeMirrors);
    return com.sun.tools.javac.util.List.from(typeList);
  }

  // Substitutions

  /**
   * Returns the return type of the given method as a member of the given receiver type. For
   * example, if {@code methodElement} is {@code Iterable.iterator()}, whose declared return type is
   * {@code Iterator<T>}, and {@code receiverType} is {@code List<String>}, then the result is
   * {@code Iterator<String>}.
   *
   * <p>This substitutes the receiver's type arguments for the type parameters of the method's
   * class, but it does not infer the method's own type arguments. Therefore, for a generic method
   * the result might differ from the type of a call's result: for {@code <T> T value()}, the result
   * is {@code T}, even though the call in {@code String s = receiver.value()} has type {@code
   * String}.
   *
   * @param methodElement the method, which is a member of {@code receiverType}
   * @param receiverType the type of a receiver expression
   * @param env the processing environment
   * @return the return type of {@code methodElement} as a member of {@code receiverType}, which
   *     might contain captured type variables
   */
  public static TypeMirror substituteMethodReturnType(
      Element methodElement, TypeMirror receiverType, ProcessingEnvironment env) {

    com.sun.tools.javac.code.Types types =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));

    // The receiver expression's type is captured, but its upper bound might not be, as for a type
    // variable whose bound is `List<?>`.  As a member of an uncaptured type, a method's return
    // type might be a wildcard, which is not a type.
    Type site = (Type) upperBoundForMemberLookup(receiverType);
    site = types.capture(site);
    return types.memberType(site, (Symbol) methodElement).getReturnType();
  }

  /**
   * Returns the type of the given field as a member of the given receiver type. For example, if
   * {@code class Box<T>} declares the field {@code T value}, and {@code receiverType} is {@code
   * Box<String>}, then the result is {@code String}.
   *
   * @param fieldElement the field, which is a member of {@code receiverType}
   * @param receiverType the type of a receiver expression
   * @param env the processing environment
   * @return the type of {@code fieldElement} as a member of {@code receiverType}, which might
   *     contain captured type variables
   */
  public static TypeMirror substituteFieldType(
      VariableElement fieldElement, TypeMirror receiverType, ProcessingEnvironment env) {
    com.sun.tools.javac.code.Types types =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));
    // Capture the upper bound, as `substituteMethodReturnType` does.
    Type site = types.capture((Type) upperBoundForMemberLookup(receiverType));
    return types.memberType(site, (Symbol) fieldElement);
  }

  /**
   * Returns {@code type} as {@code superType} if {@code superType} is a super type of {@code type};
   * otherwise, null.
   *
   * @return {@code type} as {@code superType} if {@code superType} is a super type of {@code type};
   *     otherwise, null
   */
  public static @Nullable TypeMirror asSuper(
      TypeMirror type, TypeMirror superType, ProcessingEnvironment env) {
    Context ctx = ((JavacProcessingEnvironment) env).getContext();
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    return javacTypes.asSuper((Type) type, ((Type) superType).tsym);
  }

  /**
   * Returns the superclass of the given class. Returns null if there is not one.
   *
   * @param type a type
   * @param types type utilities
   * @return the superclass of the given class, or null
   */
  public static @Nullable TypeMirror getSuperclass(TypeMirror type, Types types) {
    List<? extends TypeMirror> superTypes = types.directSupertypes(type);
    for (TypeMirror t : superTypes) {
      // ignore interface types
      if (!(t instanceof ClassType tt)) {
        continue;
      }
      if (!tt.isInterface()) {
        return t;
      }
    }
    return null;
  }

  /**
   * Returns the superclass of the given type. If there is no superclass, the first interface
   * returned by {@link Types#directSupertypes(TypeMirror)} is returned. If the type has neither a
   * superclass nor a superinterface, then null is returned.
   *
   * @param type a type
   * @param types type utilities
   * @return the superclass or super interface of the given type, or null
   */
  public static @Nullable DeclaredType getSuperClassOrInterface(TypeMirror type, Types types) {
    List<? extends TypeMirror> superTypes = types.directSupertypes(type);
    for (TypeMirror t : superTypes) {
      if (t.getKind() == TypeKind.DECLARED) {
        return (DeclaredType) t;
      }
    }
    return null;
  }

  /**
   * Returns the type of primitive conversion from {@code from} to {@code to}.
   *
   * @param from a primitive type
   * @param to a primitive type
   * @return the type of primitive conversion from {@code from} to {@code to}
   */
  public static TypeKindUtils.PrimitiveConversionKind getPrimitiveConversionKind(
      PrimitiveType from, PrimitiveType to) {
    return TypeKindUtils.getPrimitiveConversionKind(from.getKind(), to.getKind());
  }

  /**
   * Returns a new type mirror with the same type as {@code type} where all the type variables in
   * {@code typeVariables} have been substituted with the type arguments in {@code typeArgs}.
   *
   * <p>This is a wrapper around {@link com.sun.tools.javac.code.Types#subst(Type,
   * com.sun.tools.javac.util.List, com.sun.tools.javac.util.List)}.
   *
   * @param type type to do substitution in
   * @param typeVariables type variables that should be replaced with the type mirror at the same
   *     index of {@code typeArgs}
   * @param typeArgs type mirrors that should replace the type variable at the same index of {@code
   *     typeVariables}
   * @param env processing environment
   * @return a new type mirror with the same type as {@code type} where all the type variables in
   *     {@code typeVariables} have been substituted with the type arguments in {@code typeArgs}
   */
  public static TypeMirror substitute(
      TypeMirror type,
      List<? extends TypeMirror> typeVariables,
      List<? extends TypeMirror> typeArgs,
      ProcessingEnvironment env) {
    @SuppressWarnings("nullness:type.arguments.not.inferred") // Poly + inference bug.
    List<Type> newP = CollectionsP.mapList(Type.class::cast, typeVariables);
    @SuppressWarnings("nullness:type.arguments.not.inferred") // Poly + inference bug.
    List<Type> newT = CollectionsP.mapList(Type.class::cast, typeArgs);

    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) env;
    com.sun.tools.javac.code.Types types =
        com.sun.tools.javac.code.Types.instance(javacEnv.getContext());
    return types.subst(
        (Type) type,
        com.sun.tools.javac.util.List.from(newP),
        com.sun.tools.javac.util.List.from(newT));
  }

  /**
   * If {@code typeMirror} is a wildcard, returns a fresh type variable that will be used as a
   * captured type variable for it. If {@code typeMirror} is not a wildcard, returns {@code
   * typeMirror}.
   *
   * @param typeMirror a type
   * @param env processing environment
   * @return a fresh type variable if {@code typeMirror} is a wildcard, otherwise {@code typeMirror}
   */
  public static TypeMirror freshTypeVariable(TypeMirror typeMirror, ProcessingEnvironment env) {
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) env;
    com.sun.tools.javac.code.Types types =
        com.sun.tools.javac.code.Types.instance(javacEnv.getContext());
    return types.freshTypeVariables(com.sun.tools.javac.util.List.of((Type) typeMirror)).head;
  }

  /**
   * Creates a fresh type variable with bounds {@code upper} and {@code lower}.
   *
   * @param upper the upper bound to use, or if {@code null}, then {@code Object} is the upper bound
   * @param lower the lower bound to use, or if {@code null}, then {@code NullType} is the lower
   *     bound
   * @param env processing environment
   * @return a fresh type variable
   */
  public static TypeMirror freshTypeVariable(
      @Nullable TypeMirror upper, @Nullable TypeMirror lower, ProcessingEnvironment env) {
    JavacProcessingEnvironment javacEnv = (JavacProcessingEnvironment) env;
    Names names = Names.instance(javacEnv.getContext());
    Symtab syms = Symtab.instance(javacEnv.getContext());
    com.sun.tools.javac.util.Name capturedName = names.fromString("<captured wildcard>");
    WildcardType wildcardType = wildcardForBounds(upper, lower, env);
    if (lower == null) {
      lower = syms.botType;
    }
    if (upper == null) {
      upper = syms.objectType;
    }
    return new CapturedType(
        capturedName, syms.noSymbol, (Type) upper, (Type) lower, (Type.WildcardType) wildcardType);
  }

  /**
   * Sets the bounds of {@code typeVariable} to {@code upper} and {@code lower}, and sets the
   * wildcard that {@code typeVariable} captures to one with the same bound that {@link
   * #freshTypeVariable(TypeMirror, TypeMirror, ProcessingEnvironment)} would give it.
   *
   * @param typeVariable a type variable that {@link #freshTypeVariable(TypeMirror, TypeMirror,
   *     ProcessingEnvironment)} created
   * @param upper the new upper bound of {@code typeVariable}
   * @param lower the new lower bound of {@code typeVariable}
   * @param env processing environment
   */
  public static void setFreshTypeVariableBounds(
      TypeMirror typeVariable, TypeMirror upper, TypeMirror lower, ProcessingEnvironment env) {
    CapturedType capturedType = (CapturedType) TypeAnnotationUtils.unannotatedType(typeVariable);
    capturedType.setUpperBound((Type) upper);
    capturedType.lower = (Type) lower;
    capturedType.wildcard = (Type.WildcardType) wildcardForBounds(upper, lower, env);
  }

  /**
   * Returns the wildcard that a fresh type variable with bounds {@code upper} and {@code lower}
   * captures: {@code ? super lower} if {@code lower} is an array, declared, or type variable type;
   * otherwise {@code ? extends upper} if {@code upper} is one; otherwise {@code ?}.
   *
   * @param upper the upper bound of the fresh type variable, or null for {@code Object}
   * @param lower the lower bound of the fresh type variable, or null for the null type
   * @param env processing environment
   * @return the wildcard that a fresh type variable with bounds {@code upper} and {@code lower}
   *     captures
   */
  private static WildcardType wildcardForBounds(
      @Nullable TypeMirror upper, @Nullable TypeMirror lower, ProcessingEnvironment env) {
    if (lower != null
        && (lower.getKind() == TypeKind.ARRAY
            || lower.getKind() == TypeKind.DECLARED
            || lower.getKind() == TypeKind.TYPEVAR)) {
      return env.getTypeUtils().getWildcardType(null, lower);
    } else if (upper != null
        && (upper.getKind() == TypeKind.ARRAY
            || upper.getKind() == TypeKind.DECLARED
            || upper.getKind() == TypeKind.TYPEVAR)) {
      return env.getTypeUtils().getWildcardType(upper, null);
    } else {
      return env.getTypeUtils().getWildcardType(null, null);
    }
  }

  /**
   * Returns the list of type variables such that a type variable in the list only references type
   * variables at a lower index than itself.
   *
   * @param collection a collection of type variables
   * @param types type utilities
   * @return the type variables ordered so that each type variable only references earlier type
   *     variables
   */
  public static List<TypeVariable> order(Collection<TypeVariable> collection, Types types) {
    List<TypeVariable> list = new ArrayList<>(collection);
    List<TypeVariable> ordered = new ArrayList<>(list.size());
    while (!list.isEmpty()) {
      TypeVariable free = doesNotContainOthers(list, types);
      list.remove(free);
      ordered.add(free);
    }
    return ordered;
  }

  /**
   * Returns the first TypeVariable in {@code collection} that does not contain any other type in
   * the collection.
   *
   * @param collection a collection of type variables
   * @param types types
   * @return the first TypeVariable in {@code collection} that does not contain any other type in
   *     the collection, but maybe itself
   */
  @SuppressWarnings({
    "interning:not.interned",
    "TypeEquals"
  }) // must be the same object from collection
  private static TypeVariable doesNotContainOthers(
      Collection<? extends TypeVariable> collection, Types types) {
    for (TypeVariable candidate : collection) {
      boolean doesNotContain = true;
      for (TypeVariable other : collection) {
        if (candidate != other && types.contains(candidate, other)) {
          doesNotContain = false;
          break;
        }
      }
      if (doesNotContain) {
        return candidate;
      }
    }
    throw new BugInCF("Not found: %s", StringsP.join(",", collection));
  }

  /**
   * This method returns the single abstract method declared by {@code functionalInterfaceType}.
   * (The type of this method is referred to as the function type.) If {@code
   * functionalInterfaceType} is an intersection type that induces a notional functional interface,
   * then the single abstract method of that notional interface is returned (JLS 9.9).
   *
   * @param functionalInterfaceType a functional interface type
   * @param env the processing environment
   * @return the single abstract method declared by the type
   * @throws BugInCF if {@code functionalInterfaceType} is not a functional interface type.
   */
  public static ExecutableElement findFunction(
      TypeMirror functionalInterfaceType, ProcessingEnvironment env) {
    Context ctx = ((JavacProcessingEnvironment) env).getContext();
    com.sun.tools.javac.code.Types javacTypes = com.sun.tools.javac.code.Types.instance(ctx);
    Type javaType = (Type) functionalInterfaceType;
    if (javaType.isIntersection()) {
      javaType = notionalInterface((IntersectionClassType) javaType, javacTypes);
    }
    try {
      return (ExecutableElement) javacTypes.findDescriptorSymbol(javaType.asElement());
    } catch (FunctionDescriptorLookupError ex) {
      // FunctionDescriptorLookupError does not have a stack trace, so catch it here and throw a
      // BugInCF.
      throw new BugInCF(
          "%s is not a functional interface."
              + " Call TypesUtils.isFunctionalInterface() before calling TypesUtils.findFunction.",
          functionalInterfaceType);
    }
  }

  /**
   * This method returns the type of the single abstract method declared by {@code
   * functionalInterfaceType}.
   *
   * @param functionalInterfaceType functional interface
   * @param env ProcessingEnvironment
   * @return the type of the single abstract method declared by {@code functionalInterfaceType}
   */
  public static ExecutableType findFunctionType(
      TypeMirror functionalInterfaceType, ProcessingEnvironment env) {
    return (ExecutableType) findFunction(functionalInterfaceType, env).asType();
  }

  /**
   * Returns true if {@code type} is raw.
   *
   * @param type the type to check
   * @return true if {@code type} is raw
   */
  public static boolean isRaw(TypeMirror type) {
    if (type.getKind() != TypeKind.DECLARED) {
      return false;
    }
    TypeElement typeelem = (TypeElement) ((DeclaredType) type).asElement();
    DeclaredType declType = (DeclaredType) typeelem.asType();
    return !declType.getTypeArguments().isEmpty()
        && ((DeclaredType) type).getTypeArguments().isEmpty();
  }

  /**
   * Returns true if some type parameter is in scope in the declaration of {@code typeElement}; that
   * is, {@code typeElement} is generic or is a non-static member of a type declaration for which
   * this method returns true.
   *
   * <p>Only such a type declaration has a raw type, so only the members of such a type declaration
   * are erased by rawness (JLS 4.8).
   *
   * @param typeElement a type declaration
   * @return true if some type parameter is in scope in the declaration of {@code typeElement}
   */
  public static boolean isGenericOrEnclosedByGeneric(TypeElement typeElement) {
    for (Element enclosing = typeElement;
        enclosing != null;
        enclosing = enclosing.getEnclosingElement()) {
      if (enclosing instanceof TypeElement enclosingType
          && !enclosingType.getTypeParameters().isEmpty()) {
        return true;
      }
      if (ElementUtils.isStatic(enclosing)) {
        // The type parameters of an enclosing type declaration are not in scope in a static
        // declaration.
        return false;
      }
    }
    return false;
  }

  /**
   * Returns true if accessing {@code member} through a receiver of type {@code receiverType} is an
   * access on a raw type.
   *
   * <p>If {@code receiverType} is a type variable, a wildcard, or an intersection type, then its
   * bounds are tested, because the member is a member of a bound. If {@code receiverType} is a
   * union type, then its least upper bound is tested, because the member is a member of that.
   *
   * @param receiverType the receiver of the access; for a constructor invocation, the class being
   *     instantiated. Null stands for an unknown receiver, for which this method returns false. Do
   *     not pass null for an implicit receiver, because a member inherited from a raw supertype is
   *     erased even when it is accessed without a receiver; use {@link TreeUtils#isRawCall} for a
   *     call whose receiver is implicit.
   * @param member the method, constructor, or field being accessed
   * @param env the processing environment
   * @return true if accessing {@code member} through a receiver of type {@code receiverType} is an
   *     access on a raw type
   */
  public static boolean isRawCall(
      @Nullable TypeMirror receiverType, Element member, ProcessingEnvironment env) {
    if (receiverType == null || ElementUtils.isStatic(member)) {
      return false;
    }
    TypeElement declaringClass = ElementUtils.enclosingTypeElement(member);
    if (declaringClass == null || !isGenericOrEnclosedByGeneric(declaringClass)) {
      // Only a type declaration in which some type parameter is in scope has a raw type, so only
      // such a declaration supplies a member whose type is erased.  Testing this first avoids
      // walking the supertypes of `receiverType` for a member of a non-generic declaration, such
      // as any member of Object.
      return false;
    }
    switch (receiverType.getKind()) {
      case DECLARED -> {
        // Handled below.
      }
      case TYPEVAR -> {
        // A member accessed through a type variable is a member of the type variable's upper
        // bound, so the access is raw exactly when an access through that bound is raw.  This
        // also covers a capture variable, whose upper bound is the captured wildcard's bound.
        return isRawCall(((TypeVariable) receiverType).getUpperBound(), member, env);
      }
      case WILDCARD -> {
        // getExtendsBound() returns null for `?` and for `? super X`, and isRawCall returns
        // false for a null type; neither has a raw upper bound.
        return isRawCall(((WildcardType) receiverType).getExtendsBound(), member, env);
      }
      case INTERSECTION -> {
        // The member comes from whichever bound declares it, so the access is raw if any bound
        // makes it raw.
        for (TypeMirror bound : ((IntersectionType) receiverType).getBounds()) {
          if (isRawCall(bound, member, env)) {
            return true;
          }
        }
        return false;
      }
      case UNION -> {
        // A multi-catch parameter, such as `e` in `catch (A | B e)`, has a union type, whose
        // members are those of the least upper bound of the alternatives (JLS 14.20).
        return isRawCall(((Type.UnionClassType) receiverType).getLub(), member, env);
      }
      default -> {
        return false;
      }
    }
    // Section 4.8, "Raw Types".
    // (https://docs.oracle.com/javase/specs/jls/se25/html/jls-4.html#jls-4.8)
    //
    // The type of a constructor (§8.8), instance method (8.4, 9.4), or non-static field
    // (8.3) of a raw type C that is not inherited from its superclasses or superinterfaces
    // is the raw type that corresponds to the erasure of its type in the generic declaration
    // corresponding to C.  A member that *is* inherited is erased too, because the supertypes
    // of a raw type are the erasures of the supertypes of any of its parameterizations, so the
    // member is a member of a raw supertype.
    //
    // Therefore, the member's type is erased exactly when the class that declares it, viewed as
    // a supertype of receiverType, is raw.  Javac's supertype() erases the supertypes of a raw
    // type, so asSuper() returns a raw type in that case.
    com.sun.tools.javac.code.Types javacTypes =
        com.sun.tools.javac.code.Types.instance(InternalUtils.getJavacContext(env));
    Type site = javacTypes.asSuper((Type) receiverType, (Symbol) declaringClass);
    if (site == null) {
      if (!hasEnclosingInstanceOfType(declaringClass, ((DeclaredType) receiverType).asElement())) {
        return false;
      }
      // `receiverType` is not a subtype of the class that declares the member, but it encloses
      // it, so `receiverType` is an enclosing instance rather than a receiver.  This happens for
      // a qualified superclass constructor invocation `outer.super(...)` and for a qualified
      // class instance creation expression `outer.new Inner(...)`.  The member is erased when
      // the type of the enclosing instance is raw.
      site = (Type) receiverType;
    }
    // Type.isRaw() is also true for a type nested in a raw type; the members of `Outer.Inner` are
    // erased when `Outer` is raw, even though `Inner` declares no type parameters.
    return site.isRaw();
  }

  /**
   * Returns true if an instance of {@code inner} has an enclosing instance of type {@code outer};
   * that is, {@code inner} is {@code outer}, or {@code inner} is nested within {@code outer} and no
   * declaration between the two is static.
   *
   * @param inner a type declaration
   * @param outer a type declaration
   * @return true if an instance of {@code inner} has an enclosing instance of type {@code outer}
   */
  public static boolean hasEnclosingInstanceOfType(TypeElement inner, Element outer) {
    for (Element enclosing = inner;
        enclosing != null;
        enclosing = enclosing.getEnclosingElement()) {
      if (outer.equals(enclosing)) {
        return true;
      }
      if (ElementUtils.isStatic(enclosing)) {
        // A static declaration has no enclosing instance, so neither does anything declared
        // within it.
        return false;
      }
    }
    return false;
  }

  /**
   * Returns the most specific supertype of {@code type} that is an array, or null if {@code type}
   * is not a subtype of an array.
   *
   * @param type a type
   * @param types the type utilities
   * @return the most specific supertype of {@code type} that is an array, or null if {@code type}
   *     is not a subtype of an array
   */
  public static @Nullable TypeMirror getMostSpecificArrayType(TypeMirror type, Types types) {
    if (type.getKind() == TypeKind.ARRAY) {
      return type;
    } else {
      for (TypeMirror superType : types.directSupertypes(type)) {
        TypeMirror arrayType = getMostSpecificArrayType(superType, types);
        if (arrayType != null) {
          // Only one of the types can be an array type, so return the first one found.
          return arrayType;
        }
      }
      return null;
    }
  }

  /**
   * Returns true if {@code type} is a parameterized type. A declared type is parameterized if it
   * has parameters. An array type is parameterized if the inner-most component type has parameters.
   *
   * @param type type to check
   * @return true if {@code type} is a parameterized declared type or array type
   */
  public static boolean isParameterizedType(TypeMirror type) {
    return ((Type) type).isParameterized();
  }

  /**
   * Returns true if {@code typeMirror} is a declared type that has at least one wildcard as a type
   * argument.
   *
   * @param typeMirror type to check
   * @return true if {@code typeMirror} is a declared type that has at least one wildcard as a type
   *     argument
   */
  public static boolean isWildcardParameterized(TypeMirror typeMirror) {
    if (isParameterizedType(typeMirror) && typeMirror.getKind() == TypeKind.DECLARED) {
      for (TypeMirror t : ((DeclaredType) typeMirror).getTypeArguments()) {
        if (t.getKind() == TypeKind.WILDCARD) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * Creates a wildcard with the given bounds. If {@code lowerBound} is non-null, the {@code
   * upperBound} must be {@code null} or {@code Object}. If {@code upperBound} is non-null and not
   * {@code Object}, then {@code lowerBound} must be {@code null}.
   *
   * @param lowerBound the lower bound for the wildcard, or null if it has none
   * @param upperBound the upper bound for the wildcard, or null if it has none
   * @param types the type utilities
   * @return a wildcard with the given bounds
   */
  public static TypeMirror createWildcard(
      @Nullable TypeMirror lowerBound, @Nullable TypeMirror upperBound, Types types) {
    TypeMirror nonObjectUpperBound = upperBound;
    if (upperBound != null && isObject(upperBound)) {
      nonObjectUpperBound = null;
    }

    assert lowerBound == null || nonObjectUpperBound == null;
    WildcardType wildcardType = types.getWildcardType(nonObjectUpperBound, lowerBound);
    return com.sun.tools.javac.util.List.of((Type) wildcardType).head;
  }

  /**
   * Returns true if the type is byte, short, or char, or a type that unboxing conversion converts
   * to one of them, such as Short or {@code T extends Short} (see {@link
   * #boxedPrimitiveForUnboxing}). All other narrowings require a cast. See JLS 5.1.3.
   *
   * @param type a type
   * @param types the type utilities
   * @return true if assignment to the type might be a narrowing
   */
  public static boolean canBeNarrowingPrimitiveConversion(TypeMirror type, Types types) {
    TypeKind unboxedKind = unboxedTypeOrSelf(type, types).getKind();
    return unboxedKind == TypeKind.BYTE
        || unboxedKind == TypeKind.SHORT
        || unboxedKind == TypeKind.CHAR;
  }

  /**
   * Returns true if {@code t1} and {@code t2} are the same type, except that captured type
   * variables in {@code t1} might differ from the corresponding captured type variables in {@code
   * t2}.
   *
   * <p>More precisely, returns true if there is a one-to-one correspondence between the captured
   * type variables of {@code t1} and those of {@code t2} such that:
   *
   * <ul>
   *   <li>replacing each captured type variable of {@code t1} by its counterpart makes {@code t1}
   *       the same type as {@code t2}, and
   *   <li>the upper and lower bounds of each pair of corresponding captured type variables are
   *       likewise the same, under the same correspondence.
   * </ul>
   *
   * As in {@link Types#isSameType}, {@code ?} is the same as {@code ? extends Object}. Otherwise, a
   * wildcard that lacks an extends or super bound matches only a wildcard that also lacks that
   * bound. Bounds that refer, directly or indirectly, back to a captured type variable (such as
   * {@code CAP#1 extends Comparable<CAP#1>}) are handled by assuming that a pair of captured type
   * variables corresponds while their bounds are compared.
   *
   * <p>This relation is symmetric.
   *
   * @param t1 a type
   * @param t2 a type
   * @param types the type utilities
   * @return true if {@code t1} and {@code t2} are the same type modulo captured type variables
   */
  public static boolean isSameTypeModuloCaptures(TypeMirror t1, TypeMirror t2, Types types) {
    return isSameTypeModuloCaptures(t1, t2, types, new CaptureCorrespondence());
  }

  /**
   * A one-to-one correspondence between the captured type variables of a first type and those of a
   * second type, built up by {@link #isSameTypeModuloCaptures(TypeMirror, TypeMirror, Types,
   * CaptureCorrespondence)}. Captured type variables are stored without type annotations.
   *
   * <p>A pair stays in the correspondence after its bounds are compared. This is sound because
   * every comparison is a conjunction: if comparing any pair's bounds fails, then the whole
   * comparison fails. Keeping the pairs also means that each pair's bounds are compared at most
   * once.
   *
   * @param firstToSecond a map from each captured type variable of the first type to its
   *     counterpart in the second type
   * @param secondToFirst the inverse of {@code firstToSecond}
   */
  private record CaptureCorrespondence(
      IdentityHashMap<TypeMirror, TypeMirror> firstToSecond,
      IdentityHashMap<TypeMirror, TypeMirror> secondToFirst) {

    /** Creates an empty correspondence. */
    CaptureCorrespondence() {
      this(new IdentityHashMap<>(), new IdentityHashMap<>());
    }
  }

  /**
   * Returns true if {@code t1} and {@code t2} are the same type modulo captured type variables.
   *
   * @param t1 a type
   * @param t2 a type
   * @param types the type utilities
   * @param visited the correspondence between the captured type variables of {@code t1} and those
   *     of {@code t2}; this method might add pairs to it
   * @return true if {@code t1} and {@code t2} are the same type modulo captured type variables
   */
  private static boolean isSameTypeModuloCaptures(
      TypeMirror t1, TypeMirror t2, Types types, CaptureCorrespondence visited) {
    if (isCapturedTypeVariable(t1) && isCapturedTypeVariable(t2)) {
      // javac represents a captured type variable by several TypeMirrors that differ only in their
      // type annotations, but by a single unannotated TypeMirror, so use that one in the
      // IdentityHashMaps.
      TypeMirror cap1 = TypeAnnotationUtils.unannotatedType(t1);
      TypeMirror cap2 = TypeAnnotationUtils.unannotatedType(t2);
      // The captured type variable that cap1 is already paired with, if any.
      TypeMirror cap1Counterpart = visited.firstToSecond().get(cap1);
      if (cap1Counterpart != null || visited.secondToFirst().containsKey(cap2)) {
        // cap1 or cap2 was paired earlier in this comparison, or is paired because its bounds are
        // being compared.  The correspondence is one-to-one, so cap1 and cap2 correspond only if
        // they are paired with each other.
        return cap1Counterpart != null && types.isSameType(cap1Counterpart, cap2);
      }
      visited.firstToSecond().put(cap1, cap2);
      visited.secondToFirst().put(cap2, cap1);
      TypeVariable v1 = (TypeVariable) t1;
      TypeVariable v2 = (TypeVariable) t2;
      return isSameTypeModuloCaptures(v1.getUpperBound(), v2.getUpperBound(), types, visited)
          && isSameTypeModuloCaptures(v1.getLowerBound(), v2.getLowerBound(), types, visited);
    }
    if (t1.getKind() != t2.getKind()) {
      return false;
    }
    switch (t1.getKind()) {
      case DECLARED -> {
        DeclaredType d1 = (DeclaredType) t1;
        DeclaredType d2 = (DeclaredType) t2;
        return d1.asElement().equals(d2.asElement())
            && isSameTypeModuloCaptures(
                d1.getEnclosingType(), d2.getEnclosingType(), types, visited)
            && isSameTypesModuloCaptures(
                d1.getTypeArguments(), d2.getTypeArguments(), types, visited);
      }
      case ARRAY -> {
        return isSameTypeModuloCaptures(
            ((ArrayType) t1).getComponentType(),
            ((ArrayType) t2).getComponentType(),
            types,
            visited);
      }
      case INTERSECTION -> {
        return isSameTypesModuloCaptures(
            ((IntersectionType) t1).getBounds(),
            ((IntersectionType) t2).getBounds(),
            types,
            visited);
      }
      case WILDCARD -> {
        WildcardType w1 = (WildcardType) t1;
        WildcardType w2 = (WildcardType) t2;
        TypeMirror extends1 = w1.getExtendsBound();
        TypeMirror extends2 = w2.getExtendsBound();
        // `?` is the same as `? extends Object`.
        if (extends1 != null && isObject(extends1)) {
          extends1 = null;
        }
        if (extends2 != null && isObject(extends2)) {
          extends2 = null;
        }
        return isSameBoundModuloCaptures(extends1, extends2, types, visited)
            && isSameBoundModuloCaptures(w1.getSuperBound(), w2.getSuperBound(), types, visited);
      }
      case TYPEVAR -> {
        // At most one of t1 and t2 is a captured type variable.
        return !isCapturedTypeVariable(t1)
            && !isCapturedTypeVariable(t2)
            && areSame((TypeVariable) t1, (TypeVariable) t2);
      }
      default -> {
        return types.isSameType(t1, t2);
      }
    }
  }

  /**
   * Returns true if {@code ts1} and {@code ts2} have the same length and their corresponding
   * elements are the same type modulo captured type variables.
   *
   * @param ts1 a list of types
   * @param ts2 a list of types
   * @param types the type utilities
   * @param visited the correspondence between captured type variables
   * @return true if {@code ts1} and {@code ts2} are pairwise the same modulo captured type
   *     variables
   */
  private static boolean isSameTypesModuloCaptures(
      List<? extends TypeMirror> ts1,
      List<? extends TypeMirror> ts2,
      Types types,
      CaptureCorrespondence visited) {
    if (ts1.size() != ts2.size()) {
      return false;
    }
    for (int i = 0; i < ts1.size(); i++) {
      if (!isSameTypeModuloCaptures(ts1.get(i), ts2.get(i), types, visited)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Returns true if {@code b1} and {@code b2} are the same wildcard bound, modulo captured type
   * variables. A missing bound is only the same as another missing bound.
   *
   * @param b1 a wildcard bound, or null if the wildcard has no such bound
   * @param b2 a wildcard bound, or null if the wildcard has no such bound
   * @param types the type utilities
   * @param visited the correspondence between captured type variables
   * @return true if {@code b1} and {@code b2} are the same bound modulo captured type variables
   */
  private static boolean isSameBoundModuloCaptures(
      @Nullable TypeMirror b1,
      @Nullable TypeMirror b2,
      Types types,
      CaptureCorrespondence visited) {
    if (b1 == null) {
      return b2 == null;
    }
    return b2 != null && isSameTypeModuloCaptures(b1, b2, types, visited);
  }

  /**
   * Returns true if the two type variables are the same type variable, meaning that they have the
   * same element, or that neither is a captured type variable and they have the same name and the
   * same enclosing element. Unlike {@link Types#isSameType(TypeMirror, TypeMirror)}, they do not
   * have to be the same object.
   *
   * <p>Every captured type variable (including each fresh type variable that the Checker
   * Framework's type inference creates) has the same name and enclosing element as every other
   * captured type variable, so two captured type variables are the same only if they have the same
   * element.
   *
   * <p>This method is needed when a type has gone through type variable substitution, but only some
   * of the type variables were substituted. Also, a new {@link TypeVariable} object is created as
   * the type of a tree created by {@link org.checkerframework.javacutil.trees.TreeBuilder}.
   *
   * @param typeVariable1 a type variable
   * @param typeVariable2 a type variable
   * @return true if the two type variables are the same type variable
   */
  @SuppressWarnings("TypeEquals") // early exit from comparison method
  @EqualsMethod
  public static boolean areSame(TypeVariable typeVariable1, TypeVariable typeVariable2) {
    if (typeVariable1 == typeVariable2) {
      return true;
    }
    Element element1 = typeVariable1.asElement();
    Element element2 = typeVariable2.asElement();
    if (element1.equals(element2)) {
      return true;
    }
    if (!element1.getSimpleName().contentEquals(element2.getSimpleName())
        || !element2.getEnclosingElement().equals(element1.getEnclosingElement())) {
      return false;
    }
    // The type variables have the same name and enclosing element, but different elements.  This
    // method tests for captured type variables only here, because areSame is called often.
    return !hasCapturedTypeVariableElement(typeVariable1)
        && !hasCapturedTypeVariableElement(typeVariable2);
  }

  /**
   * Returns a hash code that is consistent with {@link #areSame(TypeVariable, TypeVariable)}: if
   * {@code areSame} returns true for two type variables, then this method returns the same value
   * for both of them.
   *
   * <p>Use this method wherever type variables are compared using {@code areSame} but are also
   * hashed, such as in a hash table or in a {@code hashCode} method whose {@code equals} method
   * uses {@code areSame}.
   *
   * @param typeVariable a type variable
   * @return a hash code consistent with {@code areSame}
   */
  public static int hashCodeForAreSame(TypeVariable typeVariable) {
    Element element = typeVariable.asElement();
    if (hasCapturedTypeVariableElement(typeVariable)) {
      return System.identityHashCode(element);
    }
    // areSame compares asElement()'s getSimpleName() and getEnclosingElement().  The name is
    // converted to a String because areSame compares names with Name.contentEquals, and Name does
    // not specify that its hashCode is consistent with contentEquals.
    return Objects.hash(element.getSimpleName().toString(), element.getEnclosingElement());
  }

  /**
   * Returns true if the element of {@code typeVariable} is the element of a captured type variable.
   *
   * @param typeVariable a type variable
   * @return true if the element of {@code typeVariable} is the element of a captured type variable
   */
  private static boolean hasCapturedTypeVariableElement(TypeVariable typeVariable) {
    // `typeVariable` need not be a javac type, but its element's type is.
    return isCapturedTypeVariable(typeVariable.asElement().asType());
  }
}
