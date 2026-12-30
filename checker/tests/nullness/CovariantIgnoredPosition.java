// An ignored position corresponds to covariant type arguments of a supertype, so its annotation
// need only be below the annotations of those type arguments.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

public class CovariantIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  @Covariant({0, 1})
  interface CovariantPair<X extends @Nullable Object, Y extends @Nullable Object> {}

  abstract static class Repeat<A extends @Nullable Object> implements CovariantPair<A, A> {}

  static <B extends @Nullable Object> Repeat<B> mkRepeat(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> CovariantPair<B, B> mkPair(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void subclass(
      Box<@NonNull U> box, @NonNull U nn, @Nullable U nble) {
    CovariantPair<@Nullable U, @NonNull U> direct = mkRepeat(box, nn);
    CovariantPair<@Nullable U, @NonNull U> r1 = id(mkRepeat(box, nn));
    CovariantPair<@Nullable U, @Nullable U> r2 = id(mkRepeat(box, nble));
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    CovariantPair<@Nullable U, @NonNull U> r3 = id(mkRepeat(box, nble));
  }

  static <U extends @Nullable Object> void sameClass(
      Box<@NonNull U> box, @NonNull U nn, @Nullable U nble) {
    CovariantPair<@Nullable U, @NonNull U> r1 = id(mkPair(box, nn));
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    CovariantPair<@Nullable U, @NonNull U> r2 = id(mkPair(box, nble));
  }

  // The first type parameter is covariant and the second is invariant.
  @Covariant(0)
  interface FirstCovariant<X extends @Nullable Object, Y extends @Nullable Object> {}

  abstract static class RepeatFirst<A extends @Nullable Object> implements FirstCovariant<A, A> {}

  static <B extends @Nullable Object> List<RepeatFirst<B>> mkRepeatFirst(
      Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  // The type hierarchy does not compare a covariant type argument with the lower bound of a
  // wildcard, so `? super @Nullable U` does not conflict with the invariant `@NonNull U`.
  static <U extends @Nullable Object> void lowerBoundedWildcard(
      Box<@NonNull U> box, @NonNull U nn) {
    List<? extends FirstCovariant<@Nullable U, @NonNull U>> r1 = id(mkRepeatFirst(box, nn));
    List<? extends FirstCovariant<? super @Nullable U, @NonNull U>> r2 = id(mkRepeatFirst(box, nn));
  }
}
