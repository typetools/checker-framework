import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// @Positive is an alias for an integer range annotation that states no upper bound.  In the
// greatest lower bound of that annotation and an incomparable annotation, the range extends to
// Long.MAX_VALUE, so the GLB keeps the values that exceed Integer.MAX_VALUE.  Capture conversion
// takes the GLB of a wildcard's bound and a type parameter's bound, without first converting
// @Positive to an @IntRange annotation as dataflow analysis does.
public class IntGreatestLowerBoundFromPositive {

  static class RangeBox<T extends @IntRange(from = -5, to = 5_000_000_000L) Long> {
    T get() {
      throw new Error();
    }
  }

  void rangeAndRange(RangeBox<? extends @Positive Long> box) {
    Long x = box.get();
    @IntRange(from = 1, to = 5_000_000_000L) Long a = x;
    // :: error: (assignment)
    @IntRange(from = 1, to = 4_999_999_999L) Long b = x;
  }

  static class ListBox<T extends @IntVal({-1, 3_000_000_000L}) Long> {
    T get() {
      throw new Error();
    }
  }

  void listAndRange(ListBox<? extends @Positive Long> box) {
    Long x = box.get();
    @IntVal(3_000_000_000L) Long a = x;
    // :: error: (assignment)
    @IntVal(-1) Long b = x;
  }
}
