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
}
