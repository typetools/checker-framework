import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A comparison of a floating-point value with an integer does not imply an integral bound for the
// floating-point value.  The Lower Bound Checker does not permit annotations on floating-point
// types, so most of these tests observe the bound of a floating-point variable through a cast to
// `int`, whose bound the Lower Bound Checker takes from the Constant Value Checker.
public class FloatingPointComparisonLowerBound {

  // For a floating-point value d, `d > 0` does not imply `d >= 1`:  d might be 0.5.
  void doubleGreaterThanNonNegative(double d, @NonNegative int limit) {
    if (d > limit) {
      // :: error: (assignment)
      @Positive int pos = (int) d;
    }
  }

  void floatGreaterThanNonNegative(float f, @NonNegative int limit) {
    if (f > limit) {
      // :: error: (assignment)
      @Positive int pos = (int) f;
    }
  }

  void nonNegativeLessThanDouble(double d, @NonNegative int limit) {
    if (limit < d) {
      // :: error: (assignment)
      @Positive int pos = (int) d;
    }
  }

  // For a floating-point value d, `d >= 0 && d != 0` does not imply `d >= 1`:  d might be 0.5.
  void doubleNotEqualToZero(double d, @NonNegative int limit) {
    if (d >= limit && d != 0) {
      // :: error: (assignment)
      @Positive int pos = (int) d;
    }
  }

  // If `d` is 0.5, then `d - 1` is -0.5, so `i` might be 0.
  void doubleMinusConstant(double d, int i) {
    if (d > 0) {
      if (i > d - 1) {
        // :: error: (assignment)
        @Positive int pos = i;
      }
    }
  }

  void intMinusConstant(int n, int i) {
    if (n > 0) {
      if (i > n - 1) {
        @Positive int pos = i;
      }
    }
  }

  void intGreaterThanNonNegative(int i, @NonNegative int limit) {
    if (i > limit) {
      @Positive int pos = i;
    }
  }

  void intGreaterThanGTENegativeOne(int i, @GTENegativeOne int limit) {
    if (i > limit) {
      @NonNegative int nn = i;
    }
  }

  void intNotEqualToZero(int i, @NonNegative int limit) {
    if (i >= limit && i != 0) {
      @Positive int pos = i;
    }
  }
}
