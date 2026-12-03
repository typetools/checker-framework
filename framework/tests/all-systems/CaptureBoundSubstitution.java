import java.util.function.Function;

// Inference resolves the capture variable for the wildcard in the result of `make` to a fresh type
// variable whose upper bound Cmp<A> mentions another variable, the one for T, which inference
// resolves at the same time.  Inference replaces each use of that variable in the bound by its
// instantiation,
// in both the annotated type and the Java type of the fresh type variable.
class CaptureBoundSubstitution {
  interface Cmp<T> {}

  static class Pair<A, B extends Cmp<A>> {}

  static <T> Pair<T, ?> make(T t) {
    throw new Error();
  }

  static <X, Y extends Cmp<X>> void apply(Pair<X, Y> p, Function<Y, Cmp<String>> f) {}

  static <X, Y extends Cmp<X>> Y first(Pair<X, Y> p, Function<Y, Cmp<String>> f) {
    throw new Error();
  }

  static <X, Y extends Cmp<X>> void accept(Pair<X, Y> p, Function<Y, Object> f) {}

  static void take(Cmp<String> c) {}

  void use(Pair<String, ?> ps, String s) {
    apply(make(s), y -> y);
    apply(ps, y -> y);
    first(make(s), y -> y);
    Cmp<String> c = first(make(s), y -> y);
    accept(
        make(s),
        y -> {
          take(y);
          return y;
        });
  }
}
