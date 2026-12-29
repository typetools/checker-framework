import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that implicitly converting an integer to a floating-point type rounds its annotation.
public class IntegerRoundedByConversion {

  // Every value of `n` converts to the double 2^62 + 2^10, but to the float 2^62.
  void longRange(@IntRange(from = 0x4000000000000400L, to = 0x400000000000040aL) long n) {
    @DoubleVal(0x1.0000000000001p62) double d = n;
    @DoubleVal(0x1p62) float f = n;
    // :: error: (assignment)
    @DoubleVal(0x1.0000000000001p62) float wrong = n;
  }

  void longValue(@IntVal(0x4000000000000400L) long n) {
    @DoubleVal(0x1.0000000000001p62) double d = n;
    @DoubleVal(0x1p62) float f = n;
    // :: error: (assignment)
    @DoubleVal(0x1.0000000000001p62) float wrong = n;
  }

  void intValue(@IntVal(16777217) int i) {
    @IntVal(16777217) double d = i;
    @IntVal(16777216) float f = i;
    // :: error: (assignment)
    @IntVal(16777217) float wrong = i;
  }

  void wideIntRange(@IntRange(from = 16777217, to = 16777300) int i) {
    @IntRange(from = 16777217, to = 16777300) double d = i;
    @IntRange(from = 16777216, to = 16777300) float f = i;
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float wrong = i;
  }

  // This assignment converts no value, so it rounds no range.
  void copy(@IntRange(from = 0) double d) {
    double e = d;
    @IntRange(from = 0) double g = e;
  }
}
