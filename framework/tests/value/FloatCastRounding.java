import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// A cast from an integral type to float or double rounds a value whose magnitude exceeds 2^24 or
// 2^53, so the range of the result can differ from the range of the operand.
public class FloatCastRounding {

  void longToFloat(@IntRange(from = 16777217, to = 16777300) long l) {
    // (float) 16777217L is 16777216f.
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) l;
    @IntRange(from = 16777216, to = 16777300) float f2 = (float) l;
  }

  void intToFloat(@IntRange(from = 2147483000, to = Integer.MAX_VALUE) int i) {
    // (float) 2147483000 is 2147482880f, and (float) Integer.MAX_VALUE is 2147483648f.
    // :: error: (assignment)
    @IntRange(from = 2147483000, to = Integer.MAX_VALUE) float f1 = (float) i;
    @IntRange(from = 2147482880, to = 2147483648L) float f2 = (float) i;
  }

  void longToDouble(@IntRange(from = 9007199254740993L, to = 9007199254741100L) long l) {
    // (double) 9007199254740993L is 9007199254740992d.
    // :: error: (assignment)
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d1 = (double) l;
    @IntRange(from = 9007199254740992L, to = 9007199254741100L) double d2 = (double) l;
  }

  void largeLongToFloat(@IntRange(from = 0, to = Long.MAX_VALUE) long l) {
    // (float) Long.MAX_VALUE is 2^63, which the checker represents by Long.MAX_VALUE.
    @IntRange(from = 0, to = Long.MAX_VALUE) float f = (float) l;
    @IntRange(from = 0, to = Long.MAX_VALUE) double d = (double) l;
    // Converting 2^63 to long yields Long.MAX_VALUE.
    @IntRange(from = 0, to = Long.MAX_VALUE) long l2 = (long) (double) l;
    // :: error: (assignment)
    @IntRange(from = 1, to = Long.MAX_VALUE) float f2 = (float) l;
  }

  void smallValues(@IntRange(from = -16777216, to = 16777216) long l) {
    // Every value in the range is exactly representable as a float.
    @IntRange(from = -16777216, to = 16777216) float f = (float) l;
    @IntRange(from = -16777216, to = 16777216) double d = (double) l;
  }

  void doubleToFloat(@IntRange(from = 16777217, to = 16777300) double d) {
    // (float) 16777217d is 16777216f.
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) d;
    @IntRange(from = 16777216, to = 16777300) float f2 = (float) d;
  }

  // These casts change no value.
  void exactCasts(
      @IntRange(from = 16777217, to = 16777300) float f,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d) {
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) f;
    @IntRange(from = 16777217, to = 16777300) double d1 = (double) f;
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d2 = (double) d;
  }

  // These casts unbox a Float or a Double, so they change no value.
  <F extends Float, D extends Double> void exactTypeVariableCasts(
      @IntRange(from = 16777217, to = 16777300) F f,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) D d) {
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) f;
    @IntRange(from = 16777217, to = 16777300) double d1 = (double) f;
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d2 = (double) d;
  }

  // Each of these casts succeeds only if its operand is a Float or a Double, respectively, so it
  // changes no value.
  void exactReferenceCasts(
      @IntRange(from = 16777217, to = 16777300) Object o,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) Number n) {
    @IntRange(from = 16777217, to = 16777300) float f = (float) o;
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d = (double) n;
  }

  // These casts unbox to an integral type and then round.
  <I extends Integer, L extends Long> void integralTypeVariableCasts(
      @IntRange(from = 16777217, to = 16777300) I i,
      @IntRange(from = 9007199254740993L, to = 9007199254741100L) L l) {
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) float f1 = (float) i;
    @IntRange(from = 16777216, to = 16777300) float f2 = (float) i;
    // :: error: (assignment)
    @IntRange(from = 9007199254740993L, to = 9007199254741100L) double d1 = (double) l;
    @IntRange(from = 9007199254740992L, to = 9007199254741100L) double d2 = (double) l;
  }

  // Every value of `n` converts to the float 2^62.
  void manyValuesToOneFloat(
      @IntRange(from = 0x4000000000000400L, to = 0x400000000000040aL) long n) {
    @DoubleVal(0x1p62) float f1 = (float) n;
    // :: error: (assignment)
    @DoubleVal(0x1.0000000000001p62) float f2 = (float) n;
  }

  void narrowingCastAfterRounding(@IntRange(from = 16777217, to = 16777300) int i) {
    // If `i` is 16777217, then `(float) i` is 16777216f and `(int) (float) i` is 16777216.
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) int i1 = (int) (float) i;
    @IntRange(from = 16777216, to = 16777300) int i2 = (int) (float) i;
  }

  void compareToNarrowingCastAfterRounding(
      @IntRange(from = 16777217, to = 16777300) int i, @IntRange(from = 0, to = 16777216) int j) {
    if (j == (double) (int) (float) i) {
      // If `i` is 16777217, then `(int) (float) i` is 16777216, so this branch is reachable.
      // :: error: (assignment)
      @IntVal(42) int k = j;
    }
  }

  void castConditional(
      boolean b,
      @IntRange(from = 16777217, to = 16777300) int i,
      @IntRange(from = 16777218, to = 16777300) float f) {
    // The conditional expression converts `i` to float, which might yield 16777216f.
    // :: error: (assignment)
    @IntRange(from = 16777217, to = 16777300) double d1 = (double) (b ? i : f);
    @IntRange(from = 16777216, to = 16777300) double d2 = (double) (b ? i : f);
  }
}
