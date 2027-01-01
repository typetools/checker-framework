import org.checkerframework.checker.signedness.qual.Unsigned;
import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests an explicit cast of an integer to a floating-point type.
public class IntegerCastToFloatingPoint {

  // An annotation can write a negative value as the unsigned number with the same bits.  The cast
  // converts the run-time value.

  void castUnsignedByteValue(@Unsigned @IntVal(200) byte b) {
    @DoubleVal(-56) double d = (double) b;
    @DoubleVal(-56) float f = (float) b;
    // :: error: (assignment)
    @DoubleVal(200) double wrong = (double) b;
  }

  void castUnsignedShortValue(@Unsigned @IntVal(65000) short s) {
    @DoubleVal(-536) double d = (double) s;
    // :: error: (assignment)
    @DoubleVal(65000) double wrong = (double) s;
  }

  void castUnsignedIntRange(@Unsigned @IntRange(from = 4000000001L, to = 4000000100L) int i) {
    @IntRange(from = -294967295, to = -294967196) double d = (double) i;
    // :: error: (assignment)
    @IntRange(from = 4000000001L, to = 4000000100L) double wrong = (double) i;
  }

  void castUnsignedIntRangeToFloat(
      @Unsigned @IntRange(from = 4000000001L, to = 4000000100L) int i) {
    // (float) -294967295 is -294967296f.
    // :: error: (assignment)
    @IntRange(from = -294967295, to = -294967196) float wrong = (float) i;
    @IntRange(from = -294967296, to = -294967196) float f = (float) i;
  }

  void compareToNarrowingCastAfterRounding(
      @IntRange(from = 16777217, to = 16777300) int i, @IntRange(from = 0, to = 16777216) int j) {
    if (j == (double) (int) (float) i) {
      // If `i` is 16777217, then `(int) (float) i` is 16777216, so this branch is reachable.
      // :: error: (assignment)
      @IntVal(42) int k = j;
    }
  }
}
