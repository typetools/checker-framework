// The least upper bound of two types, where a type argument of one is `X` and the corresponding
// type argument of the other is `? super X`.  The least upper bound of `List<? super List<X>>` and
// `List<? super List<? super X>>` is `List<? super List<X>>`, whose qualifier on `X` comes from the
// `super` bound of `? super X`, not from its `extends` bound, which is `@Nullable Object`.

import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

public class LubSuperWildcardTypeArgument {

  static <T> T pick(T a, T b) {
    return a;
  }

  void conditional(
      boolean b, List<List<? super List<String>>> x, List<List<? super List<? super String>>> y) {
    Object o1 = b ? x : y;
    Object o2 = b ? y : x;
    List<? extends List<? super List<@NonNull String>>> l1 = b ? x : y;
    // :: error: [assignment]
    List<? extends List<? super List<@Nullable String>>> l2 = b ? x : y;
  }

  void inference(List<List<? super List<String>>> x, List<List<? super List<? super String>>> y) {
    Object o1 = pick(x, y);
    Object o2 = pick(y, x);
  }
}
