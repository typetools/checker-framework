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
}
