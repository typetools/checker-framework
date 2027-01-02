// A's instantiation ignores annotations, because its EQUAL bound comes from a use with an explicit
// annotation; it gets its annotations from `other`.  The ignored positions are compared with the
// positions of a subtype of another class: the component type of an array, or the upper bound of
// a type variable.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IgnoredPositionOfSuperclass {
  static class Box<T extends @Nullable Object> {}

  static class Parent<X extends @Nullable Object> {}

  static class Child<X extends @Nullable Object> extends Parent<X> {}

  static <A extends @Nullable Object> Child<A>[] mkArr(Box<@NonNull A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> Child<A> mk(Box<@NonNull A> b, A other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <A extends @Nullable Object, S extends Parent<A>> void take(
      Box<@NonNull A> b, A other, S s) {}

  static <U extends @Nullable Object> void arrays(Box<@NonNull U> nonNullU, @Nullable U nble) {
    Parent<@Nullable U>[] r1 = id(mkArr(nonNullU, nble));
    // :: error: (type.arguments.not.inferred)
    Parent<@NonNull U>[] r2 = id(mkArr(nonNullU, nble));
    Parent<@Nullable U> r3 = id(mk(nonNullU, nble));
  }

  static <U extends @Nullable Object, V extends Child<@Nullable U>> void typeVariables(
      Box<@NonNull U> nonNullU, @Nullable U nble, @NonNull U nn, V v, Child<@Nullable U> c) {
    take(nonNullU, nble, v);
    // :: error: (type.argument)
    take(nonNullU, nn, v);
    take(nonNullU, nble, c);
  }
}
