import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, inference must choose the qualifier of a type argument that is an
// array's component type to match the array that the result flows to, also when the type argument
// is a type variable U.
public class InferInvariantArrayTypeVariable {
  static <T extends @Nullable Object> T[] arrOf(T t) {
    throw new RuntimeException();
  }

  static <B extends @Nullable Object> List<B[]> listArrOf(B b) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static <U extends @Nullable Object> void test(
      U u,
      @NonNull U nn,
      @Nullable U nble,
      List<@Nullable U[]> nullableArrs,
      List<@NonNull U[]> nonNullArrs) {
    // T = @Nullable U.
    @Nullable U[] a1 = arrOf(nn);
    @Nullable U[] a2 = arrOf(u);
    @NonNull U[] a3 = arrOf(nn);
    U[] a4 = arrOf(u);
    // :: error: (assignment) :: error: (type.arguments.not.inferred)
    @NonNull U[] a5 = arrOf(nble);
    between(listArrOf(nn), nullableArrs);
    between(listArrOf(nn), nonNullArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(nble), nonNullArrs);
  }
}
