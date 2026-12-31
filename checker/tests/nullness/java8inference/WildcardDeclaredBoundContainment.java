// Test case for the containment constraints `? super S' <= ? extends T'` and `? <= ? extends T'`.
// The nullness of the wildcard on the left is that of the declared bound of the corresponding type
// parameter.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class WildcardDeclaredBoundContainment {

  static class NullableBox<N extends @Nullable Number> {}

  static class NonNullBox<N extends @NonNull Number> {}

  static class Pair<A extends @Nullable Object, B extends A> {}

  static <T extends Number> List<NullableBox<? super T>> superNullable(T t) {
    throw new AssertionError();
  }

  static <T extends Number> List<NonNullBox<? super T>> superNonNull(T t) {
    throw new AssertionError();
  }

  static <X extends @Nullable Object> List<Pair<X, ?>> listOfPair(X x) {
    throw new AssertionError();
  }

  static void nullableDeclaredBound(Integer i) {
    List<? extends NullableBox<? extends @Nullable Number>> ok = superNullable(i);
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    List<? extends NullableBox<? extends @NonNull Number>> bad = superNullable(i);
  }

  static void nonNullDeclaredBound(Integer i) {
    List<? extends NonNullBox<? extends @Nullable Number>> ok1 = superNonNull(i);
    List<? extends NonNullBox<? extends @NonNull Number>> ok2 = superNonNull(i);
  }

  static void dependentDeclaredBound(String s, @Nullable String nble) {
    List<? extends Pair<String, ? extends @NonNull Object>> ok1 = listOfPair(s);
    List<? extends Pair<@Nullable String, ? extends @Nullable Object>> ok2 = listOfPair(nble);
    // :: error: [assignment] :: error: [type.arguments.not.inferred]
    List<? extends Pair<@Nullable String, ? extends @NonNull Object>> bad = listOfPair(nble);
  }
}
