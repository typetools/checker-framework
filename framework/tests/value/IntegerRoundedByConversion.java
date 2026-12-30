import org.checkerframework.checker.signedness.qual.Unsigned;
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

  // An annotation can write a negative value as the unsigned number with the same bits.  The
  // conversion converts the run-time value.

  void unsignedIntValue(@Unsigned @IntVal(4000000001L) int i) {
    // The run-time value of `i` is -294967295, which converts to -294967296f.
    @IntVal(-294967296) float f = i;
    @IntVal(-294967295) double d = i;
    // :: error: (assignment)
    @IntVal(4000000000L) float wrongFloat = i;
    // :: error: (assignment)
    @IntVal(4000000001L) double wrongDouble = i;
    // The conversion does not change the annotation of `i`.
    @IntVal(4000000001L) int same = i;
  }

  void unsignedByteValue(@Unsigned @IntVal({5, 200}) byte b) {
    @IntVal({5, -56}) float f = b;
    // :: error: (assignment)
    @IntVal({5, 200}) float wrong = b;
  }

  void unsignedIntRange(@Unsigned @IntRange(from = 4000000001L, to = 4000000100L) int i) {
    @IntRange(from = -294967296, to = -294967196) float f = i;
    // :: error: (assignment)
    @IntRange(from = 4000000000L, to = 4000000100L) float wrong = i;
  }

  // The run-time value of `b` is in [100, 127] or in [-128, -56].
  void partlyUnsignedByteRange(@Unsigned @IntRange(from = 100, to = 200) byte b) {
    @IntRange(from = -128, to = 127) float f = b;
  }

  // The omitted bound is the largest `int`, so the run-time value of `i` is not negative.
  void rangeWithoutUpperBound(@IntRange(from = 5) int i) {
    @IntRange(from = 5) float f = i;
    @IntRange(from = 5) double d = i;
  }

  // An explicit cast also converts the run-time value.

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
}
