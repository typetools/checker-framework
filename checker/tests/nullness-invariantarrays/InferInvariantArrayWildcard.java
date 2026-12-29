import java.util.List;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

// With -AinvariantArrays, the qualifiers of the upper bound of a wildcard within an array's
// component type are invariant, so inference must choose the qualifier of a type argument that is
// such a bound to match the array that the result flows to.
public class InferInvariantArrayWildcard {
  static <W extends @Nullable Object> List<? extends W>[] wildcardArrOf(W w) {
    throw new RuntimeException();
  }

  // The qualifier that must match is that of a wildcard bound within the component type.
  static void wildcardBound(@NonNull String s, @Nullable String ns) {
    List<? extends @Nullable String>[] a1 = wildcardArrOf(s);
    List<? extends @NonNull String>[] a2 = wildcardArrOf(s);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    List<? extends @NonNull String>[] a3 = wildcardArrOf(ns);
  }

  static <L extends @Nullable Object> List<? super @Nullable L>[] lowerArrOf(L l) {
    throw new RuntimeException();
  }

  static <K extends @Nullable Object> void lowerConcrete(Map<K, ? super @NonNull String>[] a) {}

  // The type hierarchy ignores the lower bounds of wildcards when it compares two types for
  // equality, so inference does not relate them.
  static void wildcardLowerBound(
      @Nullable String ns, Map<@NonNull String, ? super @Nullable String>[] nullables) {
    List<? super @NonNull String>[] a1 = lowerArrOf(ns);
    List<? super @Nullable String>[] a2 = lowerArrOf(ns);
    lowerConcrete(nullables);
  }

  @Covariant(0)
  interface Cov<E extends @Nullable Object> {}

  static <C extends @Nullable Object> Map<C, ? extends Cov<@NonNull String>>[] covArrOf(C c) {
    throw new RuntimeException();
  }

  // The type hierarchy compares the erasures of the upper bounds of wildcards, so it ignores the
  // type arguments of those bounds, and so does inference.
  static void wildcardBoundTypeArgument() {
    Map<String, ? extends Cov<@Nullable String>>[] a1 = covArrOf("x");
  }

  interface Pair<A extends @Nullable Object, D extends @NonNull Object> {}

  static <F extends @Nullable Object> Pair<F, ? extends @NonNull Object>[] pairArrOf(F f) {
    throw new RuntimeException();
  }

  interface NullablePair<A extends @Nullable Object, D extends @Nullable Object> {}

  static <G extends @Nullable Object>
      NullablePair<G, ? extends @NonNull Object>[] nullablePairArrOf(G g) {
    throw new RuntimeException();
  }

  static <H extends @Nullable Object> void takePairs(Pair<String, ? extends H>[] a, H h) {}

  static <J extends @Nullable Object> void takeNullablePairs(
      NullablePair<String, ? extends J>[] a, J j) {}

  // The type hierarchy compares the captured upper bounds of wildcards.  Capture conversion
  // combines a wildcard's upper bound with the declared bound of the type parameter by greatest
  // lower bound, so inference compares those combinations.
  static void wildcardBoundDeclaredBound(
      Pair<String, ? extends @NonNull Object>[] pairs,
      NullablePair<String, ? extends @NonNull Object>[] nullablePairs,
      @Nullable Object o) {
    // Both captured upper bounds are @NonNull, because D's declared bound is @NonNull.
    Pair<String, ? extends @Nullable Object>[] a1 = pairArrOf("x");
    // The captured upper bounds differ, because D's declared bound is @Nullable.
    // :: error: (assignment)
    NullablePair<String, ? extends @Nullable Object>[] a2 = nullablePairArrOf("x");
    // H = @Nullable Object.  Both captured upper bounds are @NonNull.
    takePairs(pairs, o);
    // :: error: (type.arguments.not.inferred)
    takeNullablePairs(nullablePairs, o);
  }
}
