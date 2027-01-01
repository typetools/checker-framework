import org.checkerframework.common.value.qual.DoubleVal;
import org.checkerframework.common.value.qual.IntRange;
import org.checkerframework.common.value.qual.IntVal;

// Tests that a cast between numeric types is safe if its type contains every value that the
// conversion can produce, even if the conversion changes a value.
public class NumericCastSafety {

  void intToByteWrapsNarrowRange(@IntRange(from = 200, to = 205) int i) {
    @IntVal({-56, -55, -54, -53, -52, -51}) byte b = (byte) i;
  }

  void intToByteWrapsWideRange(@IntRange(from = 200, to = 250) int i) {
    // The range is too wide to enumerate, so with -AignoreRangeOverflow this checker computes a
    // different type for the cast.  This method tests only that the cast is safe.
    byte b = (byte) i;
  }

  void longToIntWraps(@IntRange(from = 4294967296L, to = 4294967300L) long l) {
    @IntVal({0, 1, 2, 3, 4}) int x = (int) l;
  }

  void floatToByteWraps(@IntRange(from = 16777217, to = 16777300) float f) {
    // The range is too wide to enumerate, so with -AignoreRangeOverflow this checker computes a
    // different type for the cast.  This method tests only that the cast is safe.
    byte b = (byte) f;
  }

  void doubleToIntExact(@DoubleVal(98.0) double d) {
    @IntVal(98) int x = (int) d;
  }

  void doubleToIntTruncates(@DoubleVal(98.5) double d) {
    @IntVal(98) int x = (int) d;
  }

  void floatToIntSaturates(@IntRange(from = 4294967296L, to = 4294967300L) float f) {
    // A floating-point value beyond the range of int converts to Integer.MAX_VALUE, not to the
    // value modulo 2^32.
    @IntVal(Integer.MAX_VALUE) int x = (int) f;
    // :: error: [assignment]
    @IntVal({0, 1, 2, 3, 4}) int y = (int) f;
    // A cast to byte converts the value to int first.
    @IntVal(-1) byte b = (byte) f;
    // A cast to short or char converts the value to int first.
    @IntVal(-1) short s = (short) f;
    @IntVal(65535) char c = (char) f;
  }

  void doubleIntValToCharSaturates(@IntVal({5000000000L, -5000000000L}) double d) {
    // (char) Integer.MAX_VALUE is 65535, and (char) Integer.MIN_VALUE is 0.  The values modulo
    // 2^16 would be 61952 and 3584.
    @IntVal({0, 65535}) char c = (char) d;
    // :: error: [assignment]
    @IntVal({3584, 61952}) char wrapped = (char) d;
  }

  void doubleToIntSaturatesWideRange(@IntRange(from = 0, to = 1099511627776L) double d) {
    @IntRange(from = 0, to = Integer.MAX_VALUE) int x = (int) d;
  }

  void annotatedCastWithOtherValues(@IntRange(from = 200, to = 205) int i) {
    // `(byte) i` is between -56 and -51.
    // :: warning: [cast.unsafe]
    byte b = (@IntRange(from = 0, to = 10) byte) i;
  }
}
