// A method reference whose target is an inferred intersection type is checked against the
// functional interface method, as for a method reference that is cast to an intersection type.

import java.io.Serializable;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.Nullable;

public class MethodRefInferredIntersection {

  static @Nullable String nullable() {
    return null;
  }

  static String nonNull() {
    return "";
  }

  static <T extends Supplier<String> & Serializable> void takesSupplierFirst(T t) {}

  static <T extends Serializable & Supplier<String>> void takesSupplierSecond(T t) {}

  void inferredIntersection() {
    // :: error: (methodref.return)
    takesSupplierFirst(MethodRefInferredIntersection::nullable);
    // :: error: (methodref.return)
    takesSupplierSecond(MethodRefInferredIntersection::nullable);
    takesSupplierFirst(MethodRefInferredIntersection::nonNull);
    takesSupplierSecond(MethodRefInferredIntersection::nonNull);
  }

  void intersectionCast() {
    // :: error: (methodref.return)
    Object o1 = (Supplier<String> & Serializable) MethodRefInferredIntersection::nullable;
    Object o2 = (Supplier<String> & Serializable) MethodRefInferredIntersection::nonNull;
  }

  // The functional interface has a wildcard type argument, so its function type is that of its
  // ground target type.

  static <T extends Supplier<? extends @Nullable String> & Serializable> void takesNullableWildcard(
      T t) {}

  static <T extends Serializable & Supplier<? extends @Nullable String>>
      void takesNullableWildcardSecond(T t) {}

  static <T extends Supplier<? extends String> & Serializable> void takesNonNullWildcard(T t) {}

  void wildcardIntersection() {
    takesNullableWildcard(MethodRefInferredIntersection::nullable);
    takesNullableWildcardSecond(MethodRefInferredIntersection::nullable);
    takesNullableWildcard(MethodRefInferredIntersection::nonNull);
    // :: error: (methodref.return)
    takesNonNullWildcard(MethodRefInferredIntersection::nullable);
    takesNonNullWildcard(MethodRefInferredIntersection::nonNull);
    Object o1 =
        (Supplier<? extends @Nullable String> & Serializable)
            MethodRefInferredIntersection::nullable;
    Object o2 =
        // :: error: (methodref.return)
        (Supplier<? extends String> & Serializable) MethodRefInferredIntersection::nullable;
  }

  // Parameters are checked too, including for a reference to a varargs method.

  interface NullableArrayFunc {
    void run(String @Nullable ... args);
  }

  interface NonNullArrayFunc {
    void run(String... args);
  }

  // Applicable only in variable-arity mode:  `first` receives the array.
  static void consume(Object first, Object... rest) {}

  // Applicable in fixed-arity mode:  `rest` receives the array.
  static void consumeVarargs(String... rest) {}

  static <T extends NullableArrayFunc & Serializable> void takesNullableArray(T t) {}

  static <T extends NonNullArrayFunc & Serializable> void takesNonNullArray(T t) {}

  void intersectionVarargsParam() {
    // :: error: (methodref.param)
    takesNullableArray(MethodRefInferredIntersection::consume);
    // :: error: (methodref.param)
    takesNullableArray(MethodRefInferredIntersection::consumeVarargs);
    takesNonNullArray(MethodRefInferredIntersection::consume);
    takesNonNullArray(MethodRefInferredIntersection::consumeVarargs);
    // :: error: (methodref.param)
    Object o1 = (NullableArrayFunc & Serializable) MethodRefInferredIntersection::consume;
    // :: error: (methodref.param)
    Object o2 = (NullableArrayFunc & Serializable) MethodRefInferredIntersection::consumeVarargs;
    Object o3 = (NonNullArrayFunc & Serializable) MethodRefInferredIntersection::consume;
    Object o4 = (NonNullArrayFunc & Serializable) MethodRefInferredIntersection::consumeVarargs;
  }
}
