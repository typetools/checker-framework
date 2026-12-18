import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A value that is at least -1 and is not equal to -1 is @NonNegative (at least 0) only if it is
// integral:  a floating-point value such as -0.5 is at least -1, is not equal to -1, and is less
// than 0.  The Lower Bound Checker does not permit its qualifiers on a floating-point type, so each
// test observes the refinement of a floating-point value d through an integral value j that is
// compared to it:  j > d implies that j is @NonNegative if d is @GTENegativeOne, and @Positive if
// d is @NonNegative.
public class FloatingPointNotEqual {

  // If d is -0.5, limit is -1, and j is 0, then all three comparisons hold.
  void doubleNotEqualNegativeOne(double d, @GTENegativeOne int limit, int j) {
    if (d >= limit && d != -1 && j > d) {
      @NonNegative int n = j;
      // :: error: (assignment)
      @Positive int p = j;
    }
  }

  void intNotEqualNegativeOne(@GTENegativeOne int i) {
    if (i != -1) {
      @NonNegative int n = i;
    }
  }

  void intNotEqualZero(@NonNegative int i) {
    if (i != 0) {
      @Positive int p = i;
    }
  }

  // The integral value that is widened and assigned to a floating-point variable gets the integral
  // refinement.
  void assignWidenedIntNotEqualNegativeOne(@GTENegativeOne int i) {
    double d;
    if ((d = i) != -1) {
      @NonNegative int n = i;
    }
  }

  void assignWidenedIntNotEqualZero(@NonNegative int i) {
    double d;
    if ((d = i) != 0) {
      @Positive int p = i;
    }
  }
}
