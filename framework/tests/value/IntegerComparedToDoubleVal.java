import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests the refinement of an expression by a comparison of an operand that has an integer
// annotation
// with an operand that has a @DoubleVal annotation.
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

  // The comparison restricts `i` to a range that has too many values to enumerate.
  void doubleValIntComparedToRange(
      @DoubleVal({0.0, 0.5, 100.0}) int i, @IntRange(from = 0, to = 200) int j) {
    if (i <= j) {
      @IntVal({0, 100}) int k = i;
      // :: error: (assignment)
      @IntVal(0) int x = i;
      // :: error: (assignment)
      @IntVal(100) int y = i;
    }
  }

  // `-0.0 == 0` is true, so `i` can be 0.
  void negativeZeroIntComparedToRange(
      @DoubleVal({-0.0, 5.0}) int i, @IntRange(from = 0, to = 3) int j) {
    if (i <= j) {
      // :: error: (assignment)
      @IntVal(42) int x = i;
    }
  }

  // 9007199254740992 is 2^53.  Both it and 9007199254740993 convert to 9007199254740992.0.  Each
  // integer from 9007199254740995 to 9007199254740997 converts to 9007199254740996.0.
  void largeDoubleValLongComparedToRange(
      @DoubleVal({0.0, 9007199254740992.0, 9007199254740996.0}) long i,
      @IntRange(from = 0, to = 9007199254740996L) long j) {
    if (i <= j) {
      @IntVal({0, 9007199254740992L, 9007199254740993L, 9007199254740995L, 9007199254740996L}) long k = i;
      // :: error: (assignment)
      @IntVal({0, 9007199254740992L, 9007199254740996L}) long x = i;
    }
  }
}
