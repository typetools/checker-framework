import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A value that is greater than -1 is @NonNegative (at least 0) only if it is integral:  a
// floating-point value such as -0.5 is greater than -1 but is less than 0.  The Lower Bound Checker
// does not permit its qualifiers on a floating-point type, so each test observes the refinement of
// a floating-point value d through an integral value j that is compared to it:  j > d implies that
// j is @NonNegative if d is @GTENegativeOne, and @Positive if d is @NonNegative.
public class FloatingPointGreaterThan {

  // If d is -0.5, limit is -1, and j is 0, then both comparisons hold.
  void doubleGreaterThanGten1(double d, @GTENegativeOne int limit, int j) {
    if (d > limit && j > d) {
      @NonNegative int n = j;
      // :: error: (assignment)
      @Positive int p = j;
    }
  }

  void intGreaterThanGten1(int i, @GTENegativeOne int limit, int j) {
    if (i > limit && j > i) {
      @NonNegative int n = i;
      @Positive int p = j;
    }
  }

  // The integral value that is widened and assigned to a floating-point variable gets the integral
  // refinement, and the floating-point variable gets the floating-point refinement.
  void assignWidenedIntGreaterThanGten1(int i, int j) {
    double d;
    if ((d = i) > -1 && j > d) {
      @NonNegative int n = i;
      @NonNegative int m = j;
    }
  }

  void assignWidenedIntGreaterThanNonNegative(int i, @NonNegative int limit) {
    double d;
    if ((d = i) > limit) {
      @Positive int p = i;
    }
  }
}
