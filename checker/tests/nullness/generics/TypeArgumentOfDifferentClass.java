// Tests a comparison of the type arguments of two types of different classes, `Super` and its
// subclass `Sub`.  The type arguments of `Sub` do not correspond by position to those of `Super`.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public abstract class TypeArgumentOfDifferentClass {

  static class Super<X extends @Nullable Object> {}

  static class Sub<Y extends @Nullable Object, Z extends @Nullable Object> extends Super<Z> {}

  static class Holder<G> {}

  static class Pair<C extends Holder<D>, D extends Sub<@Nullable String, @NonNull Integer>> {}

  // The supertype of Sub<@Nullable String, @NonNull Integer> is Super<@NonNull Integer>.

  abstract <A extends Holder<B>, B extends Super<@NonNull Integer>> Pair<A, ?> sameArgument();

  abstract <A extends Holder<B>, B extends Super<@Nullable Integer>>
      // :: error: [type.argument]
      Pair<A, ?> differentArgument();
}
