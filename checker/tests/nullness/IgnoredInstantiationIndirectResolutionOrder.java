// A's lower bounds are G[] and @NonNull U[][].  G's instantiation does not ignore annotations: it
// is B[], whose component type is an ignored position.  B's instantiation ignores annotations, and
// it becomes @Nullable U because of `other`.  The origin of A's lower bound G[] contains G but not
// B, so A depends on B only through the origin of G's instantiation.  A's instantiation must use
// B's final instantiation, whichever of A and B is resolved first.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IgnoredInstantiationIndirectResolutionOrder {
  static class Box<T extends @Nullable Object> {}

  static <B extends @Nullable Object> B[] arrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <G extends @Nullable Object> G[] wrap(G g) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> A pickA(@NonNull A x, @NonNull A y) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU, @Nullable U nble, @NonNull U[][] nonNullArr) {
    // :: error: (dereference.of.nullable)
    pickA(wrap(arrOf(nonNullU, nble)), nonNullArr)[0][0].toString();
    // :: error: (dereference.of.nullable)
    pickA(nonNullArr, wrap(arrOf(nonNullU, nble)))[0][0].toString();
  }
}
