// A's lower bounds are B[] and @NonNull U[].  B's instantiation ignores annotations, and it becomes
// @Nullable U because of `other`.  A's instantiation must use B's final instantiation, whichever
// of A and B is resolved first.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IgnoredInstantiationResolutionOrder {
  static class Box<T extends @Nullable Object> {}

  static <B extends @Nullable Object> B[] arrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> A pickA(@NonNull A x, @NonNull A y) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU, @Nullable U nble, @NonNull U[] nonNullArr) {
    // :: error: (dereference.of.nullable)
    pickA(arrOf(nonNullU, nble), nonNullArr)[0].toString();
    // :: error: (dereference.of.nullable)
    pickA(nonNullArr, arrOf(nonNullU, nble))[0].toString();
  }
}
