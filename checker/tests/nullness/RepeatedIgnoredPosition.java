// An ignored position corresponds to two positions of a supertype, at least one of which is a type
// variable without an annotation.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class RepeatedIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  interface Pair<X extends @Nullable Object, Y extends @Nullable Object> {}

  static class Repeat<A extends @Nullable Object> implements Pair<A, A> {}

  static <B extends @Nullable Object> List<Repeat<B>> mkRepeat(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void unannotated(Box<@NonNull U> box, U u, @Nullable U nble) {
    List<? extends Pair<U, U>> r1 = id(mkRepeat(box, u));
    List<? extends Pair<? extends U, ? extends U>> r2 = id(mkRepeat(box, u));
    List<? extends Pair<? super U, ? super U>> r3 = id(mkRepeat(box, u));
    // :: error: (type.arguments.not.inferred)
    List<? extends Pair<U, U>> r4 = id(mkRepeat(box, nble));
  }

  static <U extends @Nullable Object> void mixed(Box<@NonNull U> box, U u, @NonNull U nn) {
    List<? extends Pair<U, ? extends @Nullable U>> r1 = id(mkRepeat(box, u));
    List<? extends Pair<? super @NonNull U, U>> r2 = id(mkRepeat(box, u));
    List<? extends Pair<? extends U, ? extends @NonNull U>> r3 = id(mkRepeat(box, nn));
    List<? extends Pair<? super U, ? super @NonNull U>> r4 = id(mkRepeat(box, u));
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    List<? extends Pair<U, @Nullable U>> r5 = id(mkRepeat(box, u));
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    List<? extends Pair<U, ? extends @NonNull U>> r6 = id(mkRepeat(box, nn));
  }

  static <B extends @Nullable Object> List<Repeat<List<? super List<? super B>>>> mkRepeatNested(
      Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  // Each lower bound reverses the direction of the comparison, so B must be below both `@NonNull U`
  // and `@Nullable U`, rather than equal to them.
  static <U extends @Nullable Object> void nestedLowerBounds(Box<@NonNull U> box, @NonNull U nn) {
    List<
            ? extends
                Pair<
                    ? extends List<? super List<? super @NonNull U>>,
                    ? extends List<? super List<? super @Nullable U>>>>
        r1 = id(mkRepeatNested(box, nn));
  }
}
