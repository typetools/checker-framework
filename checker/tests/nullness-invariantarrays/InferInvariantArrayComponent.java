import java.util.List;
import java.util.Map;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.framework.qual.Covariant;

// With -AinvariantArrays, the qualifiers of an array's component type are invariant, so inference
// must choose the qualifier of a type argument that is an array's component type to match the
// array that the result flows to.
public class InferInvariantArrayComponent {
  static <T extends @Nullable Object> T[] arrOf(T t) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> List<B[]> listArrOf(B b) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static <N extends @Nullable Object> @Nullable N[] nullableArrOf(N n) {
    throw new RuntimeException();
  }

  static <P extends @Nullable Object> @NonNull P[] nonNullArrOf(P p) {
    throw new RuntimeException();
  }

  static <M extends @Nullable Object> M[][] arr2Of(M m) {
    throw new RuntimeException();
  }

  static <W extends @Nullable Object> List<? extends W>[] wildcardArrOf(W w) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void sameComponent(U[] a, U b) {}

  static void test(
      @NonNull String s,
      @Nullable String ns,
      List<@Nullable Object[]> nullableArrs,
      List<@NonNull Object[]> nonNullArrs) {
    // T = @Nullable String.
    @Nullable Object[] a1 = arrOf(s);
    // T = @NonNull String.
    @NonNull Object[] a2 = arrOf(s);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull Object[] a3 = arrOf(ns);
    between(listArrOf(s), nullableArrs);
    between(listArrOf(s), nonNullArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(ns), nonNullArrs);
  }

  // The component type of the result is a use of a variable that has a primary annotation.
  static void primaryAnnotation(@NonNull String s) {
    @Nullable String[] a1 = nullableArrOf(s);
    // Inference ignores the primary annotation of the use, so inference succeeds.
    // :: error: (assignment)
    @NonNull String[] a2 = nullableArrOf(s);
    @NonNull String[] a3 = nonNullArrOf(s);
    // Inference ignores the primary annotation of the use, so inference succeeds.
    // :: error: (assignment)
    @Nullable String[] a4 = nonNullArrOf(s);
  }

  // The array component type is itself an array type.
  static void multidimensional(@NonNull String s, @Nullable String ns) {
    @Nullable String[][] a1 = arr2Of(s);
    @NonNull String[][] a2 = arr2Of(s);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull String[][] a3 = arr2Of(ns);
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

  static <V extends @Nullable Object> Map<@Nullable String, V>[] mapArrOf(V v) {
    throw new RuntimeException();
  }

  // The qualifiers that differ are those of a type argument that contains no inference variable, so
  // inference succeeds and the type-checker reports the mismatch.
  static void concreteTypeArgument() {
    Map<@Nullable String, String>[] a1 = mapArrOf("x");
    // :: error: (assignment)
    Map<@NonNull String, String>[] a2 = mapArrOf("x");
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

  // The argument's component type is a type variable without a primary annotation.  No U is valid:
  // U = E rejects `e`, and U = @Nullable E rejects `es`.
  static <E extends @Nullable Object> void typeVariable(E[] es, E e, @Nullable E ne) {
    sameComponent(es, e);
    // :: error: (type.arguments.not.inferred)
    sameComponent(es, ne);
  }

  // The variable is the component type of the supertype.
  static void variableInSupertype(@NonNull String[] arr, @NonNull String s, @Nullable String ns) {
    sameComponent(arr, s);
    // :: error: (type.arguments.not.inferred)
    sameComponent(arr, ns);
  }

  static <Q extends @Nullable Object> void nullableLists(@Nullable List<Q>[] a, Q q) {}

  static <Q extends @Nullable Object> void nonNullLists(@NonNull List<Q>[] a, Q q) {}

  static <K extends @Nullable Object> void nullableValues(Map<K, @Nullable String>[] a) {}

  // The qualifiers that differ are not those of an inference variable.  Inference succeeds, so the
  // type-checker reports the mismatch and also checks the other arguments.
  static void concreteQualifiers(
      @NonNull List<String>[] arr,
      @Nullable List<String>[] narr,
      Map<String, @NonNull String>[] maps,
      @Nullable Object o) {
    // :: error: (argument)
    nullableLists(arr, "x");
    // :: error: (argument)
    nullableValues(maps);
    // :: error: (argument) :: error: (dereference.of.nullable)
    nullableLists(arr, o.toString());
    // :: error: (argument)
    nonNullLists(narr, "x");
  }
}
