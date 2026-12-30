package org.checkerframework.javacutil;

import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.IntersectionType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import org.checkerframework.checker.nullness.qual.Nullable;

/** A utility class that helps with {@link TypeKind}s. */
public final class TypeKindUtils {

  /** This class cannot be instantiated. */
  private TypeKindUtils() {
    throw new AssertionError("Class TypeKindUtils cannot be instantiated.");
  }

  /**
   * Returns true if the argument is one of INT, SHORT, BYTE, CHAR, LONG.
   *
   * @param typeKind the TypeKind to inspect
   * @return true if typeKind is a primitive integral type kind
   */
  public static boolean isIntegral(TypeKind typeKind) {
    return switch (typeKind) {
      case INT, SHORT, BYTE, CHAR, LONG -> true;
      default -> false;
    };
  }

  /**
   * Returns true if the argument is one of INT, SHORT, BYTE, LONG.
   *
   * @param typeKind the TypeKind to inspect
   * @return true if typeKind is a primitive integral type kind, excluding CHAR which does not print
   *     as an integer
   */
  public static boolean isIntegralNumeric(TypeKind typeKind) {
    return switch (typeKind) {
      case INT, SHORT, BYTE, LONG -> true;
      default -> false;
    };
  }

  /**
   * Returns true if the argument is one of FLOAT, DOUBLE.
   *
   * @param typeKind the TypeKind to inspect
   * @return true if typeKind is a primitive floating point type kind
   */
  public static boolean isFloatingPoint(TypeKind typeKind) {
    return switch (typeKind) {
      case FLOAT, DOUBLE -> true;
      default -> false;
    };
  }

  /**
   * Returns true iff the argument is a primitive numeric type kind.
   *
   * @param typeKind a type kind
   * @return true if the argument is a primitive numeric type kind
   * @deprecated use {@link #isNumericPrimitive}
   */
  @Deprecated(forRemoval = true, since = "4.5.0") // 2026-11-22
  public static boolean isNumeric(TypeKind typeKind) {
    return isNumericPrimitive(typeKind);
  }

  /**
   * Returns true iff the argument is a primitive numeric type kind.
   *
   * @param typeKind a type kind
   * @return true if the argument is a primitive numeric type kind
   */
  public static boolean isNumericPrimitive(TypeKind typeKind) {
    return switch (typeKind) {
      case BYTE, CHAR, DOUBLE, FLOAT, INT, LONG, SHORT -> true;
      default -> false;
    };
  }

  // Cannot create an overload that takes an AnnotatedTypeMirror because the javacutil
  // package must not depend on the framework package.
  /**
   * Given a primitive type, returns its kind. Given a boxed primitive type, returns the
   * corresponding primitive type kind. Given a type variable or intersection type whose erasure is
   * a boxed primitive type, such as {@code T extends Integer}, returns the primitive type kind that
   * unboxing conversion produces. Otherwise, returns null.
   *
   * <p>For a type variable or intersection type, this agrees with {@link
   * TypesUtils#boxedPrimitiveForUnboxing}, which requires a {@link javax.lang.model.util.Types}
   * object.
   *
   * @param type a type
   * @return a primitive type kind, or null
   */
  public static @Nullable TypeKind primitiveOrBoxedToTypeKind(TypeMirror type) {
    TypeKind typeKind = type.getKind();
    if (typeKind.isPrimitive()) {
      return typeKind;
    }

    // These cases compute the erasure, which javacutil cannot do without a Types object. A boxed
    // primitive is a final class, and a class bound precedes any interface bounds.
    if (type instanceof TypeVariable tv) {
      return primitiveOrBoxedToTypeKind(tv.getUpperBound());
    }
    if (type instanceof IntersectionType it) {
      return primitiveOrBoxedToTypeKind(it.getBounds().get(0));
    }

    if (!(type instanceof DeclaredType dt)) {
      return null;
    }

    String typeString = TypesUtils.getQualifiedName(dt);

    return switch (typeString) {
      case "java.lang.Byte" -> TypeKind.BYTE;
      case "java.lang.Boolean" -> TypeKind.BOOLEAN;
      case "java.lang.Character" -> TypeKind.CHAR;
      case "java.lang.Double" -> TypeKind.DOUBLE;
      case "java.lang.Float" -> TypeKind.FLOAT;
      case "java.lang.Integer" -> TypeKind.INT;
      case "java.lang.Long" -> TypeKind.LONG;
      case "java.lang.Short" -> TypeKind.SHORT;
      default -> null;
    };
  }

  // No overload that takes AnnotatedTypeMirror because javacutil cannot depend on framework.
  /**
   * Returns the widened numeric type for an arithmetic operation performed on a value of the left
   * type and the right type. Defined in JLS 5.6.2. We return a {@link TypeKind} because creating a
   * {@link TypeMirror} requires a {@link javax.lang.model.util.Types} object from the {@link
   * javax.annotation.processing.ProcessingEnvironment}.
   *
   * @param left a type mirror
   * @param right a type mirror
   * @return the result of widening numeric conversion, or NONE when the conversion cannot be
   *     performed
   */
  public static TypeKind widenedNumericType(TypeMirror left, TypeMirror right) {
    return widenedNumericType(left.getKind(), right.getKind());
  }

  /**
   * Given two type kinds, returns the type kind they are widened to, when an arithmetic operation
   * is performed on them. Defined in JLS 5.6.2.
   *
   * @param a a type kind
   * @param b a type kind
   * @return the type kind to which they are widened, when an operation is performed on them
   */
  public static TypeKind widenedNumericType(TypeKind a, TypeKind b) {
    if (!isNumericPrimitive(a) || !isNumericPrimitive(b)) {
      return TypeKind.NONE;
    }

    if (a == TypeKind.DOUBLE || b == TypeKind.DOUBLE) {
      return TypeKind.DOUBLE;
    }

    if (a == TypeKind.FLOAT || b == TypeKind.FLOAT) {
      return TypeKind.FLOAT;
    }

    if (a == TypeKind.LONG || b == TypeKind.LONG) {
      return TypeKind.LONG;
    }

    return TypeKind.INT;
  }

  /** The type of primitive conversion: narrowing, widening, or same. */
  public enum PrimitiveConversionKind {
    /** The two primitive kinds are the same. */
    SAME,
    /** The conversion is a widening primitive conversion. */
    WIDENING,
    /**
     * The conversion is a narrowing primitive conversion.
     *
     * <p>This includes byte to char, even though that is strictly a "widening and narrowing
     * primitive conversion", according to JLS 5.1.4: its last step is a narrowing, and an
     * assignment context permits it only as the narrowing of a constant (JLS 5.2).
     */
    NARROWING
  }

  /**
   * Returns true if a widening primitive conversion from {@code from} to {@code to} might round the
   * value (JLS 5.1.2): from int to float, from long to float, or from long to double.
   *
   * @param from the kind of a type
   * @param to the kind of the type to convert to
   * @return true if converting a value from {@code from} to {@code to} is a widening primitive
   *     conversion that might round the value
   */
  public static boolean mightRound(TypeKind from, TypeKind to) {
    return switch (from) {
      case INT -> to == TypeKind.FLOAT;
      case LONG -> to == TypeKind.FLOAT || to == TypeKind.DOUBLE;
      default -> false;
    };
  }

  /**
   * Returns the type of primitive conversion between {@code from} and {@code to}.
   *
   * <p>The narrowing conversions include short to char, char to short, and byte to char.
   *
   * @param from a primitive type
   * @param to a primitive type
   * @return the type of primitive conversion between {@code from} and {@code to}
   */
  public static PrimitiveConversionKind getPrimitiveConversionKind(TypeKind from, TypeKind to) {
    if (from == TypeKind.BOOLEAN && to == TypeKind.BOOLEAN) {
      return PrimitiveConversionKind.SAME;
    }

    assert (isIntegral(from) || isFloatingPoint(from)) && (isIntegral(to) || isFloatingPoint(to))
        : "getPrimitiveConversionKind " + from + " " + to;

    if (from == to) {
      return PrimitiveConversionKind.SAME;
    }

    boolean fromIntegral = isIntegral(from);
    boolean toFloatingPoint = isFloatingPoint(to);
    if (fromIntegral && toFloatingPoint) {
      return PrimitiveConversionKind.WIDENING;
    }

    boolean toIntegral = isIntegral(to);
    boolean fromFloatingPoint = isFloatingPoint(from);
    if (fromFloatingPoint && toIntegral) {
      return PrimitiveConversionKind.NARROWING;
    }

    if (to == TypeKind.CHAR) {
      // Each conversion to char from another integral type (byte, short, int, or long) is a
      // narrowing.
      return PrimitiveConversionKind.NARROWING;
    }
    if (numBits(from) < numBits(to)) {
      return PrimitiveConversionKind.WIDENING;
    } else {
      // The target has no more bits than the source (as in int to byte, or char to short):  a
      // narrowing.
      return PrimitiveConversionKind.NARROWING;
    }
  }

  /**
   * Returns the number of bits in the representation of a primitive type. Returns -1 if the type is
   * not a primitive type.
   *
   * @param tk a primitive type kind
   * @return the number of bits in its representation, or -1 if not a primitive type
   */
  private static int numBits(TypeKind tk) {
    return switch (tk) {
      case BYTE -> 8;
      case SHORT -> 16;
      case CHAR -> 16;
      case INT -> 32;
      case LONG -> 64;
      case FLOAT -> 32;
      case DOUBLE -> 64;
      default -> -1;
    };
  }

  /**
   * Returns the minimum value representable by the given integral primitive type.
   *
   * @param tk a primitive type kind
   * @return the minimum value representable by the given integral primitive type
   */
  public static long minValue(TypeKind tk) {
    return switch (tk) {
      case BYTE -> Byte.MIN_VALUE;
      case SHORT -> Short.MIN_VALUE;
      case CHAR -> Character.MIN_VALUE;
      case INT -> Integer.MIN_VALUE;
      case LONG -> Long.MIN_VALUE;
      default -> throw new BugInCF(tk + " does not have a minimum value");
    };
  }

  /**
   * Returns the maximum value representable by the given integral primitive type.
   *
   * @param tk a primitive type kind
   * @return the maximum value representable by the given integral primitive type
   */
  public static long maxValue(TypeKind tk) {
    return switch (tk) {
      case BYTE -> Byte.MAX_VALUE;
      case SHORT -> Short.MAX_VALUE;
      case CHAR -> Character.MAX_VALUE;
      case INT -> Integer.MAX_VALUE;
      case LONG -> Long.MAX_VALUE;
      default -> throw new BugInCF(tk + " does not have a maximum value");
    };
  }
}
