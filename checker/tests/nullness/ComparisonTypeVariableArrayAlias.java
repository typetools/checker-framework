import org.checkerframework.checker.nullness.qual.Nullable;
import org.checkerframework.dataflow.qual.SideEffectFree;

// A `Number[]` and a `T[]`, where `T extends Comparable<T>`, might be the same `Integer[]`, so a
// write to an element of one might change the same element of the other.
public class ComparisonTypeVariableArrayAlias {

  @SideEffectFree
  static Object keep(@Nullable Object ignored, Object witness) {
    return witness;
  }

  static <T extends Comparable<T>> void typeVariableArray(
      @Nullable Number[] a, @Nullable T[] b, Object witness) {
    if (a[0] == keep(b[0] = null, witness)) {
      // :: error: [dereference.of.nullable]
      a[0].toString();
    }
  }

  // Distinct constant indices denote distinct elements.
  static <T extends Comparable<T>> void typeVariableArrayDistinctIndex(
      @Nullable Number[] a, @Nullable T[] b, Object witness) {
    if (a[0] == keep(b[1] = null, witness)) {
      a[0].toString();
    }
  }
}
