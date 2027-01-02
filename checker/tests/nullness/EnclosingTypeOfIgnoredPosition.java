// Inferred inner class types whose enclosing types contain ignored positions.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class EnclosingTypeOfIgnoredPosition {
  static class Box<T extends @Nullable Object> {}

  static class Outer<A extends @Nullable Object> {
    class Inner<B extends @Nullable Object> {
      A getA() {
        throw new RuntimeException();
      }
    }
  }

  static <B extends @Nullable Object> Outer<@NonNull String>.Inner<B> nnOuter(Box<@NonNull B> b) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> Outer<@Nullable String>.Inner<B> nbleOuter(
      Box<@NonNull B> b) {
    throw new RuntimeException();
  }

  // The instantiation of A becomes @Nullable U because of `other`; that of B stays @NonNull U.
  static <A extends @Nullable Object, B extends @Nullable Object> Outer<A>.Inner<B> both(
      Box<@NonNull A> a, A other, Box<@NonNull B> b) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> S pick2(S a, S b) {
    return a;
  }

  static <S extends @Nullable Object> S id(S s) {
    return s;
  }

  static <U extends @Nullable Object> void test(
      Box<@NonNull String> nnString, Box<@NonNull U> nonNullU, @Nullable U nble) {
    // The type arguments of the enclosing types are invariant, so no instantiation of S is a
    // supertype of both arguments, as for `pick2` on `Box<@NonNull String>` and
    // `Box<@Nullable String>`.
    // :: error: (dereference.of.nullable) :: error: (type.arguments.not.inferred)
    pick2(nnOuter(nnString), nbleOuter(nnString)).getA().length();
    // :: error: (dereference.of.nullable) :: error: (type.arguments.not.inferred)
    pick2(nbleOuter(nnString), nnOuter(nnString)).getA().length();
    // :: error: (dereference.of.nullable)
    both(nonNullU, nble, nonNullU).getA().toString();
    // :: error: (dereference.of.nullable)
    id(both(nonNullU, nble, nonNullU)).getA().toString();
    // :: error: (dereference.of.nullable)
    id(id(both(nonNullU, nble, nonNullU))).getA().toString();
    // :: error: (dereference.of.nullable)
    pick2(both(nonNullU, nble, nonNullU), both(nonNullU, nble, nonNullU)).getA().toString();
  }
}
