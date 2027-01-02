import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

// The least upper bound or greatest lower bound of three types does not depend on their order.
//
// The first type argument of each of the three types is an ignored position:  it is the
// instantiation of X, whose only proper lower bound comes from the use @NonNull X.  A null argument
// makes the annotation at that position @Nullable; without a null argument, the annotation is
// @NonNull.  Two of the types also have another ignored position, which is not the same one in
// both, so the least upper bound or greatest lower bound of those two has no ignored positions.
public class LubAndGlbOfSharedIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  @Covariant({0, 1, 2})
  interface Triple<
      X extends @Nullable Object, Y extends @Nullable Object, Z extends @Nullable Object> {
    X first();
  }

  static <X extends @Nullable Object, Y extends @Nullable Object> Triple<X, Y, String> ignore12(
      Box<@NonNull X> x, Box<@NonNull Y> y) {
    throw new RuntimeException();
  }

  static <X extends @Nullable Object, Z extends @Nullable Object> Triple<X, String, Z> ignore13(
      Box<@NonNull X> x, Box<@NonNull Z> z) {
    throw new RuntimeException();
  }

  static <X extends @Nullable Object> Triple<X, String, String> ignore1(
      Box<@NonNull X> x, X other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S lub3(S a, S b, S c) {
    throw new RuntimeException();
  }

  // The annotation at the ignored position is @Nullable in only one type, the result of ignore1.
  static void testLub(Box<@NonNull String> b) {
    // :: error: (dereference.of.nullable)
    lub3(ignore12(b, b), ignore13(b, b), ignore1(b, null)).first().toString();
    // :: error: (dereference.of.nullable)
    lub3(ignore12(b, b), ignore1(b, null), ignore13(b, b)).first().toString();
    // :: error: (dereference.of.nullable)
    lub3(ignore13(b, b), ignore12(b, b), ignore1(b, null)).first().toString();
    // :: error: (dereference.of.nullable)
    lub3(ignore13(b, b), ignore1(b, null), ignore12(b, b)).first().toString();
    // :: error: (dereference.of.nullable)
    lub3(ignore1(b, null), ignore12(b, b), ignore13(b, b)).first().toString();
    // :: error: (dereference.of.nullable)
    lub3(ignore1(b, null), ignore13(b, b), ignore12(b, b)).first().toString();
  }

  // Each upper bound of S is an array.  If each were a Triple, then inference would make their type
  // arguments equal before computing the greatest lower bound.

  static <X extends @Nullable Object, Y extends @Nullable Object>
      List<Triple<X, Y, String>[]> arrays12(Box<@NonNull X> x, Box<@NonNull Y> y, X other) {
    throw new RuntimeException();
  }

  static <X extends @Nullable Object, Z extends @Nullable Object>
      List<Triple<X, String, Z>[]> arrays13(Box<@NonNull X> x, Box<@NonNull Z> z, X other) {
    throw new RuntimeException();
  }

  static <X extends @Nullable Object> List<Triple<X, String, String>[]> arrays1(Box<@NonNull X> x) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S glb3(
      List<? super S> a, List<? super S> b, List<? super S> c) {
    throw new RuntimeException();
  }

  // The annotation at the ignored position is @NonNull in only one type, that from arrays1.
  static void testGlb(Box<@NonNull String> b) {
    glb3(arrays12(b, b, null), arrays13(b, b, null), arrays1(b))[0].first().toString();
    glb3(arrays12(b, b, null), arrays1(b), arrays13(b, b, null))[0].first().toString();
    glb3(arrays13(b, b, null), arrays12(b, b, null), arrays1(b))[0].first().toString();
    glb3(arrays13(b, b, null), arrays1(b), arrays12(b, b, null))[0].first().toString();
    glb3(arrays1(b), arrays12(b, b, null), arrays13(b, b, null))[0].first().toString();
    glb3(arrays1(b), arrays13(b, b, null), arrays12(b, b, null))[0].first().toString();
  }
}
