// Annotations on type arguments within the bound of a nested wildcard are part of the type.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class NestedWildcardTypeArgument {

  static class Box<T extends @Nullable Object> {}

  void unsound(List<List<? extends List<@Nullable String>>> nullables) {
    // :: error: [assignment]
    List<List<? extends List<@NonNull String>>> nonNulls = nullables;
    // If the above assignment were permitted, this could throw a NullPointerException.
    nonNulls.get(0).get(0).get(0).length();
  }

  void extendsBound(
      Box<Box<? extends Box<@Nullable String>>> nullable,
      Box<Box<? extends Box<@NonNull String>>> nonNull) {
    // :: error: [assignment]
    nonNull = nullable;
    // :: error: [assignment]
    nullable = nonNull;
    Box<Box<? extends Box<@Nullable String>>> nullable2 = nullable;
    Box<Box<? extends Box<@NonNull String>>> nonNull2 = nonNull;
  }

  void superBound(
      Box<Box<? super Box<@Nullable String>>> nullable,
      Box<Box<? super Box<@NonNull String>>> nonNull) {
    // :: error: [assignment]
    nonNull = nullable;
    // :: error: [assignment]
    nullable = nonNull;
    Box<Box<? super Box<@Nullable String>>> nullable2 = nullable;
    Box<Box<? super Box<@NonNull String>>> nonNull2 = nonNull;
  }

  void arrayBound(
      Box<Box<? extends Box<@Nullable String>[]>> nullable,
      Box<Box<? extends Box<@NonNull String>[]>> nonNull) {
    // :: error: [assignment]
    nonNull = nullable;
    // :: error: [assignment]
    nullable = nonNull;
    Box<Box<? extends Box<@Nullable String>[]>> nullable2 = nullable;
    Box<Box<? extends Box<@NonNull String>[]>> nonNull2 = nonNull;
  }
}
