import org.checkerframework.checker.index.qual.GTENegativeOne;
import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A value that is greater than -1 is @NonNegative (at least 0), and a value that is greater than 0
// is @Positive (at least 1), only if it is integral: a floating-point value such as -0.5 is greater
// than -1 but is less than 0, and 0.5 is greater than 0 but is less than 1.
public class FloatingPointGreaterThan {

  void doubleGreaterThanGten1(double d, @GTENegativeOne int limit) {
    if (d > limit) {
      @GTENegativeOne double g = d;
      // :: error: (assignment)
      @NonNegative double n = d;
    }
  }

  void castDoubleGreaterThanGten1(double d, @GTENegativeOne int limit) {
    if ((double) d > limit) {
      // :: error: (assignment)
      @NonNegative double n = d;
    }
  }

  // If d is -0.5, limit is -1, and i is 0, then both comparisons hold.
  void castDoubleGreaterThanGten1ThenInt(double d, @GTENegativeOne int limit, int i) {
    if ((double) d > limit && i > d) {
      // :: error: (assignment)
      @Positive int p = i;
    }
  }

  void intGreaterThanGten1(int i, @GTENegativeOne int limit) {
    if (i > limit) {
      @NonNegative int n = i;
    }
  }

  void doubleGreaterThanNonNegative(double d, @NonNegative int limit) {
    if (d > limit) {
      @NonNegative double n = d;
      // :: error: (assignment)
      @Positive double p = d;
    }
  }

  void castDoubleGreaterThanNonNegative(double d, @NonNegative int limit) {
    if ((double) d > limit) {
      // :: error: (assignment)
      @Positive double p = d;
    }
  }

  void intGreaterThanNonNegative(int i, @NonNegative int limit) {
    if (i > limit) {
      @Positive int p = i;
    }
  }

  // A value that is greater than a value that is at least 1 is at least 1.
  void doubleGreaterThanPositive(double d, @Positive int limit) {
    if (d > limit) {
      @Positive double p = d;
    }
  }

  void doubleNotEqualNegativeOne(@GTENegativeOne double d) {
    if (d != -1) {
      // :: error: (assignment)
      @NonNegative double n = d;
    }
  }

  void intNotEqualNegativeOne(@GTENegativeOne int i) {
    if (i != -1) {
      @NonNegative int n = i;
    }
  }

  // The integral value that is widened and assigned to a floating-point variable gets the integral
  // refinement, and the floating-point variable gets the floating-point refinement.
  void assignWidenedIntGreaterThanZero(int i) {
    double d;
    if ((d = i) > 0) {
      @Positive int p = i;
      @NonNegative double n = d;
      // :: error: (assignment)
      @Positive double q = d;
    }
  }

  void assignWidenedIntGreaterThanNegativeOne(int i) {
    double d;
    if ((d = i) > -1) {
      @NonNegative int n = i;
      @GTENegativeOne double g = d;
      // :: error: (assignment)
      @NonNegative double m = d;
    }
  }

  void assignWidenedIntNotEqualNegativeOne(@GTENegativeOne int i) {
    double d;
    if ((d = i) != -1) {
      @NonNegative int n = i;
      // :: error: (assignment)
      @NonNegative double m = d;
    }
  }
}
