import org.checkerframework.checker.index.qual.LTEqLengthOf;

// A non-strict floating-point comparison might hold only because it rounds an integral operand.
// If `i` is 16777217 and `a.length` is 16777216, then `(f = i) <= a.length` is true, because both
// operands round to 16777216.0f, but `i` is greater than `a.length`.
public class FloatingPointUpperBoundRounding {

  void lessThanOrEqualFloat(int[] a, int i) {
    float f;
    if ((f = i) <= a.length) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  void greaterThanOrEqualFloat(int[] a, int i) {
    float f;
    if (a.length >= (f = i)) {
      // :: error: (assignment)
      @LTEqLengthOf("a") int j = i;
    }
  }

  void lessThanOrEqualInt(int[] a, int i) {
    int k;
    if ((k = i) <= a.length) {
      @LTEqLengthOf("a") int j = i;
    }
  }
}
