import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// With -AinvariantArrays, a subtype check of two arrays whose component types have the same Java
// type compares the component types for equality.  B = U comes from a use with an explicit
// annotation, so the instantiation of B ignores annotations, and it is the component type of B[].
// B's annotations come from `other`:  the instantiation of B is a supertype of the type of
// `other`.  The complementary bound B[] <: X[] of S, where X[] is the element type of the second
// argument, holds when B and X have the same annotations, so no instantiation of S exists only when
// `other` is @Nullable and X is @NonNull.
public class IgnoredArrayComponent {
  static class Box<T extends @Nullable Object> {}

  static <B extends @Nullable Object> List<B[]> listArrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU,
      @NonNull U nn,
      @Nullable U nble,
      List<@Nullable U[]> nullableArrs,
      List<@NonNull U[]> nonNullArrs) {
    between(listArrOf(nonNullU, nble), nullableArrs);
    between(listArrOf(nonNullU, nn), nonNullArrs);
    // B = @Nullable U.
    between(listArrOf(nonNullU, nn), nullableArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(nonNullU, nble), nonNullArrs);
  }

  // The same, with B as the component type of a component type.

  static <B extends @Nullable Object> List<B[][]> listArrArrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <U extends @Nullable Object> void test2(
      Box<@NonNull U> nonNullU,
      @NonNull U nn,
      @Nullable U nble,
      List<@Nullable U[][]> nullableArrs,
      List<@NonNull U[][]> nonNullArrs) {
    between(listArrArrOf(nonNullU, nble), nullableArrs);
    between(listArrArrOf(nonNullU, nn), nonNullArrs);
    // B = @Nullable U.
    between(listArrArrOf(nonNullU, nn), nullableArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrArrOf(nonNullU, nble), nonNullArrs);
  }
}
