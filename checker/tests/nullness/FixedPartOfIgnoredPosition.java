// The declaration of the supertype of the local class `Child` mixes a use of a type parameter, `X`,
// with a part that uses no type parameter of `Child` and so has annotations of its own, `@NonNull
// U`.  A's instantiation U ignores annotations, because its EQUAL bound comes from a use with an
// explicit annotation; it gets its annotations from `other`.  The ignored position, which is within
// the superclass type, corresponds to the `@NonNull U` of the declaration.

import java.util.ArrayList;
import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class FixedPartOfIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  static class Pair<P1 extends @Nullable Object, P2 extends @Nullable Object> {}

  static class Parent<X extends @Nullable Object> {}

  static class Sink<K extends @Nullable Object> {}

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <A extends @Nullable Object> Sink<Parent<? extends List<Pair<Integer, A>>>> mkList(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> Sink<Parent<? extends Pair<Integer, A>[]>> mkArray(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object>
      Sink<Parent<? extends List<? extends Pair<Integer, A>>>> mkExtends(
          Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  static <A extends @Nullable Object> Sink<Parent<List<? super Pair<Integer, A>>>> mkSuper(
      Box<@Nullable A> b, A other) {
    throw new RuntimeException();
  }

  // The class in the declaration, ArrayList, is a subclass of that of the wildcard's bound, List.
  static <U extends @Nullable Object> void subclassOfWildcardBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    class Child<X extends @Nullable Object> extends Parent<ArrayList<Pair<X, @NonNull U>>> {}
    Sink<? super Child<Integer>> r1 = id(mkList(nullableU, nn));
    // :: error: (type.arguments.not.inferred)
    Sink<? super Child<Integer>> r2 = id(mkList(nullableU, nble));
  }

  // The wildcard's bound is an array.
  static <U extends @Nullable Object> void arrayWildcardBound(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    class Child<X extends @Nullable Object> extends Parent<Pair<X, @NonNull U>[]> {}
    Sink<? super Child<Integer>> r1 = id(mkArray(nullableU, nn));
    // :: error: (type.arguments.not.inferred)
    Sink<? super Child<Integer>> r2 = id(mkArray(nullableU, nble));
  }

  // The declaration has a wildcard with an upper bound.
  static <U extends @Nullable Object> void extendsWildcardInDeclaration(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    class Child<X extends @Nullable Object> extends Parent<List<? extends Pair<X, @NonNull U>>> {}
    Sink<? super Child<Integer>> r1 = id(mkExtends(nullableU, nn));
    // :: error: (type.arguments.not.inferred)
    Sink<? super Child<Integer>> r2 = id(mkExtends(nullableU, nble));
  }

  // The declaration has a wildcard with a lower bound.
  static <U extends @Nullable Object> void superWildcardInDeclaration(
      Box<@Nullable U> nullableU, @NonNull U nn, @Nullable U nble) {
    class Child<X extends @Nullable Object> extends Parent<List<? super Pair<X, @NonNull U>>> {}
    Sink<? super Child<Integer>> r1 = id(mkSuper(nullableU, nn));
    // :: error: (type.arguments.not.inferred)
    Sink<? super Child<Integer>> r2 = id(mkSuper(nullableU, nble));
  }

  static <A extends @Nullable Object> Sink<Parent<? extends A>> mkUpper(
      Box<@NonNull A> b, A other) {
    throw new RuntimeException();
  }

  // The declaration has an array, whose primary annotation corresponds to that of the wildcard's
  // bound, which is a declared type.
  static void arrayBelowDeclaredWildcardBound(
      Box<@NonNull Object> nonNullObject, @Nullable Object nble) {
    class Child<X extends @Nullable Object> extends Parent<X @Nullable []> {}
    Sink<? super Child<Integer>> r1 = id(mkUpper(nonNullObject, nble));
  }
}
