package org.checkerframework.common.value.util;

import java.util.List;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.javacutil.TypeKindUtils;
import org.plumelib.util.CollectionsP;

/** Utility routines for manipulating numbers. */
public final class NumberUtils {

  /** Do not instantiate. */
  private NumberUtils() {
    throw new Error("Do not instantiate");
  }

  /**
   * Converts a {@code List<A>} to a {@code List<B>}, where A and B are numeric types.
   *
   * @param type the type to cast to
   * @param numbers the numbers to cast to the given type
   * @return a list of numbers of the given type
   */
  public static List<? extends Number> castNumbers(
      TypeMirror type, List<? extends Number> numbers) {
    return castNumbers(type, false, numbers);
  }

  /**
   * Converts a {@code List<A>} to a {@code List<B>}, where A and B are numeric types.
   *
   * @param type the type to cast to
   * @param isUnsigned if true, treat {@code type} as unsigned
   * @param numbers the numbers to cast to the given type
   * @return a list of numbers of the given type
   */
  @SuppressWarnings("unchecked")
  public static @Nullable List<? extends Number> castNumbers(
      TypeMirror type, boolean isUnsigned, List<? extends Number> numbers) {
    if (numbers == null) {
      return null;
    }
    TypeKind typeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    if (typeKind == null) {
      throw new UnsupportedOperationException(type.toString());
    }
    switch (typeKind) {
      case BYTE -> {
        if (isUnsigned) {
          return CollectionsP.<Number, Short>mapList(
              NumberUtils::byteValueUnsigned, (Iterable<Number>) numbers);
        } else {
          return CollectionsP.mapList(Number::byteValue, numbers);
        }
      }
      case CHAR -> {
        return CollectionsP.mapList(Number::intValue, numbers);
      }
      case DOUBLE -> {
        return CollectionsP.mapList(Number::doubleValue, numbers);
      }
      case FLOAT -> {
        return CollectionsP.mapList(Number::floatValue, numbers);
      }
      case INT -> {
        if (isUnsigned) {
          return CollectionsP.<Number, Long>mapList(
              NumberUtils::intValueUnsigned, (Iterable<Number>) numbers);
        } else {
          return CollectionsP.mapList(Number::intValue, numbers);
        }
      }
      case LONG -> {
        return CollectionsP.mapList(Number::longValue, numbers);
      }
      case SHORT -> {
        if (isUnsigned) {
          return CollectionsP.<Number, Integer>mapList(
              NumberUtils::shortValueUnsigned, (Iterable<Number>) numbers);
        } else {
          return CollectionsP.mapList(Number::shortValue, numbers);
        }
      }
      default -> throw new UnsupportedOperationException(typeKind + ": " + type);
    }
  }

  /**
   * Returns the given number, cast to unsigned byte.
   *
   * @param n a number
   * @return the given number, cast to unsigned byte
   */
  private static Short byteValueUnsigned(Number n) {
    short result = n.byteValue();
    if (result < 0) {
      result = (short) (result + 256);
    }
    return result;
  }

  /**
   * Returns the given number, cast to unsigned short.
   *
   * @param n a number
   * @return the given number, cast to unsigned short
   */
  private static Integer shortValueUnsigned(Number n) {
    int result = n.shortValue();
    if (result < 0) {
      result = result + 65536;
    }
    return result;
  }

  /**
   * Returns the given number, cast to unsigned int.
   *
   * @param n a number
   * @return the given number, cast to unsigned int
   */
  private static Long intValueUnsigned(Number n) {
    long result = n.intValue();
    if (result < 0) {
      result = result + 4294967296L;
    }
    return result;
  }

  /**
   * Returns a range that restricts the given range to the given type. That is, returns the range
   * resulting from casting a value with the given range.
   *
   * @param type the type for the cast; the result will be within it
   * @param range the original range
   * @return the range of the values that casting each value in {@code range} to {@code type}
   *     produces
   */
  public static Range castRange(TypeMirror type, Range range) {
    TypeKind typeKind = TypeKindUtils.primitiveOrBoxedToTypeKind(type);
    if (typeKind == null) {
      throw new UnsupportedOperationException(type.toString());
    }
    return switch (typeKind) {
      case BYTE -> range.byteRange();
      case CHAR -> range.charRange();
      case SHORT -> range.shortRange();
      case INT -> range.intRange();
      case LONG -> range;
      case FLOAT -> range.floatRange();
      case DOUBLE -> range.doubleRange();
      default -> throw new UnsupportedOperationException(typeKind + ": " + type);
    };
  }
}
