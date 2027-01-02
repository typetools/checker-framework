import java.util.List;
import java.util.Map;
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

  static <U extends @Nullable Object, T extends @Nullable U> T[] annotatedUpperBound(T t, U[] us) {
    throw new RuntimeException();
  }

  // T's upper bound is a use of U with a primary annotation, which determines the qualifier of that
  // use, so a lower qualifier bound of T implies nothing about U.  U = @NonNull String and
  // T = @Nullable String is a valid solution.
  static void annotatedUpperBoundUse(@Nullable String ns, @NonNull String[] us) {
    @Nullable String[] out = annotatedUpperBound(ns, us);
  }
}
