import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, a subtype check of two arrays compares their component types for
// equality, even if the component types have different Java types.  Unlike the instantiation of B
// in IgnoredArrayComponent.java, the instantiation of B here, String, does not ignore annotations:
// it takes its annotations from `other`.  The complementary bound B[] <: X[] of S, where X[] is the
// element type of the second argument, has component types String and Object, so it holds exactly
// when B and X have the same annotations.  If they differ, no instantiation of S exists.
public class IgnoredArrayComponentDifferentType {
  static class Box<T extends @Nullable Object> {}

  static <B extends @Nullable Object> List<B[]> listArrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static void test(
      Box<@NonNull String> nonNullString,
      @NonNull String nn,
      @Nullable String nble,
      List<@Nullable Object[]> nullableArrs,
      List<@NonNull Object[]> nonNullArrs) {
    between(listArrOf(nonNullString, nble), nullableArrs);
    between(listArrOf(nonNullString, nn), nonNullArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(nonNullString, nn), nullableArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(nonNullString, nble), nonNullArrs);
  }
}
