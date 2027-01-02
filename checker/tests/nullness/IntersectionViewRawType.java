import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// When inference views an intersection type through one of its bounds, it compares the enclosing
// types within the view's type arguments.  The type argument of a raw type can be a wildcard that
// is reachable from its own bound, so that comparison must not examine it.
@SuppressWarnings("rawtypes")
public class IntersectionViewRawType {
  interface IHolder2<E1 extends @Nullable Object, E2 extends @Nullable Object> {}

  // The type parameter's bound uses the type parameter.
  static class Recursive<T extends Comparable<? super Recursive<T>>> {}

  interface NullableRecursive<U extends @Nullable Object>
      extends IHolder2<Recursive, @Nullable U> {}

  interface NonNullRecursive<U extends @Nullable Object> extends IHolder2<Recursive, @NonNull U> {}

  static <B extends @Nullable Object> void takeRecursive(IHolder2<? extends Recursive, B> h) {}

  static <U extends @Nullable Object, H extends NullableRecursive<U> & NonNullRecursive<U>>
      void testRecursive(H h) {
    takeRecursive(h);
  }

  // The type parameter's bound uses the raw type.
  static class RawBound<T extends Comparable<? super RawBound>> {}

  interface NullableRawBound<U extends @Nullable Object> extends IHolder2<RawBound, @Nullable U> {}

  interface NonNullRawBound<U extends @Nullable Object> extends IHolder2<RawBound, @NonNull U> {}

  static <B extends @Nullable Object> void takeRawBound(IHolder2<? extends RawBound, B> h) {}

  static <U extends @Nullable Object, H extends NullableRawBound<U> & NonNullRawBound<U>>
      void testRawBound(H h) {
    takeRawBound(h);
  }
}
