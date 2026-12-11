import org.checkerframework.common.value.qual.IntRange;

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
    // (float) Long.MAX_VALUE is 2^63, which is greater than Long.MAX_VALUE.
    // :: error: (assignment)
    @IntRange(from = 0, to = Long.MAX_VALUE) float f = (float) l;
  }

  void smallValues(@IntRange(from = -16777216, to = 16777216) long l) {
    // Every value in the range is exactly representable as a float.
    @IntRange(from = -16777216, to = 16777216) float f = (float) l;
    @IntRange(from = -16777216, to = 16777216) double d = (double) l;
  }
}
