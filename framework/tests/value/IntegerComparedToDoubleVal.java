import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntVal;

// Tests the refinement of an expression with an integer annotation by a comparison whose other
// operand has a @DoubleVal annotation.
public class IntegerComparedToDoubleVal {

  void intValLessThanDoubleVal(@IntVal({0, 1}) int i, @DoubleVal(0.5) double d) {
    if (i < d) {
      @IntVal(0) int j = i;
      // :: error: (assignment)
      @IntVal(42) int x = i;
    } else {
      @IntVal(1) int j = i;
      // :: error: (assignment)
      @IntVal(42) int x = i;
    }
  }

  void integralFloatEqualToDoubleVal(@IntVal({-1, 1}) float x, @DoubleVal({0.5, 1.0}) double d) {
    if (x == d) {
      // `x` can be 1, so this branch is reachable.
      @IntVal(1) float one = x;
      // :: error: (assignment)
      @IntVal(42) float wrong = x;
    }
  }
}
