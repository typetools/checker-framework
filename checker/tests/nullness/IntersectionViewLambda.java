// Inference chooses a bound through which to view an intersection type after it reduces the other
// constraints, including those that reducing a lambda creates for its returned expressions.

import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class IntersectionViewLambda {
  interface Holder<E extends @Nullable Object> {}

  interface NonNullHolder extends Holder<@NonNull String> {}

  interface NullableHolder extends Holder<@Nullable String> {}

  interface Function<T extends @Nullable Object, R extends @Nullable Object> {
    R apply(T t);
  }

  static <B extends @Nullable Object> void holderFirst(Holder<B> h, Function<String, B> f) {}

  static <B extends @Nullable Object> void lambdaFirst(Function<String, B> f, Holder<B> h) {}

  // The returned expression makes @Nullable String a lower bound of B, so only NullableHolder is
  // consistent with the lambda.
  static <H extends NonNullHolder & NullableHolder> void test(H h, @Nullable String value) {
    holderFirst(h, (String s) -> value);
    lambdaFirst((String s) -> value, h);
  }

  static <H extends NullableHolder & NonNullHolder> void testReversed(H h, @Nullable String value) {
    holderFirst(h, (String s) -> value);
    lambdaFirst((String s) -> value, h);
  }
}
