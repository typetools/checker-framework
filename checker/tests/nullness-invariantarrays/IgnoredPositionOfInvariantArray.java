// A's instantiation ignores annotations, because its EQUAL bound comes from a use with an explicit
// annotation.  With -AinvariantArrays, the type hierarchy compares the component types of two
// arrays for equality.  So when inference compares `A[]` with an array of a different class, it
// must give the component type `A` the annotations of the other component type, not bottom
// annotations, which would not equal them.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IgnoredPositionOfInvariantArray {
  static class Box<T extends @Nullable Object> {}

  static class Parent<X extends @Nullable Object> {}

  static class Child<X extends @Nullable Object> extends Parent<X> {}

  static <A extends @Nullable Object> A[] mkArr(Box<@NonNull A> b) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void arrays(Box<@NonNull Child<@Nullable U>> b) {
    Parent<@Nullable U>[] r1 = id(mkArr(b));
    // A = @Nullable Child<@Nullable U>.
    @Nullable Parent<@Nullable U>[] r2 = id(mkArr(b));
  }
}
