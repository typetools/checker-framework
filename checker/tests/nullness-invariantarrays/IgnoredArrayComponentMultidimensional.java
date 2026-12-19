import java.util.List;
import org.checkerframework.checker.nullness.qual.NonNull;
import org.checkerframework.checker.nullness.qual.Nullable;

// Like IgnoredArrayComponent, but with two-dimensional arrays:  the use of B is the component type
// of the component type of B[][], so the qualifier bounds of B come from the innermost component
// types.
public class IgnoredArrayComponentMultidimensional {
  static class Box<T extends @Nullable Object> {}

  static <B extends @Nullable Object> List<B[][]> listArrOf(Box<@NonNull B> b, B other) {
    throw new RuntimeException();
  }

  static <S extends @Nullable Object> void between(List<? extends S> a, List<? super S> b) {}

  static <U extends @Nullable Object> void test(
      Box<@NonNull U> nonNullU,
      @NonNull U nn,
      @Nullable U nble,
      List<@Nullable U[][]> nullableArrs,
      List<@NonNull U[][]> nonNullArrs) {
    between(listArrOf(nonNullU, nble), nullableArrs);
    between(listArrOf(nonNullU, nn), nonNullArrs);
    // B = @Nullable U.
    between(listArrOf(nonNullU, nn), nullableArrs);
    // :: error: (type.arguments.not.inferred)
    between(listArrOf(nonNullU, nble), nonNullArrs);
  }
}
