import org.checkerframework.checker.index.qual.Positive;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// @Positive is an alias for an integer range annotation that states no upper bound; on a `long`,
// the range extends to Long.MAX_VALUE.  The greatest lower bound of that range and an incomparable
// annotation keeps the values that exceed Integer.MAX_VALUE.
public class IntGreatestLowerBoundFromPositive {

  void rangeAndRange(@Positive long x, @IntRange(from = -5, to = 5_000_000_000L) long y) {
    if (x == y) {
      @IntRange(from = 1, to = 5_000_000_000L) long a = x;
      // :: error: (assignment)
      @IntRange(from = 1, to = 4_999_999_999L) long b = x;
    }
  }

  void listAndRange(@IntVal({-1, 3_000_000_000L}) long x, @Positive long y) {
    if (x == y) {
      @IntVal(3_000_000_000L) long a = x;
      // :: error: (assignment)
      @IntVal(-1) long b = x;
    }
  }
}
