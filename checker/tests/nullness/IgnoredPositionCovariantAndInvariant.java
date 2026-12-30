// The use `Box<@Nullable A>` instantiates A, ignoring its annotations, before inference reduces the
// constraint that the assignment context gives the result of `id`.  A is both a covariant type
// argument and an invariant one, and the two corresponding type arguments of the target type are
// the same.  The constraint on the covariant type argument must not replace the stronger constraint
// on the invariant one.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

public class IgnoredPositionCovariantAndInvariant {
  static class Box<T extends @Nullable Object> {}

  @Covariant(0)
  interface FirstCovariant<X extends @Nullable Object, Y extends @Nullable Object> {}

  @Covariant(1)
  interface SecondCovariant<X extends @Nullable Object, Y extends @Nullable Object> {}

  static <A extends @Nullable Object> FirstCovariant<A, A> mkFirst(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> SecondCovariant<A, A> mkSecond(Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void nullableTarget(
      Box<@Nullable U> nullableU, @NonNull U nn) {
    FirstCovariant<@Nullable U, @Nullable U> first = id(mkFirst(nullableU, nn));
    SecondCovariant<@Nullable U, @Nullable U> second = id(mkSecond(nullableU, nn));
  }
}
