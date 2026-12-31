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

  static <T extends @Nullable Object> List<T> sameElement(List<T> l, List<? super List<T>> s) {
    return l;
  }

  // The type argument of the least upper bound is the captured type variable for `? super String`.
  // The qualifier on its upper bound is that of the `extends` bound of `? super String`, which is
  // `@Nullable Object`.
  void capturedTypeVariable(
      boolean b,
      List<? super String> x,
      List<? super List<? super String>> y1,
      List<? super List<? super String>> y2) {
    sameElement(x, b ? y1 : y2);
  }

  interface Box<N extends Number> {
    List<N> list();
  }

  static <T> List<List<? super List<T>>> consumers(List<T> l) {
    throw new Error();
  }

  // The type argument of the least upper bound is a captured type variable whose upper bound is
  // `Number`, but the `extends` bound of `? super Integer` is `Object`.
  void capturedTypeVariableWithBound(
      boolean b, Box<? super Integer> x, List<List<? super List<? super Integer>>> y) {
    int i = (b ? consumers(x.list()) : y).size();
  }

  interface BoxWithTypeVariableBound<A extends @Nullable Object, N extends A> {
    List<N> list();
  }

  static <T extends @Nullable Object> List<List<? super List<T>>> nullableConsumers(List<T> l) {
    throw new Error();
  }

  // The type argument of the least upper bound is a captured type variable whose upper bound is the
  // type variable `T`, but the `extends` bound of `? super U` is `Object`.
  <T extends @Nullable Object, U extends T> void capturedTypeVariableWithTypeVariableBound(
      boolean b,
      BoxWithTypeVariableBound<T, ? super U> x,
      List<? super List<? super U>> y1,
      List<? super List<? super U>> y2,
      List<List<? super List<? super U>>> y3) {
    sameElement(x.list(), b ? y1 : y2);
    int i = (b ? nullableConsumers(x.list()) : y3).size();
  }
}
