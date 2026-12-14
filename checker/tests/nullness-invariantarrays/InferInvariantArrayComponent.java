import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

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
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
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

  static <L extends @Nullable Object> List<? super L>[] lowerWildcardArrOf(L l) {
    throw new RuntimeException();
  }

  static class Pair<A extends @Nullable Object, B extends @Nullable Object> {}

  static <Q extends @Nullable Object> List<? extends Pair<@NonNull String, Q>>[] pairArrOf(Q q) {
    throw new RuntimeException();
  }

  // The type hierarchy compares two wildcard type arguments of array component types by the
  // erasures of their captures, which ignore lower bounds and qualifiers within upper bounds, so
  // inference does not require those to match.
  static void erasedWildcardBound(@Nullable String ns) {
    List<? super @NonNull String>[] a1 = lowerWildcardArrOf(ns);
    List<? extends Pair<@Nullable String, String>>[] a2 = pairArrOf("x");
  }

  // The argument's component type is a type variable without a primary annotation.  No U is valid:
  // U = E rejects `e`, and U = @Nullable E rejects `es`.
  static <E extends @Nullable Object> void typeVariable(E[] es, E e, @Nullable E ne) {
    sameComponent(es, e);
    // :: error: (type.arguments.not.inferred)
    sameComponent(es, ne);
  }
}
