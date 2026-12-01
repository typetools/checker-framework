import org.checkerframework.checker.index.qual.NonNegative;
import org.checkerframework.checker.index.qual.Positive;

// A non-negative value that is not equal to 0 is @Positive (at least 1) only if it is integral: a
// floating-point value such as 0.5 is non-negative and non-zero but is less than 1.
public class FloatingPointNotEqualZero {

  void doubleNotEqualZero(@NonNegative double d) {
    if (d != 0) {
      // :: error: (assignment)
      @Positive double p = d;
    }
  }

  void doubleEqualZero(@NonNegative double d) {
    if (d == 0) {
    } else {
      // :: error: (assignment)
      @Positive double p = d;
    }
  }

  void floatNotEqualZero(@NonNegative float f) {
    if (f != 0) {
      // :: error: (assignment)
      @Positive float p = f;
    }
  }

  void castDoubleNotEqualZero(@NonNegative double d) {
    if ((double) d != 0) {
      // :: error: (assignment)
      @Positive double p = d;
    }
  }

  void intNotEqualZero(@NonNegative int i) {
    if (i != 0) {
      @Positive int p = i;
    }
  }
}
